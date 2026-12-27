// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class LteCellsBroadcast {
	static final int SI_RNTI=0xffff;
	static final class DciFound { LteCellsPhy.Dci d; byte[] payload,coded; int cce,aggregation; }
	static final class DciResult { final List<DciFound> found=new ArrayList<DciFound>(); int failed; }
	static final class Repetition { LteCellsCore.Grid grid; LteCellsCore.Channel channel; int sfn,cfi; }
	private LteCellsBroadcast() { }
	static DciResult findDci(LteCellsCore.Grid grid,LteCellsCore.Channel ch,LteCellsPhy.Cell cell,int sf,int cfi) {
		LteCellsPhy.Control control=LteCellsPhy.control(cell,cfi,sf); int mq=control.pdcchQuad.length;
		float[] pl=new float[mq*8];
		for(int q=0;q<mq;q++) {
			LteCellsPhy.Reg rg=control.pdcchQuad[q]; List<int[]> res=new ArrayList<int[]>();
			for(int i=0;i<4;i++) res.add(new int[] {rg.l,rg.k[i]});
			float[] l=LteCellsSync.txdRes(grid,ch,res,cell.ports); System.arraycopy(l,0,pl,q*8,Math.min(8,l.length));
		}
		byte[] dcs=LteCellsFec.gold(sf*512+cell.pci,pl.length);
		for(int i=0;i<pl.length;i++) if(dcs[i]!=0) pl[i]=-pl[i];
		DciResult result=new DciResult();
		for(int aggregation:new int[] {4,8}) {
			int npos=control.nCce/aggregation; if(npos<=0) continue; int nc=aggregation==4 ? 4 : 2;
			for(int m=0;m<nc;m++) {
				int cce=aggregation*(m%npos), length=72*aggregation, off=72*cce; if(off+length>pl.length) continue;
				float[] candidate=Arrays.copyOfRange(pl,off,off+length);
				for(int fmt=0;fmt<2;fmt++) {
					int size=fmt==0 ? LteCellsPhy.dci1ASize(cell.nRb) : LteCellsPhy.dci1CSize(cell.nRb), k=size+16;
					byte[] b=LteCellsFec.viterbiTb(LteCellsFec.convRateRecover(candidate,k),k); int par=0;
					for(int i=size;i<k;i++) par=(par<<1)|b[i];
					if((LteCellsFec.crc(b,size,LteCellsFec.CRC16,16)^par)!=SI_RNTI) continue;
					byte[] encoded=LteCellsFec.convRateMatch(LteCellsFec.convEncode(b),length);
					if(LteCellsSync.agreement(candidate,encoded)<0.3f) continue;
					byte[] payload=Arrays.copyOf(b,size); boolean again=false;
					for(DciFound old:result.found) if(Arrays.equals(old.payload,payload)) again=true;
					if(again) continue;
					LteCellsPhy.Dci d=LteCellsPhy.dciParse(payload,cell.nRb,fmt); if(d==null) { result.failed++; continue; }
					DciFound df=new DciFound(); df.d=d; df.payload=payload; df.cce=cce; df.aggregation=aggregation; df.coded=encoded; result.found.add(df);
				}
			}
		}
		return result;
	}
	static byte[] decodePdsch(LteCellsCore.Grid grid,LteCellsCore.Channel ch,LteCellsPhy.Cell cell,int sf,int cfi,LteCellsPhy.Dci d) {
		int[][] prbs=LteCellsPhy.prbs(d,cell.nRb); if(prbs[0].length==0) return null;
		for(int[] slot:prbs) for(int v:slot) if(v<0 || v>=cell.nRb) return null;
		List<int[]> resources=LteCellsPhy.pdschRes(cell,sf,cfi,prbs[0],prbs[1]);
		float[] received=LteCellsSync.txdRes(grid,ch,resources,cell.ports); int layers=cell.ports>1 ? 2 : 1;
		int length=(layers*2)*((2*resources.size())/(layers*2)); if(received.length<length || length==0) return null;
		float[] e=Arrays.copyOf(received,length); byte[] scs=LteCellsFec.gold((SI_RNTI<<14)+(sf<<9)+cell.pci,length);
		for(int i=0;i<length;i++) if(scs[i]!=0) e[i]=-e[i];
		int b=d.tbs+24, k=LteCellsFec.turboSizeFor(b), filler=k-b; if(k==0) return null;
		int[] versions=d.format==0 ? new int[] {d.rv} : new int[] {0,2,3,1};
		for(int rv:versions) {
			float[] recovered=new float[3*(k+4)]; LteCellsFec.turboRateRecover(e,k,filler,rv,recovered); byte[] tb=new byte[k];
			final int f=filler;
			boolean valid=LteCellsFec.turboDecode(recovered,k,filler,8,tb,new LteCellsFec.TurboCheck() {
				public boolean check(byte[] bits) { return LteCellsFec.checkCrc(Arrays.copyOfRange(bits,f,bits.length),LteCellsFec.CRC24A,24,0); }
			});
			if(valid) return Arrays.copyOfRange(tb,filler,filler+d.tbs);
		}
		return null;
	}
	static byte[] combineSib1(List<Repetition> repetitions,LteCellsPhy.Cell cell,LteCellsPhy.Dci d) {
		int[][] prbs=LteCellsPhy.prbs(d,cell.nRb); if(prbs[0].length==0) return null;
		for(int[] slot:prbs) for(int v:slot) if(v<0 || v>=cell.nRb) return null;
		int b=d.tbs+24, k=LteCellsFec.turboSizeFor(b), filler=k-b; if(k==0) return null;
		float[] accumulated=new float[3*(k+4)]; int added=0;
		for(Repetition rp:repetitions) {
			List<int[]> res=LteCellsPhy.pdschRes(cell,5,rp.cfi,prbs[0],prbs[1]);
			float[] received=LteCellsSync.txdRes(rp.grid,rp.channel,res,cell.ports); int layers=cell.ports>1 ? 2 : 1;
			int length=layers*2*(2*res.size()/(layers*2)); if(received.length<length || length==0) continue;
			float[] e=Arrays.copyOf(received,length); byte[] scs=LteCellsFec.gold((SI_RNTI<<14)+(5<<9)+cell.pci,length);
			for(int i=0;i<length;i++) if(scs[i]!=0) e[i]=-e[i];
			int seq=(rp.sfn/2)%4, rv=((3*seq+1)/2)%4; LteCellsFec.turboRateRecover(e,k,filler,rv,accumulated); added++;
		}
		if(added<2) return null;
		byte[] tb=new byte[k]; final int f=filler;
		boolean valid=LteCellsFec.turboDecode(accumulated,k,filler,10,tb,new LteCellsFec.TurboCheck() {
			public boolean check(byte[] bits) { return LteCellsFec.checkCrc(Arrays.copyOfRange(bits,f,bits.length),LteCellsFec.CRC24A,24,0); }
		});
		return valid ? Arrays.copyOfRange(tb,filler,filler+d.tbs) : null;
	}
}
