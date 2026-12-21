package jspectrumanalyzer.iq;

public final class Dvbt2CellInterleaverTest {
	public static void main(String[] args) {
		for(int frame=0;frame<2;frame++)for(int mod=0;mod<4;mod++)for(int ti:new int[]{0,1,3}) {
			Dvbt2CellInterleaver interleaver=new Dvbt2CellInterleaver(frame==1,mod);
			int[] map=interleaver.inverseMap(5,ti);boolean[] seen=new boolean[map.length];
			for(int value:map){if(value<0||value>=map.length||seen[value])throw new AssertionError("permutation frame="+frame+" mod="+mod+" ti="+ti);seen[value]=true;}
		}
		System.out.println("DVB-T2 cell interleaver tests passed");
	}
}
