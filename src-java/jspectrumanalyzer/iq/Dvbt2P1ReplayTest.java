package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** P1 lock and invalid-signal checks against separate windows of recorded IQ. */
public final class Dvbt2P1ReplayTest {
	public static void main(String[] args) throws Exception {
		byte[] iq=new byte[4_700_000];
		try(RandomAccessFile file=new RandomAccessFile(args[0],"r")){
			for(int window=0;window<4;window++){
				file.seek(44L+window*10_000_000L);file.readFully(iq);
				for(int i=0;i<iq.length;i++)iq[i]^=(byte)0x80;
				Dvbt2P1Decoder.Decoded p1=new Dvbt2P1Decoder().detect(iq,iq.length,10_000_000).decoded;
				if(p1==null||!p1.fftMode.startsWith("32K")||p1.points.length==0)
					throw new AssertionError("P1 lock failed in window "+window);
				System.out.println("P1 "+window+": "+p1.fftMode+" S1="+p1.preamble+" S2="+p1.s2+" start="+p1.baseSampleStart+" shift="+p1.carrierShift);
			}
		}
		java.util.Arrays.fill(iq,(byte)0);
		if(new Dvbt2P1Decoder().detect(iq,iq.length,10_000_000).decoded!=null)throw new AssertionError("P1 false lock on silence");
		System.out.println("DVB-T2 P1 replay and silence OK");
	}
}
