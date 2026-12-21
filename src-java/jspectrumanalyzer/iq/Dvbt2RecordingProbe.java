package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** Diagnostic probe for unsigned 8-bit, stereo 10 MS/s IQ WAV recordings. */
public final class Dvbt2RecordingProbe {
	public static void main(String[] args) throws Exception {
		if(args.length!=1)throw new IllegalArgumentException("WAV path");
		try(RandomAccessFile file=new RandomAccessFile(args[0],"r")) {
			byte[] header=new byte[44];file.readFully(header);
			if(header[0]!='R'||header[1]!='I'||header[2]!='F'||header[3]!='F'||header[34]!=8)throw new IllegalArgumentException("Expected 8-bit PCM WAV");
			int rate=(header[24]&255)|((header[25]&255)<<8)|((header[26]&255)<<16)|((header[27]&255)<<24);
			byte[] samples=new byte[4_000_000];int n=file.read(samples);if(n<8192)throw new IllegalArgumentException("Short recording");
			for(int i=0;i<n;i++)samples[i]=(byte)((samples[i]&255)-128);
			Dvbt2P1Decoder.Result p1=new Dvbt2P1Decoder().detect(samples,n,rate);
			System.out.println("rate="+rate+" peaks="+p1.samplePositions.length+" state="+p1.state);
			if(p1.decoded!=null){System.out.println("P1 FFT="+p1.decoded.fftMode+" S1="+p1.decoded.preamble+" S2="+p1.decoded.s2);
				Dvbt2P2Decoder.Result p2=new Dvbt2P2Decoder().decode(samples,n,rate,p1.decoded);
				if(p2!=null)System.out.println("P2 L1-post="+p2.l1PostValid+" PLP="+p2.plpId+" type="+p2.plpType+" count="+p2.numPlp+" mod="+p2.plpMod+" rate="+p2.plpCodeRate+" blocks="+p2.dynamicNumBlocks+" start="+p2.dynamicStart
						+" FFT="+p2.fftMode+" guard="+p2.guard+" PP="+(p2.pilotPattern+1)+" extended="+p2.extended+" dataSymbols="+p2.numDataSymbols+" fec="+p2.plpFec+" rotation="+p2.plpRotation+" TI="+p2.timeIlLength+" TItype="+p2.timeIlType+" PAPR="+p2.papr+" postCells="+p2.l1PostSize);
			}
		}
	}
}
