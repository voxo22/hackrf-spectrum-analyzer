// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class LteCellsWideSearch {
	static final class Carrier { double offsetHz,widthHz; float levelDb; }
	static final class Candidate { double off,maxCfo,raw; boolean snapped; }
	static final class Found { double offsetHz; final List<LteCellsSearch.Result> cells; Found(double off,List<LteCellsSearch.Result> cells) { offsetHz=off; this.cells=cells; } }
	static final class Block { final List<Carrier> carriers=new ArrayList<Carrier>(); final List<Found> found=new ArrayList<Found>(); }
	private LteCellsWideSearch() { }
	static List<Carrier> carriers(float[] x,double fs) {
		List<Carrier> out=new ArrayList<Carrier>(); int nfft=LteCellsDsp.pow2At((int)(fs/25e3));
		if(nfft<64 || x.length/2<nfft*8) return out;
		float[] power=LteCellsDsp.welch(x,x.length/2,nfft,240), db=new float[nfft];
		for(int i=0;i<nfft;i++) { double sum=0; for(int k=-2;k<=2;k++) sum+=power[Math.max(0,Math.min(nfft-1,i+k))]; db[i]=(float)(10*Math.log10(sum/5+1e-30)); }
		float[] sorted=db.clone(); Arrays.sort(sorted); float floor=sorted[nfft/6], threshold=floor+6; double bin=fs/nfft; int i=0, edge=(int)(nfft*0.03);
		while(i<nfft) {
			if(db[i]<threshold) { i++; continue; } int j=i,gap=0;
			while(j+1<nfft) { if(db[j+1]>=threshold) { gap=0; j++; }
				else if(gap<2 && j+2<nfft && db[j+2]>=threshold) { gap++; j++; } else break; }
			double width=(j-i+1)*bin;
			if(width>=0.9e6 && width<=19.5e6 && i>edge && j<nfft-1-edge) {
				Carrier c=new Carrier(); c.offsetHz=((i+j)/2.0-nfft/2.0)*bin; c.widthHz=width; float peak=-300;
				for(int k=i;k<=j;k++) peak=Math.max(peak,db[k]); c.levelDb=peak-floor; out.add(c);
			}
			i=j+1;
		}
		return out;
	}
	private static void addCandidate(List<Candidate> cands,double center,double off,boolean snap) {
		Candidate c=new Candidate(); c.raw=off;
		if(center>0 && snap) { double f=(center+off)/100e3; double rounded=f>=0 ? Math.floor(f+0.5) : Math.ceil(f-0.5);
			c.off=rounded*100e3-center; c.maxCfo=25000; c.snapped=true; }
		else { c.off=off; c.maxCfo=60000; }
		for(Candidate old:cands) if(Math.abs(old.off-c.off)<50e3) return; cands.add(c);
	}
	static Block search(float[] x,double center,double dialOff,double fs,boolean mbms,BooleanSupplier cancelled) {
		return search(x,center,dialOff,fs,mbms,cancelled,null);
	}
	static Block search(float[] x,double center,double dialOff,double fs,boolean mbms,BooleanSupplier cancelled,Consumer<Found> progress) {
		Block block=new Block(); block.carriers.addAll(carriers(x,fs)); List<Candidate> cands=new ArrayList<Candidate>(); addCandidate(cands,center,dialOff,true);
		// Decode the selected frequency immediately; the raster probe can take
		// considerably longer and must not delay already decoded cells.
		if(cancelled!=null && cancelled.getAsBoolean()) return null;
		searchCandidate(x,fs,mbms,cands.get(0),block,progress);
		if(cancelled!=null && cancelled.getAsBoolean()) return null;
		if(center>0) {
			double lim=fs/2*0.92-0.7e6; List<Double> points=new ArrayList<Double>();
			for(long k=(long)Math.ceil((center-lim)/100e3);k*100e3<=center+lim;k++) points.add(k*100e3-center);
			double[] offs=new double[points.size()]; for(int i=0;i<offs.length;i++) offs[i]=points.get(i);
			List<LteCellsSync.PssProbe> probes=LteCellsSync.pssProbe(x,fs,offs,25000,10f);
			if(cancelled!=null && cancelled.getAsBoolean()) return null;
			Collections.sort(probes,new Comparator<LteCellsSync.PssProbe>() { public int compare(LteCellsSync.PssProbe a,LteCellsSync.PssProbe b) { return Float.compare(b.db,a.db); } });
			List<Double> kept=new ArrayList<Double>();
			for(LteCellsSync.PssProbe p:probes) { boolean nearby=false; for(double k:kept) if(Math.abs(k-p.offsetHz)<1.4e6) nearby=true;
				if(!nearby) { kept.add(p.offsetHz); addCandidate(cands,center,p.offsetHz,true); } }
			for(Carrier c:block.carriers) { boolean nearby=false; for(double k:kept) if(Math.abs(k-c.offsetHz)<1.4e6) nearby=true; if(!nearby) addCandidate(cands,center,c.offsetHz,true); }
		} else for(Carrier c:block.carriers) addCandidate(cands,center,c.offsetHz,true);
		for(int index=1;index<cands.size();index++) {
			if(cancelled!=null && cancelled.getAsBoolean()) return null;
			searchCandidate(x,fs,mbms,cands.get(index),block,progress);
		}
		return block;
	}
	private static void addFound(Block block,Found found,Consumer<Found> progress) {
		block.found.add(found); if(progress!=null) progress.accept(found);
	}
	private static void searchCandidate(float[] x,double fs,boolean mbms,Candidate c,Block block,Consumer<Found> progress) {
			LteCellsSearch.Options o=new LteCellsSearch.Options(); o.maxCfoHz=c.maxCfo;
			Consumer<LteCellsSearch.Result> onCell=progress==null ? null : r -> progress.accept(new Found(c.off,Collections.singletonList(r)));
			List<LteCellsSearch.Result> result=LteCellsSearch.search(x,fs,c.off,o,onCell);
			if(result.isEmpty() && c.snapped && Math.abs(c.raw-c.off)>20e3) { o.maxCfoHz=60000; double previous=c.off; c.off=c.raw; result=LteCellsSearch.search(x,fs,c.off,o,onCell); if(result.isEmpty()) c.off=previous; }
			if(!result.isEmpty()) addFound(block,new Found(c.off,result),progress);
			if(mbms) {
				LteCellsSearch.Options m=new LteCellsSearch.Options(); m.maxCfoHz=c.maxCfo; m.wantSi=false; m.mbms=true;
				Consumer<LteCellsSearch.Result> onMbms=progress==null ? null : r -> { if(r.mib.ok && r.mib.mbmsBw>0) progress.accept(new Found(c.off,Collections.singletonList(r))); };
				List<LteCellsSearch.Result> rm=LteCellsSearch.search(x,fs,c.off,m,onMbms);
				if(rm.isEmpty() && c.snapped && Math.abs(c.raw-c.off)>20e3) { m.maxCfoHz=60000; double previous=c.off; c.off=c.raw; rm=LteCellsSearch.search(x,fs,c.off,m,onMbms); c.off=previous; }
				List<LteCellsSearch.Result> filtered=new ArrayList<LteCellsSearch.Result>();
				for(LteCellsSearch.Result r:rm) if(r.mib.ok && r.mib.mbmsBw>0) filtered.add(r);
				if(!filtered.isEmpty()) addFound(block,new Found(c.off,filtered),progress);
			}
	}
}
