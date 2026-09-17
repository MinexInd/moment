package net.minex.moment.capture;

/** Immutable snapshot of the active capture session's health and queue metrics. */
public record CaptureHealth(
		boolean active,
		boolean paused,
		boolean shadowOnly,
		long elapsedMs,
		long bytesWritten,
		int queueFillPercent,
		long droppedFrames,
		int bookmarkCount,
		boolean deflateFallback,
		String lastError) {
	public static final CaptureHealth INACTIVE =
			new CaptureHealth(false, false, false, 0L, 0L, 0, 0L, 0, false, null);
}
