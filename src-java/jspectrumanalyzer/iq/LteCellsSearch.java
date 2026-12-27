// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class LteCellsSearch {
	static final class Options { double maxCfoHz=25000; boolean wantSi=true,mbms; int maxCells=12; float minPssDb=9; }
	static final class Found { int pci=-1; boolean extCp,tdd; double cfoHz,frameStart,clockPpm; float pssDb,sssScore,sssSig; }
	static final class Result {
		Found found=new Found(); LteCellsSync.Mib mib=new LteCellsSync.Mib(); LteCellsReceiver.Measurements meas=new LteCellsReceiver.Measurements();
		final List<LteCellsReceiver.SiMessage> si=new ArrayList<LteCellsReceiver.SiMessage>(); int cfiSeen,dciSeen,dciFail,tbFail;
	}
	private static final class Pending { Result result; double fs0; LteCellsSync.Track track; int outIdx; boolean done; }
	private final float[] x,y; private final double fs,offsetHz,toSync; private final Options options; private final Consumer<Result> progress;
	private final List<Result> out=new ArrayList<Result>(); private final List<LteCellsSync.KnownSync> known=new ArrayList<LteCellsSync.KnownSync>();
	private final List<LteCellsReceiver.Decoded> decoded=new ArrayList<LteCellsReceiver.Decoded>(); private final List<Pending> pending=new ArrayList<Pending>();
	private LteCellsSearch(float[] x,double fs,double offsetHz,Options options,double toSync,float[] y,Consumer<Result> progress) {
		this.x=x; this.fs=fs; this.offsetHz=offsetHz; this.options=options; this.toSync=toSync; this.y=y; this.progress=progress;
	}
	static List<Result> search(float[] x,double fs,double offsetHz,Options options) {
		return search(x,fs,offsetHz,options,null);
	}
	static List<Result> search(float[] x,double fs,double offsetHz,Options options,Consumer<Result> progress) {
		if(x==null || x.length==0 || fs<LteCellsSync.SYNC_RATE*0.99) return new ArrayList<Result>();
		double toSync=LteCellsSync.SYNC_RATE/fs; int nSync=(int)(x.length/2*toSync);
		if(nSync<3*LteCellsSync.HALF) return new ArrayList<Result>();
		float[] y=LteCellsDsp.resampleBlock(x,x.length/2,fs,LteCellsSync.SYNC_RATE,offsetHz,1.3e6,0,nSync,1);
		LteCellsSearch s=new LteCellsSearch(x,fs,offsetHz,options,toSync,y,progress);
		List<LteCellsSync.Candidate> candidates=LteCellsSync.pssSearch(y,options.maxCfoHz,options.minPssDb,8,3);
		s.searchPasses(candidates); s.retryLeftovers(); return s.out;
	}
	private static LteCellsSync.Track copy(LteCellsSync.Track t) {
		LteCellsSync.Track v=new LteCellsSync.Track(); v.t0=t.t0; v.slope=t.slope; v.cfo=t.cfo; v.nHalf=t.nHalf; v.t=t.t.clone(); return v;
	}
	private static boolean hasSib1(Result r) { for(LteCellsReceiver.SiMessage m:r.si) if(m.subframe==5) return true; return false; }
	private void remember(LteCellsSync.SssResult ss,int nid2,LteCellsSync.Track t) {
		LteCellsSync.KnownSync k=new LteCellsSync.KnownSync(); k.nid1=ss.nid1; k.nid2=nid2; k.parity=ss.sf0Parity;
		k.off=!ss.tdd ? (ss.ext ? 160 : 137) : (ss.ext ? 480 : 412); k.t=t.t.clone(); known.add(k);
	}
	private void applySi(Result r,LteCellsReceiver.SiResult si) {
		r.si.addAll(si.messages); r.cfiSeen=si.cfiSeen; r.dciSeen+=si.dciSeen; r.dciFail+=si.dciFail; r.tbFail+=si.tbFail; r.meas=si.measurements;
	}
	private void accept(Result r,LteCellsSync.MibTry mt,double fs0,LteCellsSync.Track tr,boolean hardMib,int outIdx) {
		int pci=r.found.pci; boolean ext=r.found.extCp; r.mib=mt.mib;
		int sfnAt0=(mt.mib.sfn-mt.frame+1024*4)&1023; r.mib.sfn=sfnAt0;
		if(progress!=null) progress.accept(copyResult(r));
		Consumer<LteCellsReceiver.SiMessage> onSi=progress==null ? null : message -> {
			Result update=copyResult(r); update.si.clear(); update.si.add(message); progress.accept(update);
		};
		LteCellsReceiver.Decoded d=new LteCellsReceiver.Decoded(); d.pci=pci; d.ext=ext; d.nRb=mt.mib.nRb; d.ports=mt.mib.ports;
		d.phichDur=mt.mib.phichDur; d.phichRes=mt.mib.phichRes; d.mibTail=mt.mib.mibTail; d.fs0=fs0; d.startIn=r.found.frameStart; d.cfo=tr.cfo; d.sfnAt0=sfnAt0;
		int nRb=d.nRb; double halfBw=nRb*90e3+30e3;
		if(options.wantSi && !r.found.tdd && Math.abs(offsetHz)+halfBw<fs/2) {
			LteCellsPhy.Cell c=new LteCellsPhy.Cell(); c.pci=pci; c.extCp=ext; c.nRb=nRb; c.ports=d.ports; c.phichDur=d.phichDur; c.phichRes=d.phichRes; c.mibTail=d.mibTail;
			List<LteCellsReceiver.Under> under=LteCellsReceiver.sameTiming(decoded,fs0,tr.cfo,ext,pci); LteCellsPhy.Dci hint=null;
			for(LteCellsReceiver.Under u:under) if(u.d.haveSib1 && u.d.nRb==nRb) { hint=u.d.sib1; break; }
			if(hardMib) applySi(r,LteCellsReceiver.siStage(x,fs,offsetHz,c,r.found.frameStart,under.isEmpty() ? tr.cfo : under.get(0).d.cfo,tr.slope/LteCellsSync.HALF,sfnAt0,2,under,hint,d,onSi));
			else {
				applySi(r,LteCellsReceiver.siStage(x,fs,offsetHz,c,r.found.frameStart,tr.cfo,tr.slope/LteCellsSync.HALF,sfnAt0,0,Collections.<LteCellsReceiver.Under>emptyList(),null,d,onSi));
				if(r.si.isEmpty() && !under.isEmpty()) { r.si.clear(); applySi(r,LteCellsReceiver.siStage(x,fs,offsetHz,c,r.found.frameStart,under.get(0).d.cfo,tr.slope/LteCellsSync.HALF,sfnAt0,2,under,hint,d,onSi)); }
			}
		}
		d.slope=tr.slope; d.outIdx=outIdx>=0 ? outIdx : out.size(); decoded.add(d);
		if(outIdx>=0) out.set(outIdx,r); else out.add(r);
	}
	private void searchPasses(List<LteCellsSync.Candidate> candidates) {
		int knownBefore=0;
		for(int pass=0;pass<4;pass++) {
			if(pass>=1 && known.size()==knownBefore) break; knownBefore=known.size();
			for(LteCellsSync.Candidate cd:candidates) {
				if(out.size()>=options.maxCells) break; LteCellsSync.Track track=LteCellsSync.pssTrack(y,cd); if(track==null) continue;
				float[] ys=y.clone(); LteCellsDsp.mixDown(ys,ys.length/2,track.cfo,LteCellsSync.SYNC_RATE,0);
				LteCellsSync.Track original=copy(track); float[] ys0=ys.clone();
				List<LteCellsSync.SssResult> sss=LteCellsSync.sssDetect(ys,cd.nid2,track,known);
				for(LteCellsSync.SssResult ss:sss) {
					if(out.size()>=options.maxCells) break; track=copy(original); ys=ys0.clone(); if(!ss.ok) continue;
					int pci=3*ss.nid1+cd.nid2; boolean dup=false;
					for(Result r:out) if(r.found.pci==pci) dup=true; for(Pending p:pending) if(p.result.found.pci==pci) dup=true; if(dup) continue;
					double frameOff=!ss.tdd ? 832.0 : ss.ext ? 2272.0 : 2194.0;
					double fs0=track.t0+track.slope*ss.sf0Parity-frameOff, frameLen=2*track.slope;
					while(fs0-frameLen>=0) fs0-=frameLen; while(fs0<0) fs0+=frameLen;
					Result r=new Result(); r.found.pci=pci; r.found.extCp=ss.ext; r.found.tdd=ss.tdd; r.found.cfoHz=track.cfo;
					r.found.clockPpm=(track.slope/LteCellsSync.HALF-1)*1e6; r.found.pssDb=cd.db; r.found.sssScore=ss.score; r.found.sssSig=ss.sig; r.found.frameStart=fs0/toSync;
					LteCellsSync.MibTry mt=LteCellsReceiver.pbchStage(ys,track,fs0,pci,ss.ext,true,false,options.mbms,decoded,r.meas);
					r.found.cfoHz=track.cfo; boolean hardMib=false;
					if(!mt.ok && ss.sig>=3) { mt=LteCellsReceiver.pbchStage(ys,track,fs0,pci,ss.ext,false,true,options.mbms,decoded,r.meas); r.found.cfoHz=track.cfo; hardMib=mt.ok; }
					if(!mt.ok) {
						int idx=-1; if(ss.sig>=5.5f) { remember(ss,cd.nid2,original); idx=out.size(); out.add(r); }
						if(!ss.tdd && ss.sig>=3) { Pending p=new Pending(); p.result=r; p.fs0=fs0; p.track=copy(track); p.outIdx=idx; pending.add(p); }
						continue;
					}
					accept(r,mt,fs0,track,hardMib,-1); remember(ss,cd.nid2,original);
				}
			}
		}
	}
	private static Result copyResult(Result a) {
		Result b=new Result(); b.found.pci=a.found.pci; b.found.extCp=a.found.extCp; b.found.tdd=a.found.tdd;
		b.found.cfoHz=a.found.cfoHz; b.found.frameStart=a.found.frameStart; b.found.clockPpm=a.found.clockPpm;
		b.found.pssDb=a.found.pssDb; b.found.sssScore=a.found.sssScore; b.found.sssSig=a.found.sssSig;
		b.mib.ok=a.mib.ok; b.mib.nRb=a.mib.nRb; b.mib.ports=a.mib.ports; b.mib.phichDur=a.mib.phichDur;
		b.mib.phichRes=a.mib.phichRes; b.mib.sfn=a.mib.sfn; b.mib.mibTail=a.mib.mibTail; b.mib.mbmsBw=a.mib.mbmsBw;
		b.meas.rsrpDb=a.meas.rsrpDb; b.meas.rssiDb=a.meas.rssiDb; b.meas.rsrqDb=a.meas.rsrqDb; b.meas.sinrDb=a.meas.sinrDb;
		b.si.addAll(a.si); b.cfiSeen=a.cfiSeen; b.dciSeen=a.dciSeen; b.dciFail=a.dciFail; b.tbFail=a.tbFail; return b;
	}
	private int progress() { int value=decoded.size(); for(Result r:out) if(hasSib1(r)) value++; return value; }
	private void retryLeftovers() {
		int tries=0;
		for(int outer=0;outer<3;outer++) {
			int before=progress();
			for(int round=0;round<3;round++) {
				boolean changed=false;
				for(Pending p:pending) {
					if(p.done) continue;
					List<LteCellsReceiver.Under> under=LteCellsReceiver.sameTiming(decoded,p.fs0,p.track.cfo,p.result.found.extCp,p.result.found.pci);
					if(under.isEmpty()) continue;
					float[] ys=y.clone(); LteCellsDsp.mixDown(ys,ys.length/2,p.track.cfo,LteCellsSync.SYNC_RATE,0);
					LteCellsSync.Track tr=copy(p.track); Result r=copyResult(p.result);
					LteCellsSync.MibTry mt=LteCellsReceiver.pbchStage(ys,tr,p.fs0,r.found.pci,r.found.extCp,false,true,options.mbms,decoded,r.meas);
					r.found.cfoHz=tr.cfo; if(!mt.ok) continue;
					p.done=true; changed=true; if(p.outIdx<0 && out.size()>=options.maxCells+4) continue;
					accept(r,mt,p.fs0,tr,true,p.outIdx);
				}
				if(!changed) break;
			}
			for(Pending p:pending) {
				if(!options.wantSi || tries>=6) break; if(p.done) continue;
				List<LteCellsReceiver.Under> under=LteCellsReceiver.sameTiming(decoded,p.fs0,p.track.cfo,p.result.found.extCp,p.result.found.pci);
				if(under.isEmpty()) continue; LteCellsReceiver.Decoded d=under.get(0).d; double halfBw=d.nRb*90e3+30e3;
				if(Math.abs(offsetHz)+halfBw>=fs/2) continue; tries++;
				int sfn=(d.sfnAt0-under.get(0).frameOffset+1024)&1023; double cfo=d.cfo;
				int[] order={d.ports,d.ports==2 ? 4 : 2,d.ports==1 ? 4 : 1};
				for(int ports:order) {
					Result r=copyResult(p.result); LteCellsPhy.Cell c=new LteCellsPhy.Cell();
					c.pci=r.found.pci; c.extCp=r.found.extCp; c.nRb=d.nRb; c.ports=ports; c.phichDur=d.phichDur; c.phichRes=d.phichRes; c.mibTail=d.mibTail;
					LteCellsReceiver.Decoded next=new LteCellsReceiver.Decoded();
					applySi(r,LteCellsReceiver.siStage(x,fs,offsetHz,c,r.found.frameStart,cfo,p.track.slope/LteCellsSync.HALF,sfn,2,under,d.haveSib1 ? d.sib1 : null,next));
					if(r.si.isEmpty()) continue; r.found.cfoHz=cfo; r.mib.ok=true; r.mib.nRb=d.nRb; r.mib.ports=ports;
					r.mib.phichDur=d.phichDur; r.mib.phichRes=d.phichRes; r.mib.mibTail=d.mibTail; r.mib.sfn=sfn; p.done=true;
					next.pci=c.pci; next.ext=c.extCp; next.nRb=c.nRb; next.ports=ports; next.phichDur=c.phichDur; next.phichRes=c.phichRes; next.mibTail=c.mibTail;
					next.fs0=p.fs0; next.startIn=r.found.frameStart; next.cfo=cfo; next.sfnAt0=sfn; next.slope=p.track.slope;
					if(p.outIdx>=0) { next.outIdx=p.outIdx; out.set(p.outIdx,r); }
					else if(out.size()<options.maxCells+4) { next.outIdx=out.size(); out.add(r); }
					if(next.outIdx>=0 && decoded.size()<64) decoded.add(next); break;
				}
			}
			for(int round=0;round<3 && options.wantSi;round++) {
				boolean changed=false;
				for(int di=0;di<decoded.size();di++) {
					LteCellsReceiver.Decoded d=decoded.get(di);
					if(d.outIdx<0 || d.outIdx>=out.size() || hasSib1(out.get(d.outIdx))) continue;
					double halfBw=d.nRb*90e3+30e3;
					if(out.get(d.outIdx).found.tdd || Math.abs(offsetHz)+halfBw>=fs/2) continue;
					List<LteCellsReceiver.Under> under=LteCellsReceiver.sameTiming(decoded,d.fs0,d.cfo,d.ext,d.pci); if(under.isEmpty()) continue;
					Result r=copyResult(out.get(d.outIdx)); r.si.clear();
					LteCellsPhy.Cell c=new LteCellsPhy.Cell(); c.pci=d.pci; c.extCp=d.ext; c.nRb=d.nRb; c.ports=d.ports; c.phichDur=d.phichDur; c.phichRes=d.phichRes; c.mibTail=d.mibTail;
					LteCellsPhy.Dci hint=null; for(LteCellsReceiver.Under u:under) if(u.d.haveSib1 && u.d.nRb==d.nRb) { hint=u.d.sib1; break; }
					applySi(r,LteCellsReceiver.siStage(x,fs,offsetHz,c,d.startIn,under.get(0).d.cfo,d.slope/LteCellsSync.HALF,d.sfnAt0,2,under,hint,d));
					if(!hasSib1(r)) continue; out.set(d.outIdx,r); changed=true;
				}
				if(!changed) break;
			}
			if(progress()==before) break;
		}
	}
}
