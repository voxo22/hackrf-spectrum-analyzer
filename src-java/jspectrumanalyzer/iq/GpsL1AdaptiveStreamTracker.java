package jspectrumanalyzer.iq;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Iterator;

/**
 * Keeps code/carrier prompt correlations continuous between coarse acquisition
 * runs.  Each channel tests all twenty possible LNAV (50 bit/s) bit phases;
 * only a complete preamble plus all LNAV parity words promotes it to decoded.
 */
final class GpsL1AdaptiveStreamTracker {
	private static final int MAX_TRACKED_CHANNELS = 12;
	private static final int LOST_CHANNEL_SECONDS = 120;
	private static final long MAX_TIMING_ANCHOR_AGE_MILLIS = 300_000L;
	private static final long MAX_CACHED_EPHEMERIS_AGE_MILLIS = 14_400_000L;
	private final Map<Integer, Channel> channels = new HashMap<Integer, Channel>();
	private long centerFrequencyHz = Long.MIN_VALUE;
	private int sampleRateHz;
	private long samplesSeen;

	synchronized void reset() { channels.clear(); centerFrequencyHz = Long.MIN_VALUE; sampleRateHz = 0; samplesSeen = 0L; }

	synchronized void accept(long centerHz, int rateHz, byte[] iq, int length) {
		if (iq == null || length < 2 || rateHz <= 0) return;
		if (centerHz != centerFrequencyHz || rateHz != sampleRateHz) {
			channels.clear(); centerFrequencyHz = centerHz; sampleRateHz = rateHz; samplesSeen = 0L;
		}
		int samples = (length & ~1) / 2;
		for (Channel channel : channels.values()) channel.accept(iq, samples, samplesSeen);
		samplesSeen += samples;
	}

	/** Adds only channels whose short prompt verification passed in acquisition. */
	synchronized void updateAcquisition(long centerHz, int rateHz, List<GpsL1SignalAnalyzer.Satellite> satellites) {
		if (centerHz != centerFrequencyHz || rateHz != sampleRateHz || satellites == null) return;
		int samplesPerMs = (int) Math.round(rateHz / 1000d);
		long lastMsStart = samplesSeen - samplesPerMs;
		if (lastMsStart < 0) return;
		for (GpsL1SignalAnalyzer.Satellite satellite : satellites) {
			Channel channel = channels.get(Integer.valueOf(satellite.prn));
			if (channel != null && satellite.acquired && satellite.trackingLocked) channel.lastAcquiredSample = samplesSeen;
		}
		Iterator<Channel> iterator = channels.values().iterator();
		while (iterator.hasNext()) {
			Channel channel = iterator.next();
			if (samplesSeen - channel.lastAcquiredSample > (long) rateHz * LOST_CHANNEL_SECONDS
					&& (!channel.latestNav.valid || channel.milliseconds - channel.lastNavMilliseconds > LOST_CHANNEL_SECONDS * 1000L))
				iterator.remove();
		}
		for (GpsL1SignalAnalyzer.Satellite satellite : satellites) {
			if (!satellite.acquired || !satellite.trackingLocked) continue;
			double preciseSamples = satellite.codePhaseChips * rateHz / 1_023_000d;
			double phaseAtStreamStart = (preciseSamples - (lastMsStart % samplesPerMs) + samplesPerMs) % samplesPerMs;
			Channel channel = channels.get(Integer.valueOf(satellite.prn));
			if (channel == null) {
				if (channels.size() < MAX_TRACKED_CHANNELS)
					channels.put(Integer.valueOf(satellite.prn), new Channel(satellite.prn, satellite.dopplerHz, phaseAtStreamStart, rateHz, samplesSeen));
			} else {
				channel.correct(phaseAtStreamStart, satellite.dopplerHz);
			}
		}
	}

	synchronized String navState(int prn) {
		Channel channel = channels.get(Integer.valueOf(prn));
		if (channel == null) return "Not tracked";
		if (!channel.carrierLocked) return "Carrier pull-in";
		GpsL1LnavDecoder.Result result = channel.latestNav;
		if (result.valid && channel.milliseconds - channel.lastNavMilliseconds <= 90_000L) return "LNAV SF " + result.subframeId;
		return channel.milliseconds < 20 ? "Timing" : "Collecting";
	}

	synchronized GpsL1NavigationData.Snapshot navigation(int prn) {
		Channel channel = channels.get(Integer.valueOf(prn));
		return channel == null ? null : channel.navigationSnapshot();
	}

	/** Snapshot all code clocks at one common input sample epoch. */
	synchronized List<GpsL1StreamTracker.Observation> observations() {
		List<GpsL1StreamTracker.Observation> result = new ArrayList<GpsL1StreamTracker.Observation>();
		double receptionSeconds = sampleRateHz <= 0 ? 0d : samplesSeen / (double) sampleRateHz;
		for (Channel channel : channels.values()) {
			GpsL1NavigationData.Snapshot navigation = channel.navigationSnapshot();
			if (navigation.ephemeris == null || navigation.healthCode != 0 || !channel.codeEpochAligned) continue;
			int best = -1;
			for (int phase = 0; phase < 20; phase++) {
				if (channel.anchorNav[phase] == null
						|| channel.milliseconds + channel.rangeEpochAdjustment - channel.anchorEpoch[phase] > MAX_TIMING_ANCHOR_AGE_MILLIS) continue;
				if (best < 0 || channel.bitQuality[phase] > channel.bitQuality[best]) best = phase;
			}
			if (best < 0 || channel.bitQuality[best] < .35d) continue;
			double elapsedCodeMs = channel.milliseconds + channel.rangeEpochAdjustment - channel.anchorEpoch[best]
					+ channel.codePhaseChips / 1023d;
			double satelliteTime = channel.anchorNav[best].timeOfWeekSeconds + elapsedCodeMs * .001d;
			result.add(new GpsL1StreamTracker.Observation(channel.prn, satelliteTime, receptionSeconds,
					channel.bitQuality[best], best, navigation.ephemeris, navigation.utc));
		}
		return result;
	}

	synchronized int decodedCount() {
		int count = 0; for (Channel channel : channels.values())
			if (channel.latestNav.valid && channel.milliseconds - channel.lastNavMilliseconds <= 90_000L) count++;
		return count;
	}

	synchronized int activeChannelCount() { return channels.size(); }

	/** Package-private loop snapshot used by the deterministic tracking test. */
	synchronized TrackingState trackingState(int prn) {
		Channel channel = channels.get(Integer.valueOf(prn));
		return channel == null ? null : new TrackingState(channel.carrierLocked, channel.carrierDopplerHz,
				channel.dllIntegralChipsPerSecond, channel.lastDllError, channel.milliseconds);
	}

	static final class TrackingState {
		final boolean carrierLocked;
		final double dopplerHz, codeRateCorrectionChipsPerSecond, dllError;
		final long milliseconds;
		TrackingState(boolean carrierLocked, double dopplerHz, double codeRateCorrectionChipsPerSecond,
				double dllError, long milliseconds) {
			this.carrierLocked = carrierLocked; this.dopplerHz = dopplerHz;
			this.codeRateCorrectionChipsPerSecond = codeRateCorrectionChipsPerSecond;
			this.dllError = dllError; this.milliseconds = milliseconds;
		}
	}

	private static final class Channel {
		private static final double GPS_L1_HZ = 1_575_420_000d;
		private static final double LOOP_SECONDS = .001d;
		private static final double LOOP_DAMPING = .707d;
		final int prn, sampleRateHz, samplesPerMs;
		double codePhaseChips, codePhaseStep;
		double dllIntegralChipsPerSecond, dllRateChipsPerSecond, lastDllError;
		long lastCodeCorrectionSample, lastCalibrationSample;
		final int[] code;
		final GpsL1LnavDecoder[] bitDecoders = new GpsL1LnavDecoder[20];
		final GpsL1LnavDecoder.Result[] processedNav = new GpsL1LnavDecoder.Result[20];
		final GpsL1LnavDecoder.Result[] anchorNav = new GpsL1LnavDecoder.Result[20];
		final long[] anchorEpoch = new long[20];
		final GpsL1NavigationData navigation = new GpsL1NavigationData();
		GpsL1NavigationData.Snapshot lastCompleteNavigation;
		long lastCompleteNavigationMilliseconds;
		final double[] bitSums = new double[20];
		final double[] bitAbsoluteSums = new double[20], bitQuality = new double[20];
		final int[] bitCounts = new int[20];
		double oscillatorRe, oscillatorIm, oscillatorStepRe, oscillatorStepIm;
		double carrierDopplerHz, pllBaseDopplerHz, pllIntegral, fllErrorHz = 1_000d;
		long pullInEpochs;
		boolean carrierLocked;
		double previousPromptRe, previousPromptIm;
		boolean havePrompt, codeEpochAligned;
		long milliseconds, lastNavMilliseconds, rangeEpochAdjustment, lastAcquiredSample;
		double promptRe, promptIm, earlyRe, earlyIm, lateRe, lateIm;
		GpsL1LnavDecoder.Result latestNav = GpsL1LnavDecoder.Result.waiting();

		Channel(int prn, int dopplerHz, double codeOffsetSamples, int sampleRateHz, long firstSample) {
			this.prn = prn; this.sampleRateHz = sampleRateHz; this.samplesPerMs = (int) Math.round(sampleRateHz / 1000d);
			code = GpsL1AcquisitionAnalyzer.caCode(prn);
			carrierDopplerHz = pllBaseDopplerHz = dopplerHz;
			updateCodePhaseStep();
			codePhaseChips = phaseForSample(firstSample, codeOffsetSamples);
			lastCodeCorrectionSample = lastCalibrationSample = lastAcquiredSample = firstSample;
			for (int phase = 0; phase < bitDecoders.length; phase++) bitDecoders[phase] = new GpsL1LnavDecoder();
			double step = -2d * Math.PI * carrierDopplerHz / sampleRateHz;
			updateOscillatorStep();
			double start = step * firstSample;
			oscillatorRe = Math.cos(start); oscillatorIm = Math.sin(start);
		}

		void correct(double correctedCodeOffsetSamples, int correctedDopplerHz) {
			/* The FFT acquisition measures code phase at the current stream end.
			 * It corrects both the phase and, very gently, the code-NCO frequency;
			 * this accommodates sample-clock ppm error without breaking 1 ms epochs. */
			double desiredPhase = phaseForSample(lastCodeCorrectionSample, correctedCodeOffsetSamples);
			double error = signedChipError(desiredPhase - codePhaseChips);
			double correctedPhase = codePhaseChips + .35d * error;
			/* A fractional correction can cross a code-epoch boundary between
			 * input samples. Preserve the corresponding integer millisecond in
			 * the ranging clock instead of introducing a 300 km jump. */
			if (correctedPhase >= 1023d) rangeEpochAdjustment++;
			else if (correctedPhase < 0d) rangeEpochAdjustment--;
			codePhaseChips = wrapChips(correctedPhase);
			long elapsed = Math.max(1L, lastCodeCorrectionSample - lastCalibrationSample);
			lastCalibrationSample = lastCodeCorrectionSample;
			dllIntegralChipsPerSecond = clamp(dllIntegralChipsPerSecond
					+ .03d * error * sampleRateHz / elapsed, -500d, 500d);
			double carrierGain = carrierLocked ? .08d : .35d;
			double carrierCorrection = carrierGain * (correctedDopplerHz - carrierDopplerHz);
			carrierDopplerHz += carrierCorrection;
			pllBaseDopplerHz += carrierCorrection;
			updateOscillatorStep(); updateCodePhaseStep();
		}

		void accept(byte[] iq, int samples, long firstSample) {
			for (int n = 0; n < samples; n++) {
				int chip = chipAt(codePhaseChips);
				if (!codeEpochAligned) {
					advanceOscillator(); if (advanceCodePhase()) { codeEpochAligned = true; clearPrompt(); }
					continue;
				}
				double i = iq[n * 2], q = iq[n * 2 + 1];
				double mixedRe = i * oscillatorRe - q * oscillatorIm, mixedIm = i * oscillatorIm + q * oscillatorRe;
				double promptValue = code[chip];
				double earlyValue = replicaAt(codePhaseChips + .5d), lateValue = replicaAt(codePhaseChips - .5d);
				promptRe += promptValue * mixedRe; promptIm += promptValue * mixedIm;
				earlyRe += earlyValue * mixedRe; earlyIm += earlyValue * mixedIm;
				lateRe += lateValue * mixedRe; lateIm += lateValue * mixedIm;
				advanceOscillator();
				if (advanceCodePhase()) finishMillisecond();
			}
			lastCodeCorrectionSample = firstSample + samples;
		}

		private double phaseForSample(long sample, double codeOffsetSamples) {
			double phaseSample = ((sample % samplesPerMs) + codeOffsetSamples) % samplesPerMs;
			if (phaseSample < 0d) phaseSample += samplesPerMs;
			return phaseSample * 1_023_000d / sampleRateHz;
		}

		GpsL1NavigationData.Snapshot navigationSnapshot() {
			GpsL1NavigationData.Snapshot fresh = navigation.snapshot(milliseconds);
			if (fresh.ephemeris != null) {
				lastCompleteNavigation = fresh; lastCompleteNavigationMilliseconds = milliseconds;
				return fresh;
			}
			if (lastCompleteNavigation == null
					|| milliseconds - lastCompleteNavigationMilliseconds > MAX_CACHED_EPHEMERIS_AGE_MILLIS) return fresh;
			/* A decoded broadcast ephemeris remains useful far longer than the
			 * 90 s collection freshness window.  Keep the last internally coherent
			 * SF1/SF2/SF3 set while new subframes are incomplete or temporarily lost. */
			return new GpsL1NavigationData.Snapshot(lastCompleteNavigation.healthCode,
					Math.max(fresh.subframeCount, lastCompleteNavigation.subframeCount), false, false,
					lastCompleteNavigation.ephemeris, fresh.utc != null ? fresh.utc : lastCompleteNavigation.utc);
		}

		private static double wrapChips(double value) {
			while (value >= 1023d) value -= 1023d;
			while (value < 0d) value += 1023d;
			return value;
		}

		private static double signedChipError(double value) {
			while (value > 511.5d) value -= 1023d;
			while (value < -511.5d) value += 1023d;
			return value;
		}

		private int chipAt(double phase) { return Math.min(1022, Math.max(0, (int) phase)); }

		private double replicaAt(double phase) {
			double wrapped = phase;
			if (wrapped >= 1023d) wrapped -= 1023d;
			else if (wrapped < 0d) wrapped += 1023d;
			int first = (int) wrapped, second = first == 1022 ? 0 : first + 1;
			double fraction = wrapped - first;
			return code[first] * (1d - fraction) + code[second] * fraction;
		}

		private boolean advanceCodePhase() {
			codePhaseChips += codePhaseStep;
			if (codePhaseChips < 1023d) return false;
			codePhaseChips -= 1023d; return true;
		}

		private void advanceOscillator() {
			double nextRe = oscillatorRe * oscillatorStepRe - oscillatorIm * oscillatorStepIm;
			oscillatorIm = oscillatorRe * oscillatorStepIm + oscillatorIm * oscillatorStepRe;
			oscillatorRe = nextRe;
		}

		private void finishMillisecond() {
			if (!havePrompt) havePrompt = true;
			else if (!carrierLocked) {
				/* FLL pull-in: cross/dot of consecutive prompts is insensitive to
				 * the 180 degree LNAV data transitions.  atan deliberately keeps the
				 * discriminator in its unambiguous +/-250 Hz range. */
				double cross = previousPromptRe * promptIm - promptRe * previousPromptIm;
				double dot = previousPromptRe * promptRe + previousPromptIm * promptIm;
				double frequencyError = Math.atan(cross / (Math.abs(dot) < 1e-12d ? 1e-12d : dot))
						/ (2d * Math.PI * LOOP_SECONDS);
				carrierDopplerHz += .12d * frequencyError;
				fllErrorHz = pullInEpochs == 0 ? frequencyError : fllErrorHz + .02d * (frequencyError - fllErrorHz);
				pullInEpochs++;
				if ((pullInEpochs >= 200 && Math.abs(fllErrorHz) < 12d) || pullInEpochs >= 1200) {
					carrierLocked = true; pllBaseDopplerHz = carrierDopplerHz; pllIntegral = 0d;
				}
			} else {
				/* Second-order 15 Hz Costas PLL.  Folding the prompt angle by pi
				 * removes the unknown BPSK navigation-data sign. */
				double error = Math.atan2(promptIm, promptRe);
				if (error > Math.PI / 2d) error -= Math.PI;
				else if (error < -Math.PI / 2d) error += Math.PI;
				double naturalFrequency = 15d / .53d;
				pllIntegral += naturalFrequency * naturalFrequency * LOOP_SECONDS * error;
				carrierDopplerHz = pllBaseDopplerHz
						+ (pllIntegral + 2d * LOOP_DAMPING * naturalFrequency * error) / (2d * Math.PI);
			}
			updateOscillatorStep();
			double earlyMagnitude = Math.hypot(earlyRe, earlyIm), lateMagnitude = Math.hypot(lateRe, lateIm);
			lastDllError = earlyMagnitude + lateMagnitude <= 1e-12d ? 0d
					: (earlyMagnitude - lateMagnitude) / (earlyMagnitude + lateMagnitude);
			double dllBandwidth = milliseconds < 400 ? 15d : milliseconds < 2000 ? 5d : 1.2d;
			double dllNaturalFrequency = dllBandwidth / .53d;
			double codeErrorChips = .5d * lastDllError;
			dllIntegralChipsPerSecond = clamp(dllIntegralChipsPerSecond
					+ dllNaturalFrequency * dllNaturalFrequency * LOOP_SECONDS * codeErrorChips, -500d, 500d);
			dllRateChipsPerSecond = clamp(dllIntegralChipsPerSecond
					+ 2d * LOOP_DAMPING * dllNaturalFrequency * codeErrorChips, -500d, 500d);
			updateCodePhaseStep();
			double soft = promptRe;
			int phase = (int) (milliseconds % 20L);
			for (int hypothesis = 0; carrierLocked && hypothesis < 20; hypothesis++) {
				int bitPosition = (phase + 20 - hypothesis) % 20;
				if (bitPosition == 0) { bitSums[hypothesis] = 0d; bitAbsoluteSums[hypothesis] = 0d; bitCounts[hypothesis] = 0; }
				bitSums[hypothesis] += soft; bitAbsoluteSums[hypothesis] += Math.abs(soft); bitCounts[hypothesis]++;
				if (bitPosition == 19 && bitCounts[hypothesis] == 20) {
					double quality = Math.abs(bitSums[hypothesis]) / Math.max(1d, bitAbsoluteSums[hypothesis]);
					bitQuality[hypothesis] += .02d * (quality - bitQuality[hypothesis]);
					bitDecoders[hypothesis].acceptBit(bitSums[hypothesis] >= 0d ? 1 : 0);
					GpsL1LnavDecoder.Result result = bitDecoders[hypothesis].result();
					if (result.valid && result != processedNav[hypothesis]) {
						processedNav[hypothesis] = result; latestNav = result; lastNavMilliseconds = milliseconds;
						anchorNav[hypothesis] = result; anchorEpoch[hypothesis] = milliseconds + 1 + rangeEpochAdjustment;
						navigation.accept(result, milliseconds);
					}
				}
			}
			previousPromptRe = promptRe; previousPromptIm = promptIm;
			clearPrompt(); milliseconds++;
		}

		private void updateOscillatorStep() {
			double step = -2d * Math.PI * carrierDopplerHz / sampleRateHz;
			oscillatorStepRe = Math.cos(step); oscillatorStepIm = Math.sin(step);
			double magnitude = Math.hypot(oscillatorRe, oscillatorIm);
			if (magnitude > 1e-12d) { oscillatorRe /= magnitude; oscillatorIm /= magnitude; }
		}

		private void updateCodePhaseStep() {
			double carrierAiding = carrierDopplerHz * 1_023_000d / GPS_L1_HZ;
			codePhaseStep = (1_023_000d + carrierAiding + dllRateChipsPerSecond) / sampleRateHz;
		}

		private static double clamp(double value, double minimum, double maximum) {
			return Math.max(minimum, Math.min(maximum, value));
		}

		private void clearPrompt() {
			promptRe = promptIm = earlyRe = earlyIm = lateRe = lateIm = 0d;
		}
	}
}
