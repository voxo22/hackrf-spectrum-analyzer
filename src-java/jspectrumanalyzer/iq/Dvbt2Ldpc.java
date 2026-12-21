// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Adapted from OnAir fec/ldpc and dsp/ldpc.
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

import java.util.Arrays;

/** DVB-T2 systematic LDPC with layered normalized min-sum decoding. */
final class Dvbt2Ldpc {
	private static final int[] NORMAL_K={32400,38880,43200,48600,51840,54000};
	private static final int[] SHORT_K={7200,9720,10800,11880,12600,13320,5400,6480};
	final int n,k;
	private final int m, q;
	private final int[][] rows;
	private final int[] starts, variables;

	Dvbt2Ldpc(boolean shortFrame,int rate) {
		int[] sizes=shortFrame?SHORT_K:NORMAL_K;
		if(rate<0 || rate>=sizes.length) throw new IllegalArgumentException("LDPC code rate");
		k=sizes[rate];n=shortFrame?16200:64800;m=n-k;q=m/360;
		rows=Dvbt2LdpcTables.rows(shortFrame,rate);
		if(rows.length*360!=k) throw new IllegalStateException("LDPC table dimensions");
		starts=new int[m+1];
		for(int g=0;g<rows.length;g++) for(int c=0;c<360;c++) for(int a:rows[g]) starts[(a+c*q)%m+1]++;
		for(int j=0;j<m;j++) starts[j+1]+=j==0?1:2;
		for(int j=0;j<m;j++) starts[j+1]+=starts[j];
		variables=new int[starts[m]];int[] cursor=Arrays.copyOf(starts,m);
		for(int g=0;g<rows.length;g++) for(int c=0;c<360;c++) for(int a:rows[g]) variables[cursor[(a+c*q)%m]++]=g*360+c;
		for(int j=0;j<m;j++) { variables[cursor[j]++]=k+j; if(j>0) variables[cursor[j]++]=k+j-1; }
	}
	byte[] encode(byte[] data) {
		if(data.length!=k) throw new IllegalArgumentException("LDPC information length");
		byte[] bits=Arrays.copyOf(data,n);
		for(int g=0;g<rows.length;g++) for(int c=0;c<360;c++) if((bits[g*360+c]&1)!=0)
			for(int a:rows[g]) bits[k+(a+c*q)%m]^=1;
		for(int j=1;j<m;j++) bits[k+j]^=bits[k+j-1];
		return bits;
	}
	boolean decode(float[] llr,int maxIterations,byte[] hard) {
		if(llr.length!=n || hard.length<n || maxIterations<1) throw new IllegalArgumentException("LDPC input");
		float[] posterior=llr.clone(),messages=new float[variables.length];
		for(int iteration=0;iteration<maxIterations;iteration++) {
			if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
			for(int check=0;check<m;check++) {
				int begin=starts[check],end=starts[check+1],minimum=-1,sign=0;
				float min1=Float.POSITIVE_INFINITY,min2=Float.POSITIVE_INFINITY;
				for(int e=begin;e<end;e++) {
					float v=posterior[variables[e]]-messages[e],a=Math.abs(v);
					if(v<0)sign^=1;
					if(a<min1){min2=min1;min1=a;minimum=e;}else if(a<min2)min2=a;
				}
				for(int e=begin;e<end;e++) {
					int index=variables[e];float v=posterior[index]-messages[e];
					float updated=(e==minimum?min2:min1)*0.8f;
					if((sign^(v<0?1:0))!=0)updated=-updated;
					messages[e]=updated;posterior[index]=v+updated;
				}
			}
			for(int i=0;i<n;i++)hard[i]=(byte)(posterior[i]<0?1:0);
			if(valid(hard))return true;
		}
		return false;
	}
	boolean valid(byte[] bits) {
		if(bits.length<n) return false;
		for(int j=0;j<m;j++){int parity=0;for(int e=starts[j];e<starts[j+1];e++)parity^=bits[variables[e]]&1;if(parity!=0)return false;}
		return true;
	}
}
