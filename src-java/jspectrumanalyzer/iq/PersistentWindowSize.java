package jspectrumanalyzer.iq;

import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

import javax.swing.JFrame;
import javax.swing.Timer;

/** Persists each analyzer window's width and height in the shared settings file. */
final class PersistentWindowSize {
	private static final String INSTALLED_PROPERTY = PersistentWindowSize.class.getName() + ".installed";
	private final JFrame window;
	private final File settingsFile;
	private final String prefix;
	private final Timer saveTimer;

	static void install(JFrame window, String prefix) {
		if (window == null || prefix == null || prefix.length() == 0
				|| Boolean.TRUE.equals(window.getRootPane().getClientProperty(INSTALLED_PROPERTY))) return;
		window.getRootPane().putClientProperty(INSTALLED_PROPERTY, Boolean.TRUE);
		new PersistentWindowSize(window, PersistentTableLayout.DEFAULT_SETTINGS_FILE, prefix).install();
	}

	private PersistentWindowSize(JFrame window, File settingsFile, String prefix) {
		this.window = window;
		this.settingsFile = settingsFile;
		this.prefix = prefix;
		saveTimer = new Timer(450, event -> save());
		saveTimer.setRepeats(false);
	}

	private void install() {
		Dimension minimum = window.getMinimumSize();
		Dimension maximum = maximumWindowSize();
		Dimension restored = loadSize(settingsFile, prefix, minimum, maximum);
		if (restored != null) window.setSize(restored);
		window.addComponentListener(new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) {
				if ((window.getExtendedState() & Frame.MAXIMIZED_BOTH) == 0) saveTimer.restart();
			}
		});
		window.addWindowListener(new WindowAdapter() {
			@Override public void windowClosing(WindowEvent event) { saveAndStop(); }
			@Override public void windowClosed(WindowEvent event) { saveAndStop(); }
		});
	}

	private void saveAndStop() {
		saveTimer.stop();
		if ((window.getExtendedState() & Frame.MAXIMIZED_BOTH) == 0) save();
	}

	private void save() {
		Dimension size = window.getSize();
		if (size.width > 0 && size.height > 0) saveSize(settingsFile, prefix, size);
	}

	private static Dimension maximumWindowSize() {
		try {
			if (!GraphicsEnvironment.isHeadless()) {
				Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				return new Dimension(Math.max(320, bounds.width), Math.max(240, bounds.height));
			}
		} catch (RuntimeException ignored) { }
		return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
	}

	static Dimension loadSize(File file, String prefix, Dimension minimum, Dimension maximum) {
		if (file == null || !file.isFile()) return null;
		Properties properties;
		synchronized (PersistentTableLayout.class) { properties = load(file); }
		int width = parse(properties.getProperty(prefix + "width"));
		int height = parse(properties.getProperty(prefix + "height"));
		int minWidth = Math.max(320, minimum == null ? 0 : minimum.width);
		int minHeight = Math.max(240, minimum == null ? 0 : minimum.height);
		if (width < minWidth || height < minHeight) return null;
		int maxWidth = maximum == null ? Integer.MAX_VALUE : Math.max(minWidth, maximum.width);
		int maxHeight = maximum == null ? Integer.MAX_VALUE : Math.max(minHeight, maximum.height);
		return new Dimension(Math.min(width, maxWidth), Math.min(height, maxHeight));
	}

	static void saveSize(File file, String prefix, Dimension size) {
		if (file == null || prefix == null || size == null || size.width <= 0 || size.height <= 0) return;
		synchronized (PersistentTableLayout.class) {
			Properties properties = load(file);
			properties.setProperty(prefix + "width", Integer.toString(size.width));
			properties.setProperty(prefix + "height", Integer.toString(size.height));
			try (FileOutputStream output = new FileOutputStream(file)) {
				properties.store(output, "HackRF IQ Analyzer settings");
			} catch (IOException ignored) { }
		}
	}

	private static Properties load(File file) {
		Properties properties = new Properties();
		if (file == null || !file.isFile()) return properties;
		try (FileInputStream input = new FileInputStream(file)) {
			properties.load(input);
		} catch (IOException ignored) { }
		return properties;
	}

	private static int parse(String value) {
		try { return Integer.parseInt(value == null ? "" : value.trim()); }
		catch (NumberFormatException invalid) { return -1; }
	}
}
