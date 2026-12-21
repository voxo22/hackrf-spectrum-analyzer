// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Adapted from OnAir rust/onair_fec/src/bch.rs.
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

import java.util.Arrays;

/** Shortened binary BCH decoder for DVB-T2 FEC blocks. */
final class Dvbt2Bch {
	final int t,degree;
	private final int fieldSize;
	private final int[] exp,log;
	private final int[][] syndromeLow,syndromeHigh,syndromeByte;
	Dvbt2Bch(boolean shortFrame,int errors) {
		if(errors<1||errors>12)throw new IllegalArgumentException("BCH correction capability");
		t=errors;int m=shortFrame?14:16; degree=m*t;fieldSize=(1<<m)-1;
		exp=new int[fieldSize*2]; log=new int[fieldSize+1];int value=1,primitive=shortFrame?0x402b:0x1002d;
		for(int i=0;i<fieldSize;i++){exp[i]=value;log[value]=i;value<<=1;if((value&(1<<m))!=0)value^=primitive;}
		System.arraycopy(exp,0,exp,fieldSize,fieldSize);
		syndromeLow=new int[t][256];syndromeHigh=new int[t][256];syndromeByte=new int[t][256];
		for(int k=0;k<t;k++){int root=2*k+1,factor=exp[(8*root)%fieldSize];
			for(int b=0;b<256;b++){
				syndromeLow[k][b]=mul(b,factor);if((b<<8)<=fieldSize)syndromeHigh[k][b]=mul(b<<8,factor);
				int s=0;for(int bit=7;bit>=0;bit--)s=mul(s,exp[root])^((b>>>bit)&1);syndromeByte[k][b]=s;
			}
		}
	}
	private int mul(int a,int b){return a==0||b==0?0:exp[log[a]+log[b]];}
	int decode(byte[] bits) {
		if(bits.length>fieldSize||bits.length<degree)throw new IllegalArgumentException("BCH block length");
		int[] syndrome=new int[2*t+1];boolean empty=true;
		for(int j=1;j<=2*t;j++) {
			int s;if((j&1)==0)s=mul(syndrome[j/2],syndrome[j/2]);else {
				int k=j/2,pos=bits.length%8;s=0;for(int i=0;i<pos;i++)s=mul(s,exp[j])^(bits[i]&1);
				int[] lo=syndromeLow[k],hi=syndromeHigh[k],input=syndromeByte[k];
				for(;pos<bits.length;pos+=8){int octet=((bits[pos]&1)<<7)|((bits[pos+1]&1)<<6)|((bits[pos+2]&1)<<5)|((bits[pos+3]&1)<<4)|((bits[pos+4]&1)<<3)|((bits[pos+5]&1)<<2)|((bits[pos+6]&1)<<1)|(bits[pos+7]&1);s=hi[s>>>8]^lo[s&255]^input[octet];}
			}
			syndrome[j]=s;if(s!=0)empty=false;
		}
		if(empty)return 0;
		int[] c=new int[2*t+2],bpoly=new int[2*t+2];c[0]=1;bpoly[0]=1;
		int length=0,shift=1,b=1;
		for(int n=0;n<2*t;n++) {
			int d=syndrome[n+1];for(int i=1;i<=length;i++)d^=mul(c[i],syndrome[n+1-i]);
			if(d==0){shift++;continue;}
			int[] old=c.clone();int factor=mul(d,exp[(fieldSize-log[b])%fieldSize]);
			for(int i=0;i+shift<c.length;i++) if(bpoly[i]!=0)c[i+shift]^=mul(factor,bpoly[i]);
			if(2*length<=n){length=n+1-length;bpoly=old;b=d;shift=1;}else shift++;
		}
		if(length>t)return -1;
		int[] positions=new int[t];int count=0;
		for(int p=0;p<bits.length;p++) {
			int sum=c[0];for(int i=1;i<=length;i++)if(c[i]!=0)sum^=mul(c[i],exp[(int)(((long)(fieldSize-p)*i)%fieldSize)]);
			if(sum==0){if(count<t)positions[count]=bits.length-1-p;count++;}
		}
		if(count!=length)return -1;
		for(int i=0;i<count;i++)bits[positions[i]]^=1;
		return count;
	}
	/** Systematic encoder, also useful for independent parity and correction checks. */
	byte[] encode(byte[] data) {
		if(data.length+degree>fieldSize)throw new IllegalArgumentException("BCH block length");
		boolean[] seen=new boolean[fieldSize];int[] poly={1};
		for(int root=1;root<=2*t;root++) if(!seen[root]) {
			int x=root;
			do {seen[x]=true;int[] next=new int[poly.length+1];for(int i=0;i<poly.length;i++){next[i]^=mul(poly[i],exp[x]);next[i+1]^=poly[i];}poly=next;x=(x*2)%fieldSize;} while(x!=root);
		}
		if(poly.length!=degree+1)throw new IllegalStateException("BCH generator degree");
		byte[] work=Arrays.copyOf(data,data.length+degree);
		for(int i=0;i<data.length;i++)if((work[i]&1)!=0)for(int j=0;j<=degree;j++)work[i+j]^=(byte)poly[degree-j];
		System.arraycopy(data,0,work,0,data.length);return work;
	}
}
