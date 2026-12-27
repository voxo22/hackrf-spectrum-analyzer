// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

public final class LteCellsBroadcastTest {
	public static void main(String[] args) {
		int sf=5,cfi=3; LteCellsPhy.Cell cell=new LteCellsPhy.Cell(); cell.pci=157; cell.nRb=50;
		LteCellsPhy.Dci d=new LteCellsPhy.Dci(); d.rbStart=3; d.lCrb=4; d.mcs=5; d.rv=2; d.nPrb1A=2;
		byte[] dci=LteCellsPhy.dciBuild(d,cell.nRb), checked=LteCellsFec.appendCrc(dci,LteCellsFec.CRC16,16,LteCellsBroadcast.SI_RNTI);
		byte[] coded=LteCellsFec.convRateMatch(LteCellsFec.convEncode(checked),72*4);
		LteCellsPhy.Control control=LteCellsPhy.control(cell,cfi,sf); check(control.nCce>=4,"control capacity");
		byte[] scramble=LteCellsFec.gold(sf*512+cell.pci,control.pdcchQuad.length*8);
		LteCellsCore.Grid grid=new LteCellsCore.Grid(14,12*cell.nRb);
		for(int q=0;q<36;q++) {
			LteCellsPhy.Reg rg=control.pdcchQuad[q];
			for(int j=0;j<4;j++) { int at=grid.at(rg.l,rg.k[j]), bit=q*8+j*2;
				grid.values[at]=(coded[bit]^scramble[bit])==0 ? 1f : -1f;
				grid.values[at+1]=(coded[bit+1]^scramble[bit+1])==0 ? 1f : -1f; }
		}
		LteCellsCore.Channel ch=new LteCellsCore.Channel(); ch.h=new LteCellsCore.Grid[] {new LteCellsCore.Grid(14,12*cell.nRb)}; ch.noiseVar=1;
		for(int i=0;i<ch.h[0].values.length;i+=2) ch.h[0].values[i]=1;
		LteCellsBroadcast.DciResult found=LteCellsBroadcast.findDci(grid,ch,cell,sf,cfi);
		check(found.found.size()==1 && Arrays.equals(found.found.get(0).payload,dci),"SI-RNTI PDCCH");
		d=found.found.get(0).d; byte[] message=new byte[d.tbs]; Random random=new Random(42);
		for(int i=0;i<message.length;i++) message[i]=(byte)random.nextInt(2);
		byte[] tb=LteCellsFec.appendCrc(message,LteCellsFec.CRC24A,24,0); int k=LteCellsFec.turboSizeFor(tb.length), filler=k-tb.length;
		byte[] block=new byte[k]; System.arraycopy(tb,0,block,filler,tb.length);
		int[][] prb=LteCellsPhy.prbs(d,cell.nRb); List<int[]> res=LteCellsPhy.pdschRes(cell,sf,cfi,prb[0],prb[1]);
		int length=2*res.size(); coded=LteCellsFec.turboRateMatch(LteCellsFec.turboEncode(block),k,filler,length,d.rv);
		scramble=LteCellsFec.gold((LteCellsBroadcast.SI_RNTI<<14)+(sf<<9)+cell.pci,length);
		grid=new LteCellsCore.Grid(14,12*cell.nRb);
		for(int i=0;i<res.size();i++) { int[] q=res.get(i); int at=grid.at(q[0],q[1]);
			grid.values[at]=(coded[2*i]^scramble[2*i])==0 ? 1f : -1f;
			grid.values[at+1]=(coded[2*i+1]^scramble[2*i+1])==0 ? 1f : -1f; }
		check(Arrays.equals(message,LteCellsBroadcast.decodePdsch(grid,ch,cell,sf,cfi,d)),"SI-RNTI PDSCH");
		List<LteCellsBroadcast.Repetition> reps=new java.util.ArrayList<LteCellsBroadcast.Repetition>();
		for(int sfn:new int[] {60,62}) {
			int seq=(sfn/2)%4, rv=((3*seq+1)/2)%4;
			coded=LteCellsFec.turboRateMatch(LteCellsFec.turboEncode(block),k,filler,length,rv);
			LteCellsBroadcast.Repetition rep=new LteCellsBroadcast.Repetition(); rep.grid=new LteCellsCore.Grid(14,12*cell.nRb); rep.channel=ch; rep.cfi=cfi; rep.sfn=sfn;
			for(int i=0;i<res.size();i++) { int[] q=res.get(i); int at=rep.grid.at(q[0],q[1]);
				rep.grid.values[at]=(coded[2*i]^scramble[2*i])==0 ? 1f : -1f;
				rep.grid.values[at+1]=(coded[2*i+1]^scramble[2*i+1])==0 ? 1f : -1f; }
			reps.add(rep);
		}
		check(Arrays.equals(message,LteCellsBroadcast.combineSib1(reps,cell,d)),"SIB1 combining");
		System.out.println("LTE Cells broadcast tests passed");
	}
	private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
}
