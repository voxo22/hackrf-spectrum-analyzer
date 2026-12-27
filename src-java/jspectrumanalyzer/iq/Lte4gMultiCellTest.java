// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises the LTE 4G bridge using an IQ recording and two expected PCIs. */
public final class Lte4gMultiCellTest {
	public static void main(String[] args) throws Exception {
		int first=Integer.parseInt(args[1]),second=Integer.parseInt(args[2]);
		CountDownLatch done=new CountDownLatch(1); Map<Integer,LteSignalAnalyzer.Candidate> cells=new LinkedHashMap<Integer,LteSignalAnalyzer.Candidate>();
		AtomicReference<Lte4gMultiCell.Update> last=new AtomicReference<Lte4gMultiCell.Update>();
		try(IQReplayFile replay=IQReplayFile.open(new File(args[0])); Lte4gMultiCell decoder=new Lte4gMultiCell(update -> {
			last.set(update); synchronized(cells) {
				int pci=update.result.found.pci; LteSignalAnalyzer.Candidate c=Lte4gMultiCell.merge(cells.get(pci),update); if(c!=null) cells.put(pci,c);
				LteSignalAnalyzer.Candidate a=cells.get(first),b=cells.get(second);
				if(a!=null && b!=null && a.mib.valid && b.mib.valid && a.sib1.valid && b.sib1.valid) done.countDown();
			}
		})) {
			int fs=replay.getSampleRateHz(); long center=replay.getCenterFrequencyHz(); byte[] iq=new byte[fs/5*2]; replay.readLoopedSigned(iq);
			for(int offset=0;offset<iq.length;offset+=65536) {
				int n=Math.min(65536,iq.length-offset); byte[] chunk=new byte[n]; System.arraycopy(iq,offset,chunk,0,n); decoder.offer(center,fs,chunk,n);
			}
			decoder.discontinuity();
			if(!done.await(75,TimeUnit.SECONDS)) throw new AssertionError("missing PCI/MIB/SIB1: "+cells.keySet());
			synchronized(cells) {
				for(int pci:new int[]{first,second}) { LteSignalAnalyzer.Candidate c=cells.get(pci);
					if(args.length>3 && (!c.sib1.plmns.contains("216-01") || !c.sib1.plmns.contains("216-30"))) throw new AssertionError("missing shared PLMN for PCI "+pci);
					if(!Double.isNaN(c.correlation)) throw new AssertionError("invented PSS quality");
				}
				LteSignalAnalyzer.Candidate existing=cells.get(last.get().result.found.pci);
				existing.load=new LteSignalAnalyzer.LoadData(true,1,2,1,50);
				if(Lte4gMultiCell.merge(existing,last.get()).load.percent!=50) throw new AssertionError("existing LTE 4G measurements lost");
			}
			Lte4gMultiCell.Update old=last.get(); decoder.offer(center+100000,fs,new byte[2],2);
			if(decoder.isCurrent(old)) throw new AssertionError("stale result after retune");
			System.out.println("LTE 4G multi-cell bridge decoded PCI "+first+" and "+second+" with MIB and SIB1");
		}
	}
}
