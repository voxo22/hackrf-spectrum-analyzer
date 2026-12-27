// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class LteCellsAsn {
	static final class Plmn {
		int mcc,mnc,mncDigits=2; boolean reserved;
		String text() { return String.format(Locale.ROOT,mncDigits==3 ? "%03d-%03d" : "%03d-%02d",mcc,mnc); }
	}
	static final class Schedule { int periodRf; final List<Integer> sibs=new ArrayList<Integer>(); }
	static final class Sib1 {
		final List<Plmn> plmns=new ArrayList<Plmn>(); final List<Schedule> sched=new ArrayList<Schedule>();
		final List<Integer> multiBands=new ArrayList<Integer>();
		int tac,cellId,qRxLevMinDbm,qRxLevMinOffset,pMax=-99,band,sfAssign,specialSf,siWindowMs,valueTag;
		boolean barred,intraFreqReselAllowed,csgIndication,tdd,imsEmergency;
	}
	static final class Sib2 {
		boolean acBarring,acEmergencyBarred,acSignallingBarred,acDataBarred,highSpeed,enable64qam,extended;
		int acSigFactor=-1,acSigTime=-1,acDataFactor=-1,acDataTime=-1,numRaPreambles,preambleTransMax,raRespWindow;
		int modPeriodCoeff,pagingCycleRf,rootSeqIndex,prachConfigIndex,prachFreqOffset,refSignalPowerDbm,pb,n1PucchAn;
		int p0NominalPusch,alpha,p0NominalPucch,t300,t301,t310,n310,t311,n311,ulEarfcn=-1,ulBwRb,addSpectrumEmission,mbsfnConfigs,timeAlignMs;
	}
	static final class Sib3 { int qHystDb,sNonIntraSearch=-1,threshServingLow,priority,qRxLevMinDbm,sIntraSearch=-1,tReselSec; }
	static final class Neighbour { int pci,qOffsetDb; }
	static final class Sib4 { final List<Neighbour> neigh=new ArrayList<Neighbour>(); final List<int[]> black=new ArrayList<int[]>(); }
	static final class Sib5Freq { int earfcn,qRxLevMinDbm,threshHigh,threshLow,bwRb,priority=-1,qOffsetFreqDb; final List<Neighbour> neigh=new ArrayList<Neighbour>(); }
	static final class Sib5 { final List<Sib5Freq> freqs=new ArrayList<Sib5Freq>(); }
	static final class UtraFdd { int carrierFreq,priority=-1,threshHigh,threshLow,qRxLevMinDbm,pMaxUtra,qQualMin; }
	static final class Sib6 { final List<UtraFdd> fdd=new ArrayList<UtraFdd>(); int tdd,tReselUtraSec=-1,sfMedium=-1,sfHigh=-1; }
	static final class GeranGroup { int startArfcn,band,priority=-1,qRxLevMinDbm; final List<Integer> arfcns=new ArrayList<Integer>(); }
	static final class Sib7 { int tReselGeran; final List<GeranGroup> groups=new ArrayList<GeranGroup>(); }
	static final class Warning { int sib,messageId,serial,warningType,segment,dcs=-1; boolean last; byte[] data=new byte[0]; }
	static final class Area { int areaId,nonMbsfnSymbols,notificationIndicator,mcchRepetitionRf,mcchOffset,mcchModificationRf,sfAllocInfo,signallingMcs; }
	static final class Sib13 { final List<Area> areas=new ArrayList<Area>(); int notificationRepetition,notificationOffset,notificationSfIndex; }
	static final class Eab { int category,barring; }
	static final class Sib14 { boolean hasCommon,hasPerPlmn; Eab common; final List<Eab> perPlmn=new ArrayList<Eab>(); int perRsrp=-1; }
	static final class Sib16 { boolean hasTime; long timeUtc; int dst=-1,leapSeconds=-128,localOffsetQh=-64; }
	static final class Si {
		final List<Integer> sibsSeen=new ArrayList<Integer>(); final List<Warning> warnings=new ArrayList<Warning>();
		Sib2 sib2; Sib3 sib3; Sib4 sib4; Sib5 sib5; Sib6 sib6; Sib7 sib7; String hnbName; Sib13 sib13; Sib14 sib14; Sib16 sib16;
	}
	private static final int[] PERIOD={8,16,32,64,128,256,512}, WINDOW={1,2,5,10,15,20,40};
	private static final int[] PREAMBLES={4,8,12,16,20,24,28,32,36,40,44,48,52,56,60,64}, TRANS_MAX={3,4,5,6,7,8,10,20,50,100,200}, RA_WIN={2,3,4,5,6,7,8,10};
	private static final int[] MOD_COEFF={2,4,8,16}, PAG_CYCLE={32,64,128,256}, T300={100,200,300,400,600,1000,1500,2000}, T310={0,50,100,200,500,1000,2000};
	private static final int[] N310={1,2,3,4,6,8,10,20}, T311={1000,3000,5000,10000,15000,20000,30000}, N311={1,2,3,4,5,6,8,10};
	private static final int[] TA={500,750,1280,1920,2560,5120,10240,-1}, RB={6,15,25,50,75,100}, QHYST={0,1,2,3,4,5,6,8,10,12,14,16,18,20,22,24};
	private static final int[] QOFF={-24,-22,-20,-18,-16,-14,-12,-10,-8,-6,-5,-4,-3,-2,-1,0,1,2,3,4,5,6,8,10,12,14,16,18,20,22,24};
	private LteCellsAsn() { }
	private static int bitsFor(long n) { int b=0; while((1L<<b)<n) b++; return b; }
	private static final class Reader {
		final byte[] bits; int pos; boolean error;
		Reader(byte[] bits) { this.bits=bits; }
		int u(int n) { int v=0; for(int i=0;i<n;i++) { if(pos>=bits.length) { error=true; v<<=1; } else v=(v<<1)|bits[pos++]; } return v; }
		boolean bit() { return u(1)!=0; }
		int range(int lo,int hi) { return lo+u(bitsFor((long)hi-lo+1)); }
		int enumeration(int[] table) { int i=range(0,table.length-1); if(i>=table.length) { error=true; return 0; } return table[i]; }
		void skip(int n) { if(n<0 || n>bits.length-pos) { pos=bits.length; error=true; } else pos+=n; }
		void extensions(boolean e) {
			if(!e) return; if(bit()) { error=true; return; }
			int n=u(6)+1; boolean[] present=new boolean[n]; for(int i=0;i<n;i++) present[i]=bit();
			for(boolean p:present) if(p) { int len=u(8); if((len&0x80)!=0) { if((len&0x40)!=0) { error=true; return; } len=((len&0x3f)<<8)|u(8); } skip(len*8); }
		}
	}
	static Sib1 parseSib1(byte[] bits) {
		Reader r=new Reader(bits); if(r.bit() || !r.bit()) return null;
		Sib1 s=new Sib1(); boolean hasPmax=r.bit(),hasTdd=r.bit(),hasNce=r.bit(),hasCsgId=r.bit();
		int count=r.range(1,6), previousMcc=0;
		for(int i=0;i<count && !r.error;i++) {
			Plmn p=new Plmn(); if(r.bit()) p.mcc=r.range(0,9)*100+r.range(0,9)*10+r.range(0,9); else p.mcc=previousMcc;
			p.mncDigits=r.bit() ? 3 : 2;
			if(p.mncDigits==3) p.mnc=r.range(0,9)*100+r.range(0,9)*10+r.range(0,9);
			else p.mnc=r.range(0,9)*10+r.range(0,9);
			p.reserved=r.range(0,1)==0; s.plmns.add(p); previousMcc=p.mcc;
		}
		s.tac=r.u(16); s.cellId=r.u(28); s.barred=r.range(0,1)==0; s.intraFreqReselAllowed=r.range(0,1)==0;
		s.csgIndication=r.bit(); if(hasCsgId) r.u(27);
		boolean hasOff=r.bit(); s.qRxLevMinDbm=r.range(-70,-22)*2; if(hasOff) s.qRxLevMinOffset=r.range(1,8);
		if(hasPmax) s.pMax=r.range(-30,33); s.band=r.range(1,64);
		int n=r.range(1,32);
		for(int i=0;i<n && !r.error;i++) {
			Schedule e=new Schedule(); e.periodRf=r.enumeration(PERIOD); int m=r.range(0,31);
			for(int j=0;j<m && !r.error;j++) {
				boolean ex=r.bit(); if(ex) { if(r.bit()) { r.error=true; break; } e.sibs.add(r.range(0,63)+12); }
				else e.sibs.add(r.range(0,15)+3);
			}
			s.sched.add(e);
		}
		s.tdd=hasTdd; if(hasTdd) { s.sfAssign=r.range(0,6); s.specialSf=r.range(0,8); }
		s.siWindowMs=r.enumeration(WINDOW); s.valueTag=r.range(0,31); if(hasNce) sib1Ext(r,s);
		return !r.error && !s.plmns.isEmpty() ? s : null;
	}
	private static void sib1Ext(Reader r,Sib1 s) {
		boolean hasLate=r.bit(), hasV920=r.bit();
		if(hasLate) {
			int len=r.u(8);
			if((len&0x80)!=0) { if((len&0x40)!=0) { r.error=true; return; } len=((len&0x3f)<<8)|r.u(8); }
			byte[] inner=new byte[len*8]; for(int i=0;i<inner.length && !r.error;i++) inner[i]=(byte)(r.bit() ? 1 : 0);
			if(r.error) return; Reader ir=new Reader(inner); sib1V8h0(ir,s);
		}
		if(hasV920 && !r.error) { boolean hasIms=r.bit(); r.bit(); r.bit(); if(hasIms) r.range(0,0); if(!r.error) s.imsEmergency=hasIms; }
	}
	private static void sib1V8h0(Reader r,Sib1 s) {
		List<Integer> root=new ArrayList<Integer>(), hi=new ArrayList<Integer>(); boolean hasList=r.bit(),hasV9e0=r.bit();
		if(hasList) { int n=r.range(1,8); for(int i=0;i<n;i++) { root.add(r.range(1,64)); hi.add(0); } }
		if(hasV9e0 && !r.error) {
			boolean hasFbi=r.bit(),hasMl=r.bit(); r.bit();
			if(hasFbi) { int fbi=r.range(65,256); if(!r.error) s.band=fbi; }
			if(hasMl) { int n=r.range(1,8); hi.clear(); for(int i=0;i<n;i++) hi.add(r.bit() ? r.range(65,256) : 0); }
		}
		if(!r.error) { s.multiBands.clear(); for(int i=0;i<root.size();i++) s.multiBands.add(i<hi.size() && hi.get(i)>0 ? hi.get(i) : root.get(i)); }
	}
	static Si parseSi(byte[] bits) {
		Reader r=new Reader(bits); if(r.bit() || r.bit() || r.bit()) return null; r.bit();
		int count=r.range(1,32); Si out=new Si();
		for(int k=0;k<count && !r.error;k++) {
			if(r.bit()) {
				if(r.bit()) { r.error=true; break; }
				int idx=r.u(6), len=r.u(8); if((len&0x80)!=0) { if((len&0x40)!=0) { r.error=true; break; } len=((len&0x3f)<<8)|r.u(8); }
				int[] ext={12,13,14,15,16,17,18,19,20,21,24,25,26}; int type=idx<ext.length ? ext[idx] : 99; out.sibsSeen.add(type);
				int start=r.pos; Reader in=new Reader(bits); in.pos=start;
				if(type==12) { Warning w=warning(in,12); if(!in.error && in.pos<=start+len*8) out.warnings.add(w); }
				else if(type==13) { Sib13 s=sib13(in); if(!in.error && in.pos<=start+len*8) out.sib13=s; }
				else if(type==14) { Sib14 s=sib14(in); if(!in.error && in.pos<=start+len*8) out.sib14=s; }
				else if(type==16) { Sib16 s=sib16(in); if(!in.error && in.pos<=start+len*8) out.sib16=s; }
				r.skip(len*8); continue;
			}
			int type=r.u(4)+2; out.sibsSeen.add(type);
			if(type==2) { Sib2 s=sib2(r); if(!r.error) out.sib2=s; }
			else if(type==3) { Sib3 s=sib3(r); if(!r.error) out.sib3=s; }
			else if(type==4) { Sib4 s=sib4(r); if(!r.error) out.sib4=s; }
			else if(type==5) { Sib5 s=sib5(r); if(!r.error) out.sib5=s; }
			else if(type==6) { Sib6 s=sib6(r); if(!r.error) out.sib6=s; }
			else if(type==7) { Sib7 s=sib7(r); if(!r.error) out.sib7=s; }
			else if(type==9) { String s=sib9(r); if(!r.error) out.hnbName=s; }
			else if(type==10 || type==11) { Warning w=warning(r,type); if(!r.error) out.warnings.add(w); }
			else break;
		}
		return out.sibsSeen.isEmpty() ? null : out;
	}
	private static Sib2 sib2(Reader r) {
		Sib2 s=new Sib2(); boolean e=r.bit(),hasAc=r.bit(),hasMbsfn=r.bit();
		if(hasAc) {
			boolean hs=r.bit(),hd=r.bit(); s.acEmergencyBarred=r.bit();
			if(hs) { s.acSigFactor=r.range(0,15); s.acSigTime=r.range(0,7); s.acSignallingBarred=s.acSigFactor<15; r.u(5); }
			if(hd) { s.acDataFactor=r.range(0,15); s.acDataTime=r.range(0,7); s.acDataBarred=s.acDataFactor<15; r.u(5); }
			s.acBarring=true;
		}
		boolean eR=r.bit(),eRach=r.bit(),hasGA=r.bit(); s.numRaPreambles=r.enumeration(PREAMBLES);
		if(hasGA) { boolean eg=r.bit(); r.range(0,14); r.range(0,3); r.range(0,7); r.extensions(eg); }
		r.range(0,3); r.range(0,15); s.preambleTransMax=r.enumeration(TRANS_MAX); s.raRespWindow=r.enumeration(RA_WIN);
		r.range(0,7); r.range(1,8); r.extensions(eRach);
		s.modPeriodCoeff=r.enumeration(MOD_COEFF); s.pagingCycleRf=r.enumeration(PAG_CYCLE); r.range(0,7);
		s.rootSeqIndex=r.range(0,837); s.prachConfigIndex=r.range(0,63); s.highSpeed=r.bit(); r.range(0,15); s.prachFreqOffset=r.range(0,94);
		s.refSignalPowerDbm=r.range(-60,50); s.pb=r.range(0,3);
		r.range(1,4); r.range(0,1); r.range(0,98); s.enable64qam=r.bit(); r.bit(); r.range(0,29); r.bit(); r.range(0,7);
		r.range(0,2); r.range(0,98); r.range(0,7); s.n1PucchAn=r.range(0,2047);
		if(r.range(0,1)==1) { r.bit(); r.range(0,7); r.range(0,15); r.bit(); }
		s.p0NominalPusch=r.range(-126,24); s.alpha=r.range(0,7); s.p0NominalPucch=r.range(-127,-96);
		r.range(0,2); r.range(0,2); r.range(0,3); r.range(0,2); r.range(0,2); r.range(-1,6); r.range(0,1); r.extensions(eR);
		boolean eT=r.bit(); s.t300=r.enumeration(T300); s.t301=r.enumeration(T300); s.t310=r.enumeration(T310);
		s.n310=r.enumeration(N310); s.t311=r.enumeration(T311); s.n311=r.enumeration(N311); r.extensions(eT);
		boolean hasUl=r.bit(),hasBw=r.bit(); if(hasUl) s.ulEarfcn=r.u(16); if(hasBw) s.ulBwRb=r.enumeration(RB);
		s.addSpectrumEmission=r.range(1,32);
		if(hasMbsfn) { s.mbsfnConfigs=r.range(1,8); for(int k=0;k<s.mbsfnConfigs;k++) { r.range(0,5); r.range(0,7); int ch=r.range(0,1); r.u(ch!=0 ? 24 : 6); } }
		s.timeAlignMs=r.enumeration(TA); s.extended=e; r.extensions(e); return s;
	}
	private static Sib3 sib3(Reader r) {
		Sib3 s=new Sib3(); boolean e=r.bit(),hasSpeed=r.bit(); s.qHystDb=r.enumeration(QHYST);
		if(hasSpeed) { r.range(0,7); r.range(0,7); r.range(1,16); r.range(1,16); r.range(0,3); r.range(0,3); }
		if(r.bit()) s.sNonIntraSearch=2*r.range(0,31); s.threshServingLow=2*r.range(0,31); s.priority=r.range(0,7);
		boolean pmax=r.bit(),intra=r.bit(),mbw=r.bit(),sf=r.bit(); s.qRxLevMinDbm=2*r.range(-70,-22);
		if(pmax) r.range(-30,33); if(intra) s.sIntraSearch=2*r.range(0,31); if(mbw) r.range(0,5);
		r.bit(); r.u(2); s.tReselSec=r.range(0,7); if(sf) { r.range(0,3); r.range(0,3); } r.extensions(e); return s;
	}
	private static int[] physRange(Reader r) {
		int[] sizes={4,8,12,16,24,32,48,64,84,96,128,168,252,504,0,0}; boolean has=r.bit(); int start=r.range(0,503); return new int[] {start,has ? r.enumeration(sizes) : 1};
	}
	private static int qOffset(Reader r) { int i=r.range(0,30); return i<31 ? QOFF[i] : 0; }
	private static Sib4 sib4(Reader r) {
		Sib4 s=new Sib4(); boolean e=r.bit(),hn=r.bit(),hb=r.bit(),hc=r.bit();
		if(hn) { int n=r.range(1,16); for(int i=0;i<n;i++) { boolean ex=r.bit(); Neighbour v=new Neighbour(); v.pci=r.range(0,503); v.qOffsetDb=qOffset(r); r.extensions(ex); s.neigh.add(v); } }
		if(hb) { int n=r.range(1,16); for(int i=0;i<n;i++) s.black.add(physRange(r)); } if(hc) physRange(r); r.extensions(e); return s;
	}
	private static Sib5 sib5(Reader r) {
		Sib5 s=new Sib5(); boolean e=r.bit(); int n=r.range(1,8);
		for(int i=0;i<n && !r.error;i++) {
			Sib5Freq f=new Sib5Freq(); boolean ex=r.bit(),pmax=r.bit(),sf=r.bit(),prio=r.bit(),qo=r.bit(),hn=r.bit(),hb=r.bit();
			f.earfcn=r.u(16); f.qRxLevMinDbm=2*r.range(-70,-22); if(pmax) r.range(-30,33); r.range(0,7); if(sf) { r.range(0,3); r.range(0,3); }
			f.threshHigh=2*r.range(0,31); f.threshLow=2*r.range(0,31); f.bwRb=r.enumeration(RB); r.bit(); if(prio) f.priority=r.range(0,7);
			r.u(2); if(qo) f.qOffsetFreqDb=qOffset(r);
			if(hn) { int m=r.range(1,16); for(int j=0;j<m;j++) { Neighbour v=new Neighbour(); v.pci=r.range(0,503); v.qOffsetDb=qOffset(r); f.neigh.add(v); } }
			if(hb) { int m=r.range(1,16); for(int j=0;j<m;j++) physRange(r); } r.extensions(ex); s.freqs.add(f);
		}
		r.extensions(e); return s;
	}
	private static Sib6 sib6(Reader r) {
		Sib6 s=new Sib6(); boolean e=r.bit(),fdd=r.bit(),tdd=r.bit(),sf=r.bit();
		if(fdd) { int n=r.range(1,16); for(int i=0;i<n;i++) {
			boolean ex=r.bit(),prio=r.bit(); UtraFdd f=new UtraFdd(); f.carrierFreq=r.range(0,16383); if(prio) f.priority=r.range(0,7);
			f.threshHigh=r.range(0,31); f.threshLow=r.range(0,31); f.qRxLevMinDbm=2*r.range(-60,-13)+1; f.pMaxUtra=r.range(-50,33); f.qQualMin=r.range(-24,0); r.extensions(ex); s.fdd.add(f);
		} }
		if(tdd) { s.tdd=r.range(1,16); for(int i=0;i<s.tdd && !r.error;i++) {
			boolean ex=r.bit(),prio=r.bit(); r.range(0,16383); if(prio) r.range(0,7); r.range(0,31); r.range(0,31); r.range(-60,-13); r.range(-50,33); r.extensions(ex);
		} }
		s.tReselUtraSec=r.range(0,7); if(sf) { s.sfMedium=r.range(0,3); s.sfHigh=r.range(0,3); } r.extensions(e); return s;
	}
	private static Sib7 sib7(Reader r) {
		Sib7 s=new Sib7(); boolean e=r.bit(),sf=r.bit(),list=r.bit(); s.tReselGeran=r.range(0,7); if(sf) { r.u(2); r.u(2); }
		if(list) { int n=r.range(1,16); for(int i=0;i<n && !r.error;i++) {
			GeranGroup g=new GeranGroup(); boolean ext=r.bit(); g.startArfcn=r.u(10); g.band=r.u(1); g.arfcns.add(g.startArfcn); int alt=r.u(2);
			if(alt==0) { int m=r.range(0,31); for(int j=0;j<m && !r.error;j++) g.arfcns.add(r.u(10)); }
			else if(alt==1) { int d=r.range(1,8),m=r.range(0,31); for(int j=1;j<=m;j++) g.arfcns.add((g.startArfcn+j*d)%1024); }
			else if(alt==2) { int oct=r.range(1,16); for(int j=0;j<oct && !r.error;j++) { int value=r.u(8);
				for(int b=7;b>=0;b--) if(((value>>>b)&1)!=0) g.arfcns.add((g.startArfcn+j*8+(7-b)+1)%1024); } }
			else r.error=true;
			boolean prio=r.bit(),pmax=r.bit(); if(prio) g.priority=r.u(3); r.u(8); g.qRxLevMinDbm=r.u(6)*2-115;
			if(pmax) r.u(6); r.u(5); r.u(5); r.extensions(ext); s.groups.add(g);
		} }
		r.extensions(e); return s;
	}
	private static int octetLen(Reader r) { int len=r.u(8); if((len&0x80)!=0) { if((len&0x40)!=0) { r.error=true; return 0; } len=((len&0x3f)<<8)|r.u(8); } return len; }
	private static String sib9(Reader r) {
		boolean e=r.bit(); StringBuilder name=new StringBuilder(); if(r.bit()) { int n=r.range(1,48); for(int i=0;i<n && !r.error;i++) name.append((char)r.u(8)); } r.extensions(e); return name.toString();
	}
	private static Warning warning(Reader r,int sib) {
		Warning w=new Warning(); w.sib=sib; boolean e=r.bit();
		if(sib==10) { boolean dummy=r.bit(); w.messageId=r.u(16); w.serial=r.u(16); w.warningType=r.u(16); w.last=true; if(dummy) r.skip(400); r.extensions(e); return w; }
		boolean dcs=r.bit(),late=sib==12 && r.bit(); w.messageId=r.u(16); w.serial=r.u(16); w.last=r.bit(); w.segment=r.u(6);
		int n=octetLen(r); byte[] data=new byte[n]; for(int i=0;i<n && !r.error;i++) data[i]=(byte)r.u(8); w.data=data;
		if(dcs) w.dcs=r.u(8); if(late) r.skip(octetLen(r)*8); r.extensions(e); return w;
	}
	private static Sib13 sib13(Reader r) {
		Sib13 s=new Sib13(); boolean ext=r.bit(),late=r.bit(); int n=r.range(1,8); int[] sig={2,7,13,19};
		for(int i=0;i<n && !r.error;i++) { Area a=new Area(); boolean ae=r.bit(); a.areaId=r.range(0,255); a.nonMbsfnSymbols=r.bit() ? 2 : 1;
			a.notificationIndicator=r.range(0,7); a.mcchRepetitionRf=32<<r.range(0,3); a.mcchOffset=r.range(0,10);
			a.mcchModificationRf=512<<r.range(0,1); a.sfAllocInfo=r.u(6); a.signallingMcs=sig[r.range(0,3)]; r.extensions(ae); s.areas.add(a); }
		s.notificationRepetition=r.bit() ? 4 : 2; s.notificationOffset=r.range(0,10); s.notificationSfIndex=r.range(1,6);
		if(late) r.skip(octetLen(r)*8); r.extensions(ext); return s;
	}
	private static Sib16 sib16(Reader r) {
		Sib16 s=new Sib16(); boolean ext=r.bit(),time=r.bit(),late=r.bit();
		if(time) { boolean dst=r.bit(),leap=r.bit(),off=r.bit(); s.hasTime=true; s.timeUtc=((long)r.u(7)<<32)|(r.u(32)&0xffffffffL);
			if(dst) s.dst=r.u(2); if(leap) s.leapSeconds=r.range(-127,128); if(off) s.localOffsetQh=r.range(-63,64); }
		if(late) r.skip(octetLen(r)*8); r.extensions(ext); return s;
	}
	private static Eab eab(Reader r) { Eab e=new Eab(); e.category=r.range(0,2); e.barring=r.u(10); return e; }
	private static Sib14 sib14(Reader r) {
		Sib14 s=new Sib14(); boolean ext=r.bit(),param=r.bit(),late=r.bit();
		if(param) { if(!r.bit()) { s.hasCommon=true; s.common=eab(r); }
			else { s.hasPerPlmn=true; int n=r.range(1,6); for(int i=0;i<n && !r.error;i++) s.perPlmn.add(r.bit() ? eab(r) : null); } }
		if(late) r.skip(octetLen(r)*8);
		if(ext) { if(r.bit()) r.error=true; int n=r.u(6)+1; boolean[] present=new boolean[n]; for(int i=0;i<n;i++) present[i]=r.bit();
			for(int i=0;i<n && !r.error;i++) if(present[i]) { int len=octetLen(r),start=r.pos; if(i==0 && len>0 && r.bit()) s.perRsrp=r.u(2); int used=r.pos-start; if(used<len*8) r.skip(len*8-used); } }
		return s;
	}
}
