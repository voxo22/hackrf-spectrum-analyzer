package jspectrumanalyzer.iq;

import java.awt.BorderLayout;
import java.awt.Color;

import javax.swing.JPanel;

/** Displays the automatic multi-constellation GNSS L1 satellite table. */
final class GnssL1OverviewPanel extends JPanel {
	private final GpsL1SatelliteTablePanel satellitePanel;
	private GpsL1SignalAnalyzer.Result displayedGpsResult;
	private GalileoE1SignalAnalyzer.Result displayedGalileoResult;
	private BeiDouB1cSignalAnalyzer.Result displayedBeidouResult;
	private long displayedCenterHz = Long.MIN_VALUE;
	private int displayedSampleRateHz = -1;

	GnssL1OverviewPanel(GpsL1SatelliteTablePanel satellitePanel) {
		super(new BorderLayout());
		this.satellitePanel = satellitePanel;
		setBackground(Color.BLACK);
		add(satellitePanel, BorderLayout.CENTER);
	}

	void refresh(GpsL1SignalAnalyzer.Result gpsResult, GalileoE1SignalAnalyzer.Result galileoResult,
			BeiDouB1cSignalAnalyzer.Result beidouResult, long centerHz, int sampleRateHz) {
		if (gpsResult == displayedGpsResult && galileoResult == displayedGalileoResult
				&& beidouResult == displayedBeidouResult && centerHz == displayedCenterHz
				&& sampleRateHz == displayedSampleRateHz) return;
		displayedGpsResult = gpsResult;
		displayedGalileoResult = galileoResult;
		displayedBeidouResult = beidouResult;
		displayedCenterHz = centerHz;
		displayedSampleRateHz = sampleRateHz;
		satellitePanel.refresh(gpsResult, galileoResult, beidouResult, centerHz, sampleRateHz);
	}
}
