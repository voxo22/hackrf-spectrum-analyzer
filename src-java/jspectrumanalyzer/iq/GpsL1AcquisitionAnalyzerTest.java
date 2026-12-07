package jspectrumanalyzer.iq;

import java.util.Random;

/** Deterministic checks for long-window weak-signal confirmation. */
public final class GpsL1AcquisitionAnalyzerTest {
	public static void main(String[] args) {
		int sampleRateHz = 2_600_000, milliseconds = 64, prn = 7, dopplerHz = 1_500, codeOffset = 173;
		byte[] weakIq = signal(sampleRateHz, milliseconds, prn, dopplerHz, codeOffset, 3d, 20d, 0x47505332L);
		GpsL1SignalAnalyzer.Result improved = new GpsL1AcquisitionAnalyzer().analyze(
				GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, sampleRateHz, weakIq, weakIq.length);
		GpsL1SignalAnalyzer.Satellite acquired = find(improved, prn);
		if (acquired == null || !acquired.acquired || !acquired.trackingLocked || acquired.trackingMilliseconds < 32)
			throw new AssertionError("Weak-signal acquisition did not confirm PRN " + prn + ": " + improved.state + " / " + candidates(improved));

		byte[] faintIq = signal(sampleRateHz, milliseconds, prn, dopplerHz, codeOffset,
				2.2d, 20d, 0x384d534143514cL);
		GpsL1SignalAnalyzer.Result faint = new GpsL1AcquisitionAnalyzer().analyze(
				GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, sampleRateHz, faintIq, faintIq.length);
		GpsL1SignalAnalyzer.Satellite faintAcquired = find(faint, prn);
		if (faintAcquired == null || !faintAcquired.acquired || !faintAcquired.trackingLocked)
			throw new AssertionError("Eight-period acquisition did not recover faint PRN " + prn
					+ ": " + faint.state + " / " + candidates(faint));

		byte[] noiseIq = signal(sampleRateHz, milliseconds, prn, dopplerHz, codeOffset, 0d, 20d, 0x4e4f495345L);
		GpsL1SignalAnalyzer.Result noise = new GpsL1AcquisitionAnalyzer().analyze(
				GpsL1AcquisitionAnalyzer.L1_FREQUENCY_HZ, sampleRateHz, noiseIq, noiseIq.length);
		if (noise.acquiredCount != 0)
			throw new AssertionError("Weak-signal acquisition accepted noise as GPS: " + noise.state + " / " + candidates(noise));
		System.out.println("GPS L1 weak-signal confirmation test passed: PRN " + prn);
	}

	private static GpsL1SignalAnalyzer.Satellite find(GpsL1SignalAnalyzer.Result result, int prn) {
		for (GpsL1SignalAnalyzer.Satellite satellite : result.candidates)
			if (satellite.prn == prn) return satellite;
		return null;
	}

	private static String candidates(GpsL1SignalAnalyzer.Result result) {
		StringBuilder text = new StringBuilder();
		for (GpsL1SignalAnalyzer.Satellite satellite : result.satellites)
			text.append(satellite.prn).append('/').append(satellite.coherence).append('/')
					.append(satellite.trackingStability).append('/').append(satellite.trackingLocked).append(' ');
		return text.toString();
	}

	private static byte[] signal(int rate, int milliseconds, int prn, int dopplerHz, int codeOffset,
			double amplitude, double noiseDeviation, long seed) {
		int samplesPerMs = rate / 1000, samples = samplesPerMs * milliseconds;
		int[] code = GpsL1AcquisitionAnalyzer.caCode(prn);
		byte[] iq = new byte[samples * 2];
		Random random = new Random(seed);
		for (int n = 0; n < samples; n++) {
			int inMillisecond = n % samplesPerMs;
			int chip = ((int) ((long) inMillisecond * 1_023_000L / rate) + codeOffset) % 1023;
			double navSign = (n / (samplesPerMs * 20)) % 2 == 0 ? 1d : -1d;
			double phase = 2d * Math.PI * dopplerHz * n / rate;
			double value = amplitude * navSign * code[chip];
			iq[n * 2] = quantize(value * Math.cos(phase) + noiseDeviation * random.nextGaussian());
			iq[n * 2 + 1] = quantize(value * Math.sin(phase) + noiseDeviation * random.nextGaussian());
		}
		return iq;
	}

	private static byte quantize(double value) {
		return (byte) Math.max(-127, Math.min(127, Math.round(value)));
	}
}
