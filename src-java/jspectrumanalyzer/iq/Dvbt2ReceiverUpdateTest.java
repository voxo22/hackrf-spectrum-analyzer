package jspectrumanalyzer.iq;

import java.io.RandomAccessFile;

/** Replay several captures to verify the cached-lock update path. */
public final class Dvbt2ReceiverUpdateTest {
	public static void main(String[] args) throws Exception {
		boolean consecutive = args.length > 1 && "--consecutive".equals(args[1]);
		int captures = args.length > 2 ? Integer.parseInt(args[2]) : 3;
		byte[][] windows = new byte[consecutive ? captures : 1][10_000_000];
		try (RandomAccessFile file = new RandomAccessFile(args[0], "r")) {
			file.seek(44); for (byte[] window : windows) file.readFully(window);
		}
		for (byte[] iq : windows) for (int i = 0; i < iq.length; i++) iq[i] = (byte) ((iq[i] & 255) - 128);
		try (Dvbt2Receiver receiver = new Dvbt2Receiver(10_000_000)) {
			java.lang.reflect.Field busyField=Dvbt2Receiver.class.getDeclaredField("busy");busyField.setAccessible(true);
			float[] previous = null;
			for (int capture = 0; capture < captures; capture++) {
				long start = System.nanoTime(), deadline = start + 30_000_000_000L;
				boolean submitted=false;
				while (true) {
					Dvbt2Receiver.View view = receiver.view();
					if (submitted && "Constellation tracking".equals(view.state) && view.data.length > 100 && view.data != previous) {
						if (view.p1.length == 0 || view.p2.length == 0) throw new AssertionError("missing constellations");
						double error=0,energy=0,normalization=Math.sqrt(170);
						for(float component:view.data){double scaled=component*normalization;double nearest=Math.max(-15,Math.min(15,2*Math.rint((scaled-1)/2)+1));double delta=component-nearest/normalization;error+=delta*delta;energy+=component*component;}
						if(10*Math.log10(energy/error)<25)throw new AssertionError("degraded PLP constellation");
						previous = view.data;
						System.out.printf(java.util.Locale.US, "DVB-T2 capture %d: %.0f ms%n", capture + 1, (System.nanoTime() - start) / 1e6);
						break;
					}
					if (System.nanoTime() >= deadline) throw new AssertionError("timed out: " + view.state);
					if(!submitted){synchronized(receiver){if(!busyField.getBoolean(receiver)){byte[] iq=windows[consecutive?capture:0];receiver.offer(iq,iq.length);submitted=true;}}}
					Thread.sleep(10);
				}
			}
		}
	}
}
