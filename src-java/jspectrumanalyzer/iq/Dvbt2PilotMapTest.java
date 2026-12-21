package jspectrumanalyzer.iq;

public final class Dvbt2PilotMapTest {
	public static void main(String[] args) {
		Dvbt2PilotMap map=new Dvbt2PilotMap(5,false,3,2,false);
		byte[] p2=map.types(0,20);int data=0;for(byte type:p2)if(type==Dvbt2PilotMap.DATA)data++;
		if(data!=22432)throw new AssertionError("32K normal P2 cells: "+data);
		byte[] dataSymbol=map.types(1,20);if(dataSymbol[0]!=Dvbt2PilotMap.SCATTERED||dataSymbol[dataSymbol.length-1]!=Dvbt2PilotMap.SCATTERED)throw new AssertionError("edge pilots");
		if(Math.abs(Math.abs(map.pilot(1,0,Dvbt2PilotMap.SCATTERED))-1.75f)>1e-5)throw new AssertionError("pilot amplitude");
		for(int fft=0;fft<6;fft++)for(int ext=0;ext<2;ext++)for(int pp=0;pp<8;pp++) {
			Dvbt2PilotMap candidate;
			try{candidate=new Dvbt2PilotMap(fft,ext!=0,pp,2,true);}catch(IllegalArgumentException unsupported){continue;}
			for(int symbol=0;symbol<20;symbol++)candidate.types(symbol,20);
		}
		System.out.println("DVB-T2 pilot map tests passed");
	}
}
