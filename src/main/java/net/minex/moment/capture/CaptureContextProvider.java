package net.minex.moment.capture;

/**
 * Supplies client-side world/server/player context to {@link ClientboundCapture}
 * without introducing client-only dependencies into the common source set.
 */
public interface CaptureContextProvider {
	Context current();

	record Context(String serverName, String worldName, String dimension, String playerName) {
		public static final Context EMPTY = new Context("", "", "", "");

		public Context {
			serverName = serverName == null ? "" : serverName;
			worldName = worldName == null ? "" : worldName;
			dimension = dimension == null ? "" : dimension;
			playerName = playerName == null ? "" : playerName;
		}
	}
}
