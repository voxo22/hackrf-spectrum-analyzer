package jspectrumanalyzer.iq;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Random;

/** Deterministic BG2 encode/rate-match/decode checks for the supported SIB1 profiles. */
final class NrLdpcDecoderTest {
	private NrLdpcDecoderTest() {}

	public static void main(String[] args) throws Exception {
		checkProfile(120, 24, 192, 0, "BG2_96", false);
		checkProfile(176, 32, 1536, 0, "BG2_32", false);
		checkProfile(640, 72, 5280, 0, "BG2_72", false);
		checkProfile(768, 80, 6480, 0, "BG2_80", false);
		checkProfile(808, 88, 6720, 0, "BG2_88", false);
		checkProfile(928, 96, 3024, 3, "BG2_96", false);
		checkProfile(1032, 112, 1536, 0, "BG2_112", false);
		checkProfile(1032, 112, 8640, 0, "BG2_112", true);
		checkProfileV2(1224, 128, 1824, 0, "BG2_32", false);
		checkProfileV2(208, 28, 1800, 0, "BG2_112", false);
		checkProfileV2(552, 64, 4200, 0, "BG2_32", false);
		checkProfileV2(704, 72, 5400, 0, "BG2_72", false);
		checkProfileV2(856, 88, 6720, 0, "BG2_88", false);
		checkProfileV2(984, 104, 7800, 0, "SET_6", false);
		checkProfileV2(1120, 120, 9000, 0, "SET_7", false);
		checkSrsranBg2ReferenceVector();
		checkCrcMatchWithInvalidParity();
	}

	private static void checkCrcMatchWithInvalidParity() throws Exception {
		int tbs = 120, z = 24, b = tbs + 16;
		int[] block = new int[10 * z];
		block[2 * z + 2] = 1;
		appendCrc16(block, tbs);
		if (!crc16Ok(block, b)) throw new AssertionError("Fixture CRC is invalid");
		double[] circular = new double[50 * z];
		Arrays.fill(circular, 100d);
		for (int bit = 2 * z; bit < b; bit++) circular[bit - 2 * z] = block[bit] == 0 ? 100 : -100;
		java.lang.reflect.Method method = NrLdpcDecoder.class.getDeclaredMethod("decodeRecovered",
				double[].class, int.class, int.class, double.class, int.class, boolean.class);
		method.setAccessible(true);
		NrLdpcDecoder.Result result = (NrLdpcDecoder.Result)method.invoke(null,
				circular, tbs, circular.length, 0d, 0, false);
		if (result.syndromeErrors == 0 || result.crcOk)
			throw new AssertionError("CRC match with inconsistent LDPC parity was accepted");
		System.out.println("False CRC with invalid LDPC parity rejected");
	}

	private static void checkSrsranBg2ReferenceVector() throws Exception {
		String message = "00111111110---------";
		String codeword = "1111110---------110000001111001111001100001111111111000000000011000011000011111100000011111111000011";
		int z = 2;
		int[] variables = new int[52 * z];
		for (int i = 0; i < message.length(); i++)
			variables[i] = message.charAt(i) == '1' ? 1 : 0;
		for (int i = 0; i < codeword.length(); i++)
			variables[2 * z + i] = codeword.charAt(i) == '1' ? 1 : 0;
		int errors = 0;
		for (int[] row : graph("BG2_32")) for (int i = 0; i < z; i++) {
			int parity = 0;
			for (int edge = 0; edge < row.length / 2; edge++)
				parity ^= variables[row[2 * edge] * z
						+ (i + row[2 * edge + 1]) % z];
			errors += parity;
		}
		if (errors != 0) throw new AssertionError("srsRAN BG2 reference syndrome " + errors);
		System.out.println("srsRAN BG2 reference vector OK");
	}

	private static void checkProfile(int transportBlockBits, int z, int e, int rv, String graphName,
			boolean noisyCheck) throws Exception {
		checkProfile(transportBlockBits, z, e, rv, graphName, noisyCheck, false);
	}

	private static void checkProfileV2(int transportBlockBits, int z, int e, int rv,
			String graphName, boolean noisyCheck) throws Exception {
		checkProfile(transportBlockBits, z, e, rv, graphName, noisyCheck, true);
	}

	private static void checkProfile(int transportBlockBits, int z, int e, int rv, String graphName,
			boolean noisyCheck, boolean v2) throws Exception {
		int b = transportBlockBits + 16;
		int[] block = new int[10 * z];
		Random random = new Random(0x5a17b1L + transportBlockBits);
		for (int i = 0; i < transportBlockBits; i++) block[i] = random.nextBoolean() ? 1 : 0;
		appendCrc16(block, transportBlockBits);
		if (!crc16Ok(block, b)) throw new AssertionError("Test CRC construction failed");

		int[][] graph = graph(graphName);
		int[] codeword = encodeBg2(block, graph, z,
				!"BG2_112".equals(graphName) && !"SET_7".equals(graphName));
		double[] llrs = rateMatch(codeword, b - 2 * z, 8 * z, e,
				new int[] { 0, 13, 25, 43 }[rv] * z);
		NrLdpcDecoder.Result decoded = v2 ? NrLdpcDecoder.decodeV2(llrs, transportBlockBits, rv)
				: NrLdpcDecoder.decode(llrs, transportBlockBits, rv);
		if (!decoded.crcOk) throw new AssertionError("LDPC CRC failed after " + decoded.iterations + " iterations");
		byte[] expected = bytes(block, transportBlockBits);
		if (!Arrays.equals(expected, decoded.payload)) throw new AssertionError("Decoded payload differs");
		System.out.println("BG2 Zc=" + z + " rate-match/decode OK in "
				+ decoded.iterations + " iteration(s)");

		if (!noisyCheck) return;
		double[] noisy = llrs.clone();
		Random noise = new Random(0x38_212L);
		for (int i = 0; i < noisy.length; i++) if (noise.nextDouble() < 0.03) noisy[i] = -noisy[i];
		NrLdpcDecoder.Result corrected = v2
				? NrLdpcDecoder.decodeV2(noisy, transportBlockBits, rv)
				: NrLdpcDecoder.decode(noisy, transportBlockBits, rv);
		if (!corrected.crcOk) throw new AssertionError("LDPC failed to correct 3% hard errors");
		System.out.println("BG2 Zc=" + z + " corrected 3% hard errors in "
				+ corrected.iterations + " iteration(s)");
	}

	private static int[][] graph(String name) throws Exception {
		Field field = (name.startsWith("SET_") ? NrV2LdpcGraphs.class : NrLdpcDecoder.class)
				.getDeclaredField(name);
		field.setAccessible(true);
		return (int[][])field.get(null);
	}

	private static int[] encodeBg2(int[] input, int[][] graph, int z, boolean set1) {
		int[][] aux = new int[42][z];
		for (int row = 0; row < graph.length; row++) {
			for (int edge = 0; edge < graph[row].length / 2; edge++) {
				int column = graph[row][2 * edge], shift = graph[row][2 * edge + 1];
				if (column >= 10) continue;
				for (int i = 0; i < z; i++) aux[row][i] ^= input[column * z + (i + shift) % z];
			}
		}

		int[] output = new int[50 * z];
		System.arraycopy(input, 2 * z, output, 0, 8 * z);
		for (int i = 0; i < z; i++) {
			int source = set1 ? Math.floorMod(i - 1, z) : i;
			output[8 * z + i] = aux[0][source] ^ aux[1][source]
					^ aux[2][source] ^ aux[3][source];
		}
		for (int i = 0; i < z; i++) {
			int p0 = output[8 * z + (set1 ? i : (i + 1) % z)];
			output[9 * z + i] = aux[0][i] ^ p0;
			output[10 * z + i] = aux[1][i] ^ output[9 * z + i];
			output[11 * z + i] = aux[3][i] ^ p0;
		}
		for (int row = 4; row < graph.length; row++) {
			for (int i = 0; i < z; i++) {
				int value = aux[row][i];
				for (int edge = 0; edge < graph[row].length / 2; edge++) {
					int column = graph[row][2 * edge], shift = graph[row][2 * edge + 1];
					if (column >= 10 && column < 14)
						value ^= output[(column - 2) * z + (i + shift) % z];
				}
				output[(10 + row - 2) * z + i] = value;
			}
		}
		return output;
	}

	private static double[] rateMatch(int[] codeword, int firstFiller, int endFiller, int e, int k0) {
		int[] selected = new int[e];
		int at = 0, walked = 0;
		while (at < selected.length) {
			int index = (k0 + walked++) % codeword.length;
			if (index >= firstFiller && index < endFiller) continue;
			selected[at++] = codeword[index];
		}
		double[] interleaved = new double[e];
		int columns = e / 2;
		for (int j = 0; j < columns; j++) for (int i = 0; i < 2; i++)
			interleaved[2 * j + i] = selected[i * columns + j] == 0 ? 8d : -8d;
		return interleaved;
	}

	private static void appendCrc16(int[] bits, int payloadBits) {
		int crc = 0;
		for (int i = 0; i < payloadBits; i++) crc = crcStep(crc, bits[i]);
		for (int i = 0; i < 16; i++) bits[payloadBits + i] = (crc >>> (15 - i)) & 1;
	}

	private static int crcStep(int crc, int bit) {
		int feedback = ((crc >>> 15) & 1) ^ bit;
		crc = (crc << 1) & 0xffff;
		return feedback == 0 ? crc : crc ^ 0x1021;
	}

	private static boolean crc16Ok(int[] bits, int length) {
		int crc = 0;
		for (int i = 0; i < length; i++) crc = crcStep(crc, bits[i]);
		return crc == 0;
	}

	private static byte[] bytes(int[] bits, int length) {
		byte[] result = new byte[length / 8];
		for (int i = 0; i < length; i++) result[i / 8] |= bits[i] << (7 - (i & 7));
		return result;
	}
}
