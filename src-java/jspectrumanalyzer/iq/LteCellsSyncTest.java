// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.List;
import java.util.Random;

public final class LteCellsSyncTest {
	public static void main(String[] args) {
		Random random=new Random(19); float[] input=new float[2*4000], template=new float[2*128];
		for(int i=0;i<input.length;i++) input[i]=(float)random.nextGaussian();
		for(int i=0;i<template.length;i++) template[i]=(float)random.nextGaussian();
		float[] corr=LteCellsSync.xcorr(input,4000,template);
		for(int t:new int[] {0,99,3872}) {
			float re=0, im=0; for(int i=0;i<128;i++) { float ar=template[2*i], ai=template[2*i+1], br=input[2*(t+i)], bi=input[2*(t+i)+1]; re+=ar*br+ai*bi; im+=ar*bi-ai*br; }
			check(Math.abs(re-corr[2*t])<1e-3 && Math.abs(im-corr[2*t+1])<1e-3,"cross correlation");
		}
		int start=2140, length=4*LteCellsSync.HALF+LteCellsSync.NFFT6; float[] samples=new float[2*length];
		for(int i=0;i<samples.length;i++) samples[i]=(float)random.nextGaussian()*0.01f;
		float[] pss=LteCellsSync.withCfo(LteCellsSync.pssTime(2),7500,LteCellsSync.SYNC_RATE);
		for(int half=0;half<4;half++) for(int i=0;i<pss.length;i++) samples[2*(start+half*LteCellsSync.HALF)+i]+=pss[i];
		List<LteCellsSync.Candidate> found=LteCellsSync.pssSearch(samples,7500,9f,4,1);
		check(!found.isEmpty() && found.get(0).nid2==2 && found.get(0).t0==start && found.get(0).cfo==7500,"PSS search");
		LteCellsSync.Track track=LteCellsSync.pssTrack(samples,found.get(0));
		check(track!=null && track.nHalf==4 && Math.abs(track.t0-start)<0.2 && Math.abs(track.slope-LteCellsSync.HALF)<0.1,"PSS tracking");
		float[] syncSamples=new float[2*length]; LteCellsDsp.Fft fft=new LteCellsDsp.Fft(128);
		for(int half=0;half<4;half++) {
			float[] p=LteCellsPhy.pss(2), s=LteCellsPhy.sss(43,2,half%2==0 ? 0 : 5), ptime=new float[256], stime=new float[256];
			for(int i=0;i<62;i++) { int bin=LteCellsPhy.bin(i+5,6,128); ptime[2*bin]=p[2*i]; ptime[2*bin+1]=p[2*i+1]; stime[2*bin]=s[i]; }
			fft.run(ptime,true); fft.run(stime,true);
			int pos=start+half*LteCellsSync.HALF;
			for(int i=0;i<256;i++) { syncSamples[2*pos+i]=ptime[i]/128; syncSamples[2*(pos-137)+i]=stime[i]/128; }
		}
		LteCellsSync.Candidate candidate=new LteCellsSync.Candidate(); candidate.nid2=2; candidate.t0=start;
		track=LteCellsSync.pssTrack(syncSamples,candidate);
		List<LteCellsSync.SssResult> sss=LteCellsSync.sssDetect(syncSamples,2,track,java.util.Collections.<LteCellsSync.KnownSync>emptyList());
		check(!sss.isEmpty() && sss.get(0).ok && sss.get(0).nid1==43 && sss.get(0).sf0Parity==0 && !sss.get(0).ext && !sss.get(0).tdd,"SSS identity");
		float[] longSignal=java.util.Arrays.copyOf(syncSamples,syncSamples.length+512);
		List<LteCellsSync.PssProbe> probes=LteCellsSync.pssProbe(longSignal,LteCellsSync.SYNC_RATE,new double[] {0},0,9);
		check(!probes.isEmpty() && probes.get(0).offsetHz==0,"PSS spectrum probe");
		int pci=131, bits=1920, per=bits/4; byte[] payload=new byte[24];
		put(payload,0,3,2); put(payload,3,1,1); put(payload,4,2,2); put(payload,6,8,15);
		byte[] mib=LteCellsFec.appendCrc(payload,LteCellsFec.CRC16,16,0xffff);
		byte[] coded=LteCellsFec.convRateMatch(LteCellsFec.convEncode(mib),bits), gold=LteCellsFec.gold(pci,bits);
		float[][][] frames=new float[4][3][];
		for(int f=0;f<4;f++) { frames[f][0]=new float[0]; frames[f][1]=new float[per]; frames[f][2]=new float[0];
			for(int i=0;i<per;i++) { int k=f*per+i; frames[f][1][i]=(coded[k]^gold[k])==0 ? 1f : -1f; } }
		LteCellsSync.MibTry decoded=LteCellsSync.mibDecode(frames,pci,false,false);
		check(decoded.ok && decoded.mib.nRb==25 && decoded.mib.ports==2 && decoded.mib.sfn==60 && decoded.mib.phichDur==1 && decoded.mib.phichRes==2,"MIB decode");
		decoded=LteCellsSync.mibCombine(frames,pci,false);
		check(decoded.ok && decoded.mib.nRb==25 && decoded.mib.ports==2 && decoded.mib.sfn==60,"MIB combine");
		LteCellsPhy.Cell cell=new LteCellsPhy.Cell(); cell.pci=pci; cell.nRb=25; int sf=5;
		LteCellsPhy.Control control=LteCellsPhy.control(cell,1,sf); LteCellsCore.Channel channel=new LteCellsCore.Channel();
		channel.h=new LteCellsCore.Grid[] {new LteCellsCore.Grid(14,300)}; channel.noiseVar=0.1f;
		for(int i=0;i<channel.h[0].values.length;i+=2) channel.h[0].values[i]=1f;
		byte[] pcs=LteCellsFec.gold((sf+1)*(2*pci+1)*512+pci,32);
		for(int cfi=1;cfi<=3;cfi++) {
			LteCellsCore.Grid grid=new LteCellsCore.Grid(14,300); int j=0;
			for(LteCellsPhy.Reg rg:control.pcfich) for(int k:rg.k) { int at=grid.at(rg.l,k);
				grid.values[at]=(pcs[j]^LteCellsPhy.CFI_CODE[cfi-1][j])==0 ? 1f : -1f; j++;
				grid.values[at+1]=(pcs[j]^LteCellsPhy.CFI_CODE[cfi-1][j])==0 ? 1f : -1f; j++; }
			check(LteCellsSync.pcfichDecode(grid,channel,cell,sf)==cfi,"PCFICH");
		}
		System.out.println("LTE Cells sync tests passed");
	}
	private static void put(byte[] out,int pos,int len,int value) { for(int i=0;i<len;i++) out[pos+i]=(byte)((value >>> (len-1-i))&1); }
	private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
}
