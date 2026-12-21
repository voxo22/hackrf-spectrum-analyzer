package jspectrumanalyzer.iq;

import java.util.Arrays;
import java.util.Random;

/** L1-post puncturing/shortening round trip with wrong hard decisions. */
public final class Dvbt2L1PostFecTest {
	public static void main(String[] args) throws Exception {
		java.lang.reflect.Field p=Dvbt2L1PostFec.class.getDeclaredField("PAD"),q=Dvbt2L1PostFec.class.getDeclaredField("PUNCT");p.setAccessible(true);q.setAccessible(true);
		int[][] pads=(int[][])p.get(null),puncts=(int[][])q.get(null);Random random=new Random(4242);
		for(int mod=0;mod<4;mod++)for(int ksig:new int[]{200,500,1300}){
			int group=mod<2?0:mod-1,eta=mod==0?1:2*mod,multiple=2*eta,temp=6*(7032-ksig)/5,n0=ksig+168+9000-temp,n=((n0+multiple-1)/multiple)*multiple,npunc=temp-(n-n0);
			boolean[] pad=new boolean[7032],punct=new boolean[9000];int m=ksig<=360?19:(7032-ksig)/360,last=ksig<=360?360-ksig:7032-ksig-360*m;
			for(int i=0;i<m;i++){int col=pads[group][i];Arrays.fill(pad,col*360,col*360+(col==19?192:360),true);}
			int start=pads[group][m]*360+(pads[group][m]==19?192:360)-last;Arrays.fill(pad,start,start+last,true);
			for(int i=0;i<npunc;i++)punct[(i%360)*25+puncts[group][i/360]]=true;
			int[] expected=new int[ksig];for(int i=0;i<ksig;i++)expected[i]=random.nextInt(2);byte[] message=new byte[7032];int j=0;for(int i=0;i<message.length;i++)if(!pad[i])message[i]=(byte)expected[j++];
			byte[] cw=new Dvbt2Ldpc(true,0).encode(new Dvbt2Bch(true,12).encode(message));int[] bits=new int[n];double[] confidence=new double[n];j=0;
			for(int i=0;i<7032;i++)if(!pad[i])bits[j++]=cw[i];for(int i=7032;i<7200;i++)bits[j++]=cw[i];for(int i=0;i<9000;i++)if(!punct[i])bits[j++]=cw[7200+i];
			if(j!=n)throw new AssertionError("length");Arrays.fill(confidence,1);for(int i=0;i<8;i++){int index=(i*97+11)%n;bits[index]^=1;confidence[index]=.04;}
			if(!Arrays.equals(expected,Dvbt2L1PostFec.decode(bits,confidence,ksig,mod)))throw new AssertionError("L1-post FEC mod="+mod+" size="+ksig);
		}
		System.out.println("L1-post FEC tests passed");
	}
}
