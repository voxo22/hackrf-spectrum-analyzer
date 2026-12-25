package jspectrumanalyzer.iq;

import java.io.File;

/** Verify P2 acquisition with offsets on both sides of the P1 bin boundary. */
public final class Dvbt2FrequencyOffsetRecordingTest {
	public static void main(String[] args) throws Exception {
		byte[] original=new byte[4_000_000];
		try(IQReplayFile file=IQReplayFile.open(new File(args[0]))){file.readLoopedSigned(original);}
		for(int extra:new int[]{-12,0,12}){
			byte[] iq=new byte[original.length];double step=2*Math.PI*extra*(64_000_000d/7/32768)/10_000_000d;
			for(int n=0;n<iq.length/2;n++){double c=Math.cos(step*n),s=Math.sin(step*n),r=original[n*2]*.7,i=original[n*2+1]*.7;iq[n*2]=(byte)Math.round(r*c-i*s);iq[n*2+1]=(byte)Math.round(r*s+i*c);}
			Dvbt2P1Decoder.Decoded p1=new Dvbt2P1Decoder().detect(iq,iq.length,10_000_000).decoded;
			if(p1==null)throw new AssertionError("P1 offset "+extra);
			Dvbt2P2Decoder.Result p2=new Dvbt2P2Decoder().decode(iq,iq.length,10_000_000,p1);
			if(p2==null||!p2.l1PostValid||p2.carrierShift!=6+extra)throw new AssertionError("P2 offset "+extra+" shift "+(p2==null?"none":p2.carrierShift));
			System.out.println("DVB-T2 P2 offset "+p2.carrierShift+" bins OK");
		}
	}
}
