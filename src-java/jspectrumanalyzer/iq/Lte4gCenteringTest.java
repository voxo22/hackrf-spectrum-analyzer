// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Real recording: discover an off-center carrier and feed the centered IQ to LTE 4G. */
public final class Lte4gCenteringTest {
	public static void main(String[] args) throws Exception {
		CountDownLatch done=new CountDownLatch(1); Map<Integer,LteSignalAnalyzer.Candidate> cells=new LinkedHashMap<Integer,LteSignalAnalyzer.Candidate>();
		AtomicReference<Lte4gMultiCell.Update> last=new AtomicReference<Lte4gMultiCell.Update>();
		try(IQReplayFile replay=IQReplayFile.open(new File(args[0])); Lte4gMultiCell decoder=new Lte4gMultiCell(update -> {
			synchronized(cells) {
				last.set(update); int pci=update.result.found.pci;
				LteSignalAnalyzer.Candidate c=Lte4gMultiCell.merge(cells.get(pci),update); if(c!=null) cells.put(pci,c);
				LteSignalAnalyzer.Candidate a=cells.get(450),b=cells.get(458);
				if(a!=null && b!=null && a.sib1.valid && b.sib1.valid) done.countDown();
			}
		})) {
			int fs=replay.getSampleRateHz(); long center=replay.getCenterFrequencyHz(); replay.seekMillis(1000);
			byte[] iq=new byte[fs/5*2]; replay.readLoopedSigned(iq);
			for(int offset=0;offset<iq.length;offset+=65536) {
				int n=Math.min(65536,iq.length-offset); byte[] chunk=new byte[n]; System.arraycopy(iq,offset,chunk,0,n); decoder.offer(center,fs,chunk,n);
			}
			if(!done.await(120,TimeUnit.SECONDS)) throw new AssertionError("missing shifted PCI/MIB/SIB1: "+cells.keySet());
			double shift=decoder.correction(center,fs); if(Math.abs(shift+200000)>1000) throw new AssertionError("wrong carrier shift: "+shift);
			synchronized(cells) { for(int pci:new int[] {450,458}) {
				LteSignalAnalyzer.Candidate c=cells.get(pci); double total=c.cfoHz+c.carrierOffsetHz;
				if(Math.abs(total+200000)>25000) throw new AssertionError("wrong displayed CFO for "+pci+": "+total);
			} }
			byte[] recent=java.util.Arrays.copyOfRange(iq,iq.length-fs/10,iq.length);
			byte[] centered=Lte4gMultiCell.center(recent,fs,shift);
			LteSignalAnalyzer.Result legacy=new LteSignalAnalyzer().analyze(centered,centered.length,fs);
			boolean legacyDetected=false; for(LteSignalAnalyzer.Candidate c:legacy.candidates) if(c.pci==450 && c.mib.valid) legacyDetected=true;
			if(!legacyDetected) throw new AssertionError("original LTE 4G decoder did not acquire centered PCI 450");
			Lte4gMultiCell.Update previous=last.get(); decoder.offer(center+100000,fs,new byte[2],2);
			if(decoder.isCurrent(previous) || decoder.correction(center+100000,fs)!=0) throw new AssertionError("shift retained after retune");
			System.out.println("Centered -200 kHz: PCI 450/458 with MIB and SIB1; original LTE 4G acquired PCI 450");
		}
	}
}
