package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Carrier and code loops must converge from realistic acquisition errors. */
public final class GpsL1AdaptiveStreamTrackerTest {
	public static void main(String[] args) {
		int rate = 2_600_000, samplesPerMs = rate / 1000, prn = 7;
		int acquisitionDopplerHz = 1_500, actualDopplerHz = 1_720;
		double codeOffsetChips = 173d, clockCodeErrorHz = 35d;
		double actualCodeRate = 1_023_000d + clockCodeErrorHz;
		GpsL1AdaptiveStreamTracker tracker = new GpsL1AdaptiveStreamTracker();
		long firstSamples = 64L * samplesPerMs;
		byte[] initial = signal(rate, 0L, firstSamples, prn, actualDopplerHz, actualCodeRate,
				codeOffsetChips, 35d, 5d, 0x4c4f4f50L);
		tracker.accept(GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, rate, initial, initial.length);
		double acquisitionPhaseChips = wrapChips(codeOffsetChips
				+ (firstSamples - samplesPerMs) * actualCodeRate / rate);
		int acquisitionPhaseSamples = (int) Math.round(acquisitionPhaseChips * rate / 1_023_000d);
		GpsL1SignalAnalyzer.Satellite acquired = new GpsL1SignalAnalyzer.Satellite(prn,
				acquisitionDopplerHz, acquisitionDopplerHz, acquisitionPhaseSamples, acquisitionPhaseChips,
				20d, .2d, 38d, 64, .8d, true, true);
		tracker.updateAcquisition(GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, rate,
				Collections.singletonList(acquired));

		long sample = firstSamples;
		for (int block = 0; block < 90; block++) {
			long blockSamples = 20L * samplesPerMs;
			byte[] iq = signal(rate, sample, blockSamples, prn, actualDopplerHz, actualCodeRate,
					codeOffsetChips, 35d, 5d, 0x4c4f4f50L + block + 1);
			tracker.accept(GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, rate, iq, iq.length);
			sample += blockSamples;
		}
		GpsL1AdaptiveStreamTracker.TrackingState state = tracker.trackingState(prn);
		if (state == null || !state.carrierLocked)
			throw new AssertionError("Carrier loop did not lock");
		if (Math.abs(state.dopplerHz - actualDopplerHz) > 15d)
			throw new AssertionError("Carrier loop did not converge: " + state.dopplerHz + " Hz");
		double expectedCodeCorrection = clockCodeErrorHz
				- actualDopplerHz * 1_023_000d / GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ;
		if (Math.abs(state.codeRateCorrectionChipsPerSecond - expectedCodeCorrection) > 12d)
			throw new AssertionError("DLL did not learn sample-clock error: "
					+ state.codeRateCorrectionChipsPerSecond + " chips/s, expected " + expectedCodeCorrection);
		if (Math.abs(state.dllError) > .25d)
			throw new AssertionError("DLL remains off-centre: " + state.dllError);
		if (state.milliseconds < 1_700L)
			throw new AssertionError("Tracking epochs were lost: " + state.milliseconds);
		List<GpsL1SignalAnalyzer.Satellite> visible = new ArrayList<GpsL1SignalAnalyzer.Satellite>();
		for (int visiblePrn = 1; visiblePrn <= 12; visiblePrn++)
			visible.add(new GpsL1SignalAnalyzer.Satellite(visiblePrn, acquisitionDopplerHz,
					acquisitionDopplerHz, 0, 0d, 20d, .2d, 38d, 64, .8d, true, true));
		tracker.updateAcquisition(GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, rate, visible);
		if (tracker.activeChannelCount() != 12)
			throw new AssertionError("GPS must track 12 simultaneous channels, got " + tracker.activeChannelCount());
		System.out.println("GPS L1 FLL/PLL and E/P/L DLL convergence test passed");
	}

	private static byte[] signal(int rate, long firstSample, long samples, int prn, int dopplerHz,
			double codeRate, double codeOffset, double amplitude, double noiseDeviation, long seed) {
		int[] code = GpsL1AcquisitionAnalyzer.caCode(prn);
		byte[] iq = new byte[(int) samples * 2];
		Random random = new Random(seed);
		for (int index = 0; index < samples; index++) {
			long absoluteSample = firstSample + index;
			double codePhase = codeOffset + absoluteSample * codeRate / rate;
			int chip = (int) Math.floor(codePhase - Math.floor(codePhase / 1023d) * 1023d);
			double navSign = (absoluteSample / (rate / 50)) % 2L == 0L ? 1d : -1d;
			double carrierPhase = 2d * Math.PI * dopplerHz * absoluteSample / rate;
			double value = amplitude * navSign * code[chip];
			iq[index * 2] = quantize(value * Math.cos(carrierPhase) + noiseDeviation * random.nextGaussian());
			iq[index * 2 + 1] = quantize(value * Math.sin(carrierPhase) + noiseDeviation * random.nextGaussian());
		}
		return iq;
	}

	private static double wrapChips(double value) {
		return value - Math.floor(value / 1023d) * 1023d;
	}

	private static byte quantize(double value) {
		return (byte) Math.max(-127, Math.min(127, Math.round(value)));
	}
}
