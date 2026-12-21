package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** Regression against the optional 786_DVB-T_10.wav reference capture. */
public final class DvbtOfdmReplayTest {
	public static void main(String[] args) throws Exception {
		String path = args.length == 0 ? "786_DVB-T_10.wav" : args[0];
		try (RandomAccessFile file = new RandomAccessFile(path, "r")) {
			DvbtOfdmAnalyzer analyzer = new DvbtOfdmAnalyzer();
			for (int sec : new int[] {5, 20, 40, 60, 80}) {
				byte[] iq = new byte[1_800_000]; // 90 ms, 10 MS/s, unsigned 8-bit IQ
				file.seek(44L + sec * 20_000_000L);
				file.readFully(iq);
				for (int i = 0; i < iq.length; i++) iq[i] ^= (byte) 0x80;
				DvbtSignalAnalyzer.Result live = analyzer.analyze(iq, iq.length, 10_000_000);
				DvbtSignalAnalyzer.Result tps = new DvbtOfdmAnalyzer(true).analyze(iq, iq.length, 10_000_000);
				check("2K".equals(live.fftMode), sec + "s FFT " + live.fftMode);
				check("64-QAM".equals(live.modulation), sec + "s modulation " + live.modulation);
				check(live.quality > 65 && live.merDb > 19 && live.pilotCoherence > .9, sec + "s unstable constellation");
				check(live.pilotPoints.length > 100, sec + "s missing pilot constellation");
				double pilotError=0;
				for (int p=0; p+1<live.pilotPoints.length; p+=2) {
					double real=Math.abs(live.pilotPoints[p])-1, imag=live.pilotPoints[p+1];
					pilotError += real*real + imag*imag;
				}
				check(Math.sqrt(pilotError/(live.pilotPoints.length/2)) < .5, sec + "s pilot constellation");
				check(live.withSignalling(tps).pilotPoints == live.pilotPoints, "TPS merge lost pilots");
				check("7/8".equals(tps.codeRate), sec + "s TPS code rate " + tps.codeRate);
				System.out.printf("%ds: %s %s, TPS %s %s, MER %.1f dB%n", sec, live.fftMode,
						live.modulation, tps.guard, tps.codeRate, live.merDb);
			}
		}
	}
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
