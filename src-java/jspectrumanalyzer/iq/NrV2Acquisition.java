package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * NR v2 PSS acquisition on the 3GPP synchronization raster.
 *
 * <p>The acquisition layout follows OnAir: each possible SS reference is
 * channelised to 128 samples/symbol, PSS is found by FFT convolution, and
 * detections are folded over the 20 ms SSB period.  The Java receiver first
 * uses a 20 ms first look and can accumulate an 80 ms context for weak cells.</p>
 *
 * <p>Based on OnAir by Kristijonas Adomaitis and OnAir contributors -
 * https://on-air.dev</p>
 */
final class NrV2Acquisition {
	private static final int PSS_SAMPLES = 128;
	private static final int PSS_LENGTH = 127;
	/* Keep enough PSS timings for several cells and the FR1 SSB beams belonging
	 * to them.  The SSS stage will collapse false/duplicate hypotheses later. */
	private static final int MAX_SEEDS = 32;
	private static final double[][][] PSS = buildPssReferences();
	private static final Map<Long,ResampleKernel> RESAMPLE_KERNELS =
			new LinkedHashMap<Long,ResampleKernel>();

	private NrV2Acquisition() {}

	static List<Seed> search(byte[] iq, int length, int inputRate, long centerHz,
			int scsKhz) {
		return search(iq, length, inputRate, centerHz, scsKhz, null, false);
	}

	static List<Seed> searchConjugated(byte[] iq, int length, int inputRate,
			long centerHz, int scsKhz) {
		return search(iq, length, inputRate, centerHz, scsKhz, null, true);
	}

	/** Tracking variant: inspect only already locked synchronization-raster offsets. */
	static List<Seed> searchTracked(byte[] iq, int length, int inputRate, long centerHz,
			int scsKhz, List<Integer> rasterOffsetsHz) {
		return search(iq, length, inputRate, centerHz, scsKhz, rasterOffsetsHz, false);
	}

	private static List<Seed> search(byte[] iq, int length, int inputRate, long centerHz,
			int scsKhz, List<Integer> rasterOffsetsHz, boolean conjugated) {
		int inputSamples = Math.min(length, iq == null ? 0 : iq.length) / 2;
		if (inputSamples < inputRate / 100 || centerHz <= 0) return Collections.emptyList();
		int lowRate = 128 * scsKhz * 1000;
		int surveyRate = 1024 * scsKhz * 1000;
		List<Long> raster;
		if (rasterOffsetsHz == null) raster = rasterFrequencies(centerHz, inputRate, scsKhz);
		else {
			raster = new ArrayList<Long>();
			for (Integer offset : rasterOffsetsHz) if (offset != null) {
				long frequency = centerHz + offset;
				if (!raster.contains(frequency)) raster.add(frequency);
			}
		}
		List<Seed> seeds = searchOrientation(iq, inputSamples, inputRate, centerHz,
				lowRate, surveyRate, scsKhz, raster, conjugated ? -1 : 1);
		/* IQ orientation is a property of the capture, not of an individual cell.
		 * Only pay for the conjugated pass if the normal pass found no periodic PSS. */
		if (!conjugated && seeds.isEmpty()) seeds = searchOrientation(iq, inputSamples, inputRate,
				centerHz, lowRate, surveyRate, scsKhz, raster, -1);
		Collections.sort(seeds, (a, b) -> {
			double ar = a.foldStrength;
			double br = b.foldStrength;
			return Double.compare(br, ar);
		});
		List<Seed> unique = new ArrayList<Seed>();
		for (Seed seed : seeds) {
			boolean duplicate = false;
			for (Seed kept : unique) {
				int period = lowRate / 50;
				int a = Math.floorMod(seed.lowRateSample, period);
				int b = Math.floorMod(kept.lowRateSample, period);
				int timing = Math.min(Math.abs(a - b), period - Math.abs(a - b));
				if (seed.nid2 == kept.nid2 && timing < PSS_SAMPLES / 2
						&& Math.abs(seed.freqOffsetHz - kept.freqOffsetHz) < scsKhz * 1000) {
					duplicate = true;
					break;
				}
			}
			if (!duplicate) unique.add(seed);
			if (unique.size() >= MAX_SEEDS) break;
		}
		return Collections.unmodifiableList(unique);
	}

	private static List<Seed> searchOrientation(byte[] iq, int inputSamples, int inputRate,
			long centerHz, int lowRate, int surveyRate, int scsKhz, List<Long> raster,
			int orientation) {
		/* GSCN candidates do not share mutable DSP state.  The old Java port
		 * processed them serially and repeatedly left most CPU cores idle, while
		 * OnAir evaluates independent candidates concurrently.  Give each task a
		 * bounded workspace; encounter order keeps the result deterministic. */
		if (raster.size() <= 1) {
			List<Seed> result = new ArrayList<Seed>();
			for (long ssRefHz : raster) result.addAll(searchRaster(iq, inputSamples,
					inputRate, centerHz, lowRate, surveyRate, scsKhz, ssRefHz,
					orientation));
			return result;
		}
		return raster.parallelStream().map(ssRefHz -> searchRaster(iq, inputSamples,
				inputRate, centerHz, lowRate, surveyRate, scsKhz, ssRefHz,
				orientation)).flatMap(List::stream).collect(Collectors.toList());
	}

	private static List<Seed> searchRaster(byte[] iq, int inputSamples, int inputRate,
			long centerHz, int lowRate, int surveyRate, int scsKhz, long ssRefHz,
			int orientation) {
		double offsetHz = ssRefHz - centerHz;
		SearchWorkspace workspace = new SearchWorkspace(inputSamples, inputRate, lowRate);
		workspace.channelise(iq, offsetHz, orientation);
		return correlate(workspace, lowRate, surveyRate, scsKhz,
				(int)Math.round(offsetHz), orientation);
	}

	private static List<Seed> correlate(SearchWorkspace workspace, int lowRate,
			int surveyRate, int scsKhz, int rasterOffsetHz, int orientation) {
		double[] re = workspace.re, im = workspace.im;
		ConvolutionBank convolution = workspace.convolution;
		convolution.load(re, im);
		double[] prefixPower = workspace.prefixPower;
		prefixPower[0] = 0;
		for (int n = 0; n < re.length; n++)
			prefixPower[n + 1] = prefixPower[n] + re[n] * re[n] + im[n] * im[n];
		List<Seed> found = new ArrayList<Seed>();
		int period = lowRate / 50;
		int foldLength = Math.min(period, re.length - PSS_SAMPLES);
		if (foldLength <= 0) return found;
		double scsHz = scsKhz * 1000d;
		int hypotheses = scsKhz == 15 ? 4 : 3;
		for (int nid2 = 0; nid2 < 3; nid2++) {
			double[][] folds = new double[2 * hypotheses + 1][foldLength];
			double[] means = new double[folds.length];
			for (int h = -hypotheses; h <= hypotheses; h++) {
				double cfoHypothesis = h * scsHz / 2d;
				double[][] reference = modulatedReference(PSS[nid2], cfoHypothesis, lowRate);
				for (int n = 0; n < PSS_SAMPLES; n++) {
					workspace.filterR[n] = reference[0][PSS_SAMPLES - 1 - n];
					workspace.filterI[n] = -reference[1][PSS_SAMPLES - 1 - n];
				}
				convolution.apply(workspace.filterR, workspace.filterI,
						workspace.correlationR, workspace.correlationI, workspace);
				double[] fold = folds[h + hypotheses];
				for (int at = 0; at + PSS_SAMPLES < re.length; at++) {
					int ix = at + PSS_SAMPLES - 1;
					double cr = workspace.correlationR[ix], ci = workspace.correlationI[ix];
					fold[at % foldLength] += cr * cr + ci * ci;
				}
				for (double value : fold) means[h + hypotheses] += value;
				means[h + hypotheses] = Math.max(1e-30, means[h + hypotheses] / foldLength);
			}
			for (int pick = 0; pick < 10; pick++) {
				int bestH = 0, bestAt = 0;
				double bestRatio = 0;
				for (int h = 0; h < folds.length; h++) for (int at = 0; at < foldLength; at++) {
					double ratio = folds[h][at] / means[h];
					if (ratio > bestRatio) { bestRatio = ratio; bestH = h; bestAt = at; }
				}
				if (bestRatio < 10d) break;
				double cfoHypothesis = (bestH - hypotheses) * scsHz / 2d;
				double[][] reference = modulatedReference(PSS[nid2], cfoHypothesis, lowRate);
				int peakAt = bestAt;
				double peakScore = 0;
				int repeats = 0;
				for (int at = bestAt; at + PSS_SAMPLES < re.length; at += foldLength) {
					double cr = 0, ci = 0, power = 0;
					for (int n = 0; n < PSS_SAMPLES; n++) {
						double ar = re[at + n], ai = im[at + n];
						cr += ar * reference[0][n] + ai * reference[1][n];
						ci += ai * reference[0][n] - ar * reference[1][n];
						power += ar * ar + ai * ai;
					}
					double score = power > 1e-15 ? Math.hypot(cr, ci) / Math.sqrt(power) : 0;
					if (score > peakScore) { peakScore = score; peakAt = at; }
					repeats++;
				}
				double acquiredOffset = rasterOffsetHz + cfoHypothesis
						+ estimateCfo(re, im, peakAt, reference, lowRate);
				int centerBin = (int)Math.round(acquiredOffset / scsHz);
				found.add(new Seed(nid2, peakAt, peakAt * (surveyRate / lowRate),
						(int)Math.round(acquiredOffset), centerBin, orientation,
						acquiredOffset - centerBin * scsHz, repeats, peakScore,
						peakScore, bestRatio));
				for (double[] fold : folds) for (int d = -PSS_SAMPLES; d <= PSS_SAMPLES; d++)
					fold[Math.floorMod(bestAt + d, foldLength)] = 0;
			}
		}

		return found;
	}

	private static double[][] modulatedReference(double[][] reference, double frequencyHz,
			int rate) {
		double[][] result = new double[2][PSS_SAMPLES];
		for (int n = 0; n < PSS_SAMPLES; n++) {
			double phase = 2d * Math.PI * frequencyHz * n / rate;
			double ca = Math.cos(phase), sa = Math.sin(phase);
			result[0][n] = reference[0][n] * ca - reference[1][n] * sa;
			result[1][n] = reference[0][n] * sa + reference[1][n] * ca;
		}
		return result;
	}

	private static double scoreAt(double[] convolutionR, double[] convolutionI,
			double[] prefixPower, int at) {
		if (at < 0 || at + PSS_SAMPLES >= prefixPower.length) return 0;
		int index = at + PSS_SAMPLES - 1;
		double power = prefixPower[at + PSS_SAMPLES] - prefixPower[at];
		return power <= 1e-15 ? 0 : Math.hypot(convolutionR[index],
				convolutionI[index]) / Math.sqrt(power);
	}

	private static double estimateCfo(double[] re, double[] im, int at,
			double[][] reference, int rate) {
		if (at < 0 || at + PSS_SAMPLES > re.length) return 0;
		double firstR = 0, firstI = 0, secondR = 0, secondI = 0;
		for (int n = 0; n < PSS_SAMPLES / 2; n++) {
			double ar = re[at + n], ai = im[at + n];
			double rr = reference[0][n], ri = reference[1][n];
			firstR += ar * rr + ai * ri;
			firstI += ai * rr - ar * ri;
		}
		for (int n = PSS_SAMPLES / 2; n < PSS_SAMPLES; n++) {
			double ar = re[at + n], ai = im[at + n];
			double rr = reference[0][n], ri = reference[1][n];
			secondR += ar * rr + ai * ri;
			secondI += ai * rr - ar * ri;
		}
		double phase = Math.atan2(secondI * firstR - secondR * firstI,
				secondR * firstR + secondI * firstI);
		return phase * rate / (2d * Math.PI * (PSS_SAMPLES / 2d));
	}

	private static List<Long> rasterFrequencies(long centerHz, int inputRate, int scsKhz) {
		double ssbHalfBandwidth = 120d * scsKhz * 1000d;
		double usableHalf = inputRate / 2d - ssbHalfBandwidth - 50_000d;
		List<Long> result = new ArrayList<Long>();
		if (usableHalf <= 0) return result;
		long first = (long)Math.floor(centerHz - usableHalf);
		long last = (long)Math.ceil(centerHz + usableHalf);
		if (first < 3_000_000_000L) {
			for (int gscn = 2; gscn <= 7498; gscn++) {
				int remainder = Math.floorMod(gscn, 3);
				int n = remainder == 2 ? (gscn + 1) / 3
						: remainder == 1 ? (gscn - 1) / 3 : gscn / 3;
				int m = remainder == 2 ? 1 : remainder == 1 ? 5 : 3;
				long frequency = n * 1_200_000L + m * 50_000L;
				if (frequency >= first && frequency <= last) result.add(frequency);
			}
		}
		if (last >= 3_000_000_000L) {
			int firstGscn = Math.max(7499, 7499 + (int)Math.floor(
					(first - 3_000_000_000d) / 1_440_000d));
			int lastGscn = Math.min(22255, 7499 + (int)Math.ceil(
					(last - 3_000_000_000d) / 1_440_000d));
			for (int gscn = firstGscn; gscn <= lastGscn; gscn++) {
				long frequency = 3_000_000_000L + (gscn - 7499L) * 1_440_000L;
				if (frequency >= first && frequency <= last) result.add(frequency);
			}
		}
		return result;
	}

	private static synchronized ResampleKernel resampleKernel(int inputRate, int outputRate) {
		long key = ((long)inputRate << 32) | (outputRate & 0xffffffffL);
		ResampleKernel result = RESAMPLE_KERNELS.get(key);
		if (result == null) {
			result = new ResampleKernel(inputRate / (double)outputRate);
			RESAMPLE_KERNELS.put(key, result);
		}
		return result;
	}

	private static double[][][] buildPssReferences() {
		double[][][] result = new double[3][2][PSS_SAMPLES];
		for (int nid2 = 0; nid2 < 3; nid2++) {
			int[] sequence = pssSequence(nid2);
			for (int m = 0; m < PSS_LENGTH; m++) {
				int carrier = m - 63;
				for (int n = 0; n < PSS_SAMPLES; n++) {
					double phase = 2d * Math.PI * carrier * n / PSS_SAMPLES;
					result[nid2][0][n] += sequence[m] * Math.cos(phase);
					result[nid2][1][n] += sequence[m] * Math.sin(phase);
				}
			}
			double energy = 0;
			for (int n = 0; n < PSS_SAMPLES; n++) energy += result[nid2][0][n]
					* result[nid2][0][n] + result[nid2][1][n] * result[nid2][1][n];
			double scale = 1d / Math.sqrt(energy);
			for (int n = 0; n < PSS_SAMPLES; n++) {
				result[nid2][0][n] *= scale; result[nid2][1][n] *= scale;
			}
		}
		return result;
	}

	private static int[] pssSequence(int nid2) {
		int[] x = new int[PSS_LENGTH];
		x[1] = 1; x[2] = 1; x[4] = 1; x[5] = 1; x[6] = 1;
		for (int i = 0; i < PSS_LENGTH - 7; i++) x[i + 7] = (x[i + 4] + x[i]) & 1;
		int[] result = new int[PSS_LENGTH];
		for (int n = 0; n < PSS_LENGTH; n++)
			result[n] = 1 - 2 * x[(n + 43 * nid2) % PSS_LENGTH];
		return result;
	}

	private static void fft(double[] real, double[] imag, boolean inverse) {
		int size = real.length;
		for (int i = 1, j = 0; i < size; i++) {
			int bit = size >> 1;
			for (; (j & bit) != 0; bit >>= 1) j ^= bit;
			j ^= bit;
			if (i < j) {
				double value = real[i]; real[i] = real[j]; real[j] = value;
				value = imag[i]; imag[i] = imag[j]; imag[j] = value;
			}
		}
		for (int length = 2; length <= size; length <<= 1) {
			double angle = (inverse ? 2d : -2d) * Math.PI / length;
			double stepR = Math.cos(angle), stepI = Math.sin(angle);
			for (int start = 0; start < size; start += length) {
				double wr = 1, wi = 0;
				for (int n = 0; n < length / 2; n++) {
					int a = start + n, b = a + length / 2;
					double br = real[b] * wr - imag[b] * wi;
					double bi = real[b] * wi + imag[b] * wr;
					real[b] = real[a] - br; imag[b] = imag[a] - bi;
					real[a] += br; imag[a] += bi;
					double nextR = wr * stepR - wi * stepI;
					wi = wr * stepI + wi * stepR; wr = nextR;
				}
			}
		}
		if (inverse) for (int n = 0; n < size; n++) {
			real[n] /= size; imag[n] /= size;
		}
	}

	private static final class Peak {
		final int sample;
		final double score;
		Peak(int sample, double score) { this.sample = sample; this.score = score; }
	}

	/** Cached overlap-save input FFTs; all NID2/CFO hypotheses share them. */
	private static final class ConvolutionBank {
		private static final int FFT_SIZE = 2048;
		private static final int STEP = FFT_SIZE - PSS_SAMPLES + 1;
		final int inputLength, outputLength;
		final double[][] blockR, blockI;
		ConvolutionBank(int inputLength) {
			this.inputLength = inputLength;
			outputLength = inputLength + PSS_SAMPLES - 1;
			int blocks = (outputLength + STEP - 1) / STEP;
			blockR = new double[blocks][FFT_SIZE];
			blockI = new double[blocks][FFT_SIZE];
		}
		void load(double[] re, double[] im) {
			for (int block = 0; block < blockR.length; block++) {
				Arrays.fill(blockR[block], 0d);
				Arrays.fill(blockI[block], 0d);
				int outputStart = block * STEP;
				int inputStart = outputStart - (PSS_SAMPLES - 1);
				for (int n = 0; n < FFT_SIZE; n++) {
					int at = inputStart + n;
					if (at >= 0 && at < re.length) {
						blockR[block][n] = re[at]; blockI[block][n] = im[at];
					}
				}
				fft(blockR[block], blockI[block], false);
			}
		}
		void apply(double[] impulseR, double[] impulseI, double[] outR, double[] outI,
				SearchWorkspace workspace) {
			double[] hr = workspace.kernelR, hi = workspace.kernelI;
			Arrays.fill(hr, 0d); Arrays.fill(hi, 0d);
			System.arraycopy(impulseR, 0, hr, 0, impulseR.length);
			System.arraycopy(impulseI, 0, hi, 0, impulseI.length);
			fft(hr, hi, false);
			Arrays.fill(outR, 0d); Arrays.fill(outI, 0d);
			double[] workR = workspace.workR, workI = workspace.workI;
			for (int block = 0; block < blockR.length; block++) {
				for (int n = 0; n < FFT_SIZE; n++) {
					double ar = blockR[block][n], ai = blockI[block][n];
					workR[n] = ar * hr[n] - ai * hi[n];
					workI[n] = ar * hi[n] + ai * hr[n];
				}
				fft(workR, workI, true);
				int outputStart = block * STEP;
				for (int n = PSS_SAMPLES - 1; n < FFT_SIZE; n++) {
					int out = outputStart + n - (PSS_SAMPLES - 1);
					if (out >= outputLength) break;
					outR[out] = workR[n]; outI[out] = workI[n];
				}
			}
		}
	}

	/** One bounded set of primitive buffers is reused for every GSCN and PSS
	 * hypothesis.  This mirrors the successful LTE pipeline and avoids hundreds
	 * of megabytes of short-lived arrays in one discovery pass. */
	private static final class SearchWorkspace {
		final int inputSamples, inputRate, outputRate;
		final double[] mixedR, mixedI, re, im, prefixPower;
		final double[] filterR = new double[PSS_SAMPLES], filterI = new double[PSS_SAMPLES];
		final double[] correlationR, correlationI;
		final double[] kernelR = new double[ConvolutionBank.FFT_SIZE];
		final double[] kernelI = new double[ConvolutionBank.FFT_SIZE];
		final double[] workR = new double[ConvolutionBank.FFT_SIZE];
		final double[] workI = new double[ConvolutionBank.FFT_SIZE];
		final ResampleKernel resample;
		final ConvolutionBank convolution;
		SearchWorkspace(int inputSamples, int inputRate, int outputRate) {
			this.inputSamples = inputSamples; this.inputRate = inputRate;
			this.outputRate = outputRate;
			int outputSamples = (int)Math.floor(inputSamples * (outputRate / (double)inputRate));
			mixedR = new double[inputSamples]; mixedI = new double[inputSamples];
			re = new double[outputSamples]; im = new double[outputSamples];
			prefixPower = new double[outputSamples + 1];
			convolution = new ConvolutionBank(outputSamples);
			correlationR = new double[convolution.outputLength];
			correlationI = new double[convolution.outputLength];
			resample = resampleKernel(inputRate, outputRate);
		}
		void channelise(byte[] iq, double offsetHz, int orientation) {
			double step = -2d * Math.PI * offsetHz / inputRate;
			double stepR = Math.cos(step), stepI = Math.sin(step);
			double oscillatorR = 1, oscillatorI = 0;
			for (int n = 0; n < inputSamples; n++) {
				double ar = iq[2 * n] / 128d;
				double ai = orientation > 0 ? iq[2 * n + 1] / 128d : -iq[2 * n + 1] / 128d;
				mixedR[n] = ar * oscillatorR - ai * oscillatorI;
				mixedI[n] = ar * oscillatorI + ai * oscillatorR;
				double nextR = oscillatorR * stepR - oscillatorI * stepI;
				oscillatorI = oscillatorR * stepI + oscillatorI * stepR;
				oscillatorR = nextR;
				if ((n & 4095) == 4095) {
					double norm = Math.hypot(oscillatorR, oscillatorI);
					oscillatorR /= norm; oscillatorI /= norm;
				}
			}
			double ratio = inputRate / (double)outputRate;
			for (int out = 0; out < re.length; out++) {
				double position = out * ratio;
				int center = (int)Math.floor(position);
				int phase = (int)Math.round((position - center) * ResampleKernel.PHASES);
				if (phase == ResampleKernel.PHASES) { phase = 0; center++; }
				double sum = 0, sr = 0, si = 0;
				double[] weights = resample.weights[phase];
				int first = center - resample.radius + 1;
				for (int tap = 0; tap < weights.length; tap++) {
					int at = first + tap;
					if (at < 0 || at >= inputSamples) continue;
					double weight = weights[tap];
					sr += weight * mixedR[at]; si += weight * mixedI[at]; sum += weight;
				}
				if (Math.abs(sum) > 1e-12) { re[out] = sr / sum; im[out] = si / sum; }
				else { re[out] = 0; im[out] = 0; }
			}
		}
	}

	private static final class ResampleKernel {
		static final int PHASES = 256;
		final int radius;
		final double[][] weights;
		ResampleKernel(double ratio) {
			/* This filter is only the PSS discovery channeliser.  A very long
			 * 10:1 rational-resampling kernel dominated the Java acquisition even
			 * though SSS/PBCH are subsequently re-extracted by the precise survey
			 * resampler.  About 3.5 input samples per side of the transition at the
			 * largest ratio is enough to reject adjacent raster energy while keeping
			 * the first-look work bounded. */
			radius = Math.max(12, (int)Math.ceil(1.75 * ratio));
			double cutoff = Math.min(.48, .48 / ratio);
			weights = new double[PHASES][2 * radius];
			for (int phase = 0; phase < PHASES; phase++) {
				double fraction = phase / (double)PHASES;
				for (int tap = 0; tap < 2 * radius; tap++) {
					double distance = tap - radius + 1 - fraction;
					double x = 2d * cutoff * distance;
					double sinc = Math.abs(x) < 1e-12 ? 1
							: Math.sin(Math.PI * x) / (Math.PI * x);
					double window = .5 + .5 * Math.cos(Math.PI * distance / radius);
					weights[phase][tap] = 2d * cutoff * sinc * window;
				}
			}
		}
	}

	static final class Seed {
		final int nid2, lowRateSample, surveySample, freqOffsetHz, centerBin, iqOrientation;
		final int repeats;
		final double cfoHz, correlation, periodicCorrelation, foldStrength;
		Seed(int nid2, int lowRateSample, int surveySample, int freqOffsetHz,
				int centerBin, int iqOrientation, double cfoHz, int repeats,
				double correlation, double periodicCorrelation, double foldStrength) {
			this.nid2 = nid2; this.lowRateSample = lowRateSample;
			this.surveySample = surveySample; this.freqOffsetHz = freqOffsetHz;
			this.centerBin = centerBin; this.iqOrientation = iqOrientation;
			this.cfoHz = cfoHz; this.repeats = repeats;
			this.correlation = correlation; this.periodicCorrelation = periodicCorrelation;
			this.foldStrength = foldStrength;
		}
		Seed withSampleOffset(int lowRateOffset, int surveyOffset) {
			return new Seed(nid2, lowRateSample + lowRateOffset,
					surveySample + surveyOffset, freqOffsetHz, centerBin,
					iqOrientation, cfoHz, repeats, correlation, periodicCorrelation, foldStrength);
		}
	}
}
