package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** Probe P1 tracking at different offsets in a recorded IQ stream. */
public final class Dvbt2P1WindowTest {
	public static void main(String[] args) throws Exception {
		int rate=10_000_000,steps=args.length>1?Integer.parseInt(args[1]):20,misses=0;
		byte[] iq=new byte[4_700_000];
		try(RandomAccessFile file=new RandomAccessFile(args[0],"r")){
			Dvbt2P1Decoder decoder=new Dvbt2P1Decoder();Dvbt2P1Decoder.Decoded known=null;
			for(int step=0;step<steps;step++){
				file.seek(44L+step*1_000_000L);file.readFully(iq);for(int i=0;i<iq.length;i++)iq[i]^=(byte)0x80;
				Dvbt2P1Decoder.Result result=known==null?decoder.detect(iq,iq.length,rate):decoder.synchronize(iq,iq.length,rate,known);
				if(result.decoded==null){misses++;System.out.println("P1 miss at offset "+(step*50)+" ms; candidates="+result.samplePositions.length);}
				else known=result.decoded;
			}
		}
		System.out.println("P1 misses: "+misses+" / "+steps);
	}
}
