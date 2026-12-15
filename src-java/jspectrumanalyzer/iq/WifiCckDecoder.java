package jspectrumanalyzer.iq;

/** 802.11b 11 Mb/s CCK payload following a validated long PLCP header. */
final class WifiCckDecoder {
	private static final int[] BARKER = {1,-1,1,1,-1,1,1,1,-1,-1,-1};
	private static final int[][] CODE_I = new int[64][8], CODE_Q = new int[64][8];
	private static final int[] COS = {1,0,-1,0}, SIN = {0,1,0,-1};
	private static final int[] DIFFERENTIAL_DIBIT = {0,2,3,1};
	static {
		for (int bits = 0; bits < 64; bits++) {
			// The three absolute phase dibits are binary coded, first bit in time is MSB.
			int p2 = (bits & 1) * 2 + (bits >>> 1 & 1);
			int p3 = (bits >>> 2 & 1) * 2 + (bits >>> 3 & 1);
			int p4 = (bits >>> 4 & 1) * 2 + (bits >>> 5 & 1);
			int[] phases = {p2+p3+p4,p3+p4,p2+p4,p4+2,p2+p3,p3,p2+2,0};
			for (int chip = 0; chip < 8; chip++) {
				CODE_I[bits][chip] = COS[phases[chip] & 3];
				CODE_Q[bits][chip] = SIN[phases[chip] & 3];
			}
		}
	}

	private WifiCckDecoder() { }

	static byte[] decode11(float[] re, float[] im, int start, int sampleRateHz,
			int payloadAt, int octets, int polarity) {
		double symbolSamples = sampleRateHz / 1_000_000d;
		double chipSamples = sampleRateHz / 11_000_000d;
		// PLCP acquisition accepts several chip phases. Refine within that symbol
		// before switching from the 11-chip Barker code to 8-chip CCK symbols.
		double bestStart = start, bestPower = -1d;
		for (int step = -16; step <= 16; step++) {
			double candidate = start + step * chipSamples / 8d;
			if (!fits(re.length, candidate, symbolSamples, chipSamples, payloadAt, octets)) continue;
			double[] header = barker(re, im, candidate, symbolSamples, chipSamples, payloadAt);
			double power = 0d;
			for (double value : header) power += value * value;
			if (power > bestPower) { bestPower = power; bestStart = candidate; }
		}
		if (bestPower < 0d) return null;
		byte[] first = null;
		int[] timingSteps = {0,-1,1,-2,2};
		for (int step : timingSteps) {
			double candidate = bestStart + step * chipSamples / 8d;
			if (!fits(re.length, candidate, symbolSamples, chipSamples, payloadAt, octets)) continue;
			// DBPSK headers are insensitive to I/Q conjugation; CCK is not.
			for (int orientation = 1; orientation >= -1; orientation -= 2) {
				byte[] psdu = demodulate(re, im, candidate, symbolSamples, chipSamples,
						payloadAt, octets, polarity, orientation);
				if (first == null) first = psdu;
				if (WifiMacFrame.validFcs(psdu)) return psdu;
			}
		}
		return first;
	}

	private static boolean fits(int samples, double start, double symbolSamples,
			double chipSamples, int payloadAt, int octets) {
		return start >= 0d && start + (payloadAt + 1) * symbolSamples
				+ (octets * 8 - 1) * chipSamples + 1 < samples;
	}

	private static byte[] demodulate(float[] re, float[] im, double start,
			double symbolSamples, double chipSamples, int payloadAt, int octets,
			int polarity, int orientation) {
		double[] header = barker(re, im, start, symbolSamples, chipSamples, payloadAt);
		// bits[n] of the header decoder describes the transition n -> n+1.
		int[] scrambled = new int[payloadAt + octets * 8];
		for (int n = payloadAt - 7; n < payloadAt; n++)
			scrambled[n] = header[n*2] * header[n*2+2]
					+ header[n*2+1] * header[n*2+3] < 0d ? 1 : 0;
		double previousI = header[payloadAt*2], previousQ = header[payloadAt*2+1] * orientation;
		double payloadStart = start + (payloadAt + 1) * symbolSamples;
		double[] chipI = new double[8], chipQ = new double[8];
		for (int symbol = 0; symbol < octets; symbol++) {
			for (int chip = 0; chip < 8; chip++) {
				double at = payloadStart + (symbol * 8 + chip) * chipSamples;
				chipI[chip] = interpolate(re, at);
				chipQ[chip] = interpolate(im, at) * orientation;
			}
			double best = -1d, symbolI = 0d, symbolQ = 0d;
			int code = 0;
			for (int candidate = 0; candidate < 64; candidate++) {
				double r = 0d, i = 0d;
				for (int chip = 0; chip < 8; chip++) {
					r += chipI[chip] * CODE_I[candidate][chip] + chipQ[chip] * CODE_Q[candidate][chip];
					i += chipQ[chip] * CODE_I[candidate][chip] - chipI[chip] * CODE_Q[candidate][chip];
				}
				double power = r*r + i*i;
				if (power > best) { best = power; code = candidate; symbolI = r; symbolQ = i; }
			}
			double delta = Math.atan2(symbolQ * previousI - symbolI * previousQ,
					symbolI * previousI + symbolQ * previousQ) - (symbol & 1) * Math.PI;
			int quarter = (int)Math.round(delta / (Math.PI / 2d)) & 3;
			int value = code << 2 | DIFFERENTIAL_DIBIT[quarter];
			for (int bit = 0; bit < 8; bit++) scrambled[payloadAt + symbol*8 + bit] = value >>> bit & 1;
			previousI = symbolI; previousQ = symbolQ;
		}
		byte[] psdu = new byte[octets];
		for (int n = 0; n < octets * 8; n++) {
			int at = payloadAt + n;
			int bit = scrambled[at] ^ scrambled[at-4] ^ scrambled[at-7] ^ polarity;
			psdu[n / 8] |= bit << (n & 7);
		}
		return psdu;
	}

	private static double[] barker(float[] re, float[] im, double start,
			double symbolSamples, double chipSamples, int lastSymbol) {
		double[] output = new double[(lastSymbol + 1) * 2];
		for (int symbol = 0; symbol <= lastSymbol; symbol++)
			for (int chip = 0; chip < 11; chip++) {
				double at = start + symbol * symbolSamples + chip * chipSamples;
				output[symbol*2] += interpolate(re, at) * BARKER[chip];
				output[symbol*2+1] += interpolate(im, at) * BARKER[chip];
			}
		return output;
	}

	private static double interpolate(float[] samples, double at) {
		int left = (int)at;
		return samples[left] + (samples[left+1] - samples[left]) * (at - left);
	}
}
