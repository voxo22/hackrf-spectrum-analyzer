// SPDX-License-Identifier: GPL-3.0-or-later
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

import java.util.Arrays;

/** Extracts a small deinterleaved PLP block, preserving its signalled rotation. */
final class Dvbt2PlpConstellation {
	static final class Plan {
		final long[] addresses; final int count;
		Plan(boolean shortFrame,int modulation,boolean rotated,int blocks,int tiBlocks,int start) {
		int blockSize=(shortFrame?16200:64800)/(2*(modulation+1));
		int[] map=new Dvbt2CellInterleaver(shortFrame,modulation).inverseMap(blocks,tiBlocks);
		count=Math.min(3000,blockSize);int stride=Math.max(1,blockSize/count);addresses=new long[count*2];
		for(int i=0;i<count;i++){int source=i*stride,nextCell=rotated?(source+1)%blockSize:source;
			addresses[2*i]=((long)(start+map[source])<<32)|(2L*i);addresses[2*i+1]=((long)(start+map[nextCell])<<32)|(2L*i+1);}
		Arrays.sort(addresses);
		}
	}
	private final long[] addresses;private final float[] real,imag;
	private int next,received;
	Dvbt2PlpConstellation(boolean shortFrame,int modulation,boolean rotated,int blocks,int tiBlocks,int start) {
		this(new Plan(shortFrame,modulation,rotated,blocks,tiBlocks,start));
	}
	Dvbt2PlpConstellation(Plan plan){addresses=plan.addresses;real=new float[plan.count];imag=new float[plan.count];}
	void accept(int offset,float[] re,float[] im) {
		if(re.length!=im.length)throw new IllegalArgumentException("cell arrays");long end=(long)offset+re.length;
		while(next<addresses.length && (addresses[next]>>>32)<end){long entry=addresses[next++];int source=(int)(entry>>>32)-offset,token=(int)entry;
			if(source<0)continue;int point=token>>>1;if((token&1)==0)real[point]=re[source];else imag[point]=im[source];received++;}
	}
	boolean complete(){return received==addresses.length;}
	float[] points(){if(received!=addresses.length)return new float[0];float[] out=new float[real.length*2];
		for(int i=0;i<real.length;i++){out[2*i]=real[i];out[2*i+1]=imag[i];}return out;}
}
