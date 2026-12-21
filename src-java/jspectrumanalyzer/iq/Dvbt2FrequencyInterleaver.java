// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Adapted from OnAir core/src/t2/t2interleave.cpp.
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

/** DVB-T2 frequency-interleaver addresses for an OFDM symbol. */
final class Dvbt2FrequencyInterleaver {
	private static final java.util.concurrent.ConcurrentMap<Long,int[]> CACHE=new java.util.concurrent.ConcurrentHashMap<Long,int[]>();
	private static final int[][] EVEN={{4,3,9,6,2,8,1,5,7,0},{7,1,4,2,9,6,8,10,0,3,11,5},
		{6,3,0,9,4,2,1,8,5,10,7},{8,7,6,5,0,1,2,3,4},{9,7,6,10,12,5,1,11,0,2,3,4,8},
		{7,13,3,4,9,2,12,11,1,8,10,0,5,6}};
	private static final int[][] ODD={{6,9,4,8,5,1,0,7,2,3},{11,4,9,3,1,2,5,0,6,7,10,8},
		{5,9,1,4,3,0,8,10,7,2,6},{6,8,7,4,1,0,5,2,3},{6,8,10,12,2,0,4,1,11,3,5,9,7},
		{7,13,3,4,9,2,12,11,1,8,10,0,5,6}};
	private static final int[][] TAPS={{0,3},{0,1,4,6},{0,2},{0,4},{0,1,4,5,9,11},{0,1,2,12}};
	private Dvbt2FrequencyInterleaver() {}
	static int[] sequence(int fftCode,int cells,boolean oddSymbol) {
		return sequenceRef(fftCode,cells,oddSymbol).clone();
	}
	static int[] sequenceRef(int fftCode,int cells,boolean oddSymbol) {
		if(fftCode<0||fftCode>=EVEN.length)throw new IllegalArgumentException("FFT mode");
		int degree=EVEN[fftCode].length,max=1<<(degree+1);
		if(cells<1||cells>max)throw new IllegalArgumentException("cell count");
		long key=((long)fftCode<<32)|((long)cells<<1)|(oddSymbol?1:0);
		int[] cached=CACHE.get(key);if(cached!=null)return cached;
		int[] even=new int[cells],odd=new int[cells];int ec=0,oc=0,state=0,mask=(1<<degree)-1;
		for(int i=0;i<max;i++) {
			if(i<2)state=0;else if(i==2)state=1;else {int b=0;for(int tap:TAPS[fftCode])b^=(state>>tap)&1;state=((state&mask)>>1)|(b<<(degree-1));}
			int e=0,o=0;for(int j=0;j<degree;j++){e|=((state>>j)&1)<<EVEN[fftCode][j];o|=((state>>j)&1)<<ODD[fftCode][j];}
			e+=(i&1)*(max/2);o+=(i&1)*(max/2);
			if(e<cells)even[ec++]=e;if(o<cells)odd[oc++]=o;
		}
		if(ec!=cells||oc!=cells)throw new IllegalStateException("frequency permutation");
		if(fftCode==5)for(int j=0;j<cells;j++)even[odd[j]]=j;
		int[] result=oddSymbol?odd:even;int[] existing=CACHE.putIfAbsent(key,result);return existing==null?result:existing;
	}
}
