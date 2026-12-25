// SPDX-License-Identifier: GPL-3.0-or-later
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Experimental Java-only DVB-T2 32K SISO receiver, with bounded IQ capture. */
final class Dvbt2Receiver implements AutoCloseable {
	static final class View {
		final String state,fft,guard,modulation,rate;final float[] p1,p2,data;
		View(String state,String fft,String guard,String modulation,String rate,float[] p1,float[] p2,float[] data){this.state=state;this.fft=fft;this.guard=guard;this.modulation=modulation;this.rate=rate;this.p1=p1;this.p2=p2;this.data=data;}
	}
	private static final double BASE=64_000_000d/7d;
	private static final int RESAMPLE_PHASES=256,RESAMPLE_TAPS=64;
	private static final double[][] RESAMPLE_KERNELS=resampleKernels();
	private final int parallelism=Math.max(1,Math.min(2,Math.min(Math.max(1,Runtime.getRuntime().availableProcessors()-1),Integer.getInteger("dvbt2.workers",2))));
	private final ExecutorService pool=parallelism>1?Executors.newFixedThreadPool(parallelism,task->{Thread t=new Thread(task,"DVB-T2 symbol worker");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;}):null;
	private static final int HISTORY_CHUNKS=10;
	private static final long P1_HOLD_NANOS=2_000_000_000L;
	private static final class Chunk { final byte[] data; int refs; Chunk(int size){data=new byte[size];} }
	private final int sampleRate,chunkBytes;
	private final ArrayDeque<Chunk> history=new ArrayDeque<Chunk>(),free=new ArrayDeque<Chunk>();
	private Chunk capture;private int used;private long sequence,processedSequence;private boolean busy;private volatile boolean closed;
	private final Thread worker;
	private volatile View view=new View("Waiting for DVB-T2 IQ", "--","--","--","--",new float[0],new float[0],new float[0]);
	private volatile double syncQuality;
	private long p1MissingSince;
	private Dvbt2P1Decoder.Decoded lockedP1;private volatile Dvbt2P2Decoder.Result lockedP2;
	private Dvbt2P2Decoder.Result planParameters;private int planSkip;
	private Dvbt2PlpConstellation.Plan plpPlan;
	private Dvbt2P2Decoder.Result pilotParameters;private Dvbt2PilotMap pilotMap;
	Dvbt2Receiver(int sampleRate){
		this.sampleRate=sampleRate;chunkBytes=((int)Math.ceil(sampleRate*.05))*2;
		// History, one in-progress chunk, and enough spare chunks for a worker
		// snapshot that is being copied while new IQ continues to arrive.
		for(int i=0;i<2*HISTORY_CHUNKS+1;i++)free.addLast(new Chunk(chunkBytes));
		capture=free.removeFirst();
		worker=new Thread(this::run,"DVB-T2 receiver");worker.setDaemon(true);worker.setPriority(Thread.MIN_PRIORITY);worker.start();
	}
	synchronized void offer(byte[] iq,int length){
		if(closed)return;int n=Math.min(length,iq.length)&~1,offset=0;
		while(offset<n){int copy=Math.min(n-offset,chunkBytes-used);System.arraycopy(iq,offset,capture.data,used,copy);offset+=copy;used+=copy;
			if(used==chunkBytes){capture.refs=1;history.addLast(capture);sequence++;used=0;
				if(history.size()>HISTORY_CHUNKS)release(history.removeFirst());
				capture=free.removeFirst();notifyAll();}}
	}
	View view(){return view;} double syncQuality(){return syncQuality;}
	Dvbt2P2Decoder.Result parameters(){return lockedP2;}
	private void release(Chunk chunk){if(--chunk.refs==0)free.addLast(chunk);}
	private void run(){
		byte[] frame=new byte[chunkBytes*HISTORY_CHUNKS];
		while(true){
			Chunk[] parts;long currentSequence;
			synchronized(this){
				while(!closed&&(history.size()<HISTORY_CHUNKS||sequence==processedSequence)){
					try{wait();}catch(InterruptedException e){if(closed)return;Thread.currentThread().interrupt();return;}
				}
				if(closed)return;parts=history.toArray(new Chunk[HISTORY_CHUNKS]);for(Chunk part:parts)part.refs++;
				currentSequence=sequence;busy=true;
			}
			try{
				// Copy off the IQ callback, then release the snapshot immediately.
				try{for(int i=0;i<parts.length;i++)System.arraycopy(parts[i].data,0,frame,i*chunkBytes,chunkBytes);}
				finally{synchronized(this){for(Chunk part:parts)release(part);}}
				if(!closed)analyze(frame);
			}catch(RuntimeException e){if(!closed){if(Boolean.getBoolean("dvbt2.debug"))e.printStackTrace();View old=view;view=new View("DVB-T2 searching: "+e.getMessage(),old.fft,old.guard,old.modulation,old.rate,old.p1,old.p2,old.data);}}
			finally{synchronized(this){processedSequence=currentSequence;busy=false;notifyAll();}}
		}
	}
	private void analyze(byte[] iq) {
		int searchLength=Math.min(iq.length,(int)(sampleRate*.235)*2);
		boolean scan=lockedP1==null || lockedP2==null;
		Dvbt2P1Decoder p1Decoder=new Dvbt2P1Decoder();
		Dvbt2P1Decoder.Decoded p1=scan?p1Decoder.detect(iq,searchLength,sampleRate).decoded:findLockedP1(p1Decoder,iq,searchLength,lockedP1);
		if(p1==null){p1Missing(System.nanoTime());return;}
		p1MissingSince=0;
		float[] p1Plot=Dvbt2P1Decoder.differentialPoints(p1.points);
		if(!p1.fftMode.startsWith("32K") || p1.preamble!=0){view=new View("Currently supports 32K SISO",p1.fftMode,"--","--","--",p1Plot,new float[0],new float[0]);return;}
		View previous=view;if(scan)view=new View("Reading L1 signalling",p1.fftMode,previous.guard,previous.modulation,previous.rate,p1Plot,previous.p2,previous.data);
		int signallingLength=Math.min(searchLength,(int)Math.ceil((p1.baseSampleStart+60000)*(double)sampleRate/BASE)*2);
		Dvbt2P2Decoder.Result p2=!scan&&lockedP2!=null?lockedP2:new Dvbt2P2Decoder().decode(iq,signallingLength,sampleRate,p1);
		if(p2==null||!p2.l1PostValid){syncQuality=0;view=new View("Waiting for L1-post",p1.fftMode,previous.guard,previous.modulation,previous.rate,p1Plot,previous.p2,previous.data);return;}
		lockedP2=p2;
		if(p2.plpType!=1 || p2.timeIlType!=0){view=new View("PLP layout not yet supported",p1.fftMode,"--","--","--",p1Plot,new float[0],new float[0]);return;}
		if(p2.plpFec<0||p2.plpFec>1||p2.plpMod<0||p2.plpMod>3||p2.plpCodeRate<0||p2.plpCodeRate>(p2.plpFec==0?7:5)||p2.dynamicNumBlocks<=0||p2.guard<0||p2.guard>6)
			throw new IllegalArgumentException("unsupported FEC signalling");
		lockedP1=p1;lockedP2=p2;
		int fft=32768,guard=p2.guardSamples;
		int available=(int)(iq.length/2*BASE/sampleRate),expected=p1.baseSampleStart+1506,best=expected;
		int firstPrefix=Math.max(0,expected-3000),lastPrefix=Math.min(available-fft-guard,expected+3000);
		if(lastPrefix<firstPrefix)throw new IllegalArgumentException("incomplete frame");
		float[][] samples=resample(iq,firstPrefix,lastPrefix-firstPrefix+fft+guard);
		double score=-1,cfo=0;
		for(int prefix=firstPrefix;prefix<=lastPrefix;prefix+=4){double cr=0,ci=0,e1=0,e2=0;int local=prefix-firstPrefix;
			for(int i=0;i<guard;i+=Math.max(1,guard/512)){double a=samples[0][local+i],b=samples[1][local+i],c=samples[0][local+i+fft],d=samples[1][local+i+fft];cr+=a*c+b*d;ci+=b*c-a*d;e1+=a*a+b*b;e2+=c*c+d*d;}
			double q=Math.hypot(cr,ci)/Math.max(1e-12,Math.sqrt(e1*e2));if(q>score){score=q;best=prefix;cfo=-Math.atan2(ci,cr)/(2*Math.PI);}}
		syncQuality=100*Math.max(0,Math.min(1,score));
		if(best+guard+(p2.numDataSymbols+1)*(fft+guard)>available)throw new IllegalArgumentException("incomplete frame");
		if(pilotMap==null||pilotParameters!=p2){pilotMap=new Dvbt2PilotMap(5,p2.extended,p2.pilotPattern,p2.guard,p2.papr==2||p2.papr==3);pilotParameters=p2;}
		Dvbt2PilotMap pilots=pilotMap;
		int carriers=p2.extended?27841:27265,left=(fft-carriers)/2+1,shift=p2.carrierShift;
		int blockSize=(p2.plpFec==0?16200:64800)/(2*(p2.plpMod+1)),wanted=Math.multiplyExact(p2.dynamicNumBlocks,blockSize);
		int skip=1840+p2.l1PostSize+p2.dynamicStart;if(skip<0||wanted<=0)throw new IllegalArgumentException("invalid PLP cells");
		if(plpPlan==null||planParameters!=p2||planSkip!=skip){plpPlan=new Dvbt2PlpConstellation.Plan(p2.plpFec==0,p2.plpMod,p2.plpRotation!=0,p2.dynamicNumBlocks,p2.timeIlLength,skip);planParameters=p2;planSkip=skip;}
		Dvbt2PlpConstellation plpPlot=new Dvbt2PlpConstellation(plpPlan);
		int out=0;float[] p2Plot=new float[0];
		final int bestPrefix=best;final double correction=cfo;
		for(int first=0;first<=p2.numDataSymbols&&!plpPlot.complete();first+=parallelism){
			if(closed)return;
			List<Callable<Dvbt2SymbolEqualizer.Cells>> jobs=new ArrayList<Callable<Dvbt2SymbolEqualizer.Cells>>();
			for(int l=first;l<Math.min(first+parallelism,p2.numDataSymbols+1);l++){
				final int symbol=l;
				jobs.add(()->decodeSymbol(iq,bestPrefix+guard+symbol*(fft+guard),fft,correction,carriers,left,shift,pilots,symbol,p2.numDataSymbols+1));
			}
			List<Dvbt2SymbolEqualizer.Cells> result=runJobs(jobs);
			for(int j=0;j<result.size()&&!plpPlot.complete();j++){
				Dvbt2SymbolEqualizer.Cells cells=result.get(j);
				if(first+j==0)p2Plot=l1PostPreview(cells.real,cells.imag,p2.l1PostSize);
				plpPlot.accept(out,cells.real,cells.imag);out+=cells.real.length;
			}
		}
		float[] dataPlot=plpPlot.points();
		String[] rates={"1/2","3/5","2/3","3/4","4/5","5/6","1/3","2/5"},mods={"QPSK","16-QAM","64-QAM","256-QAM"},guards={"1/32","1/16","1/8","1/4","1/128","19/128","19/256"};
		String rate=p2.plpCodeRate>=0&&p2.plpCodeRate<rates.length?rates[p2.plpCodeRate]:"--",mod=p2.plpMod>=0&&p2.plpMod<mods.length?mods[p2.plpMod]:"--";
		view=new View("Constellation tracking",p1.fftMode,guards[p2.guard],mod,rate,p1Plot,p2Plot,dataPlot);
	}
	private void p1Missing(long now){
		syncQuality=0;
		View previous=view;
		if(p1MissingSince==0)p1MissingSince=now;
		if((lockedP2!=null||previous.data.length>0)&&now-p1MissingSince<P1_HOLD_NANOS){
			// These are the last known points, not a measurement of the current signal.
			view=new View("P1 missing; retrying (last constellation)",previous.fft,previous.guard,previous.modulation,previous.rate,previous.p1,previous.p2,previous.data);
		}else{
			lockedP1=null;lockedP2=null;
			view=new View("Searching P1","--","--","--","--",new float[0],new float[0],new float[0]);
		}
	}
	private Dvbt2SymbolEqualizer.Cells decodeSymbol(byte[] iq,int start,int fft,double cfo,int carriers,int left,int shift,Dvbt2PilotMap pilots,int symbol,int totalSymbols){
		if(closed||Thread.currentThread().isInterrupted())throw new CancellationException();
		double[] re=new double[fft],im=new double[fft];float[][] symbolSamples=resample(iq,start,fft);
		double step=-2*Math.PI*cfo/fft,stepR=Math.cos(step),stepI=Math.sin(step),wr=1,wi=0;
		for(int i=0;i<fft;i++){double a=symbolSamples[0][i],b=symbolSamples[1][i];re[i]=a*wr-b*wi;im[i]=a*wi+b*wr;double next=wr*stepR-wi*stepI;wi=wr*stepI+wi*stepR;wr=next;}
		fft(re,im);float[] cr=new float[carriers],ci=new float[carriers];for(int k=0;k<carriers;k++){int bin=(left+k+fft/2+shift)&(fft-1);cr[k]=(float)re[bin];ci[k]=(float)im[bin];}
		return Dvbt2SymbolEqualizer.equalize(pilots,5,symbol,totalSymbols,cr,ci,0.01f);
	}
	private <T> List<T> runJobs(List<Callable<T>> jobs){
		try{
			List<T> results=new ArrayList<T>(jobs.size());
			if(pool==null){for(Callable<T> job:jobs)results.add(job.call());}
			else {for(Future<T> future:pool.invokeAll(jobs))results.add(future.get());}
			return results;
		}catch(InterruptedException e){Thread.currentThread().interrupt();throw new CancellationException();}
		catch(ExecutionException e){Throwable cause=e.getCause();if(cause instanceof RuntimeException)throw (RuntimeException)cause;throw new IllegalStateException("DVB-T2 worker failed",cause);}
		catch(RuntimeException e){throw e;}
		catch(Exception e){throw new IllegalStateException("DVB-T2 worker failed",e);}
	}
	private Dvbt2P1Decoder.Decoded findLockedP1(Dvbt2P1Decoder decoder,byte[] iq,int searchLength,Dvbt2P1Decoder.Decoded known){
		// Small overlapping windows avoid allocating several full-length double
		// arrays when the previously verified P1 is already near the start.
		int window=((int)Math.ceil(sampleRate*.05))*2, overlap=((int)Math.ceil(sampleRate*.005))*2;
		int stride=window-overlap;
		for(int first=0;first<searchLength;first+=stride*parallelism){
			List<Callable<Dvbt2P1Decoder.Decoded>> jobs=new ArrayList<Callable<Dvbt2P1Decoder.Decoded>>();
			for(int offset=first;offset<searchLength&&offset<first+stride*parallelism;offset+=stride){
				final int start=offset,end=Math.min(searchLength,offset+window);if(end-start<8192)break;
				jobs.add(()->{byte[] section=java.util.Arrays.copyOfRange(iq,start,end);
					Dvbt2P1Decoder.Decoded found=decoder.synchronize(section,section.length,sampleRate,known).decoded;
					if(found==null)return null;int baseOffset=(int)Math.round((start/2d)*BASE/sampleRate);
					return new Dvbt2P1Decoder.Decoded(found.preamble,found.s2,found.fftMode,found.baseSampleStart+baseOffset,found.carrierShift,found.points);});
			}
			for(Dvbt2P1Decoder.Decoded found:runJobs(jobs))if(found!=null)return found;
		}
		return decoder.synchronize(iq,searchLength,sampleRate,known).decoded;
	}
	private static float[] l1PostPreview(float[] re,float[] im,int size){
		if(size<=0||1840L+size>re.length||im.length!=re.length)return new float[0];
		double real2=0,imag2=0;for(int i=0;i<1840;i++){real2+=re[i]*re[i]-im[i]*im[i];imag2+=2*re[i]*im[i];}
		double angle=-.5*Math.atan2(imag2,real2),cos=Math.cos(angle),sin=Math.sin(angle);int count=Math.min(3000,size);float[] points=new float[count*2];
		for(int i=0;i<count;i++){int index=1840+(int)((long)i*size/count);points[2*i]=(float)(re[index]*cos-im[index]*sin);points[2*i+1]=(float)(re[index]*sin+im[index]*cos);}return points;
	}
	private static double[][] resampleKernels(){int half=RESAMPLE_TAPS/2;double[][] kernels=new double[RESAMPLE_PHASES][RESAMPLE_TAPS];for(int p=0;p<RESAMPLE_PHASES;p++){double f=p/(double)RESAMPLE_PHASES,sum=0;for(int t=0;t<RESAMPLE_TAPS;t++){double d=f-(t-half+1),x=Math.PI*.97*d,sinc=Math.abs(x)<1e-12?.97:.97*Math.sin(x)/x,pos=Math.abs(d)/half,window=pos>=1?0:.42+.5*Math.cos(Math.PI*pos)+.08*Math.cos(2*Math.PI*pos);kernels[p][t]=sinc*window;sum+=kernels[p][t];}for(int t=0;t<RESAMPLE_TAPS;t++)kernels[p][t]/=sum;}return kernels;}
	private float[][] resample(byte[] iq,int start,int count){int half=RESAMPLE_TAPS/2;float[][] out={new float[count],new float[count]};double step=sampleRate/BASE;int total=iq.length/2;for(int n=0;n<count;n++){double pos=(start+(long)n)*step;int center=(int)pos,phase=(int)Math.round((pos-center)*RESAMPLE_PHASES);if(phase==RESAMPLE_PHASES){phase=0;center++;}double r=0,im=0;double[] weights=RESAMPLE_KERNELS[phase];int first=center-half+1;
			if(first>=0&&first+RESAMPLE_TAPS<=total){int index=first*2;for(int t=0;t<RESAMPLE_TAPS;t++,index+=2){double w=weights[t];r+=iq[index]*w;im+=iq[index+1]*w;}out[0][n]=(float)(r/128);out[1][n]=(float)(im/128);}
			else{double sum=0;for(int t=0;t<RESAMPLE_TAPS;t++){int k=first+t;if(k<0||k>=total)continue;double w=weights[t];r+=iq[2*k]*w;im+=iq[2*k+1]*w;sum+=w;}out[0][n]=(float)(r/(128*sum));out[1][n]=(float)(im/(128*sum));}}
		return out;}
	private static void fft(double[] r,double[] im){int n=r.length;for(int i=1,j=0;i<n;i++){int b=n>>1;for(;(j&b)!=0;b>>=1)j^=b;j^=b;if(i<j){double x=r[i];r[i]=r[j];r[j]=x;x=im[i];im[i]=im[j];im[j]=x;}}for(int len=2;len<=n;len<<=1){double angle=-2*Math.PI/len,cr=Math.cos(angle),ci=Math.sin(angle);for(int k=0;k<n;k+=len){double wr=1,wi=0;for(int j=0;j<len/2;j++){int a=k+j,b=a+len/2;double br=r[b]*wr-im[b]*wi,bi=r[b]*wi+im[b]*wr;r[b]=r[a]-br;im[b]=im[a]-bi;r[a]+=br;im[a]+=bi;double next=wr*cr-wi*ci;wi=wr*ci+wi*cr;wr=next;}}}}
	@Override public synchronized void close(){closed=true;if(worker!=null)worker.interrupt();if(pool!=null)pool.shutdownNow();}
}
