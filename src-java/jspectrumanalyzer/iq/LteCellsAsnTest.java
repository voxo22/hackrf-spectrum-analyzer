// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.List;

public final class LteCellsAsnTest {
	private static final class Bits {
		final List<Byte> b=new ArrayList<Byte>();
		void u(int v,int n) { for(int i=n-1;i>=0;i--) b.add((byte)((v>>>i)&1)); }
		void pad() { while(b.size()%8!=0) b.add((byte)0); }
		void append(Bits other) { b.addAll(other.b); }
		byte[] array() { byte[] a=new byte[b.size()]; for(int i=0;i<a.length;i++) a[i]=b.get(i); return a; }
	}
	public static void main(String[] args) {
		Bits b=new Bits(); b.u(0,1); b.u(1,1); // BCCH SIB1
		b.u(1,1); b.u(0,1); b.u(0,1); // p-Max, no TDD or extension
		b.u(0,1); b.u(1,3); // no CSG ID, two PLMNs
		b.u(1,1); b.u(2,4); b.u(4,4); b.u(6,4); b.u(0,1); b.u(0,4); b.u(1,4); b.u(1,1);
		b.u(0,1); b.u(1,1); b.u(1,4); b.u(2,4); b.u(3,4); b.u(1,1); // inherited MCC, 123
		b.u(0x2f3a,16); b.u((123456<<8)|21,28); b.u(1,1); b.u(0,1); b.u(0,1);
		b.u(0,1); b.u(8,6); b.u(53,6); b.u(19,6); // q-RxLevMin -124, p-Max 23, band 20
		b.u(2,5); // three schedules
		b.u(1,3); b.u(0,5); // every 16 frames
		b.u(2,3); b.u(2,5); b.u(0,1); b.u(0,4); b.u(1,1); b.u(0,1); b.u(1,6); // SIB3, SIB13
		b.u(3,3); b.u(2,5); b.u(0,1); b.u(1,4); b.u(0,1); b.u(2,4); // SIB4, SIB5
		b.u(5,3); b.u(9,5); // 20 ms, value tag 9
		byte[] encoded=b.array(); LteCellsAsn.Sib1 s=LteCellsAsn.parseSib1(encoded);
		check(s!=null && s.plmns.size()==2 && s.plmns.get(0).text().equals("246-01") && s.plmns.get(1).text().equals("246-123"),"PLMN");
		check(s.tac==0x2f3a && s.cellId==((123456<<8)|21) && s.band==20 && s.pMax==23 && s.qRxLevMinDbm==-124,"SIB1 fields");
		check(s.sched.size()==3 && s.sched.get(1).sibs.get(1)==13 && s.sched.get(2).periodRf==64 && s.siWindowMs==20 && s.valueTag==9,"SIB1 schedule");
		check(LteCellsAsn.parseSib1(java.util.Arrays.copyOf(encoded,30))==null,"truncated SIB1");

		String reference="00000001100000010011000000000000000110001101000000000110110000010101011110000000001100000000010011100100000001000000000000001000001000011111010000001111110000111110101010101101001010000001100000001101011110111011000110000011100001000100100100000111010100110000111110000100001001100001000000110001111011001000001011000010000101000000000110000000111000000101000101001100000000000000000100011000100010000001011000011110";
		byte[] encodedSi=new byte[reference.length()]; for(int i=0;i<encodedSi.length;i++) encodedSi[i]=(byte)(reference.charAt(i)-'0');
		LteCellsAsn.Si si=LteCellsAsn.parseSi(encodedSi);
		check(si!=null && si.sib2!=null && si.sib3!=null && si.sib4!=null && si.sib5!=null,"SI types 2-5");
		check(si.sib2.acBarring && si.sib2.acEmergencyBarred && si.sib2.acDataBarred && !si.sib2.acSignallingBarred,"SIB2 barring");
		check(si.sib2.numRaPreambles==52 && si.sib2.refSignalPowerDbm==18 && si.sib2.pb==1 && si.sib2.ulEarfcn==24300 && si.sib2.ulBwRb==50 && si.sib2.timeAlignMs==-1 && si.sib2.rootSeqIndex==700 && si.sib2.n1PucchAn==2000 && si.sib2.t300==1000 && si.sib2.n310==10,"SIB2 fields");
		check(si.sib3.qHystDb==4 && si.sib3.priority==5 && si.sib3.sIntraSearch==62 && si.sib3.sNonIntraSearch==8 && si.sib3.tReselSec==2,"SIB3 fields");
		check(si.sib4.neigh.size()==2 && si.sib4.neigh.get(1).pci==400 && si.sib4.neigh.get(1).qOffsetDb==-4 && si.sib4.black.get(0)[1]==4,"SIB4 fields");
		check(si.sib5.freqs.size()==1 && si.sib5.freqs.get(0).earfcn==1300 && si.sib5.freqs.get(0).bwRb==75 && si.sib5.freqs.get(0).qOffsetFreqDb==2 && si.sib5.freqs.get(0).neigh.get(0).pci==88,"SIB5 fields");
		String warnings="0000001000011101001000010101000110010101110011011101000010000001100011011001010110110001101100010000000010001000000010010000001000000000100100011010001001010001000100000010001100000100000010000100000001101000001010000100100001100000000100000000000101101000010001000100100011000001000000100001000000011010000010100001001000011000000000000001000010000001000010111000000100100011010001010110011110001001101001000110000110000000";
		byte[] warningBits=new byte[warnings.length()]; for(int i=0;i<warningBits.length;i++) warningBits[i]=(byte)(warnings.charAt(i)-'0');
		si=LteCellsAsn.parseSi(warningBits);
		check(si!=null && "Test cell".equals(si.hnbName) && si.warnings.size()==3 && si.warnings.get(0).sib==10 && si.warnings.get(0).warningType==0x1234,"SIB9 and SIB10");
		check(si.warnings.get(1).sib==11 && si.warnings.get(1).segment==2 && si.warnings.get(2).sib==12 && si.warnings.get(2).messageId==0x1112 && si.warnings.get(2).data.length==3,"SIB11 and SIB12");
		check(si.sib16!=null && si.sib16.hasTime && si.sib16.timeUtc==0x123456789L && si.sib16.dst==2 && si.sib16.leapSeconds==18 && si.sib16.localOffsetQh==4,"SIB16 time");
		Bits seven=new Bits(); seven.u(0,4); seven.u(0,5); seven.u(0,1); seven.u(5,4);
		seven.u(0,1); seven.u(1,1); seven.u(1,1); seven.u(2,3); seven.u(1,2); seven.u(3,2); seven.u(2,4);
		seven.u(0,1); seven.u(975,10); seven.u(0,1); seven.u(1,2); seven.u(1,3); seven.u(3,5); seven.u(1,1); seven.u(0,1); seven.u(5,3); seven.u(0xa5,8); seven.u(20,6); seven.u(10,5); seven.u(3,5);
		seven.u(0,1); seven.u(512,10); seven.u(1,1); seven.u(2,2); seven.u(0,4); seven.u(0xa1,8); seven.u(0,1); seven.u(1,1); seven.u(255,8); seven.u(0,6); seven.u(30,6); seven.u(0,5); seven.u(31,5);
		seven.u(0,1); seven.u(1000,10); seven.u(0,1); seven.u(0,2); seven.u(2,5); seven.u(7,10); seven.u(9,10); seven.u(0,1); seven.u(0,1); seven.u(1,8); seven.u(45,6); seven.u(0,5); seven.u(0,5);
		si=LteCellsAsn.parseSi(seven.array()); check(si.sib7!=null && si.sib7.tReselGeran==2 && si.sib7.groups.size()==3,"SIB7");
		check(si.sib7.groups.get(0).arfcns.equals(java.util.Arrays.asList(975,977,979,981)) && si.sib7.groups.get(0).qRxLevMinDbm==-75,"SIB7 spacing");
		check(si.sib7.groups.get(1).arfcns.equals(java.util.Arrays.asList(512,513,515,520)) && si.sib7.groups.get(2).arfcns.equals(java.util.Arrays.asList(1000,7,9)),"SIB7 bitmap and list");
		Bits six=new Bits(); six.u(0,4); six.u(0,5); six.u(0,1); six.u(4,4);
		six.u(0,1); six.u(1,1); six.u(1,1); six.u(1,1); six.u(0,4);
		six.u(0,1); six.u(1,1); six.u(10562,14); six.u(3,3); six.u(10,5); six.u(4,5); six.u(10,6); six.u(74,7); six.u(12,5);
		six.u(0,4); six.u(0,1); six.u(0,1); six.u(10000,14); six.u(6,5); six.u(5,5); six.u(10,6); six.u(50,7);
		six.u(3,3); six.u(1,2); six.u(3,2);
		si=LteCellsAsn.parseSi(six.array()); check(si.sib6!=null && si.sib6.fdd.size()==1 && si.sib6.fdd.get(0).carrierFreq==10562 && si.sib6.fdd.get(0).qRxLevMinDbm==-99 && si.sib6.tdd==1 && si.sib6.tReselUtraSec==3,"SIB6");
		Bits fourteen=new Bits(); fourteen.u(1,1); fourteen.u(1,1); fourteen.u(0,1); fourteen.u(0,1); fourteen.u(1,2); fourteen.u(0x205,10);
		fourteen.u(0,1); fourteen.u(0,6); fourteen.u(1,1); fourteen.u(1,8); fourteen.u(6,3); fourteen.u(0,5); fourteen.pad();
		si=LteCellsAsn.parseSi(wrap(2,fourteen)); check(si.sib14!=null && si.sib14.hasCommon && si.sib14.common.category==1 && si.sib14.common.barring==0x205 && si.sib14.perRsrp==2,"SIB14");
		Bits thirteen=new Bits(); thirteen.u(1,1); thirteen.u(0,1); thirteen.u(1,3);
		thirteen.u(0,1); thirteen.u(7,8); thirteen.u(1,1); thirteen.u(3,3); thirteen.u(2,2); thirteen.u(5,4); thirteen.u(1,1); thirteen.u(42,6); thirteen.u(2,2);
		thirteen.u(0,1); thirteen.u(200,8); thirteen.u(0,1); thirteen.u(0,3); thirteen.u(0,2); thirteen.u(0,4); thirteen.u(0,1); thirteen.u(1,6); thirteen.u(3,2);
		thirteen.u(1,1); thirteen.u(9,4); thirteen.u(5,3); thirteen.u(0,1); thirteen.u(0,6); thirteen.u(0,1); thirteen.pad();
		si=LteCellsAsn.parseSi(wrap(1,thirteen)); check(si.sib13!=null && si.sib13.areas.size()==2 && si.sib13.areas.get(0).areaId==7 && si.sib13.areas.get(0).mcchRepetitionRf==128 && si.sib13.areas.get(1).signallingMcs==19 && si.sib13.notificationSfIndex==6,"SIB13");
		System.out.println("LTE Cells ASN tests passed");
	}
	private static byte[] wrap(int index,Bits inner) { inner.pad(); Bits w=new Bits(); w.u(0,4); w.u(0,5); w.u(1,1); w.u(0,1); w.u(index,6); w.u(inner.b.size()/8,8); w.append(inner); w.pad(); return w.array(); }
	private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
}
