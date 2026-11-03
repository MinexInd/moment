package net.minex.moment.client.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minex.moment.rec.MomentFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Editor project JSON under moment/projects/<id>.json.
 * Named projects are distinct from raw recordings and can sequence clips across multiple recordings.
 */
public final class ReplayProject {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	public static final String SCHEMA = "MPROJ-2";

	public record ClipSegment(
			long startMs,
			long endMs,
			double speed,
			String recordingFile,
			int track,
			String label) {
		public ClipSegment(long startMs, long endMs, double speed) {
			this(startMs, endMs, speed, "", 0, "");
		}

		public ClipSegment {
			startMs = Math.max(0L, startMs);
			endMs = Math.max(startMs, endMs);
			speed = Math.max(0.05, Math.min(8.0, speed));
			recordingFile = recordingFile == null ? "" : recordingFile.trim();
			track = Math.max(0, Math.min(1, track));
			label = label == null ? "" : label.trim();
		}

		public long durationMs() {
			return Math.max(0L, endMs - startMs);
		}

		public long outputDurationMs() {
			return Math.max(1L, Math.round(durationMs() / speed));
		}

		public ClipSegment withBounds(long newStart, long newEnd) {
			return new ClipSegment(newStart, newEnd, speed, recordingFile, track, label);
		}

		public ClipSegment withSpeed(double newSpeed) {
			return new ClipSegment(startMs, endMs, newSpeed, recordingFile, track, label);
		}

		public ClipSegment withTrack(int newTrack) {
			return new ClipSegment(startMs, endMs, speed, recordingFile, newTrack, label);
		}

		public ClipSegment withLabel(String newLabel) {
			return new ClipSegment(startMs, endMs, speed, recordingFile, track, newLabel);
		}
	}

	public record VisualEffects(float cameraShake) {
		public static final VisualEffects DEFAULT = new VisualEffects(0.0f);

		public VisualEffects {
			cameraShake = Math.max(0.0f, Math.min(1.0f, cameraShake));
		}

		public boolean isDefault() {
			return cameraShake < 0.005f;
		}
	}

	public record AudioTrack(String filePath, float volume, long offsetMs) {
		public AudioTrack {
			filePath = filePath == null ? "" : filePath.trim();
			volume = Math.max(0.0f, Math.min(2.0f, volume));
			offsetMs = Math.max(0L, offsetMs);
		}
	}

	public String schema = SCHEMA;
	public String projectId = "";
	public boolean namedProject = false;
	public String primaryRecording = "";
	public long createdUtc = 0L;
	public long updatedUtc = 0L;
	public String replayId = "";
	public String displayName = "";
	public long trimInMs = 0L;
	public long trimOutMs = -1L;
	public List<CameraKeyframe> cameraKeyframes = new ArrayList<>();
	public List<SpeedSegment> speedSegments = new ArrayList<>();
	public List<ClipSegment> clipSegments = new ArrayList<>();
	public VisualEffects effects = VisualEffects.DEFAULT;
	public AudioTrack audioTrack;
	public Float gameAudioVolume;
	public Boolean includeHudAndGuis;
	public Boolean showHud;
	public Boolean showChat;
	public Boolean showBossBar;
	public Boolean showScoreboard;
	public Boolean ruleOfThirds;

	public ReplayProject() {
	}

	public static Path directory() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("projects");
	}

	public static Path fileFor(String storageId) {
		String safe = storageId == null || storageId.isBlank() ? "legacy" : storageId.replaceAll("[^a-zA-Z0-9._-]", "_");
		return directory().resolve(safe + ".json");
	}

	public String storageKey() {
		if (projectId != null && !projectId.isBlank()) {
			return projectId;
		}
		return replayId == null ? "" : replayId;
	}

	public boolean isNamedProject() {
		return namedProject && projectId != null && !projectId.isBlank();
	}

	public static ReplayProject createNamed(
			String name,
			Path recordingFile,
			String replayId,
			MomentFormat.HeaderInfo header,
			long durationMs) {
		ReplayProject proj = new ReplayProject();
		proj.projectId = "proj-" + UUID.randomUUID().toString().substring(0, 8);
		proj.namedProject = true;
		proj.replayId = replayId == null ? "" : replayId;
		proj.primaryRecording = recordingFile == null ? "" : recordingFile.getFileName().toString();
		proj.displayName = name == null || name.isBlank() ? "Untitled Project" : name.trim();
		long now = System.currentTimeMillis();
		proj.createdUtc = now;
		proj.updatedUtc = now;

		long start = 0L;
		long end = Math.max(0L, durationMs);
		if (header != null && (header.clipEndMs() > 0 || header.clipStartMs() > 0)) {
			start = Math.max(0L, header.clipStartMs());
			if (header.clipEndMs() > 0) {
				end = durationMs > 0 ? Math.min(durationMs, header.clipEndMs()) : header.clipEndMs();
			}
		}
		proj.trimInMs = start;
		proj.trimOutMs = end > 0 ? end : -1L;
		if (end > start) {
			String clipLabel = header != null && header.worldName() != null && !header.worldName().isBlank()
					? header.worldName()
					: stripExtension(proj.primaryRecording);
			proj.clipSegments.add(new ClipSegment(start, end, 1.0, proj.primaryRecording, 0, clipLabel));
		}
		proj.normalize(proj.replayId);
		proj.save();
		return proj;
	}

	public static List<ReplayProject> listNamedProjects() {
		Path dir = directory();
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		List<ReplayProject> out = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			for (Path file : files.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json")).toList()) {
				try {
					ReplayProject p = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ReplayProject.class);
					if (p != null && p.namedProject) {
						String stem = stripExtension(file.getFileName().toString());
						if (p.projectId == null || p.projectId.isBlank()) {
							p.projectId = stem;
						}
						p.normalize(p.replayId);
						out.add(p);
					}
				} catch (Exception e) {
					LOGGER.warn("skipping unreadable project {}", file, e);
				}
			}
		} catch (IOException e) {
			LOGGER.warn("could not scan projects directory {}", dir, e);
		}
		out.sort(Comparator.comparingLong((ReplayProject p) -> Math.max(p.updatedUtc, p.createdUtc)).reversed()
				.thenComparing(ReplayProject::displayName, String.CASE_INSENSITIVE_ORDER));
		return out;
	}

	public static ReplayProject loadByProjectId(String projectId) {
		if (projectId == null || projectId.isBlank()) {
			return null;
		}
		Path file = fileFor(projectId);
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			ReplayProject project = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ReplayProject.class);
			if (project == null) {
				return null;
			}
			if (project.projectId == null || project.projectId.isBlank()) {
				project.projectId = projectId;
			}
			project.normalize(project.replayId);
			return project;
		} catch (Exception e) {
			LOGGER.warn("could not read project {}", file, e);
			return null;
		}
	}

	public static boolean deleteProjectFile(String storageId) {
		if (storageId == null || storageId.isBlank()) {
			return false;
		}
		try {
			return Files.deleteIfExists(fileFor(storageId));
		} catch (IOException e) {
			LOGGER.warn("could not delete project {}", storageId, e);
			return false;
		}
	}

	public static ReplayProject loadIfExists(String replayId) {
		Path file = fileFor(replayId);
		if (!Files.isRegularFile(file)) {
			String safe = replayId == null || replayId.isBlank() ? "legacy" : replayId.replaceAll("[^a-zA-Z0-9._-]", "_");
			Path legacy = FabricLoader.getInstance().getGameDir().resolve("mcrec").resolve("projects").resolve(safe + ".json");
			if (!Files.isRegularFile(legacy)) {
				return null;
			}
			file = legacy;
		}
		try {
			ReplayProject project = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ReplayProject.class);
			if (project == null) {
				return null;
			}
			project.normalize(replayId);
			return project;
		} catch (Exception e) {
			LOGGER.warn("could not read replay project {}", file, e);
			return null;
		}
	}

	public static ReplayProject loadOrCreate(String replayId, MomentFormat.HeaderInfo header, long durationMs) {
		ReplayProject existing = loadIfExists(replayId);
		if (existing != null) {
			return existing;
		}
		ReplayProject created = new ReplayProject();
		created.replayId = replayId == null ? "" : replayId;
		if (header != null && (header.clipEndMs() > 0 || header.clipStartMs() > 0)) {
			created.trimInMs = Math.max(0L, header.clipStartMs());
			if (header.clipEndMs() > 0) {
				created.trimOutMs = durationMs > 0 ? Math.min(durationMs, header.clipEndMs()) : header.clipEndMs();
			} else if (durationMs > 0) {
				created.trimOutMs = durationMs;
			}
		}
		created.normalize(replayId);
		return created;
	}

	public static ReplayProject loadOrCreate(String replayId) {
		return loadOrCreate(replayId, null, 0L);
	}

	public void save() {
		String key = storageKey();
		if (key == null || key.isBlank()) {
			return;
		}
		updatedUtc = System.currentTimeMillis();
		if (createdUtc <= 0L) {
			createdUtc = updatedUtc;
		}
		normalize(replayId);
		Path file = fileFor(key);
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.error("could not save replay project {}", file, e);
		}
	}

	private void normalize(String id) {
		if (schema == null || schema.isBlank()) {
			schema = SCHEMA;
		}
		if (projectId == null) {
			projectId = "";
		}
		if (primaryRecording == null) {
			primaryRecording = "";
		}
		if (replayId == null || replayId.isBlank()) {
			replayId = id == null ? "" : id;
		}
		if (displayName == null) {
			displayName = "";
		}
		if (trimInMs < 0L) {
			trimInMs = 0L;
		}
		if (cameraKeyframes == null) {
			cameraKeyframes = new ArrayList<>();
		} else {
			cameraKeyframes.sort(Comparator.comparingLong(k -> k.tMs));
		}
		if (speedSegments == null) {
			speedSegments = new ArrayList<>();
		} else {
			speedSegments.sort(Comparator.comparingLong(s -> s.startMs));
		}
		if (clipSegments == null) {
			clipSegments = new ArrayList<>();
		} else {
			// preserve explicit user clip sequence order for multi-recording and dragged clips
			List<ClipSegment> cleaned = new ArrayList<>(clipSegments.size());
			for (ClipSegment seg : clipSegments) {
				if (seg != null) {
					cleaned.add(new ClipSegment(seg.startMs(), seg.endMs(), seg.speed(),
							seg.recordingFile(), seg.track(), seg.label()));
				}
			}
			clipSegments = cleaned;
		}
		if (effects == null) {
			effects = VisualEffects.DEFAULT;
		} else {
			effects = new VisualEffects(effects.cameraShake());
		}
		if (audioTrack != null && (audioTrack.filePath() == null || audioTrack.filePath().isBlank())) {
			audioTrack = null;
		}
		if (gameAudioVolume != null) {
			gameAudioVolume = Math.max(0.0f, Math.min(2.0f, gameAudioVolume));
		}
	}

	public long trimInMs() {
		return Math.max(0L, trimInMs);
	}

	public long trimOutMs() {
		return trimOutMs;
	}

	public long effectiveOutMs(long durationMs) {
		if (durationMs <= 0L) {
			return trimOutMs > 0L ? trimOutMs : 0L;
		}
		if (trimOutMs <= 0L || trimOutMs > durationMs) {
			return durationMs;
		}
		return Math.max(trimInMs(), trimOutMs);
	}

	public void setTrimIn(long inMs) {
		this.trimInMs = Math.max(0L, inMs);
		if (this.trimOutMs > 0L && this.trimOutMs < this.trimInMs) {
			this.trimOutMs = this.trimInMs;
		}
		if (clipSegments != null && !clipSegments.isEmpty() && !hasMultipleRecordings()) {
			List<ClipSegment> updated = new ArrayList<>();
			for (ClipSegment seg : clipSegments) {
				if (seg.endMs() <= this.trimInMs) {
					continue;
				}
				updated.add(seg.withBounds(Math.max(seg.startMs(), this.trimInMs), seg.endMs()));
			}
			clipSegments = updated;
		}
	}

	public void setTrimOut(long outMs) {
		if (outMs < 0L) {
			this.trimOutMs = -1L;
			return;
		}
		this.trimOutMs = Math.max(trimInMs(), outMs);
		if (clipSegments != null && !clipSegments.isEmpty() && !hasMultipleRecordings()) {
			List<ClipSegment> updated = new ArrayList<>();
			for (ClipSegment seg : clipSegments) {
				if (seg.startMs() >= this.trimOutMs) {
					continue;
				}
				updated.add(seg.withBounds(seg.startMs(), Math.min(seg.endMs(), this.trimOutMs)));
			}
			clipSegments = updated;
		}
	}

	public List<ClipSegment> exportSegments(long durationMs) {
		long in = trimInMs();
		long out = effectiveOutMs(durationMs);
		if (clipSegments == null || clipSegments.isEmpty()) {
			return List.of(new ClipSegment(in, out, speedAt(in), primaryRecording, 0, ""));
		}
		if (hasMultipleRecordings()) {
			List<ClipSegment> resolved = new ArrayList<>();
			for (ClipSegment seg : clipSegments) {
				if (seg.endMs() > seg.startMs()) {
					resolved.add(seg);
				}
			}
			return resolved.isEmpty()
					? List.of(new ClipSegment(in, out, speedAt(in), primaryRecording, 0, ""))
					: List.copyOf(resolved);
		}
		List<ClipSegment> resolved = new ArrayList<>();
		long maxBound = durationMs > 0L ? durationMs : Long.MAX_VALUE;
		long boundOut = out > 0L ? out : maxBound;
		for (ClipSegment seg : clipSegments) {
			long s = Math.max(in, Math.min(maxBound, seg.startMs()));
			long e = Math.max(s, Math.min(boundOut, seg.endMs()));
			if (e > s || (out == in && resolved.isEmpty())) {
				resolved.add(seg.withBounds(s, e));
			}
		}
		if (resolved.isEmpty()) {
			return List.of(new ClipSegment(in, out, speedAt(in), primaryRecording, 0, ""));
		}
		return List.copyOf(resolved);
	}

	public int splitSegmentAt(long tMs, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		for (int i = 0; i < current.size(); i++) {
			ClipSegment seg = current.get(i);
			if (tMs >= seg.startMs() + 150L && tMs <= seg.endMs() - 150L) {
				current.remove(i);
				current.add(i, seg.withBounds(seg.startMs(), tMs));
				current.add(i + 1, seg.withBounds(tMs, seg.endMs()));
				this.clipSegments = current;
				return i + 1;
			}
		}
		return -1;
	}

	public int splitSegmentByIndex(int index, long tMs, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		if (index < 0 || index >= current.size()) {
			return splitSegmentAt(tMs, durationMs);
		}
		ClipSegment seg = current.get(index);
		if (tMs < seg.startMs() + 150L || tMs > seg.endMs() - 150L) {
			return -1;
		}
		current.remove(index);
		current.add(index, seg.withBounds(seg.startMs(), tMs));
		current.add(index + 1, seg.withBounds(tMs, seg.endMs()));
		this.clipSegments = current;
		return index + 1;
	}

	public boolean deleteSegmentAt(int index, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		if (current.size() <= 1 || index < 0 || index >= current.size()) {
			return false;
		}
		current.remove(index);
		this.clipSegments = current;
		return true;
	}

	public void setSegmentSpeed(int index, double speed, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		if (index < 0 || index >= current.size()) {
			return;
		}
		current.set(index, current.get(index).withSpeed(speed));
		this.clipSegments = current;
	}

	public boolean trimSegmentStart(int index, long newStartMs, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		if (index < 0 || index >= current.size()) {
			return false;
		}
		ClipSegment seg = current.get(index);
		long clamped = Math.max(0L, Math.min(seg.endMs() - 150L, newStartMs));
		if (clamped == seg.startMs()) {
			return false;
		}
		current.set(index, seg.withBounds(clamped, seg.endMs()));
		this.clipSegments = current;
		if (!hasMultipleRecordings() && index == 0 && clamped < this.trimInMs) {
			this.trimInMs = clamped;
		}
		return true;
	}

	public boolean trimSegmentEnd(int index, long newEndMs, long recordingDurationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(recordingDurationMs));
		if (index < 0 || index >= current.size()) {
			return false;
		}
		ClipSegment seg = current.get(index);
		long maxEnd = recordingDurationMs > 0L ? recordingDurationMs : Long.MAX_VALUE;
		long clamped = Math.min(maxEnd, Math.max(seg.startMs() + 150L, newEndMs));
		if (clamped == seg.endMs()) {
			return false;
		}
		current.set(index, seg.withBounds(seg.startMs(), clamped));
		this.clipSegments = current;
		if (!hasMultipleRecordings() && index == current.size() - 1 && this.trimOutMs > 0L && clamped > this.trimOutMs) {
			this.trimOutMs = clamped;
		}
		return true;
	}

	public boolean moveSegment(int fromIndex, int toIndex, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		if (fromIndex < 0 || fromIndex >= current.size() || toIndex < 0 || toIndex >= current.size()
				|| fromIndex == toIndex) {
			return false;
		}
		ClipSegment moved = current.remove(fromIndex);
		current.add(toIndex, moved);
		this.clipSegments = current;
		return true;
	}

	public boolean shiftSegmentWindow(int index, long deltaMs, long recordingDurationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(recordingDurationMs));
		if (index < 0 || index >= current.size() || deltaMs == 0L) {
			return false;
		}
		ClipSegment seg = current.get(index);
		long len = seg.durationMs();
		long maxEnd = recordingDurationMs > 0L ? recordingDurationMs : Long.MAX_VALUE;
		long newStart = Math.max(0L, Math.min(Math.max(0L, maxEnd - len), seg.startMs() + deltaMs));
		long newEnd = newStart + len;
		if (newStart == seg.startMs()) {
			return false;
		}
		current.set(index, seg.withBounds(newStart, newEnd));
		this.clipSegments = current;
		if (!hasMultipleRecordings()) {
			if (newStart < this.trimInMs) {
				this.trimInMs = newStart;
			}
			if (this.trimOutMs > 0L && newEnd > this.trimOutMs) {
				this.trimOutMs = newEnd;
			}
		}
		return true;
	}

	public boolean setSegmentTrack(int index, int track, long durationMs) {
		List<ClipSegment> current = new ArrayList<>(exportSegments(durationMs));
		if (index < 0 || index >= current.size()) {
			return false;
		}
		int clamped = Math.max(0, Math.min(1, track));
		if (current.get(index).track() == clamped) {
			return false;
		}
		current.set(index, current.get(index).withTrack(clamped));
		this.clipSegments = current;
		return true;
	}

	public int addRecordingClip(
			String recordingFileName,
			long startMs,
			long endMs,
			String label,
			int track,
			long currentDurationMs) {
		if (recordingFileName == null || recordingFileName.isBlank() || endMs <= startMs) {
			return -1;
		}
		List<ClipSegment> current = new ArrayList<>(exportSegments(currentDurationMs));
		// tag existing untagged segments with primaryRecording before adding a second source
		for (int i = 0; i < current.size(); i++) {
			ClipSegment seg = current.get(i);
			if (seg.recordingFile().isBlank() && primaryRecording != null && !primaryRecording.isBlank()) {
				current.set(i, new ClipSegment(seg.startMs(), seg.endMs(), seg.speed(),
						primaryRecording, seg.track(), seg.label()));
			}
		}
		String cleanLabel = label == null || label.isBlank() ? stripExtension(recordingFileName) : label;
		current.add(new ClipSegment(startMs, endMs, 1.0, recordingFileName, track, cleanLabel));
		this.clipSegments = current;
		return current.size() - 1;
	}

	public int distinctRecordingCount() {
		Set<String> names = new LinkedHashSet<>();
		if (clipSegments != null) {
			for (ClipSegment seg : clipSegments) {
				String rec = seg.recordingFile().isBlank() ? primaryRecording : seg.recordingFile();
				if (rec != null && !rec.isBlank()) {
					names.add(rec);
				}
			}
		}
		if (names.isEmpty() && primaryRecording != null && !primaryRecording.isBlank()) {
			names.add(primaryRecording);
		}
		return names.size();
	}

	public boolean hasMultipleRecordings() {
		return distinctRecordingCount() > 1;
	}

	public String recordingForSegment(ClipSegment seg) {
		if (seg != null && seg.recordingFile() != null && !seg.recordingFile().isBlank()) {
			return seg.recordingFile();
		}
		return primaryRecording == null ? "" : primaryRecording;
	}

	public void resetSegments(long durationMs) {
		resetSegments(0L, durationMs);
	}

	public void resetSegments(long minMs, long maxMs) {
		this.clipSegments = new ArrayList<>();
		this.trimInMs = Math.max(0L, minMs);
		this.trimOutMs = maxMs > 0L ? Math.max(this.trimInMs, maxMs) : -1L;
	}

	public long totalExportDurationMs(long durationMs) {
		long total = 0L;
		for (ClipSegment seg : exportSegments(durationMs)) {
			total += Math.round(seg.durationMs() / seg.speed());
		}
		return total;
	}

	public VisualEffects effects() {
		return effects == null ? VisualEffects.DEFAULT : effects;
	}

	public void setEffects(VisualEffects effects) {
		this.effects = effects == null ? VisualEffects.DEFAULT : effects;
	}

	public AudioTrack audioTrack() {
		if (audioTrack == null || audioTrack.filePath() == null || audioTrack.filePath().isBlank()) {
			return null;
		}
		return audioTrack;
	}

	public void setAudioTrack(AudioTrack track) {
		if (track == null || track.filePath() == null || track.filePath().isBlank()) {
			this.audioTrack = null;
			return;
		}
		this.audioTrack = track;
	}

	public boolean includeHudAndGuis() {
		return includeHudAndGuis == null || includeHudAndGuis;
	}

	public void setIncludeHudAndGuis(boolean include) {
		this.includeHudAndGuis = include;
	}

	public boolean showHud() {
		return showHud == null ? includeHudAndGuis() : showHud;
	}

	public void setShowHud(boolean show) {
		this.showHud = show;
	}

	public boolean showChat() {
		return showChat == null ? includeHudAndGuis() : showChat;
	}

	public void setShowChat(boolean show) {
		this.showChat = show;
	}

	public boolean showBossBar() {
		return showBossBar == null ? includeHudAndGuis() : showBossBar;
	}

	public void setShowBossBar(boolean show) {
		this.showBossBar = show;
	}

	public boolean showScoreboard() {
		return showScoreboard == null ? includeHudAndGuis() : showScoreboard;
	}

	public void setShowScoreboard(boolean show) {
		this.showScoreboard = show;
	}

	public boolean ruleOfThirds() {
		return ruleOfThirds != null && ruleOfThirds;
	}

	public void setRuleOfThirds(boolean enabled) {
		this.ruleOfThirds = enabled;
	}

	public float gameAudioVolume() {
		return gameAudioVolume == null ? 1.0f : Math.max(0.0f, Math.min(2.0f, gameAudioVolume));
	}

	public void setGameAudioVolume(float volume) {
		this.gameAudioVolume = Math.max(0.0f, Math.min(2.0f, volume));
	}

	public String snapshotJson() {
		return GSON.toJson(this);
	}

	public boolean restoreJson(String json) {
		if (json == null || json.isBlank()) {
			return false;
		}
		try {
			ReplayProject copy = GSON.fromJson(json, ReplayProject.class);
			if (copy == null) {
				return false;
			}
			this.displayName = copy.displayName;
			this.primaryRecording = copy.primaryRecording;
			this.trimInMs = copy.trimInMs;
			this.trimOutMs = copy.trimOutMs;
			this.cameraKeyframes = copy.cameraKeyframes == null ? new ArrayList<>() : new ArrayList<>(copy.cameraKeyframes);
			this.speedSegments = copy.speedSegments == null ? new ArrayList<>() : new ArrayList<>(copy.speedSegments);
			this.clipSegments = copy.clipSegments == null ? new ArrayList<>() : new ArrayList<>(copy.clipSegments);
			this.effects = copy.effects;
			this.audioTrack = copy.audioTrack;
			this.gameAudioVolume = copy.gameAudioVolume;
			this.includeHudAndGuis = copy.includeHudAndGuis;
			this.showHud = copy.showHud;
			this.showChat = copy.showChat;
			this.showBossBar = copy.showBossBar;
			this.showScoreboard = copy.showScoreboard;
			this.ruleOfThirds = copy.ruleOfThirds;
			normalize(this.replayId);
			return true;
		} catch (Exception e) {
			LOGGER.warn("failed to restore replay project snapshot", e);
			return false;
		}
	}

	public double speedAt(long tMs) {
		if (clipSegments != null && !clipSegments.isEmpty()) {
			for (ClipSegment seg : clipSegments) {
				if (tMs >= seg.startMs() && tMs <= seg.endMs()) {
					return seg.speed();
				}
			}
		}
		if (speedSegments == null || speedSegments.isEmpty()) {
			return 1.0;
		}
		for (SpeedSegment segment : speedSegments) {
			if (tMs >= segment.startMs && (segment.endMs < 0 || tMs <= segment.endMs)) {
				return Math.max(0.05, Math.min(8.0, segment.speed));
			}
		}
		return 1.0;
	}

	public boolean hasCameraPath() {
		return cameraKeyframes != null && !cameraKeyframes.isEmpty();
	}

	public String displayName() {
		return displayName == null ? "" : displayName;
	}

	public void setDisplayName(String name) {
		this.displayName = name == null ? "" : name.trim();
	}

	public List<CameraKeyframe> cameraKeyframes() {
		return cameraKeyframes == null ? List.of() : cameraKeyframes;
	}

	public int putCameraKeyframe(long tMs, double x, double y, double z, float yaw, float pitch, float roll, float fov,
			String easing) {
		if (cameraKeyframes == null) {
			cameraKeyframes = new ArrayList<>();
		}
		long clampedT = Math.max(0L, tMs);
		cameraKeyframes.removeIf(k -> Math.abs(k.tMs - clampedT) < 150L);
		CameraKeyframe keyframe = new CameraKeyframe(clampedT, x, y, z, yaw, pitch, roll, fov,
				easing == null || easing.isBlank() ? "spline" : easing);
		cameraKeyframes.add(keyframe);
		cameraKeyframes.sort(Comparator.comparingLong(k -> k.tMs));
		return cameraKeyframes.indexOf(keyframe);
	}

	public boolean removeCameraKeyframeAt(int index) {
		if (cameraKeyframes == null || index < 0 || index >= cameraKeyframes.size()) {
			return false;
		}
		cameraKeyframes.remove(index);
		return true;
	}

	public int moveCameraKeyframe(int index, long newTMs, long durationMs) {
		if (cameraKeyframes == null || index < 0 || index >= cameraKeyframes.size()) {
			return -1;
		}
		CameraKeyframe kf = cameraKeyframes.get(index);
		kf.tMs = Math.max(0L, durationMs > 0 ? Math.min(durationMs, newTMs) : newTMs);
		cameraKeyframes.sort(Comparator.comparingLong(k -> k.tMs));
		return cameraKeyframes.indexOf(kf);
	}

	public int nearestCameraKeyframeIndex(long tMs, long toleranceMs) {
		if (cameraKeyframes == null || cameraKeyframes.isEmpty()) {
			return -1;
		}
		int best = -1;
		long bestDist = Long.MAX_VALUE;
		for (int i = 0; i < cameraKeyframes.size(); i++) {
			long dist = Math.abs(cameraKeyframes.get(i).tMs - tMs);
			if (dist <= toleranceMs && dist < bestDist) {
				bestDist = dist;
				best = i;
			}
		}
		return best;
	}

	private static String stripExtension(String name) {
		if (name == null) {
			return "";
		}
		int dot = name.lastIndexOf('.');
		return dot > 0 ? name.substring(0, dot) : name;
	}

	public static final class CameraKeyframe {
		public long tMs;
		public double x;
		public double y;
		public double z;
		public float yaw;
		public float pitch;
		public float roll;
		public float fov = 70.0f;
		public String easing = "spline";

		public CameraKeyframe() {
		}

		public CameraKeyframe(long tMs, double x, double y, double z, float yaw, float pitch, float roll, float fov,
				String easing) {
			this.tMs = tMs;
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.pitch = pitch;
			this.roll = roll;
			this.fov = fov;
			this.easing = easing;
		}
	}

	public static final class SpeedSegment {
		public long startMs;
		public long endMs = -1L;
		public double speed = 1.0;

		public SpeedSegment() {
		}

		public SpeedSegment(long startMs, long endMs, double speed) {
			this.startMs = startMs;
			this.endMs = endMs;
			this.speed = speed;
		}
	}
}
