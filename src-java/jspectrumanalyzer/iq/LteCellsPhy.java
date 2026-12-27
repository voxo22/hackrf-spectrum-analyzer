// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class LteCellsPhy {
	static final byte[][] CFI_CODE = {
		{0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1},
		{1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0},
		{1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1,0,1,1}
	};
	private static final int[][] TBS = {
		{16, 32, 56, 88, 120, 152, 176, 208, 224, 256},
		{24, 56, 88, 144, 176, 208, 224, 256, 328, 344},
		{32, 72, 144, 176, 208, 256, 296, 328, 376, 424},
		{40, 104, 176, 208, 256, 328, 392, 440, 504, 568},
		{56, 120, 208, 256, 328, 408, 488, 552, 632, 696},
		{72, 144, 224, 328, 424, 504, 600, 680, 776, 872},
		{88, 176, 256, 392, 504, 600, 712, 808, 936, 1032},
		{104, 224, 328, 472, 584, 712, 840, 968, 1096, 1224},
		{120, 256, 392, 536, 680, 808, 968, 1096, 1256, 1384},
		{136, 296, 456, 616, 776, 936, 1096, 1256, 1416, 1544},
		{144, 328, 504, 680, 872, 1032, 1224, 1384, 1544, 1736},
		{176, 376, 584, 776, 1000, 1192, 1384, 1608, 1800, 2024},
		{208, 440, 680, 904, 1128, 1352, 1608, 1800, 2024, 2280},
		{224, 488, 744, 1000, 1256, 1544, 1800, 2024, 2280, 2536},
		{256, 552, 840, 1128, 1416, 1736, 1992, 2280, 2600, 2856},
		{280, 600, 904, 1224, 1544, 1800, 2152, 2472, 2728, 3112},
		{328, 632, 968, 1288, 1608, 1928, 2280, 2600, 2984, 3240},
		{336, 696, 1064, 1416, 1800, 2152, 2536, 2856, 3240, 3624},
		{376, 776, 1160, 1544, 1992, 2344, 2792, 3112, 3624, 4008},
		{408, 840, 1288, 1736, 2152, 2600, 2984, 3496, 3880, 4264},
		{440, 904, 1384, 1864, 2344, 2792, 3240, 3752, 4136, 4584},
		{488, 1000, 1480, 1992, 2472, 2984, 3496, 4008, 4584, 4968},
		{520, 1064, 1608, 2152, 2664, 3240, 3752, 4264, 4776, 5352},
		{552, 1128, 1736, 2280, 2856, 3496, 4008, 4584, 5160, 5736},
		{584, 1192, 1800, 2408, 2984, 3624, 4264, 4968, 5544, 5992},
		{616, 1256, 1864, 2536, 3112, 3752, 4392, 5160, 5736, 6200},
		{712, 1480, 2216, 2984, 3752, 4392, 5160, 5992, 6712, 7480},
	};
	static final int MAX_RB = 110;
	static final class Cell {
		int pci, nRb = 6, ports = 1, phichDur, phichRes, mibTail;
		boolean extCp, tdd;
	}
	static final class Reg {
		int l, k0;
		final int[] k = new int[4];
	}
	static final class Control {
		int cfi, nCce;
		final List<Reg> pcfich = new ArrayList<Reg>(), phich = new ArrayList<Reg>();
		Reg[] pdcchQuad;
	}
	static final class Dci {
		int format, gap, rbStart, lCrb, mcs, rv, nPrb1A = 2, tbs;
		boolean distributed;
	}
	private LteCellsPhy() { }
	static int nfft(int rb) { return rb <= 6 ? 128 : rb <= 15 ? 256 : rb <= 25 ? 512 : rb <= 50 ? 1024 : 2048; }
	static int symbolsPerSlot(boolean ext) { return ext ? 6 : 7; }
	static int cpLen(int symbol, boolean ext, int fft) { return ext ? fft/4 : symbol%7 == 0 ? 160*fft/2048 : 144*fft/2048; }
	static int symStart(int symbol, boolean ext, int fft) {
		int ns = symbolsPerSlot(ext), slot = symbol/ns, l = symbol%ns, p = slot*(15*fft/2);
		for (int i = 0; i < l; i++) p += cpLen(i, ext, fft) + fft;
		return p;
	}
	static int bin(int k, int rb, int fft) { int half = 6*rb; return k < half ? fft-half+k : k-half+1; }
	static int bwIndexToRb(int i) { int[] t = {6,15,25,50,75,100}; return i >= 0 && i < 6 ? t[i] : 0; }
	static int rbToBwIndex(int n) { for (int i = 0; i < 6; i++) if (bwIndexToRb(i) == n) return i; return -1; }
	// Complex values use interleaved I/Q floats.
	static float[] pss(int nid2) {
		int[] roots = {25,29,34}; float[] d = new float[124];
		for (int n = 0; n < 62; n++) {
			double a = n < 31 ? -Math.PI*roots[nid2]*n*(n+1)/63.0 : -Math.PI*roots[nid2]*(n+1)*(n+2)/63.0;
			d[2*n] = (float)Math.cos(a); d[2*n+1] = (float)Math.sin(a);
		}
		return d;
	}
	private static int[] mseq(int t0, int t1, int t2, int t3) {
		int[] x = new int[36], out = new int[31]; x[4] = 1;
		for (int i = 0; i+5 < 31; i++) {
			int v = 0; if (t0 >= 0) v ^= x[i+t0]; if (t1 >= 0) v ^= x[i+t1];
			if (t2 >= 0) v ^= x[i+t2]; if (t3 >= 0) v ^= x[i+t3]; x[i+5] = v;
		}
		for (int i = 0; i < 31; i++) out[i] = 1-2*x[i]; return out;
	}
	static float[] sss(int nid1, int nid2, int sf) {
		int[] s = mseq(2,0,-1,-1), c = mseq(3,0,-1,-1), z = mseq(4,2,1,0);
		int qp = nid1/30, q = (nid1+qp*(qp+1)/2)/30, mp = nid1+q*(q+1)/2, m0 = mp%31, m1 = (m0+mp/31+1)%31;
		float[] d = new float[62];
		for (int n = 0; n < 31; n++) {
			int s0=s[(n+m0)%31], s1=s[(n+m1)%31], c0=c[(n+nid2)%31], c1=c[(n+nid2+3)%31];
			int z0=z[(n+m0%8)%31], z1=z[(n+m1%8)%31];
			if (sf == 0) { d[2*n]=s0*c0; d[2*n+1]=s1*c1*z0; }
			else { d[2*n]=s1*c0; d[2*n+1]=s0*c1*z1; }
		}
		return d;
	}
	static float[] crsSeq(int pci, int ns, int l, boolean ext) {
		int cinit=1024*(7*(ns+1)+l+1)*(2*pci+1)+2*pci+(ext ? 0 : 1);
		byte[] c=LteCellsFec.gold(cinit, 4*MAX_RB); float[] r=new float[4*MAX_RB]; float s=(float)(1/Math.sqrt(2));
		for (int m=0;m<2*MAX_RB;m++) { r[2*m]=s*(1-2*c[2*m]); r[2*m+1]=s*(1-2*c[2*m+1]); }
		return r;
	}
	static boolean crsAt(Cell c, int sf, int lsf, int k, int port) {
		int n=symbolsPerSlot(c.extCp), slot=lsf/n, l=lsf%n, ns=2*sf+slot, v;
		if (port<=1) { if (l!=0 && l!=n-3) return false; v=port==0 ? (l==0 ? 0 : 3) : (l==0 ? 3 : 0); }
		else { if (l!=1) return false; v=port==2 ? 3*(ns%2) : 3+3*(ns%2); }
		return k%6==(v+c.pci%6)%6;
	}
	static boolean crsAny(Cell c, int sf, int lsf, int k, int ports) {
		for (int p=0;p<ports;p++) if (crsAt(c,sf,lsf,k,p)) return true; return false;
	}
	static int ctrlSyms(int cfi, int rb) { return cfi+(rb<=10 ? 1 : 0); }
	static int phichGroups(Cell c) { double[] ng={1.0/6,0.5,1,2}; return (int)Math.ceil(ng[c.phichRes&3]*c.nRb/8.0-1e-9); }
	private static List<Reg> regsOf(Cell c, int l) {
		List<Reg> v = new ArrayList<Reg>(); int nsc=12*c.nRb;
		boolean rs=l==0 || (l==1 && c.ports==4) || (l==3 && c.extCp);
		for (int k0=0;k0<nsc;k0+=rs ? 6 : 4) {
			Reg r=new Reg(); r.l=l; r.k0=k0; int n=0;
			for (int k=k0;k<k0+(rs ? 6 : 4);k++) if (!rs || k%3!=(c.pci%6)%3) r.k[n++]=k;
			v.add(r);
		}
		return v;
	}
	static Control control(Cell c, int cfiIn, int subframe) {
		Control out=new Control(); out.cfi=cfiIn; int cfi=ctrlSyms(cfiIn,c.nRb), nsc=12*c.nRb;
		List<List<Reg>> regs=new ArrayList<List<Reg>>(); List<int[]> used=new ArrayList<int[]>();
		for(int l=0;l<cfi;l++) { List<Reg> r=regsOf(c,l); regs.add(r); used.add(new int[r.size()]); }
		int kb=6*(c.pci%(2*c.nRb));
		for(int i=0;i<4;i++) { int k=(kb+(i*c.nRb/2)*6)%nsc;
			for(int j=0;j<regs.get(0).size();j++) if(regs.get(0).get(j).k0==k) { used.get(0)[j]=1; out.pcfich.add(regs.get(0).get(j)); }
		}
		List<List<Integer>> free=new ArrayList<List<Integer>>();
		for(int l=0;l<cfi;l++) { List<Integer> row=new ArrayList<Integer>(); free.add(row); for(int j=0;j<used.get(l).length;j++) if(used.get(l)[j]==0) row.add(j); }
		int n0=free.get(0).size();
		for(int m=0;m<phichGroups(c);m++) for(int i=0;i<3;i++) {
			int l=c.phichDur!=0 && cfi>=3 ? i : 0, nl=free.get(l).size(); if(nl==0) continue;
			int ni=(c.pci*nl/n0+m+i*nl/3)%nl, j=free.get(l).get(ni); used.get(l)[j]=2; out.phich.add(regs.get(l).get(j));
		}
		List<Reg> list=new ArrayList<Reg>(); int[] pos=new int[cfi];
		for(int k=0;k<nsc;k++) for(int l=0;l<cfi;l++) {
			List<Reg> row=regs.get(l); int p=pos[l]; if(p<row.size() && row.get(p).k0==k) { if(used.get(l)[p]==0) list.add(row.get(p)); pos[l]++; }
		}
		int m=list.size(); out.nCce=m/9; int rr=(m+31)/32, nd=32*rr-m; List<Integer> w=new ArrayList<Integer>();
		for(int kk=0;kk<32*rr;kk++) { int y=(kk%rr)*32+LteCellsFec.SUBBLOCK_PERM_CONV[kk/rr]; if(y>=nd) w.add(y-nd); }
		out.pdcchQuad=new Reg[m]; for(int mp=0;mp<m;mp++) out.pdcchQuad[w.get((mp+c.pci)%m)]=list.get(mp);
		return out;
	}
	private static int ceilLog2(long v) { int b=0; while((1L<<b)<v) b++; return b; }
	static int dci1ASize(int nRb) {
		int s=15+ceilLog2((long)nRb*(nRb+1)/2); int[] amb={12,14,16,20,24,26,32,40,44,56};
		for(int a:amb) if(s==a) { s++; break; } return s;
	}
	private static int[] gapsFor(int n) {
		int g1, g2=0;
		if(n<=10) g1=(n+1)/2; else if(n==11) g1=4; else if(n<=19) g1=8; else if(n<=26) g1=12;
		else if(n<=44) g1=18; else if(n<=49) g1=27; else if(n<=63) { g1=27; g2=9; }
		else if(n<=79) { g1=32; g2=16; } else { g1=48; g2=16; }
		return new int[] {g1,g2};
	}
	private static int nVrbGap1(int n) { int g=gapsFor(n)[0]; return 2*Math.min(g,n-g); }
	static int dci1CSize(int n) { int step=n<50 ? 2 : 4, np=nVrbGap1(n)/step; return (n>=50 ? 1 : 0)+ceilLog2((long)np*(np+1)/2)+5; }
	static int rivMake(int s, int length, int n) { return length-1<=n/2 ? n*(length-1)+s : n*(n-length+1)+(n-1-s); }
	static int[] riv(int value, int n) {
		for(int length=1;length<=n;length++) for(int s=0;s+length<=n;s++) if(rivMake(s,length,n)==value) return new int[] {s,length};
		return null;
	}
	private static final class Bits {
		final byte[] data; int pos;
		Bits(byte[] data) { this.data=data; }
		int take(int n) { int v=0; for(int i=0;i<n;i++) v=(v<<1)|(pos<data.length ? data[pos++] : 0); return v; }
		void put(int v, int n) { for(int i=n-1;i>=0;i--) data[pos++]=(byte)((v>>>i)&1); }
	}
	static Dci dciParse(byte[] data, int rb, int format) {
		Dci d=new Dci(); d.format=format; Bits b=new Bits(data);
		if(format==0) {
			if(data.length!=dci1ASize(rb) || b.take(1)!=1) return null;
			d.distributed=b.take(1)!=0; int value=b.take(ceilLog2((long)rb*(rb+1)/2)); d.mcs=b.take(5);
			b.take(3); int ndi=b.take(1); d.rv=b.take(2); int tpc=b.take(2);
			d.nPrb1A=(tpc&1)!=0 ? 3 : 2; d.gap=d.distributed && rb>=50 ? ndi : 0;
			int[] sl=riv(value,rb); if(sl==null) return null; d.rbStart=sl[0]; d.lCrb=sl[1];
			if(d.distributed) { int[] gaps=gapsFor(rb); int nv=d.gap!=0 ? (rb/(2*gaps[1]))*2*gaps[1] : nVrbGap1(rb); if(d.rbStart+d.lCrb>nv) return null; }
			if(d.mcs>26) return null; d.tbs=tbs(d.mcs,d.nPrb1A); return d.tbs>0 ? d : null;
		}
		if(data.length!=dci1CSize(rb)) return null;
		int step=rb<50 ? 2 : 4; d.distributed=true; if(rb>=50) d.gap=b.take(1);
		int np=nVrbGap1(rb)/step, value=b.take(ceilLog2((long)np*(np+1)/2)); d.mcs=b.take(5);
		int[] sl=riv(value,np); if(sl==null) return null; d.rbStart=sl[0]*step; d.lCrb=sl[1]*step; d.tbs=tbs1C(d.mcs); return d;
	}
	static byte[] dciBuild(Dci d, int rb) {
		Bits b=new Bits(new byte[d.format==0 ? dci1ASize(rb) : dci1CSize(rb)]);
		if(d.format==0) {
			int nb=ceilLog2((long)rb*(rb+1)/2); b.put(1,1); b.put(d.distributed ? 1 : 0,1); b.put(rivMake(d.rbStart,d.lCrb,rb),nb);
			b.put(d.mcs,5); b.put(0,3); b.put(d.distributed && rb>=50 ? d.gap : 0,1); b.put(d.rv,2); b.put(d.nPrb1A==3 ? 1 : 0,2);
		} else {
			int step=rb<50 ? 2 : 4, np=nVrbGap1(rb)/step; if(rb>=50) b.put(d.gap,1);
			b.put(rivMake(d.rbStart/step,d.lCrb/step,np),ceilLog2((long)np*(np+1)/2)); b.put(d.mcs,5);
		}
		return b.data;
	}
	static int tbs(int itbs, int nPrb) { return itbs>=0 && itbs<27 && nPrb>=1 && nPrb<=10 ? TBS[itbs][nPrb-1] : 0; }
	static int tbs1C(int i) {
		int[] t={40,56,72,120,136,144,176,208,224,256,280,296,328,336,392,488,552,600,632,696,776,840,904,1000,1064,1128,1224,1288,1384,1480,1608,1736};
		return i>=0 && i<32 ? t[i] : 0;
	}
	private static int rbgSize(int n) { return n<=10 ? 1 : n<=26 ? 2 : n<=63 ? 3 : 4; }
	static int[][] prbs(Dci d, int nRb) {
		int[][] result=new int[2][d.lCrb];
		if(!d.distributed) { for(int i=0;i<d.lCrb;i++) result[0][i]=result[1][i]=d.rbStart+i; return result; }
		int[] gaps=gapsFor(nRb); int ngap=d.gap!=0 ? gaps[1] : gaps[0], nt=d.gap!=0 ? 2*gaps[1] : nVrbGap1(nRb);
		int psize=rbgSize(nRb), nrow=(nt+4*psize-1)/(4*psize)*psize, nnull=4*nrow-nt;
		for(int v=d.rbStart;v<d.rbStart+d.lCrb;v++) {
			int vt=v%nt, base=nt*(v/nt), n1=2*nrow*(vt%2)+vt/2+base, n2=nrow*(vt%4)+vt/4+base, p;
			if(nnull!=0 && vt>=nt-nnull && vt%2==1) p=n1-nrow;
			else if(nnull!=0 && vt>=nt-nnull && vt%2==0) p=n1-nrow/2;
			else if(nnull!=0 && vt<nt-nnull && vt%4>=2) p=n2-nnull/2; else p=n2;
			int q=(p-base+nt/2)%nt+base, i=v-d.rbStart;
			result[0][i]=p<nt/2 ? p : p+ngap-nt/2; result[1][i]=q<nt/2 ? q : q+ngap-nt/2;
		}
		Arrays.sort(result[0]); Arrays.sort(result[1]); return result;
	}
	static int pbchBits(boolean ext) { return ext ? 1728 : 1920; }
	private static boolean syncOrPbch(Cell c, int sf, int lsf, int k) {
		int n=symbolsPerSlot(c.extCp);
		if(k<6*c.nRb-36 || k>=6*c.nRb+36) return false;
		if(sf==0 && lsf>=n && lsf<n+4) return true;
		if(!c.tdd) return (sf==0 || sf==5) && (lsf==n-2 || lsf==n-1);
		if((sf==0 || sf==5) && lsf==2*n-1) return true;
		return (sf==1 || sf==6) && lsf==2;
	}
	static List<int[]> pdschRes(Cell c, int sf, int cfi, int[] prb0, int[] prb1) {
		List<int[]> result=new ArrayList<int[]>(); int n=symbolsPerSlot(c.extCp);
		for(int slot=0;slot<2;slot++) for(int lsf=slot*n;lsf<(slot+1)*n;lsf++) {
			if(lsf<ctrlSyms(cfi,c.nRb)) continue;
			for(int rb:slot==0 ? prb0 : prb1) for(int k=12*rb;k<12*rb+12;k++) {
				if(!crsAny(c,sf,lsf,k,c.ports) && !syncOrPbch(c,sf,lsf,k)) result.add(new int[] {lsf,k});
			}
		}
		return result;
	}
}
