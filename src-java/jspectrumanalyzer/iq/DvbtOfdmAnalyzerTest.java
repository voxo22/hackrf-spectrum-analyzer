package jspectrumanalyzer.iq;

public final class DvbtOfdmAnalyzerTest {
	public static void main(String[] args) {
		byte[] iq = DvbtSignalAnalyzerTest.create2k64QamSignal();
		DvbtOfdmAnalyzer analyzer = new DvbtOfdmAnalyzer();
		DvbtSignalAnalyzer.Result result = null;
		for (int n = 0; n < 4; n++) result = analyzer.analyze(iq, iq.length, 9_142_857);
		check("2K".equals(result.fftMode), "FFT mode " + result.fftMode);
		check("1/8".equals(result.guard), "guard " + result.guard);
		check("64-QAM".equals(result.modulation), "modulation " + result.modulation);
		check(result.points.length > 1000, "data points missing");
		double error = 0;
		for (float p : result.points) {
			double ideal = Math.max(-7, Math.min(7, 2 * Math.rint((p - 1) / 2) + 1));
			error += (p - ideal) * (p - ideal);
		}
		check(Math.sqrt(error / result.points.length) < .35, "constellation is not clustered");
		check(DvbtOfdmAnalyzer.isNonDataCarrier(34), "TPS carrier");
		check(DvbtOfdmAnalyzer.isNonDataCarrier(1704 + 48), "8K pilot carrier");
		check(!DvbtOfdmAnalyzer.isNonDataCarrier(35), "data carrier");
		System.out.println("DVB-T analyzer tests passed");
	}
	private static void check(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}
}
