package jspectrumanalyzer.iq;

/**
 * Shared stateful L1/E1 front end for GNSS. It recentres the 1575.42 MHz
 * band once and reduces a wide recording before GPS, Galileo and BeiDou B1C
 * perform their independent code searches.
 */
final class GnssL1FrontEnd {
	static final long L1_CENTER_HZ = 1_575_420_000L;
	private static final int GPS_HALF_BAND_HZ = 1_050_000;
	private static final int BEIDOU_HALF_BAND_HZ = 1_620_000;
	private static final int GALILEO_HALF_BAND_HZ = 2_047_000;
	private static final int SHARED_OCCUPIED_BANDWIDTH_HZ = 4_090_000;
	private static final int SHARED_TARGET_RATE_HZ = 4_500_000;
	/* Below twice the target rate an integer decimator cannot reduce the stream.
	 * The analyzers can directly handle these rates after their FFT limit is
	 * raised, so avoid a needless float -> byte pass. */
	private static final int MAX_DIRECT_RATE_HZ = 8_999_999;

	private long configuredCenterHz = Long.MIN_VALUE;
	private int configuredRateHz;
	private IQSubchannelExtractor.Stream stream;

	void reset() {
		configuredCenterHz = Long.MIN_VALUE;
		configuredRateHz = 0;
		stream = null;
	}

	boolean matches(long centerHz, int sampleRateHz) {
		return configuredCenterHz == centerHz && configuredRateHz == sampleRateHz;
	}

	Result process(long centerHz, int sampleRateHz, byte[] iq) {
		if (iq == null || iq.length < 2 || sampleRateHz <= 0)
			return new Result(new byte[0], L1_CENTER_HZ, Math.max(0, sampleRateHz), false, false, false, 1);
		boolean gps = covers(centerHz, sampleRateHz, GPS_HALF_BAND_HZ);
		boolean galileo = covers(centerHz, sampleRateHz, GALILEO_HALF_BAND_HZ);
		boolean beidou = covers(centerHz, sampleRateHz, BEIDOU_HALF_BAND_HZ);
		if (!gps && !galileo && !beidou)
			return new Result(new byte[0], L1_CENTER_HZ, sampleRateHz, false, false, false, 1);

		boolean reconfigure = configuredCenterHz != centerHz || configuredRateHz != sampleRateHz;
		if (reconfigure) {
			configuredCenterHz = centerHz;
			configuredRateHz = sampleRateHz;
			boolean mustMix = centerHz != L1_CENTER_HZ;
			boolean canDecimate = sampleRateHz > MAX_DIRECT_RATE_HZ;
			if (mustMix || canDecimate) {
				int occupied = galileo ? SHARED_OCCUPIED_BANDWIDTH_HZ
						: beidou ? 2 * BEIDOU_HALF_BAND_HZ : 2 * GPS_HALF_BAND_HZ;
				int target = galileo ? SHARED_TARGET_RATE_HZ : beidou ? 3_400_000 : 2_300_000;
				stream = galileo
						? new IQSubchannelExtractor.Stream(sampleRateHz, L1_CENTER_HZ - centerHz,
								occupied, target, .90d, .98d)
						: new IQSubchannelExtractor.Stream(sampleRateHz, L1_CENTER_HZ - centerHz,
								occupied, target);
			} else stream = null;
		}
		if (stream == null)
			return new Result(iq, centerHz, sampleRateHz, gps, galileo, beidou, 1);
		IQSubchannelExtractor.Result extracted = stream.process(iq, iq.length);
		return new Result(quantize(extracted), L1_CENTER_HZ, (int) Math.round(extracted.sampleRateHz),
				gps, galileo, beidou, extracted.decimation);
	}

	static boolean covers(long centerHz, int sampleRateHz, int requiredHalfBandHz) {
		return sampleRateHz > 0
				&& Math.abs(centerHz - L1_CENTER_HZ) + requiredHalfBandHz <= sampleRateHz / 2d;
	}

	static boolean coversGps(long centerHz, int sampleRateHz) {
		return covers(centerHz, sampleRateHz, GPS_HALF_BAND_HZ);
	}

	static boolean coversGalileo(long centerHz, int sampleRateHz) {
		return covers(centerHz, sampleRateHz, GALILEO_HALF_BAND_HZ);
	}

	static boolean coversBeidou(long centerHz, int sampleRateHz) {
		return covers(centerHz, sampleRateHz, BEIDOU_HALF_BAND_HZ);
	}

	private static byte[] quantize(IQSubchannelExtractor.Result extracted) {
		byte[] output = new byte[extracted.samples * 2];
		double scale = 127d * Math.sqrt(extracted.decimation);
		for (int index = 0; index < output.length; index++) {
			int value = (int) Math.round(extracted.iq[index] * scale);
			output[index] = (byte) Math.max(-127, Math.min(127, value));
		}
		return output;
	}

	static final class Result {
		final byte[] iq;
		final long centerHz;
		final int sampleRateHz;
		final boolean gps, galileo, beidou;
		final int decimation;

		Result(byte[] iq, long centerHz, int sampleRateHz, boolean gps, boolean galileo,
				boolean beidou, int decimation) {
			this.iq = iq;
			this.centerHz = centerHz;
			this.sampleRateHz = sampleRateHz;
			this.gps = gps;
			this.galileo = galileo;
			this.beidou = beidou;
			this.decimation = decimation;
		}
	}
}
