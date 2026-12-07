package jspectrumanalyzer.iq;

/** Headless lifecycle regression for the parallel GNSS L1 runtime. */
public final class GnssL1ControllerTest {
	public static void main(String[] args) {
		GnssL1Controller controller = new GnssL1Controller(new GnssL1Controller.Results() {
			@Override public void gps(GpsL1SignalAnalyzer.Result result) {}
			@Override public void galileo(GalileoE1SignalAnalyzer.Result result) {}
			@Override public void beidou(BeiDouB1cSignalAnalyzer.Result result) {}
		});
		if (controller.activeWorkerCount() != 0) throw new AssertionError("GNSS workers started before start()");
		controller.start(); controller.start();
		if (controller.activeWorkerCount() != 3) throw new AssertionError("GNSS must run three workers in parallel");
		controller.offer(1_575_420_000L, 2_500_000, new byte[0], 0);
		controller.discontinuity(); controller.close(); controller.close();
		if (controller.activeWorkerCount() != 0) throw new AssertionError("GNSS workers were not closed");
		System.out.println("GNSS L1 parallel controller test passed");
	}
}
