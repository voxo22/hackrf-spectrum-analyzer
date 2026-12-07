package jspectrumanalyzer.iq;

import java.io.File;
import java.util.Locale;

final class LteProbe {
	public static void main(String[] args) throws Exception {
		if (args.length == 0) {
			System.err.println("Usage: LteProbe <iq.wav> [maxMillis] [stepMillis] [windowMillis] [carrierOffsetHz]");
			return;
		}
		File file = new File(args[0]);
		int maxMillis = args.length > 1 ? Integer.parseInt(args[1]) : 20_000;
		int stepMillis = args.length > 2 ? Integer.parseInt(args[2]) : 1_000;
		int windowMillis = args.length > 3 ? Integer.parseInt(args[3]) : 50;
		double carrierOffsetHz = args.length > 4 ? Double.parseDouble(args[4]) : 0d;
		try (IQReplayFile replay = IQReplayFile.open(file)) {
			int rate = replay.getSampleRateHz();
			int windowSamples = (int) Math.min(Integer.MAX_VALUE / 2,
					Math.max(65_536L, (long) rate * windowMillis / 1000L));
			byte[] iq = new byte[windowSamples * 2];
			LteSignalAnalyzer analyzer = new LteSignalAnalyzer();
			for (int position = 0; position < maxMillis; position += stepMillis) {
				replay.seekMillis(position % Math.max(1L,replay.getDurationMillis()));
				replay.readLoopedSigned(iq);
				if (carrierOffsetHz != 0d) {
					frequencyShift(iq, rate, carrierOffsetHz);
				}
				LteSignalAnalyzer.Result result = analyzer.analyze(iq, iq.length, rate);
				System.out.println(String.format(Locale.US,
						"%5d ms pipeline %s retained %d timing R %.1f / S %.1f / D %.1f ms",
						position,result.pipelineStage,result.trackedCells,result.resampleMicros/1000d,
						result.synchronizationMicros/1000d,result.decodeMicros/1000d));
				boolean printed = false;
				for (LteSignalAnalyzer.Candidate c : result.candidates) {
					if (c.pci < 0) {
						continue;
					}
					printed = true;
					String dci = c.sib1Pdcch.systemDci.isSystemAllocation()
							? ((c.sib1Pdcch.systemDci.format1C ? "1C/" : "1A/") + "L" + c.sib1Pdcch.systemDci.aggregation + "/CCE" + c.sib1Pdcch.systemDci.firstCce
									+ "/RB" + c.sib1Pdcch.systemDci.rbStart + "+" + c.sib1Pdcch.systemDci.rbLength
									+ "/MCS" + c.sib1Pdcch.systemDci.mcs + "/RV" + c.sib1Pdcch.systemDci.rv
									+ "/N1A" + c.sib1Pdcch.systemDci.nPrb1a)
							: "--";
					int transportBits = c.sib1Transport.transportBlockBits;
					System.out.println(String.format(Locale.US,
							"%5d ms PCI %3d %s MIB %s SFN %d %dRB %dp SSS %.1f CFI %s PDCCH %s DCI %s PDSCH %dRE EVM %.1f TB %db K %s CRC %s PLMN %s asn %s hint %s PBCH %s",
							position, c.pci, c.tdd ? "TDD" : "FDD", c.mib.valid ? "OK" : "--", c.mib.systemFrameNumber, c.mib.bandwidthRb, c.mib.antennaPorts,
							c.sssCorrelation * 100, c.sib1Cfi.valid ? Integer.toString(c.sib1Cfi.cfi) : "--",
							c.sib1Pdcch.valid ? String.format(Locale.US, "EVM %.1f", c.sib1Pdcch.qpskEvm * 100) : "--",
							dci, c.sib1Pdsch.resourceElements, c.sib1Pdsch.qpskEvm * 100,
							transportBits, transportBits >= 0 ? Integer.toString(transportBits + 24) : "--",
							c.sib1Transport.valid ? "OK" : "fail",
							c.sib1.valid && !c.sib1.plmns.isEmpty() ? c.sib1.plmns.get(0) : "--",
							c.sib1.valid ? "OK" : "--",
							LteSignalAnalyzer.sib1DciDiagnostics(), LteSignalAnalyzer.pbchDiagnostics()));
					if(c.sib1.valid){LteSignalAnalyzer.DciData siDci=c.siPdcch.systemDci;String siDciText=siDci.isSystemAllocation()
							?((siDci.format1C?"1C":"1A")+(siDci.distributed?" dist/g"+siDci.gap:" local")+" RB"+siDci.rbStart+"+"+siDci.rbLength+" MCS"+siDci.mcs+" RV"+siDci.rv+" N1A"+siDci.nPrb1a):"--";
						System.out.println(String.format(Locale.US,
							"      SI schedule %s window %dms; scan #%d CFI %s DCI %s SFN %d sf %d; PDSCH %dRE EVM %.1f; TB %db repeats %d CRC %s; ASN %s SIB3/4/5 %s/%s/%s%s",
							c.sib1.schedules,c.sib1.siWindowMs,c.siScheduleIndex+1,c.siCfi.valid?Integer.toString(c.siCfi.cfi):"--",siDciText,Math.floorMod(c.mib.systemFrameNumber+c.siFrameOffset,1024),c.siSubframe,
							c.siPdsch.resourceElements,c.siPdsch.qpskEvm*100d,c.siTransport.transportBlockBits,c.siTransport.transmissions,
							c.siTransport.valid?"OK":"fail",c.si.valid?"OK":c.siTransport.valid?"fail":"waiting",c.si.sib3Valid?"OK":"--",c.si.sib4Valid?"OK":"--",c.si.sib5Valid?"OK":"--",
							LteSignalAnalyzer.siDiagnostics().length()==0?"":" ("+LteSignalAnalyzer.siDiagnostics()+")"));
						if(c.si.sib4Valid||c.si.sib5Valid)System.out.println("      Neighbours intra "+c.si.intraFrequencyNeighbours+" inter "+c.si.interFrequencyNeighbours);
						if(c.si.valid){java.util.Set<Integer> pagingUes=new java.util.LinkedHashSet<Integer>();for(LteSignalAnalyzer.PagingEvent event:c.pagingRecords)pagingUes.add(event.clientNumber);LteSignalAnalyzer.PagingEvent last=c.pagingRecords.isEmpty()?null:c.pagingRecords.get(c.pagingRecords.size()-1);System.out.println("      Paging checked "+c.pagingCheckedFrames+" P-RNTI "+c.pagingEvents.size()+" CRC blocks "+c.pagingCrcOccasions.size()+" records "+c.pagingRecords.size()+" UE "+pagingUes.size()+(last==null?"":" last "+last.identityType+"/"+last.domain+" UE"+last.clientNumber));}}
				}
				if (!printed) {
					LteSignalAnalyzer.Candidate raw = result.candidates.isEmpty()
							? null : result.candidates.get(0);
					System.out.println(raw == null
							? String.format(Locale.US, "%5d ms no PCI/MIB candidate state %s", position,
									result.state)
							: String.format(Locale.US,
									"%5d ms no PCI/MIB state %s raw NID2 %d PSS %.1f%% SSS %.1f%% CFO %+.0f Hz half-frame %.2f samples ppm %+.1f %s",
									position, result.state, raw.nid2, raw.correlation * 100d,
									raw.sssCorrelation * 100d, raw.cfoHz, raw.halfFrameSamples,
									raw.samplingPpm, raw.iqOrientation > 0 ? "normal" : "conjugated"));
				}
			}
		}
	}

	private static void frequencyShift(byte[] iq, int sampleRateHz, double carrierOffsetHz) {
		double phase = 0d;
		double phaseStep = -2d * Math.PI * carrierOffsetHz / sampleRateHz;
		for (int n = 0; n + 1 < iq.length; n += 2) {
			double i = iq[n];
			double q = iq[n + 1];
			double cos = Math.cos(phase);
			double sin = Math.sin(phase);
			iq[n] = (byte) Math.max(-128, Math.min(127, Math.round(i * cos - q * sin)));
			iq[n + 1] = (byte) Math.max(-128, Math.min(127, Math.round(i * sin + q * cos)));
			phase += phaseStep;
			if (phase > Math.PI) {
				phase -= 2d * Math.PI;
			} else if (phase < -Math.PI) {
				phase += 2d * Math.PI;
			}
		}
	}
}
