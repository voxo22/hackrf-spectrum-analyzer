package jspectrumanalyzer.iq;

import java.util.Arrays;

public final class Dvbt2FrameCellsTest {
	public static void main(String[] args) {
		float[][] p2={{0,2,4,6,8,9},{1,3,5,7,10,11}};
		float[] gathered=Dvbt2FrameCells.gatherP2(p2,4,4);
		check(Arrays.equals(gathered,new float[]{0,1,2,3,4,5,6,7,8,9,10,11}),"P2 gather");
		float[] stream=new float[30];for(int i=0;i<stream.length;i++)stream[i]=i;
		check(Arrays.equals(Dvbt2FrameCells.selectPlp(stream,4,2,2,2,1,1,0),new float[]{6,7,8,9}),"type 1 PLP");
		check(Arrays.equals(Dvbt2FrameCells.selectPlp(stream,4,2,2,4,2,2,10),new float[]{6,7,8,9,16,17,18,19}),"type 2 PLP");
		try { Dvbt2FrameCells.selectPlp(stream,4,20,2,4,2,2,10);throw new AssertionError("incomplete PLP accepted"); }
		catch(IllegalArgumentException expected) { }
		System.out.println("DVB-T2 frame cell tests passed");
	}
	private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
