package net.minex.moment.client.export;

import java.nio.file.Path;

/** Snapshot of an active or recently finished export job, read by UI overlays. */
public record ExportProgress(
		boolean running,
		boolean finishing,
		boolean cancelled,
		long framesRendered,
		long framesWritten,
		long estimatedTotalFrames,
		double percent,
		long elapsedMs,
		long etaMs,
		double effectiveFps,
		String encoderId,
		Path outputFile,
		String phase,
		String failure
) {
	public static final ExportProgress IDLE = new ExportProgress(
			false, false, false, 0L, 0L, 0L, 0.0, 0L, -1L, 0.0, "", null, "idle", null
	);
}
