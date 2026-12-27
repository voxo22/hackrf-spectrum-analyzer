// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.List;
import java.util.Random;

public final class LteCellsWideSearchTest {
	public static void main(String[] args) {
		int nfft=1024, segments=32; double fs=20e6; float[] samples=new float[2*nfft*segments];
		Random random=new Random(55); LteCellsDsp.Fft fft=new LteCellsDsp.Fft(nfft);
		for(int seg=0;seg<segments;seg++) {
			float[] freq=new float[2*nfft];
			for(int bin=0;bin<nfft;bin++) {
				float level=bin>=120 && bin<200 ? 1f : 0.02f;
				freq[2*bin]=(float)random.nextGaussian()*level; freq[2*bin+1]=(float)random.nextGaussian()*level;
			}
			fft.run(freq,true); System.arraycopy(freq,0,samples,2*seg*nfft,freq.length);
		}
		List<LteCellsWideSearch.Carrier> carriers=LteCellsWideSearch.carriers(samples,fs);
		boolean found=false; for(LteCellsWideSearch.Carrier c:carriers) if(Math.abs(c.offsetHz-160*fs/nfft)<100000 && c.widthHz>1.3e6 && c.widthHz<1.9e6) found=true;
		if(!found) throw new AssertionError("spectral carrier detection");
		if(LteCellsWideSearch.search(samples,0,0,fs,false,()->true)!=null) throw new AssertionError("cancelled block");
		System.out.println("LTE Cells wide search tests passed");
	}
}
