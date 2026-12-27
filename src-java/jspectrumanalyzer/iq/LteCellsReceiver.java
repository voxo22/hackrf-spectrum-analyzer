// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

final class LteCellsReceiver {
	static final class Decoded {
		int pci,nRb=6,ports=1,phichDur,phichRes,mibTail,sfnAt0;
		boolean ext; double fs0,cfo,startIn,slope=9600; int outIdx=-1;
		boolean haveSib1; LteCellsPhy.Dci sib1; byte[] sib1Tb;
		final List<DciEvent> dcis=new ArrayList<DciEvent>();
	}
	static final class DciEvent { int frame,sf,cfi,cce; byte[] coded; }
	static final class Under { Decoded d; int frameOffset; }
	static final class Measurements { float rsrpDb=-200,rssiDb=-200,rsrqDb=-99,sinrDb=-99; }
	static final class SiMessage { int sfn,subframe,format; byte[] bits; }
	static final class SiResult {
		final List<SiMessage> messages=new ArrayList<SiMessage>(); final Measurements measurements=new Measurements();
		int cfiSeen,dciSeen,dciFail,tbFail;
	}
	private static final int[] PORTS={1,2,4};
	private LteCellsReceiver() { }
	private static LteCellsPhy.Cell cfgOf(Decoded d,int nRb) {
		LteCellsPhy.Cell c=new LteCellsPhy.Cell(); c.pci=d.pci; c.extCp=d.ext; c.nRb=nRb; c.ports=d.ports;
		c.phichDur=d.phichDur; c.phichRes=d.phichRes; c.mibTail=d.mibTail; return c;
	}
	static List<Under> sameTiming(List<Decoded> decoded,double fs0,double cfo,boolean ext,int pci) {
		List<Under> result=new ArrayList<Under>();
		for(Decoded d:decoded) {
			if(d.pci==pci || d.ext!=ext || Math.abs(d.cfo-cfo)>1500) continue;
			double dt=fs0-d.fs0; int k=round(dt/(2*LteCellsSync.HALF));
			if(Math.abs(dt-k*2*LteCellsSync.HALF)>6) continue;
			Under u=new Under(); u.d=d; u.frameOffset=k; result.add(u);
		}
		return result;
	}
	private static int round(double x) { return x>=0 ? (int)Math.floor(x+0.5) : (int)Math.ceil(x-0.5); }
	/** Cancel previously decoded cells on the six-resource-block PBCH grid. */
	static void cancelUnderPbch(LteCellsCore.Grid g,List<Under> under,int frame) {
		List<LteCellsCore.Channel> channels=new ArrayList<LteCellsCore.Channel>();
		for(int i=0;i<under.size();i++) channels.add(null);
		for(int pass=0;pass<2;pass++) for(int i=0;i<under.size();i++) {
			Under u=under.get(i); Decoded d=u.d; int sfn=(d.sfnAt0+frame+u.frameOffset)&1023;
			LteCellsPhy.Cell c=cfgOf(d,6);
			if(pass==1) LteCellsCore.cancelKnown(g,channels.get(i),c,0,sfn,d.nRb,1,null);
			int n=LteCellsPhy.symbolsPerSlot(c.extCp);
			LteCellsCore.Channel ch=LteCellsCore.chanEst(g,c,0,c.ports,2,n,n+3); channels.set(i,ch);
			LteCellsCore.cancelKnown(g,ch,c,0,sfn,d.nRb,-1,null);
		}
	}
	private static float[] qpsk(byte[] bits) {
		float[] result=new float[(bits.length/2)*2]; float s=(float)(1/Math.sqrt(2));
		for(int i=0;i<result.length;i++) result[i]=bits[i]!=0 ? -s : s; return result;
	}
	static List<LteCellsCore.TxPart> knownParts(Decoded d,LteCellsPhy.Cell c,int frame,int sf,int sfn,int cfi) {
		List<LteCellsCore.TxPart> result=new ArrayList<LteCellsCore.TxPart>();
		if(sf==5 && sfn%2==0 && d.haveSib1 && d.sib1Tb!=null && d.sib1Tb.length>0 && cfi>0) {
			int[][] prb=LteCellsPhy.prbs(d.sib1,c.nRb); boolean ok=prb[0].length>0;
			for(int[] slot:prb) for(int v:slot) if(v<0 || v>=c.nRb) ok=false;
			byte[] tb=LteCellsFec.appendCrc(d.sib1Tb,LteCellsFec.CRC24A,24,0); int k=LteCellsFec.turboSizeFor(tb.length), filler=k-tb.length;
			if(ok && k>0) {
				LteCellsCore.TxPart pt=new LteCellsCore.TxPart(); pt.res=LteCellsPhy.pdschRes(c,sf,cfi,prb[0],prb[1]);
				byte[] cb=new byte[k]; System.arraycopy(tb,0,cb,filler,tb.length); int nl=c.ports>1 ? 2 : 1;
				int length=nl*2*(pt.res.size()*2/(nl*2)), seq=(sfn/2)%4, rv=((3*seq+1)/2)%4;
				byte[] e=LteCellsFec.turboRateMatch(LteCellsFec.turboEncode(cb),k,filler,length,rv);
				byte[] cs=LteCellsFec.gold((LteCellsBroadcast.SI_RNTI<<14)+(sf<<9)+c.pci,length);
				for(int i=0;i<length;i++) e[i]^=cs[i]; pt.symbols=qpsk(e); result.add(pt);
			}
		}
		for(DciEvent ev:d.dcis) {
			if(ev.frame!=frame || ev.sf!=sf) continue;
			LteCellsPhy.Control ctl=LteCellsPhy.control(c,ev.cfi,sf); int total=ctl.pdcchQuad.length*8, off=ev.cce*72;
			if(off+ev.coded.length>total) continue;
			byte[] cs=LteCellsFec.gold(sf*512+c.pci,total), e=ev.coded.clone(); for(int i=0;i<e.length;i++) e[i]^=cs[off+i];
			float[] symbols=qpsk(e);
			for(int q=0;q*4+3<symbols.length/2;q++) {
				LteCellsPhy.Reg rg=ctl.pdcchQuad[off/8+q]; LteCellsCore.TxPart pt=new LteCellsCore.TxPart(); pt.res=new ArrayList<int[]>();
				for(int i=0;i<4;i++) pt.res.add(new int[] {rg.l,rg.k[i]}); pt.symbols=Arrays.copyOfRange(symbols,8*q,8*q+8); result.add(pt);
			}
		}
		return result;
	}
	static void cancelUnder(LteCellsCore.Grid g,List<Under> under,int sf,int frame,int nRbGrid) {
		List<Under> selected=new ArrayList<Under>();
		for(Under u:under) if(nRbGrid==6 || u.d.nRb==nRbGrid) selected.add(u);
		LteCellsCore.Channel[] channels=new LteCellsCore.Channel[selected.size()];
		@SuppressWarnings("unchecked") List<LteCellsCore.TxPart>[] parts=(List<LteCellsCore.TxPart>[])new List<?>[selected.size()];
		for(int pass=0;pass<2;pass++) for(int i=0;i<selected.size();i++) {
			Under u=selected.get(i); Decoded d=u.d; int ownFrame=frame+u.frameOffset, sfn=(d.sfnAt0+ownFrame)&1023;
			LteCellsPhy.Cell c=cfgOf(d,nRbGrid);
			if(pass==1) LteCellsCore.cancelKnown(g,channels[i],c,sf,sfn,d.nRb,1,nRbGrid>6 ? parts[i] : null);
			if(sf==0 && nRbGrid==6) { int n=LteCellsPhy.symbolsPerSlot(c.extCp); channels[i]=LteCellsCore.chanEst(g,c,sf,c.ports,2,n,n+3); }
			else channels[i]=LteCellsCore.chanEst(g,c,sf,c.ports,pass==1 ? 2 : 0,0,99);
			if(nRbGrid>6) parts[i]=knownParts(d,c,ownFrame,sf,sfn,LteCellsSync.pcfichDecode(g,channels[i],c,sf));
			LteCellsCore.cancelKnown(g,channels[i],c,sf,sfn,d.nRb,-1,nRbGrid>6 ? parts[i] : null);
		}
	}
	static LteCellsSync.MibTry pbchStage(float[] ys,LteCellsSync.Track tr,double fs0,int pci,boolean ext,
			boolean fixCfo,boolean hard,boolean mbms,List<Decoded> decoded,Measurements measurements) {
		LteCellsPhy.Cell c6=new LteCellsPhy.Cell(); c6.pci=pci; c6.extCp=ext; c6.nRb=6; c6.ports=4;
		List<int[]> pres=LteCellsSync.pbchRes(pci,ext); List<float[][]> llr=new ArrayList<float[][]>();
		double rsrp=0,rssi=0,nv=0; int count=0; double frameLen=2*tr.slope;
		List<Under> under=hard ? sameTiming(decoded,fs0,tr.cfo,ext,pci) : new ArrayList<Under>();
		if(!under.isEmpty()) { double d=under.get(0).d.cfo-tr.cfo; LteCellsDsp.mixDown(ys,ys.length/2,d,LteCellsSync.SYNC_RATE,0); tr.cfo+=d; }
		for(int pass=fixCfo ? 0 : 1;pass<2;pass++) {
			float rotRe=0,rotIm=0;
			for(int f=0;;f++) {
				int s=round(fs0+f*frameLen);
				if(s<0 || s+15*LteCellsSync.NFFT6+8>ys.length/2) break;
				if(pass==0) {
					int n=LteCellsPhy.symbolsPerSlot(ext);
					for(int sf=0;sf<10;sf++) {
						int s2=s+sf*15*LteCellsSync.NFFT6; if(s2+15*LteCellsSync.NFFT6+8>ys.length/2) break;
						LteCellsCore.Grid g=LteCellsCore.ofdmDemod(ys,s2,6,ext,LteCellsSync.NFFT6);
						for(int l:new int[] {0,n-3}) {
							float[] ra=LteCellsPhy.crsSeq(pci,2*sf,l,ext), rb=LteCellsPhy.crsSeq(pci,2*sf+1,l,ext);
							for(int p=0;p<2;p++) for(int k=0;k<72;k++) {
								if(!LteCellsPhy.crsAt(c6,sf,l,k,p)) continue;
								int mm=2*(k/6+LteCellsPhy.MAX_RB-6), ga=g.at(l,k), gb=g.at(n+l,k);
								float ar=g.values[ga]*ra[mm]+g.values[ga+1]*ra[mm+1], ai=g.values[ga+1]*ra[mm]-g.values[ga]*ra[mm+1];
								float br=g.values[gb]*rb[mm]+g.values[gb+1]*rb[mm+1], bi=g.values[gb+1]*rb[mm]-g.values[gb]*rb[mm+1];
								rotRe+=br*ar+bi*ai; rotIm+=bi*ar-br*ai;
							}
						}
					}
					continue;
				}
				LteCellsCore.Grid g=LteCellsCore.ofdmDemod(ys,s,6,ext,LteCellsSync.NFFT6);
				if(!under.isEmpty()) cancelUnderPbch(g,under,f);
				int n=LteCellsPhy.symbolsPerSlot(ext);
				LteCellsCore.Channel ch=hard && !under.isEmpty() ? LteCellsCore.chanEst(g,c6,0,4,3,n,n+3)
						: LteCellsCore.chanEst(g,c6,0,4,hard ? 3 : 0,0,99);
				rsrp+=ch.rsrp; rssi+=ch.rssi; nv+=ch.noiseVar; count++;
				float[][] l=new float[3][]; for(int pi=0;pi<3;pi++) l[pi]=LteCellsSync.txdRes(g,ch,pres,PORTS[pi]); llr.add(l);
			}
			if(pass==0 && (rotRe!=0 || rotIm!=0)) { double d=Math.atan2(rotIm,rotRe)/(2*Math.PI*0.5e-3);
				LteCellsDsp.mixDown(ys,ys.length/2,d,LteCellsSync.SYNC_RATE,0); tr.cfo+=d; }
		}
		if(count!=0 && !hard) {
			measurements.rsrpDb=(float)(10*Math.log10(Math.max(1e-20,rsrp/count)));
			measurements.rssiDb=(float)(10*Math.log10(Math.max(1e-20,rssi/count)));
			measurements.rsrqDb=(float)(10*Math.log10(Math.max(1e-20,6*rsrp/Math.max(1e-20,rssi))));
			measurements.sinrDb=(float)(10*Math.log10(Math.max(1e-20,rsrp/Math.max(1e-20,nv))));
		}
		float[][][] frames=llr.toArray(new float[llr.size()][][]); LteCellsSync.MibTry mt=LteCellsSync.mibDecode(frames,pci,ext,mbms);
		if(!mt.ok && hard && !mbms) mt=LteCellsSync.mibCombine(frames,pci,ext);
		return mt;
	}
	static SiResult siStage(float[] x,double fs,double offsetHz,LteCellsPhy.Cell c,double start,double cfo,double clockScale,
			int sfnAt0,int wide,List<Under> under,LteCellsPhy.Dci hint,Decoded record) {
		return siStage(x,fs,offsetHz,c,start,cfo,clockScale,sfnAt0,wide,under,hint,record,null);
	}
	static SiResult siStage(float[] x,double fs,double offsetHz,LteCellsPhy.Cell c,double start,double cfo,double clockScale,
			int sfnAt0,int wide,List<Under> under,LteCellsPhy.Dci hint,Decoded record,Consumer<SiMessage> progress) {
		SiResult result=new SiResult(); int n=x.length/2, nRb=c.nRb, nfft=LteCellsPhy.nfft(nRb);
		double rate=15000.0*nfft, halfBw=nRb*90e3+30e3, frameIn=0.01*fs*clockScale;
		int nFrames=(int)Math.floor((n-start-64)/frameIn); if(nFrames<1) return result;
		int sfLen=15*nfft;
		float[] z=LteCellsDsp.resampleBlock(x,n,fs,rate,offsetHz+cfo,2*halfBw,start,nFrames*10*sfLen+16,clockScale);
		double rsrp=0,rssi=0,nv=0; int nm=0; boolean sib1Got=false;
		List<LteCellsBroadcast.Repetition> reps=new ArrayList<LteCellsBroadcast.Repetition>();
		List<LteCellsPhy.Dci> sib1Dcis=new ArrayList<LteCellsPhy.Dci>();
		for(int fr=0;fr<nFrames;fr++) for(int sf=0;sf<10;sf++) {
			int sfn=(sfnAt0+fr)&1023;
			LteCellsCore.Grid g=LteCellsCore.ofdmDemod(z,(fr*10+sf)*sfLen,nRb,c.extCp,nfft);
			cancelUnder(g,under,sf,fr,nRb);
			LteCellsCore.Channel ch=LteCellsCore.chanEst(g,c,sf,c.ports,wide,0,99);
			rsrp+=ch.rsrp; rssi+=ch.rssi; nv+=ch.noiseVar; nm++;
			int cfi=LteCellsSync.pcfichDecode(g,ch,c,sf); if(cfi==0) continue; result.cfiSeen=cfi;
			if(sf==5 && sfn%2==0) {
				LteCellsBroadcast.Repetition rp=new LteCellsBroadcast.Repetition(); rp.grid=g; rp.channel=ch; rp.sfn=sfn; rp.cfi=cfi; reps.add(rp);
			}
			LteCellsBroadcast.DciResult found=LteCellsBroadcast.findDci(g,ch,c,sf,cfi); result.dciFail+=found.failed;
			for(LteCellsBroadcast.DciFound df:found.found) {
				if(record!=null) { DciEvent ev=new DciEvent(); ev.frame=fr; ev.sf=sf; ev.cfi=cfi; ev.cce=df.cce; ev.coded=df.coded; record.dcis.add(ev); }
				result.dciSeen++; int[][] prbs=LteCellsPhy.prbs(df.d,nRb); boolean ok=prbs[0].length>0;
				for(int[] slot:prbs) for(int v:slot) if(v<0 || v>=nRb) ok=false;
				if(!ok) { result.dciFail++; continue; }
				if(sf==5 && sfn%2==0) sib1Dcis.add(df.d);
				byte[] msg=LteCellsBroadcast.decodePdsch(g,ch,c,sf,cfi,df.d);
				if(msg==null) { result.tbFail++; continue; }
				if(sf==5 && sfn%2==0) {
					sib1Got=true;
					if(record!=null && (record.sib1Tb==null || record.sib1Tb.length==0)) { record.haveSib1=true; record.sib1=df.d; record.sib1Tb=msg; }
				}
				boolean again=false; for(SiMessage old:result.messages) if(Arrays.equals(old.bits,msg)) again=true;
				if(!again) { SiMessage sm=new SiMessage(); sm.sfn=sfn; sm.subframe=sf; sm.bits=msg; sm.format=df.d.format; result.messages.add(sm); if(progress!=null) progress.accept(sm); }
			}
		}
		if(!sib1Got && reps.size()>=2) {
			List<LteCellsPhy.Dci> hyps=new ArrayList<LteCellsPhy.Dci>(sib1Dcis); if(hint!=null) hyps.add(hint);
			for(int h=0;h<hyps.size() && h<4 && !sib1Got;h++) {
				LteCellsPhy.Dci dd=hyps.get(h); boolean duplicate=false;
				for(int q=0;q<h;q++) { LteCellsPhy.Dci prev=hyps.get(q);
					if(prev.tbs==dd.tbs && prev.rbStart==dd.rbStart && prev.lCrb==dd.lCrb && prev.distributed==dd.distributed) duplicate=true; }
				if(duplicate) continue; byte[] msg=LteCellsBroadcast.combineSib1(reps,c,dd); if(msg==null) continue;
				sib1Got=true; SiMessage sm=new SiMessage(); sm.sfn=reps.get(0).sfn; sm.subframe=5; sm.bits=msg; sm.format=dd.format;
				if(record!=null && (record.sib1Tb==null || record.sib1Tb.length==0)) { record.haveSib1=true; record.sib1=dd; record.sib1Tb=msg; }
				result.messages.add(sm); if(progress!=null) progress.accept(sm);
			}
		}
		if(nm>0) {
			result.measurements.rsrpDb=(float)(10*Math.log10(Math.max(1e-20,rsrp/nm)));
			result.measurements.rssiDb=(float)(10*Math.log10(Math.max(1e-20,rssi/nm)));
			result.measurements.rsrqDb=(float)(10*Math.log10(Math.max(1e-20,nRb*rsrp/Math.max(1e-20,rssi))));
			result.measurements.sinrDb=(float)(10*Math.log10(Math.max(1e-20,rsrp/Math.max(1e-20,nv))));
		}
		return result;
	}
}
