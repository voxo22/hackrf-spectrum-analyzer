// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.function.Consumer;

/** Additional co-channel cell discovery for the existing LTE 4G analyzer. */
final class Lte4gMultiCell implements AutoCloseable {
	static final class Update {
		final long generation,center; final int rate; final double offsetHz; final LteCellsSearch.Result result;
		Update(long generation,long center,int rate,double offsetHz,LteCellsSearch.Result result) {
			this.generation=generation; this.center=center; this.rate=rate; this.offsetHz=offsetHz; this.result=result;
		}
	}
	private final Consumer<Update> listener;
	private long center=Long.MIN_VALUE,generation; private int rate,used; private float[] capture;
	private boolean busy,closed,locked; private double offsetHz; private int misses;
	Lte4gMultiCell(Consumer<Update> listener) { this.listener=listener; }
	synchronized void offer(long centerHz,int sampleRate,byte[] iq,int length) {
		if(closed || iq==null || sampleRate<=0) return;
		if(center!=centerHz || rate!=sampleRate) { center=centerHz; rate=sampleRate; generation++; used=0; capture=null; locked=false; offsetHz=0; misses=0; }
		if(sampleRate<1_919_999) return;
		if(busy) return;
		int want=(sampleRate/5)*2; if(capture==null) capture=new float[want];
		int n=Math.min(Math.min(length,iq.length)&~1,want-used);
		for(int i=0;i<n;i++) capture[used+i]=iq[i]/128f;
		used+=n; if(used<want) return;
		final float[] block=capture; capture=null; used=0; busy=true;
		final long gen=generation, frequency=center; final int fs=rate; final boolean hadLock=locked; final double shift=offsetHz;
		Thread worker=new Thread(() -> run(block,frequency,fs,gen,hadLock,shift),"LTE 4G multi-cell discovery");
		worker.setDaemon(true); worker.setPriority(Thread.MIN_PRIORITY); worker.start();
	}
	private void run(float[] block,long frequency,int fs,long gen,boolean hadLock,double shift) {
		try {
			if(hadLock) {
				LteCellsSearch.Options options=new LteCellsSearch.Options();
				List<LteCellsSearch.Result> results=LteCellsSearch.search(block,fs,shift,options,r -> publish(gen,frequency,fs,shift,r));
				boolean valid=false; for(LteCellsSearch.Result result:results) { if(result.mib.ok) valid=true; publish(gen,frequency,fs,shift,result); }
				synchronized(this) { if(isCurrent(gen,frequency,fs)) { if(valid) misses=0; else if(++misses>=3) { locked=false; offsetHz=0; misses=0; } } }
			} else {
				discoverNearby(block,frequency,fs,gen);
				if(isCurrent(gen,frequency,fs) && !hasLock(gen))
					LteCellsWideSearch.search(block,frequency,0,fs,false,()->!isCurrent(gen,frequency,fs) || hasLock(gen),
							found -> { for(LteCellsSearch.Result r:found.cells) publish(gen,frequency,fs,found.offsetHz,r); });
			}
		} catch(RuntimeException ex) { System.err.println("LTE 4G multi-cell discovery: "+ex); }
		finally { synchronized(this) { busy=false; } }
	}
	private void discoverNearby(float[] block,long frequency,int fs,long gen) {
		double origin=frequency>0 ? Math.floor(frequency/100000.0+0.5)*100000-frequency : 0;
		searchAt(block,frequency,fs,gen,origin);
		if(!isCurrent(gen,frequency,fs) || hasLock(gen)) return;
		List<Double> offsets=new ArrayList<Double>(); double limit=fs/2.0-700000;
		for(int k=-6;k<=6;k++) if(k!=0 && Math.abs(origin+k*100000)<limit) offsets.add(origin+k*100000);
		double[] grid=new double[offsets.size()]; for(int i=0;i<grid.length;i++) grid[i]=offsets.get(i);
		List<LteCellsSync.PssProbe> probes=LteCellsSync.pssProbe(block,fs,grid,25000,10f);
		Collections.sort(probes,(a,b)->Float.compare(b.db,a.db));
		for(int i=0;i<Math.min(3,probes.size());i++) {
			if(!isCurrent(gen,frequency,fs) || hasLock(gen)) return;
			searchAt(block,frequency,fs,gen,probes.get(i).offsetHz);
		}
	}
	private void searchAt(float[] block,long frequency,int fs,long gen,double shift) {
		LteCellsSearch.Options options=new LteCellsSearch.Options();
		List<LteCellsSearch.Result> results=LteCellsSearch.search(block,fs,shift,options,r -> publish(gen,frequency,fs,shift,r));
		for(LteCellsSearch.Result result:results) publish(gen,frequency,fs,shift,result);
	}
	private void publish(long gen,long frequency,int fs,double shift,LteCellsSearch.Result result) {
		synchronized(this) {
			if(!result.mib.ok || !isCurrent(gen,frequency,fs)) return;
			if(locked && Math.abs(offsetHz-shift)>50_000) return;
			locked=true; offsetHz=shift;
		}
		listener.accept(new Update(gen,frequency,fs,shift,result));
	}
	private synchronized boolean hasLock(long gen) { return generation==gen && locked; }
	synchronized double correction(long frequency,int fs) { return !closed && locked && center==frequency && rate==fs ? offsetHz : 0; }
	synchronized boolean isInputCurrent(long frequency,int fs) { return !closed && center==frequency && rate==fs; }
	synchronized boolean isCurrent(Update update) { return isCurrent(update.generation,update.center,update.rate); }
	private synchronized boolean isCurrent(long gen,long frequency,int fs) { return !closed && generation==gen && center==frequency && rate==fs; }
	synchronized void discontinuity() { used=0; capture=null; }
	@Override public synchronized void close() { closed=true; generation++; capture=null; }
	static byte[] center(byte[] iq,int sampleRate,double shift) {
		if(shift==0) return iq;
		byte[] result=new byte[iq.length]; new IQFrequencyShifter(sampleRate,shift).process(iq,iq.length,result); return result;
	}

	/** Keep existing LTE 4G measurements; add only verified MIB and SIB1 data. */
	static LteSignalAnalyzer.Candidate merge(LteSignalAnalyzer.Candidate old,Update update) {
		LteCellsSearch.Result r=update.result; if(!r.mib.ok || r.found.pci<0) return old;
		LteSignalAnalyzer.MibData mib=new LteSignalAnalyzer.MibData(true,r.mib.nRb,r.mib.ports,r.mib.sfn,r.mib.phichDur!=0,r.mib.phichRes);
		LteSignalAnalyzer.Candidate cell;
		if(old==null || (!old.mib.valid && Math.abs(old.carrierOffsetHz-update.offsetHz)>50_000)) {
			cell=new LteSignalAnalyzer.Candidate(r.found.pci%3,Double.NaN,-1,1,r.found.pci,Double.NaN,-1,
					r.found.extCp,r.found.tdd,(int)Math.round(r.found.frameStart),-1,mib,
					update.rate*.005*(1+r.found.clockPpm/1e6),r.found.clockPpm,r.found.cfoHz);
			cell.carrierOffsetHz=update.offsetHz;
			if(r.meas.rsrpDb>-190 && Float.isFinite(r.meas.rsrpDb)) cell.rxPowerDbfs=r.meas.rsrpDb;
		} else cell=old.mib.valid ? old : old.withMib(mib);
		for(LteCellsReceiver.SiMessage message:r.si) {
			if(LteCellsAsn.parseSib1(message.bits)==null) continue;
			int[] bits=new int[message.bits.length]; for(int i=0;i<bits.length;i++) bits[i]=message.bits[i];
			LteSignalAnalyzer.Sib1TransportData transport=new LteSignalAnalyzer.Sib1TransportData(true,bits.length,bits,0);
			LteSignalAnalyzer.Sib1Data sib=LteSignalAnalyzer.decodeSib1(transport);
			if(sib.valid) { cell.sib1=sib; cell.sib1Transport=transport; }
		}
		return cell;
	}
}
