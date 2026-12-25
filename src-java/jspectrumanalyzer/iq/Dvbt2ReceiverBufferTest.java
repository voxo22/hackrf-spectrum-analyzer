package jspectrumanalyzer.iq;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Arrays;

/** Input remains bounded and retains the latest contiguous chunks under load. */
public final class Dvbt2ReceiverBufferTest {
	public static void main(String[] args) throws Exception {
		Field busy=Dvbt2Receiver.class.getDeclaredField("busy"),history=Dvbt2Receiver.class.getDeclaredField("history");
		busy.setAccessible(true);history.setAccessible(true);
		byte[] iq=new byte[800_000];
		try(Dvbt2Receiver receiver=new Dvbt2Receiver(8_000_000)){
			for(int i=0;i<10;i++){Arrays.fill(iq,(byte)i);receiver.offer(iq,iq.length);}
			long until=System.currentTimeMillis()+10000;
			while(true){synchronized(receiver){if(busy.getBoolean(receiver))break;}
				if(System.currentTimeMillis()>until)throw new AssertionError("worker did not start");Thread.sleep(1);}
			synchronized(receiver){
				for(int i=10;i<45;i++){Arrays.fill(iq,(byte)i);receiver.offer(iq,iq.length);}
				ArrayDeque<?> queue=(ArrayDeque<?>)history.get(receiver);
				if(queue.size()!=10)throw new AssertionError("unbounded history: "+queue.size());
				int expected=35;
				for(Object chunk:queue){Field data=chunk.getClass().getDeclaredField("data");data.setAccessible(true);
					byte[] bytes=(byte[])data.get(chunk);if(bytes[0]!=(byte)expected||bytes[bytes.length-1]!=(byte)expected)
						throw new AssertionError("lost or overwritten input chunk "+expected);expected++;}
			}
		}
		System.out.println("DVB-T2 bounded input history OK");
	}
}
