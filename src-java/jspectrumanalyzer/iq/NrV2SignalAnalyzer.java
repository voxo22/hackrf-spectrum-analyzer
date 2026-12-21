package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Multi-cell NR acquisition pipeline.
 *
 * <p>The capture/search separation follows the design used by OnAir's NR
 * receiver.  A 20 ms first look and an 80 ms weak-signal search are
 * used here; the full context covers multiple SSB periods. The physical decoders remain this project's
 * Java decoders so v2 keeps CRC-verified SIB1, PLMN and carrier bandwidth,
 * which OnAir's current NR mode does not decode.</p>
 *
 * <p>Based on OnAir by Kristijonas Adomaitis and OnAir contributors -
 * https://on-air.dev</p>
 */
final class NrV2SignalAnalyzer {
	private static final int MAX_CELLS = 12;
	private static final int FULL_DISCOVERY_INTERVAL = 20;
	private static final long LOAD_REFRESH_NANOS = 10_000_000_000L;
	private final NrSignalAnalyzer physicalDecoder = new NrSignalAnalyzer();
	private final Map<Integer,NrSignalAnalyzer> cellDecoders =
			new LinkedHashMap<Integer,NrSignalAnalyzer>();
	private final Map<Integer,NrSignalAnalyzer.Result> retained =
			new LinkedHashMap<Integer,NrSignalAnalyzer.Result>();
	private final Map<Integer,Long> loadRefreshTimes = new LinkedHashMap<Integer,Long>();
	private int systemInformationCursor;
	private int analysesSinceFullDiscovery;
	private volatile boolean systemInformationRunning;
	private boolean weakDiscoveryComplete;
	private int generation;

	synchronized void reset() {
		cellDecoders.clear();
		retained.clear();
		loadRefreshTimes.clear();
		systemInformationCursor = 0;
		analysesSinceFullDiscovery = 0;
		weakDiscoveryComplete = false;
		generation++;
	}

	synchronized void awaitSystemInformation(long timeoutMillis) throws InterruptedException {
		long until = System.currentTimeMillis() + Math.max(0, timeoutMillis);
		while (systemInformationRunning) {
			long remaining = until - System.currentTimeMillis();
			if (remaining <= 0) break;
			wait(remaining);
		}
	}

	synchronized Batch analyze(byte[] iq, int length, int sampleRateHz, long centerFreqHz) {
		long started = System.nanoTime();
		boolean hadPublishedCells = !retained.isEmpty();
		/* Preserve four 20 ms SSB periods for the folded weak-signal search. */
		int usable = Math.min(length, iq == null ? 0 : iq.length) & ~1;
		int discoveryBytes = Math.min(usable, Math.max(131_072, sampleRateHz * 16 / 100)) & ~1;
		byte[] discovery = new byte[discoveryBytes];
		System.arraycopy(iq, usable - discoveryBytes, discovery, 0, discoveryBytes);
		int searchedScsKhz = preferredSsbScs(centerFreqHz);
		/* Once the first PCI has been returned and its detail worker has yielded,
		 * pay for one longer folded scan.  It must never delay the first table:
		 * this branch can only be reached by a later analyze() call. */
		boolean weakDiscovery = !retained.isEmpty() && !weakDiscoveryComplete;
		boolean fullDiscovery = weakDiscovery || retained.isEmpty()
				|| analysesSinceFullDiscovery >= FULL_DISCOVERY_INTERVAL;
		if (fullDiscovery) analysesSinceFullDiscovery = 0;
		else analysesSinceFullDiscovery++;
		List<NrSignalAnalyzer.PssSurveyCandidate> acquired =
				new ArrayList<NrSignalAnalyzer.PssSurveyCandidate>();
		int acquisitionCandidates = 0;
		for (int scsKhz : searchedScsKhz == 0 ? new int[] { 15, 30 }
				: new int[] { searchedScsKhz }) {
			if (retained.isEmpty() && !acquired.isEmpty()) {
				boolean found = false;
				for (NrSignalAnalyzer.PssSurveyCandidate candidate : acquired)
					if (candidate.pci >= 0) { found = true; break; }
				if (found) break;
			}
			List<Integer> trackedOffsets = fullDiscovery
					? Collections.<Integer>emptyList() : trackedRasterOffsets(scsKhz);
			List<NrV2Acquisition.Seed> seeds = acquireSeeds(discovery, sampleRateHz,
					centerFreqHz, scsKhz, fullDiscovery, trackedOffsets, weakDiscovery);
			if (retained.isEmpty() && !weakDiscovery) {
				List<NrV2Acquisition.Seed> strong = new ArrayList<NrV2Acquisition.Seed>();
				for (NrV2Acquisition.Seed seed : seeds)
					if (seed.correlation >= .60) strong.add(seed);
				if (!strong.isEmpty()) seeds = strong;
			}
			if (Boolean.getBoolean("nr.v2.trace")) for (NrV2Acquisition.Seed seed : seeds)
				System.err.println(String.format(java.util.Locale.US,
						"NRv2 seed SCS=%d NID2=%d at=%d offset=%+.1fk CFO=%+.1f corr=%.3f periodic=%.3f repeats=%d",
						scsKhz, seed.nid2, seed.surveySample, seed.freqOffsetHz / 1e3,
						seed.cfoHz, seed.correlation, seed.periodicCorrelation, seed.repeats));
			acquisitionCandidates += seeds.size();
			NrSignalAnalyzer.PssSurvey survey = physicalDecoder.decodeV2Seeds(discovery,
					discovery.length, sampleRateHz, seeds, scsKhz);
			boolean valid = false;
			for (NrSignalAnalyzer.PssSurveyCandidate candidate : survey.candidates)
				if (candidate.pci >= 0) { valid = true; break; }
			if (!valid && retained.isEmpty() && discovery.length > sampleRateHz * 4 / 100) {
				seeds = searchTail(discovery, discovery.length, sampleRateHz, centerFreqHz,
						scsKhz, true, Collections.<Integer>emptyList());
				survey = physicalDecoder.decodeV2Seeds(discovery, discovery.length,
						sampleRateHz, seeds, scsKhz);
				acquisitionCandidates += seeds.size();
				boolean fullValid = false;
				for (NrSignalAnalyzer.PssSurveyCandidate candidate : survey.candidates)
					if (candidate.pci >= 0) { fullValid = true; break; }
				if (!fullValid) {
					seeds = NrV2Acquisition.searchConjugated(discovery, discovery.length,
							sampleRateHz, centerFreqHz, scsKhz);
					survey = physicalDecoder.decodeV2Seeds(discovery, discovery.length,
							sampleRateHz, seeds, scsKhz);
					acquisitionCandidates += seeds.size();
				}
			}
			if (Boolean.getBoolean("nr.v2.trace"))
				for (NrSignalAnalyzer.PssSurveyCandidate candidate : survey.candidates)
					System.err.println(String.format(java.util.Locale.US,
							"NRv2 PHY SCS=%d NID2=%d PCI=%d rawNID1=%d SSS=%.3f/%.3f DMRS=%.3f MIB=%s at=%d",
							scsKhz, candidate.nid2, candidate.pci,
							candidate.rawNid1, candidate.sssCorrelation,
							candidate.secondSssCorrelation, candidate.dmrsCorrelation,
							candidate.mib.valid, candidate.sample));
			acquired.addAll(survey.candidates);
		}
		if (weakDiscovery) weakDiscoveryComplete = true;
		Collections.sort(acquired, (a, b) -> {
			if (a.mib.valid != b.mib.valid) return a.mib.valid ? -1 : 1;
			if ((a.pci >= 0) != (b.pci >= 0)) return a.pci >= 0 ? -1 : 1;
			return Double.compare(b.sssCorrelation, a.sssCorrelation);
		});
		List<NrSignalAnalyzer.PssSurveyCandidate> cells =
				new ArrayList<NrSignalAnalyzer.PssSurveyCandidate>();
		for (NrSignalAnalyzer.PssSurveyCandidate candidate : acquired) {
			if (candidate.pci < 0) continue;
			boolean duplicate = false;
			for (NrSignalAnalyzer.PssSurveyCandidate kept : cells)
				if (kept.pci == candidate.pci) { duplicate = true; break; }
			if (duplicate) continue;
			cells.add(candidate);
			if (cells.size() >= MAX_CELLS) break;
		}

		List<NrSignalAnalyzer.Result> results = new ArrayList<NrSignalAnalyzer.Result>();
		for (NrSignalAnalyzer.PssSurveyCandidate candidate : cells) {
			NrSignalAnalyzer decoder = cellDecoders.get(candidate.pci);
			if (decoder == null) {
				decoder = new NrSignalAnalyzer();
				cellDecoders.put(candidate.pci, decoder);
			}
			NrSignalAnalyzer.Result current = decoder.resultFromCandidate(candidate);
			NrSignalAnalyzer.Result previous = retained.get(current.pci);
			current = merge(current, previous);
			retained.put(current.pci, current);
		}
		if (hadPublishedCells && weakDiscoveryComplete)
			scheduleSystemInformation(iq, usable, sampleRateHz, centerFreqHz, discoveryBytes, cells);
		results.addAll(retained.values());
		Collections.sort(results, (a, b) -> {
			int rank = Integer.compare(rank(b), rank(a));
			return rank != 0 ? rank : Double.compare(b.quality, a.quality);
		});
		double elapsedMs = (System.nanoTime() - started) / 1_000_000d;
		String state = results.isEmpty() ? "NR searching 15/30 kHz SSB"
				: weakDiscovery ? "NR weak/multi-cell refinement found "
				+ results.size() + " cell" + (results.size() == 1 ? "" : "s")
				: "NR " + (fullDiscovery ? "found " : "tracking ")
				+ results.size() + " cell" + (results.size() == 1 ? "" : "s")
				+ (systemInformationRunning ? "; Type-0/SIB1 worker active" : "");
		return new Batch(Collections.unmodifiableList(results), state, acquisitionCandidates,
				elapsedMs, searchedScsKhz);
	}

	/** A 20 ms first look is followed by a longer folded search when needed. */
	private List<NrV2Acquisition.Seed> acquireSeeds(byte[] discovery, int sampleRateHz,
			long centerFreqHz, int scsKhz, boolean fullDiscovery,
			List<Integer> trackedOffsets, boolean forceLong) {
		if (forceLong) return searchTail(discovery, discovery.length, sampleRateHz,
				centerFreqHz, scsKhz, true, Collections.<Integer>emptyList());
		int twentyMsBytes = Math.min(discovery.length,
				Math.max(131_072, sampleRateHz * 4 / 100)) & ~1;
		List<NrV2Acquisition.Seed> seeds = searchTail(discovery, twentyMsBytes,
				sampleRateHz, centerFreqHz, scsKhz, fullDiscovery, trackedOffsets);
		if (!seeds.isEmpty() || twentyMsBytes == discovery.length) return seeds;
		/* Weak cells can need two or three 20 ms repetitions. */
		return searchTail(discovery, discovery.length, sampleRateHz, centerFreqHz,
				scsKhz, fullDiscovery, trackedOffsets);
	}

	private List<NrV2Acquisition.Seed> searchTail(byte[] discovery, int apertureBytes,
			int sampleRateHz, long centerFreqHz, int scsKhz, boolean fullDiscovery,
			List<Integer> trackedOffsets) {
		int precedingBytes = discovery.length - apertureBytes;
		byte[] aperture = discovery;
		if (precedingBytes > 0) {
			aperture = new byte[apertureBytes];
			System.arraycopy(discovery, precedingBytes, aperture, 0, apertureBytes);
		}
		List<NrV2Acquisition.Seed> seeds = fullDiscovery
				? NrV2Acquisition.search(aperture, aperture.length, sampleRateHz,
						centerFreqHz, scsKhz)
				: NrV2Acquisition.searchTracked(aperture, aperture.length, sampleRateHz,
						centerFreqHz, scsKhz, trackedOffsets);
		if (seeds.isEmpty() || precedingBytes == 0) return seeds;
		int precedingSamples = precedingBytes / 2;
		int lowOffset = (int)Math.round(precedingSamples
				* (128d * scsKhz * 1000d) / sampleRateHz);
		int surveyOffset = (int)Math.round(precedingSamples
				* (1024d * scsKhz * 1000d) / sampleRateHz);
		List<NrV2Acquisition.Seed> shifted =
				new ArrayList<NrV2Acquisition.Seed>(seeds.size());
		for (NrV2Acquisition.Seed seed : seeds)
			shifted.add(seed.withSampleOffset(lowOffset, surveyOffset));
		return shifted;
	}

	private List<Integer> trackedRasterOffsets(int scsKhz) {
		List<Integer> offsets = new ArrayList<Integer>();
		for (NrSignalAnalyzer.Result cell : retained.values()) {
			if (cell.ssbSubcarrierSpacingKhz != scsKhz) continue;
			double cfoHz = 0;
			for (NrSignalAnalyzer.Candidate candidate : cell.candidates)
				if (candidate.pci == cell.pci) { cfoHz = candidate.cfoHz; break; }
			int raster = (int)Math.round(cell.freqOffsetHz - cfoHz);
			boolean duplicate = false;
			for (Integer kept : offsets)
				if (Math.abs(kept - raster) < 5_000) { duplicate = true; break; }
			if (!duplicate) offsets.add(raster);
		}
		return offsets;
	}

	/** SSB spacings from the FR1 band/raster table used by OnAir.  Zero means
	 * that overlapping bands permit both spacings and both must be searched. */
	private static int preferredSsbScs(long centerFreqHz) {
		if (centerFreqHz <= 0) return 0;
		double mhz = centerFreqHz / 1e6;
		if (mhz >= 3000) return 30;
		if (mhz >= 2300 && mhz <= 2400) return 30;
		if (mhz >= 2490 && mhz <= 2700) return 0; // n7/n38/n41 overlap
		if (mhz >= 860 && mhz <= 900) return 0;   // n5 permits 15/30 kHz
		if (mhz >= 2000 && mhz <= 2028) return 0; // n34 permits 15/30 kHz
		if (mhz >= 2100 && mhz <= 2205) return 0; // n1/n66 overlap
		return 15;
	}

	private void scheduleSystemInformation(byte[] context, int contextLength, int sampleRateHz,
			long centerFreqHz, int discoveryBytes, List<NrSignalAnalyzer.PssSurveyCandidate> cells) {
		if (systemInformationRunning || cells.isEmpty()) return;
		NrSignalAnalyzer.PssSurveyCandidate target = null;
		boolean refreshLoad = false;
		for (int attempt = 0; attempt < cells.size(); attempt++) {
			int index = Math.floorMod(systemInformationCursor + attempt, cells.size());
			NrSignalAnalyzer.PssSurveyCandidate candidate = cells.get(index);
			NrSignalAnalyzer.Result old = retained.get(candidate.pci);
			/* Every newly acquired PCI first needs its PBCH/MIB continuation.  A
			 * CRC-valid MIB then unlocks Type-0/SIB1 on the same worker. */
			if (old != null && old.sib1.valid) continue;
			if (old != null && old.mib.valid && !old.mib.hasType0PdcchCss()) continue;
			if (candidate.mib.valid && !candidate.mib.hasType0PdcchCss()) continue;
			target = candidate;
			systemInformationCursor = index + 1;
			break;
		}
		// Only use idle worker time for periodic measurements once every cell
		// needing MIB/SIB1 has had priority. The estimator currently supports
		// the 15/15 kHz case; do not repeat expensive work for other cases.
		if (target == null) {
			long now = System.nanoTime();
			for (int attempt = 0; attempt < cells.size(); attempt++) {
				int index = Math.floorMod(systemInformationCursor + attempt, cells.size());
				NrSignalAnalyzer.PssSurveyCandidate candidate = cells.get(index);
				NrSignalAnalyzer.Result old = retained.get(candidate.pci);
				Long last = loadRefreshTimes.get(candidate.pci);
				if (old == null || !old.sib1.valid || !old.mib.hasType0PdcchCss()
						|| candidate.ssbSubcarrierSpacingKhz != 15
						|| old.mib.subcarrierSpacingCommonKhz != 15
						|| (last != null && now - last < LOAD_REFRESH_NANOS)) continue;
				target = candidate;
				refreshLoad = true;
				loadRefreshTimes.put(candidate.pci, now);
				systemInformationCursor = index + 1;
				break;
			}
		}
		if (target == null) {
			systemInformationCursor++;
			return;
		}
		final NrSignalAnalyzer.PssSurveyCandidate selected = target;
		final boolean loadOnly = refreshLoad;
		final int selectedGeneration = generation;
		final int precedingBytes = contextLength - discoveryBytes;
		systemInformationRunning = true;
		Thread worker = new Thread(() -> {
			try {
				NrSignalAnalyzer decoder = new NrSignalAnalyzer();
				NrSignalAnalyzer.PssSurveyCandidate detailed = selected;
				if (!detailed.mib.valid) {
					long pbchStarted = System.nanoTime();
					byte[] pbchContext = context;
					if (precedingBytes > 0) {
						pbchContext = new byte[discoveryBytes];
						System.arraycopy(context, precedingBytes, pbchContext, 0, discoveryBytes);
					}
					detailed = decoder.decodeV2Details(pbchContext, pbchContext.length,
							sampleRateHz, detailed);
					publishSystemInformation(detailed, selectedGeneration);
					if (Boolean.getBoolean("nr.v2.trace"))
						System.err.println(String.format(java.util.Locale.US,
								"NRv2 PCI=%d background DMRS=%.3f MIB=%s in %.1f ms",
								selected.pci, detailed.dmrsCorrelation, detailed.mib.valid,
								(System.nanoTime() - pbchStarted) / 1_000_000d));
				}
				if (!detailed.mib.valid || !detailed.mib.hasType0PdcchCss()
						|| selectedGeneration != generation) return;
				/* In FR1 below 3 GHz iBar includes the half-frame bit; the
				 * monitoring occasion uses the SSB index without that bit. */
				if (centerFreqHz > 0 && centerFreqHz + detailed.freqOffsetHz < 3_000_000_000L)
					detailed = detailed.withSsbIndex(detailed.iBarSsb & 3);
				int sampleOffset = (int)Math.round(precedingBytes * .5d
						* detailed.surveySampleRateHz / sampleRateHz);
				detailed = detailed.withSampleOffset(sampleOffset);
				/* The SSB may sit near the edge of the wide capture. Recenter the
				 * SI channel before resampling so that CORESET RBs on the other
				 * side of the SSB are not removed by the survey low-pass filter. */
				int shiftHz = NrPdcchDecoder.v2NeedsRecentering(detailed, detailed.mib)
						? detailed.centerBin * detailed.ssbSubcarrierSpacingKhz * 1000 : 0;
				byte[] siContext = shiftHz == 0 ? context : mixForSystemInformation(
						context, contextLength, sampleRateHz, shiftHz * detailed.iqOrientation);
				if (shiftHz != 0) detailed = detailed.withCenterBin(0,
						(int)Math.round(detailed.cfoHz));
				long dciStarted = System.nanoTime();
				NrSignalAnalyzer.PssSurveyCandidate decoded = decoder.decodeSystemInformationV2(
						siContext, contextLength, sampleRateHz, detailed, false);
				publishSystemInformation(restoreCenter(decoded, selected), selectedGeneration);
				if (loadOnly) return;
				if (Boolean.getBoolean("nr.v2.trace"))
					System.err.println(String.format(java.util.Locale.US,
							"NRv2 PCI=%d DCI=%s RB=%d+%d time=%d VRB=%d MCS=%d RV=%d SII=%d map=%d in %.1f ms",
							detailed.pci, decoded.pdcch.dci.valid,
							decoded.pdcch.dci.rbStart, decoded.pdcch.dci.rbLength,
							decoded.pdcch.dci.timeAllocation, decoded.pdcch.dci.vrbMapping,
							decoded.pdcch.dci.mcs,
							decoded.pdcch.dci.rv,
							decoded.pdcch.dci.systemInformationIndicator,
							decoded.pdcch.dci.mapping,
							(System.nanoTime() - dciStarted) / 1_000_000d));
				if (!decoded.pdcch.dci.valid || selectedGeneration != generation) return;
				long pdschStarted = System.nanoTime();
				decoded = decoder.decodeSystemInformationV2(
						siContext, contextLength, sampleRateHz, detailed, true);
				publishSystemInformation(restoreCenter(decoded, selected), selectedGeneration);
				if (Boolean.getBoolean("nr.v2.trace"))
					System.err.println(String.format(java.util.Locale.US,
							"NRv2 PCI=%d PDSCH=%s sym=%d+%d DMRS=%s RE=%d E=%d TBS=%d supported=%s coh=%.3f qpsk=%.3f evm=%.3f rep=%.3f syn=%d in %.1f ms",
							detailed.pci, decoded.pdcch.pdsch.transportBlock.crcOk,
							decoded.pdcch.pdsch.startSymbol, decoded.pdcch.pdsch.symbolLength,
							java.util.Arrays.toString(decoded.pdcch.pdsch.dmrsSymbols),
							decoded.pdcch.pdsch.dataResourceElements,
							decoded.pdcch.pdsch.codedBits,
							decoded.pdcch.pdsch.transportBlockBits,
							NrLdpcDecoder.supportsTransportBlockV2(
									decoded.pdcch.pdsch.transportBlockBits),
							decoded.pdcch.pdsch.dmrsCoherence,
							decoded.pdcch.pdsch.qpskCoherence,
							decoded.pdcch.pdsch.evm,
							decoded.pdcch.pdsch.transportBlock.repetitionAgreement,
							decoded.pdcch.pdsch.transportBlock.syndromeErrors,
							(System.nanoTime() - pdschStarted) / 1_000_000d));
				if (Boolean.getBoolean("nr.v2.trace")
						&& decoded.pdcch.pdsch.transportBlock.crcOk)
					System.err.println("NRv2 TB=" + hex(
							decoded.pdcch.pdsch.transportBlock.payload));
			} finally {
				synchronized (NrV2SignalAnalyzer.this) {
					systemInformationRunning = false;
					NrV2SignalAnalyzer.this.notifyAll();
				}
			}
		}, "5G NR PBCH/Type-0/SIB1");
		worker.setDaemon(true);
		worker.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
		worker.start();
	}

	private static NrSignalAnalyzer.PssSurveyCandidate restoreCenter(
			NrSignalAnalyzer.PssSurveyCandidate decoded,
			NrSignalAnalyzer.PssSurveyCandidate selected) {
		NrSignalAnalyzer.PssSurveyCandidate restored = decoded.withCenterBin(
				selected.centerBin, selected.freqOffsetHz);
		restored.load = decoded.load;
		return restored;
	}

	private static byte[] mixForSystemInformation(byte[] iq, int length, int rate,
			int shiftHz) {
		byte[] mixed = new byte[length];
		double step = -2d * Math.PI * shiftHz / rate;
		double dr = Math.cos(step), di = Math.sin(step), cr = 1, ci = 0;
		for (int n = 0; n + 1 < length; n += 2) {
			double i = iq[n], q = iq[n + 1];
			mixed[n] = (byte)Math.max(-128, Math.min(127, Math.round((i * cr - q * ci) * .70710678)));
			mixed[n + 1] = (byte)Math.max(-128, Math.min(127, Math.round((i * ci + q * cr) * .70710678)));
			double next = cr * dr - ci * di;
			ci = cr * di + ci * dr;
			cr = next;
		}
		return mixed;
	}

	private static String hex(byte[] value) {
		StringBuilder text = new StringBuilder(value == null ? 0 : value.length * 2);
		if (value != null) for (byte item : value)
			text.append(String.format(java.util.Locale.US, "%02X", item & 0xff));
		return text.toString();
	}

	private synchronized void publishSystemInformation(
			NrSignalAnalyzer.PssSurveyCandidate decoded, int selectedGeneration) {
		if (decoded == null || selectedGeneration != generation) return;
		NrSignalAnalyzer cellDecoder = cellDecoders.get(decoded.pci);
		if (cellDecoder == null) {
			cellDecoder = new NrSignalAnalyzer();
			cellDecoders.put(decoded.pci, cellDecoder);
		}
		NrSignalAnalyzer.Result result = cellDecoder.resultFromCandidate(decoded);
		NrSignalAnalyzer.Result previous = retained.get(result.pci);
		// Background decoding uses an older capture; keep the latest acquisition level.
		if (previous != null && !Double.isNaN(previous.levelDbfs))
			result.levelDbfs = previous.levelDbfs;
		retained.put(result.pci, merge(result, previous));
	}

	static NrSignalAnalyzer.Result merge(NrSignalAnalyzer.Result current,
			NrSignalAnalyzer.Result previous) {
		if (previous == null) return current;
		NrSignalAnalyzer.MibData mib = current.mib.valid ? current.mib : previous.mib;
		NrSignalAnalyzer.Sib1Data sib1 = current.sib1.valid ? current.sib1 : previous.sib1;
		NrSignalAnalyzer.LoadData load = current.load.valid ? current.load : previous.load;
		current = current.withMeasurements(mib, sib1, load);
		if (!current.dmrsConfirmed && previous.dmrsConfirmed)
			current = withDmrs(current, previous);
		if (Double.isNaN(current.levelDbfs)) current.levelDbfs = previous.levelDbfs;
		// Retain the furthest decoded control/data stage independently of fresh RF measurements.
		if (pdcchRank(previous.pdcch) > pdcchRank(current.pdcch))
			current = withPdcch(current, previous.pdcch);
		return current;
	}

	private static int pdcchRank(NrPdcchDecoder.Survey pdcch) {
		if (pdcch.pdsch.transportBlock.crcOk) return 4;
		if (pdcch.pdsch.demodulated) return 3;
		if (pdcch.dci.valid) return 2;
		return pdcch.slot >= 0 ? 1 : 0;
	}

	private static NrSignalAnalyzer.Result withDmrs(NrSignalAnalyzer.Result r,
			NrSignalAnalyzer.Result confirmed) {
		NrSignalAnalyzer.Result copy = new NrSignalAnalyzer.Result(r.detected, r.pci, r.nid1, r.nid2,
				r.pssCorrelation, r.sssCorrelation, r.sample, r.freqOffsetHz,
				r.iqOrientation, r.quality, r.state, r.candidates, true,
				confirmed.dmrsCorrelation, confirmed.secondDmrsCorrelation,
				confirmed.iBarSsb, confirmed.dmrsBursts, r.mib, r.sib1, r.load,
				r.pdcch, r.ssbSubcarrierSpacingKhz);
		copy.levelDbfs = r.levelDbfs;
		return copy;
	}

	private static NrSignalAnalyzer.Result withPdcch(NrSignalAnalyzer.Result r,
			NrPdcchDecoder.Survey pdcch) {
		NrSignalAnalyzer.Result copy = new NrSignalAnalyzer.Result(r.detected, r.pci, r.nid1, r.nid2,
				r.pssCorrelation, r.sssCorrelation, r.sample, r.freqOffsetHz,
				r.iqOrientation, r.quality, r.state, r.candidates, r.dmrsConfirmed,
				r.dmrsCorrelation, r.secondDmrsCorrelation, r.iBarSsb, r.dmrsBursts,
				r.mib, r.sib1, r.load, pdcch, r.ssbSubcarrierSpacingKhz);
		copy.levelDbfs = r.levelDbfs;
		return copy;
	}

	private static int rank(NrSignalAnalyzer.Result result) {
		if (result == null) return -1;
		if (result.sib1.valid) return 5;
		if (result.pdcch.pdsch.transportBlock.crcOk) return 4;
		if (result.pdcch.dci.valid) return 3;
		if (result.mib.valid) return 2;
		return result.detected ? 1 : 0;
	}

	static final class Batch {
		final List<NrSignalAnalyzer.Result> cells;
		final String state;
		final int acquisitionCandidates;
		final double elapsedMs;
		final int searchedScsKhz;

		Batch(List<NrSignalAnalyzer.Result> cells, String state, int acquisitionCandidates,
				double elapsedMs, int searchedScsKhz) {
			this.cells = cells;
			this.state = state;
			this.acquisitionCandidates = acquisitionCandidates;
			this.elapsedMs = elapsedMs;
			this.searchedScsKhz = searchedScsKhz;
		}

		static Batch empty(String state) {
			return new Batch(Collections.<NrSignalAnalyzer.Result>emptyList(), state, 0, 0, 0);
		}

		NrSignalAnalyzer.Result primary() {
			return cells.isEmpty() ? NrSignalAnalyzer.Result.empty(state) : cells.get(0);
		}
	}
}
