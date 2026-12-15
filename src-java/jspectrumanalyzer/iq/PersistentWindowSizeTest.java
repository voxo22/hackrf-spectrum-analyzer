package jspectrumanalyzer.iq;

import java.awt.Dimension;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

public final class PersistentWindowSizeTest {
	private PersistentWindowSizeTest() { }

	public static void main(String[] args) throws Exception {
		File settings = File.createTempFile("hackrf-window-size-", ".ini");
		settings.deleteOnExit();
		Properties initial = new Properties();
		initial.setProperty("existing.setting", "preserved");
		try (FileOutputStream output = new FileOutputStream(settings)) { initial.store(output, "test"); }

		PersistentWindowSize.saveSize(settings, "window.wifi.", new Dimension(900, 570));
		Dimension restored = PersistentWindowSize.loadSize(settings, "window.wifi.",
				new Dimension(640, 420), new Dimension(1920, 1080));
		assertTrue(restored != null && restored.width == 900 && restored.height == 570,
				"saved size did not round-trip");

		Dimension clamped = PersistentWindowSize.loadSize(settings, "window.wifi.",
				new Dimension(640, 420), new Dimension(800, 500));
		assertTrue(clamped != null && clamped.width == 800 && clamped.height == 500,
				"saved size was not clamped to the available desktop");

		Properties after = new Properties();
		try (FileInputStream input = new FileInputStream(settings)) { after.load(input); }
		assertTrue("preserved".equals(after.getProperty("existing.setting")),
				"saving a window size discarded another setting");
		System.out.println("Persistent window size tests passed");
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
