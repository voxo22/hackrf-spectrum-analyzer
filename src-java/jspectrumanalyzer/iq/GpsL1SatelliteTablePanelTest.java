package jspectrumanalyzer.iq;

import java.awt.Color;
import java.awt.Component;
import java.io.File;
import java.util.Collections;

import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

/** Headless UI regression for the compact automatic GNSS satellite table. */
public final class GpsL1SatelliteTablePanelTest {
	public static void main(String[] args) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			File settings;
			try { settings = File.createTempFile("hackrf-gnss-table-", ".ini"); }
			catch (Exception e) { throw new RuntimeException(e); }
			settings.deleteOnExit();
			GpsL1SatelliteTablePanel panel = new GpsL1SatelliteTablePanel(settings);
			GpsL1SignalAnalyzer.Satellite satellite = new GpsL1SignalAnalyzer.Satellite(
					7, 0, 0, 0, 0d, 100d, 1d, 50d, 20, 1d, true, true);
			GpsL1SignalAnalyzer.Result result = new GpsL1SignalAnalyzer.Result(
					1_575_420_000L, 2_600_000, 2600, "one acquired",
					Collections.singletonList(satellite), 1, 1);
			panel.refresh(result, null, null, 1_575_420_000L, 2_600_000);
			JTable table = table(panel);
			if (table.getRowCount() != 1 || !"G07".equals(table.getValueAt(0, 0)))
				throw new AssertionError("Compact GNSS table did not show the acquired satellite");
			if (!Color.WHITE.equals(table.getForeground())
					|| !Color.WHITE.equals(table.getTableHeader().getForeground()))
				throw new AssertionError("GNSS table colors changed");
			panel.refresh(null, null, null, 1_575_420_000L, 2_600_000);
			if (table.getRowCount() != 1 || !"Signal lost (retained)".equals(table.getValueAt(0, 1)))
				throw new AssertionError("Lost GNSS satellite was not retained");
		});
		System.out.println("Compact automatic GNSS table test passed");
	}

	private static JTable table(GpsL1SatelliteTablePanel panel) {
		for (Component component : panel.getComponents()) if (component instanceof JScrollPane)
			return (JTable) ((JScrollPane) component).getViewport().getView();
		throw new AssertionError("GNSS table missing");
	}
}
