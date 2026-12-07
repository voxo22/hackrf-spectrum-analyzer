package jspectrumanalyzer.iq;

import java.util.ArrayDeque;

/**
 * Owns the automatic GNSS L1 runtime. All covered constellation workers remain
 * alive and receive samples from the same continuous IQ stream.
 */
final class GnssL1Controller implements AutoCloseable {
	private static final int MAX_SHARED_BLOCK_BYTES = 16_000_000;
	private static final int MAX_INPUT_QUEUE_BYTES = 32_000_000;
	interface Results {
		void gps(GpsL1SignalAnalyzer.Result result);
		void galileo(GalileoE1SignalAnalyzer.Result result);
		void beidou(BeiDouB1cSignalAnalyzer.Result result);
	}

	private final Results results;
	private GpsL1Worker gps;
	private GalileoE1Worker galileo;
	private BeiDouB1cWorker beidou;
	private final ArrayDeque<InputChunk> inputQueue = new ArrayDeque<InputChunk>();
	private final GnssL1FrontEnd frontEnd = new GnssL1FrontEnd();
	private Thread frontEndWorker;
	private boolean closed, pendingReset;
	private int inputQueuedBytes;
	private long inputGeneration;

	GnssL1Controller(Results results) {
		if (results == null) throw new IllegalArgumentException("results");
		this.results = results;
	}

	synchronized void start() {
		if (closed || gps != null) return;
		gps = new GpsL1Worker(results::gps);
		galileo = new GalileoE1Worker(results::galileo);
		beidou = new BeiDouB1cWorker(results::beidou);
		frontEndWorker = new Thread(this::runFrontEnd, "GNSS L1 shared front end");
		frontEndWorker.setDaemon(true);
		frontEndWorker.start();
	}

	void offer(long centerHz, int sampleRate, byte[] iq, int length) {
		if (iq == null || length < 2 || sampleRate <= 0) return;
		int available = Math.min(length, iq.length) & ~1;
		boolean truncated = available > MAX_SHARED_BLOCK_BYTES;
		int copyLength = Math.min(available, MAX_SHARED_BLOCK_BYTES) & ~1;
		byte[] shared = new byte[copyLength];
		System.arraycopy(iq, available - copyLength, shared, 0, copyLength);
		synchronized (inputQueue) {
			if (closed) return;
			boolean overflow = truncated || inputQueuedBytes + copyLength > MAX_INPUT_QUEUE_BYTES;
			if (overflow) {
				inputQueue.clear(); inputQueuedBytes = 0; inputGeneration++; pendingReset = true;
			}
			boolean reset = pendingReset; pendingReset = false;
			inputQueue.addLast(new InputChunk(shared, centerHz, sampleRate, reset, inputGeneration));
			inputQueuedBytes += copyLength;
			inputQueue.notifyAll();
		}
	}

	void discontinuity() {
		GpsL1Worker gpsWorker;
		GalileoE1Worker galileoWorker;
		BeiDouB1cWorker beidouWorker;
		synchronized (this) {
			if (closed) return;
			gpsWorker = gps; galileoWorker = galileo; beidouWorker = beidou;
		}
		synchronized (inputQueue) {
			inputGeneration++; inputQueue.clear(); inputQueuedBytes = 0; pendingReset = true;
		}
		if (gpsWorker != null) gpsWorker.discontinuity();
		if (galileoWorker != null) galileoWorker.discontinuity();
		if (beidouWorker != null) beidouWorker.discontinuity();
	}

	private void runFrontEnd() {
		long previousCenter = Long.MIN_VALUE;
		int previousRate = 0;
		boolean configured = false;
		while (true) {
			InputChunk chunk;
			synchronized (inputQueue) {
				while (inputQueue.isEmpty() && !closed) {
					try { inputQueue.wait(); }
					catch (InterruptedException error) { if (closed) return; }
				}
				if (closed) return;
				chunk = inputQueue.removeFirst();
				inputQueuedBytes -= chunk.iq.length;
			}
			boolean changed = !configured || chunk.centerHz != previousCenter || chunk.rate != previousRate;
			if (chunk.reset || changed) {
				frontEnd.reset();
				if (configured || chunk.reset) resetConstellationWorkers();
				previousCenter = chunk.centerHz; previousRate = chunk.rate; configured = true;
			}
			GnssL1FrontEnd.Result output = frontEnd.process(chunk.centerHz, chunk.rate, chunk.iq);
			synchronized (inputQueue) {
				if (closed) return;
				if (chunk.generation != inputGeneration) continue;
			}
			GpsL1Worker gpsWorker;
			GalileoE1Worker galileoWorker;
			BeiDouB1cWorker beidouWorker;
			synchronized (this) {
				if (closed) return;
				gpsWorker = gps; galileoWorker = galileo; beidouWorker = beidou;
			}
			if (changed) publishBandAvailability(chunk, output);
			if (output.iq.length == 0) continue;
			if (output.gps && gpsWorker != null)
				gpsWorker.offerShared(output.centerHz, output.sampleRateHz, output.iq);
			if (output.galileo && galileoWorker != null)
				galileoWorker.offerShared(output.centerHz, output.sampleRateHz, output.iq);
			if (output.beidou && beidouWorker != null)
				beidouWorker.offerShared(output.centerHz, output.sampleRateHz, output.iq);
		}
	}

	private void resetConstellationWorkers() {
		GpsL1Worker gpsWorker;
		GalileoE1Worker galileoWorker;
		BeiDouB1cWorker beidouWorker;
		synchronized (this) {
			if (closed) return;
			gpsWorker = gps; galileoWorker = galileo; beidouWorker = beidou;
		}
		if (gpsWorker != null) gpsWorker.discontinuity();
		if (galileoWorker != null) galileoWorker.discontinuity();
		if (beidouWorker != null) beidouWorker.discontinuity();
	}

	private void publishBandAvailability(InputChunk input, GnssL1FrontEnd.Result output) {
		if (!output.gps) results.gps(GpsL1SignalAnalyzer.Result.empty(input.centerHz, input.rate,
				"IQ window does not contain the complete GPS L1 band"));
		if (!output.galileo) results.galileo(GalileoE1SignalAnalyzer.Result.empty(input.centerHz, input.rate,
				"Galileo E1 starts automatically when the IQ window covers at least 4.094 MHz"));
		if (!output.beidou) results.beidou(BeiDouB1cSignalAnalyzer.Result.empty(input.centerHz, input.rate,
				"BeiDou B1C starts automatically when the IQ window covers at least 3.240 MHz"));
	}

	synchronized long overflowCount(GnssL1System system) {
		if (system == GnssL1System.GPS) return gps == null ? 0L : gps.overflowCount();
		if (system == GnssL1System.GALILEO) return galileo == null ? 0L : galileo.overflowCount();
		return beidou == null ? 0L : beidou.overflowCount();
	}

	synchronized int activeWorkerCount() {
		return (gps == null ? 0 : 1) + (galileo == null ? 0 : 1) + (beidou == null ? 0 : 1);
	}

	@Override public synchronized void close() {
		if (closed) return;
		closed = true;
		Thread oldFrontEndWorker = frontEndWorker; frontEndWorker = null;
		synchronized (inputQueue) {
			inputQueue.clear(); inputQueuedBytes = 0; inputQueue.notifyAll();
		}
		GpsL1Worker oldGps = gps; gps = null;
		GalileoE1Worker oldGalileo = galileo; galileo = null;
		BeiDouB1cWorker oldBeidou = beidou; beidou = null;
		if (oldGps != null) oldGps.close();
		if (oldGalileo != null) oldGalileo.close();
		if (oldBeidou != null) oldBeidou.close();
		if (oldFrontEndWorker != null) oldFrontEndWorker.interrupt();
	}

	private static final class InputChunk {
		final byte[] iq;
		final long centerHz, generation;
		final int rate;
		final boolean reset;

		InputChunk(byte[] iq, long centerHz, int rate, boolean reset, long generation) {
			this.iq = iq; this.centerHz = centerHz; this.rate = rate;
			this.reset = reset; this.generation = generation;
		}
	}
}
