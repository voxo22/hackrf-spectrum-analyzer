package jspectrumanalyzer.iq;

import java.io.File;

/** End-to-end replay of a 16-bit, frequency-offset, multi-PLP recording. */
public final class Dvbt2OffsetRecordingTest {
	public static void main(String[] args) throws Exception {
		try (IQReplayFile file=IQReplayFile.open(new File(args[0])); Dvbt2Receiver receiver=new Dvbt2Receiver(10_000_000)) {
			byte[] iq=new byte[10_000_000];file.readLoopedSigned(iq);receiver.offer(iq,iq.length);
			long deadline=System.nanoTime()+60_000_000_000L;float[] previous=null;Dvbt2P2Decoder.Result first=null;
			while(System.nanoTime()<deadline){
				Dvbt2Receiver.View v=receiver.view();Dvbt2P2Decoder.Result p=receiver.parameters();
				if("Constellation tracking".equals(v.state)&&p!=null&&v.data.length>0&&v.data!=previous){
					if(p.carrierShift!=6||p.numPlp!=2||p.plpMod!=2||v.p1.length==0||v.p2.length==0)throw new AssertionError("incorrect signalling or missing plots");
					double a=p.plpRotation!=0?Math.toRadians(8.6):0,c=Math.cos(a),s=Math.sin(a),energy=0,error=0;
					for(int i=0;i<v.data.length;i+=2){double re=v.data[i]*c+v.data[i+1]*s,im=v.data[i+1]*c-v.data[i]*s;for(double x:new double[]{re,im}){double nearest=Math.max(-7,Math.min(7,2*Math.rint((x*Math.sqrt(42)-1)/2)+1))/Math.sqrt(42);energy+=x*x;error+=(x-nearest)*(x-nearest);}}
					double mer=10*Math.log10(energy/error);System.out.printf(java.util.Locale.US,"offset=%d PLPs=%d PLP MER=%.1f dB%n",p.carrierShift,p.numPlp,mer);if(mer<15)throw new AssertionError("PLP constellation MER");
					if(first!=null){if(first!=p)throw new AssertionError("signalling was needlessly replaced");return;}
					first=p;previous=v.data;receiver.offer(iq,iq.length);
				}
				Thread.sleep(50);
			}
			throw new AssertionError("DVB-T2 replay: "+receiver.view().state);
		}
	}
}
