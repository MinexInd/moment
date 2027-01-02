package net.minex.moment.client.replay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.network.chat.Component;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.mixin.GameRendererOverlayAccessor;
import net.minex.moment.rec.MomentFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Client-side entry point for playback: pick a file, leave the live world, run it. */
public final class ReplayManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");

	private static ReplayPlayback active;
	private static Path pending;
	private static Path activeFile;
	private static String activeReplayId;
	private static RenderProfiles.Snapshot previousRender;
	private static boolean endAnnounced;
	private static long pendingSeekMs = -1;
	private static boolean pendingOpenEditor;
	private static Boolean pendingPaused;
	private static boolean pendingEditorReady;
	private static Boolean pendingReadyPaused;
	private static ReplayProject pendingProject;
	private static RenderProfile replayProfile;
	private static ReplayProject activeProject;
	private static int appliedKeyframe = -2;
	private static volatile boolean loading;
	private static int pauseSeekGeneration;
	private static int activeSegmentIndex;
	private static int pendingSegmentIndex = -1;
	private static int replayLoadCount;

	public enum CutActionKind {
		CONTINUE,
		SEEK_FORWARD,
		SEEK_BACKWARD,
		SWITCH_RECORDING,
		PAUSE_END
	}

	public record CutAction(CutActionKind kind, int targetSegmentIndex, long targetMs, String recordingFile) {
		static final CutAction CONTINUE = new CutAction(CutActionKind.CONTINUE, -1, -1L, "");
		static final CutAction PAUSE_END = new CutAction(CutActionKind.PAUSE_END, -1, -1L, "");
	}

	private ReplayManager() {
	}

	public static ReplayPlayback active() {
		return active;
	}

	public static boolean isActive() {
		return active != null;
	}

	public static boolean isWorldFrozen() {
		return active != null
				&& !ReplayExporter.isExporting()
				&& (active.isPaused() || active.ended() || isMenuPaused());
	}

	public static int pauseSeekGeneration() {
		return pauseSeekGeneration;
	}

	public static int replayLoadCount() {
		return replayLoadCount;
	}

	public static int activeSegmentIndex() {
		return activeSegmentIndex;
	}

	public static boolean isSeeking() {
		return loading || (active != null && active.isSeeking());
	}

	/**
	 * True while a non-replayed menu screen pauses playback, or while LevelLoadingScreen is
	 * finishing chunk meshing after an initial clip seek has already delivered the world state.
	 */
	public static boolean isMenuPaused() {
		return isMenuPaused(Minecraft.getInstance());
	}

	public static boolean isMenuPaused(Minecraft client) {
		Screen screen = VersionCompat.screen(client);
		if (client == null || screen == null || ReplayExporter.isExporting()) {
			return false;
		}
		if (ReplayGuiController.isReplayedScreen(screen)) {
			return false;
		}
		if (screen instanceof PauseScreen
				|| screen instanceof RenderSettingsScreen
				|| screen instanceof net.minex.moment.client.export.ExportSettingsScreen
				|| screen instanceof ReplayListScreen
				|| screen instanceof MomentSettingsScreen) {
			return true;
		}
		// Hold clip clock at 0 while LevelLoadingScreen finishes GPU chunk upload after initial seek.
		return screen instanceof LevelLoadingScreen
				&& client.level != null
				&& client.player != null
				&& active != null
				&& active.clipOriginMs() > 0L
				&& active.clockMs() >= active.clipOriginMs();
	}

	public static Path activeFile() {
		return activeFile;
	}

	public static String activeReplayId() {
		return activeReplayId;
	}

	public static String activeProfileKey() {
		if (activeProject != null && activeProject.isNamedProject()) {
			return activeProject.storageKey();
		}
		return activeReplayId;
	}

	public static ReplayProject activeProject() {
		return activeProject;
	}

	public static RenderProfile activeProfile() {
		return replayProfile;
	}

	public static List<MomentFormat.Bookmark> activeBookmarks() {
		return active == null ? List.of() : active.bookmarks();
	}

	/** Command/shortcut entry: starts the newest recording, or stops a running one. */
	public static void toggle(Minecraft client) {
		if (active != null) {
			stop(client, true);
			return;
		}
		playLatest(client);
	}

	public static void playLatest(Minecraft client) {
		if (active != null || pending != null) {
			message(client, Component.translatable("moment.replay.already"));
			return;
		}
		Path file;
		try {
			file = ReplayFiles.latestPlayable();
		} catch (IOException e) {
			LOGGER.error("failed to list recordings in {}", ReplayFiles.recordingsDir(), e);
			message(client, Component.translatable("moment.replay.list_failed"));
			return;
		}
		if (file == null) {
			message(client, Component.translatable("moment.replay.none"));
			return;
		}
		request(client, file, false);
	}

	public static void play(Minecraft client, Path file) {
		pendingProject = null;
		request(client, file, false);
	}

	public static void playInEditor(Minecraft client, Path file) {
		pendingProject = null;
		request(client, file, true);
	}

	public static void playProject(Minecraft client, ReplayProject project) {
		if (client == null || project == null) {
			return;
		}
		String recName = !project.clipSegments.isEmpty()
				? project.recordingForSegment(project.clipSegments.getFirst())
				: project.primaryRecording;
		Path file = ReplayFiles.resolveRecording(recName);
		if (file == null) {
			message(client, Component.literal("Source recording not found: " + recName));
			return;
		}
		long startMs = !project.clipSegments.isEmpty() ? project.clipSegments.getFirst().startMs() : project.trimInMs();
		pendingProject = project;
		pendingSeekMs = Math.max(0L, startMs);
		request(client, file, true);
	}

	public static void switchProjectRecording(Minecraft client, Path file, long seekMs, boolean keepEditor) {
		switchProjectRecording(client, file, seekMs, keepEditor, -1);
	}

	public static void switchProjectRecording(
			Minecraft client, Path file, long seekMs, boolean keepEditor, int targetSegmentIndex) {
		if (client == null || file == null) {
			return;
		}
		ReplayProject proj = activeProject;
		boolean wasPaused = active != null && active.isPaused();
		stopKeepOverrides(client);
		pendingProject = proj;
		pendingSeekMs = Math.max(0L, seekMs);
		pendingSegmentIndex = targetSegmentIndex;
		pendingOpenEditor = keepEditor;
		pendingPaused = wasPaused;
		pending = file;
		if (client.level == null && client.player == null) {
			pending = null;
			start(client, file);
			if (active != null && !pendingEditorReady) {
				active.setPaused(wasPaused);
				active.resetWallClock();
			}
		}
	}

	/** Newest recording that can be played, or null when the library is empty. */
	public static Path latestPlayableFile() {
		try {
			return ReplayFiles.latestPlayable();
		} catch (IOException e) {
			return null;
		}
	}

	/** Starts {@code file} from the beginning without asking, for renders that own the session. */
	public static void forcePlay(Minecraft client, Path file) {
		forcePlayProjectAt(client, file, null, 0L);
	}

	/** Starts {@code file} and seeks immediately to {@code startMs} without asking. */
	public static void forcePlayAt(Minecraft client, Path file, long startMs) {
		forcePlayProjectAt(client, file, null, startMs);
	}

	public static void forcePlayProjectAt(Minecraft client, Path file, ReplayProject project, long startMs) {
		if (active != null) {
			stopKeepOverrides(client);
		}
		pendingProject = project;
		pendingSeekMs = Math.max(0L, startMs);
		pendingOpenEditor = false;
		pending = file;
		if (client.level != null || client.player != null) {
			client.disconnectFromWorld(Component.translatable("moment.replay.leaving"));
		}
	}

	private static void request(Minecraft client, Path file, boolean openEditor) {
		if (active != null) {
			stopKeepOverrides(client);
		}
		if (isWorldDisconnected(client)) {
			pendingOpenEditor = openEditor;
			pending = file;
			VersionCompat.setScreen(client, null);
			return;
		}
		Screen parent = VersionCompat.screen(client);
		VersionCompat.setScreen(client, new ConfirmScreen(confirmed -> {
			if (!confirmed) {
				VersionCompat.setScreen(client, parent);
				return;
			}
			pendingOpenEditor = openEditor;
			pending = file;
			VersionCompat.setScreen(client, null);
			client.disconnectFromWorld(Component.translatable("moment.replay.leaving"));
		}, Component.translatable("moment.replay.confirm.title"),
				Component.translatable("moment.replay.confirm.message", file.getFileName().toString())));
	}

	private static boolean isWorldDisconnected(Minecraft client) {
		return client.level == null
				&& client.player == null
				&& client.getSingleplayerServer() == null
				&& client.getConnection() == null;
	}

	/** Drives the pending start and the active playback. Called from the client tick. */
	public static void tick(Minecraft client) {
		if (pending != null) {
			if (isWorldDisconnected(client)) {
				Path file = pending;
				pending = null;
				start(client, file);
			}
			return;
		}
		if (active == null) {
			ReplayMusicPlayer.stop();
			return;
		}
		if (active.isChannelClosed()) {
			stop(client, false);
			return;
		}
		if (ReplayExporter.isExporting()) {
			ReplayMusicPlayer.stop();
			return;
		}
		// Pause playback only on Pause Menu / Moment screens (or post-seek loading screen); keep running on replayed screens.
		if (isMenuPaused(client)) {
			active.resetWallClock();
			ReplayMusicPlayer.stop();
			return;
		}
		try {
			active.tick();
			if (active.isChannelClosed()) {
				stop(client, false);
				return;
			}
			if (pendingEditorReady
					&& client.level != null
					&& client.player != null
					&& !(VersionCompat.screen(client) instanceof LevelLoadingScreen)) {
				pendingEditorReady = false;
				boolean pause = pendingReadyPaused != null ? pendingReadyPaused : true;
				pendingReadyPaused = null;
				active.setPaused(pause);
				active.resetWallClock();
				if (!(VersionCompat.screen(client) instanceof ReplayEditorScreen)) {
					VersionCompat.setScreen(client, new ReplayEditorScreen());
				}
			}
			boolean hasSegments = activeProject != null && activeProject.clipSegments != null
					&& !activeProject.clipSegments.isEmpty();
			if (!active.isPaused() && !ReplayExporter.isExporting() && !hasSegments
					&& active.clockMs() >= active.clipEndMs() && active.clipEndMs() < active.durationMs()) {
				active.setPaused(true);
			}
			if (!active.isPaused() && hasSegments) {
				skipCutGapIfPlaying(client);
			}
			applyVisualAndCameraState(client, active.currentTimeMs());
			boolean shouldPlayMusic = !active.isPaused() && !active.ended() && !isSeeking();
			ReplayMusicPlayer.sync(activeProject, musicTimelineMs(), active.speed(), shouldPlayMusic);
			if (active.ended() && !endAnnounced) {
				boolean moreSegments = hasSegments
						&& activeSegmentIndex + 1 < activeProject.exportSegments(active.durationMs()).size();
				if (!moreSegments) {
					endAnnounced = true;
					message(client, Component.translatable("moment.replay.ended"));
				}
			}
		} catch (Throwable t) {
			LOGGER.error("replay failed at {} ms", active.positionMs(), t);
			String detail = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
			stop(client, false);
			if (client.level == null) {
				VersionCompat.setScreen(client, new DisconnectedScreen(new TitleScreen(),
						Component.translatable("moment.replay.failed"), Component.literal(detail)));
			} else {
				message(client, Component.translatable("moment.replay.failed_detail", detail));
			}
		}
	}

	private static void skipCutGapIfPlaying(Minecraft client) throws IOException {
		String currentName = activeFile != null ? activeFile.getFileName().toString() : "";
		CutAction action = evaluateCutAction(
				activeProject, currentName, active.durationMs(), active.clockMs(), activeSegmentIndex, active.ended());
		switch (action.kind()) {
			case CONTINUE -> {
				if (action.targetSegmentIndex() >= 0) {
					activeSegmentIndex = action.targetSegmentIndex();
				}
			}
			case SEEK_FORWARD -> {
				activeSegmentIndex = action.targetSegmentIndex();
				active.seekTo(action.targetMs());
				clearTransientVisualsAndAudio(client);
				active.resetWallClock();
			}
			case SEEK_BACKWARD -> seekToSegment(client, action.targetMs(), action.targetSegmentIndex());
			case SWITCH_RECORDING -> {
				Path nextFile = ReplayFiles.resolveRecording(action.recordingFile());
				if (nextFile != null) {
					switchProjectRecording(client, nextFile, action.targetMs(),
							VersionCompat.screen(client) instanceof ReplayEditorScreen, action.targetSegmentIndex());
				} else {
					active.setPaused(true);
				}
			}
			case PAUSE_END -> active.setPaused(true);
		}
	}

	/**
	 * Decides the next playback transition for multi-segment projects while keeping the active
	 * segment sticky so reordered or post-cut segments never trigger backward reload loops.
	 */
	public static CutAction evaluateCutAction(
			ReplayProject project, String currentFileName, long durationMs, long nowMs, int currentSegmentIndex) {
		return evaluateCutAction(project, currentFileName, durationMs, nowMs, currentSegmentIndex, false);
	}

	public static CutAction evaluateCutAction(
			ReplayProject project, String currentFileName, long durationMs, long nowMs, int currentSegmentIndex,
			boolean playbackEnded) {
		if (project == null) {
			return CutAction.CONTINUE;
		}
		List<ReplayProject.ClipSegment> segs = project.exportSegments(durationMs);
		if (segs.isEmpty()) {
			return CutAction.CONTINUE;
		}
		boolean currentEndedAtLimit = false;
		if (currentSegmentIndex >= 0 && currentSegmentIndex < segs.size()) {
			ReplayProject.ClipSegment cur = segs.get(currentSegmentIndex);
			if (isSameRecording(project, cur, currentFileName)) {
				currentEndedAtLimit = playbackEnded && nowMs >= cur.endMs();
				if (!currentEndedAtLimit && nowMs >= cur.startMs() && nowMs <= cur.endMs()) {
					return CutAction.CONTINUE;
				}
			}
		}
		if (!currentEndedAtLimit) {
			for (int j = 0; j < segs.size(); j++) {
				ReplayProject.ClipSegment seg = segs.get(j);
				if (isSameRecording(project, seg, currentFileName) && nowMs >= seg.startMs() && nowMs <= seg.endMs()) {
					return new CutAction(CutActionKind.CONTINUE, j, -1L, "");
				}
			}
		}
		if (currentSegmentIndex >= 0 && currentSegmentIndex < segs.size()) {
			ReplayProject.ClipSegment cur = segs.get(currentSegmentIndex);
			if (isSameRecording(project, cur, currentFileName)) {
				if (nowMs < cur.startMs() && !project.hasMultipleRecordings()) {
					return new CutAction(CutActionKind.SEEK_FORWARD, currentSegmentIndex, cur.startMs(), currentFileName);
				}
				if (nowMs > cur.endMs() || currentEndedAtLimit) {
					int nextIdx = currentSegmentIndex + 1;
					if (nextIdx < segs.size()) {
						ReplayProject.ClipSegment next = segs.get(nextIdx);
						String nextRec = project.recordingForSegment(next);
						if (!nextRec.isBlank() && !nextRec.equals(currentFileName)) {
							return new CutAction(CutActionKind.SWITCH_RECORDING, nextIdx, next.startMs(), nextRec);
						}
						if (next.startMs() < nowMs) {
							return new CutAction(CutActionKind.SEEK_BACKWARD, nextIdx, next.startMs(), currentFileName);
						}
						return new CutAction(CutActionKind.SEEK_FORWARD, nextIdx, next.startMs(), currentFileName);
					}
					return CutAction.PAUSE_END;
				}
			}
		}
		for (int j = 0; j < segs.size(); j++) {
			ReplayProject.ClipSegment seg = segs.get(j);
			if (isSameRecording(project, seg, currentFileName) && seg.startMs() > nowMs) {
				return new CutAction(CutActionKind.SEEK_FORWARD, j, seg.startMs(), currentFileName);
			}
		}
		return CutAction.PAUSE_END;
	}

	private static boolean isSameRecording(ReplayProject project, ReplayProject.ClipSegment seg, String currentFileName) {
		String segRec = project.recordingForSegment(seg);
		return segRec.isBlank() || segRec.equals(currentFileName);
	}

	private static int findSegmentIndexContaining(
			ReplayProject project, Path file, long durationMs, long nowMs) {
		if (project == null) {
			return 0;
		}
		String currentName = file != null ? file.getFileName().toString() : "";
		List<ReplayProject.ClipSegment> segs = project.exportSegments(durationMs);
		for (int i = 0; i < segs.size(); i++) {
			ReplayProject.ClipSegment seg = segs.get(i);
			if (isSameRecording(project, seg, currentName) && nowMs >= seg.startMs() && nowMs <= seg.endMs()) {
				return i;
			}
		}
		for (int i = 0; i < segs.size(); i++) {
			if (isSameRecording(project, segs.get(i), currentName)) {
				return i;
			}
		}
		return 0;
	}

	private static void start(Minecraft client, Path file) {
		loading = true;
		ReplayProject explicitProject = pendingProject;
		pendingProject = null;
		try {
			// keep previousRender intact across internal transitions (seek/export/clip switch) to avoid double pack reloads
			if (previousRender == null) {
				ShaderPacks.clearSessionTouched();
				previousRender = RenderProfiles.snapshot(client);
			}
			clearTransientVisualsAndAudio(client);
			if (client.gui != null) {
				//? if >=26.2 {
				/*client.gui.hud.getChat().clearMessages(false);*/
				//? } else {
				client.gui.getChat().clearMessages(false);
				//? }
			}
			String id = ReplayFiles.idOf(file);
			activeReplayId = id;
			String profileKey = explicitProject != null && explicitProject.isNamedProject()
					? explicitProject.storageKey() : id;
			replayProfile = RenderProfiles.load(profileKey);
			RenderProfiles.applyState(client, replayProfile.resolveAt(0));
			appliedKeyframe = replayProfile.keyframeIndexAt(0);
			long start = System.currentTimeMillis();
			active = ReplayPlayback.open(client, file);
			replayLoadCount++;
			activeFile = file;
			activeProject = explicitProject != null
					? explicitProject
					: ReplayProject.loadOrCreate(id, active.clipOriginMs(), active.clipEndMs());
			if (activeProject.primaryRecording == null || activeProject.primaryRecording.isBlank()) {
				activeProject.primaryRecording = file.getFileName().toString();
			}
			EnvironmentOverride.syncFromProject(activeProject);
			endAnnounced = false;
			boolean startInFirstPerson = !pendingOpenEditor || ReplayExporter.isExporting();
			ReplayCameraController.onReplayStart(client, startInFirstPerson);
			ReplayPlayerController.onReplayStart(client);
			ReplayGuiController.onReplayStart();
			if (pendingSeekMs >= 0) {
				long seek = pendingSeekMs;
				pendingSeekMs = -1;
				active.seekTo(seek);
			} else if (!ReplayExporter.isExporting()) {
				long origin = active.clipOriginMs();
				long initialSeek;
				if (activeProject.clipSegments != null && !activeProject.clipSegments.isEmpty()) {
					initialSeek = Math.max(origin, activeProject.clipSegments.getFirst().startMs());
				} else {
					initialSeek = activeProject.trimInMs() > origin ? activeProject.trimInMs() : origin;
				}
				if (initialSeek > 0L) {
					active.seekTo(initialSeek);
				}
			}
			if (pendingSegmentIndex >= 0) {
				int segCount = activeProject.exportSegments(active.durationMs()).size();
				activeSegmentIndex = Math.max(0, Math.min(Math.max(0, segCount - 1), pendingSegmentIndex));
				pendingSegmentIndex = -1;
			} else {
				activeSegmentIndex = findSegmentIndexContaining(activeProject, activeFile, active.durationMs(), active.clockMs());
			}
			applyFrameState(client, active.currentTimeMs());
			clearTransientVisualsAndAudio(client);
			pauseSeekGeneration++;
			active.resetWallClock();
			if (pendingOpenEditor) {
				pendingOpenEditor = false;
				boolean pause = pendingPaused != null ? pendingPaused : true;
				// Wait for the replay world to spawn before pausing so initial login packets and chunk loading complete.
				if (client.level != null && client.player != null
						&& !(VersionCompat.screen(client) instanceof LevelLoadingScreen)) {
					active.setPaused(pause);
					VersionCompat.setScreen(client, new ReplayEditorScreen());
				} else {
					pendingEditorReady = true;
					pendingReadyPaused = pause;
				}
			} else if (pendingPaused != null) {
				active.setPaused(pendingPaused);
			}
			pendingPaused = null;
			LOGGER.info("replay loaded {} ({} ms)", file.getFileName(), System.currentTimeMillis() - start);
		} catch (Throwable t) {
			active = null;
			activeProject = null;
			removeRenderOverrides(client);
			LOGGER.error("failed to load replay {}", file, t);
			String detail = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
			VersionCompat.setScreen(client, new DisconnectedScreen(new TitleScreen(),
					Component.translatable("moment.replay.failed"), Component.literal(detail)));
		} finally {
			loading = false;
			if (active != null) {
				active.resetWallClock();
			}
		}
	}

	/** Forward seeks apply frames immediately; backward seeks reopen the replay at the new point. */
	public static void seek(Minecraft client, long targetMs) {
		seekToSegment(client, targetMs, -1);
	}

	public static void seekToSegment(Minecraft client, long targetMs, int targetSegmentIndex) {
		ReplayPlayback playback = active;
		if (playback == null) {
			return;
		}
		clearTransientVisualsAndAudio(client);
		long clamped = Math.max(playback.clipOriginMs(), Math.min(playback.clipEndMs(), targetMs));
		int resolvedSegIdx = targetSegmentIndex >= 0
				? targetSegmentIndex
				: findSegmentIndexContaining(activeProject, activeFile, playback.durationMs(), clamped);
		if (clamped >= playback.clockMs()) {
			try {
				playback.seekTo(clamped);
				activeSegmentIndex = resolvedSegIdx;
				applyFrameState(client, playback.currentTimeMs());
				clearTransientVisualsAndAudio(client);
				pauseSeekGeneration++;
				playback.resetWallClock();
			} catch (IOException e) {
				LOGGER.error("failed to seek replay to {} ms", clamped, e);
			}
			return;
		}
		boolean wasPaused = playback.isPaused();
		boolean wasEditor = VersionCompat.screen(client) instanceof ReplayEditorScreen;
		CameraMode prevMode = ReplayCameraController.mode();
		boolean prevPoseInitialized = ReplayCameraController.isPoseInitialized();
		double prevX = ReplayCameraController.x();
		double prevY = ReplayCameraController.y();
		double prevZ = ReplayCameraController.z();
		float prevYaw = ReplayCameraController.yaw();
		float prevPitch = ReplayCameraController.pitch();
		float prevRoll = ReplayCameraController.roll();
		float prevFov = ReplayCameraController.fovOverride();
		Path file = activeFile;
		ReplayProject prevProject = activeProject;

		stopKeepOverrides(client);
		if (file != null) {
			pendingProject = prevProject;
			pendingSeekMs = clamped;
			pendingSegmentIndex = resolvedSegIdx;
			pendingOpenEditor = wasEditor;
			pendingPaused = wasPaused;
			pending = file;
			if (client.level == null && client.player == null) {
				pending = null;
				start(client, file);
				if (active != null) {
					active.setPaused(wasPaused);
					ReplayCameraController.setMode(client, prevMode);
					if (prevMode == CameraMode.FREECAM && prevPoseInitialized) {
						ReplayCameraController.jumpToPose(prevX, prevY, prevZ, prevYaw, prevPitch, prevRoll, prevFov);
					}
					active.resetWallClock();
				}
			}
		}
	}

	/** Clears all in-flight sounds, particles, floating totem overlay, titles, toasts, and sound dedup state. */
	public static void clearTransientVisualsAndAudio(Minecraft client) {
		ReplayPlayerController.resetSoundGuard();
		ReplayPlayerController.onSeek();
		if (client == null) {
			return;
		}
		if (client.getSoundManager() != null) {
			client.getSoundManager().stop();
		}
		if (client.particleEngine != null) {
			client.particleEngine.clearParticles();
		}
		//? if >=26.3 {
		/*if (client.player != null) {
			client.player.resetItemActivation();
		}*/
		//? } else {
		if (client.gameRenderer != null) {
			ScreenEffectRenderer overlay = ((GameRendererOverlayAccessor) client.gameRenderer).moment$getOverlayRenderer();
			if (overlay != null) {
				overlay.resetItemActivation();
			}
		}
		//? }
		if (client.gui != null) {
			//? if >=26.2 {
			/*client.gui.hud.clearTitles();
			if (client.gui.hud instanceof InGameHudReplayState hudState) {
				hudState.moment$resetReplayHudState();
			}*/
			//? } else {
			client.gui.clearTitles();
			if (client.gui instanceof InGameHudReplayState hudState) {
				hudState.moment$resetReplayHudState();
			}
			//? }
		}
		//? if >=26.2 {
		/*if (client.gui != null && client.gui.toastManager() != null) {
			client.gui.toastManager().clear();
		}*/
		//? } else {
		if (client.getToastManager() != null) {
			client.getToastManager().clear();
		}
		//? }
	}

	public static void refreshKeyframes(Minecraft client) {
		String key = activeProfileKey();
		if (active == null || key == null || key.isBlank()) {
			return;
		}
		replayProfile = RenderProfiles.load(key);
		appliedKeyframe = -2;
		applyFrameState(client, active.currentTimeMs());
	}

	/** Applies player poses, GUIs, render profile keyframes, environment overrides, effects, and camera path/shake at {@code tMs}. */
	public static void applyFrameState(Minecraft client, double tMs) {
		if (active == null) {
			return;
		}
		ReplayPlayerController.applyAt(client, active, tMs);
		ReplayGuiController.applyAt(client, active, tMs);
		applyVisualAndCameraState(client, tMs);
	}

	public static void applyVisualAndCameraState(Minecraft client, double tMs) {
		if (active == null) {
			return;
		}
		long timeMs = Math.max(0L, Math.round(tMs));
		if (replayProfile != null) {
			int index = replayProfile.keyframeIndexAt(timeMs);
			if (index != appliedKeyframe) {
				appliedKeyframe = index;
				RenderProfiles.applyStateWithFallback(client, replayProfile.resolveAt(timeMs), previousRender);
			}
		}
		ReplayProject.VisualEffects fx = activeProject != null ? activeProject.effects() : ReplayProject.VisualEffects.DEFAULT;
		EnvironmentOverride.setEffects(fx);
		ReplayCameraController.applyPathAt(tMs);
		ReplayCameraController.applyShakeAt(tMs, fx.cameraShake());
	}

	public static RenderProfiles.Snapshot baselineRenderSnapshot() {
		return previousRender;
	}

	public static void restoreOnShutdown(Minecraft client) {
		if (client == null || previousRender == null) {
			return;
		}
		removeRenderOverrides(client);
	}

	public static void restart(Minecraft client) {
		Path file = activeFile;
		if (file == null) {
			return;
		}
		stopKeepOverrides(client);
		play(client, file);
	}

	private static void stopKeepOverrides(Minecraft client) {
		ReplayPlayback playback = active;
		clearTransientVisualsAndAudio(client);
		active = null;
		activeFile = null;
		activeReplayId = null;
		replayProfile = null;
		activeProject = null;
		appliedKeyframe = -2;
		activeSegmentIndex = 0;
		pendingSegmentIndex = -1;
		pendingPaused = null;
		pendingEditorReady = false;
		pendingReadyPaused = null;
		ReplayCameraController.onReplayStop(client);
		ReplayPlayerController.onReplayStop(client);
		ReplayGuiController.onReplayStop(client);
		if (playback != null) {
			playback.stop();
		}
	}

	private static void removeRenderOverrides(Minecraft client) {
		if (previousRender != null) {
			RenderProfiles.restore(client, previousRender);
			previousRender = null;
		} else {
			EnvironmentOverride.clear();
		}
	}

	private static double musicTimelineMs() {
		if (active == null) {
			return 0.0;
		}
		if (activeProject != null && activeProject.clipSegments != null && !activeProject.clipSegments.isEmpty()) {
			List<ReplayProject.ClipSegment> segs = activeProject.exportSegments(active.clipEndMs());
			if (!segs.isEmpty()) {
				int idx = Math.max(0, Math.min(segs.size() - 1, activeSegmentIndex));
				double cursor = 0.0;
				for (int i = 0; i < idx; i++) {
					cursor += segs.get(i).outputDurationMs();
				}
				ReplayProject.ClipSegment cur = segs.get(idx);
				double clamped = Math.max(cur.startMs(), Math.min(cur.endMs(), active.currentTimeMs()));
				return cursor + (clamped - cur.startMs()) / cur.speed();
			}
		}
		return Math.max(0.0, active.currentTimeMs() - active.clipOriginMs());
	}

	public static void stopPlayback(Minecraft client) {
		stop(client, false);
	}

	public static void stop(Minecraft client, boolean announce) {
		ReplayPlayback playback = active;
		ReplayMusicPlayer.stop();
		clearTransientVisualsAndAudio(client);
		active = null;
		activeFile = null;
		activeReplayId = null;
		replayProfile = null;
		activeProject = null;
		appliedKeyframe = -2;
		activeSegmentIndex = 0;
		pendingSegmentIndex = -1;
		pendingPaused = null;
		pendingEditorReady = false;
		pendingReadyPaused = null;
		ReplayCameraController.onReplayStop(client);
		ReplayPlayerController.onReplayStop(client);
		ReplayGuiController.onReplayStop(client);
		if (playback == null) {
			removeRenderOverrides(client);
			return;
		}
		playback.stop();
		if (VersionCompat.screen(client) instanceof DisconnectedScreen || VersionCompat.screen(client) instanceof ReplayEditorScreen) {
			VersionCompat.setScreen(client, new TitleScreen());
		}
		removeRenderOverrides(client);
		if (announce) {
			message(client, Component.translatable("moment.replay.stopped"));
		}
	}

	private static void message(Minecraft client, Component text) {
		if (ReplayExporter.isRunning() || client == null || client.gui == null) {
			return;
		}
		VersionCompat.addChatMessage(client, Component.literal("[Moment] ").append(text));
	}
}
