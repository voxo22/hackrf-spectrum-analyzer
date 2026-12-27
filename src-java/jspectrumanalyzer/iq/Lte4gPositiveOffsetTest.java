// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;


public final class Lte4gPositiveOffsetTest {
	public static void main(String[] args) throws Exception {
		int rate=7680000; double expected=args.length>1 ? Double.parseDouble(args[1]) : 200000; byte[] data=Files.readAllBytes(Paths.get(args[0])); ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		byte[] iq=new byte[data.length/4]; for(int i=0;i<iq.length;i++) iq[i]=(byte)Math.max(-128,Math.min(127,Math.round(b.getFloat()*128)));
		byte[] shifted=new byte[iq.length]; new IQFrequencyShifter(rate,-expected).process(iq,iq.length,shifted);
		CountDownLatch done=new CountDownLatch(1); AtomicReference<Lte4gMultiCell.Update> result=new AtomicReference<Lte4gMultiCell.Update>();
		try(Lte4gMultiCell decoder=new Lte4gMultiCell(update -> { if(update.result.found.pci==301 && update.result.mib.ok) { result.set(update); done.countDown(); } })) {
			for(int offset=0;offset<shifted.length;offset+=65536) {
				int n=Math.min(65536,shifted.length-offset); byte[] chunk=new byte[n]; System.arraycopy(shifted,offset,chunk,0,n); decoder.offer(1815000000L,rate,chunk,n);
			}
			if(!done.await(90,TimeUnit.SECONDS)) throw new AssertionError("positive offset carrier not detected");
			Lte4gMultiCell.Update update=result.get(); LteSignalAnalyzer.Candidate cell=Lte4gMultiCell.merge(null,update);
			if(Math.abs(update.offsetHz-expected)>1000 || Math.abs(cell.cfoHz+cell.carrierOffsetHz-expected)>25000)
				throw new AssertionError("wrong positive shift: "+update.offsetHz);
			System.out.println("Centered synthetic LTE carrier at "+expected+" Hz");
		}
	}
}
