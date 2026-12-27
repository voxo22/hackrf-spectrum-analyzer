// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.List;

/** Complex samples and resource grids use interleaved I/Q floats. */
final class LteCellsCore {
	static final class Grid {
		final int nSym, nSc; final float[] values;
		Grid(int symbols,int carriers) { nSym=symbols; nSc=carriers; values=new float[2*symbols*carriers]; }
		int at(int l,int k) { return 2*(l*nSc+k); }
	}
	static final class Channel {
		Grid[] h;
		float noiseVar=1e-3f, rsrp, rssi;
	}
	static final class TxPart { List<int[]> res; float[] symbols; }
	private LteCellsCore() { }
	static Grid ofdmDemod(float[] x,int offset,int nRb,boolean ext,int nfft) {
		int ns=2*LteCellsPhy.symbolsPerSlot(ext); Grid g=new Grid(ns,12*nRb);
		LteCellsDsp.Fft fft=new LteCellsDsp.Fft(nfft); float[] b=new float[2*nfft];
		for(int l=0;l<ns;l++) {
			int cp=LteCellsPhy.cpLen(l,ext,nfft), off=cp/4, start=LteCellsPhy.symStart(l,ext,nfft)+cp-off;
			System.arraycopy(x,2*(offset+start),b,0,b.length); fft.run(b,false); float inv=1.0f/nfft;
			for(int k=0;k<g.nSc;k++) {
				int bin=LteCellsPhy.bin(k,nRb,nfft), fb=bin<nfft/2 ? bin : bin-nfft;
				double a=2*Math.PI*fb*off/nfft; float cr=(float)Math.cos(a), ci=(float)Math.sin(a), re=b[2*bin]*inv, im=b[2*bin+1]*inv;
				int p=g.at(l,k); g.values[p]=re*cr-im*ci; g.values[p+1]=re*ci+im*cr;
			}
		}
		return g;
	}
	static float[] ofdmMod(Grid g,int nRb,boolean ext,int nfft) {
		int size=0; for(int l=0;l<g.nSym;l++) size+=LteCellsPhy.cpLen(l,ext,nfft)+nfft;
		float[] result=new float[2*size], b=new float[2*nfft]; int pos=0; LteCellsDsp.Fft fft=new LteCellsDsp.Fft(nfft);
		for(int l=0;l<g.nSym;l++) {
			java.util.Arrays.fill(b,0);
			for(int k=0;k<g.nSc;k++) { int bin=LteCellsPhy.bin(k,nRb,nfft), p=g.at(l,k); b[2*bin]=g.values[p]; b[2*bin+1]=g.values[p+1]; }
			fft.run(b,true); int cp=LteCellsPhy.cpLen(l,ext,nfft);
			System.arraycopy(b,2*(nfft-cp),result,2*pos,2*cp); pos+=cp;
			System.arraycopy(b,0,result,2*pos,b.length); pos+=nfft;
		}
		return result;
	}
	static float[] txdDecode(float[] r,float[][] h,int ports,float noise) {
		int n=r.length/2; float[] out=new float[2*n]; noise=Math.max(noise,1e-9f);
		if(ports==1) {
			float sc=2.0f*1.41421356f/noise;
			for(int j=0;j<n;j++) { float rr=r[2*j], ri=r[2*j+1], hr=h[0][2*j], hi=h[0][2*j+1]; out[2*j]=sc*(rr*hr+ri*hi); out[2*j+1]=sc*(ri*hr-rr*hi); }
			return out;
		}
		float sc=2.0f/noise;
		if(ports==2) for(int j=0;j+1<n;j+=2) decodePair(r,h,out,j,0,1,sc);
		else for(int j=0;j+3<n;j+=4) { decodePair(r,h,out,j,0,2,sc); decodePair(r,h,out,j+2,1,3,sc); }
		return out;
	}
	static float[][] txdEncode(float[] input,int ports) {
		int n=input.length/2; while(n%ports!=0) n++; float[] d=java.util.Arrays.copyOf(input,2*n);
		float[][] y=new float[ports][2*n]; float s=(float)(1.0/Math.sqrt(2));
		if(ports==1) { y[0]=d; return y; }
		if(ports==2) {
			for(int i=0;i+1<n;i+=2) encodePair(d,y,i,0,1,s);
			return y;
		}
		for(int i=0;i+3<n;i+=4) { encodePair(d,y,i,0,2,s); encodePair(d,y,i+2,1,3,s); }
		return y;
	}
	private static void encodePair(float[] d,float[][] y,int j,int pa,int pb,float s) {
		int i=2*j; y[pa][i]=s*d[i]; y[pa][i+1]=s*d[i+1];
		y[pb][i]=-s*d[i+2]; y[pb][i+1]=s*d[i+3];
		y[pa][i+2]=s*d[i+2]; y[pa][i+3]=s*d[i+3];
		y[pb][i+2]=s*d[i]; y[pb][i+3]=-s*d[i+1];
	}
	private static void decodePair(float[] r,float[][] h,float[] out,int j,int pa,int pb,float sc) {
		int i=2*j; float ar=0.5f*(h[pa][i]+h[pa][i+2]), ai=0.5f*(h[pa][i+1]+h[pa][i+3]);
		float br=0.5f*(h[pb][i]+h[pb][i+2]), bi=0.5f*(h[pb][i+1]+h[pb][i+3]);
		float r0=r[i], q0=r[i+1], r1=r[i+2], q1=r[i+3];
		out[i]=sc*(ar*r0+ai*q0+br*r1+bi*q1); out[i+1]=sc*(ar*q0-ai*r0+bi*r1-br*q1);
		out[i+2]=sc*(ar*r1+ai*q1-br*r0-bi*q0); out[i+3]=sc*(ar*q1-ai*r1-bi*r0+br*q0);
	}
	private static float[] interpolate(List<Integer> positions, float[] values, int n) {
		int count=positions.size(); float[] out=new float[2*n];
		if(count==0) return out;
		if(count==1) { for(int i=0;i<n;i++) { out[2*i]=values[0]; out[2*i+1]=values[1]; } return out; }
		int j=0;
		for(int i=0;i<n;i++) {
			while(j+2<count && positions.get(j+1)<=i) j++;
			float t=(float)(i-positions.get(j))/(float)(positions.get(j+1)-positions.get(j));
			out[2*i]=values[2*j]+t*(values[2*j+2]-values[2*j]);
			out[2*i+1]=values[2*j+1]+t*(values[2*j+3]-values[2*j+1]);
		}
		return out;
	}
	static Channel chanEst(Grid y,LteCellsPhy.Cell c,int sf,int ports,int wide,int lsfLo,int lsfHi) {
		int n=LteCellsPhy.symbolsPerSlot(c.extCp), nsym=2*n, nsc=12*c.nRb;
		Channel out=new Channel(); out.h=new Grid[ports]; double resid=0,rsrp=0,rssi=0; int nres=0,nrs=0,nrssi=0;
		for(int p=0;p<ports;p++) {
			Grid h=new Grid(nsym,nsc); out.h[p]=h; List<Integer> syms=new ArrayList<Integer>(); List<float[]> fr=new ArrayList<float[]>();
			for(int lsf=0;lsf<nsym;lsf++) {
				int l=lsf%n, ns=2*sf+lsf/n; boolean has=p<=1 ? l==0 || l==n-3 : l==1;
				if(!has || lsf<lsfLo || lsf>lsfHi) continue;
				float[] r=LteCellsPhy.crsSeq(c.pci,ns,l,c.extCp); List<Integer> positions=new ArrayList<Integer>();
				float[] ls=new float[4*c.nRb]; int count=0;
				for(int k=0;k<nsc;k++) if(LteCellsPhy.crsAt(c,sf,lsf,k,p)) {
					int m=k/6, yp=y.at(lsf,k), rp=2*(m+LteCellsPhy.MAX_RB-c.nRb);
					float yr=y.values[yp], yi=y.values[yp+1], rr=r[rp], ri=r[rp+1]; positions.add(k);
					ls[2*count]=yr*rr+yi*ri; ls[2*count+1]=yi*rr-yr*ri; count++;
				}
				float[] sm=new float[2*count];
				for(int i=0;i<count;i++) {
					if(i==0 || i+1==count) {
						int j=i==0 ? Math.min(i+1,count-1) : i-1;
						sm[2*i]=ls[2*i]*0.5f+ls[2*j]*0.5f; sm[2*i+1]=ls[2*i+1]*0.5f+ls[2*j+1]*0.5f;
					} else {
						sm[2*i]=0.25f*ls[2*i-2]+0.5f*ls[2*i]+0.25f*ls[2*i+2];
						sm[2*i+1]=0.25f*ls[2*i-1]+0.5f*ls[2*i+1]+0.25f*ls[2*i+3];
					}
					if(p==0 && i>0 && i+1<count) { float dr=ls[2*i]-sm[2*i], di=ls[2*i+1]-sm[2*i+1]; resid+=dr*dr+di*di; nres++; }
					if(p==0) { rsrp+=ls[2*i]*ls[2*i]+ls[2*i+1]*ls[2*i+1]; nrs++; }
				}
				if(wide>1 && count>1) {
					float sr=0,si=0;
					for(int i=0;i+1<count;i++) { float ar=ls[2*i+2],ai=ls[2*i+3],br=ls[2*i],bi=ls[2*i+1]; sr+=ar*br+ai*bi; si+=ai*br-ar*bi; }
					float ph=(float)Math.atan2(si,sr)/(float)(positions.get(1)-positions.get(0)); float[] dr=new float[2*count];
					for(int i=0;i<count;i++) { double angle=-ph*(float)positions.get(i); float cr=(float)Math.cos(angle),ci=(float)Math.sin(angle);
						dr[2*i]=ls[2*i]*cr-ls[2*i+1]*ci; dr[2*i+1]=ls[2*i]*ci+ls[2*i+1]*cr; }
					for(int i=0;i<count;i++) {
						float ar=0,ai=0; int lo=Math.max(0,i-wide),hi=Math.min(count-1,i+wide);
						for(int j=lo;j<=hi;j++) { ar+=dr[2*j]; ai+=dr[2*j+1]; }
						ar/=(float)(hi-lo+1); ai/=(float)(hi-lo+1); double angle=ph*(float)positions.get(i);
						float cr=(float)Math.cos(angle),ci=(float)Math.sin(angle); sm[2*i]=ar*cr-ai*ci; sm[2*i+1]=ar*ci+ai*cr;
					}
				}
				if(p==0) { double energy=0; for(int k=0;k<nsc;k++) { int q=y.at(lsf,k); float re=y.values[q],im=y.values[q+1]; energy+=re*re+im*im; } rssi+=energy; nrssi++; }
				syms.add(lsf); fr.add(interpolate(positions,sm,nsc));
			}
			if(wide>1 && fr.size()>1) {
				double sw=0,sp=0;
				for(int i=0;i+1<fr.size();i++) {
					float ar=0,ai=0; float[] x=fr.get(i+1),y0=fr.get(i);
					for(int k=0;k<nsc;k++) { ar+=x[2*k]*y0[2*k]+x[2*k+1]*y0[2*k+1]; ai+=x[2*k+1]*y0[2*k]-x[2*k]*y0[2*k+1]; }
					float magnitude=(float)Math.hypot(ar,ai); sw+=magnitude; sp+=magnitude*(float)Math.atan2(ai,ar)/(syms.get(i+1)-syms.get(i));
				}
				float ps=sw>0 ? (float)(sp/sw) : 0;
				for(int k=0;k<nsc;k++) {
					float ar=0,ai=0;
					for(int i=0;i<fr.size();i++) { float[] row=fr.get(i); double angle=-ps*(float)syms.get(i); float cr=(float)Math.cos(angle),ci=(float)Math.sin(angle);
						ar+=row[2*k]*cr-row[2*k+1]*ci; ai+=row[2*k]*ci+row[2*k+1]*cr; }
					ar/=fr.size(); ai/=fr.size();
					for(int i=0;i<fr.size();i++) { float[] row=fr.get(i); double angle=ps*(float)syms.get(i); float cr=(float)Math.cos(angle),ci=(float)Math.sin(angle);
						row[2*k]=ar*cr-ai*ci; row[2*k+1]=ar*ci+ai*cr; }
				}
			}
			float[] col=new float[2*syms.size()];
			for(int k=0;k<nsc;k++) {
				for(int i=0;i<syms.size();i++) { col[2*i]=fr.get(i)[2*k]; col[2*i+1]=fr.get(i)[2*k+1]; }
				float[] axis=interpolate(syms,col,nsym);
				for(int l=0;l<nsym;l++) { int at=h.at(l,k); h.values[at]=axis[2*l]; h.values[at+1]=axis[2*l+1]; }
			}
		}
		out.noiseVar=nres!=0 ? (float)(resid/nres/0.375) : 1e-3f;
		out.rsrp=nrs!=0 ? (float)Math.max(Math.max(1e-12,0.05*rsrp/nrs),rsrp/nrs-out.noiseVar) : 0;
		out.rssi=nrssi!=0 ? (float)(rssi/nrssi) : 0;
		return out;
	}
	private static int putBits(byte[] bits,int pos,int value,int len) {
		for(int i=len-1;i>=0;i--) bits[pos++]=(byte)((value>>>i)&1); return pos;
	}
	static void cancelKnown(Grid y,Channel ch,LteCellsPhy.Cell c,int sf,int sfn,int mibNRb,float scale,List<TxPart> extra) {
		int n=LteCellsPhy.symbolsPerSlot(c.extCp), nsym=2*n, nsc=12*c.nRb;
		if(y.nSym!=nsym || y.nSc!=nsc || ch.h.length<c.ports) return;
		Grid[] port=new Grid[c.ports]; for(int p=0;p<c.ports;p++) port[p]=new Grid(nsym,nsc);
		LteCellsSync.addCrs(port,c,sf);
		if(sf==0 && mibNRb>0 && LteCellsPhy.rbToBwIndex(mibNRb)>=0) {
			byte[] mib=new byte[24]; int p=0;
			p=putBits(mib,p,LteCellsPhy.rbToBwIndex(mibNRb),3); p=putBits(mib,p,c.phichDur,1); p=putBits(mib,p,c.phichRes,2);
			p=putBits(mib,p,(sfn>>>2)&255,8); putBits(mib,p,c.mibTail&1023,10);
			mib=LteCellsFec.appendCrc(mib,LteCellsFec.CRC16,16,LteCellsSync.mibMask(c.ports));
			int count=LteCellsPhy.pbchBits(c.extCp), per=count/4, seg=(sfn&1023)%4;
			byte[] encoded=LteCellsFec.convRateMatch(LteCellsFec.convEncode(mib),count), gold=LteCellsFec.gold(c.pci,count);
			float[] d=new float[per]; float q=(float)(1/Math.sqrt(2));
			for(int i=0;i<per;i++) d[i]=(encoded[seg*per+i]^gold[seg*per+i])!=0 ? -q : q;
			float[][] yv=txdEncode(d,c.ports); int j=0;
			for(int l=n;l<n+4;l++) for(int kk=0;kk<72;kk++) {
				int k=6*c.nRb-36+kk; boolean rs=l-n<=1 || (c.extCp && l-n==3);
				if(rs && k%3==(c.pci%6)%3) continue;
				for(int pp=0;pp<c.ports;pp++) if(2*j+1<yv[pp].length) { int at=port[pp].at(l,k); port[pp].values[at]=yv[pp][2*j]; port[pp].values[at+1]=yv[pp][2*j+1]; }
				j++;
			}
		}
		if(extra!=null) for(TxPart part:extra) {
			float[][] yv=txdEncode(part.symbols,c.ports);
			for(int pp=0;pp<c.ports;pp++) for(int i=0;i<part.res.size() && 2*i+1<yv[pp].length;i++) {
				int[] q=part.res.get(i); if(q[0]>=0 && q[0]<nsym && q[1]>=0 && q[1]<nsc) {
					int at=port[pp].at(q[0],q[1]); port[pp].values[at]=yv[pp][2*i]; port[pp].values[at+1]=yv[pp][2*i+1];
				}
			}
		}
		for(int l=0;l<nsym;l++) for(int k=0;k<nsc;k++) {
			float re=0,im=0;
			for(int pp=0;pp<c.ports;pp++) { int at=port[pp].at(l,k), hp=ch.h[pp].at(l,k);
				float ar=ch.h[pp].values[hp],ai=ch.h[pp].values[hp+1],br=port[pp].values[at],bi=port[pp].values[at+1];
				re+=ar*br-ai*bi; im+=ar*bi+ai*br; }
			int at=y.at(l,k); y.values[at]+=scale*re; y.values[at+1]+=scale*im;
		}
	}
}
