package jspectrumanalyzer.iq;

import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.JTable;
import javax.swing.SwingUtilities;

/** Headless regression for automatic GNSS constellation display and retention. */
public final class GnssL1OverviewPanelTest {
	public static void main(String[] args) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			File settings;
			try { settings = File.createTempFile("hackrf-gnss-table-", ".ini"); }
			catch (Exception e) { throw new RuntimeException(e); }
			settings.deleteOnExit();
			GnssL1OverviewPanel panel = new GnssL1OverviewPanel(new GpsL1SatelliteTablePanel(settings));
			JTable table = (JTable) find(panel, JTable.class).get(0);

			panel.refresh(null, null, null, 1_575_420_000L, 2_600_000);
			if (table.getRowCount() != 0 || !labelText(panel).contains("GPS  |"))
				throw new AssertionError("2.6 MS/s GNSS flow must enable only GPS");
			panel.refresh(null, null, null, 1_575_420_000L, 3_400_000);
			if (!labelText(panel).contains("GPS + BeiDou"))
				throw new AssertionError("BeiDou was not attached automatically");
			panel.refresh(null, null, null, 1_575_420_000L, 5_000_000);
			if (!labelText(panel).contains("GPS + Galileo + BeiDou"))
				throw new AssertionError("Full-band GNSS view did not attach all constellations");

			GpsL1SignalAnalyzer.Satellite candidate = satellite(9, false);
			panel.refresh(result(candidate, 0), null, null, 1_575_420_000L, 5_000_000);
			if (table.getRowCount() != 0)
				throw new AssertionError("Unconfirmed acquisition candidates must stay hidden");
			GpsL1SignalAnalyzer.Satellite detected = satellite(7, true);
			panel.refresh(result(detected, 1), null, null, 1_575_420_000L, 5_000_000);
			if (table.getRowCount() != 1 || !"G07".equals(table.getValueAt(0, 0)))
				throw new AssertionError("Detected satellite missing");
			panel.refresh(null, null, null, 1_575_420_000L, 5_000_000);
			if (table.getRowCount() != 1 || !"Signal lost (retained)".equals(table.getValueAt(0, 1)))
				throw new AssertionError("Previously detected satellite was not retained");
		});
		System.out.println("GNSS automatic constellation display test passed");
	}

	private static GpsL1SignalAnalyzer.Result result(GpsL1SignalAnalyzer.Satellite satellite, int acquired) {
		return new GpsL1SignalAnalyzer.Result(1_575_420_000L, 5_000_000, 5000,
				"test", Collections.singletonList(satellite), acquired, 0);
	}

	private static GpsL1SignalAnalyzer.Satellite satellite(int prn, boolean acquired) {
		return new GpsL1SignalAnalyzer.Satellite(prn, 0, 0, 0, 0d, 100d, 1d,
				50d, 20, 1d, acquired, acquired);
	}

	private static String labelText(Container root) {
		StringBuilder text = new StringBuilder();
		for (Component component : find(root, javax.swing.JLabel.class))
			text.append(((javax.swing.JLabel) component).getText()).append('\n');
		return text.toString();
	}

	private static List<Component> find(Container root, Class<?> type) {
		List<Component> found = new ArrayList<Component>();
		for (Component component : root.getComponents()) {
			if (type.isInstance(component)) found.add(component);
			if (component instanceof Container) found.addAll(find((Container) component, type));
		}
		return found;
	}
}
