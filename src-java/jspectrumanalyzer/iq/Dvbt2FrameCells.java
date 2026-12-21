// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Adapted from OnAir core/src/t2/t2l1.cpp and t2rx_data.cpp.
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

/** P2 cell assembly and extraction of a PLP from the combined frame cell stream. */
final class Dvbt2FrameCells {
	private Dvbt2FrameCells() {}
	static float[] gatherP2(float[][] symbols,int preCells,int postCells) {
		if(symbols.length==0 || preCells<0 || postCells<0)throw new IllegalArgumentException("P2 dimensions");
		int n=symbols.length,perSymbol=symbols[0].length,total=Math.multiplyExact(n,perSymbol);
		for(float[] symbol:symbols)if(symbol.length!=perSymbol)throw new IllegalArgumentException("Incomplete P2 symbol");
		if(preCells>total || postCells>total-preCells || preCells%n!=0 || postCells%n!=0)
			throw new IllegalArgumentException("Invalid P2 signalling size");
		float[] result=new float[total];
		for(int s=0;s<n;s++) {
			int index=0;
			for(int j=0;j<preCells/n;j++)result[s+j*n]=symbols[s][index++];
			for(int j=0;j<postCells/n;j++)result[preCells+s+j*n]=symbols[s][index++];
		}
		int dst=preCells+postCells;
		for(int s=0;s<n;s++)for(int i=(preCells+postCells)/n;i<perSymbol;i++)result[dst++]=symbols[s][i];
		return result;
	}
	static float[] selectPlp(float[] stream,int signallingCells,int start,int blockCells,int blocks,
			int plpType,int subSlices,int subSliceInterval) {
		if(signallingCells<0||start<0||blockCells<=0||blocks<=0)throw new IllegalArgumentException("PLP layout");
		int need=Math.multiplyExact(blockCells,blocks);long first=(long)signallingCells+start;
		int slices=plpType==2 && subSlices>1?subSlices:1;
		if(need%slices!=0 || (slices>1 && subSliceInterval<=0))throw new IllegalArgumentException("PLP sub-slices");
		int per=need/slices;long last=first+(long)(slices-1)*subSliceInterval+per;
		if(last>stream.length)throw new IllegalArgumentException("Incomplete PLP frame");
		float[] result=new float[need];
		for(int i=0;i<slices;i++)System.arraycopy(stream,(int)(first+(long)i*subSliceInterval),result,i*per,per);
		return result;
	}
}
