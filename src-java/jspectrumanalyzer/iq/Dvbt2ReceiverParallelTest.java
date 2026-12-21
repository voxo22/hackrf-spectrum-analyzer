package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;
import java.util.Arrays;

/** Compares sequential and parallel output, including shutdown during IQ acquisition. */
public final class Dvbt2ReceiverParallelTest {
	public static void main(String[] args) throws Exception {
		byte[][] windows=new byte[3][10_000_000];
		try(RandomAccessFile file=new RandomAccessFile(args[0],"r")){
			file.seek(44);for(byte[] iq:windows){file.readFully(iq);for(int i=0;i<iq.length;i++)iq[i]^=(byte)0x80;}
		}
		java.lang.reflect.Field busy=Dvbt2Receiver.class.getDeclaredField("busy");busy.setAccessible(true);
		Dvbt2Receiver.View[] expected=new Dvbt2Receiver.View[windows.length];
		System.setProperty("dvbt2.workers","1");
		try(Dvbt2Receiver receiver=new Dvbt2Receiver(10_000_000)){
			float[] previous=null;
			for(int i=0;i<windows.length;i++){expected[i]=capture(receiver,busy,windows[i],previous);previous=expected[i].data;}
		}
		System.setProperty("dvbt2.workers","2");
		try(Dvbt2Receiver receiver=new Dvbt2Receiver(10_000_000)){
			float[] previous=null;
			for(int i=0;i<windows.length;i++){
				Dvbt2Receiver.View actual=capture(receiver,busy,windows[i],previous);previous=actual.data;
				if(!Arrays.equals(actual.p1,expected[i].p1)||!Arrays.equals(actual.p2,expected[i].p2)||!Arrays.equals(actual.data,expected[i].data))
					throw new AssertionError("Parallel result differs at capture "+i);
			}
			waitIdle(receiver,busy);
			receiver.offer(new byte[10_000_000],10_000_000);
			Thread.sleep(25);
		}
		long until=System.currentTimeMillis()+15000;
		while(true){
			boolean alive=false;for(Thread t:Thread.getAllStackTraces().keySet())
				if(t.isAlive()&&(t.getName().equals("DVB-T2 receiver")||t.getName().equals("DVB-T2 symbol worker")))alive=true;
			if(!alive)break;
			if(System.currentTimeMillis()>=until)throw new AssertionError("Receiver threads did not stop");
			Thread.sleep(25);
		}
		System.out.println("DVB-T2 parallel output, weak input and shutdown OK");
	}
	private static Dvbt2Receiver.View capture(Dvbt2Receiver receiver,java.lang.reflect.Field busy,byte[] iq,float[] previous)throws Exception{
		waitIdle(receiver,busy);receiver.offer(iq,iq.length);long until=System.currentTimeMillis()+30000;
		while(System.currentTimeMillis()<until){Dvbt2Receiver.View v=receiver.view();
			if("Constellation tracking".equals(v.state)&&v.data.length>100&&v.data!=previous){waitIdle(receiver,busy);return v;}
			Thread.sleep(10);}
		throw new AssertionError("Receiver timed out: "+receiver.view().state);
	}
	private static void waitIdle(Dvbt2Receiver receiver,java.lang.reflect.Field busy)throws Exception{
		long until=System.currentTimeMillis()+30000;
		while(true){synchronized(receiver){if(!busy.getBoolean(receiver))return;}
			if(System.currentTimeMillis()>=until)throw new AssertionError("Receiver did not become idle");Thread.sleep(10);}
	}
}
