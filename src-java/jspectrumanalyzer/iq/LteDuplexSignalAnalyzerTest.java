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

	private static int fddPssOffset(boolean extendedCp){int cp=extendedCp?FFT/4:9,longCp=extendedCp?FFT/4:10,symbols=extendedCp?6:7;return longCp+(symbols-1)*(FFT+cp);}
	private static int tddPssOffset(boolean extendedCp){int cp=extendedCp?FFT/4:9,longCp=extendedCp?FFT/4:10;return RATE/1000+longCp+2*FFT+2*cp;}

	private static double[][] pss(int nid2){
		int root=new int[]{25,29,34}[nid2];double[][] out=new double[2][62];
		for(int m=0;m<62;m++){double phase=m<31?-Math.PI*root*m*(m+1)/63d:-Math.PI*root*(m+1)*(m+2)/63d;out[0][m]=Math.cos(phase);out[1][m]=Math.sin(phase);}
		return out;
	}
	private static double[][] real(int[] values){double[][] out=new double[2][values.length];for(int q=0;q<values.length;q++)out[0][q]=values[q];return out;}
	private static void addOfdm(double[] re,double[] im,int at,double[][] carriers){
		for(int n=0;n<FFT;n++)for(int m=0;m<62;m++){int k=m<31?m-31:m-30;double phase=2*Math.PI*k*n/FFT,c=Math.cos(phase),s=Math.sin(phase);re[at+n]+=carriers[0][m]*c-carriers[1][m]*s;im[at+n]+=carriers[0][m]*s+carriers[1][m]*c;}
	}
	private static byte[] quantize(double[] re,double[] im){
		double peak=1;for(int q=0;q<re.length;q++)peak=Math.max(peak,Math.max(Math.abs(re[q]),Math.abs(im[q])));
		double scale=110d/peak;byte[] iq=new byte[2*re.length];for(int q=0;q<re.length;q++){iq[2*q]=(byte)Math.round(re[q]*scale);iq[2*q+1]=(byte)Math.round(im[q]*scale);}return iq;
	}
}
