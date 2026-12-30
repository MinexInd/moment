package net.minex.moment.client.replay;

import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Links consecutive .moment recordings captured across server hops or world switches
 * into one unified ReplayProject so each connection stays independently crash-safe.
 */
public final class RecordingSessionTracker {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	static final long SESSION_MAX_GAP_MS = 10L * 60L * 1000L;
	private static final DateTimeFormatter TITLE_TIME =
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneId.systemDefault());

	public record Chapter(
			Path file,
			String replayId,
			String label,
			long startMs,
			long endMs,
			long durationMs
	) {
	}

	private static final Object LOCK = new Object();
	private static boolean armed;
	private static long lastDisconnectWallMs;
	private static long sessionStartedWallMs;
	private static final List<Chapter> chapters = new ArrayList<>();
	private static ReplayProject sessionProject;

	private RecordingSessionTracker() {
	}

	public static void arm(long nowMs) {
		synchronized (LOCK) {
			if (!armed) {
				resetLocked();
				armed = true;
				sessionStartedWallMs = nowMs;
			}
		}
	}

	public static void onWorldDisconnect(long nowMs) {
		synchronized (LOCK) {
			if (armed || !chapters.isEmpty()) {
				lastDisconnectWallMs = nowMs;
			}
		}
	}

	public static boolean isArmed() {
		synchronized (LOCK) {
			return armed;
		}
	}

	public static int chapterCount() {
		synchronized (LOCK) {
			return chapters.size();
		}
	}

	public static ReplayProject activeProject() {
		synchronized (LOCK) {
			return sessionProject;
		}
	}

	public static ReplayProject finishSession() {
		synchronized (LOCK) {
			ReplayProject result = sessionProject;
			resetLocked();
			return result;
		}
	}

	public static void reset() {
		synchronized (LOCK) {
			resetLocked();
		}
	}

	private static void resetLocked() {
		armed = false;
		lastDisconnectWallMs = 0L;
		sessionStartedWallMs = 0L;
		chapters.clear();
		sessionProject = null;
	}

	public static ReplayProject onRecordingSaved(Path file, boolean keepAcrossServers, boolean autoRecord) {
		if (!keepAcrossServers || file == null || !Files.isRegularFile(file)) {
			return null;
		}
		String fileName = file.getFileName().toString();
		if (fileName.startsWith("clip_")) {
			return null;
		}
		try (MomentReader reader = new MomentReader(file)) {
			long durationMs = reader.durationMs();
			if (durationMs <= 0L) {
				return null;
			}
			MomentFormat.HeaderInfo header = reader.header();
			return onChapterSaved(file, header, durationMs, keepAcrossServers, autoRecord, System.currentTimeMillis());
		} catch (IOException e) {
			LOGGER.warn("could not inspect saved chapter {}: {}", fileName, e.toString());
			return null;
		}
	}

	/**
	 * Appends a finalized chapter to the active multi-server session. Creates a named
	 * ReplayProject only once a second chapter lands so single-server clips stay plain recordings.
	 */
	public static ReplayProject onChapterSaved(
			Path file,
			MomentFormat.HeaderInfo header,
			long durationMs,
			boolean keepAcrossServers,
			boolean autoRecord,
			long nowMs
	) {
		return onChapterSaved(file, header, durationMs, keepAcrossServers, autoRecord, nowMs, ReplayProject::save);
	}

	static ReplayProject onChapterSaved(
			Path file,
			MomentFormat.HeaderInfo header,
			long durationMs,
			boolean keepAcrossServers,
			boolean autoRecord,
			long nowMs,
			Consumer<ReplayProject> persist
	) {
		if (!keepAcrossServers || file == null || durationMs <= 0L) {
			return null;
		}
		synchronized (LOCK) {
			if (!armed && !autoRecord) {
				return null;
			}
			// Split unrelated play sessions if the player stayed disconnected past the gap window.
			if (lastDisconnectWallMs > 0L && nowMs - lastDisconnectWallMs > SESSION_MAX_GAP_MS) {
				chapters.clear();
				sessionProject = null;
				sessionStartedWallMs = nowMs;
			}
			if (!armed) {
				armed = true;
				sessionStartedWallMs = nowMs;
			}
			lastDisconnectWallMs = 0L;

			String fileName = file.getFileName().toString();
			for (Chapter existing : chapters) {
				if (existing.file().getFileName().toString().equals(fileName)) {
					return sessionProject;
				}
			}

			String replayId = header != null && header.replayId() != null ? header.replayId() : "";
			String label = resolveLabel(header, fileName);
			chapters.add(new Chapter(file, replayId, label, 0L, durationMs, durationMs));

			if (chapters.size() < 2) {
				return null;
			}

			return syncProjectLocked(nowMs, persist != null ? persist : ReplayProject::save);
		}
	}

	private static ReplayProject syncProjectLocked(long nowMs, Consumer<ReplayProject> persist) {
		Chapter first = chapters.getFirst();
		if (sessionProject == null) {
			long started = sessionStartedWallMs > 0L ? sessionStartedWallMs : nowMs;
			ReplayProject created = new ReplayProject();
			created.projectId = "proj-" + UUID.randomUUID().toString().substring(0, 8);
			created.namedProject = true;
			created.replayId = first.replayId();
			created.primaryRecording = first.file().getFileName().toString();
			created.displayName = "Session " + TITLE_TIME.format(Instant.ofEpochMilli(started));
			created.createdUtc = nowMs;
			sessionProject = created;
		}

		sessionProject.clipSegments.clear();
		long totalMs = 0L;
		for (Chapter ch : chapters) {
			String recName = ch.file().getFileName().toString();
			sessionProject.clipSegments.add(
					new ReplayProject.ClipSegment(ch.startMs(), ch.endMs(), 1.0, recName, 0, ch.label()));
			totalMs += Math.max(0L, ch.endMs() - ch.startMs());
		}
		sessionProject.trimInMs = first.startMs();
		sessionProject.trimOutMs = Math.max(first.startMs(), first.endMs());
		sessionProject.updatedUtc = nowMs;
		persist.accept(sessionProject);
		LOGGER.info("multi-server session updated: {} ({} chapters, {} ms)",
				sessionProject.displayName, chapters.size(), totalMs);
		return sessionProject;
	}

	private static String resolveLabel(MomentFormat.HeaderInfo header, String fileName) {
		if (header != null && header.worldName() != null && !header.worldName().isBlank()) {
			return header.worldName().trim();
		}
		return fileName.replaceFirst("\\.(moment|mrec)$", "");
	}
}
