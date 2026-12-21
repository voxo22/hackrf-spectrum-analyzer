// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

/** SISO pilot interpolation, channel equalization and frequency deinterleaving. */
final class Dvbt2SymbolEqualizer {
	static final class Cells {
		final float[] real,imag,noise;
		Cells(int size){real=new float[size];imag=new float[size];noise=new float[size];}
	}
	private Dvbt2SymbolEqualizer() {}
	static Cells equalize(Dvbt2PilotMap pilots,int fftMode,int symbol,int totalSymbols,float[] real,float[] imag,float variance) {
		byte[] roles=pilots.types(symbol,totalSymbols);if(real.length!=roles.length||imag.length!=roles.length||!(variance>0))throw new IllegalArgumentException("carrier data");
		int count=0,pilotCount=0;for(byte role:roles){if(role==Dvbt2PilotMap.DATA)count++;else if(role==Dvbt2PilotMap.P2_PILOT||role==Dvbt2PilotMap.SCATTERED||role==Dvbt2PilotMap.CONTINUAL)pilotCount++;}
		if(pilotCount<2)throw new IllegalArgumentException("Too few pilots");
		int[] positions=new int[pilotCount];float[] hr=new float[pilotCount],hi=new float[pilotCount];int p=0;
		for(int k=0;k<roles.length;k++)if(roles[k]==Dvbt2PilotMap.P2_PILOT||roles[k]==Dvbt2PilotMap.SCATTERED||roles[k]==Dvbt2PilotMap.CONTINUAL){
			float known=pilots.pilot(symbol,k,roles[k]);positions[p]=k;hr[p]=real[k]/known;hi[p]=imag[k]/known;p++;
		}
		Cells output=new Cells(count);int[] permutation=Dvbt2FrequencyInterleaver.sequenceRef(fftMode,count,(symbol&1)!=0);
		int left=0,data=0;
		for(int k=0;k<roles.length;k++)if(roles[k]==Dvbt2PilotMap.DATA) {
			while(left+1<pilotCount && positions[left+1]<=k)left++;
			int right=Math.min(left+1,pilotCount-1);float weight=positions[right]==positions[left]?0:Math.max(0,Math.min(1,(k-positions[left])/(float)(positions[right]-positions[left])));
			float a=hr[left]+(hr[right]-hr[left])*weight,b=hi[left]+(hi[right]-hi[left])*weight;
			float gain=Math.max(1e-12f,a*a+b*b);int target=permutation[data++];
			output.real[target]=(real[k]*a+imag[k]*b)/gain;output.imag[target]=(imag[k]*a-real[k]*b)/gain;output.noise[target]=variance/gain;
		}
		return output;
	}
}
