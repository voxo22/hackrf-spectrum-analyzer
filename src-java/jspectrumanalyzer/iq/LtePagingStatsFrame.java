package jspectrumanalyzer.iq;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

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

/** Session-only LTE PCCH observations; subscriber identities are HMAC-anonymized. */
final class LtePagingStatsFrame extends JFrame {
	private final Supplier<LteSignalAnalyzer.Candidate> cellSupplier;
	private final DefaultTableModel eventModel=model("UE","Anonymous ID","Identity type","MMEC","Domain","Serving PLMN","Home PLMN","Country","Operator","Relation","Last SFN / subframe","Paging count","First seen","Last seen");
	private final DefaultTableModel summaryModel=model("Identity type","Domain","Serving PLMN","Home PLMN","Country","Operator","Relation","Paging records");
	private final JLabel status=new JLabel("Waiting for CRC-valid LTE PCCH paging messages...");
	private final PersistentTableLayout.Group tableLayouts=new PersistentTableLayout.Group();
	private final Timer timer;
	private int lastPci=-1,lastChecked=-1,lastAllocations=-1,lastBlocks=-1,lastRecords=-1;

	LtePagingStatsFrame(Supplier<LteSignalAnalyzer.Candidate> cellSupplier){
		super("LTE Signal Analyzer - Paging Statistics");this.cellSupplier=cellSupplier;
		setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);getContentPane().setBackground(Color.BLACK);
		status.setForeground(Color.WHITE);status.setBorder(new EmptyBorder(8,10,8,10));
		JTabbedPane tabs=new JTabbedPane();tabs.addTab("OBSERVATIONS",tablePanel(eventModel,"lte.paging.observations.table."));tabs.addTab("COUNTRY / OPERATOR SUMMARY",tablePanel(summaryModel,"lte.paging.summary.table."));
		add(SignalTesterClipboard.createDetailsHeader(getContentPane(),status),BorderLayout.NORTH);add(tabs,BorderLayout.CENTER);
		setSize(1120,480);setMinimumSize(new Dimension(820,350));
		PersistentWindowSize.install(this,"window.lte.paging.");
		timer=new Timer(500,e->refresh());timer.start();refresh();
	}
	@Override public void dispose(){timer.stop();tableLayouts.saveAndStop();super.dispose();}

	private void refresh(){
		LteSignalAnalyzer.Candidate cell=cellSupplier.get();if(cell==null){status.setText("Select an LTE PCI in the main table.");return;}
		int allocations=cell.pagingEvents.size(),blocks=cell.pagingCrcOccasions.size(),records=cell.pagingRecords.size();
		if(cell.pci==lastPci&&cell.pagingCheckedFrames==lastChecked&&allocations==lastAllocations&&blocks==lastBlocks&&records==lastRecords)return;
		lastPci=cell.pci;lastChecked=cell.pagingCheckedFrames;lastAllocations=allocations;lastBlocks=blocks;lastRecords=records;eventModel.setRowCount(0);summaryModel.setRowCount(0);
		String servingPlmn=cell.sib1.valid&&!cell.sib1.plmns.isEmpty()?cell.sib1.plmns.get(0):"--";Map<String,Client> clients=new LinkedHashMap<String,Client>();Map<String,Summary> summaries=new LinkedHashMap<String,Summary>();
		for(LteSignalAnalyzer.PagingEvent event:cell.pagingRecords){String homePlmn=event.homeMcc.length()==0?"not carried by S-TMSI":event.homeMcc+"-"+event.homeMnc,relation=relation(event,cell);Client client=clients.get(event.identityToken);if(client==null){client=new Client(clients.size()+1,event,servingPlmn,homePlmn,relation);clients.put(event.identityToken,client);}client.count++;client.lastSeen=event.timestampMillis;client.lastSfn=event.sfn;client.lastSubframe=event.subframe;
			String key=event.identityType+'|'+event.domain+'|'+homePlmn+'|'+relation;Summary summary=summaries.get(key);if(summary==null){summary=new Summary(event,servingPlmn,homePlmn,relation);summaries.put(key,summary);}summary.count++;}
		SimpleDateFormat time=new SimpleDateFormat("HH:mm:ss",Locale.US);for(Client client:clients.values())eventModel.addRow(new Object[]{"UE "+client.number,client.anonymousId,client.type,client.mmec<0?"—":String.format(Locale.US,"%d / 0x%02X",client.mmec,client.mmec),client.domain,client.servingPlmn,client.homePlmn,blank(client.country),blank(client.operator),client.relation,client.lastSfn+" / "+client.lastSubframe,client.count,time.format(new Date(client.firstSeen)),time.format(new Date(client.lastSeen))});
		for(Summary summary:summaries.values())summaryModel.addRow(new Object[]{summary.type,summary.domain,summary.servingPlmn,summary.homePlmn,blank(summary.country),blank(summary.operator),summary.relation,summary.count});
		String serving=cell.sib1.valid?String.format(Locale.US,"   PLMN %s   TAC %d   ECI %d   eNB/sector %d/%d",servingPlmn,cell.sib1.trackingAreaCode,cell.sib1.cellIdentity,cell.sib1.cellIdentity>>>8,cell.sib1.cellIdentity&0xff):"";String indications=(cell.pagingSystemInfoModification?"   SI modification indicated":"")+(cell.pagingEtwsIndication?"   ETWS indicated":"");status.setText(String.format(Locale.US,"PCI %d%s   checked: %d   P-RNTI: %d   CRC PCCH: %d   records: %d   unique UE: %d%s",cell.pci,serving,cell.pagingCheckedFrames,allocations,blocks,records,clients.size(),indications));
	}
	private static String relation(LteSignalAnalyzer.PagingEvent event,LteSignalAnalyzer.Candidate cell){if(event.homeMcc.length()==0)return"HOME PLMN NOT PRESENT";if(!cell.sib1.valid)return"UNKNOWN";String plmn=event.homeMcc+"-"+event.homeMnc;return cell.sib1.plmns.contains(plmn)?"LOCAL":"ROAMING";}
	private static String blank(String value){return value.length()==0?"—":value;}
	private JPanel tablePanel(DefaultTableModel data,String prefix){JTable table=new JTable(data);table.setAutoCreateRowSorter(true);table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);table.setFillsViewportHeight(true);table.setBackground(new Color(0x161616));table.setForeground(Color.WHITE);table.setGridColor(new Color(0x3a3a3a));table.setSelectionBackground(new Color(0x285577));for(int q=0;q<data.getColumnCount();q++)table.getColumnModel().getColumn(q).setPreferredWidth(q==8?180:q>=10?110:105);tableLayouts.install(table,prefix);JScrollPane scroll=new JScrollPane(table);scroll.setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));JPanel panel=new JPanel(new BorderLayout());panel.setBackground(Color.BLACK);panel.setBorder(new EmptyBorder(8,8,8,8));panel.add(scroll);return panel;}
	private static DefaultTableModel model(String... columns){return new DefaultTableModel(columns,0){private static final long serialVersionUID=1L;@Override public boolean isCellEditable(int row,int column){return false;}};}

	private static final class Client {final int number,mmec;final String anonymousId,type,domain,country,operator,servingPlmn,homePlmn,relation;final long firstSeen;long lastSeen;int count,lastSfn,lastSubframe;Client(int number,LteSignalAnalyzer.PagingEvent event,String servingPlmn,String homePlmn,String relation){this.number=number;mmec=event.mmec;anonymousId=event.identityToken.substring(0,8).toUpperCase(Locale.ROOT);type=event.identityType;domain=event.domain;country=event.country;operator=event.operator;this.servingPlmn=servingPlmn;this.homePlmn=homePlmn;this.relation=relation;firstSeen=event.timestampMillis;lastSeen=event.timestampMillis;lastSfn=event.sfn;lastSubframe=event.subframe;}}
	private static final class Summary {final String type,domain,country,operator,servingPlmn,homePlmn,relation;int count;Summary(LteSignalAnalyzer.PagingEvent event,String servingPlmn,String homePlmn,String relation){type=event.identityType;domain=event.domain;country=event.country;operator=event.operator;this.servingPlmn=servingPlmn;this.homePlmn=homePlmn;this.relation=relation;}}
}
