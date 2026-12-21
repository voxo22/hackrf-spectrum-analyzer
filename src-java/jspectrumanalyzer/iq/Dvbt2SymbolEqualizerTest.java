package jspectrumanalyzer.iq;

public final class Dvbt2SymbolEqualizerTest {
	public static void main(String[] args) {
		Dvbt2PilotMap pilots=new Dvbt2PilotMap(5,false,3,2,false);int symbol=1;byte[] roles=pilots.types(symbol,10);
		float[] re=new float[roles.length],im=new float[roles.length];int data=0;
		for(int k=0;k<roles.length;k++) {
			float x=roles[k]==Dvbt2PilotMap.DATA?(++data%5)-2:roles[k]==Dvbt2PilotMap.CONTINUAL||roles[k]==Dvbt2PilotMap.SCATTERED?pilots.pilot(symbol,k,roles[k]):0;
			re[k]=x*1.5f;im[k]=x*0.5f;
		}
		Dvbt2SymbolEqualizer.Cells cells=Dvbt2SymbolEqualizer.equalize(pilots,5,symbol,10,re,im,0.01f);
		int[] map=Dvbt2FrequencyInterleaver.sequence(5,cells.real.length,true);int index=0;
		for(byte role:roles)if(role==Dvbt2PilotMap.DATA){float expected=(++index%5)-2;if(Math.abs(cells.real[map[index-1]]-expected)>1e-5||Math.abs(cells.imag[map[index-1]])>1e-5)throw new AssertionError("equalized data");}
		System.out.println("DVB-T2 symbol equalizer tests passed");
	}
}
