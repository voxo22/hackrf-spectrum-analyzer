// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Adapted from OnAir core/src/t2/t2fec.cpp.
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

/** DVB-T2 cell and time de-interleaving for a PLP frame. */
final class Dvbt2CellInterleaver {
	private final int cells,degree;private final int[] permutation;
	Dvbt2CellInterleaver(boolean shortFrame,int modulation) {
		if(modulation<0||modulation>3)throw new IllegalArgumentException("modulation");
		int[] sizes=shortFrame?new int[]{8100,4050,2700,2025}:new int[]{32400,16200,10800,8100};
		int[] degrees=shortFrame?new int[]{13,12,12,11}:new int[]{15,14,14,13};
		cells=sizes[modulation];degree=degrees[modulation];
		int[] taps=degree==15?new int[]{0,1,2,12}:degree==14?new int[]{0,1,4,5,9,11}:degree==13?new int[]{0,1,4,6}:degree==12?new int[]{0,2}:new int[]{0,3};
		permutation=new int[cells];int state=0,count=0,mask=(1<<(degree-1))-1;
		for(int i=0;i<(1<<degree);i++) {
			if(i<2)state=0;else if(i==2)state=1;else {int result=0;for(int tap:taps)result^=(state>>tap)&1;state=((state&mask)>>1)|(result<<(degree-2));}
			state|=(i&1)<<(degree-1);if(state<cells)permutation[count++]=state;
		}
		if(count!=cells)throw new IllegalStateException("Cell permutation length");
	}
	int[] inverseMap(int blocks,int timeBlocks) {
		if(blocks<1||timeBlocks<0||timeBlocks>blocks)throw new IllegalArgumentException("PLP interleaving blocks");
		int size=Math.multiplyExact(blocks,cells),groups=timeBlocks==0?blocks:timeBlocks;
		int small=timeBlocks==0?1:blocks/timeBlocks,big=timeBlocks==0?1:(blocks+timeBlocks-1)/timeBlocks;
		int numberBig=timeBlocks==0?0:blocks%timeBlocks,numberSmall=groups-numberBig;
		int[] timeMap=new int[size],map=new int[size];int timeBase=0;
		for(int group=0;group<groups;group++) {
			int nb=group<numberSmall?small:big;
			if(timeBlocks==0){for(int i=0;i<nb*cells;i++)timeMap[timeBase+i]=timeBase+i;}
			else {int cols=5*nb,rows=cells/5;for(int k=0;k<rows;k++)for(int w=0;w<cols;w++)timeMap[timeBase+rows*w+k]=timeBase+k*cols+w;}
			timeBase+=nb*cells;
		}
		int base=0;
		for(int group=0;group<groups;group++) {
			int nb=group<numberSmall?small:big,next=0;
			for(int block=0;block<nb;block++) {
				int shift=cells;
				while(shift>=cells){int temp=next++;shift=0;for(int j=0;j<degree;j++){shift|=temp&1;shift<<=1;temp>>=1;}}
				for(int w=0;w<cells;w++)map[base+w]=timeMap[base+(permutation[w]+shift)%cells];
				base+=cells;
			}
		}
		return map;
	}
	float[] inverse(float[] input,int blocks,int timeBlocks) {
		int[] map=inverseMap(blocks,timeBlocks);if(input.length!=map.length)throw new IllegalArgumentException("PLP cell count");
		float[] result=new float[map.length];for(int i=0;i<map.length;i++)result[i]=input[map[i]];return result;
	}
}
