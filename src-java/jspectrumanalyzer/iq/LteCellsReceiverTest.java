// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public final class LteCellsReceiverTest {
	public static void main(String[] args) {
		for(int ports:new int[] {1,2,4}) {
			LteCellsPhy.Cell c=new LteCellsPhy.Cell(); c.pci=301; c.nRb=6; c.ports=ports; c.phichRes=1;
			int frameLen=19200, offset=32, frames=4; float[] samples=new float[2*(offset+frames*frameLen+32)];
			LteCellsCore.Channel ch=new LteCellsCore.Channel(); ch.h=new LteCellsCore.Grid[ports];
			for(int p=0;p<ports;p++) { ch.h[p]=new LteCellsCore.Grid(14,72); for(int i=0;i<ch.h[p].values.length;i+=2) {
				ch.h[p].values[i]=0.7f+0.1f*p; ch.h[p].values[i+1]=0.2f*p; } }
			for(int f=0;f<frames;f++) {
				LteCellsCore.Grid grid=new LteCellsCore.Grid(14,72);
				LteCellsCore.cancelKnown(grid,ch,c,0,60+f,25,1,null);
				float[] sf=LteCellsCore.ofdmMod(grid,6,false,128); System.arraycopy(sf,0,samples,2*(offset+f*frameLen),sf.length);
			}
			LteCellsSync.Track tr=new LteCellsSync.Track(); tr.slope=9600;
			LteCellsReceiver.Measurements meas=new LteCellsReceiver.Measurements();
			LteCellsSync.MibTry mib=LteCellsReceiver.pbchStage(samples,tr,offset,c.pci,false,false,false,false,Collections.<LteCellsReceiver.Decoded>emptyList(),meas);
			check(mib.ok && mib.mib.nRb==25 && mib.mib.ports==ports && mib.mib.sfn==60 && mib.mib.phichRes==1,"PBCH ports="+ports);
			check(meas.rsrpDb>-200,"PBCH measurements");
		}
		testSiStage();
		System.out.println("LTE Cells receiver tests passed");
	}
	private static void testSiStage() {
		LteCellsPhy.Cell c=new LteCellsPhy.Cell(); c.pci=157; c.nRb=25; c.ports=1;
		int nfft=512, sfLen=15*nfft, sampleRate=nfft*15000, cfi=3;
		LteCellsPhy.Dci d=new LteCellsPhy.Dci(); d.rbStart=3; d.lCrb=4; d.mcs=5; d.rv=2;
		byte[] dci=LteCellsPhy.dciBuild(d,c.nRb); d=LteCellsPhy.dciParse(dci,c.nRb,0);
		byte[] dciWithCrc=LteCellsFec.appendCrc(dci,LteCellsFec.CRC16,16,LteCellsBroadcast.SI_RNTI);
		byte[] dciCoded=LteCellsFec.convRateMatch(LteCellsFec.convEncode(dciWithCrc),72*4);
		byte[] msg=new byte[d.tbs]; Random random=new Random(47); for(int i=0;i<msg.length;i++) msg[i]=(byte)random.nextInt(2);
		byte[] tb=LteCellsFec.appendCrc(msg,LteCellsFec.CRC24A,24,0); int k=LteCellsFec.turboSizeFor(tb.length), filler=k-tb.length;
		byte[] block=new byte[k]; System.arraycopy(tb,0,block,filler,tb.length);
		float[] x=new float[2*(10*sfLen+80)]; LteCellsCore.Channel ch=new LteCellsCore.Channel(); ch.h=new LteCellsCore.Grid[] {new LteCellsCore.Grid(14,12*c.nRb)};
		for(int i=0;i<ch.h[0].values.length;i+=2) ch.h[0].values[i]=1;
		for(int sf=0;sf<10;sf++) {
			LteCellsCore.Grid g=new LteCellsCore.Grid(14,12*c.nRb); LteCellsCore.cancelKnown(g,ch,c,sf,60,0,1,null);
			LteCellsPhy.Control control=LteCellsPhy.control(c,cfi,sf); byte[] pcs=LteCellsFec.gold((sf+1)*(2*c.pci+1)*512+c.pci,32); int bi=0;
			float amp=(float)(1/Math.sqrt(2));
			for(LteCellsPhy.Reg rg:control.pcfich) for(int sc:rg.k) { int at=g.at(rg.l,sc);
				g.values[at]=(pcs[bi]^LteCellsPhy.CFI_CODE[cfi-1][bi])==0 ? amp : -amp; bi++;
				g.values[at+1]=(pcs[bi]^LteCellsPhy.CFI_CODE[cfi-1][bi])==0 ? amp : -amp; bi++; }
			if(sf==5) {
				byte[] ds=LteCellsFec.gold(sf*512+c.pci,control.pdcchQuad.length*8);
				for(int q=0;q<36;q++) for(int j=0;j<4;j++) { LteCellsPhy.Reg rg=control.pdcchQuad[q]; int at=g.at(rg.l,rg.k[j]), bit=q*8+j*2;
					g.values[at]=(dciCoded[bit]^ds[bit])==0 ? amp : -amp;
					g.values[at+1]=(dciCoded[bit+1]^ds[bit+1])==0 ? amp : -amp; }
				int[][] prb=LteCellsPhy.prbs(d,c.nRb); List<int[]> res=LteCellsPhy.pdschRes(c,sf,cfi,prb[0],prb[1]); int len=2*res.size();
				byte[] e=LteCellsFec.turboRateMatch(LteCellsFec.turboEncode(block),k,filler,len,d.rv);
				byte[] scs=LteCellsFec.gold((LteCellsBroadcast.SI_RNTI<<14)+(sf<<9)+c.pci,len);
				for(int i=0;i<res.size();i++) { int[] q=res.get(i); int at=g.at(q[0],q[1]);
					g.values[at]=(e[2*i]^scs[2*i])==0 ? amp : -amp; g.values[at+1]=(e[2*i+1]^scs[2*i+1])==0 ? amp : -amp; }
			}
			float[] samples=LteCellsCore.ofdmMod(g,c.nRb,false,nfft); System.arraycopy(samples,0,x,2*sf*sfLen,samples.length);
		}
		LteCellsReceiver.SiResult result=LteCellsReceiver.siStage(x,sampleRate,0,c,0,0,1,60,0,Collections.<LteCellsReceiver.Under>emptyList(),null,null);
		check(result.messages.size()==1 && Arrays.equals(result.messages.get(0).bits,msg),"SI stage from IQ");
	}
	private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
}
