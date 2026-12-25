package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** Replay smoke test for the 10 MS/s, 8-bit PCM DVB-T2 reference recording. */
public final class Dvbt2ReceiverRecordingTest {
	public static void main(String[] args) throws Exception {
		try(RandomAccessFile file=new RandomAccessFile(args[0],"r");Dvbt2Receiver receiver=new Dvbt2Receiver(10_000_000)) {
			file.seek(44);byte[] iq=new byte[10_000_000];file.readFully(iq);for(int i=0;i<iq.length;i++)iq[i]=(byte)((iq[i]&255)-128);
			receiver.offer(iq,iq.length);long deadline=System.currentTimeMillis()+20000;
			while(System.currentTimeMillis()<deadline){
				if("Constellation tracking".equals(receiver.view().state)){
					Dvbt2Receiver.View view=receiver.view();if(view.p1.length==0||view.p2.length==0||view.data.length==0)throw new AssertionError("missing constellation");
					double p1Real=0,p1Imag=0;for(int i=0;i+1<view.p1.length;i+=2){p1Real+=view.p1[i]*view.p1[i];p1Imag+=view.p1[i+1]*view.p1[i+1];}
					if(p1Real<=p1Imag*2)throw new AssertionError("P1 differential carriers are not aligned");
					System.out.printf(java.util.Locale.US,"P1 horizontal energy %.1f%% %n",100*p1Real/(p1Real+p1Imag));
					if(receiver.parameters().l1PostMod!=3)throw new AssertionError("reference L1-post modulation");
					double l1Error=0,l1Energy=0,l1Norm=Math.sqrt(42);for(float component:view.p2){double nearest=Math.max(-7,Math.min(7,2*Math.rint((component*l1Norm-1)/2)+1));double delta=component-nearest/l1Norm;l1Error+=delta*delta;l1Energy+=component*component;}
					double l1Mer=10*Math.log10(l1Energy/l1Error);if(l1Mer<20)throw new AssertionError("L1-post constellation MER: "+l1Mer);
					System.out.printf(java.util.Locale.US,"L1-post constellation MER %.1f dB%n",l1Mer);
					if(!"256-QAM".equals(view.modulation))throw new AssertionError("reference modulation: "+view.modulation);
					double mer=mer256(view.data,receiver.parameters().plpRotation!=0);if(mer<25)throw new AssertionError("PLP constellation MER: "+mer);
					System.out.printf(java.util.Locale.US,"PLP constellation MER %.1f dB%n",mer);
					System.out.println("DVB-T2 signalling and constellations OK");
					return;}
				Thread.sleep(100);
			}
			throw new AssertionError("DVB-T2 replay: "+receiver.view().state);
		}
	}
	static double mer256(float[] points,boolean rotated){
		double angle=rotated?Math.toRadians(3.576334375):0,cos=Math.cos(angle),sin=Math.sin(angle),error=0,energy=0,normalization=Math.sqrt(170);
		for(int i=0;i+1<points.length;i+=2){double re=points[i]*cos+points[i+1]*sin,im=points[i+1]*cos-points[i]*sin;
			for(double component:new double[]{re,im}){double scaled=component*normalization,nearest=Math.max(-15,Math.min(15,2*Math.rint((scaled-1)/2)+1));double delta=component-nearest/normalization;error+=delta*delta;energy+=component*component;}}
		return 10*Math.log10(energy/error);
	}
}
