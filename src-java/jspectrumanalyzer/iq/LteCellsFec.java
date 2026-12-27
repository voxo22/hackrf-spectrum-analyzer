// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.Arrays;


final class LteCellsFec {
	static final int CRC24A = 0x864cfb, CRC24B = 0x800063, CRC16 = 0x1021;
	static final int CRC8 = 0x9b, CRC24C = 0xb2b117, CRC11 = 0x621, CRC6 = 0x21;
	static final int[] SUBBLOCK_PERM = {0,16,8,24,4,20,12,28,2,18,10,26,6,22,14,30,
			1,17,9,25,5,21,13,29,3,19,11,27,7,23,15,31};
	static final int[] SUBBLOCK_PERM_CONV = {1,17,9,25,5,21,13,29,3,19,11,27,7,23,15,31,
			0,16,8,24,4,20,12,28,2,18,10,26,6,22,14,30};
	private static final int[] G = {0133, 0171, 0165};
	
	private static final int[][] QPP = {
		{40,3,10},
		{48,7,12},
		{56,19,42},
		{64,7,16},
		{72,7,18},
		{80,11,20},
		{88,5,22},
		{96,11,24},
		{104,7,26},
		{112,41,84},
		{120,103,90},
		{128,15,32},
		{136,9,34},
		{144,17,108},
		{152,9,38},
		{160,21,120},
		{168,101,84},
		{176,21,44},
		{184,57,46},
		{192,23,48},
		{200,13,50},
		{208,27,52},
		{216,11,36},
		{224,27,56},
		{232,85,58},
		{240,29,60},
		{248,33,62},
		{256,15,32},
		{264,17,198},
		{272,33,68},
		{280,103,210},
		{288,19,36},
		{296,19,74},
		{304,37,76},
		{312,19,78},
		{320,21,120},
		{328,21,82},
		{336,115,84},
		{344,193,86},
		{352,21,44},
		{360,133,90},
		{368,81,46},
		{376,45,94},
		{384,23,48},
		{392,243,98},
		{400,151,40},
		{408,155,102},
		{416,25,52},
		{424,51,106},
		{432,47,72},
		{440,91,110},
		{448,29,168},
		{456,29,114},
		{464,247,58},
		{472,29,118},
		{480,89,180},
		{488,91,122},
		{496,157,62},
		{504,55,84},
		{512,31,64},
		{528,17,66},
		{544,35,68},
		{560,227,420},
		{576,65,96},
		{592,19,74},
		{608,37,76},
		{624,41,234},
		{640,39,80},
		{656,185,82},
		{672,43,252},
		{688,21,86},
		{704,155,44},
		{720,79,120},
		{736,139,92},
		{752,23,94},
		{768,217,48},
		{784,25,98},
		{800,17,80},
		{816,127,102},
		{832,25,52},
		{848,239,106},
		{864,17,48},
		{880,137,110},
		{896,215,112},
		{912,29,114},
		{928,15,58},
		{944,147,118},
		{960,29,60},
		{976,59,122},
		{992,65,124},
		{1008,55,84},
		{1024,31,64},
		{1056,17,66},
		{1088,171,204},
		{1120,67,140},
		{1152,35,72},
		{1184,19,74},
		{1216,39,76},
		{1248,19,78},
		{1280,199,240},
		{1312,21,82},
		{1344,211,252},
		{1376,21,86},
		{1408,43,88},
		{1440,149,60},
		{1472,45,92},
		{1504,49,846},
		{1536,71,48},
		{1568,13,28},
		{1600,17,80},
		{1632,25,102},
		{1664,183,104},
		{1696,55,954},
		{1728,127,96},
		{1760,27,110},
		{1792,29,112},
		{1824,29,114},
		{1856,57,116},
		{1888,45,354},
		{1920,31,120},
		{1952,59,610},
		{1984,185,124},
		{2016,113,420},
		{2048,31,64},
		{2112,17,66},
		{2176,171,136},
		{2240,209,420},
		{2304,253,216},
		{2368,367,444},
		{2432,265,456},
		{2496,181,468},
		{2560,39,80},
		{2624,27,164},
		{2688,127,504},
		{2752,143,172},
		{2816,43,88},
		{2880,29,300},
		{2944,45,92},
		{3008,157,188},
		{3072,47,96},
		{3136,13,28},
		{3200,111,240},
		{3264,443,204},
		{3328,51,104},
		{3392,51,212},
		{3456,451,192},
		{3520,257,220},
		{3584,57,336},
		{3648,313,228},
		{3712,271,232},
		{3776,179,236},
		{3840,331,120},
		{3904,363,244},
		{3968,375,248},
		{4032,127,168},
		{4096,31,64},
		{4160,33,130},
		{4224,43,264},
		{4288,33,134},
		{4352,477,408},
		{4416,35,138},
		{4480,233,280},
		{4544,357,142},
		{4608,337,480},
		{4672,37,146},
		{4736,71,444},
		{4800,71,120},
		{4864,37,152},
		{4928,39,462},
		{4992,127,234},
		{5056,39,158},
		{5120,39,80},
		{5184,31,96},
		{5248,113,902},
		{5312,41,166},
		{5376,251,336},
		{5440,43,170},
		{5504,21,86},
		{5568,43,174},
		{5632,45,176},
		{5696,45,178},
		{5760,161,120},
		{5824,89,182},
		{5888,323,184},
		{5952,47,186},
		{6016,23,94},
		{6080,47,190},
		{6144,263,480}
	};
	private LteCellsFec() { }

	static int crc(byte[] bits, int count, int poly, int length) {
		int top = 1 << (length - 1), mask = length == 32 ? -1 : (1 << length) - 1, r = 0;
		for (int i = 0; i < count; i++) {
			boolean feedback = ((r & top) != 0) ^ ((bits[i] & 1) != 0);
			r = (r << 1) & mask;
			if (feedback) r ^= poly;
		}
		return r & mask;
	}

	static byte[] appendCrc(byte[] bits, int poly, int length, int xorMask) {
		int value = crc(bits, bits.length, poly, length) ^ xorMask;
		byte[] result = Arrays.copyOf(bits, bits.length + length);
		for (int i = 0; i < length; i++) result[bits.length + i] = (byte)((value >>> (length - 1 - i)) & 1);
		return result;
	}

	static boolean checkCrc(byte[] bits, int poly, int length, int xorMask) {
		if (bits.length < length) return false;
		int count = bits.length - length, value = 0;
		for (int i = count; i < bits.length; i++) value = (value << 1) | bits[i];
		return (crc(bits, count, poly, length) ^ xorMask) == value;
	}

	static byte[] gold(int cinit, int length) {
		int nc = 1600, n = length + nc + 31;
		byte[] x1 = new byte[n], x2 = new byte[n], result = new byte[length];
		x1[0] = 1;
		for (int i = 0; i < 31; i++) x2[i] = (byte)((cinit >>> i) & 1);
		for (int i = 0; i + 31 < n; i++) {
			x1[i + 31] = (byte)(x1[i + 3] ^ x1[i]);
			x2[i + 31] = (byte)(x2[i + 3] ^ x2[i + 2] ^ x2[i + 1] ^ x2[i]);
		}
		for (int i = 0; i < length; i++) result[i] = (byte)(x1[i + nc] ^ x2[i + nc]);
		return result;
	}

	static byte[] convEncode(byte[] input) {
		int k = input.length, reg = 0;
		byte[] output = new byte[3 * k];
		for (int j = 0; j < 6 && j < k; j++) reg |= (input[k - 1 - j] & 1) << (5 - j);
		for (int i = 0; i < k; i++) {
			int w = ((input[i] & 1) << 6) | reg;
			for (int s = 0; s < 3; s++) output[s * k + i] = (byte)(Integer.bitCount(w & G[s]) & 1);
			reg = w >>> 1;
		}
		return output;
	}

	static int[] subblockMap(int d, boolean turboStream2, int[] perm) {
		int rows = (d + 31) / 32, kpi = 32 * rows, dummy = kpi - d;
		int[] map = new int[kpi];
		for (int k = 0; k < kpi; k++) {
			int y = !turboStream2 ? (k % rows) * 32 + perm[k / rows]
					: (SUBBLOCK_PERM[k / rows] + 32 * (k % rows) + 1) % kpi;
			map[k] = y - dummy;
		}
		return map;
	}

	private static int[] convBuffer(int k) {
		int[] map = subblockMap(k, false, SUBBLOCK_PERM_CONV), buffer = new int[3 * map.length];
		for (int s = 0; s < 3; s++) for (int i = 0; i < map.length; i++)
			buffer[s * map.length + i] = map[i] < 0 ? -1 : s * k + map[i];
		return buffer;
	}

	static byte[] convRateMatch(byte[] data, int length) {
		if (data.length == 0 && length != 0) throw new IllegalArgumentException("empty convolutional block");
		int[] buffer = convBuffer(data.length / 3);
		byte[] out = new byte[length];
		for (int i = 0, j = 0; i < length; j++) { int p = buffer[j % buffer.length]; if (p >= 0) out[i++] = data[p]; }
		return out;
	}

	static float[] convRateRecover(float[] input, int k) {
		if (k == 0 && input.length != 0) throw new IllegalArgumentException("empty convolutional block");
		int[] buffer = convBuffer(k);
		float[] out = new float[3 * k];
		for (int i = 0, j = 0; i < input.length; j++) { int p = buffer[j % buffer.length]; if (p >= 0) out[p] += input[i++]; }
		return out;
	}

	static int turboSizeFor(int b) {
		for (int[] q : QPP) if (q[0] >= b) return q[0];
		return 0;
	}

	static int[] qpp(int k) {
		int f1 = 0, f2 = 0;
		for (int[] q : QPP) if (q[0] == k) { f1 = q[1]; f2 = q[2]; break; }
		int[] pi = new int[k];
		for (int i = 0; i < k; i++) pi[i] = (int)(((long)f1 * i + (long)f2 * i % k * i) % k);
		return pi;
	}

	private static void rscEncode(byte[] c, byte[] z, byte[] tx, byte[] tz) {
		int s1 = 0, s2 = 0, s3 = 0;
		for (int k = 0; k < c.length; k++) {
			int a = c[k] ^ s2 ^ s3;
			z[k] = (byte)(a ^ s1 ^ s3); s3 = s2; s2 = s1; s1 = a;
		}
		for (int k = 0; k < 3; k++) {
			tx[k] = (byte)(s2 ^ s3); tz[k] = (byte)(s1 ^ s3); s3 = s2; s2 = s1; s1 = 0;
		}
	}

	static byte[] turboEncode(byte[] c) {
		int k = c.length, l = k + 4; int[] pi = qpp(k);
		byte[] ci = new byte[k], z = new byte[k], zi = new byte[k], x1 = new byte[3], z1 = new byte[3], x2 = new byte[3], z2 = new byte[3];
		for (int i = 0; i < k; i++) ci[i] = c[pi[i]];
		rscEncode(c, z, x1, z1); rscEncode(ci, zi, x2, z2);
		byte[] d = new byte[3 * l];
		for (int i = 0; i < k; i++) { d[i] = c[i]; d[l+i] = z[i]; d[2*l+i] = zi[i]; }
		d[k] = x1[0]; d[k+1] = z1[1]; d[k+2] = x2[0]; d[k+3] = z2[1];
		d[l+k] = z1[0]; d[l+k+1] = x1[2]; d[l+k+2] = z2[0]; d[l+k+3] = x2[2];
		d[2*l+k] = x1[1]; d[2*l+k+1] = z1[2]; d[2*l+k+2] = x2[1]; d[2*l+k+3] = z2[2];
		return d;
	}

	private static int[] turboBuffer(int k, int filler) {
		int d = k + 4, rows = (d + 31) / 32, kpi = 32 * rows;
		int[] m01 = subblockMap(d, false, SUBBLOCK_PERM), m2 = subblockMap(d, true, SUBBLOCK_PERM), w = new int[3 * kpi];
		for (int i = 0; i < kpi; i++) {
			int v = m01[i], v2 = m2[i];
			w[i] = v < filler ? -1 : v;
			w[kpi + 2*i] = v < filler ? -1 : d + v;
			w[kpi + 2*i + 1] = v2 < 0 ? -1 : 2*d + v2;
		}
		return w;
	}

	private static int turboK0(int k, int rv) {
		int rows = (k + 4 + 31) / 32, ncb = 3 * 32 * rows;
		return rows * (2 * ((ncb + 8 * rows - 1) / (8 * rows)) * rv + 2);
	}

	static byte[] turboRateMatch(byte[] data, int k, int filler, int length, int rv) {
		int[] w = turboBuffer(k, filler); int k0 = turboK0(k, rv);
		byte[] result = new byte[length];
		for (int i = 0, j = 0; i < length; j++) { int p = w[(k0 + j) % w.length]; if (p >= 0) result[i++] = data[p]; }
		return result;
	}

	static void turboRateRecover(float[] input, int k, int filler, int rv, float[] out) {
		int[] w = turboBuffer(k, filler); int k0 = turboK0(k, rv);
		if (out.length != 3 * (k + 4)) throw new IllegalArgumentException("invalid turbo output length");
		for (int i = 0, j = 0; i < input.length; j++) { int p = w[(k0 + j) % w.length]; if (p >= 0) out[p] += input[i++]; }
	}

	private static float gamma(int time, int state, int u, int k, float[] sys, float[] parity,
			float[] prior, float[] tx, float[] tz, int[][] z) {
		if (time < k) return 0.5f * ((sys[time] + prior[time]) * (u != 0 ? -1f : 1f)
				+ parity[time] * (z[state][u] != 0 ? -1f : 1f));
		if (u != (((state >>> 1) & 1) ^ (state & 1))) return Float.NEGATIVE_INFINITY;
		return 0.5f * (tx[time - k] * (u != 0 ? -1f : 1f) + tz[time - k] * (z[state][u] != 0 ? -1f : 1f));
	}

	private static void bcjr(float[] sys, float[] parity, float[] prior, float[] tx, float[] tz, float[] out) {
		int k = sys.length, n = k + 3;
		float[] a = new float[(n + 1) * 8], b = new float[(n + 1) * 8];
		Arrays.fill(a, -1e30f); Arrays.fill(b, -1e30f); a[0] = 0;
		int[][] next = new int[8][2], z = new int[8][2];
		for (int s = 0; s < 8; s++) for (int u = 0; u < 2; u++) {
			int s1 = (s >>> 2) & 1, s2 = (s >>> 1) & 1, s3 = s & 1, v = u ^ s2 ^ s3;
			z[s][u] = v ^ s1 ^ s3; next[s][u] = (v << 2) | (s1 << 1) | s2;
		}
		for (int t = 0; t < n; t++) {
			for (int s = 0; s < 8; s++) {
				if (a[t*8+s] < -1e29f) continue;
				for (int u = 0; u < 2; u++) {
					float g = gamma(t, s, u, k, sys, parity, prior, tx, tz, z);
					if (g == Float.NEGATIVE_INFINITY) continue;
					int index = (t+1)*8 + next[s][u]; a[index] = Math.max(a[index], a[t*8+s] + g);
				}
			}
			float max = -1e30f; for (int s = 0; s < 8; s++) max = Math.max(max, a[(t+1)*8+s]);
			for (int s = 0; s < 8; s++) a[(t+1)*8+s] -= max;
		}
		b[n*8] = 0;
		for (int t = n-1; t >= 0; t--) {
			for (int s = 0; s < 8; s++) for (int u = 0; u < 2; u++) {
				float g = gamma(t, s, u, k, sys, parity, prior, tx, tz, z);
				float bn = b[(t+1)*8 + next[s][u]];
				if (g != Float.NEGATIVE_INFINITY && bn >= -1e29f) b[t*8+s] = Math.max(b[t*8+s], bn + g);
			}
			float max = -1e30f; for (int s = 0; s < 8; s++) max = Math.max(max, b[t*8+s]);
			for (int s = 0; s < 8; s++) b[t*8+s] -= max;
			if (t < k) {
				float m0 = -1e30f, m1 = -1e30f;
				for (int s = 0; s < 8; s++) {
					if (a[t*8+s] < -1e29f) continue;
					for (int u = 0; u < 2; u++) {
						float v = a[t*8+s] + gamma(t, s, u, k, sys, parity, prior, tx, tz, z) + b[(t+1)*8+next[s][u]];
						if (u != 0) m1 = Math.max(m1, v); else m0 = Math.max(m0, v);
					}
				}
				out[t] = m0 - m1;
			}
		}
	}

	interface TurboCheck { boolean check(byte[] bits); }
	static boolean turboDecode(float[] d, int k, int filler, int iterations, byte[] out, TurboCheck check) {
		int l = k+4; int[] pi = qpp(k);
		float[] sys = Arrays.copyOfRange(d, 0, k), sysI = new float[k], la = new float[k], le = new float[k], laI = new float[k], total = new float[k];
		float[] par1 = Arrays.copyOfRange(d, l, l+k), par2 = Arrays.copyOfRange(d, 2*l, 2*l+k);
		for (int i = 0; i < filler; i++) sys[i] = 50f;
		for (int i = 0; i < k; i++) sysI[i] = sys[pi[i]];
		float[] tx1 = {d[k],d[2*l+k],d[l+k+1]}, tz1 = {d[l+k],d[k+1],d[2*l+k+1]};
		float[] tx2 = {d[k+2],d[2*l+k+2],d[l+k+3]}, tz2 = {d[l+k+2],d[k+3],d[2*l+k+3]};
		Arrays.fill(out, (byte)0);
		for (int it = 0; it < iterations; it++) {
			bcjr(sys, par1, la, tx1, tz1, total);
			for (int i = 0; i < k; i++) le[i] = 0.75f * (total[i] - sys[i] - la[i]);
			for (int i = 0; i < k; i++) laI[i] = le[pi[i]];
			bcjr(sysI, par2, laI, tx2, tz2, total);
			for (int i = 0; i < k; i++) { int p = pi[i]; la[p] = 0.75f * (total[i] - sysI[i] - laI[i]); out[p] = (byte)(total[i] < 0 ? 1 : 0); }
			if (check != null && check.check(out)) return true;
		}
		return check == null;
	}

	static byte[] viterbiTb(float[] llr, int k) {
		if (k == 0) return new byte[0];
		int n = 3 * k;
		float[] pm = new float[64], nm = new float[64];
		byte[] decisions = new byte[n * 64];
		for (int t = 0; t < n; t++) {
			int pos = t % k;
			float l0 = llr[pos], l1 = llr[k + pos], l2 = llr[2 * k + pos], max = -1e30f;
			for (int ns = 0; ns < 64; ns++) {
				int u = ns >>> 5, bestBit = 0;
				float best = -1e30f;
				for (int b = 0; b < 2; b++) {
					int reg = ((ns & 31) << 1) | b, w = (u << 6) | reg;
					float metric = pm[reg] + ((Integer.bitCount(w & G[0]) & 1) != 0 ? -l0 : l0)
							+ ((Integer.bitCount(w & G[1]) & 1) != 0 ? -l1 : l1)
							+ ((Integer.bitCount(w & G[2]) & 1) != 0 ? -l2 : l2);
					if (metric > best) { best = metric; bestBit = b; }
				}
				nm[ns] = best; decisions[t * 64 + ns] = (byte)bestBit; max = Math.max(max, best);
			}
			for (int s = 0; s < 64; s++) pm[s] = nm[s] - max;
		}
		int state = 0;
		for (int s = 1; s < 64; s++) if (pm[s] > pm[state]) state = s;
		byte[] all = new byte[n];
		for (int t = n - 1; t >= 0; t--) { all[t] = (byte)(state >>> 5); state = ((state & 31) << 1) | decisions[t * 64 + state]; }
		return Arrays.copyOfRange(all, k, 2 * k);
	}
}
