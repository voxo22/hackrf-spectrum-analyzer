package jspectrumanalyzer.iq;

/** Deterministic FDD/TDD synchronization checks; no SDR or recording is required. */
public final class LteDuplexSignalAnalyzerTest {
	private static final int RATE=1_920_000,FFT=128;
	private LteDuplexSignalAnalyzerTest(){}

	public static void main(String[] args){
		assertDuplex(false,false);
		assertDuplex(false,true);
		assertDuplex(true,false);
		assertDuplex(true,true);
		assertDci1C();
		assertTurbo352();
		assertTurbo800();
		assertFormat1cBlindRv();
		System.out.println("LTE FDD/TDD synchronization tests passed");
	}

	private static void assertDuplex(boolean tdd,boolean extendedCp){
		int nid1=37,nid2=1,pci=3*nid1+nid2,frameStart=1000;
		double[] re=new double[RATE/50],im=new double[re.length];
		for(int occurrence=0;occurrence<4;occurrence++){
			int half=(occurrence&1),offset=occurrence*RATE/200;
			int pss=frameStart+offset+(tdd?tddPssOffset(extendedCp):fddPssOffset(extendedCp));
			int cp=extendedCp?FFT/4:9,longCp=extendedCp?FFT/4:10;
			int sss=pss-(tdd?3*FFT+longCp+2*cp:FFT+cp);
			addOfdm(re,im,pss,pss(nid2));
			addOfdm(re,im,sss,real(LteSignalAnalyzer.sssSequence(nid1,nid2,half)));
		}
		byte[] iq=quantize(re,im);LteSignalAnalyzer.Result result=new LteSignalAnalyzer().analyze(iq,iq.length,RATE);
		LteSignalAnalyzer.Candidate found=null;
		for(LteSignalAnalyzer.Candidate candidate:result.candidates)if(candidate.pci==pci){found=candidate;break;}
		if(found==null)throw new AssertionError((tdd?"TDD":"FDD")+" PCI was not detected");
		if(found.tdd!=tdd)throw new AssertionError((tdd?"TDD":"FDD")+" was classified as "+(found.tdd?"TDD":"FDD"));
		if(found.extendedCp!=extendedCp)throw new AssertionError((extendedCp?"Extended":"Normal")+" CP was misclassified");
	}

	private static void assertDci1C(){
		int[] payload={0,0,0,0,1,0,1,1}; // RB 0+2, MCS 11 at 1.4 MHz.
		int[] block=appendMaskedCrc(payload,0xffff),coded=convolutional(block),map=convRateMap(block.length,4*72);
		double[] llr=new double[4*72];for(int q=0;q<llr.length;q++)llr[q]=coded[map[q]]==0?8:-8;
		LteSignalAnalyzer.DciData dci=LteSignalAnalyzer.decodeSystemDciForTest(llr,4,6,false);
		if(!dci.valid||!dci.format1C||dci.rbStart!=0||dci.rbLength!=2||dci.mcs!=11)
			throw new AssertionError("DCI 1C SI-RNTI allocation was not decoded");
	}
	private static void assertTurbo352(){
		assertTurbo(352,21,44,5536);
	}
	private static void assertTurbo800(){assertTurbo(800,17,80,14504);}
	private static void assertFormat1cBlindRv(){
		int payload=328,k=352,d=k+4,e=2112;int[] bits=new int[k];for(int q=0;q<payload;q++)bits[q]=((q*37+q*q*5+11)>>>1)&1;
		int crc=0;for(int q=0;q<payload;q++){int feedback=((crc>>>23)&1)^bits[q];crc=(crc<<1)&0xffffff;if(feedback!=0)crc^=0x864cfb;}for(int q=0;q<24;q++)bits[payload+q]=(crc>>>(23-q))&1;
		int[] coded=turboEncode(bits,21,44),map=LteSignalAnalyzer.turboRateMapForTest(d,e,2);double[] received=new double[e];for(int q=0;q<e;q++)received[q]=coded[map[q]]==0?6:-6;
		LteSignalAnalyzer.DciData dci=new LteSignalAnalyzer.DciData(true,0,4,15,new int[0],1);dci.format1C=true;dci.distributed=true;dci.mcs=12;dci.rv=0;
		if(!LteSignalAnalyzer.decodeSiTransportForTest(received,dci).valid)throw new AssertionError("DCI 1C blind RV recovery failed");
	}
	private static void assertTurbo(int k,int f1,int f2,int e){
		int d=k+4;int[] bits=new int[k];for(int q=0;q<k;q++)bits[q]=((q*73+q*q*11+19)>>>2)&1;
		int[] coded=turboEncode(bits,f1,f2),map=LteSignalAnalyzer.turboRateMapForTest(d,e,0);double[] received=new double[e];for(int q=0;q<e;q++)received[q]=coded[map[q]]==0?6:-6;
		double[][] streams=LteSignalAnalyzer.turboDeratematchForTest(received,k,0);int[] decoded=LteSignalAnalyzer.turboDecodeForTest(streams,k,f1,f2,8);
		for(int q=0;q<k;q++)if(decoded[q]!=bits[q])throw new AssertionError("LTE turbo K="+k+" mismatch at bit "+q);
	}
	private static int[] turboEncode(int[] bits,int f1,int f2){
		int k=bits.length,d=k+4;int[] interleaved=new int[k];for(int i=0;i<k;i++)interleaved[i]=bits[(int)(((long)f1*i+(long)f2*i*i)%k)];
		int[][] a=rscEncode(bits),b=rscEncode(interleaved);int[] out=new int[3*d];for(int i=0;i<k;i++){out[i]=bits[i];out[d+i]=a[0][i];out[2*d+i]=b[0][i];}
		out[k]=a[1][0];out[k+1]=a[2][1];out[k+2]=b[1][0];out[k+3]=b[2][1];
		out[d+k]=a[2][0];out[d+k+1]=a[1][2];out[d+k+2]=b[2][0];out[d+k+3]=b[1][2];
		out[2*d+k]=a[1][1];out[2*d+k+1]=a[2][2];out[2*d+k+2]=b[1][1];out[2*d+k+3]=b[2][2];return out;
	}
	private static int[][] rscEncode(int[] bits){
		int[] parity=new int[bits.length],tailInput=new int[3],tailParity=new int[3];int s1=0,s2=0,s3=0;
		for(int q=0;q<bits.length;q++){int a=bits[q]^s2^s3;parity[q]=a^s1^s3;s3=s2;s2=s1;s1=a;}
		for(int q=0;q<3;q++){int u=s2^s3;tailInput[q]=u;tailParity[q]=s1^s3;s3=s2;s2=s1;s1=0;}return new int[][]{parity,tailInput,tailParity};
	}

	private static int[] appendMaskedCrc(int[] payload,int mask){
		int[] work=new int[payload.length+16];System.arraycopy(payload,0,work,0,payload.length);
		for(int i=0;i<payload.length;i++)if(work[i]!=0){work[i]^=1;work[i+4]^=1;work[i+11]^=1;work[i+16]^=1;}
		int[] out=new int[work.length];System.arraycopy(payload,0,out,0,payload.length);
		for(int i=0;i<16;i++)out[payload.length+i]=work[payload.length+i]^((mask>>>(15-i))&1);
		return out;
	}
	private static int[] convolutional(int[] bits){
		int[] out=new int[3*bits.length];int state=0;for(int q=Math.max(0,bits.length-6);q<bits.length;q++)state=((state<<1)|bits[q])&63;
		int[] polynomials={0155,0117,0127};for(int q=0;q<bits.length;q++){int reg=(state<<1)|bits[q];for(int s=0;s<3;s++)out[s*bits.length+q]=Integer.bitCount(reg&polynomials[s])&1;state=reg&63;}return out;
	}
	private static int[] convRateMap(int length,int outputLength){
		int rows=(length+31)/32,dummy=rows*32-length,block=rows*32;int[] permutation={1,17,9,25,5,21,13,29,3,19,11,27,7,23,15,31,0,16,8,24,4,20,12,28,2,18,10,26,6,22,14,30};
		int[] wheel=new int[3*block];java.util.Arrays.fill(wheel,-1);for(int s=0;s<3;s++)for(int row=0;row<rows;row++)for(int column=0;column<32;column++){int input=row*32+permutation[column];if(input>=dummy)wheel[s*block+column*rows+row]=s*length+input-dummy;}
		int[] map=new int[outputLength];for(int out=0,at=0;out<outputLength;){int value=wheel[at++%wheel.length];if(value>=0)map[out++]=value;}return map;
	}

	private static int fddPssOffset(boolean extendedCp){int cp=extendedCp?FFT/4:9,longCp=extendedCp?FFT/4:10,symbols=extendedCp?6:7;return longCp+(symbols-1)*(FFT+cp);}
	private static int tddPssOffset(boolean extendedCp){int cp=extendedCp?FFT/4:9,longCp=extendedCp?FFT/4:10;return RATE/1000+longCp+2*FFT+2*cp;}

	private static double[][] pss(int nid2){
		int root=new int[]{25,29,34}[nid2];double[][] out=new double[2][62];
		for(int m=0;m<62;m++){double phase=m<31?-Math.PI*root*m*(m+1)/63d:-Math.PI*root*(m+1)*(m+2)/63d;out[0][m]=Math.cos(phase);out[1][m]=Math.sin(phase);}
		return out;
	}
	private static double[][] real(int[] values){double[][] out=new double[2][values.length];for(int q=0;q<values.length;q++)out[0][q]=values[q];return out;}
	private static void addOfdm(double[] re,double[] im,int at,double[][] carriers){
		addOfdm(re,im,at,carriers,1d);
	}
	private static void addOfdm(double[] re,double[] im,int at,double[][] carriers,double amplitude){
		for(int n=0;n<FFT;n++)for(int m=0;m<62;m++){int k=m<31?m-31:m-30;double phase=2*Math.PI*k*n/FFT,c=Math.cos(phase),s=Math.sin(phase);re[at+n]+=amplitude*(carriers[0][m]*c-carriers[1][m]*s);im[at+n]+=amplitude*(carriers[0][m]*s+carriers[1][m]*c);}
	}
	private static byte[] quantize(double[] re,double[] im){
		double peak=1;for(int q=0;q<re.length;q++)peak=Math.max(peak,Math.max(Math.abs(re[q]),Math.abs(im[q])));
		double scale=110d/peak;byte[] iq=new byte[2*re.length];for(int q=0;q<re.length;q++){iq[2*q]=(byte)Math.round(re[q]*scale);iq[2*q+1]=(byte)Math.round(im[q]*scale);}return iq;
	}
}
