package net.minex.moment.client.replay;

import java.nio.file.Path;

/** One row/card in the replay library. */
record ReplayEntry(
		Path file,
		String id,
		long createdUtc,
		long durationMs,
		long sizeBytes,
		boolean playable,
		boolean salvaged,
		String fileName,
		String gameVersion,
		int protocol,
		String worldName,
		String serverName,
		String playerName,
		String clipType,
		long clipStartMs,
		long clipEndMs,
		int bookmarkCount,
		String displayName) {

	boolean isShadow() {
		return "shadow".equalsIgnoreCase(clipType);
	}

	boolean isClip() {
		return "clip".equalsIgnoreCase(clipType);
	}

	/** User-visible clip duration in ms (without hidden shadow/mid-session pre-roll). */
	long clipDurationMs() {
		if (clipEndMs > clipStartMs && clipEndMs > 0L) {
			long boundedEnd = durationMs > 0L ? Math.min(durationMs, clipEndMs) : clipEndMs;
			return Math.max(0L, boundedEnd - Math.max(0L, clipStartMs));
		}
		return durationMs;
	}

	String effectiveTitle() {
		if (displayName != null && !displayName.isBlank()) {
			return displayName;
		}
		if (worldName != null && !worldName.isBlank() && !"unknown".equalsIgnoreCase(worldName)) {
			return worldName;
		}
		if (serverName != null && !serverName.isBlank() && !"session".equalsIgnoreCase(serverName)) {
			return serverName;
		}
		return fileName;
	}
}
