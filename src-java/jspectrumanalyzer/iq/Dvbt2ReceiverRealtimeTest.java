package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** Pace recorded IQ at 10 MS/s and report distinct valid constellation updates. */
public final class Dvbt2ReceiverRealtimeTest {
	public static void main(String[] args) throws Exception {
		int seconds=args.length>1?Integer.parseInt(args[1]):5;
		byte[] iq=new byte[1_000_000]; // 50 ms at 10 MS/s
		try(RandomAccessFile file=new RandomAccessFile(args[0],"r");Dvbt2Receiver receiver=new Dvbt2Receiver(10_000_000)){
			file.seek(44);long start=System.nanoTime(),maxOffer=0;float[] last=null;int updates=0,dropouts=0;boolean hadData=false,missing=false;
			for(int chunk=0;chunk<seconds*20;chunk++){
				long due=start+chunk*50_000_000L;
				while(true){long remaining=due-System.nanoTime();if(remaining<=0)break;Thread.sleep(Math.min(20,Math.max(1,remaining/1_000_000L)));}
				file.readFully(iq);for(int i=0;i<iq.length;i++)iq[i]^=(byte)0x80;
				long offerStart=System.nanoTime();receiver.offer(iq,iq.length);maxOffer=Math.max(maxOffer,System.nanoTime()-offerStart);
				if(chunk%20==0)System.out.println("State at "+(chunk/20)+" s: "+receiver.view().state);
				Dvbt2Receiver.View view=receiver.view();float[] data=view.data;
				if(hadData&&data.length==0&&!missing){dropouts++;missing=true;System.out.printf(java.util.Locale.US,"Plots cleared at %.2f s: %s%n",(System.nanoTime()-start)/1e9,view.state);}
				if(data.length>100){hadData=true;if(missing){missing=false;System.out.printf(java.util.Locale.US,"Plots returned at %.2f s: %s%n",(System.nanoTime()-start)/1e9,view.state);}}
				if(data!=null&&data.length>100&&data!=last){
					if(Dvbt2ReceiverRecordingTest.mer256(data,receiver.parameters().plpRotation!=0)<25)throw new AssertionError("degraded PLP constellation");
					last=data;updates++;System.out.printf(java.util.Locale.US,"Update %d at %.2f s%n",updates,(System.nanoTime()-start)/1e9);
				}
			}
			if(updates==0)throw new AssertionError("no constellation updates: "+receiver.view().state);
			System.out.printf(java.util.Locale.US,"%d updates in %.1f s%n",updates,(System.nanoTime()-start)/1e9);
			System.out.printf("Observed plot dropouts: %d%n",dropouts);
			System.out.printf(java.util.Locale.US,"Longest IQ offer: %.2f ms%n",maxOffer/1e6);
		}
	}
}
