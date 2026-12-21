package jspectrumanalyzer.iq;

import java.util.Arrays;
import java.util.Random;

public final class Dvbt2LdpcTest {
	public static void main(String[] args) {
		Random random=new Random(852);
		for(int frame=0;frame<2;frame++) for(int rate=0;rate<(frame==0?6:8);rate++) {
			Dvbt2Ldpc ldpc=new Dvbt2Ldpc(frame==1,rate);
			byte[] info=new byte[ldpc.k];for(int i=0;i<info.length;i++)info[i]=(byte)random.nextInt(2);
			byte[] encoded=ldpc.encode(info);check(ldpc.valid(encoded),"encoder parity",frame,rate);
			float[] llr=new float[ldpc.n];for(int i=0;i<llr.length;i++)llr[i]=encoded[i]==0?6:-6;
			for(int i=0;i<ldpc.n/500;i++){int index=random.nextInt(llr.length);llr[index]*=-0.5f;}
			byte[] result=new byte[ldpc.n];
			check(ldpc.decode(llr,30,result),"decode",frame,rate);
			check(Arrays.equals(encoded,result),"decoded data",frame,rate);
		}
		System.out.println("DVB-T2 LDPC tests passed");
	}
	private static void check(boolean ok,String what,int frame,int rate){if(!ok)throw new AssertionError(what+" frame="+frame+" rate="+rate);}
}
