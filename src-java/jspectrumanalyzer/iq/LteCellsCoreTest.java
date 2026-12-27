// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.Random;

public final class LteCellsCoreTest {
	public static void main(String[] args) {
		Random random=new Random(31);
		for(boolean ext:new boolean[] {false,true}) for(int rb:new int[] {6,25,50}) {
			int fft=LteCellsPhy.nfft(rb); LteCellsCore.Grid in=new LteCellsCore.Grid(2*LteCellsPhy.symbolsPerSlot(ext),12*rb);
			for(int i=0;i<in.values.length;i++) in.values[i]=(float)random.nextGaussian();
			float[] x=LteCellsCore.ofdmMod(in,rb,ext,fft); LteCellsCore.Grid out=LteCellsCore.ofdmDemod(x,0,rb,ext,fft);
			for(int i=0;i<in.values.length;i++) check(Math.abs(out.values[i]-in.values[i])<0.00001,"OFDM");
		}
		float s=(float)(1/Math.sqrt(2)); float[] symbols={s,s,-s,s,s,-s,-s,-s};
		float[][] h=new float[2][symbols.length]; float[] received=new float[symbols.length];
		for(int j=0;j<4;j++) { h[0][2*j]=1; h[1][2*j]=0.5f; }
		for(int j=0;j<4;j+=2) {
			int i=2*j; received[i]=s*(symbols[i]-0.5f*symbols[i+2]); received[i+1]=s*(symbols[i+1]+0.5f*symbols[i+3]);
			received[i+2]=s*(symbols[i+2]+0.5f*symbols[i]); received[i+3]=s*(symbols[i+3]-0.5f*symbols[i+1]);
		}
		float[] llr=LteCellsCore.txdDecode(received,h,2,1);
		for(int i=0;i<llr.length;i++) check(Math.signum(llr[i])==Math.signum(symbols[i]),"two-port diversity");
		for(int ports:new int[] {1,2,4}) {
			float[][] encoded=LteCellsCore.txdEncode(symbols,ports), gains=new float[ports][symbols.length]; float[] signal=new float[symbols.length];
			for(int port=0;port<ports;port++) for(int i=0;i<symbols.length;i+=2) {
				float hr=0.3f+0.2f*port, hi=0.1f*port; gains[port][i]=hr; gains[port][i+1]=hi;
				signal[i]+=hr*encoded[port][i]-hi*encoded[port][i+1]; signal[i+1]+=hr*encoded[port][i+1]+hi*encoded[port][i];
			}
			float[] recovered=LteCellsCore.txdDecode(signal,gains,ports,1);
			for(int i=0;i<symbols.length;i++) check(Math.signum(recovered[i])==Math.signum(symbols[i]),"diversity round trip ports="+ports);
		}
		for(boolean ext:new boolean[] {false,true}) for(int wide:new int[] {0,4}) {
			LteCellsPhy.Cell cell=new LteCellsPhy.Cell(); cell.pci=217; cell.nRb=25; cell.extCp=ext;
			int ns=LteCellsPhy.symbolsPerSlot(ext), sf=3;
			LteCellsCore.Grid grid=new LteCellsCore.Grid(2*ns,12*cell.nRb);
			for(int l=0;l<2*ns;l++) {
				float[] reference=LteCellsPhy.crsSeq(cell.pci,2*sf+l/ns,l%ns,ext);
				for(int k=0;k<grid.nSc;k++) if(LteCellsPhy.crsAt(cell,sf,l,k,0)) {
					int rp=2*(k/6+LteCellsPhy.MAX_RB-cell.nRb), at=grid.at(l,k);
					float re=reference[rp], im=reference[rp+1]; grid.values[at]=0.7f*re-0.2f*im; grid.values[at+1]=0.7f*im+0.2f*re;
				}
			}
			LteCellsCore.Channel ch=LteCellsCore.chanEst(grid,cell,sf,1,wide,0,99);
			for(int i=0;i<ch.h[0].values.length;i+=2) check(Math.abs(ch.h[0].values[i]-0.7)<1e-5 && Math.abs(ch.h[0].values[i+1]-0.2)<1e-5,"channel estimation");
			check(Math.abs(ch.rsrp-0.53)<1e-5 && ch.noiseVar<1e-10,"channel power");
			LteCellsCore.cancelKnown(grid,ch,cell,sf,0,0,-1,null);
			for(float value:grid.values) check(Math.abs(value)<1e-5,"known CRS cancellation");
		}
		System.out.println("LTE Cells core tests passed");
	}
	private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
}
