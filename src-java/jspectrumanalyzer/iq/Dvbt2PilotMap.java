// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kristijonas Adomaitis and OnAir contributors
// Adapted from OnAir core/src/t2/t2pilots.cpp.
// Based on OnAir by Kristijonas Adomaitis - https://on-air.dev
// OnAir contributors: https://github.com/adswill/OnAir-SDR/blob/main/CONTRIBUTORS.md
package jspectrumanalyzer.iq;

/** Carrier roles and reference pilot values within a DVB-T2 frame. */
final class Dvbt2PilotMap {
	static final byte DATA=0, CONTINUAL=1, SCATTERED=2, P2_PILOT=3, P2_PAPR=4, TR_PAPR=5;
	private static final int[] NORMAL={1705,6817,3409,853,13633,27265},EXTENDED={0,6913,0,0,13921,27841},N_P2={8,2,4,16,1,1};
	private static final int[] DX={3,6,6,12,12,24,24,6},DY={4,2,4,2,4,2,4,16};
	private static final int[] SUPPORTED={0x5f,0xdf,0x5f,0x1f,0xff,0xea},CLOSING={0x5f,0x5f,0x5f,0x1f,0x7f,0x2a};
	private final int fft,pp,extOffset,kOff,dx,dy,p2Count;private final boolean extended,tr,closing;
	private final byte[] p2,fc;private final boolean[] continual;private final int[] prbs,pn,trCarriers;
	Dvbt2PilotMap(int fft,boolean extended,int pp,int guard,boolean tr) {
		if(fft<0||fft>5||pp<0||pp>7||guard<0||guard>6||(SUPPORTED[fft]&(1<<pp))==0||extended&&EXTENDED[fft]==0)
			throw new IllegalArgumentException("Unsupported DVB-T2 pilot configuration");
		this.fft=fft;this.pp=pp;this.extended=extended;this.tr=tr;dx=DX[pp];dy=DY[pp];p2Count=N_P2[fft];
		int carriers=extended?EXTENDED[fft]:NORMAL[fft];extOffset=extended?(fft==1?48:fft==4?144:288):0;
		kOff=extended?0:(fft==1?48:fft==4?144:fft==5?288:0);
		continual=new boolean[carriers];for(int c:Dvbt2PilotTables.continual(fft,extended,pp))continual[c]=true;trCarriers=tr?Dvbt2PilotTables.papr(fft,true):new int[0];
		prbs=new int[28129];int sr=0x7ff;for(int i=0;i<prbs.length;i++){int b=(sr^(sr>>2))&1;prbs[i]=sr&1;sr>>=1;if(b!=0)sr|=0x400;}pn=Dvbt2PilotTables.pn();
		p2=new byte[carriers];for(int i=0;i<carriers;i+=fft==5?6:3)p2[i]=P2_PILOT;
		for(int i=0;i<extOffset;i++){p2[i]=P2_PILOT;p2[carriers-extOffset+i]=P2_PILOT;}
		for(int i:Dvbt2PilotTables.papr(fft,false))p2[i+extOffset]=P2_PAPR;
		closing=(CLOSING[fft]&(1<<pp))!=0 && !(guard==4&&pp==6) && !(guard==0&&pp==3) && !((guard==1||guard==6)&&pp==1);
		fc=new byte[carriers];for(int i=0;i<carriers;i+=dx)fc[i]=SCATTERED;
		if((fft==3&&(pp==3||pp==4))||(fft==0&&pp==6))fc[carriers-2]=SCATTERED;
		fc[0]=fc[carriers-1]=SCATTERED;
		if(tr)for(int i:Dvbt2PilotTables.papr(fft,false))fc[i+extOffset]=TR_PAPR;
	}
	byte[] types(int symbol,int totalSymbols) {
		if(symbol<0||symbol>=totalSymbols)throw new IllegalArgumentException("symbol index");
		if(symbol<p2Count)return p2.clone();if(closing&&symbol==totalSymbols-1)return fc.clone();
		byte[] types=new byte[continual.length];for(int i=0;i<types.length;i++)if(continual[i])types[i]=CONTINUAL;
		int spacing=dx*dy;for(int i=0;i<types.length;i++)if(Math.floorMod(i-extOffset,spacing)==dx*(symbol%dy))types[i]=SCATTERED;
		types[0]=types[types.length-1]=SCATTERED;
		if(tr){int shift=extended?dx*((symbol+extOffset/dx)%dy):dx*(symbol%dy);for(int i:trCarriers)types[i+shift]=TR_PAPR;}
		return types;
	}
	float pilot(int symbol,int carrier,byte type) {
		if(symbol<0||symbol>=pn.length*8||carrier<0||carrier>=continual.length)throw new IllegalArgumentException("pilot position");
		int bit=prbs[carrier+kOff]^((pn[symbol>>3]>>(7-(symbol&7)))&1);
		float amplitude=type==P2_PILOT?(fft==5?1.216552f:1.113553f):type==CONTINUAL?(fft==2?1.885618f:fft==1||fft>=4?2.666667f:1.333333f):pp<=1?1.333333f:pp<=3?1.75f:2.333333f;
		return bit==0?amplitude:-amplitude;
	}
}
