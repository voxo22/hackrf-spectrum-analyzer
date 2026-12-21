// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from OnAir core/src/t2/t2l1.cpp by Kristijonas Adomaitis and contributors.
package jspectrumanalyzer.iq;

/** Rebuilds the shortened and punctured L1-post LDPC block, for 32K SISO. */
final class Dvbt2L1PostFec {
	private static final int K=7032,N=7200,PARITY=168;
	private static final int[][] PAD={{18,17,16,15,14,13,12,11,4,10,9,8,3,2,7,6,5,1,19,0},{18,17,16,15,14,13,12,11,4,10,9,8,7,3,2,1,6,5,19,0},{18,17,16,4,15,14,13,12,3,11,10,9,2,8,7,1,6,5,19,0}};
	private static final int[][] PUNCT={{6,4,18,9,13,8,15,20,5,17,2,24,10,22,12,3,16,23,1,14,0,21,19,7,11},{6,4,13,9,18,8,15,20,5,17,2,22,24,7,12,1,16,23,14,0,21,10,19,11,3},{6,15,13,10,3,17,21,8,5,19,2,23,16,24,7,18,1,12,20,0,4,14,9,11,22}};
	private static final Dvbt2Ldpc LDPC=new Dvbt2Ldpc(true,0);
	private Dvbt2L1PostFec() {}
	static int[] decode(int[] bits,double[] confidence,int ksig,int modulation){
		if(modulation<0||modulation>3||ksig<33||ksig>K||bits.length!=confidence.length)return null;
		int group=modulation<2?0:modulation-1,eta=modulation==0?1:2*modulation,multiple=2*eta;
		int npuncTemp=6*(K-ksig)/5,npostTemp=ksig+PARITY+9000-npuncTemp,npost=((npostTemp+multiple-1)/multiple)*multiple,npunc=npuncTemp-(npost-npostTemp);
		if(npost!=bits.length||npunc<0||npunc>9000)return null;
		boolean[] pad=new boolean[K],punct=new boolean[9000];int[] order=PAD[group];int m,last;
		if(ksig<=360){m=19;last=360-ksig;}else{m=(K-ksig)/360;last=K-ksig-360*m;}
		for(int n=0;n<m;n++){int column=order[n],count=column==19?192:360;java.util.Arrays.fill(pad,column*360,column*360+count,true);}
		int start=order[m]*360+(order[m]==19?192:360)-last;java.util.Arrays.fill(pad,start,start+last,true);
		for(int i=0;i<npunc;i++)punct[(i%360)*25+PUNCT[group][i/360]]=true;
		float[] llr=new float[16200];int source=0;for(int i=0;i<K;i++)llr[i]=pad[i]?10000:soft(bits,confidence,source++);
		for(int i=0;i<PARITY;i++)llr[K+i]=soft(bits,confidence,source++);
		for(int i=0;i<punct.length;i++)if(!punct[i])llr[N+i]=soft(bits,confidence,source++);
		if(source!=bits.length)return null;byte[] hard=new byte[16200];LDPC.decode(llr,100,hard);
		byte[] code=java.util.Arrays.copyOf(hard,N);new Dvbt2Bch(true,12).decode(code);
		int[] out=new int[ksig];int pos=0;for(int i=0;i<K;i++)if(!pad[i])out[pos++]=code[i]&1;return out;
	}
	private static float soft(int[] bits,double[] confidence,int index){return (float)((bits[index]==0?1:-1)*Math.max(1e-4,confidence[index]));}
}
