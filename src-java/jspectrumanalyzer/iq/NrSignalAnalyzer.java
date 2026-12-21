package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lightweight 5G NR SSB acquisition: PSS/SSS cell search for FR1 15/30 kHz SSB captures. */
final class NrSignalAnalyzer {
	private static final int BASE_RATE = 7_680_000;
	private static final int SURVEY_RATE = 15_360_000;
	private static final int SURVEY_FFT = 1024;
	private static final int SURVEY_CP = 72;
	private static final int SURVEY_MAX_OFFSET = 260;
	private static final int PSS_LENGTH = 127;
	private static final SurveyConfig[] SURVEY_CONFIGS = {
			new SurveyConfig(15, 15_360_000, SURVEY_CP, SURVEY_MAX_OFFSET),
			new SurveyConfig(30, 30_720_000, SURVEY_CP, 340)
	};
	private static final Map<Long, ResampleKernel> RESAMPLE_KERNELS = new LinkedHashMap<Long, ResampleKernel>();
	private static final int[][] PSS_SEQUENCES = buildPssSequences();
	private static final int[][][] SSS_SEQUENCES = buildSssSequences();
	private NrLdpcDecoder.SoftBuffer sib1SoftBuffer;
	private int sib1SoftBufferPci = -1;

	/**
	 * PSS/SSS-only front end for the independent NR v2 raster acquisition.  The
	 * v2 front-end supplies sample-accurate PSS seeds, so this method deliberately
	 * bypasses the legacy cyclic-prefix candidate search.  PBCH is intentionally
	 * not attempted here: callers can publish every unambiguous PCI immediately
	 * and run {@link #decodeV2Details} afterwards on a background worker.
	 */
	PssSurvey decodeV2Seeds(byte[] iq, int length, int sampleRateHz,
			List<NrV2Acquisition.Seed> seeds, int ssbScsKhz) {
		if (seeds == null || seeds.isEmpty())
			return new PssSurvey(Collections.<PssSurveyCandidate>emptyList(), 0);
		SurveyConfig config = ssbScsKhz == 30 ? SURVEY_CONFIGS[1] : SURVEY_CONFIGS[0];
		int inputSamples = Math.min(length, iq == null ? 0 : iq.length) / 2;
		if (inputSamples <= 0) return new PssSurvey(
				Collections.<PssSurveyCandidate>emptyList(), 0);
		double[][] resampled = resample(iq, inputSamples, sampleRateHz, config.sampleRateHz);
		List<PssSurveyCandidate> decoded = new ArrayList<PssSurveyCandidate>();
		for (NrV2Acquisition.Seed seed : seeds) {
			PssSurveyCandidate candidate = new PssSurveyCandidate(seed.nid2,
					seed.correlation, 0, seed.surveySample, seed.freqOffsetHz,
					seed.iqOrientation, seed.cfoHz, seed.repeats,
					seed.periodicCorrelation, seed.centerBin, -1, -1, 0, 0,
					0, 0, false, -1, 0, 0, 0, false, 0, MibData.EMPTY,
					NrPdcchDecoder.Survey.EMPTY, config.ssbSubcarrierSpacingKhz,
					config.sampleRateHz, config.cpSamples);
			candidate = decodeSurveySss(resampled[0], resampled[1], candidate, config);
			/* The folded v2 acquisition can recover a repeatable PSS below the
			 * legacy PSS threshold. Only expose such an SSS identity after the
			 * independent PCI-specific PBCH DM-RS check succeeds. */
			if (candidate.pci < 0 && candidate.rawNid1 >= 0
					&& candidate.periodicRepeats >= 2 && candidate.pssCorrelation >= .30
					&& candidate.sssCorrelation >= .30
					&& candidate.sssCorrelation >= 1.5 * candidate.secondSssCorrelation) {
				candidate = candidate.withSss(3 * candidate.rawNid1 + candidate.nid2,
						candidate.rawNid1, candidate.sssCorrelation,
						candidate.secondSssCorrelation, candidate.sssTimingDelta,
						candidate.sssRepeats);
			}
			/* A folded weak SSS can reveal cells which the old fixed threshold
			 * discarded, but is not safe enough to publish on its own.  Confirm
			 * only those marginal identities with PCI-specific PBCH DM-RS.  Strong
			 * SSS candidates still return immediately without waiting for PBCH. */
			if (candidate.pci >= 0 && (candidate.sssCorrelation < 0.38
					|| candidate.pssCorrelation < 0.40))
				candidate = decodePbchDmrs(resampled[0], resampled[1], candidate, config);
			candidate.levelDbfs = estimateCellLevel(resampled[0], resampled[1], candidate, config);
			if (candidate.pci < 0 || candidate.sssCorrelation >= 0.38
					&& candidate.pssCorrelation >= 0.40
					|| candidate.dmrsConfirmed) decoded.add(candidate);
		}
		Collections.sort(decoded, (a, b) -> {
			if (a.mib.valid != b.mib.valid) return a.mib.valid ? -1 : 1;
			if ((a.pci >= 0) != (b.pci >= 0)) return a.pci >= 0 ? -1 : 1;
			if (a.dmrsConfirmed != b.dmrsConfirmed) return a.dmrsConfirmed ? -1 : 1;
			return Double.compare(b.sssCorrelation, a.sssCorrelation);
		});
		List<PssSurveyCandidate> unique = new ArrayList<PssSurveyCandidate>();
		for (PssSurveyCandidate candidate : decoded) {
			boolean duplicate = false;
			for (PssSurveyCandidate kept : unique) {
				if (candidate.pci >= 0 && candidate.pci == kept.pci
						&& Math.abs(candidate.freqOffsetHz - kept.freqOffsetHz)
								<= config.ssbSubcarrierSpacingKhz * 1000) {
					duplicate = true;
					break;
				}
			}
			if (!duplicate) unique.add(candidate);
			if (unique.size() >= 12) break;
		}
		return new PssSurvey(Collections.unmodifiableList(unique), seeds.size());
	}

	/** PBCH DM-RS and MIB continuation for a PCI already published by v2. */
	PssSurveyCandidate decodeV2Details(byte[] iq, int length, int sampleRateHz,
			PssSurveyCandidate candidate) {
		if (candidate == null || candidate.pci < 0) return candidate;
		SurveyConfig config = candidate.ssbSubcarrierSpacingKhz == 30
				? SURVEY_CONFIGS[1] : SURVEY_CONFIGS[0];
		int inputSamples = Math.min(length, iq == null ? 0 : iq.length) / 2;
		if (inputSamples <= 0) return candidate;
		double[][] resampled = resample(iq, inputSamples, sampleRateHz,
				config.sampleRateHz);
		return decodePbchDmrs(resampled[0], resampled[1], candidate, config);
	}

	/** Runs the OnAir-style, tightly bounded Type-0 search for an already
	 * acquired v2 cell.  The caller first requests only DCI so it can publish a
	 * useful result before the substantially more expensive PDSCH/LDPC stage. */
	PssSurveyCandidate decodeSystemInformationV2(byte[] iq, int length, int sampleRateHz,
			PssSurveyCandidate candidate, boolean decodePdsch) {
		if (candidate == null || !candidate.mib.valid || !candidate.mib.hasType0PdcchCss())
			return candidate;
		int inputSamples = Math.min(length, iq == null ? 0 : iq.length) / 2;
		if (inputSamples <= 0) return candidate;
		double[][] resampled = resample(iq, inputSamples, sampleRateHz,
				candidate.surveySampleRateHz);
		PssSurveyCandidate decoded = candidate.withPdcch(NrPdcchDecoder.surveyV2Fast(
				resampled[0], resampled[1], candidate, candidate.mib, decodePdsch));
		// The existing estimator uses 15 kHz timing and bin spacing. Do not
		// publish its numbers for other numerologies until separately implemented.
		if (candidate.ssbSubcarrierSpacingKhz == 15
				&& candidate.mib.subcarrierSpacingCommonKhz == 15)
			decoded.load = estimateDownlinkLoad(resampled[0], resampled[1], decoded);
		return decoded;
	}

	Result resultFromCandidate(PssSurveyCandidate candidate) {
		if (candidate == null) return Result.empty("Searching 5G NR PSS");
		return resultFromSurvey(new PssSurvey(
				Collections.singletonList(candidate), 0));
	}

	private static PssSurveyCandidate decodeSurveySss(double[] inI, double[] inQ,
			PssSurveyCandidate candidate, SurveyConfig config) {
		int bestNid1 = -1, bestDelta = 0, bestRepeats = 0;
		double best = 0, second = 0;
		int period = config.sampleRateHz / 50;
		int sssSpacing = 2 * (SURVEY_FFT + config.cpSamples);
		double omega = candidate.cfoHz * 2d * Math.PI / config.sampleRateHz;
		for (int delta = -12; delta <= 12; delta++) {
			double[] scoreSum = new double[336];
			int repeats = 0;
			for (int repeat = -3; repeat <= 3; repeat++) {
				int pssAt = candidate.sample + repeat * period + delta;
				int sssAt = pssAt + sssSpacing;
				if (pssAt < 0 || sssAt + SURVEY_FFT > inI.length) continue;
				double[][] pssBins = surveyBins(inI, inQ, pssAt, candidate.sample, omega,
						candidate.iqOrientation, candidate.centerBin);
				double[][] sssBins = surveyBins(inI, inQ, sssAt, candidate.sample, omega,
						candidate.iqOrientation, candidate.centerBin);
				double[] zr = new double[PSS_LENGTH], zi = new double[PSS_LENGTH];
				double power = 0;
				int[] pss = PSS_SEQUENCES[candidate.nid2];
				for (int n = 0; n < PSS_LENGTH; n++) {
					double hr = pssBins[0][n] * pss[n], hi = pssBins[1][n] * pss[n];
					double sr = sssBins[0][n], si = sssBins[1][n];
					zr[n] = sr * hr + si * hi;
					zi[n] = si * hr - sr * hi;
					power += zr[n] * zr[n] + zi[n] * zi[n];
				}
				if (power <= 1e-18) continue;
				for (int nid1 = 0; nid1 < 336; nid1++) {
					double cr = 0, ci = 0;
					int[] reference = SSS_SEQUENCES[candidate.nid2][nid1];
					for (int n = 0; n < PSS_LENGTH; n++) {
						cr += zr[n] * reference[n];
						ci += zi[n] * reference[n];
					}
					scoreSum[nid1] += Math.hypot(cr, ci) / Math.sqrt(power * PSS_LENGTH);
				}
				repeats++;
			}
			if (repeats == 0) continue;
			double localBest = 0, localSecond = 0;
			int localNid1 = -1;
			for (int nid1 = 0; nid1 < 336; nid1++) {
				double score = scoreSum[nid1] / repeats;
				if (score > localBest) {
					localSecond = localBest;
					localBest = score;
					localNid1 = nid1;
				} else if (score > localSecond) {
					localSecond = score;
				}
			}
			if (localBest > best) {
				best = localBest;
				second = localSecond;
				bestNid1 = localNid1;
				bestDelta = delta;
				bestRepeats = repeats;
			}
		}
		boolean foldedWeak = candidate.periodicRepeats >= 2
				&& candidate.periodicCorrelation >= 0.45
				&& candidate.pssCorrelation >= 0.50;
		double sssThreshold = foldedWeak ? 0.14
				: candidate.pssCorrelation >= 0.75 && candidate.periodicRepeats >= 2
				? 0.38 : 0.45;
		double separation = foldedWeak ? 1.08 : 1.35;
		int pci = best >= sssThreshold && best >= second * separation
				? 3 * bestNid1 + candidate.nid2 : -1;
		return candidate.withSss(pci, bestNid1, best, second, bestDelta, bestRepeats);
	}

	/** Coherent SSS power estimate, using the PSS to correct per-bin channel phase.
	 * This is a relative, uncalibrated cell signal level, not channel RSSI in dBm. */
	private static double estimateCellLevel(double[] inI, double[] inQ,
			PssSurveyCandidate cell, SurveyConfig config) {
		if (cell.pci < 0 || cell.rawNid1 < 0) return Double.NaN;
		int period = config.sampleRateHz / 50;
		int spacing = 2 * (SURVEY_FFT + config.cpSamples);
		double omega = cell.cfoHz * 2d * Math.PI / config.sampleRateHz;
		double sum = 0; int count = 0;
		for (int repeat = -3; repeat <= 3; repeat++) {
			int at = cell.sample + repeat * period + cell.sssTimingDelta;
			if (at < 0 || at + spacing + SURVEY_FFT > inI.length) continue;
			double[][] pss = surveyBins(inI, inQ, at, cell.sample, omega, cell.iqOrientation, cell.centerBin);
			double[][] sss = surveyBins(inI, inQ, at + spacing, cell.sample, omega, cell.iqOrientation, cell.centerBin);
			double cr = 0, ci = 0; int used = 0;
			for (int n = 0; n < PSS_LENGTH; n++) {
				double hr = pss[0][n] * PSS_SEQUENCES[cell.nid2][n];
				double hi = pss[1][n] * PSS_SEQUENCES[cell.nid2][n];
				double magnitude = Math.hypot(hr, hi);
				if (magnitude < 1e-12) continue;
				int sign = SSS_SEQUENCES[cell.nid2][cell.rawNid1][n];
				cr += sign * (sss[0][n] * hr + sss[1][n] * hi) / magnitude;
				ci += sign * (sss[1][n] * hr - sss[0][n] * hi) / magnitude;
				used++;
			}
			if (used > 0) {
				sum += (cr * cr + ci * ci) * PSS_LENGTH / (used * (double)used * SURVEY_FFT * SURVEY_FFT);
				count++;
			}
		}
		return count == 0 || sum <= 0 ? Double.NaN : 10d * Math.log10(sum / count);
	}

	private static PssSurveyCandidate decodePbchDmrs(double[] inI, double[] inQ,
			PssSurveyCandidate candidate, SurveyConfig config) {
		double[] sums = new double[8];
		int[] counts = new int[8];
		double[][][] references = new double[8][][];
		for (int iBarSsb = 0; iBarSsb < 8; iBarSsb++) references[iBarSsb] = pbchDmrs(candidate.pci, iBarSsb);
		int period = config.sampleRateHz / 50;
		double omega = candidate.cfoHz * 2d * Math.PI / config.sampleRateHz;
		for (int repeat = -3; repeat <= 3; repeat++) {
			int pssAt = candidate.sample + repeat * period + candidate.sssTimingDelta;
			if (pssAt < 0 || pssAt + 3 * (SURVEY_FFT + config.cpSamples) + SURVEY_FFT > inI.length) continue;
			double[][][] symbols = new double[3][][];
			for (int symbol = 1; symbol <= 3; symbol++) {
				symbols[symbol - 1] = surveySymbol(inI, inQ,
						pssAt + symbol * (SURVEY_FFT + config.cpSamples), candidate.sample, omega,
						candidate.iqOrientation);
			}
			for (int iBarSsb = 0; iBarSsb < 8; iBarSsb++) {
				double[][] reference = references[iBarSsb];
				int sequence = 0;
				double scoreSum = 0;
				int scoreGroups = 0;
				for (int symbol : new int[] { 1, 2, 3 }) {
					int[][] ranges = symbol == 2 ? new int[][] { { 0, 47 }, { 192, 239 } }
							: new int[][] { { 0, 239 } };
					for (int[] range : ranges) {
						double previousR = 0, previousI = 0;
						double cr = 0, ci = 0, previousPower = 0, currentPower = 0;
						int pairs = 0;
						for (int k = (candidate.pci & 3); k <= 239; k += 4) {
							if (k < range[0] || k > range[1]) continue;
							int bin = Math.floorMod(candidate.centerBin + k - 119, SURVEY_FFT);
							double yr = symbols[symbol - 1][0][bin], yi = symbols[symbol - 1][1][bin];
							double rr = reference[0][sequence], ri = reference[1][sequence++];
							double hr = yr * rr + yi * ri, hi = yi * rr - yr * ri;
							if (pairs > 0) {
								cr += hr * previousR + hi * previousI;
								ci += hi * previousR - hr * previousI;
								previousPower += previousR * previousR + previousI * previousI;
								currentPower += hr * hr + hi * hi;
							}
							previousR = hr;
							previousI = hi;
							pairs++;
						}
						if (pairs > 1 && previousPower > 1e-18 && currentPower > 1e-18) {
							scoreSum += Math.hypot(cr, ci) / Math.sqrt(previousPower * currentPower);
							scoreGroups++;
						}
					}
				}
				if (sequence == 144 && scoreGroups > 0) {
					sums[iBarSsb] += scoreSum / scoreGroups;
					counts[iBarSsb]++;
				}
			}
		}
		double best = 0, second = 0;
		int bestIBar = -1, bestBursts = 0;
		for (int iBarSsb = 0; iBarSsb < 8; iBarSsb++) {
			double score = counts[iBarSsb] == 0 ? 0 : sums[iBarSsb] / counts[iBarSsb];
			if (score > best) {
				second = best;
				best = score;
				bestIBar = iBarSsb;
				bestBursts = counts[iBarSsb];
			} else if (score > second) {
				second = score;
			}
		}
		boolean confirmed = best >= 0.35 && best >= second * 1.30;
		PssSurveyCandidate result = candidate.withDmrs(confirmed, bestIBar, best, second, bestBursts);
		if (!confirmed) return result;
		NrPbchDecoder.Decoded bestPbch = NrPbchDecoder.Decoded.EMPTY;
		for (int repeat = -3; repeat <= 3; repeat++) {
			int pssAt = candidate.sample + repeat * period + candidate.sssTimingDelta;
			if (pssAt < 0 || pssAt + 3 * (SURVEY_FFT + config.cpSamples) + SURVEY_FFT > inI.length) continue;
			double[][][] symbols = new double[3][][];
			for (int symbol = 1; symbol <= 3; symbol++) {
				symbols[symbol - 1] = surveySymbol(inI, inQ,
						pssAt + symbol * (SURVEY_FFT + config.cpSamples), candidate.sample, omega,
						candidate.iqOrientation);
			}
			NrPbchDecoder.Decoded decoded = NrPbchDecoder.decodeV2(
					symbols, candidate.pci, bestIBar, candidate.centerBin);
			if (bestPbch == NrPbchDecoder.Decoded.EMPTY || decoded.crcOk || decoded.evm < bestPbch.evm) {
				bestPbch = decoded;
			}
			if (decoded.crcOk) break;
		}
		return result.withPbch(bestPbch);
	}

	private static LoadData estimateDownlinkLoad(double[] inI, double[] inQ,
			PssSurveyCandidate cell) {
		NrPdcchDecoder.Survey control = cell.pdcch;
		if (control.slot < 0 || control.usefulSample < 0) return LoadData.EMPTY;
		final int rbCount = 48, rbBins = 12, slotSamples = 15_360;
		double omega = cell.cfoHz * 2d * Math.PI / SURVEY_RATE;
		int symbols = 0;
		double[][] prbPower = new double[128][rbCount];
		for (int slotOffset = -12; slotOffset <= 12; slotOffset++) {
			int slotUseful = control.usefulSample + slotOffset * slotSamples;
			for (int symbol = 3; symbol < 14; symbol += 3) {
				int useful = slotUseful + nrSymbolUsefulOffset(symbol);
				if (useful < 0 || useful + SURVEY_FFT > inI.length) continue;
				double[][] bins = surveySymbol(inI, inQ, useful, cell.sample, omega, cell.iqOrientation);
				if (symbols >= prbPower.length) continue;
				for (int rb = 0; rb < rbCount; rb++) {
					double power = 0;
					for (int k = 0; k < rbBins; k++) {
						int bin = Math.floorMod(control.coresetBin0 + rb * rbBins + k, SURVEY_FFT);
						power += bins[0][bin] * bins[0][bin] + bins[1][bin] * bins[1][bin];
					}
					double meanPower = power / rbBins;
					prbPower[symbols][rb] = meanPower;
				}
				symbols++;
			}
		}
		int active = 0, total = symbols * rbCount;
		for (int rb = 0; rb < rbCount; rb++) {
			double[] history = new double[symbols];
			for (int symbol = 0; symbol < symbols; symbol++) history[symbol] = prbPower[symbol][rb];
			java.util.Arrays.sort(history);
			double idleFloor = history.length == 0 ? 0 : history[history.length / 4];
			double threshold = Math.max(1e-12, idleFloor * 3.5d);
			for (int symbol = 0; symbol < symbols; symbol++)
				if (prbPower[symbol][rb] > threshold) active++;
		}
		return total == 0 ? LoadData.EMPTY
				: new LoadData(true, active, total, symbols, 100d * active / total);
	}

	private static int nrSymbolUsefulOffset(int symbol) {
		return symbol * 1096 + (symbol >= 7 ? 8 : 0);
	}

	static double[][] surveySymbol(double[] inI, double[] inQ, int sample, int phaseReference,
			double omega, int iqOrientation) {
		double[] re = new double[SURVEY_FFT], im = new double[SURVEY_FFT];
		for (int n = 0; n < SURVEY_FFT; n++) {
			double phase = -omega * (sample + n - phaseReference);
			double ca = Math.cos(phase), sa = Math.sin(phase);
			double ar = inI[sample + n], ai = inQ[sample + n];
			re[n] = ar * ca - ai * sa;
			double correctedI = ar * sa + ai * ca;
			im[n] = iqOrientation > 0 ? correctedI : -correctedI;
		}
		fft(re, im, false);
		return new double[][] { re, im };
	}

	private static double[][] pbchDmrs(int pci, int iBarSsb) {
		int cinit = (1 << 11) * (iBarSsb + 1) * (pci / 4 + 1)
				+ (1 << 6) * (iBarSsb + 1) + (pci & 3);
		int[] sequence = gold(cinit, 288);
		double[][] result = new double[2][144];
		double scale = 1d / Math.sqrt(2d);
		for (int m = 0; m < 144; m++) {
			result[0][m] = (1 - 2 * sequence[2 * m]) * scale;
			result[1][m] = (1 - 2 * sequence[2 * m + 1]) * scale;
		}
		return result;
	}

	private static int[] gold(int init, int length) {
		int total = 1600 + length + 31;
		int[] x1 = new int[total], x2 = new int[total];
		x1[0] = 1;
		for (int n = 0; n < 31; n++) x2[n] = (init >>> n) & 1;
		for (int n = 0; n < 1600 + length; n++) {
			x1[n + 31] = x1[n + 3] ^ x1[n];
			x2[n + 31] = x2[n + 3] ^ x2[n + 2] ^ x2[n + 1] ^ x2[n];
		}
		int[] result = new int[length];
		for (int n = 0; n < length; n++) result[n] = x1[n + 1600] ^ x2[n + 1600];
		return result;
	}

	private static double[][] surveyBins(double[] inI, double[] inQ, int sample, int phaseReference,
			double omega, int iqOrientation, int centerBin) {
		double[] re = new double[SURVEY_FFT], im = new double[SURVEY_FFT];
		for (int n = 0; n < SURVEY_FFT; n++) {
			double phase = -omega * (sample + n - phaseReference);
			double ca = Math.cos(phase), sa = Math.sin(phase);
			double ar = inI[sample + n], ai = inQ[sample + n];
			re[n] = ar * ca - ai * sa;
			double correctedI = ar * sa + ai * ca;
			im[n] = iqOrientation > 0 ? correctedI : -correctedI;
		}
		fft(re, im, false);
		double[][] result = new double[2][PSS_LENGTH];
		for (int n = 0; n < PSS_LENGTH; n++) {
			int bin = Math.floorMod(centerBin + n - 63, SURVEY_FFT);
			result[0][n] = re[bin];
			result[1][n] = im[bin];
		}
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
			real[n] /= size;
			imag[n] /= size;
		}
	}

	private Result resultFromSurvey(PssSurvey survey) {
		if (survey.candidates.isEmpty()) return Result.empty("Searching 5G NR PSS");
		List<Candidate> candidates = new ArrayList<Candidate>();
		for (PssSurveyCandidate value : survey.candidates) {
			int rawPci = value.rawNid1 >= 0 ? 3 * value.rawNid1 + value.nid2 : -1;
			int surveyToBase = Math.max(1, value.surveySampleRateHz / BASE_RATE);
			candidates.add(new Candidate(value.pci, value.pci >= 0 ? value.rawNid1 : -1, value.nid2,
					rawPci, value.rawNid1, value.nid2, value.pssCorrelation, value.sssCorrelation,
					value.sample / surveyToBase, value.freqOffsetHz, value.iqOrientation,
					(value.surveyCpSamples + value.sssTimingDelta) / surveyToBase, value.cfoHz));
		}
		Candidate primary = candidates.get(0);
		PssSurveyCandidate surveyPrimary = survey.candidates.get(0);
		boolean detected = primary.pci >= 0;
		double quality = detected && surveyPrimary.dmrsConfirmed
				? Math.min(100, 34d * primary.pssCorrelation + 33d * primary.sssCorrelation
						+ 33d * surveyPrimary.dmrsCorrelation)
				: detected ? Math.min(90, 45d * primary.pssCorrelation + 45d * primary.sssCorrelation)
				: Math.min(45, primary.pssCorrelation * 100d);
		NrPdcchDecoder.Survey pdcch = surveyPrimary.pdcch;
		NrPdschDecoder.Decoded pdsch = pdcch.pdsch;
		if (primary.pci >= 0 && pdsch.rateMatchedLlrs.length > 0
				&& NrLdpcDecoder.supportsTransportBlock(pdsch.transportBlockBits)) {
			if (sib1SoftBuffer == null || sib1SoftBufferPci != primary.pci
					|| sib1SoftBuffer.transportBlockBits != pdsch.transportBlockBits) {
				sib1SoftBuffer = NrLdpcDecoder.softBuffer(pdsch.transportBlockBits);
				sib1SoftBufferPci = primary.pci;
			}
			if (sib1SoftBuffer != null && sib1SoftBuffer.add(pdsch.rateMatchedLlrs, pdcch.dci.rv)) {
				NrLdpcDecoder.Result combined = sib1SoftBuffer.decode();
				if (combined.crcOk) pdcch = pdcch.withPdsch(pdsch.withTransportBlock(combined));
			}
		}
		Sib1Data sib1 = pdcch.pdsch.transportBlock.crcOk
				? NrSib1Decoder.decode(pdcch.pdsch.transportBlock.payload) : Sib1Data.EMPTY;
		String state = sib1.valid ? "5G NR SIB1 decoded"
				: surveyPrimary.mib.valid && !surveyPrimary.mib.hasType0PdcchCss()
						? "5G NR MIB decoded - no SIB1 on this SSB"
				: surveyPrimary.mib.valid ? "5G NR MIB decoded"
				: detected && surveyPrimary.dmrsConfirmed ? "5G NR PCI confirmed by PBCH DM-RS"
				: detected ? "5G NR PSS + SSS decoded"
				: primary.pssCorrelation >= 0.45 && survey.candidates.get(0).periodicRepeats >= 2
						? "5G NR PSS detected" : "Possible 5G NR PSS";
		Result result = new Result(detected, primary.pci, primary.nid1, primary.nid2,
				primary.pssCorrelation, primary.sssCorrelation, primary.sample, primary.freqOffsetHz,
				primary.iqOrientation, quality, state, Collections.unmodifiableList(candidates),
				surveyPrimary.dmrsConfirmed, surveyPrimary.dmrsCorrelation,
				surveyPrimary.secondDmrsCorrelation, surveyPrimary.iBarSsb, surveyPrimary.dmrsBursts,
				surveyPrimary.mib, sib1, surveyPrimary.load, pdcch,
				surveyPrimary.ssbSubcarrierSpacingKhz);
		result.levelDbfs = surveyPrimary.levelDbfs;
		return result;
	}

	private static double[][] resample(byte[] iq, int inputSamples, int inputRate, int outputRate) {
		int outputSamples = (int)Math.floor(inputSamples * (outputRate / (double)inputRate));
		double[] re = new double[outputSamples], im = new double[outputSamples];
		if (inputRate == outputRate) {
			for (int n = 0; n < outputSamples; n++) {
				re[n] = iq[2 * n] / 128d;
				im[n] = iq[2 * n + 1] / 128d;
			}
			return new double[][] { re, im };
		}
		double ratio = inputRate / (double)outputRate;
		ResampleKernel kernel = resampleKernel(inputRate, outputRate);
		for (int n = 0; n < outputSamples; n++) {
			double position = n * ratio;
			int center = (int)Math.floor(position);
			int phase = (int)Math.round((position - center) * ResampleKernel.PHASES);
			if (phase == ResampleKernel.PHASES) {
				phase = 0;
				center++;
			}
			double sum = 0, ar = 0, ai = 0;
			double[] weights = kernel.weights[phase];
			int first = center - kernel.radius + 1;
			for (int tap = 0; tap < weights.length; tap++) {
				int k = first + tap;
				if (k < 0 || k >= inputSamples) continue;
				double w = weights[tap];
				ar += w * iq[2 * k];
				ai += w * iq[2 * k + 1];
				sum += w;
			}
			if (Math.abs(sum) > 1e-12) {
				re[n] = ar / (128d * sum);
				im[n] = ai / (128d * sum);
			}
		}
		return new double[][] { re, im };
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

	private static int[][] buildPssSequences() {
		int[][] result = new int[3][];
		for (int nid2 = 0; nid2 < 3; nid2++) result[nid2] = pssSequence(nid2);
		return result;
	}

	private static int[][][] buildSssSequences() {
		int[][][] result = new int[3][336][];
		for (int nid2 = 0; nid2 < 3; nid2++)
			for (int nid1 = 0; nid1 < 336; nid1++)
				result[nid2][nid1] = sssSequence(nid1, nid2);
		return result;
	}

	static int[] pssSequence(int nid2) {
		int[] x = new int[PSS_LENGTH];
		x[0] = 0; x[1] = 1; x[2] = 1; x[3] = 0; x[4] = 1; x[5] = 1; x[6] = 1;
		for (int i = 0; i < PSS_LENGTH - 7; i++) x[i + 7] = (x[i + 4] + x[i]) & 1;
		int[] d = new int[PSS_LENGTH];
		for (int n = 0; n < PSS_LENGTH; n++) d[n] = 1 - 2 * x[(n + 43 * nid2) % PSS_LENGTH];
		return d;
	}

	static int[] sssSequence(int nid1, int nid2) {
		int[] x0 = new int[PSS_LENGTH], x1 = new int[PSS_LENGTH];
		x0[0] = 1;
		x1[0] = 1;
		for (int i = 0; i < PSS_LENGTH - 7; i++) {
			x0[i + 7] = (x0[i + 4] + x0[i]) & 1;
			x1[i + 7] = (x1[i + 1] + x1[i]) & 1;
		}
		int m0 = 15 * (nid1 / 112) + 5 * nid2;
		int m1 = nid1 % 112;
		int[] d = new int[PSS_LENGTH];
		for (int n = 0; n < PSS_LENGTH; n++) {
			d[n] = (1 - 2 * x0[(n + m0) % PSS_LENGTH]) * (1 - 2 * x1[(n + m1) % PSS_LENGTH]);
		}
		return d;
	}

	private static final class ResampleKernel {
		static final int PHASES = 256;
		final int radius;
		final double[][] weights;
		ResampleKernel(double ratio) {
			radius = Math.max(12, (int)Math.ceil(12 * ratio));
			double cutoff = Math.min(.48, .48 / ratio);
			weights = new double[PHASES][2 * radius];
			for (int phase = 0; phase < PHASES; phase++) {
				double fraction = phase / (double)PHASES;
				for (int tap = 0; tap < 2 * radius; tap++) {
					double d = tap - radius + 1 - fraction, x = 2d * cutoff * d;
					double sinc = Math.abs(x) < 1e-12 ? 1 : Math.sin(Math.PI * x) / (Math.PI * x);
					double window = Math.abs(d) > radius ? 0 : .5 + .5 * Math.cos(Math.PI * d / radius);
					weights[phase][tap] = 2d * cutoff * sinc * window;
				}
			}
		}
	}

	private static final class SurveyConfig {
		final int ssbSubcarrierSpacingKhz, sampleRateHz, cpSamples, maxOffsetBins;
		SurveyConfig(int ssbSubcarrierSpacingKhz, int sampleRateHz, int cpSamples, int maxOffsetBins) {
			this.ssbSubcarrierSpacingKhz = ssbSubcarrierSpacingKhz;
			this.sampleRateHz = sampleRateHz;
			this.cpSamples = cpSamples;
			this.maxOffsetBins = maxOffsetBins;
		}
	}

	static final class PssSurveyCandidate {
		final int nid2, sample, freqOffsetHz, iqOrientation, periodicRepeats, centerBin;
		final int pci, rawNid1, sssTimingDelta, sssRepeats, iBarSsb, dmrsBursts;
		final int ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples;
		final double pssCorrelation, cpCorrelation, cfoHz, periodicCorrelation;
		final double sssCorrelation, secondSssCorrelation, dmrsCorrelation, secondDmrsCorrelation, pbchEvm;
		final boolean dmrsConfirmed, pbchCrcOk;
		final MibData mib;
		final NrPdcchDecoder.Survey pdcch;
		LoadData load = LoadData.EMPTY;
		double levelDbfs = Double.NaN;
		PssSurveyCandidate(int nid2, double pssCorrelation, double cpCorrelation, int sample,
				int freqOffsetHz, int iqOrientation, double cfoHz, int periodicRepeats,
				double periodicCorrelation, int centerBin, int pci, int rawNid1,
				double sssCorrelation, double secondSssCorrelation, int sssTimingDelta, int sssRepeats,
				boolean dmrsConfirmed, int iBarSsb, double dmrsCorrelation,
				double secondDmrsCorrelation, int dmrsBursts, boolean pbchCrcOk, double pbchEvm,
				MibData mib, NrPdcchDecoder.Survey pdcch,
				int ssbSubcarrierSpacingKhz, int surveySampleRateHz, int surveyCpSamples) {
			this.nid2 = nid2;
			this.pssCorrelation = pssCorrelation;
			this.cpCorrelation = cpCorrelation;
			this.sample = sample;
			this.freqOffsetHz = freqOffsetHz;
			this.iqOrientation = iqOrientation;
			this.cfoHz = cfoHz;
			this.periodicRepeats = periodicRepeats;
			this.periodicCorrelation = periodicCorrelation;
			this.centerBin = centerBin;
			this.pci = pci;
			this.rawNid1 = rawNid1;
			this.sssCorrelation = sssCorrelation;
			this.secondSssCorrelation = secondSssCorrelation;
			this.sssTimingDelta = sssTimingDelta;
			this.sssRepeats = sssRepeats;
			this.dmrsConfirmed = dmrsConfirmed;
			this.iBarSsb = iBarSsb;
			this.dmrsCorrelation = dmrsCorrelation;
			this.secondDmrsCorrelation = secondDmrsCorrelation;
			this.dmrsBursts = dmrsBursts;
			this.pbchCrcOk = pbchCrcOk;
			this.pbchEvm = pbchEvm;
			this.mib = mib;
			this.pdcch = pdcch;
			this.ssbSubcarrierSpacingKhz = ssbSubcarrierSpacingKhz;
			this.surveySampleRateHz = surveySampleRateHz;
			this.surveyCpSamples = surveyCpSamples;
		}
		PssSurveyCandidate withSampleOffset(int offset) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample + offset,
					freqOffsetHz, iqOrientation, cfoHz, periodicRepeats, periodicCorrelation,
					centerBin, pci, rawNid1, sssCorrelation, secondSssCorrelation,
					sssTimingDelta, sssRepeats, dmrsConfirmed, iBarSsb, dmrsCorrelation,
					secondDmrsCorrelation, dmrsBursts, pbchCrcOk, pbchEvm, mib, pdcch,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		/** Rebase a v2 SI capture after its IQ has been mixed to a new center. */
		PssSurveyCandidate withCenterBin(int newCenterBin, int newFreqOffsetHz) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample,
					newFreqOffsetHz, iqOrientation, cfoHz, periodicRepeats, periodicCorrelation,
					newCenterBin, pci, rawNid1, sssCorrelation, secondSssCorrelation,
					sssTimingDelta, sssRepeats, dmrsConfirmed, iBarSsb, dmrsCorrelation,
					secondDmrsCorrelation, dmrsBursts, pbchCrcOk, pbchEvm, mib, pdcch,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		PssSurveyCandidate withSsbIndex(int index) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample,
					freqOffsetHz, iqOrientation, cfoHz, periodicRepeats, periodicCorrelation,
					centerBin, pci, rawNid1, sssCorrelation, secondSssCorrelation,
					sssTimingDelta, sssRepeats, dmrsConfirmed, index, dmrsCorrelation,
					secondDmrsCorrelation, dmrsBursts, pbchCrcOk, pbchEvm, mib, pdcch,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		PssSurveyCandidate withSss(int decodedPci, int nid1, double score, double second,
				int timingDelta, int repeats) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample, freqOffsetHz,
					iqOrientation, cfoHz, periodicRepeats, periodicCorrelation, centerBin, decodedPci,
					nid1, score, second, timingDelta, repeats, false, -1, 0, 0, 0,
					false, 0, MibData.EMPTY, NrPdcchDecoder.Survey.EMPTY,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		PssSurveyCandidate withDmrs(boolean confirmed, int barSsb, double score, double second,
				int bursts) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample, freqOffsetHz,
					iqOrientation, cfoHz, periodicRepeats, periodicCorrelation, centerBin, pci,
					rawNid1, sssCorrelation, secondSssCorrelation, sssTimingDelta, sssRepeats,
					confirmed, barSsb, score, second, bursts, false, 0, MibData.EMPTY,
					NrPdcchDecoder.Survey.EMPTY,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		PssSurveyCandidate withPbch(NrPbchDecoder.Decoded decoded) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample, freqOffsetHz,
					iqOrientation, cfoHz, periodicRepeats, periodicCorrelation, centerBin, pci,
					rawNid1, sssCorrelation, secondSssCorrelation, sssTimingDelta, sssRepeats,
					dmrsConfirmed, iBarSsb, dmrsCorrelation, secondDmrsCorrelation, dmrsBursts,
					decoded.crcOk, decoded.evm, decoded.mib, pdcch,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		PssSurveyCandidate withPdcch(NrPdcchDecoder.Survey decoded) {
			return copyLevel(new PssSurveyCandidate(nid2, pssCorrelation, cpCorrelation, sample, freqOffsetHz,
					iqOrientation, cfoHz, periodicRepeats, periodicCorrelation, centerBin, pci,
					rawNid1, sssCorrelation, secondSssCorrelation, sssTimingDelta, sssRepeats,
					dmrsConfirmed, iBarSsb, dmrsCorrelation, secondDmrsCorrelation, dmrsBursts,
					pbchCrcOk, pbchEvm, mib, decoded,
					ssbSubcarrierSpacingKhz, surveySampleRateHz, surveyCpSamples));
		}
		private PssSurveyCandidate copyLevel(PssSurveyCandidate copy) {
			copy.levelDbfs = levelDbfs;
			return copy;
		}

	}

	static final class PssSurvey {
		final List<PssSurveyCandidate> candidates;
		final int cpCandidates;
		PssSurvey(List<PssSurveyCandidate> candidates, int cpCandidates) {
			this.candidates = candidates;
			this.cpCandidates = cpCandidates;
		}
	}

	static final class Candidate {
		final int pci, nid1, nid2, rawPci, rawNid1, rawNid2, sample, freqOffsetHz, iqOrientation, cpSamples;
		final double pssCorrelation, sssCorrelation, cfoHz;
		Candidate(int pci, int nid1, int nid2, int rawPci, int rawNid1, int rawNid2,
				double pssCorrelation, double sssCorrelation, int sample,
				int freqOffsetHz, int iqOrientation, int cpSamples, double cfoHz) {
			this.pci = pci;
			this.nid1 = nid1;
			this.nid2 = nid2;
			this.rawPci = rawPci;
			this.rawNid1 = rawNid1;
			this.rawNid2 = rawNid2;
			this.pssCorrelation = pssCorrelation;
			this.sssCorrelation = sssCorrelation;
			this.sample = sample;
			this.freqOffsetHz = freqOffsetHz;
			this.iqOrientation = iqOrientation;
			this.cpSamples = cpSamples;
			this.cfoHz = cfoHz;
		}
		double score() {
			return pci >= 0 ? pssCorrelation * sssCorrelation : pssCorrelation * 0.2d;
		}
	}

	static final class MibData {
		static final MibData EMPTY = new MibData(false, -1, -1, -1, -1, -1,
				false, false, false);
		final boolean valid, halfFrame, cellBarred, intraFrequencyReselection;
		final int systemFrameNumber, subcarrierSpacingCommonKhz, ssbSubcarrierOffset;
		final int dmrsTypeAPosition, pdcchConfigSib1;
		MibData(boolean valid, int systemFrameNumber, int subcarrierSpacingCommonKhz,
				int ssbSubcarrierOffset, int dmrsTypeAPosition, int pdcchConfigSib1,
				boolean halfFrame, boolean cellBarred, boolean intraFrequencyReselection) {
			this.valid = valid;
			this.systemFrameNumber = systemFrameNumber;
			this.subcarrierSpacingCommonKhz = subcarrierSpacingCommonKhz;
			this.ssbSubcarrierOffset = ssbSubcarrierOffset;
			this.dmrsTypeAPosition = dmrsTypeAPosition;
			this.pdcchConfigSib1 = pdcchConfigSib1;
			this.halfFrame = halfFrame;
			this.cellBarred = cellBarred;
			this.intraFrequencyReselection = intraFrequencyReselection;
		}
		/** TS 38.213 clause 4.1: FR1 kSSB values 24..31 signal no local Type-0 CSS. */
		boolean hasType0PdcchCss() {
			return valid && ssbSubcarrierOffset >= 0 && ssbSubcarrierOffset < 24;
		}
	}

	static final class Sib1Data {
		static final Sib1Data EMPTY = new Sib1Data(false, Collections.<String>emptyList(), -1L, -1,
				Collections.<Integer>emptyList(), Collections.<String>emptyList(), -1, -1, -1, -1,
				-1, -1, -1, -1, -1, "", -1, -1, -1, -1);
		final boolean valid;
		final List<String> plmns;
		final long cellIdentity;
		final int trackingAreaCode;
		final List<Integer> frequencyBands;
		final List<String> schedules;
		final int siWindowSlots, carrierBandwidthRb, carrierScsKhz, channelBandwidthMhz;
		final int initialBwpRb, initialBwpScsKhz, offsetToPointA;
		final int modificationPeriodCoefficient, pagingCycleFrames, pagingFrameOffset;
		final int pagingOccasions, otherSiSearchSpace, pagingSearchSpace;
		final String pagingFrameOffsetType;
		Sib1Data(boolean valid, List<String> plmns, long cellIdentity, int trackingAreaCode,
				List<Integer> frequencyBands, List<String> schedules, int siWindowSlots,
				int carrierBandwidthRb, int carrierScsKhz, int channelBandwidthMhz,
				int initialBwpRb, int initialBwpScsKhz, int offsetToPointA,
				int modificationPeriodCoefficient, int pagingCycleFrames,
				String pagingFrameOffsetType, int pagingFrameOffset, int pagingOccasions,
				int otherSiSearchSpace, int pagingSearchSpace) {
			this.valid = valid;
			this.plmns = Collections.unmodifiableList(new ArrayList<String>(plmns));
			this.cellIdentity = cellIdentity;
			this.trackingAreaCode = trackingAreaCode;
			this.frequencyBands = Collections.unmodifiableList(new ArrayList<Integer>(frequencyBands));
			this.schedules = Collections.unmodifiableList(new ArrayList<String>(schedules));
			this.siWindowSlots = siWindowSlots;
			this.carrierBandwidthRb = carrierBandwidthRb;
			this.carrierScsKhz = carrierScsKhz;
			this.channelBandwidthMhz = channelBandwidthMhz;
			this.initialBwpRb = initialBwpRb;
			this.initialBwpScsKhz = initialBwpScsKhz;
			this.offsetToPointA = offsetToPointA;
			this.modificationPeriodCoefficient = modificationPeriodCoefficient;
			this.pagingCycleFrames = pagingCycleFrames;
			this.pagingFrameOffsetType = pagingFrameOffsetType;
			this.pagingFrameOffset = pagingFrameOffset;
			this.pagingOccasions = pagingOccasions;
			this.otherSiSearchSpace = otherSiSearchSpace;
			this.pagingSearchSpace = pagingSearchSpace;
		}
	}

	static final class LoadData {
		static final LoadData EMPTY = new LoadData(false, 0, 0, 0, 0);
		final boolean valid;
		final int activePrbSamples, totalPrbSamples, symbols;
		final double percent;
		LoadData(boolean valid, int activePrbSamples, int totalPrbSamples, int symbols, double percent) {
			this.valid = valid;
			this.activePrbSamples = activePrbSamples;
			this.totalPrbSamples = totalPrbSamples;
			this.symbols = symbols;
			this.percent = percent;
		}
	}

	static final class Result {
		final boolean detected;
		double levelDbfs = Double.NaN;
		final int pci, nid1, nid2, sample, freqOffsetHz, iqOrientation;
		final int iBarSsb, dmrsBursts;
		final double pssCorrelation, sssCorrelation, quality, dmrsCorrelation, secondDmrsCorrelation;
		final boolean dmrsConfirmed;
		final MibData mib;
		final Sib1Data sib1;
		final LoadData load;
		final NrPdcchDecoder.Survey pdcch;
		final int ssbSubcarrierSpacingKhz;
		final String state;
		final List<Candidate> candidates;
		Result(boolean detected, int pci, int nid1, int nid2, double pssCorrelation, double sssCorrelation,
				int sample, int freqOffsetHz, int iqOrientation, double quality, String state,
				List<Candidate> candidates, boolean dmrsConfirmed, double dmrsCorrelation,
				double secondDmrsCorrelation, int iBarSsb, int dmrsBursts, MibData mib, Sib1Data sib1,
				LoadData load, NrPdcchDecoder.Survey pdcch, int ssbSubcarrierSpacingKhz) {
			this.detected = detected;
			this.pci = pci;
			this.nid1 = nid1;
			this.nid2 = nid2;
			this.pssCorrelation = pssCorrelation;
			this.sssCorrelation = sssCorrelation;
			this.sample = sample;
			this.freqOffsetHz = freqOffsetHz;
			this.iqOrientation = iqOrientation;
			this.quality = quality;
			this.state = state;
			this.candidates = candidates;
			this.dmrsConfirmed = dmrsConfirmed;
			this.dmrsCorrelation = dmrsCorrelation;
			this.secondDmrsCorrelation = secondDmrsCorrelation;
			this.iBarSsb = iBarSsb;
			this.dmrsBursts = dmrsBursts;
			this.mib = mib;
			this.sib1 = sib1;
			this.load = load == null ? LoadData.EMPTY : load;
			this.pdcch = pdcch == null ? NrPdcchDecoder.Survey.EMPTY : pdcch;
			this.ssbSubcarrierSpacingKhz = ssbSubcarrierSpacingKhz;
		}
		static Result empty(String state) {
			return new Result(false, -1, -1, -1, 0, 0, -1, 0, 1, 0, state,
					Collections.<Candidate>emptyList(), false, 0, 0, -1, 0, MibData.EMPTY, Sib1Data.EMPTY,
					LoadData.EMPTY, NrPdcchDecoder.Survey.EMPTY, 0);
		}
		Result withSystemInformation(MibData decodedMib, Sib1Data decodedSib1) {
			return withMeasurements(decodedMib, decodedSib1, load);
		}
		Result withMeasurements(MibData decodedMib, Sib1Data decodedSib1, LoadData decodedLoad) {
			Result result = new Result(detected, pci, nid1, nid2, pssCorrelation, sssCorrelation, sample,
					freqOffsetHz, iqOrientation, quality, state, candidates, dmrsConfirmed,
					dmrsCorrelation, secondDmrsCorrelation, iBarSsb, dmrsBursts,
					decodedMib == null ? MibData.EMPTY : decodedMib,
					decodedSib1 == null ? Sib1Data.EMPTY : decodedSib1,
					decodedLoad == null ? LoadData.EMPTY : decodedLoad, pdcch,
					ssbSubcarrierSpacingKhz);
			result.levelDbfs = levelDbfs;
			return result;
		}
	}
}
