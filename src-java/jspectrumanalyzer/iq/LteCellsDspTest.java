// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

public final class LteCellsDspTest {
	public static void main(String[] args) {
		int n = 8192; double rate = 1_000_000, hz = 50_000;
		float[] tone = new float[2*n];
		for (int i = 0; i < n; i++) { double p = 2*Math.PI*hz*i/rate; tone[2*i] = (float)Math.cos(p); tone[2*i+1] = (float)Math.sin(p); }
		float[] baseband = tone.clone();
		LteCellsDsp.mixDown(baseband, n, hz, rate, 0);
		for (int i = 0; i < n; i++) check(Math.abs(baseband[2*i]-1) < 1e-5 && Math.abs(baseband[2*i+1]) < 1e-5, "mixer");
		float[] sampled = LteCellsDsp.resampleBlock(tone, n, rate, rate/2, hz, 200_000, 200, 2000, 1);
		for (int i = 0; i < 2000; i++) check(Math.abs(sampled[2*i]-1) < 2e-4 && Math.abs(sampled[2*i+1]) < 2e-4, "resampler");
		float[] empty = new float[4]; new LteCellsDsp.Resampler(0.1, 0).run(tone, n, -10000, 1, empty, 2);
		check(empty[0] == 0 && empty[1] == 0 && empty[2] == 0 && empty[3] == 0, "outside input");
		float[] spectrumInput = new float[2*256];
		for(int i=0;i<256;i++) { double p=2*Math.PI*17*i/256; spectrumInput[2*i]=(float)Math.cos(p); spectrumInput[2*i+1]=(float)Math.sin(p); }
		float[] transformed=spectrumInput.clone(); LteCellsDsp.Fft fft=new LteCellsDsp.Fft(256); fft.run(transformed,false);
		check(Math.abs(transformed[2*17]-256)<0.001 && Math.abs(transformed[2*17+1])<0.001,"FFT tone");
		fft.run(transformed,true); for(int i=0;i<transformed.length;i++) check(Math.abs(transformed[i]/256-spectrumInput[i])<1e-5,"FFT inverse");
		float[] psd=LteCellsDsp.welch(spectrumInput,256,256,400); int peak=0;
		for(int i=1;i<psd.length;i++) if(psd[i]>psd[peak]) peak=i;
		check(peak==145 && Math.abs(psd[peak]-64)<0.001,"Welch spectrum");
		System.out.println("LTE Cells DSP tests passed");
	}
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
