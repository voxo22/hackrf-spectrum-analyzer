package jspectrumanalyzer.iq;

import java.util.Arrays;
import java.util.Random;

public final class Dvbt2BchTest {
	public static void main(String[] args) {
		Random random=new Random(112233);
		for(int frame=0;frame<2;frame++) for(int t:new int[]{8,10,12}) {
			Dvbt2Bch bch=new Dvbt2Bch(frame==1,t);byte[] data=new byte[frame==1?7032:32208];
			for(int i=0;i<data.length;i++)data[i]=(byte)random.nextInt(2);
			byte[] code=bch.encode(data),received=code.clone();
			check(bch.decode(received)==0 && Arrays.equals(code,received),"clean");
			for(int i=0;i<t;i++)received[i*101]^=1;
			check(bch.decode(received)==t && Arrays.equals(code,received),"corrected");
			for(int length=101;length<109;length++){
				byte[] shortData=new byte[length];for(int i=0;i<length;i++)shortData[i]=(byte)random.nextInt(2);
				byte[] shortCode=bch.encode(shortData),damaged=shortCode.clone();damaged[length/2]^=1;
				check(bch.decode(damaged)==1 && Arrays.equals(shortCode,damaged),"unaligned correction");
			}
		}
		System.out.println("DVB-T2 BCH tests passed");
	}
	private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
