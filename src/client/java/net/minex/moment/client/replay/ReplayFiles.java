package net.minex.moment.client.replay;

import net.fabricmc.loader.api.FabricLoader;
import net.minex.moment.capture.CaptureSession;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Recording discovery and cheap metadata reads for the replay library. */
public final class ReplayFiles {
	private ReplayFiles() {
	}

	public static Path recordingsDir() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("recordings");
	}

	public static Path rendersDir() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("renders");
	}

	static Path latestPlayable() throws IOException {
		return scan().stream()
				.filter(ReplayEntry::playable)
				.map(ReplayEntry::file)
				.findFirst()
				.orElse(null);
	}

	public static Path resolveRecording(String fileName) {
		if (fileName == null || fileName.isBlank()) {
			return null;
		}
		Path direct = Path.of(fileName);
		if (direct.isAbsolute() && Files.isRegularFile(direct)) {
			return direct;
		}
		Path primary = recordingsDir().resolve(fileName);
		if (Files.isRegularFile(primary)) {
			return primary;
		}
		Path legacy = FabricLoader.getInstance().getGameDir().resolve("mcrec").resolve("recordings").resolve(fileName);
		if (Files.isRegularFile(legacy)) {
			return legacy;
		}
		return null;
	}

	public static List<ReplayEntry> scan() throws IOException {
		ClientboundCapture.awaitPendingCloses(5_000L);
		ClientboundCapture.recoverOrphanedRecordingsOnce();
		CaptureSession recording = ClientboundCapture.active();
		Path recordingFile = recording == null ? null : recording.file().toAbsolutePath().normalize();
		List<ReplayEntry> entries = new ArrayList<>();
		java.util.Set<Path> seen = new java.util.HashSet<>();

		List<Path> dirs = List.of(
				recordingsDir(),
				FabricLoader.getInstance().getGameDir().resolve("mcrec").resolve("recordings"));
		for (Path dir : dirs) {
			if (!Files.isDirectory(dir)) {
				continue;
			}
			try (Stream<Path> files = Files.list(dir)) {
				for (Path file : files.filter(p -> MomentFormat.isRecordingFileName(p.getFileName().toString())).toList()) {
					Path norm = file.toAbsolutePath().normalize();
					if ((recordingFile != null && norm.equals(recordingFile)) || !seen.add(norm)) {
						continue;
					}
					entries.add(read(file));
				}
			}
		}
		entries.sort(Comparator.comparingLong(ReplayEntry::createdUtc).reversed()
				.thenComparing(e -> e.file().getFileName().toString()));
		return entries;
	}

	static String idOf(Path file) throws IOException {
		try (MomentReader reader = new MomentReader(file)) {
			return idOf(reader.header(), file.getFileName().toString());
		}
	}

	private static String idOf(MomentFormat.HeaderInfo header, String fileName) {
		return header.replayId() == null || header.replayId().isBlank()
				? "legacy-" + header.createdEpochUtc() + "-" + fileName.hashCode()
				: header.replayId();
	}

	private static ReplayEntry read(Path file) {
		String name = file.getFileName().toString();
		long size;
		try {
			size = Files.size(file);
		} catch (IOException e) {
			size = 0;
		}
		try (MomentReader reader = new MomentReader(file)) {
			MomentFormat.HeaderInfo h = reader.header();
			long duration = Math.max(0L, reader.durationMs());
			if (duration == 0L) {
				for (MomentReader.Segment segment : reader.segments()) {
					duration = Math.max(duration, segment.tEndMs());
				}
			}
			boolean playable = h.playable() || name.startsWith("live-config-");
			String id = idOf(h, name);
			ReplayProject project = ReplayProject.loadIfExists(id);
			String displayName = project != null ? project.displayName() : "";
			return new ReplayEntry(
					file,
					id,
					h.createdEpochUtc(),
					duration,
					size,
					playable,
					reader.salvaged(),
					name,
					safe(h.gameVersion()),
					h.protocol(),
					safe(h.worldName()),
					safe(h.serverName()),
					safe(h.playerName()),
					safe(h.clipType()),
					h.clipStartMs(),
					h.clipEndMs(),
					reader.bookmarks().size(),
					displayName);
		} catch (IOException e) {
			long modified;
			try {
				modified = Files.getLastModifiedTime(file).toMillis();
			} catch (IOException ignored) {
				modified = 0;
			}
			return new ReplayEntry(file, "legacy-" + modified, modified, 0, size, false, false, name, "", 0,
					"", "", "", "session", 0L, -1L, 0, "");
		}
	}

	private static String safe(String value) {
		return value == null ? "" : value;
	}
}
