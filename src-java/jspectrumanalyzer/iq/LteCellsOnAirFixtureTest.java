// SPDX-License-Identifier: GPL-3.0-or-later
package jspectrumanalyzer.iq;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;


public final class LteCellsOnAirFixtureTest {
	public static void main(String[] args) throws Exception {
		byte[] bytes=Files.readAllBytes(Paths.get(args[0])); ByteBuffer buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		float[] x=new float[bytes.length/4]; for(int i=0;i<x.length;i++) x[i]=buffer.getFloat();
		int scene=args.length>1 ? Integer.parseInt(args[1]) : 2; boolean wide=scene==1; int rate=scene==0 ? 15360000 : wide ? 7680000 : 1920000;
		boolean impaired=args.length>2 && "impaired".equals(args[2]);
		if(impaired) { LteCellsDsp.mixDown(x,x.length/2,-7300,rate,0); double power=0; for(float v:x) power+=(double)v*v; power/=x.length;
			java.util.Random random=new java.util.Random(91); double sigma=Math.sqrt(power/Math.pow(10,15.0/10)); for(int i=0;i<x.length;i++) x[i]+=(float)(random.nextGaussian()*sigma); }
		LteCellsSearch.Options opts=new LteCellsSearch.Options(); opts.maxCfoHz=impaired ? 25000 : 0; opts.maxCells=2;
		List<LteCellsSearch.Result> results=LteCellsSearch.search(x,rate,0,opts);
		for(LteCellsSearch.Result r:results) if(r.found.pci==(scene==0 ? 123 : wide ? 301 : 7) && r.mib.ok && r.mib.nRb==(scene==0 ? 50 : wide ? 25 : 6) && r.mib.ports==(scene==0 ? 2 : wide ? 4 : 1)) {
			boolean s1=false,s2=false,s3=false,s4=false,s5=false;
			for(LteCellsReceiver.SiMessage si:r.si) {
				LteCellsAsn.Sib1 sib=LteCellsAsn.parseSib1(si.bits);
				if(sib!=null && sib.cellId==(scene==0 ? (54321<<8)|2 : wide ? (7001<<8)|1 : 99<<8) && sib.tac==0x1a2b+scene && sib.band==(scene==0 ? 20 : wide ? 3 : 8)) s1=true;
				LteCellsAsn.Si message=LteCellsAsn.parseSi(si.bits); if(message!=null) { s2|=message.sib2!=null; s3|=message.sib3!=null; s4|=message.sib4!=null; s5|=message.sib5!=null; }
			}
			if(s1 && s2 && s3 && s4 && s5) { System.out.println("LTE IQ fixture test passed (SIB1-5)"); return; }
			throw new AssertionError("cell: SIBs="+s1+","+s2+","+s3+","+s4+","+s5+"; SI="+r.si.size()+", DCI="+r.dciSeen+", TB failed="+r.tbFail);
		}
		throw new AssertionError("LTE cell not found; candidates="+results.size());
	}
}
