// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.List;

public final class LteCellsSearchTest {
	public static void main(String[] args) {
		int pci=301, frames=8, rate=1920000, sfLen=1920;
		float[] x=signal(frames);
		LteCellsSearch.Options opts=new LteCellsSearch.Options(); opts.wantSi=false; opts.maxCfoHz=0; opts.maxCells=2;
		List<LteCellsSearch.Result> result=LteCellsSearch.search(x,rate,0,opts);
		boolean found=false; for(LteCellsSearch.Result r:result) if(r.found.pci==pci && r.mib.ok && r.mib.nRb==25 && r.mib.ports==1 && r.mib.sfn==((60+(int)Math.round(r.found.frameStart/(10.0*sfLen)))&1023)) found=true;
		if(!found) { String details=""; for(LteCellsSearch.Result r:result) details+=" pci="+r.found.pci+" mib="+r.mib.ok+" rb="+r.mib.nRb+" ports="+r.mib.ports+" sfn="+r.mib.sfn+" start="+r.found.frameStart+" cfo="+r.found.cfoHz; throw new AssertionError("full search did not decode the synthetic cell; results="+result.size()+details); }
		System.out.println("LTE Cells search tests passed");
	}
	static float[] signal(int frames) {
		int pci=301, n1=pci/3, n2=pci%3, sfLen=1920;
		LteCellsPhy.Cell c=new LteCellsPhy.Cell(); c.pci=pci; c.nRb=6; c.ports=1; c.phichRes=1;
		LteCellsCore.Channel ch=new LteCellsCore.Channel(); ch.h=new LteCellsCore.Grid[] {new LteCellsCore.Grid(14,72)};
		for(int i=0;i<ch.h[0].values.length;i+=2) ch.h[0].values[i]=0.1f;
		float[] x=new float[2*(frames*10*sfLen+80)];
		for(int fr=0;fr<frames;fr++) for(int sf=0;sf<10;sf++) {
			LteCellsCore.Grid g=new LteCellsCore.Grid(14,72); LteCellsCore.cancelKnown(g,ch,c,sf,60+fr,25,1,null);
			if(sf==0 || sf==5) {
				float[] p=LteCellsPhy.pss(n2), s=LteCellsPhy.sss(n1,n2,sf);
				for(int i=0;i<62;i++) { int a=g.at(6,i+5), b=g.at(5,i+5); g.values[a]=0.1f*p[2*i]; g.values[a+1]=0.1f*p[2*i+1]; g.values[b]=0.1f*s[i]; }
			}
			float[] samples=LteCellsCore.ofdmMod(g,6,false,128); System.arraycopy(samples,0,x,2*((fr*10+sf)*sfLen),samples.length);
		}
		return x;
	}
}
