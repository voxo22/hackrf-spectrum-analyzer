// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class LteCellsSync {
	static final int NFFT6=128, HALF=9600;
	static final double SYNC_RATE=1_920_000;
	static final class Candidate { int nid2, t0; double cfo; float db; }
	static final class PssProbe { double offsetHz; float db; }
	static final class Track { double t0, slope, cfo; int nHalf; double[] t; }
	static final class SssResult { boolean ok, ext, tdd; int nid1, sf0Parity; float score, sig; }
	static final class KnownSync { int nid1,nid2,parity,off; double[] t; }
	static final class Mib { boolean ok; int nRb,ports,phichDur,phichRes,sfn,mibTail,mbmsBw; }
	static final class MibTry { boolean ok; Mib mib=new Mib(); int frame; }
	private static final float[][] PSS_TIME=createPssTime();
	private LteCellsSync() { }
	private static float[][] createPssTime() {
		float[][] result=new float[3][]; LteCellsDsp.Fft fft=new LteCellsDsp.Fft(NFFT6);
		for(int n2=0;n2<3;n2++) {
			float[] d=LteCellsPhy.pss(n2), b=new float[2*NFFT6];
			for(int n=0;n<62;n++) { int bin=LteCellsPhy.bin(n+5,6,NFFT6); b[2*bin]=d[2*n]; b[2*bin+1]=d[2*n+1]; }
			fft.run(b,true); float energy=0;
			for(int i=0;i<NFFT6;i++) energy+=b[2*i]*b[2*i]+b[2*i+1]*b[2*i+1];
			float scale=(float)Math.sqrt(energy); for(int i=0;i<b.length;i++) b[i]/=scale; result[n2]=b;
		}
		return result;
	}
	static float[] pssTime(int nid2) { return PSS_TIME[nid2].clone(); }
	static float[] withCfo(float[] t, double hz, double fs) {
		float[] out=new float[t.length];
		for(int i=0;i<t.length/2;i++) {
			double a=2*Math.PI*hz*i/fs; float cr=(float)Math.cos(a), ci=(float)Math.sin(a), r=t[2*i], q=t[2*i+1];
			out[2*i]=r*cr-q*ci; out[2*i+1]=r*ci+q*cr;
		}
		return out;
	}
	static float[] xcorr(float[] y, int n, float[] template) {
		int len=template.length/2, fftSize=4096, step=fftSize-len, count=n>=len ? n-len+1 : 0;
		float[] result=new float[2*count]; if(count==0) return result;
		LteCellsDsp.Fft fft=new LteCellsDsp.Fft(fftSize); float[] tf=new float[2*fftSize], b=new float[2*fftSize];
		System.arraycopy(template,0,tf,0,template.length); fft.run(tf,false);
		for(int i=0;i<fftSize;i++) { tf[2*i]/=fftSize; tf[2*i+1]=-tf[2*i+1]/fftSize; }
		for(int s=0;s<count;s+=step) {
			for(int i=0;i<fftSize;i++) { int j=s+i; b[2*i]=j<n ? y[2*j] : 0; b[2*i+1]=j<n ? y[2*j+1] : 0; }
			fft.run(b,false);
			for(int i=0;i<fftSize;i++) { float ar=b[2*i], ai=b[2*i+1], br=tf[2*i], bi=tf[2*i+1]; b[2*i]=ar*br-ai*bi; b[2*i+1]=ar*bi+ai*br; }
			fft.run(b,true);
			for(int t=0;t<=step && s+t<count;t++) { result[2*(s+t)]=b[2*t]; result[2*(s+t)+1]=b[2*t+1]; }
		}
		return result;
	}
	static List<Candidate> pssSearch(float[] y, double maxCfo, float minDb, int halves, int perNid2) {
		List<Candidate> out=new ArrayList<Candidate>(); int nUse=Math.min(y.length/2,halves*HALF+NFFT6);
		if(nUse<HALF+NFFT6) return out;
		double step=7500; int nh=Math.max(0,(int)Math.ceil(maxCfo/step-0.34));
		for(int n2=0;n2<3;n2++) {
			float[][] folds=new float[2*nh+1][HALF]; double[] means=new double[folds.length];
			for(int h=-nh;h<=nh;h++) {
				float[] corr=xcorr(y,nUse,withCfo(PSS_TIME[n2],h*step,SYNC_RATE)), fold=folds[h+nh];
				for(int t=0;t<corr.length/2;t++) fold[t%HALF]+=corr[2*t]*corr[2*t]+corr[2*t+1]*corr[2*t+1];
				double mean=0; for(float value:fold) mean+=value; means[h+nh]=Math.max(1e-30,mean/HALF);
			}
			for(int k=0;k<perNid2;k++) {
				int bh=0, bt=0; float bdb=-100;
				for(int h=0;h<folds.length;h++) {
					float[] f=folds[h]; int pk=0; for(int i=1;i<f.length;i++) if(f[i]>f[pk]) pk=i;
					float db=(float)(10*Math.log10(Math.max(1e-30,(double)f[pk])/means[h]));
					if(db>bdb) { bdb=db; bh=h; bt=pk; }
				}
				if(bdb<(k==0 ? minDb : Math.max(minDb,12f))) break;
				Candidate cd=new Candidate(); cd.nid2=n2; cd.cfo=(bh-nh)*step; cd.t0=bt; cd.db=bdb; out.add(cd);
				for(float[] f:folds) for(int d=-64;d<=64;d++) f[(bt+d+HALF)%HALF]=0;
			}
		}
		Collections.sort(out,new Comparator<Candidate>() { public int compare(Candidate a,Candidate b) { return Float.compare(b.db,a.db); } });
		return out;
	}
	static List<PssProbe> pssProbe(float[] x,double fs,double[] offsetsHz,double maxCfoHz,float minDb) {
		List<PssProbe> out=new ArrayList<PssProbe>();
		if(x==null || fs<SYNC_RATE*0.99 || offsetsHz.length==0) return out;
		int nSync=4*HALF+NFFT6+16, len=(int)Math.ceil(nSync*fs/SYNC_RATE)+64;
		if(x.length/2<len) return out;
		int n=LteCellsDsp.pow2At(len), m=1; while(fs*m/n<2.4e6) m<<=1; if(m>n) m=n;
		double fsM=fs*m/n, binHz=fs/n; LteCellsDsp.Fft big=new LteCellsDsp.Fft(n), small=new LteCellsDsp.Fft(m);
		float[] spectrum=new float[2*n], y=new float[2*m]; System.arraycopy(x,0,spectrum,0,2*len); big.run(spectrum,false);
		int half=(int)Math.floor(0.7e6/binHz);
		for(double off:offsetsHz) {
			long center=off>=0 ? (long)Math.floor(off/binHz+0.5) : (long)Math.ceil(off/binHz-0.5);
			java.util.Arrays.fill(y,0);
			for(int k=-half;k<=half && k<m/2;k++) {
				int src=(int)(((center+k)%n+n)%n), dst=(k+m)%m;
				y[2*dst]=spectrum[2*src]/n; y[2*dst+1]=spectrum[2*src+1]/n;
			}
			small.run(y,true); double rest=off-center*binHz;
			float[] signal=LteCellsDsp.resampleBlock(y,m,fsM,SYNC_RATE,rest,1.4e6,0,nSync,1);
			List<Candidate> candidates=pssSearch(signal,maxCfoHz,minDb,4,1);
			if(!candidates.isEmpty()) { PssProbe p=new PssProbe(); p.offsetHz=off; p.db=candidates.get(0).db; out.add(p); }
		}
		return out;
	}
	private static float[] dotConj(float[] y, int at, float[] template, int offset, int len) {
		float re=0, im=0;
		for(int i=0;i<len;i++) {
			float tr=template[2*(offset+i)], ti=template[2*(offset+i)+1], yr=y[2*(at+i)], yi=y[2*(at+i)+1];
			re+=tr*yr+ti*yi; im+=tr*yi-ti*yr;
		}
		return new float[] {re,im};
	}
	private static double[] fit(List<Double> ms, List<Double> ts) {
		double sm=0, st=0, smm=0, smt=0, count=ms.size();
		for(int i=0;i<ms.size();i++) { double m=ms.get(i), t=ts.get(i); sm+=m; st+=t; smm+=m*m; smt+=m*t; }
		double den=count*smm-sm*sm;
		return new double[] {den>0 ? (count*smt-sm*st)/den : HALF, sm, st};
	}
	static Track pssTrack(float[] y, Candidate cd) {
		float[] p=PSS_TIME[cd.nid2], tpl=withCfo(p,cd.cfo,SYNC_RATE);
		List<Double> ms=new ArrayList<Double>(), ts=new ArrayList<Double>();
		float splitRe=0,splitIm=0; double pred=cd.t0, slope=HALF; int samples=y.length/2;
		for(int m=0;;m++) {
			int c0=(int)Math.round(pred);
			if(c0-12<0) { pred+=slope; continue; }
			if(c0+12+NFFT6>=samples) break;
			int bi=0; float bv=-1; float[] v=new float[25];
			for(int d=-12;d<=12;d++) { float[] c=dotConj(y,c0+d,tpl,0,NFFT6); v[d+12]=c[0]*c[0]+c[1]*c[1]; if(v[d+12]>bv) { bv=v[d+12]; bi=d; } }
			double frac=0;
			if(bi>-12 && bi<12) { float a=v[bi+11], b=v[bi+12], cc=v[bi+13], den=a-2*b+cc; if(den<0) frac=0.5*(a-cc)/den; }
			int at=c0+bi; float[] c1=dotConj(y,at,tpl,0,64), c2=dotConj(y,at+64,tpl,64,64);
			splitRe+=c2[0]*c1[0]+c2[1]*c1[1]; splitIm+=c2[1]*c1[0]-c2[0]*c1[1];
			ms.add((double)m); ts.add(at+frac);
			if(ms.size()>=2) { slope=fit(ms,ts)[0]; slope=Math.max(HALF*(1-1e-4),Math.min(HALF*(1+1e-4),slope)); pred=ts.get(ts.size()-1)+slope; }
			else pred=at+frac+slope;
		}
		if(ms.size()<2) return null;
		double[] f=fit(ms,ts); Track tr=new Track(); tr.slope=f[0];
		if(Math.abs(tr.slope/HALF-1)>1e-4) tr.slope=HALF;
		tr.t0=(f[2]-tr.slope*f[1])/ms.size(); tr.nHalf=ms.get(ms.size()-1).intValue()+1; tr.t=new double[tr.nHalf];
		for(int m=0;m<tr.nHalf;m++) tr.t[m]=tr.t0+tr.slope*m;
		double cfo=cd.cfo+Math.atan2(splitIm,splitRe)/(2*Math.PI*64/SYNC_RATE);
		float[] t2=withCfo(p,cfo,SYNC_RATE); float accRe=0,accIm=0,prevRe=0,prevIm=0;
		for(int m=0;m<tr.nHalf;m++) {
			int at=(int)Math.round(tr.t[m]); if(at<0 || at+NFFT6>samples) { prevRe=prevIm=0; continue; }
			float[] c=dotConj(y,at,t2,0,NFFT6); accRe+=c[0]*prevRe+c[1]*prevIm; accIm+=c[1]*prevRe-c[0]*prevIm; prevRe=c[0]; prevIm=c[1];
		}
		double dt=tr.slope/SYNC_RATE; if(accRe!=0 || accIm!=0) cfo+=Math.atan2(accIm,accRe)/(2*Math.PI*dt);
		tr.cfo=cfo; return tr;
	}
	private static void smooth62(float[] in, float[] out) {
		for(int n=0;n<62;n++) {
			float re=0, im=0; int first=Math.max(0,n-6), last=Math.min(61,n+6);
			for(int k=first;k<=last;k++) { re+=in[2*k]; im+=in[2*k+1]; }
			out[2*n]=re/(last-first+1); out[2*n+1]=im/(last-first+1);
		}
	}
	static List<SssResult> sssDetect(float[] ys, int nid2, Track tr, List<KnownSync> known) {
		List<SssResult> all=new ArrayList<SssResult>(); SssResult best=new SssResult();
		int[] offsets={137,160,412,480}; boolean[] extended={false,true,false,true}, tdd={false,false,true,true};
		float[] pss=LteCellsPhy.pss(nid2); LteCellsDsp.Fft fft=new LteCellsDsp.Fft(NFFT6);
		float[][][] sequences=new float[3][336][];
		for(int n2=0;n2<3;n2++) for(int n1=0;n1<168;n1++) for(int w=0;w<2;w++) sequences[n2][n1*2+w]=LteCellsPhy.sss(n1,n2,w!=0 ? 5 : 0);
		for(int hyp=0;hyp<4;hyp++) {
			double[] acc=new double[336]; double norm=0; int used=0;
			for(int m=0;m<tr.nHalf;m++) {
				int p=(int)Math.round(tr.t[m]), s=p-offsets[hyp]; if(s<0 || p+NFFT6>ys.length/2) continue;
				float[] pfft=new float[2*NFFT6], sfft=new float[2*NFFT6];
				System.arraycopy(ys,2*p,pfft,0,pfft.length); System.arraycopy(ys,2*s,sfft,0,sfft.length); fft.run(pfft,false); fft.run(sfft,false);
				float[] pv=new float[124],sv=new float[124],tmp=new float[124],hs=new float[124],same=new float[124];
				for(int n=0;n<62;n++) { int bin=LteCellsPhy.bin(n+5,6,NFFT6); pv[2*n]=pfft[2*bin]; pv[2*n+1]=pfft[2*bin+1]; sv[2*n]=sfft[2*bin]; sv[2*n+1]=sfft[2*bin+1]; }
				for(KnownSync k:known) {
					if(m>=k.t.length || Math.abs(k.t[m]-tr.t[m])>2.5 || k.off!=offsets[hyp]) continue;
					float[] d=sequences[k.nid2][k.nid1*2+(m%2==k.parity ? 0 : 1)];
					for(int n=0;n<62;n++) { tmp[2*n]=sv[2*n]*d[n]; tmp[2*n+1]=sv[2*n+1]*d[n]; }
					smooth62(tmp,hs); for(int n=0;n<62;n++) { sv[2*n]-=hs[2*n]*d[n]; sv[2*n+1]-=hs[2*n+1]*d[n]; }
					if(k.nid2==nid2) { for(int i=0;i<124;i++) same[i]+=hs[i]; continue; }
					float[] kp=LteCellsPhy.pss(k.nid2);
					for(int n=0;n<62;n++) { float ar=pv[2*n], ai=pv[2*n+1], br=kp[2*n], bi=kp[2*n+1]; tmp[2*n]=ar*br+ai*bi; tmp[2*n+1]=ai*br-ar*bi; }
					smooth62(tmp,hs);
					for(int n=0;n<62;n++) { float ar=hs[2*n], ai=hs[2*n+1], br=kp[2*n], bi=kp[2*n+1]; pv[2*n]-=ar*br-ai*bi; pv[2*n+1]-=ar*bi+ai*br; }
				}
				for(int n=0;n<62;n++) { float ar=pv[2*n], ai=pv[2*n+1], br=pss[2*n], bi=pss[2*n+1]; tmp[2*n]=ar*br+ai*bi; tmp[2*n+1]=ai*br-ar*bi; }
				smooth62(tmp,hs); for(int i=0;i<124;i++) hs[i]-=same[i];
				float[] z=new float[62]; double energy=0;
				for(int n=0;n<62;n++) { z[n]=sv[2*n]*hs[2*n]+sv[2*n+1]*hs[2*n+1]; energy+=(double)z[n]*z[n]; }
				norm+=Math.sqrt(energy*62); used++;
				for(int n1=0;n1<168;n1++) {
					float[] d0=sequences[nid2][2*n1], d5=sequences[nid2][2*n1+1]; double c0=0,c5=0;
					for(int n=0;n<62;n++) { c0+=z[n]*d0[n]; c5+=z[n]*d5[n]; }
					if(m%2==0) { acc[2*n1]+=c0; acc[2*n1+1]+=c5; } else { acc[2*n1]+=c5; acc[2*n1+1]+=c0; }
				}
			}
			if(used==0 || norm<=0) continue;
			double ms=0; for(double value:acc) ms+=value*value; double rms=Math.sqrt(ms/acc.length);
			for(int i=0;i<336;i++) {
				float sc=(float)(acc[i]/norm), sig=rms>0 ? (float)(acc[i]/rms) : 0; boolean isKnown=false;
				for(KnownSync k:known) if(k.nid2==nid2 && k.nid1==i/2) isKnown=true;
				if(!isKnown && (sc>0.25f || sig>=5f)) { SssResult r=new SssResult(); r.ok=true; r.score=sc; r.sig=sig; r.nid1=i/2; r.sf0Parity=i%2; r.ext=extended[hyp]; r.tdd=tdd[hyp]; all.add(r); }
				if(sc>best.score) { best.score=sc; best.sig=sig; best.nid1=i/2; best.sf0Parity=i%2; best.ext=extended[hyp]; best.tdd=tdd[hyp]; }
			}
		}
		Collections.sort(all,new Comparator<SssResult>() { public int compare(SssResult a,SssResult b) { return Float.compare(b.sig,a.sig); } });
		List<SssResult> out=new ArrayList<SssResult>();
		for(SssResult r:all) { if(out.size()>=3 || (!out.isEmpty() && r.sig<5f)) break; boolean dup=false; for(SssResult o:out) if(o.nid1==r.nid1) dup=true; if(!dup) out.add(r); }
		if(out.isEmpty()) out.add(best); return out;
	}
	static List<int[]> pbchRes(int pci, boolean ext) {
		int n=LteCellsPhy.symbolsPerSlot(ext); List<int[]> res=new ArrayList<int[]>();
		for(int l=n;l<n+4;l++) for(int k=0;k<72;k++) {
			boolean rs=l-n<=1 || (ext && l-n==3); if(rs && k%3==(pci%6)%3) continue;
			res.add(new int[] {l,k});
		}
		return res;
	}
	static float[] txdRes(LteCellsCore.Grid y,LteCellsCore.Channel ch,List<int[]> res,int ports) {
		float[] r=new float[2*res.size()]; float[][] h=new float[ports][2*res.size()];
		for(int i=0;i<res.size();i++) {
			int[] q=res.get(i); int at=y.at(q[0],q[1]); r[2*i]=y.values[at]; r[2*i+1]=y.values[at+1];
			for(int p=0;p<ports;p++) { int hp=ch.h[p].at(q[0],q[1]); h[p][2*i]=ch.h[p].values[hp]; h[p][2*i+1]=ch.h[p].values[hp+1]; }
		}
		return LteCellsCore.txdDecode(r,h,ports,ch.noiseVar);
	}
	static void addCrs(LteCellsCore.Grid[] port,LteCellsPhy.Cell c,int sf) {
		int n=LteCellsPhy.symbolsPerSlot(c.extCp), nsym=2*n, nsc=12*c.nRb;
		for(int p=0;p<c.ports;p++) for(int lsf=0;lsf<nsym;lsf++) {
			int l=lsf%n, ns=2*sf+lsf/n; boolean has=p<=1 ? l==0 || l==n-3 : l==1; if(!has) continue;
			float[] r=LteCellsPhy.crsSeq(c.pci,ns,l,c.extCp);
			for(int k=0;k<nsc;k++) if(LteCellsPhy.crsAt(c,sf,lsf,k,p)) {
				int at=port[p].at(lsf,k), rp=2*(k/6+LteCellsPhy.MAX_RB-c.nRb); port[p].values[at]=r[rp]; port[p].values[at+1]=r[rp+1];
			}
		}
	}
	static int pcfichDecode(LteCellsCore.Grid g,LteCellsCore.Channel ch,LteCellsPhy.Cell c,int sf) {
		LteCellsPhy.Control control=LteCellsPhy.control(c,1,sf); List<int[]> res=new ArrayList<int[]>();
		for(LteCellsPhy.Reg rg:control.pcfich) for(int i=0;i<4;i++) res.add(new int[] {rg.l,rg.k[i]});
		float[] l=txdRes(g,ch,res,c.ports); if(l.length<32) return 0;
		byte[] pcs=LteCellsFec.gold((sf+1)*(2*c.pci+1)*512+c.pci,32); int cfi=1; float best=-1e30f;
		for(int k=0;k<3;k++) { float score=0;
			for(int i=0;i<32;i++) score+=(pcs[i]!=0 ? -l[i] : l[i])*(LteCellsPhy.CFI_CODE[k][i]!=0 ? -1f : 1f);
			if(score>best) { best=score; cfi=k+1; }
		}
		return cfi;
	}
	static int mibMask(int ports) { return ports==1 ? 0 : ports==2 ? 0xffff : 0x5555; }
	static float agreement(float[] e, byte[] encoded) {
		double sum=0, abs=0; for(int i=0;i<encoded.length;i++) { sum+=e[i]*(encoded[i]!=0 ? -1.0 : 1.0); abs+=Math.abs(e[i]); }
		return abs>0 ? (float)(sum/abs) : 0;
	}
	static MibTry mibDecode(float[][][] llr, int pci, boolean ext, boolean mbms) {
		MibTry out=new MibTry(); int count=LteCellsPhy.pbchBits(ext), per=count/4, nf=llr.length;
		byte[] cs=LteCellsFec.gold(pci,count); int[] ports={1,2,4}; float[] e=new float[count];
		List<MibTry> got=new ArrayList<MibTry>(); List<int[]> used=new ArrayList<int[]>();
		for(int span=1;span<=4;span++) for(int f0=0;f0<nf;f0++) for(int j0=0;j0+span<=4;j0++) {
			if(f0+span>nf) continue;
			for(int pi=0;pi<3;pi++) {
				boolean have=true; for(int q=0;q<span;q++) if(llr[f0+q][pi].length<per) have=false; if(!have) continue;
				java.util.Arrays.fill(e,0);
				for(int q=0;q<span;q++) for(int i=0;i<per;i++) { int at=(j0+q)*per+i; e[at]=cs[at]!=0 ? -llr[f0+q][pi][i] : llr[f0+q][pi][i]; }
				byte[] b=LteCellsFec.viterbiTb(LteCellsFec.convRateRecover(e,40),40); int par=0;
				for(int i=24;i<40;i++) par=(par<<1)|b[i];
				if((LteCellsFec.crc(b,24,LteCellsFec.CRC16,16)^par)!=mibMask(ports[pi])) continue;
				byte[] enc=LteCellsFec.convRateMatch(LteCellsFec.convEncode(b),count); double sum=0,abs=0;
				for(int q=0;q<span;q++) for(int i=0;i<per;i++) { int k=(j0+q)*per+i; sum+=e[k]*(enc[k]!=0 ? -1.0 : 1.0); abs+=Math.abs(e[k]); }
				if(abs<=0 || sum/abs<0.2) continue;
				int v=0; for(int i=0;i<3;i++) v=(v<<1)|b[i]; if(v>5 && !mbms) continue;
				MibTry t=new MibTry(); t.ok=t.mib.ok=true; int s8=0;
				if(mbms) { int[] bw={3,5,6,15,25,50,75,100}; t.mib.mbmsBw=bw[v]; t.mib.nRb=6; for(int i=3;i<11;i++) s8=(s8<<1)|b[i]; }
				else { t.mib.nRb=LteCellsPhy.bwIndexToRb(v); t.mib.phichDur=b[3]; t.mib.phichRes=(b[4]<<1)|b[5];
					for(int i=6;i<14;i++) s8=(s8<<1)|b[i]; for(int i=14;i<24;i++) t.mib.mibTail=(t.mib.mibTail<<1)|b[i]; }
				t.mib.sfn=(s8*4+j0)&1023; t.mib.ports=ports[pi]; t.frame=f0;
				for(int k=0;k<got.size();k++) {
					MibTry old=got.get(k); int[] interval=used.get(k); boolean apart=f0>=interval[1] || f0+span<=interval[0];
					if(apart && old.mib.nRb==t.mib.nRb && old.mib.ports==t.mib.ports && old.mib.phichDur==t.mib.phichDur
							&& old.mib.phichRes==t.mib.phichRes && old.mib.mibTail==t.mib.mibTail
							&& ((old.mib.sfn-old.frame-(t.mib.sfn-t.frame))&1023)==0) return old;
				}
				got.add(t); used.add(new int[] {f0,f0+span});
			}
		}
		return out;
	}
	private static byte[] sfnDeltaWord(int delta, int count) {
		byte[] b=new byte[24]; for(int i=0;i<8;i++) b[6+i]=(byte)((delta >>> (7-i))&1);
		return LteCellsFec.convRateMatch(LteCellsFec.convEncode(LteCellsFec.appendCrc(b,LteCellsFec.CRC16,16,0)),count);
	}
	static MibTry mibCombine(float[][][] llr, int pci, boolean ext) {
		MibTry out=new MibTry(); int count=LteCellsPhy.pbchBits(ext), per=count/4, nf=llr.length;
		if(nf<2) return out;
		byte[] cs=LteCellsFec.gold(pci,count); byte[][] deltaWords=new byte[256][]; int[] ports={1,2,4}; float[] e=new float[count]; float bestAg=0;
		for(int a=0;a<4;a++) {
			int np=(nf-1+a)/4+1; List<int[]> keys=new ArrayList<int[]>(); List<List<Integer>> members=new ArrayList<List<Integer>>();
			for(int s0=0;s0<256;s0++) {
				int[] key=new int[np]; for(int p=0;p<np;p++) key[p]=((s0+p)&255)^s0;
				int i=0; while(i<keys.size() && !java.util.Arrays.equals(keys.get(i),key)) i++;
				if(i==keys.size()) { keys.add(key); members.add(new ArrayList<Integer>()); } members.get(i).add(s0);
			}
			for(int pi=0;pi<3;pi++) for(int gi=0;gi<keys.size();gi++) {
				java.util.Arrays.fill(e,0); int used=0;
				for(int f=0;f<nf;f++) {
					float[] l=llr[f][pi]; if(l.length<per) continue; used++;
					int seg=(f+a)%4, p=(f+a)/4, delta=keys.get(gi)[p];
					if(deltaWords[delta]==null) deltaWords[delta]=sfnDeltaWord(delta,count); byte[] d=deltaWords[delta];
					for(int i=0;i<per;i++) { int k=seg*per+i; e[k]+=(cs[k]^d[k])!=0 ? -l[i] : l[i]; }
				}
				if(used<2) continue;
				byte[] b=LteCellsFec.viterbiTb(LteCellsFec.convRateRecover(e,40),40); int par=0;
				for(int i=24;i<40;i++) par=(par<<1)|b[i];
				if((LteCellsFec.crc(b,24,LteCellsFec.CRC16,16)^par)!=mibMask(ports[pi])) continue;
				boolean spare=true; for(int i=20;i<24;i++) if(b[i]!=0) spare=false;
				int tail=0; for(int i=14;i<24;i++) tail=(tail<<1)|b[i]; if(((tail>>>5)&31)>18) spare=false; if(!spare) continue;
				int v=0; for(int i=0;i<3;i++) v=(v<<1)|b[i]; if(v>5) continue;
				int s8=0; for(int i=6;i<14;i++) s8=(s8<<1)|b[i]; if(!members.get(gi).contains(s8)) continue;
				float ag=agreement(e,LteCellsFec.convRateMatch(LteCellsFec.convEncode(b),count)); if(ag<0.05f || ag<=bestAg) continue;
				bestAg=ag; out.ok=out.mib.ok=true; out.mib.nRb=LteCellsPhy.bwIndexToRb(v); out.mib.phichDur=b[3];
				out.mib.phichRes=(b[4]<<1)|b[5]; out.mib.sfn=(s8*4+a)&1023; out.mib.ports=ports[pi]; out.mib.mibTail=tail; out.frame=0;
			}
		}
		return out;
	}
}
