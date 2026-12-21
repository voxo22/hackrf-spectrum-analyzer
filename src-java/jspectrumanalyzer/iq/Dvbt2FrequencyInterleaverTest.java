package jspectrumanalyzer.iq;

public final class Dvbt2FrequencyInterleaverTest {
	public static void main(String[] args) {
		int[] fft={2048,8192,4096,1024,16384,32768};
		for(int mode=0;mode<fft.length;mode++)for(int odd=0;odd<2;odd++) {
			int cells=fft[mode]*7/10;int[] sequence=Dvbt2FrequencyInterleaver.sequence(mode,cells,odd!=0);boolean[] seen=new boolean[cells];
			for(int value:sequence){if(value<0||value>=cells||seen[value])throw new AssertionError("frequency permutation");seen[value]=true;}
		}
		int[] even=Dvbt2FrequencyInterleaver.sequence(5,22432,false),odd=Dvbt2FrequencyInterleaver.sequence(5,22432,true);
		for(int i=0;i<odd.length;i++)if(even[odd[i]]!=i)throw new AssertionError("32K inverse");
		System.out.println("DVB-T2 frequency interleaver tests passed");
	}
}
