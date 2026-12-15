package jspectrumanalyzer.iq;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Command-line probe for the independent NR 5G v2 path and whole-file PCI audit. */
final class NrV2Probe {
	private static final Pattern PCI = Pattern.compile("(?<![A-Za-z])\\d{1,4}(?![A-Za-z])");

	public static void main(String[] args) throws Exception {
		if (args.length == 0) {
			System.err.println("Usage: NrV2Probe <iq.wav> [start-ms] [blocks] [mix-iq.wav] [wait-ms] | <iq.wav> --audit [blocks]");
			return;
		}
		boolean audit = args.length > 1 && "--audit".equals(args[1]);
		int startMillis = !audit && args.length > 1 ? Integer.parseInt(args[1]) : 0;
		int waitMillis = !audit && args.length > 4 ? Integer.parseInt(args[4]) : 0;
		IQReplayFile mixReplay = !audit && args.length > 3 && !"-".equals(args[3])
				? IQReplayFile.open(new File(args[3])) : null;
		try (IQReplayFile replay = IQReplayFile.open(new File(args[0]))) {
			int rate = replay.getSampleRateHz();
			int blockBytes = Math.max(262_144, waitMillis > 0 ? rate * 4 / 10
					: rate * 16 / 100) & ~1;
			byte[] iq = new byte[blockBytes];
			NrV2SignalAnalyzer analyzer = new NrV2SignalAnalyzer();
			List<Integer> expected = expectedPcis(replay.getFile().getName());
			List<Integer> seen = new ArrayList<Integer>();
			System.out.println(String.format(Locale.US,
					"FILE %s rate=%d center=%.3fMHz duration=%dms expected=%s",
					replay.getFile().getName(), rate, replay.getCenterFrequencyHz() / 1e6,
					replay.getDurationMillis(), expected));
			int stepMillis = audit ? 1000 : 50;
			int maxBlocks = args.length > 2 ? Integer.parseInt(args[2]) : audit ? Integer.MAX_VALUE : 1;
			for (int at = startMillis, block = 0; at < replay.getDurationMillis() && block < maxBlocks; at += stepMillis, block++) {
				replay.seekMillis(at);
				int bytes = iq.length;
				if (!replay.canReadSignedBlockWithoutLoop(bytes)) {
					bytes = (int)Math.max(2, Math.min(bytes, replay.getTotalIqSamples() * 2));
					bytes &= ~1;
					if (iq.length != bytes) iq = new byte[bytes];
				}
				replay.readLoopedSigned(iq);
				if (mixReplay != null) {
					byte[] mix = new byte[iq.length];
					mixReplay.seekMillis(at);
					mixReplay.readLoopedSigned(mix);
					for (int n = 0; n < iq.length; n++) iq[n] = (byte)((iq[n] + mix[n]) / 2);
				}
				NrV2SignalAnalyzer.Batch batch = analyzer.analyze(iq, iq.length, rate,
						replay.getCenterFrequencyHz());
				if (waitMillis > 0) {
					analyzer.awaitSystemInformation(waitMillis);
					batch = analyzer.analyze(iq, iq.length, rate, replay.getCenterFrequencyHz());
				}
				System.out.println(String.format(Locale.US,
						"%d ms: %s, seeds %d, %.1f ms", at, batch.state,
						batch.acquisitionCandidates, batch.elapsedMs));
				for (NrSignalAnalyzer.Result cell : batch.cells) {
					System.out.println(String.format(Locale.US,
							"  PCI %d SCS %d kHz offset %+.1f kHz PSS %.1f%% SSS %.1f%% DMRS %.1f%% MIB %s CORESET %dx%d slot %d DCI %s TBS %d CRC %s SIB1 %s",
							cell.pci, cell.ssbSubcarrierSpacingKhz, cell.freqOffsetHz / 1e3,
							cell.pssCorrelation * 100, cell.sssCorrelation * 100,
							cell.dmrsCorrelation * 100, cell.mib.valid ? "OK" : "--",
							cell.pdcch.coresetRb, cell.pdcch.coresetDuration, cell.pdcch.slot,
							cell.pdcch.dci.valid ? "OK" : "--", cell.pdcch.pdsch.transportBlockBits,
							cell.pdcch.pdsch.transportBlock.crcOk ? "OK" : "--",
							cell.sib1.valid ? cell.sib1.plmns.toString() : "--"));
					if (!seen.contains(cell.pci)) seen.add(cell.pci);
				}

			}
			System.out.println("SUMMARY expected=" + expected + " found=" + seen
					+ " missing=" + missing(expected, seen));
		} finally {
			if (mixReplay != null) mixReplay.close();
		}
	}

	private static List<Integer> expectedPcis(String name) {
		List<Integer> result = new ArrayList<Integer>();
		Matcher matcher = Pattern.compile("(?i)NR\\s+(?:TDD\\s+)?\\S+\\s+(.+?)\\s+\\d+\\.wav$").matcher(name);
		if (!matcher.find()) return result;
		Matcher values = PCI.matcher(matcher.group(1).replaceAll("(?i)noSIB1", ""));
		while (values.find()) {
			int value = Integer.parseInt(values.group());
			if (value <= 1007 && !result.contains(value)) result.add(value);
		}
		return result;
	}

	private static List<Integer> missing(List<Integer> expected, List<Integer> found) {
		List<Integer> result = new ArrayList<Integer>(expected);
		result.removeAll(found);
		return result;
	}
}
