package net.minex.moment.capture;

/** Runtime configuration for automatic capture, shadow-clip buffering, and size limits. */
public record CaptureConfig(boolean autoRecord, boolean shadowMode, int shadowDurationSec, long maxFileSizeBytes) {
	public static final CaptureConfig DEFAULT = new CaptureConfig(true, true, 60, 0L);
}
