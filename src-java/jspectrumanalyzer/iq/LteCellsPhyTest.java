// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.HashSet;
import java.util.Set;


public final class LteCellsPhyTest {
	public static void main(String[] args) {
		int[] rb={6,15,25,50,75,100}, a={21,22,25,27,27,28}, c={8,10,12,13,14,15};
		for(int i=0;i<rb.length;i++) {
			check(LteCellsPhy.dci1ASize(rb[i])==a[i],"DCI 1A size");
			check(LteCellsPhy.dci1CSize(rb[i])==c[i],"DCI 1C size");
			check(LteCellsPhy.rbToBwIndex(LteCellsPhy.bwIndexToRb(i))==i,"bandwidth index");
		}
		LteCellsPhy.Dci d=new LteCellsPhy.Dci(); d.rbStart=3; d.lCrb=4; d.mcs=5; d.rv=2; d.nPrb1A=3;
		LteCellsPhy.Dci r=LteCellsPhy.dciParse(LteCellsPhy.dciBuild(d,50),50,0);
		check(r!=null && r.rbStart==3 && r.lCrb==4 && r.mcs==5 && r.rv==2 && r.nPrb1A==3 && r.tbs==LteCellsPhy.tbs(5,3),"DCI 1A");
		d=new LteCellsPhy.Dci(); d.format=1; d.distributed=true; d.rbStart=8; d.lCrb=8; d.mcs=7;
		r=LteCellsPhy.dciParse(LteCellsPhy.dciBuild(d,50),50,1);
		check(r!=null && r.rbStart==8 && r.lCrb==8 && r.tbs==LteCellsPhy.tbs1C(7),"DCI 1C");
		check(LteCellsPhy.tbs(0,2)==32 && LteCellsPhy.tbs(26,3)==2216 && LteCellsPhy.tbs1C(31)==1736,"TBS");
		for(int nrb:new int[] {6,25,50,100}) for(int ports:new int[] {1,2,4}) for(int cfi=1;cfi<=3;cfi++) {
			LteCellsPhy.Cell cell=new LteCellsPhy.Cell(); cell.nRb=nrb; cell.ports=ports; cell.pci=301; cell.phichRes=1;
			LteCellsPhy.Control control=LteCellsPhy.control(cell,cfi,0); Set<String> used=new HashSet<String>();
			for(LteCellsPhy.Reg x:control.pcfich) check(used.add(x.l+":"+x.k0),"duplicate PCFICH");
			for(LteCellsPhy.Reg x:control.phich) check(used.add(x.l+":"+x.k0),"duplicate PHICH");
			for(LteCellsPhy.Reg x:control.pdcchQuad) check(x!=null && used.add(x.l+":"+x.k0),"duplicate PDCCH");
			int total=0; for(int l=0;l<LteCellsPhy.ctrlSyms(cfi,nrb);l++) total+=(l==0 || (l==1 && ports==4)) ? 2*nrb : 3*nrb;
			check(used.size()==total && control.pcfich.size()==4,"control region");
			LteCellsPhy.Dci alloc=new LteCellsPhy.Dci(); alloc.distributed=true; alloc.lCrb=4;
			for(int[] slot:LteCellsPhy.prbs(alloc,nrb)) { Set<Integer> values=new HashSet<Integer>(); for(int v:slot) { check(v>=0 && v<nrb,"PRB range"); values.add(v); } check(values.size()==4,"PRB uniqueness"); }
		}
		for(int id=0;id<3;id++) { float[] p=LteCellsPhy.pss(id); for(int i=0;i<62;i++) check(Math.abs(p[2*i]*p[2*i]+p[2*i+1]*p[2*i+1]-1)<1e-6,"PSS power"); }
		System.out.println("LTE Cells PHY tests passed");
	}
	private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
}
