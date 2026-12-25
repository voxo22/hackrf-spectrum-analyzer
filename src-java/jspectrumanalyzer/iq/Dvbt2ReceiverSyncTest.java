package jspectrumanalyzer.iq;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** A brief P1 miss retains the last plots; sustained loss clears them. */
public final class Dvbt2ReceiverSyncTest {
	public static void main(String[] args) throws Exception {
		Field viewField=Dvbt2Receiver.class.getDeclaredField("view");viewField.setAccessible(true);
		Method missing=Dvbt2Receiver.class.getDeclaredMethod("p1Missing",long.class);missing.setAccessible(true);
		float[] p1={1,2},p2={3,4},data={5,6};
		try(Dvbt2Receiver receiver=new Dvbt2Receiver(8_000_000)){
			viewField.set(receiver,new Dvbt2Receiver.View("Constellation tracking","32K","1/128","256-QAM","3/4",p1,p2,data));
			missing.invoke(receiver,1_000_000_000L);
			Dvbt2Receiver.View held=receiver.view();
			if(held.p1!=p1||held.p2!=p2||held.data!=data||!held.state.contains("last constellation")||receiver.syncQuality()!=0)
				throw new AssertionError("brief loss must mark and retain the previous plots");
			missing.invoke(receiver,2_999_999_999L);
			if(receiver.view().data!=data)throw new AssertionError("plots cleared before hold expired");
			missing.invoke(receiver,3_000_000_000L);
			Dvbt2Receiver.View cleared=receiver.view();
			if(cleared.p1.length!=0||cleared.p2.length!=0||cleared.data.length!=0||!cleared.state.equals("Searching P1"))
				throw new AssertionError("sustained loss must clear plots");
		}
		try(Dvbt2Receiver receiver=new Dvbt2Receiver(8_000_000)){
			Field parameters=Dvbt2Receiver.class.getDeclaredField("lockedP2"),since=Dvbt2Receiver.class.getDeclaredField("p1MissingSince");
			parameters.setAccessible(true);since.setAccessible(true);
			Dvbt2P2Decoder.Result p=new Dvbt2P2Decoder.Result(1,3,0,0,0,1,1,2048,false);
			parameters.set(receiver,p);since.setLong(receiver,0);
			missing.invoke(receiver,1_000_000_000L);
			if(receiver.parameters()!=p)throw new AssertionError("parameters lost before first PLP plot");
			missing.invoke(receiver,3_000_000_000L);
			if(receiver.parameters()!=null)throw new AssertionError("parameters retained after sustained loss");
		}
		System.out.println("DVB-T2 transient P1 loss handling OK");
	}
}
