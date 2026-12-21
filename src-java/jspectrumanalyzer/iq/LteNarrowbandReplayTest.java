package jspectrumanalyzer.iq;

import java.io.File;

/** Regression check for the 1.4 MHz generator recording with PSS/SSS guard data. */
public final class LteNarrowbandReplayTest {
	private LteNarrowbandReplayTest() {}

	public static void main(String[] args) throws Exception {
		if (args.length != 1) throw new IllegalArgumentException("Expected path to the 1.4 MHz LTE IQ WAV");
		try (IQReplayFile replay = IQReplayFile.open(new File(args[0]))) {
			int rate = replay.getSampleRateHz();
			byte[] iq = new byte[rate * 2 / 5]; // 200 ms, interleaved signed IQ
			LteSignalAnalyzer analyzer = new LteSignalAnalyzer();
			LteSignalAnalyzer.Candidate cell = null;
			for (int position = 0; position <= 1000; position += 500) {
				replay.seekMillis(position);
				replay.readLoopedSigned(iq);
				LteSignalAnalyzer.Result result = analyzer.analyze(iq, iq.length, rate);
				for (LteSignalAnalyzer.Candidate candidate : result.candidates)
					if (candidate.pci == 0 && candidate.mib.valid) { cell = candidate; break; }
				if (cell != null && cell.sib1.valid && cell.si.valid) break;
			}
			if (cell == null || cell.mib.bandwidthRb != 6 || !cell.sib1.valid
					|| cell.sib1.plmns.isEmpty() || !"231-01".equals(cell.sib1.plmns.get(0)) || !cell.si.valid)
				throw new AssertionError("Expected 6-RB cell, PLMN 231-01 and valid SIB1/SIB2");
			System.out.println("LTE 1.4 MHz SIB1 and SIB2 replay passed");
		}
	}
}
