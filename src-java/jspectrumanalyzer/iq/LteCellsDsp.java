// SPDX-License-Identifier: GPL-3.0-or-later

package jspectrumanalyzer.iq;

/** Complex samples are interleaved I, Q floats; positions and lengths count complex samples. */
final class LteCellsDsp {
	private LteCellsDsp() { }

	static final class Fft {
		private final int n;
		private final int[] rev;
		private final float[] wr, wi;
		Fft(int n) {
			if (n < 1 || (n & (n-1)) != 0) throw new IllegalArgumentException("FFT size must be a power of two");
			this.n=n; int lg=Integer.numberOfTrailingZeros(n); rev=new int[n]; wr=new float[n]; wi=new float[n];
			for(int i=0;i<n;i++) rev[i]=lg==0 ? 0 : Integer.reverse(i) >>> (32-lg);
			for(int h=1;h<n;h<<=1) for(int k=0;k<h;k++) {
				double a=-Math.PI*k/h; wr[h-1+k]=(float)Math.cos(a); wi[h-1+k]=(float)Math.sin(a);
			}
		}
		void run(float[] x, boolean inverse) {
			float[] re=new float[n], im=new float[n];
			for(int i=0;i<n;i++) { re[i]=x[2*i+(inverse ? 1 : 0)]; im[i]=x[2*i+(inverse ? 0 : 1)]; }
			for(int i=0;i<n;i++) if(i<rev[i]) {
				int j=rev[i]; float v=re[i]; re[i]=re[j]; re[j]=v; v=im[i]; im[i]=im[j]; im[j]=v;
			}
			for(int h=1;h<n;h<<=1) for(int i=0;i<n;i+=2*h) for(int k=0;k<h;k++) {
				int a=i+k,b=a+h; float tr=wr[h-1+k]*re[b]-wi[h-1+k]*im[b];
				float ti=wr[h-1+k]*im[b]+wi[h-1+k]*re[b];
				re[b]=re[a]-tr; im[b]=im[a]-ti; re[a]+=tr; im[a]+=ti;
			}
			for(int i=0;i<n;i++) { x[2*i+(inverse ? 1 : 0)]=re[i]; x[2*i+(inverse ? 0 : 1)]=im[i]; }
		}
	}
	static final class Resampler {
		private static final int OVER = 128;
		private final int half;
		private final float[] table, bank;
		Resampler(double cutoff, int halfLength) {
			double fc = Math.max(0.005, Math.min(0.5, cutoff));
			half = halfLength > 0 ? halfLength : Math.max(8, (int)Math.ceil(4.0 / fc));
			int n = 2 * half * OVER + 1, taps = 2 * half;
			table = new float[n + 1];
			for (int i = 0; i <= n; i++) {
				double t = (double)(i - half * OVER) / OVER, a = 2 * fc * t;
				double sinc = Math.abs(a) < 1e-9 ? 1 : Math.sin(Math.PI * a) / (Math.PI * a), u = t / half;
				double window = Math.abs(u) >= 1 ? 0 : 0.42 + 0.5 * Math.cos(Math.PI * u) + 0.08 * Math.cos(2 * Math.PI * u);
				table[i] = (float)(2 * fc * sinc * window);
			}
			bank = new float[(OVER + 1) * taps];
			for (int q = 0; q <= OVER; q++) for (int j = 0; j < taps; j++) bank[q*taps+j] = table[(taps-1-j)*OVER+q];
		}
		int halfLength() { return half; }
		void run(float[] input, int n, double start, double step, float[] out, int nOut) {
			int taps = 2 * half;
			for (int o = 0; o < nOut; o++) {
				double tau = start + o * step; long c = (long)Math.floor(tau);
				double fraction = tau - c; long i0 = c - half + 1, i1 = c + half;
				float re = 0, im = 0;
				if (i1 < 0 || i0 >= n) { out[2*o] = out[2*o+1] = 0; continue; }
				if (i0 >= 0 && i1 < n) {
					double qf = fraction * OVER; int q = (int)qf;
					if (q >= OVER) q = OVER - 1;
					float f = (float)(qf - q), r0 = 0, i0s = 0, r1 = 0, i1s = 0;
					for (int j = 0; j < taps; j++) {
						float xr = input[2*((int)i0+j)], xi = input[2*((int)i0+j)+1], b0 = bank[q*taps+j], b1 = bank[(q+1)*taps+j];
						r0 += b0*xr; i0s += b0*xi; r1 += b1*xr; i1s += b1*xi;
					}
					out[2*o] = r0 + f*(r1-r0); out[2*o+1] = i0s + f*(i1s-i0s); continue;
				}
				i0 = Math.max(i0, 0); i1 = Math.min(i1, n-1);
				double pos = (tau - i0 + half) * OVER;
				for (long i = i0; i <= i1; i++, pos -= OVER) {
					int p = (int)pos;
					if (p < 0 || p >= table.length-1) continue;
					float f = (float)(pos-p), h = table[p] + f*(table[p+1]-table[p]);
					re += h*input[2*(int)i]; im += h*input[2*(int)i+1];
				}
				out[2*o] = re; out[2*o+1] = im;
			}
		}
	}
	static double mixDown(float[] x, int n, double hz, double rate, double phase) {
		double w = -2*Math.PI*hz/rate, sr = Math.cos(w), si = Math.sin(w);
		for (int i = 0; i < n; i += 1024) {
			int count = Math.min(1024, n-i); double or = Math.cos(phase), oi = Math.sin(phase);
			for (int j = 0; j < count; j++) {
				int p = 2*(i+j); float r = x[p], im = x[p+1], fr = (float)or, fi = (float)oi;
				x[p] = r*fr-im*fi; x[p+1] = r*fi+im*fr;
				double nr = or*sr-oi*si; oi = or*si+oi*sr; or = nr;
			}
			phase = (phase+w*count) % (2*Math.PI);
		}
		return phase;
	}
	static float[] resampleBlock(float[] x, int n, double fsIn, double fsOut, double shiftHz,
			double bandwidthHz, double start, int nOut, double clockScale) {
		double step = fsIn/fsOut*clockScale;
		int a = (int)Math.max(0, Math.floor(start)-200), b = (int)Math.min(n, Math.ceil(start+step*nOut)+200);
		float[] result = new float[2*nOut];
		if (b <= a) return result;
		float[] mixed = new float[2*(b-a)]; System.arraycopy(x, 2*a, mixed, 0, mixed.length);
		if (shiftHz != 0) mixDown(mixed, b-a, shiftHz, fsIn, -2*Math.PI*shiftHz/fsIn*a);
		new Resampler(Math.min(0.5, 0.5*bandwidthHz/fsIn), 0).run(mixed, b-a, start-a, step, result, nOut);
		return result;
	}
	static float[] welch(float[] x, int n, int nfft, int maxAvg) {
		float[] power=new float[nfft], window=new float[nfft];
		for(int i=0;i<nfft;i++) window[i]=(float)(0.5-0.5*Math.cos(2*Math.PI*i/nfft));
		Fft fft=new Fft(nfft); float[] block=new float[2*nfft]; int segs=n/nfft;
		if(segs==0) return power;
		int stride=Math.max(1,segs/maxAvg), count=0;
		for(int s=0;s<segs;s+=stride) {
			for(int i=0;i<nfft;i++) { int p=2*(s*nfft+i); block[2*i]=x[p]*window[i]; block[2*i+1]=x[p+1]*window[i]; }
			fft.run(block,false);
			for(int i=0;i<nfft;i++) power[(i+nfft/2)%nfft]+=block[2*i]*block[2*i]+block[2*i+1]*block[2*i+1];
			count++;
		}
		for(int i=0;i<nfft;i++) power[i]/=(float)Math.max(1,count)*(float)nfft;
		return power;
	}
	static int pow2At(int n) { int p=1; while(p<n) p<<=1; return p; }
}
