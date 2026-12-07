package jspectrumanalyzer.iq;

/** Headless coverage, rate-reduction and block-continuity checks. */
public final class GnssL1FrontEndTest {
	public static void main(String[] args) {
		testAutomaticCoverage();
		testWideInputIsReducedOnce();
		testOffsetWideInputIsRecentred();
		System.out.println("GNSS L1 shared front-end tests passed");
	}

	private static void testAutomaticCoverage() {
		GnssL1FrontEnd frontEnd = new GnssL1FrontEnd();
		byte[] iq = new byte[20_000];
		GnssL1FrontEnd.Result gpsOnly = frontEnd.process(GnssL1FrontEnd.L1_CENTER_HZ, 2_500_000, iq);
		if (!gpsOnly.gps || gpsOnly.galileo || gpsOnly.beidou)
			throw new AssertionError("2.5 MS/s must automatically run GPS only");
		if (gpsOnly.iq != iq) throw new AssertionError("native narrow IQ should bypass the front end");

		frontEnd.reset();
		GnssL1FrontEnd.Result gpsAndBds = frontEnd.process(GnssL1FrontEnd.L1_CENTER_HZ, 3_300_000, iq);
		if (!gpsAndBds.gps || gpsAndBds.galileo || !gpsAndBds.beidou)
			throw new AssertionError("3.3 MS/s must automatically add BeiDou B1C");

		frontEnd.reset();
		GnssL1FrontEnd.Result all = frontEnd.process(GnssL1FrontEnd.L1_CENTER_HZ, 4_096_000, iq);
		if (!all.gps || !all.galileo || !all.beidou)
			throw new AssertionError("4.096 MS/s must run every L1/E1 decoder");
	}

	private static void testWideInputIsReducedOnce() {
		GnssL1FrontEnd frontEnd = new GnssL1FrontEnd();
		byte[] first = new byte[80_000], second = new byte[80_000];
		GnssL1FrontEnd.Result a = frontEnd.process(GnssL1FrontEnd.L1_CENTER_HZ, 20_000_000, first);
		GnssL1FrontEnd.Result b = frontEnd.process(GnssL1FrontEnd.L1_CENTER_HZ, 20_000_000, second);
		if (a.decimation != 4 || a.sampleRateHz != 5_000_000)
			throw new AssertionError("20 MS/s should become one shared 5 MS/s stream");
		if (a.iq.length != 20_000 || b.iq.length != 20_000)
			throw new AssertionError("stateful decimation lost continuity at a block boundary");
		if (!a.gps || !a.galileo || !a.beidou)
			throw new AssertionError("wide L1 input did not enable all constellations");
	}

	private static void testOffsetWideInputIsRecentred() {
		GnssL1FrontEnd frontEnd = new GnssL1FrontEnd();
		GnssL1FrontEnd.Result output = frontEnd.process(1_582_000_000L, 50_000_000, new byte[100_000]);
		if (output.centerHz != GnssL1FrontEnd.L1_CENTER_HZ)
			throw new AssertionError("wide input was not mixed to the L1/E1 centre");
		if (output.sampleRateHz < 4_094_000 || output.sampleRateHz > 5_100_000)
			throw new AssertionError("unexpected shared GNSS output rate " + output.sampleRateHz);
	}
}
