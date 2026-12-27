// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.Arrays;
import java.util.Random;


public final class LteCellsFecTest {
	public static void main(String[] args) {
		Random random = new Random(5);
		byte[] bits = randomBits(random, 100);
		byte[] crc = LteCellsFec.appendCrc(bits, LteCellsFec.CRC24A, 24, 0);
		check(LteCellsFec.checkCrc(crc, LteCellsFec.CRC24A, 24, 0), "CRC24A");
		crc[17] ^= 1;
		check(!LteCellsFec.checkCrc(crc, LteCellsFec.CRC24A, 24, 0), "CRC24A corruption");
		crc = LteCellsFec.appendCrc(bits, LteCellsFec.CRC16, 16, 0xffff);
		check(LteCellsFec.checkCrc(crc, LteCellsFec.CRC16, 16, 0xffff)
				&& !LteCellsFec.checkCrc(crc, LteCellsFec.CRC16, 16, 0), "masked CRC16");
		byte[] a = LteCellsFec.gold(0, 64), b = LteCellsFec.gold(1, 64);
		int ones = 0; for (byte v : a) ones += v;
		check(ones > 10 && !Arrays.equals(a, b), "Gold sequence");
		for (int k : new int[] {40, 43, 57}) {
			int bad = 0;
			for (int trial = 0; trial < 50; trial++) {
				byte[] input = randomBits(random, k);
				byte[] coded = LteCellsFec.convRateMatch(LteCellsFec.convEncode(input), 576);
				float[] llr = new float[coded.length];
				for (int i = 0; i < llr.length; i++) llr[i] = (coded[i] == 0 ? 2f : -2f) + (float)random.nextGaussian() * 1.4f;
				if (!Arrays.equals(input, LteCellsFec.viterbiTb(LteCellsFec.convRateRecover(llr, k), k))) bad++;
			}
			check(bad <= 1, "convolutional round trip K=" + k + " failures=" + bad);
		}
		check(LteCellsFec.turboSizeFor(41) == 48 && LteCellsFec.turboSizeFor(6145) == 0, "turbo sizes");
		for (int bsize : new int[] {64, 300, 1000}) {
			int k = LteCellsFec.turboSizeFor(bsize), filler = k - bsize;
			for (int rv = 0; rv < 4; rv++) {
				byte[] input = randomBits(random, k); Arrays.fill(input, 0, filler, (byte)0);
				byte[] encoded = LteCellsFec.turboRateMatch(LteCellsFec.turboEncode(input), k, filler, bsize * 2 + 40, rv);
				float[] llr = new float[encoded.length], recovered = new float[3 * (k+4)];
				for (int i = 0; i < llr.length; i++) llr[i] = (encoded[i] == 0 ? 1.6f : -1.6f) + (float)random.nextGaussian();
				LteCellsFec.turboRateRecover(llr, k, filler, rv, recovered);
				byte[] decoded = new byte[k]; LteCellsFec.turboDecode(recovered, k, filler, 8, decoded, null);
				check(Arrays.equals(input, decoded), "turbo B=" + bsize + " rv=" + rv);
			}
		}
		System.out.println("LTE Cells FEC tests passed");
	}
	private static byte[] randomBits(Random random, int n) {
		byte[] bits = new byte[n]; for (int i = 0; i < n; i++) bits[i] = (byte)random.nextInt(2); return bits;
	}
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
