package net.minex.moment.client.export;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.replay.ReplayFiles;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayback;
import net.minex.moment.client.replay.ReplayProject;
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Deterministic offline replay-to-video exporter.
 *
 * Uncaps FPS, disables VSync/AFK throttling, walks active {@link ReplayProject.ClipSegment}
 * cuts in deterministic 1000/fps increments scaled by segment speed, reads back pure 3D world
 * frames via a 3-slot Blaze3D PBO ring, and streams raw bottom-up RGBA + optional effects/audio
 * into FFmpeg on a dedicated writer thread.
 */
public final class ReplayExporter {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final byte[] POISON = new byte[0];
	private static final long START_TIMEOUT_MS = 30_000;
	private static final long WARMUP_TIMEOUT_MS = 2_500;
	private static final int WARMUP_MIN_FRAMES = 4;
	private static final long FINISH_TIMEOUT_MS = 25_000;
	private static final int STDERR_TAIL_LIMIT = 40;
	private static final long PREVIEW_OFF_PRESENT_INTERVAL_NANOS = 250_000_000L;

	private static ReplayExporter active;
	private static volatile boolean steppingFrame;
	private static volatile float steppingTickDelta;
	private static volatile float steppingDynamicDelta = 1.0f;

	private final Minecraft client;
	private final Thread renderThread;
	private final boolean previewRender;
	private final String ffmpegExecutable;
	private final ExportSettings settings;
	private final ReplayProject project;
	private final String resolvedEncoder;
	private final Path output;
	private final Path videoOnlyOutput;
	private final Path gameAudioWav;
	private final Path logFile;
	private final ReplayProject.AudioTrack audioTrack;
	private final float gameAudioVolume;
	private final ReplayAudioMixer audioMixer;
	private final Process process;
	private final PboReadback readback;
	private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(8);
	private final Thread writer;
	private final Thread stderrDrainer;
	private final Deque<String> stderrTail = new ArrayDeque<>(STDERR_TAIL_LIMIT);

	private final boolean hudWasHidden;
	private final boolean vsyncWasEnabled;
	private final int previousMaxFps;
	private final boolean pauseOnLostFocusWasEnabled;

	private final Path primaryReplayFile;
	private final int blurSamples;
	private Path activeClipFile;
	private List<ReplayProject.ClipSegment> segments;
	private long headerClipStartMs;
	private long headerClipEndMs;
	private int segmentIndex;
	private long estimatedTotalFrames;

	private boolean armed = true;
	private boolean warmingUp;
	private boolean awaitingPostArmTick;
	private volatile boolean seekingCutGap;
	private long armedAt;
	private long warmupStartedAt;
	private int warmupFrames;
	private long lastArmedPumpMs;
	private long renderStartWallMs;
	private double currentTimeMs;
	private boolean worldCapturedThisFrame;
	private volatile boolean finishing;
	private volatile boolean cancelled;
	private volatile String failure;
	private volatile long framesRendered;
	private volatile long framesWritten;
	private long lastTitleUpdate;
	private volatile boolean visualTimeWindow;
	private double visualTimeMs;
	private long visualTimeBaseNanos;
	private double visualTimeOffsetMs;
	private boolean presentThisFrame = true;
	private long lastPresentNanos;

	private ReplayExporter(
			Minecraft client,
			String ffmpeg,
			Path primaryReplayFile,
			Path initialClipFile,
			Path output,
			int sourceWidth,
			int sourceHeight,
			List<ReplayProject.ClipSegment> segments,
			long headerClipStartMs,
			long headerClipEndMs,
			ExportSettings settings,
			ReplayProject project,
			String resolvedEncoder,
			ReplayProject.VisualEffects effects,
			ReplayProject.AudioTrack audioTrack
	) throws IOException {
		this.client = client;
		this.renderThread = Thread.currentThread();
		this.previewRender = settings.previewRender();
		this.ffmpegExecutable = ffmpeg;
		this.primaryReplayFile = primaryReplayFile;
		this.activeClipFile = initialClipFile;
		this.settings = settings;
		this.project = project;
		this.resolvedEncoder = resolvedEncoder;
		this.output = output;
		this.logFile = output.resolveSibling(output.getFileName() + ".log");
		this.audioTrack = audioTrack;
		this.gameAudioVolume = project != null ? Math.max(0.0f, Math.min(2.0f, project.gameAudioVolume())) : 1.0f;
		boolean mayNeedMux = this.gameAudioVolume > 0.01f || this.audioTrack != null;
		String ext = "mkv".equalsIgnoreCase(settings.container()) ? ".mkv" : ".mp4";
		this.videoOnlyOutput = mayNeedMux ? output.resolveSibling(output.getFileName() + ".video" + ext) : output;
		this.gameAudioWav = output.resolveSibling(output.getFileName() + ".game.wav");
		this.audioMixer = this.gameAudioVolume > 0.01f ? new ReplayAudioMixer() : null;
		this.segments = new ArrayList<>(segments);
		this.blurSamples = Math.max(1, settings.motionBlurSamples());
		this.headerClipStartMs = headerClipStartMs;
		this.headerClipEndMs = headerClipEndMs;
		this.estimatedTotalFrames = estimateTotalFrames(this.segments, settings.fps()) * this.blurSamples;
		this.currentTimeMs = this.segments.isEmpty() ? Math.max(0L, settings.inMs()) : this.segments.get(0).startMs();
		this.visualTimeMs = Math.max(0.0, this.currentTimeMs);
		this.visualTimeBaseNanos = System.nanoTime();
		this.visualTimeOffsetMs = 0.0;

		this.hudWasHidden = VersionCompat.isHudHidden(client);
		this.vsyncWasEnabled = client.options.enableVsync().get();
		this.previousMaxFps = client.options.framerateLimit().get();
		this.pauseOnLostFocusWasEnabled = client.options.pauseOnLostFocus;

		Files.createDirectories(output.getParent());
		ExportSettings encodeSettings = settings;
		if (settings.targetSizeMb() > 0 && !this.segments.isEmpty()) {
			long totalOutMs = 0L;
			for (ReplayProject.ClipSegment seg : this.segments) {
				totalOutMs += seg.outputDurationMs();
			}
			int audioKbps = (this.gameAudioVolume > 0.01f || this.audioTrack != null) ? 192 : 0;
			int computedKbps = ExportSettings.computeTargetVideoBitrateKbps(
					settings.targetSizeMb(), totalOutMs, audioKbps);
			if (computedKbps > 0) {
				encodeSettings = settings.copy();
				encodeSettings.setRateMode(ExportSettings.RateMode.VBR);
				encodeSettings.setBitrateKbps(computedKbps);
			}
		}
		// Pipe rawvideo without audio first; game audio + music are muxed with -c:v copy at finish
		List<String> command = EncoderProber.buildCommand(
				ffmpeg, videoOnlyOutput, sourceWidth, sourceHeight, encodeSettings, resolvedEncoder, true, effects, null);
		LOGGER.info("starting offline export ({}, {}x{} -> {}x{} @ {} fps, aspect={}, targetMB={}, {} segments, gameAudio={}): {}",
				resolvedEncoder, sourceWidth, sourceHeight,
				encodeSettings.width() > 0 ? encodeSettings.width() : sourceWidth,
				encodeSettings.height() > 0 ? encodeSettings.height() : sourceHeight,
				encodeSettings.fps(), encodeSettings.aspectCrop(), encodeSettings.targetSizeMb(),
				this.segments.size(), String.format(Locale.ROOT, "%.0f%%", gameAudioVolume * 100.0f),
				output.getFileName());

		this.process = new ProcessBuilder(command)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD)
				.start();
		try {
			this.readback = new PboReadback();
			this.stderrDrainer = new Thread(this::drainStderr, "moment-export-stderr");
			this.stderrDrainer.setDaemon(true);
			this.stderrDrainer.start();
			this.writer = new Thread(this::writeLoop, "moment-export-writer");
			this.writer.setDaemon(true);
			this.writer.start();
		} catch (Throwable t) {
			this.process.destroyForcibly();
			throw t;
		}
		this.armedAt = System.currentTimeMillis();
		this.renderStartWallMs = this.armedAt;
	}

	/** Starts an export with default settings (60 fps, window resolution, MP4). Returns output path or null. */
	public static Path start(Minecraft client, Path replayFile) {
		return start(client, replayFile, ExportSettings.defaults());
	}

	/** Starts a deterministic offline export of {@code replayFile} using {@code settings}. */
	public static Path start(Minecraft client, Path replayFile, ExportSettings settings) {
		if (active != null || replayFile == null || client == null) {
			return null;
		}
		ExportProgressOverlay.ensureRegistered();
		ExportSettings cfg = settings == null ? ExportSettings.defaults() : settings.sanitized();
		String ffmpeg = FfmpegManager.locate();
		if (ffmpeg == null) {
			message(client, Component.translatable("moment.export.no_ffmpeg"));
			return null;
		}
		int fbWidth = client.getWindow().getWidth();
		int fbHeight = client.getWindow().getHeight();
		if (fbWidth <= 0 || fbHeight <= 0) {
			message(client, Component.translatable("moment.export.failed", "empty framebuffer"));
			return null;
		}

		EncoderProber.ProbeResult probe = EncoderProber.cachedResult();
		if (probe == null || !ffmpeg.equals(probe.ffmpegExecutable())) {
			if ("auto".equalsIgnoreCase(cfg.encoderId())) {
				try {
					probe = EncoderProber.probeAsync(ffmpeg).get(3, java.util.concurrent.TimeUnit.SECONDS);
				} catch (Exception e) {
					LOGGER.warn("encoder probe timed out or failed, falling back to libx264: {}", e.toString());
				}
			}
		}
		String encoder = EncoderProber.resolveEncoder(cfg, probe);
		Path output = outputFor(replayFile, cfg.container());
		ReplaySummary summary = summarize(replayFile);
		ReplayProject proj = cfg.project() != null ? cfg.project() : ReplayProject.loadIfExists(summary.replayId());
		List<ReplayProject.ClipSegment> exportSegments = resolveSegments(
				proj, cfg, replayFile, summary.durationMs(), summary.clipStartMs(), summary.clipEndMs());
		ReplayProject.VisualEffects effects = proj != null ? proj.effects() : null;
		ReplayProject.AudioTrack audio = validateAudio(proj != null ? proj.audioTrack() : null);

		try {
			Path initialClipFile = exportSegments.isEmpty()
					? replayFile
					: resolveSegmentFile(exportSegments.get(0), replayFile);
			ReplayExporter exporter = new ReplayExporter(
					client, ffmpeg, replayFile, initialClipFile, output, fbWidth, fbHeight, exportSegments,
					summary.clipStartMs(), summary.clipEndMs(), cfg, proj, encoder, effects, audio);
			active = exporter;

			VersionCompat.setHudHidden(client, !shouldShowHudInExport());
			client.options.enableVsync().set(false);
			VersionCompat.setVsync(client, false);
			client.options.framerateLimit().set(260);
			client.options.pauseOnLostFocus = false;

			long initialSeekMs = exportSegments.isEmpty() ? cfg.inMs() : exportSegments.get(0).startMs();
			ReplayManager.forcePlayProjectAt(client, initialClipFile, proj, initialSeekMs);
			return output;
		} catch (IOException e) {
			LOGGER.error("could not start ffmpeg for {}", output, e);
			message(client, Component.translatable("moment.export.failed",
					e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
			return null;
		}
	}

	public static long estimateTotalFrames(List<ReplayProject.ClipSegment> segments, int fps) {
		if (segments == null || segments.isEmpty()) {
			return 0L;
		}
		int safeFps = Math.max(1, fps);
		long total = 0L;
		for (ReplayProject.ClipSegment seg : segments) {
			if (seg == null || seg.endMs() <= seg.startMs()) {
				continue;
			}
			double stepMs = (1000.0 / safeFps) * clampSpeed(seg.speed());
			long span = seg.endMs() - seg.startMs();
			total += Math.max(1L, (long) Math.ceil(span / stepMs - 1e-9));
		}
		return total;
	}

	private static List<ReplayProject.ClipSegment> resolveSegments(
			ReplayProject project,
			ExportSettings cfg,
			Path primaryFile,
			long durationMs,
			long headerClipStartMs,
			long headerClipEndMs
	) {
		long safeHeaderStart = Math.max(0L, headerClipStartMs);
		long safeHeaderEnd = headerClipEndMs > safeHeaderStart
				? (durationMs > 0 ? Math.min(durationMs, headerClipEndMs) : headerClipEndMs)
				: Math.max(0L, durationMs);
		if (project != null) {
			List<ReplayProject.ClipSegment> fromProject = project.exportSegments(durationMs);
			if (fromProject != null && !fromProject.isEmpty()) {
				return sanitizeSegments(fromProject, durationMs, primaryFile);
			}
		}
		long start = Math.max(safeHeaderStart, Math.max(0L, cfg.inMs()));
		long end = cfg.outMs() > start
				? (safeHeaderEnd > 0 ? Math.min(safeHeaderEnd, cfg.outMs()) : cfg.outMs())
				: safeHeaderEnd;
		if (end > start) {
			return List.of(new ReplayProject.ClipSegment(start, end, 1.0));
		}
		return List.of();
	}

	private static List<ReplayProject.ClipSegment> sanitizeSegments(
			List<ReplayProject.ClipSegment> input,
			long primaryDurationMs,
			Path primaryFile
	) {
		List<ReplayProject.ClipSegment> out = new ArrayList<>();
		java.util.Map<String, Long> durationCache = new java.util.HashMap<>();
		for (ReplayProject.ClipSegment seg : input) {
			if (seg == null) {
				continue;
			}
			long segDur = primaryDurationMs;
			String recFile = seg.recordingFile();
			if (recFile != null && !recFile.isBlank()) {
				segDur = durationCache.computeIfAbsent(recFile, name -> {
					Path resolved = ReplayFiles.resolveRecording(name);
					if (resolved == null || (primaryFile != null && samePath(resolved, primaryFile))) {
						return primaryDurationMs;
					}
					return summarize(resolved).durationMs();
				});
			}
			long s = Math.max(0L, seg.startMs());
			long e = segDur > 0 ? Math.min(segDur, seg.endMs()) : seg.endMs();
			if (e > s) {
				out.add(new ReplayProject.ClipSegment(s, e, clampSpeed(seg.speed()), recFile, 0, seg.label()));
			}
		}
		return out;
	}

	private static ReplayProject.AudioTrack validateAudio(ReplayProject.AudioTrack track) {
		if (track == null || track.filePath() == null || track.filePath().isBlank()) {
			return null;
		}
		String cleaned = stripQuotes(track.filePath());
		if (cleaned.isEmpty()) {
			return null;
		}
		try {
			Path p = Path.of(cleaned);
			if (!Files.isRegularFile(p)) {
				LOGGER.warn("skipping missing audio track: {}", cleaned);
				return null;
			}
			return cleaned.equals(track.filePath())
					? track
					: new ReplayProject.AudioTrack(cleaned, track.volume(), track.offsetMs());
		} catch (Exception e) {
			LOGGER.warn("invalid audio track path: {}", cleaned, e);
			return null;
		}
	}

	private static String stripQuotes(String raw) {
		String s = raw == null ? "" : raw.trim();
		while (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
			s = s.substring(1, s.length() - 1).trim();
		}
		return s;
	}

	private static double clampSpeed(double speed) {
		if (Double.isNaN(speed) || Double.isInfinite(speed)) {
			return 1.0;
		}
		return Math.max(0.25, Math.min(4.0, speed));
	}

	public static boolean isRunning() {
		return active != null;
	}

	public static boolean isExporting() {
		return active != null;
	}

	public static boolean isWarmingUp() {
		ReplayExporter exporter = active;
		return exporter != null && (exporter.armed || exporter.warmingUp);
	}

	public static boolean shouldShowHudInExport() {
		ReplayExporter exporter = active;
		return exporter != null && exporter.settings.includeHud();
	}

	public static boolean isSteppingFrame() {
		return steppingFrame;
	}

	public static boolean isPreviewRender() {
		ReplayExporter exporter = active;
		return exporter == null || exporter.previewRender;
	}

	public static boolean shouldPresentFrame() {
		ReplayExporter exporter = active;
		return exporter == null || exporter.presentThisFrame;
	}

	public static boolean shouldUseDeterministicVisualTime() {
		ReplayExporter exporter = active;
		return exporter != null && exporter.visualTimeWindow && Thread.currentThread() == exporter.renderThread;
	}

	public static long deterministicVisualTimeMs() {
		ReplayExporter exporter = active;
		return exporter == null ? 0L : Math.max(0L, Math.round(exporter.visualTimeMs));
	}

	public static long deterministicVisualTimeNanos() {
		ReplayExporter exporter = active;
		if (exporter == null) {
			return System.nanoTime();
		}
		// Quantize to integer milliseconds so Iris's (diff / 1e6) truncation telescopes cleanly with zero drift.
		return exporter.visualTimeBaseNanos + Math.round(Math.max(0.0, exporter.visualTimeOffsetMs)) * 1_000_000L;
	}

	public static void onGameRenderStart() {
		ReplayExporter exporter = active;
		if (exporter != null && steppingFrame && !exporter.armed && !exporter.warmingUp) {
			exporter.visualTimeWindow = true;
		}
	}

	public static float currentTickDelta() {
		return steppingTickDelta;
	}

	public static float currentDynamicDelta() {
		return steppingDynamicDelta;
	}

	public static Path activeOutput() {
		return active == null ? null : active.output;
	}

	public static void cancel(Minecraft client) {
		ReplayExporter exporter = active;
		if (exporter != null) {
			exporter.cancelled = true;
			steppingFrame = false;
			exporter.finish(false);
		}
	}

	public static ExportProgress progress() {
		ReplayExporter exporter = active;
		return exporter == null ? ExportProgress.IDLE : exporter.snapshotProgress();
	}

	/**
	 * Captures a sound into the offline game-audio mixer during export and returns {@code true}
	 * to mute live OpenAL playback while rendering.
	 */
	public static boolean onSoundPlayed(Minecraft client, SoundInstance sound) {
		return onSoundPlayed(client, sound, 0);
	}

	public static boolean onSoundPlayed(Minecraft client, SoundInstance sound, int delayTicks) {
		ReplayExporter exporter = active;
		if (exporter == null) {
			return false;
		}
		exporter.handleSoundPlayed(client, sound, delayTicks);
		return true;
	}

	private void handleSoundPlayed(Minecraft client, SoundInstance sound, int delayTicks) {
		if (audioMixer == null || !steppingFrame || armed || warmingUp || seekingCutGap
				|| finishing || cancelled || sound == null) {
			return;
		}
		double baseOutMs = (framesRendered * 1000.0) / (settings.fps() * (double) blurSamples);
		double delayOutMs = delayTicks > 0 ? (delayTicks * 50.0) / Math.max(0.25, activeSegmentSpeed()) : 0.0;
		audioMixer.onSoundPlayed(client, sound, baseOutMs + delayOutMs, (float) activeSegmentSpeed(), gameAudioVolume);
	}

	/** Called at the start of {@code MinecraftClient.render(Z)V} before RenderTickCounter advances. */
	public static void onRenderStart(Minecraft client) {
		ReplayExporter exporter = active;
		if (exporter != null) {
			exporter.beginFrame(client);
		} else {
			steppingFrame = false;
		}
	}

	/** Called after {@code RenderTickCounter.Dynamic#beginRenderTick} returns. */
	public static void onPostRenderTick(int ticks) {
		ReplayExporter exporter = active;
		if (exporter != null && ticks > 0 && !exporter.armed && !exporter.warmingUp && exporter.awaitingPostArmTick) {
			exporter.awaitingPostArmTick = false;
		}
	}

	/** Called from {@code GameRenderer.render} immediately after world + post-effects render, before GUI/HUD. */
	public static void onWorldRendered(Minecraft client) {
		ReplayExporter exporter = active;
		if (exporter != null) {
			exporter.captureWorldFrame(client);
		}
	}

	/** Called at the tail of {@code MinecraftClient.render(Z)V}. */
	public static void onRenderEnd(Minecraft client) {
		steppingFrame = false;
		ReplayExporter exporter = active;
		if (exporter != null) {
			exporter.visualTimeWindow = false;
			exporter.endFrame(client);
		}
	}

	private void beginFrame(Minecraft client) {
		steppingFrame = false;
		visualTimeWindow = false;
		worldCapturedThisFrame = false;
		presentThisFrame = computePresentThisFrame(client);
		if (finishing) {
			return;
		}
		if (failure != null) {
			finish(false);
			return;
		}

		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			if (!armed) {
				finish(true);
			} else if (System.currentTimeMillis() - armedAt > START_TIMEOUT_MS) {
				failure = "replay did not start";
				finish(false);
			}
			return;
		}

		boolean screenBlocking = isScreenBlocking(client);

		if (armed) {
			if (System.currentTimeMillis() - armedAt > START_TIMEOUT_MS) {
				failure = "replay world did not load in time";
				finish(false);
				return;
			}
			if (playback.failure() != null) {
				failure = playback.failure().getMessage() == null
						? playback.failure().getClass().getSimpleName()
						: playback.failure().getMessage();
				finish(false);
				return;
			}
			if (client.level == null || client.player == null
					|| screenBlocking || VersionCompat.overlay(client) != null) {
				if (VersionCompat.overlay(client) == null && !(VersionCompat.screen(client) instanceof PauseScreen)) {
					long nowMs = System.currentTimeMillis();
					if (nowMs - lastArmedPumpMs >= 50L) {
						lastArmedPumpMs = nowMs;
						try {
							playback.tick();
						} catch (Throwable t) {
							LOGGER.error("replay boot tick failed", t);
							failure = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
							finish(false);
						}
					}
				}
				return;
			}
			armed = false;
			warmingUp = true;
			warmupStartedAt = System.currentTimeMillis();
			warmupFrames = 0;
			playback.setExternalClock(true);

			long playbackDur = playback.durationMs();
			if (segments.isEmpty() && playbackDur > 0) {
				ReplayProject activeProj = project != null ? project : ReplayManager.activeProject();
				segments = new ArrayList<>(resolveSegments(
						activeProj, settings, primaryReplayFile, playbackDur, headerClipStartMs, headerClipEndMs));
				estimatedTotalFrames = estimateTotalFrames(segments, settings.fps()) * blurSamples;
				segmentIndex = 0;
			}
			long segStart = (segmentIndex >= 0 && segmentIndex < segments.size())
					? segments.get(segmentIndex).startMs()
					: Math.max(0L, settings.inMs());
			currentTimeMs = Math.max(segStart, playback.currentTimeMs());
			visualTimeMs = Math.max(0.0, currentTimeMs);
			VersionCompat.setHudHidden(client, !shouldShowHudInExport());
		}

		if (warmingUp) {
			if (screenBlocking || client.level == null || client.player == null || VersionCompat.overlay(client) != null) {
				return;
			}
			try {
				playback.stepDeterministicTo(currentTimeMs, client);
				ReplayManager.applyVisualAndCameraState(client, currentTimeMs);
				steppingTickDelta = playback.deterministicTickDelta();
				steppingDynamicDelta = 0.0f;
			} catch (Throwable t) {
				LOGGER.error("warmup step failed at {} ms", currentTimeMs, t);
				failure = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
				finish(false);
				return;
			}

			boolean chunkLoaded = client.level.getChunkSource().hasChunk(
					client.player.getBlockX() >> 4, client.player.getBlockZ() >> 4);
			long warmupElapsed = System.currentTimeMillis() - warmupStartedAt;
			if ((chunkLoaded && warmupFrames >= WARMUP_MIN_FRAMES) || warmupElapsed >= WARMUP_TIMEOUT_MS) {
				warmingUp = false;
				awaitingPostArmTick = true;
				renderStartWallMs = System.currentTimeMillis();
				visualTimeBaseNanos = System.nanoTime();
				visualTimeOffsetMs = 0.0;
				return;
			}
			steppingFrame = true;
			return;
		}

		if (awaitingPostArmTick || screenBlocking || VersionCompat.overlay(client) != null) {
			return;
		}

		boolean jumpedCutGap = false;
		while (segmentIndex < segments.size() && currentTimeMs >= segments.get(segmentIndex).endMs()) {
			long prevEnd = segments.get(segmentIndex).endMs();
			segmentIndex++;
			if (segmentIndex < segments.size()) {
				ReplayProject.ClipSegment nextSeg = segments.get(segmentIndex);
				Path nextFile = resolveSegmentFile(nextSeg, primaryReplayFile);
				boolean switchingFile = !samePath(nextFile, activeClipFile);
				boolean needsReopen = switchingFile || nextSeg.startMs() < currentTimeMs;
				if (needsReopen) {
					activeClipFile = nextFile;
					currentTimeMs = nextSeg.startMs();
					armed = true;
					warmingUp = false;
					awaitingPostArmTick = false;
					armedAt = System.currentTimeMillis();
					ReplayManager.forcePlayProjectAt(client, nextFile, project, nextSeg.startMs());
					return;
				}
				if (nextSeg.startMs() > prevEnd + 1L) {
					jumpedCutGap = true;
				}
				currentTimeMs = Math.max(currentTimeMs, nextSeg.startMs());
			}
		}

		if (segmentIndex >= segments.size() || (playback.ended() && framesRendered > 0)) {
			finish(true);
			return;
		}

		try {
			if (jumpedCutGap) {
				seekingCutGap = true;
				try {
					playback.seekTo(Math.round(currentTimeMs));
					ReplayManager.clearTransientVisualsAndAudio(client);
				} finally {
					seekingCutGap = false;
				}
			}
			steppingFrame = true;
			boolean stepped = playback.stepDeterministicTo(currentTimeMs, client);
			if (!stepped && framesRendered > 0) {
				steppingFrame = false;
				finish(true);
				return;
			}
			ReplayManager.applyVisualAndCameraState(client, currentTimeMs);
			steppingTickDelta = playback.deterministicTickDelta();
			double renderFps = settings.fps() * (double) blurSamples;
			double stepMs = (1000.0 / renderFps) * activeSegmentSpeed();
			steppingDynamicDelta = (float) (stepMs / 50.0);
		} catch (Throwable t) {
			steppingFrame = false;
			visualTimeWindow = false;
			LOGGER.error("deterministic step failed at {} ms", currentTimeMs, t);
			failure = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
			finish(false);
		}
	}

	private boolean computePresentThisFrame(Minecraft client) {
		if (previewRender || finishing || cancelled || armed || warmingUp || isScreenBlocking(client)) {
			return true;
		}
		long now = System.nanoTime();
		if (now - lastPresentNanos >= PREVIEW_OFF_PRESENT_INTERVAL_NANOS) {
			lastPresentNanos = now;
			return true;
		}
		return false;
	}

	private void captureWorldFrame(Minecraft client) {
		visualTimeWindow = false;
		if (!steppingFrame || finishing || cancelled || isScreenBlocking(client)
				|| client.level == null || VersionCompat.overlay(client) != null) {
			return;
		}
		if (warmingUp) {
			warmupFrames++;
			return;
		}
		try {
			readback.capture(VersionCompat.mainRenderTarget(client), this::enqueueFrame);
			worldCapturedThisFrame = true;
			framesRendered++;
			double renderFps = settings.fps() * (double) blurSamples;
			double advanceMs = (1000.0 / renderFps) * activeSegmentSpeed();
			currentTimeMs += advanceMs;
			visualTimeMs += advanceMs;
			visualTimeOffsetMs += advanceMs;
		} catch (Throwable t) {
			LOGGER.error("framebuffer readback failed at frame {}", framesRendered, t);
			failure = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
			steppingFrame = false;
		}
	}

	private void endFrame(Minecraft client) {
		if (finishing) {
			return;
		}
		if (failure != null) {
			finish(false);
			return;
		}
		if (!armed && !warmingUp && !worldCapturedThisFrame && !isScreenBlocking(client)
				&& segmentIndex >= segments.size()) {
			finish(true);
			return;
		}
		updateTitle();
	}

	private static Path resolveSegmentFile(ReplayProject.ClipSegment seg, Path fallback) {
		if (seg != null && seg.recordingFile() != null && !seg.recordingFile().isBlank()) {
			Path resolved = ReplayFiles.resolveRecording(seg.recordingFile());
			if (resolved != null) {
				return resolved;
			}
		}
		return fallback;
	}

	private static boolean samePath(Path a, Path b) {
		if (a == null || b == null) {
			return false;
		}
		return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
	}

	private static boolean isScreenBlocking(Minecraft client) {
		var screen = VersionCompat.screen(client);
		return screen != null && !ReplayGuiController.isReplayedScreen(screen);
	}

	private double activeSegmentSpeed() {
		if (segmentIndex >= 0 && segmentIndex < segments.size()) {
			double segSpeed = clampSpeed(segments.get(segmentIndex).speed());
			if (Math.abs(segSpeed - 1.0) > 1e-4) {
				return segSpeed;
			}
		}
		return 1.0;
	}

	private void enqueueFrame(byte[] rgbaBytes) {
		if (finishing || cancelled) {
			readback.recycleBuffer(rgbaBytes);
			return;
		}
		try {
			while (!finishing && !cancelled && failure == null) {
				if (queue.offer(rgbaBytes, 100, TimeUnit.MILLISECONDS)) {
					return;
				}
			}
			readback.recycleBuffer(rgbaBytes);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			readback.recycleBuffer(rgbaBytes);
			failure = "export interrupted";
		}
	}

	private void writeLoop() {
		// RGB-only 16-bit accumulator fits in L3 cache at 1080p (max sum 8 * 255 = 2040 << 32767).
		short[] rgbAccum = null;
		byte[] blendedOut = null;
		int accumCount = 0;
		boolean pow2Blur = blurSamples > 1 && (blurSamples & (blurSamples - 1)) == 0;
		int blurShift = pow2Blur ? Integer.numberOfTrailingZeros(blurSamples) : 0;
		try (OutputStream stdin = process.getOutputStream()) {
			while (true) {
				byte[] data = queue.take();
				if (data == POISON) {
					break;
				}
				try {
					if (blurSamples <= 1) {
						stdin.write(data);
						framesWritten++;
					} else {
						int len = data.length;
						int pixels = len >>> 2;
						int rgbLen = pixels * 3;
						if (rgbAccum == null || rgbAccum.length != rgbLen || blendedOut.length != len) {
							rgbAccum = new short[rgbLen];
							blendedOut = new byte[len];
							for (int p = 3; p < len; p += 4) {
								blendedOut[p] = (byte) 0xFF;
							}
							accumCount = 0;
						}
						for (int s = 0, d = 0; s < len; s += 4, d += 3) {
							rgbAccum[d]     += (short) (data[s]     & 0xFF);
							rgbAccum[d + 1] += (short) (data[s + 1] & 0xFF);
							rgbAccum[d + 2] += (short) (data[s + 2] & 0xFF);
						}
						accumCount++;
						if (accumCount >= blurSamples) {
							int half = blurSamples >>> 1;
							if (pow2Blur) {
								for (int s = 0, d = 0; s < len; s += 4, d += 3) {
									blendedOut[s]     = (byte) ((rgbAccum[d]     + half) >>> blurShift);
									blendedOut[s + 1] = (byte) ((rgbAccum[d + 1] + half) >>> blurShift);
									blendedOut[s + 2] = (byte) ((rgbAccum[d + 2] + half) >>> blurShift);
									rgbAccum[d] = 0;
									rgbAccum[d + 1] = 0;
									rgbAccum[d + 2] = 0;
								}
							} else {
								for (int s = 0, d = 0; s < len; s += 4, d += 3) {
									blendedOut[s]     = (byte) ((rgbAccum[d]     + half) / blurSamples);
									blendedOut[s + 1] = (byte) ((rgbAccum[d + 1] + half) / blurSamples);
									blendedOut[s + 2] = (byte) ((rgbAccum[d + 2] + half) / blurSamples);
									rgbAccum[d] = 0;
									rgbAccum[d + 1] = 0;
									rgbAccum[d + 2] = 0;
								}
							}
							stdin.write(blendedOut);
							framesWritten++;
							accumCount = 0;
						}
					}
				} finally {
					readback.recycleBuffer(data);
				}
			}
			if (blurSamples > 1 && accumCount > 0 && rgbAccum != null && blendedOut != null) {
				int half = accumCount >>> 1;
				int len = blendedOut.length;
				for (int s = 0, d = 0; s < len; s += 4, d += 3) {
					blendedOut[s]     = (byte) ((rgbAccum[d]     + half) / accumCount);
					blendedOut[s + 1] = (byte) ((rgbAccum[d + 1] + half) / accumCount);
					blendedOut[s + 2] = (byte) ((rgbAccum[d + 2] + half) / accumCount);
				}
				stdin.write(blendedOut);
				framesWritten++;
			}
			stdin.flush();
		} catch (Exception e) {
			if (!finishing && !cancelled) {
				failure = "ffmpeg pipe failed: " + e.getMessage();
			}
			LOGGER.warn("export writer stopped", e);
		}
	}

	private void drainStderr() {
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				synchronized (stderrTail) {
					if (stderrTail.size() >= STDERR_TAIL_LIMIT) {
						stderrTail.removeFirst();
					}
					stderrTail.addLast(line);
				}
			}
		} catch (IOException ignored) {
			// process closed
		}
	}

	private void finish(boolean drainGpu) {
		if (finishing) {
			return;
		}
		finishing = true;
		steppingFrame = false;

		if (drainGpu && !cancelled && failure == null) {
			try {
				readback.drain(this::enqueueFrame);
			} catch (Throwable t) {
				LOGGER.warn("error draining final PBO frames", t);
			}
		}
		readback.close();

		try {
			while (!queue.offer(POISON, 100, TimeUnit.MILLISECONDS)) {
				byte[] dropped = queue.poll();
				if (dropped == null && !writer.isAlive()) {
					break;
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}

		try {
			writer.join(FINISH_TIMEOUT_MS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}

		int exit = -1;
		try {
			if (!process.waitFor(FINISH_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
				process.destroyForcibly();
				failure = failure == null ? "ffmpeg timed out" : failure;
			} else {
				exit = process.exitValue();
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		try {
			stderrDrainer.join(1000);
		} catch (InterruptedException ignored) {
			Thread.currentThread().interrupt();
		}

		long elapsedMs = Math.max(0L, System.currentTimeMillis() - renderStartWallMs);
		cleanup();

		if (cancelled) {
			if (!videoOnlyOutput.equals(output)) {
				deleteQuietly(videoOnlyOutput);
			}
			deleteQuietly(gameAudioWav);
			deleteQuietly(output);
			deleteQuietly(logFile);
			message(client, Component.translatable("moment.export.cancelled"));
			return;
		}

		if (failure != null || exit != 0) {
			if (!videoOnlyOutput.equals(output)) {
				deleteQuietly(videoOnlyOutput);
			}
			deleteQuietly(gameAudioWav);
			String tail = writeFailureLog(exit);
			String reason = failure != null ? failure : (tail.isEmpty() ? "ffmpeg exit " + exit : tail);
			LOGGER.error("export failed ({}): {}", exit, reason);
			message(client, Component.translatable("moment.export.failed", reason));
			return;
		}

		double videoSeconds = framesWritten / (double) settings.fps();
		if (!videoOnlyOutput.equals(output)) {
			String muxFailure = muxAudioTracks(Math.round(videoSeconds * 1000.0));
			deleteQuietly(videoOnlyOutput);
			deleteQuietly(gameAudioWav);
			if (muxFailure != null) {
				String tail = writeFailureLog(-1);
				String reason = tail.isEmpty() ? muxFailure : muxFailure + ": " + tail;
				LOGGER.error("audio mux failed: {}", reason);
				message(client, Component.translatable("moment.export.failed", reason));
				return;
			}
		}

		deleteQuietly(logFile);
		message(client, Component.translatable("moment.export.done", output.getFileName().toString(),
				String.format(Locale.ROOT, "%.1f", videoSeconds)));

		if (shouldShowCompletionScreen()) {
			VersionCompat.setScreen(client, new ExportCompleteScreen(
					new TitleScreen(), output, framesWritten, videoSeconds, elapsedMs, resolvedEncoder));
		}
	}

	private String muxAudioTracks(long videoDurationMs) {
		boolean hasGameAudio = audioMixer != null && audioMixer.hasAudio() && gameAudioVolume > 0.01f;
		boolean hasMusic = audioTrack != null;
		try {
			if (!hasGameAudio && !hasMusic) {
				Files.move(videoOnlyOutput, output, StandardCopyOption.REPLACE_EXISTING);
				return null;
			}
			if (hasGameAudio) {
				audioMixer.writeWav(gameAudioWav, videoDurationMs);
			}
			List<String> muxCmd = EncoderProber.buildAudioMuxCommand(
					ffmpegExecutable,
					videoOnlyOutput,
					hasGameAudio ? gameAudioWav : null,
					audioTrack,
					output,
					settings.container(),
					settings.fastStart(),
					settings.fragmentedPreview()
			);
			Process mux = new ProcessBuilder(muxCmd)
					.redirectErrorStream(true)
					.start();
			try (BufferedReader reader = new BufferedReader(
					new InputStreamReader(mux.getInputStream(), StandardCharsets.UTF_8))) {
				String line;
				while ((line = reader.readLine()) != null) {
					synchronized (stderrTail) {
						if (stderrTail.size() >= STDERR_TAIL_LIMIT) {
							stderrTail.removeFirst();
						}
						stderrTail.addLast(line);
					}
				}
			}
			if (!mux.waitFor(FINISH_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
				mux.destroyForcibly();
				return "audio mux timed out";
			}
			if (mux.exitValue() != 0) {
				return "audio mux exit " + mux.exitValue();
			}
			return null;
		} catch (Exception e) {
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
		}
	}

	private String writeFailureLog(int exit) {
		StringBuilder sb = new StringBuilder();
		String lastLine = "";
		synchronized (stderrTail) {
			for (String line : stderrTail) {
				sb.append(line).append(System.lineSeparator());
				lastLine = line;
			}
		}
		try {
			if (sb.length() > 0) {
				Files.writeString(logFile, sb.toString(), StandardCharsets.UTF_8);
			}
		} catch (IOException ignored) {
			// best effort log write
		}
		if (!lastLine.isBlank()) {
			return lastLine;
		}
		return exit != 0 ? "ffmpeg exit " + exit : "";
	}

	private void cleanup() {
		active = null;
		steppingFrame = false;
		visualTimeWindow = false;
		presentThisFrame = true;
		VersionCompat.setHudHidden(client, hudWasHidden);
		client.options.enableVsync().set(vsyncWasEnabled);
		VersionCompat.setVsync(client, vsyncWasEnabled);
		client.options.framerateLimit().set(previousMaxFps);
		client.options.pauseOnLostFocus = pauseOnLostFocusWasEnabled;
		ReplayPlayback playback = ReplayManager.active();
		if (playback != null) {
			playback.setExternalClock(false);
		}
		ReplayManager.stopPlayback(client);
		client.updateTitle();
	}

	private static boolean shouldShowCompletionScreen() {
		return System.getProperty("fabric.client.gametest") == null;
	}

	private ExportProgress snapshotProgress() {
		long estTotal = estimatedTotalFrames;
		double pct = estTotal > 0 ? Math.min(100.0, framesRendered * 100.0 / estTotal) : 0.0;
		long elapsed = Math.max(0L, System.currentTimeMillis() - renderStartWallMs);
		double effFps = elapsed > 250 ? framesRendered * 1000.0 / elapsed : 0.0;
		long etaMs = -1L;
		if (estTotal > 0 && framesRendered >= 5 && elapsed > 500 && framesRendered < estTotal) {
			double remainingFrames = estTotal - framesRendered;
			etaMs = Math.round(remainingFrames * (elapsed / (double) framesRendered));
		}
		String phase = armed ? "loading" : (warmingUp ? "warming_up" : (finishing ? "finalizing" : "rendering"));
		return new ExportProgress(
				true, finishing, cancelled, framesRendered, framesWritten, estTotal,
				pct, elapsed, etaMs, effFps, resolvedEncoder, output, phase, failure
		);
	}

	private void updateTitle() {
		long now = System.currentTimeMillis();
		if (now - lastTitleUpdate < 500) {
			return;
		}
		lastTitleUpdate = now;
		ExportProgress p = snapshotProgress();
		client.getWindow().setTitle(String.format(Locale.ROOT,
				"Moment - rendering %.0f%% (%d/%d)", p.percent(), p.framesRendered(), p.estimatedTotalFrames()));
	}

	private static void deleteQuietly(Path file) {
		if (file == null) {
			return;
		}
		try {
			Files.deleteIfExists(file);
		} catch (IOException ignored) {
			// best effort cleanup
		}
	}

	private static void message(Minecraft client, Component text) {
		if (isRunning() || client == null || client.gui == null) {
			return;
		}
		VersionCompat.addChatMessage(client, Component.literal("[Moment] ").append(text));
	}

	private static Path outputFor(Path replayFile, String container) {
		String name = replayFile.getFileName().toString();
		int dot = name.lastIndexOf('.');
		if (dot > 0) {
			name = name.substring(0, dot);
		}
		String ext = "mkv".equalsIgnoreCase(container) ? ".mkv" : ".mp4";
		Path dir = FabricLoader.getInstance().getGameDir().resolve("moment").resolve("renders");
		return dir.resolve(name + "-" + Instant.now().getEpochSecond() + ext);
	}

	private record ReplaySummary(String replayId, long durationMs, long clipStartMs, long clipEndMs) {
	}

	private static ReplaySummary summarize(Path replayFile) {
		try (MomentReader reader = new MomentReader(replayFile)) {
			MomentFormat.HeaderInfo header = reader.header();
			String fileName = replayFile.getFileName().toString();
			String id = header.replayId() == null || header.replayId().isBlank()
					? "legacy-" + header.createdEpochUtc() + "-" + fileName.hashCode()
					: header.replayId();
			return new ReplaySummary(id, reader.durationMs(), header.clipStartMs(), header.clipEndMs());
		} catch (IOException e) {
			return new ReplaySummary("", 0L, 0L, -1L);
		}
	}
}
