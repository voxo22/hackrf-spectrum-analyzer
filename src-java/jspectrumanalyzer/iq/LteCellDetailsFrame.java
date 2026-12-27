package jspectrumanalyzer.iq;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.util.Locale;
import java.util.function.IntFunction;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;

/** Detailed public LTE system information for the PCI selected in the main table. */
final class LteCellDetailsFrame extends JFrame {
	private static final String WAIT="wait\u2026";
	private final IntFunction<LteSignalAnalyzer.Candidate> cellSupplier;
	private final IntFunction<LteSignalAnalyzer.SiData> siSupplier;
	private final java.util.function.IntSupplier pciSupplier;
	private final java.util.function.LongSupplier centerFrequencySupplier;
	private final IntFunction<Double> loadSupplier;
	private final DefaultTableModel system=model("Parameter","Value","Meaning");
	private final DefaultTableModel radio=model("Parameter","Value","Meaning / source");
	private final DefaultTableModel neighbours=model("Scope","EARFCN","Downlink","Band","PCI / range","Priority","Thresholds / offset","Source");
	private final JTabbedPane tabs=new JTabbedPane();
	private final JLabel status=new JLabel("Select an LTE cell in the main window.");
	private final PersistentTableLayout.Group tableLayouts=new PersistentTableLayout.Group();
	private final Timer timer;

	LteCellDetailsFrame(java.util.function.IntSupplier pciSupplier,
			IntFunction<LteSignalAnalyzer.Candidate> cellSupplier,
			IntFunction<LteSignalAnalyzer.SiData> siSupplier,
			java.util.function.LongSupplier centerFrequencySupplier,
			IntFunction<Double> loadSupplier) {
		super("LTE Signal Analyzer - Cell Details");
		this.pciSupplier=pciSupplier;this.cellSupplier=cellSupplier;this.siSupplier=siSupplier;this.centerFrequencySupplier=centerFrequencySupplier;this.loadSupplier=loadSupplier;
		setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
		status.setBorder(new EmptyBorder(8,10,8,10));status.setForeground(Color.WHITE);
		status.setOpaque(true);status.setBackground(Color.BLACK);
		tabs.addTab("SYSTEM",panel(system,"lte.details.system.table."));
		tabs.addTab("RADIO / RESELECTION",panel(radio,"lte.details.radio.table."));
		tabs.addTab("NEIGHBOURS",panel(neighbours,"lte.details.neighbours.table."));
		add(SignalTesterClipboard.createDetailsHeader(getContentPane(), status),BorderLayout.NORTH);
		add(tabs,BorderLayout.CENTER);
		setSize(820,500);setMinimumSize(new Dimension(680,380));
		PersistentWindowSize.install(this,"window.lte.details.");
		timer=new Timer(500,e->refresh());timer.start();refresh();
	}

	@Override public void dispose(){timer.stop();tableLayouts.saveAndStop();super.dispose();}

	private void refresh() {
		int pci=pciSupplier.getAsInt();LteSignalAnalyzer.Candidate c=pci<0?null:cellSupplier.apply(pci);
		system.setRowCount(0);radio.setRowCount(0);neighbours.setRowCount(0);
		if(c==null){
			status.setText("Select an LTE cell in the main window.");
			setTabAvailability(false,false);
			return;
		}
		status.setText("PCI "+pci+" - "+(c.tdd?"TDD":"FDD")+" - last CRC-verified MIB and System Information retained during this session");
		add(system,"Physical Cell ID",Integer.toString(c.pci),"Radio-layer identity; it is not a globally unique BTS identifier.");
		add(system,"Frame duplex",c.tdd?"TDD":"FDD","LTE frame structure detected from the PSS/SSS timing.");
		add(system,"PSS / SSS quality",Double.isFinite(c.correlation)&&Double.isFinite(c.sssCorrelation)?String.format(Locale.US,"%.1f %% / %.1f %%",c.correlation*100,c.sssCorrelation*100):WAIT,"Synchronization quality for this PCI.");
		add(system,"Received level",Double.isFinite(c.rxPowerDbfs)?String.format(Locale.US,"%.1f dBFS",c.rxPowerDbfs):WAIT,"Relative received level for comparing cells in the same IQ capture; CRS-based after MIB, synchronization-based while pending.");
		add(system,"Frequency offset",String.format(Locale.US,"%+.0f Hz",c.cfoHz+c.carrierOffsetHz),"Estimated cell frequency relative to the IQ center.");
		add(system,"Channel bandwidth",c.mib.valid?bandwidth(c.mib.bandwidthRb):WAIT,"Bandwidth of the decoded LTE carrier.");
		add(system,"Antenna ports",c.mib.valid?Integer.toString(c.mib.antennaPorts):WAIT,"CRS antenna ports advertised by the cell, not the number of detected sites.");
		add(system,"System frame number",c.mib.valid?Integer.toString(c.mib.systemFrameNumber):WAIT,"Radio-frame timing from MIB.");
		add(system,"PLMN",c.sib1.valid?String.join(", ",c.sib1.plmns):WAIT,"Public mobile network identifier.");
		add(system,"Tracking Area Code",c.sib1.valid?Integer.toString(c.sib1.trackingAreaCode):WAIT,"Area used for idle-mode mobility and paging.");
		add(system,"E-UTRAN Cell ID",c.sib1.valid?Integer.toString(c.sib1.cellIdentity):WAIT,"Cell identity broadcast in SIB1.");
		add(system,"eNodeB / sector",c.sib1.valid?(c.sib1.cellIdentity>>>8)+" / "+(c.sib1.cellIdentity&0xff):WAIT,"Conventional split of the 28-bit E-UTRAN Cell ID into eNodeB and sector identifiers.");
		add(system,"LTE band",c.sib1.valid?Integer.toString(c.sib1.frequencyBand):WAIT,"Operating band advertised by SIB1.");
		add(system,"TDD configuration",c.tdd?(c.sib1.valid&&c.sib1.tddConfigPresent?"UL/DL "+c.sib1.tddSubframeAssignment+", special subframe "+c.sib1.tddSpecialSubframePattern:WAIT):"Not applicable","TDD uplink/downlink and special-subframe assignments broadcast in SIB1.");
		add(system,"Cell access",c.sib1.valid?(c.sib1.cellBarred?"Barred":"Available"):WAIT,"Whether ordinary UE access is permitted.");
		add(system,"SI schedule",c.sib1.valid?String.join(" / ",c.sib1.schedules):WAIT,"When the remaining System Information blocks are transmitted.");
		double recentLoad=loadSupplier.apply(pci);
		add(system,"Recent downlink air load",Double.isNaN(recentLoad)?WAIT:String.format(Locale.US,"%.1f %%",recentLoad),"Estimated occupied PRBs across the tuned LTE carrier.");
		add(system,"Latest air-load measurement",c.load.valid?String.format(Locale.US,"%.1f %%  (%d/%d)",c.load.percent,c.load.activePrbSamples,c.load.totalPrbSamples):WAIT,"PRB/subframe samples whose data-symbol energy exceeded the measured guard-band noise.");
		add(system,"Air-load observed subframes",c.load.valid?Integer.toString(c.load.subframes):WAIT,"Subframes contributing to the latest estimate.");
		add(system,"Air-load scope","Current downlink carrier only","Does not include other component carriers, uplink traffic, or other LTE bands.");
		add(system,"Air-load co-channel cells","Combined radio energy","Traffic from multiple PCI on the same frequency cannot be separated by this energy estimate.");
		add(system,"Air-load interpretation","Radio-resource occupancy estimate","Not the operator's internal BTS CPU/backhaul load and not guaranteed to equal scheduled throughput.");

		LteSignalAnalyzer.SiData retained=siSupplier.apply(pci);
		LteSignalAnalyzer.SiData s=retained!=null?retained:c.si;
		setTabAvailability(s.valid||s.sib3Valid,s.sib4Valid||s.sib5Valid);
		add(radio,"Decoded blocks",(s.valid?"SIB2":"--")+(s.sib3Valid?" + SIB3":""),"CRC-valid SystemInformation retained for this PCI.");
		add(radio,"Paging cycle",s.valid?"RF"+s.pagingCycle+"; nB "+pagingNb(s.pagingNb):WAIT,"Controls paging occasions; it is not a paging-event count.");
		add(radio,"BCCH modification coefficient",s.valid?Integer.toString(s.modificationPeriod):WAIT,"SIB2 modificationPeriodCoeff.");
		add(radio,"Access barring",s.valid?(s.accessBarring?("Emergency "+yesNo(s.emergencyBarred)+", MO signalling "+yesNo(s.moSignallingBarred)+", MO data "+yesNo(s.moDataBarred)):"Not configured"):WAIT,"SIB2 accessBarringInformation.");
		add(radio,"Random-access preambles",s.valid?Integer.toString(s.rachPreambles):WAIT,"Number of contention-based RACH signatures configured by the cell.");
		add(radio,"PRACH configuration",s.valid?"Index "+s.prachConfig+", zero-correlation zone "+s.prachZeroZone+", frequency offset "+s.prachOffset+(s.prachHighSpeed?", high-speed":""):WAIT,"Time/frequency placement used for initial uplink access.");
		add(radio,"PRACH root sequence",s.valid?Integer.toString(s.prachRoot):WAIT,"Root used to construct random-access preambles.");
		add(radio,"Reference signal power / p-b",s.valid?s.referenceSignalPower+" dBm / "+s.pB:WAIT,"Nominal CRS transmit power and PDSCH energy ratio signalled in SIB2.");
		add(radio,"PUSCH 64QAM",s.valid?(s.pusch64Qam?"Supported":"Not advertised"):WAIT,"Whether 64QAM is allowed on the uplink shared channel.");
		add(radio,"Uplink carrier",s.valid?(s.ulCarrier<0?"Same EARFCN relation as downlink":"EARFCN "+s.ulCarrier):WAIT,"Explicit UL EARFCN is optional in SIB2.");
		add(radio,"Uplink bandwidth",s.valid?(s.ulBandwidth<0?"Same as downlink":bandwidthIndex(s.ulBandwidth)):WAIT,"Configured uplink channel bandwidth.");
		add(radio,"PUSCH allocation / hopping",s.valid?s.puschSubbands+" sub-band(s), offset "+s.puschHopOffset+"; "+(s.puschIntraAndInter?"intra- and inter-subframe":"inter-subframe"):WAIT,"Frequency-hopping configuration for uplink data.");
		add(radio,"PUSCH sequence hopping",s.valid?"Group "+onOff(s.groupHopping)+" (assignment "+s.groupAssignment+"), sequence "+onOff(s.sequenceHopping)+", cyclic shift "+s.cyclicShift:WAIT,"UL reference-signal hopping configuration.");
		add(radio,"PUCCH",s.valid?"delta shift "+s.deltaPucchShift+", nRB-CQI "+s.nRbCqi+", nCS-AN "+s.nCsAn+", n1-PUCCH-AN "+s.n1PucchAn:WAIT,"SIB2 PUCCH common configuration.");
		add(radio,"Sounding reference signals",s.valid?(s.srsSetup?"Configured":"Released / absent"):WAIT,"Common SRS configuration from SIB2.");
		add(radio,"P0 nominal PUSCH",s.valid?s.p0Pusch+" dBm":WAIT,"Open-loop uplink power-control reference.");
		add(radio,"Uplink power control",s.valid?"alpha "+alpha(s.alpha)+", P0 PUCCH "+s.p0Pucch+" dBm, delta Msg3 "+s.deltaMsg3:WAIT,"Common SIB2 power-control parameters.");
		add(radio,"RRC timers",s.valid?"T300 "+timer300(s.t300)+", T301 "+timer300(s.t301)+", T310 "+timer310(s.t310)+", N310 "+counter310(s.n310)+", T311 "+timer311(s.t311)+", N311 "+counter311(s.n311):WAIT,"Connection establishment and radio-link failure supervision from SIB2.");
		add(radio,"Time-alignment timer",s.valid?timeAlignment(s.timeAlignment):WAIT,"How long uplink timing alignment remains valid.");
		add(radio,"Cell reselection priority",s.sib3Valid?Integer.toString(s.reselectionPriority):WAIT,"SIB3 priority assigned to the serving LTE frequency.");
		add(radio,"Minimum received level",s.sib3Valid?s.qRxLevMin+" dBm":WAIT,"SIB3 minimum level used in cell-selection criteria.");
		add(radio,"Serving-low threshold",s.sib3Valid?Integer.toString(s.threshServingLow):WAIT,"Threshold for leaving a low-priority serving frequency.");
		add(radio,"Hysteresis",s.sib3Valid?qHyst(s.qHyst)+" dB":WAIT,"Reduces repeated reselection between similar cells.");
		add(radio,"Reselection timer",s.sib3Valid?s.tReselection+" s":WAIT,"Condition must persist for this interval before reselection.");
		add(radio,"Antenna port 1 present",s.sib3Valid?(s.antennaPort1?"Yes":"No"):WAIT,"SIB3 indication used for intra-frequency measurements.");

		populateNeighbours(c,s);
	}
	private void populateNeighbours(LteSignalAnalyzer.Candidate cell,LteSignalAnalyzer.SiData data){
		long center=centerFrequencySupplier.getAsLong()+Math.round(cell.carrierOffsetHz);boolean any=false;
		for(LteSignalAnalyzer.NeighbourEntry entry:data.neighbourEntries){any=true;boolean intra=entry.earfcn<0;EarfcnInfo info=intra?null:earfcnInfo(entry.earfcn);
			String frequency=intra?(center>0?String.format(Locale.US,"%.3f MHz",center/1e6):WAIT):(info==null?WAIT:String.format(Locale.US,"%.1f MHz",info.frequencyMhz));
			String band=intra?(cell.sib1.valid?"B"+cell.sib1.frequencyBand:WAIT):(info==null?WAIT:"B"+info.band+(info.tdd?" TDD":" FDD"));
			String pci=entry.pciStart<0?"All cells":entry.pciCount<=1?Integer.toString(entry.pciStart):entry.pciStart+"–"+Math.min(503,entry.pciStart+entry.pciCount-1)+" ("+entry.pciCount+")";
			String thresholds=entry.kind.equals("Inter-frequency carrier")?"q-RxLevMin "+entry.qRxLevMin+" dBm; thresh high/low "+entry.threshHigh+"/"+entry.threshLow+"; BW "+bandwidthIndex(entry.allowedBandwidth)+"; tResel "+entry.tReselection+" s"+(entry.qOffset!=0?"; qOffset "+entry.qOffset+" dB":""):(entry.qOffset!=0?"qOffset "+entry.qOffset+" dB":"--");
			neighbours.addRow(new Object[]{intra?"Intra-frequency":"Inter-frequency",intra?"—":entry.earfcn,frequency,band,pci,entry.priority<0?"—":entry.priority,thresholds,(intra?"SIB4 ":"SIB5 ")+entry.kind+(entry.blacklisted?" (excluded)":"")});
		}
		if(data.sib4Valid&&!hasScope(data,true))neighbours.addRow(new Object[]{"Intra-frequency","—",center>0?String.format(Locale.US,"%.3f MHz",center/1e6):WAIT,cell.sib1.valid?"B"+cell.sib1.frequencyBand:WAIT,"No explicit PCI list","—","—","SIB4 decoded"});
		if(data.sib5Valid&&!hasScope(data,false))neighbours.addRow(new Object[]{"Inter-frequency","—","—","—","No carrier advertised","—","—","SIB5 decoded"});
		if(!any&&!data.sib4Valid&&!data.sib5Valid)neighbours.addRow(new Object[]{WAIT,WAIT,WAIT,WAIT,WAIT,WAIT,WAIT,"Waiting for CRC-valid SIB4/SIB5"});
	}
	private static boolean hasScope(LteSignalAnalyzer.SiData data,boolean intra){for(LteSignalAnalyzer.NeighbourEntry entry:data.neighbourEntries)if((entry.earfcn<0)==intra)return true;return false;}
	private static EarfcnInfo earfcnInfo(int earfcn){
		for(double[] row:EARFCN_BANDS)if(earfcn>=(int)row[1]&&earfcn<=(int)row[2])return new EarfcnInfo((int)row[0],row[3]+.1*(earfcn-row[1]),row[4]!=0);return null;
	}
	private static final double[][] EARFCN_BANDS={
		{1,0,599,2110,0},{2,600,1199,1930,0},{3,1200,1949,1805,0},{4,1950,2399,2110,0},{5,2400,2649,869,0},{6,2650,2749,875,0},{7,2750,3449,2620,0},{8,3450,3799,925,0},{9,3800,4149,1844.9,0},{10,4150,4749,2110,0},{11,4750,5009,1475.9,0},{12,5010,5179,729,0},{13,5180,5279,746,0},{14,5280,5379,758,0},{17,5730,5849,734,0},{18,5850,5999,860,0},{19,6000,6149,875,0},{20,6150,6449,791,0},{21,6450,6599,1495.9,0},{22,6600,7399,3510,0},{23,7500,7699,2180,0},{24,7700,8039,1525,0},{25,8040,8689,1930,0},{26,8690,9039,859,0},{27,9040,9209,852,0},{28,9210,9659,758,0},{29,9660,9769,717,0},{30,9770,9869,2350,0},{31,9870,9919,462.5,0},{32,9920,10359,1452,0},
		{33,36000,36199,1900,1},{34,36200,36349,2010,1},{35,36350,36949,1850,1},{36,36950,37549,1930,1},{37,37550,37749,1910,1},{38,37750,38249,2570,1},{39,38250,38649,1880,1},{40,38650,39649,2300,1},{41,39650,41589,2496,1},{42,41590,43589,3400,1},{43,43590,45589,3600,1},{44,45590,46589,703,1},{45,46590,46789,1447,1},{46,46790,54539,5150,1},{47,54540,55239,5855,1},{48,55240,56739,3550,1},
		{65,65536,66435,2110,0},{66,66436,67335,2110,0},{67,67336,67535,738,0},{68,67536,67835,753,0},{69,67836,68335,2570,0},{70,68336,68585,1995,0},{71,68586,68935,617,0},{72,68936,68985,461,0},{73,68986,69035,460,0},{74,69036,69465,1475,0},{75,69466,70315,1432,0},{76,70316,70365,1427,0},{85,70366,70545,728,0}
	};
	private static final class EarfcnInfo{final int band;final double frequencyMhz;final boolean tdd;EarfcnInfo(int band,double frequencyMhz,boolean tdd){this.band=band;this.frequencyMhz=frequencyMhz;this.tdd=tdd;}}

	private void setTabAvailability(boolean radioReady,boolean neighboursReady){
		tabs.setEnabledAt(1,radioReady);
		tabs.setEnabledAt(2,neighboursReady);
		if(!tabs.isEnabledAt(tabs.getSelectedIndex()))tabs.setSelectedIndex(0);
	}

	private JPanel panel(DefaultTableModel model,String prefix){
		JTable table=new JTable(model);table.setFillsViewportHeight(true);table.setAutoCreateRowSorter(true);
		table.setBackground(new Color(0x161616));table.setForeground(Color.WHITE);table.setGridColor(new Color(0x3a3a3a));
		if(model.getColumnCount()==3){table.getColumnModel().getColumn(0).setPreferredWidth(190);table.getColumnModel().getColumn(1).setPreferredWidth(210);table.getColumnModel().getColumn(2).setPreferredWidth(390);}
		else{table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);int[] widths={110,72,100,72,120,72,310,210};for(int q=0;q<Math.min(widths.length,model.getColumnCount());q++)table.getColumnModel().getColumn(q).setPreferredWidth(widths[q]);}
		tableLayouts.install(table,prefix);
		JScrollPane scroll=new JScrollPane(table);scroll.getViewport().setBackground(Color.BLACK);
		scroll.setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
		JPanel panel=new JPanel(new BorderLayout());panel.setBackground(Color.BLACK);
		panel.setBorder(new EmptyBorder(8,8,8,8));panel.add(scroll);return panel;
	}

	private static DefaultTableModel model(String... columns){return new DefaultTableModel(columns,0){@Override public boolean isCellEditable(int r,int c){return false;}};}
	private static void add(DefaultTableModel model,String parameter,String value,String meaning){model.addRow(new Object[]{parameter,value,meaning});}
	private static String yesNo(boolean value){return value?"barred":"allowed";}
	private static String onOff(boolean value){return value?"on":"off";}
	private static String pagingNb(int i){String[] v={"4T","2T","T","T/2","T/4","T/8","T/16","T/32"};return i>=0&&i<v.length?v[i]:WAIT;}
	private static int qHyst(int i){int[] v={0,1,2,3,4,5,6,8,10,12,14,16,18,20,22,24};return i>=0&&i<v.length?v[i]:-1;}
	private static String alpha(int i){String[] v={"0","0.4","0.5","0.6","0.7","0.8","0.9","1.0"};return i>=0&&i<v.length?v[i]:WAIT;}
	private static String timer300(int i){int[] v={100,200,300,400,600,1000,1500,2000};return i>=0&&i<v.length?v[i]+" ms":WAIT;}
	private static String timer310(int i){int[] v={0,50,100,200,500,1000,2000};return i>=0&&i<v.length?v[i]+" ms":WAIT;}
	private static String timer311(int i){int[] v={1000,3000,5000,10000,15000,20000,30000};return i>=0&&i<v.length?v[i]+" ms":WAIT;}
	private static String counter310(int i){int[] v={1,2,3,4,6,8,10,20};return i>=0&&i<v.length?Integer.toString(v[i]):WAIT;}
	private static String counter311(int i){int[] v={1,2,3,4,5,6,8,10};return i>=0&&i<v.length?Integer.toString(v[i]):WAIT;}
	private static String timeAlignment(int i){String[] v={"500 ms","750 ms","1280 ms","1920 ms","2560 ms","5120 ms","10240 ms","infinity"};return i>=0&&i<v.length?v[i]:WAIT;}
	private static String bandwidthIndex(int i){String[] v={"1.4 MHz","3 MHz","5 MHz","10 MHz","15 MHz","20 MHz"};return i>=0&&i<v.length?v[i]:WAIT;}
	private static String bandwidth(int rb){switch(rb){case 6:return"1.4 MHz";case 15:return"3 MHz";case 25:return"5 MHz";case 50:return"10 MHz";case 75:return"15 MHz";case 100:return"20 MHz";default:return rb+" RB";}}
}
