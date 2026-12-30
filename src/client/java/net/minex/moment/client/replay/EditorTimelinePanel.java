package net.minex.moment.client.replay;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import net.minecraft.client.MinecraftClient;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiTheme;
import net.minex.moment.rec.MomentFormat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class EditorTimelinePanel {
	static final float DEFAULT_HEIGHT = 178.0f;
	private static final float TRANSPORT_H = 34.0f;
	private static final float PAD_X = 10.0f;
	private static final float HEADER_W = 56.0f;
	private static final float RULER_H = 20.0f;
	private static final float LANE_GAP = 3.0f;

	private record ClipLayout(
			int index,
			ReplayProject.ClipSegment segment,
			float x1,
			float x2,
			float y,
			float h) {}

	private EditorTimelinePanel() {
	}

	static void draw(ReplayEditorScreen editor, MinecraftClient client, ReplayPlayback playback, float displayW, float displayH) {
		ReplayProject project = ReplayManager.activeProject();
		float height = editor.timelineHeight();
		float dockTop = displayH - height;

		int flags = ImGuiWindowFlags.NoTitleBar
				| ImGuiWindowFlags.NoResize
				| ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse
				| ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar
				| ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.setNextWindowPos(0.0f, dockTop, ImGuiCond.Always);
		ImGui.setNextWindowSize(displayW, height, ImGuiCond.Always);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowRounding, 0.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowBorderSize, 0.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, PAD_X, 8.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 5.0f, 3.0f);
		ImGui.pushStyleColor(ImGuiCol.WindowBg, ImGuiTheme.abgr(0xFA14151B));
		try {
			if (!ImGui.begin("##editor_timeline", flags)) {
				return;
			}
			float splitDy = ImGuiTheme.horizontalSplitter("##tl_resize_split", 0.0f, dockTop, displayW, dockTop);
			if (splitDy != 0.0f) {
				editor.setTimelineHeight(height - splitDy, displayH);
			}

			ImGui.setCursorPos(PAD_X, 8.0f);
			drawTransportBar(editor, playback, project, displayW);
			drawTrackCard(editor, client, playback, project, displayW, dockTop, height);
		} finally {
			ImGui.end();
			ImGui.popStyleColor();
			ImGui.popStyleVar(4);
		}
	}

	private static void drawTransportBar(
			ReplayEditorScreen editor, ReplayPlayback playback, ReplayProject project, float displayW) {
		float bh = 25.0f;
		float rowTop = 8.0f;
		long timelineDur = editor.activeTimelineDurationMs(playback, project);
		long playheadRel = editor.activePlayheadRelMs(playback, project);

		if (ImGuiTheme.chromeButton("##tl_play", playback.isPaused() ? "play" : "pause", "",
				32.0f, bh, ImGuiTheme.ButtonKind.PRIMARY)) {
			playback.togglePaused();
		}
		ImGuiTheme.tooltip("Play / Pause (Space)");
		ImGui.sameLine();

		if (ImGuiTheme.chromeButton("##tl_prev", "prev", "", 26.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			editor.jumpToTrimIn();
		}
		ImGuiTheme.tooltip("Jump to Trim In");
		ImGui.sameLine();

		if (ImGuiTheme.chromeButton("##tl_next", "next", "", 26.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			editor.jumpToTrimOut();
		}
		ImGuiTheme.tooltip("Jump to Trim Out");
		ImGui.sameLine(0.0f, 12.0f);

		ImGui.pushFont(ImGuiBackend.fontMono());
		ImGui.setCursorPosY(rowTop + (bh - ImGui.getTextLineHeight()) * 0.5f);
		ImGui.textColored(ImGuiTheme.TEXT,
				ImGuiTheme.formatClockPrecise(playheadRel) + " / " + ImGuiTheme.formatClockPrecise(timelineDur));
		ImGui.popFont();
		ImGui.sameLine(0.0f, 12.0f);
		ImGui.setCursorPosY(rowTop);

		if (ImGuiTheme.chromeButton("##tl_spd", null, editor.selectedSpeedText(), 44.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			editor.cycleSelectedSegmentSpeed();
		}
		ImGuiTheme.tooltip("Cycle segment speed (0.25x - 4x)");
		ImGui.sameLine();

		int undoCount = editor.undoCount();
		ImGui.beginDisabled(undoCount == 0);
		if (ImGuiTheme.chromeButton("##tl_undo", "undo", undoCount > 0 ? "(" + undoCount + ")" : "",
				undoCount > 0 ? 52.0f : 26.0f, bh, ImGuiTheme.ButtonKind.GHOST)) {
			editor.undoEdit();
		}
		ImGui.endDisabled();
		ImGuiTheme.tooltip("Undo (Ctrl+Z)");

		float wSplit = 66.0f;
		float wClip = 58.0f;
		float wCam = 62.0f;
		float wKey = 56.0f;
		float wDel = 80.0f;
		float totalR = wSplit + wClip + wCam + wKey + wDel + 20.0f;
		float rx = displayW - PAD_X - totalR;
		if (rx > ImGui.getItemRectMaxX() + 10.0f) {
			ImGui.sameLine();
			ImGui.setCursorPos(rx, rowTop);
			if (ImGuiTheme.chromeButton("##tl_split", "scissors", "Split", wSplit, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.splitAtPlayhead();
			}
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tl_clip", "plus", "Clip", wClip, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.openAddClipPicker();
			}
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tl_cam", "plus", "Cam", wCam, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.addCameraKeyframe();
			}
			ImGuiTheme.tooltip("Add camera keyframe at current Free Cam pose");
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tl_env", "plus", "Key", wKey, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.addEnvKeyframe();
			}
			ImGuiTheme.tooltip("Add environment keyframe");
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tl_del", "trash", "Delete", wDel, bh, ImGuiTheme.ButtonKind.DANGER)) {
				editor.deleteSelectedItem();
			}
		}
	}

	private static void drawTrackCard(
			ReplayEditorScreen editor,
			MinecraftClient client,
			ReplayPlayback playback,
			ReplayProject project,
			float displayW,
			float dockTop,
			float dockHeight) {
		float cardX = PAD_X;
		float cardY = dockTop + TRANSPORT_H + 5.0f;
		float cardW = Math.max(160.0f, displayW - PAD_X * 2.0f);
		float cardH = Math.max(108.0f, dockHeight - TRANSPORT_H - 11.0f);
		float tracksAvail = Math.max(70.0f, cardH - RULER_H - 4.0f - LANE_GAP * 3.0f);
		float v1H = Math.max(24.0f, (float) Math.floor(tracksAvail * 0.34f));
		float camH = Math.max(16.0f, (float) Math.floor(tracksAvail * 0.20f));
		float envH = Math.max(16.0f, (float) Math.floor(tracksAvail * 0.18f));
		float audH = Math.max(18.0f, tracksAvail - v1H - camH - envH);

		float headerX = cardX + 2.0f;
		float tlLeft = cardX + HEADER_W;
		float tlRight = cardX + cardW - 2.0f;
		float tlW = Math.max(1.0f, tlRight - tlLeft);
		float rulerY = cardY + 1.0f;
		float v1Y = rulerY + RULER_H + 2.0f;
		float camY = v1Y + v1H + LANE_GAP;
		float envY = camY + camH + LANE_GAP;
		float audY = envY + envH + LANE_GAP;
		float tlBottom = audY + audH;

		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		long timelineDur = editor.activeTimelineDurationMs(playback, project);
		long playheadRel = editor.activePlayheadRelMs(playback, project);

		if (!playback.isPaused() && editor.timelineZoom() > 1.0 && !editor.isTimelineDragging()) {
			editor.keepPlayheadInView(playheadRel, timelineDur);
		}
		long spanMs = editor.visibleSpanMs(timelineDur);
		long spanStart = editor.clampViewStart(timelineDur, spanMs);

		ImDrawList dl = ImGui.getWindowDrawList();
		dl.addRectFilled(cardX, cardY, cardX + cardW, cardY + cardH, ImGuiTheme.abgr(0xFF101116), 4.0f);
		dl.addRect(cardX, cardY, cardX + cardW, cardY + cardH, ImGuiTheme.BORDER, 4.0f, 0, 1.0f);

		ImGui.pushFont(ImGuiBackend.fontSmall());
		String zoomTxt = editor.timelineZoom() > 1.01
				? String.format(Locale.ROOT, "%.1fx", editor.timelineZoom())
				: "Track";
		dl.addText(headerX + 7.0f, rulerY + (RULER_H - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, zoomTxt);
		dl.addText(headerX + 7.0f, v1Y + (v1H - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_DIM, "Video");
		dl.addText(headerX + 7.0f, camY + (camH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, "Cam");
		dl.addText(headerX + 7.0f, envY + (envH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, "Env");
		dl.addText(headerX + 7.0f, audY + (audH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, "Audio");
		ImGui.popFont();

		dl.addLine(tlLeft, rulerY + RULER_H, tlRight, rulerY + RULER_H, ImGuiTheme.BORDER, 1.0f);
		dl.addRectFilled(tlLeft, v1Y, tlRight, v1Y + v1H, ImGuiTheme.abgr(0xFF14161D));
		dl.addRectFilled(tlLeft, camY, tlRight, camY + camH, ImGuiTheme.abgr(0xFF14161D));
		dl.addRectFilled(tlLeft, envY, tlRight, envY + envH, ImGuiTheme.abgr(0xFF14161D));
		dl.addRectFilled(tlLeft, audY, tlRight, audY + audH, ImGuiTheme.abgr(0xFF14161D));

		dl.pushClipRect(tlLeft, rulerY, tlRight, tlBottom, true);

		long majorMs = chooseTickStepMs(spanMs, tlW);
		long minorMs = Math.max(100L, majorMs / 5L);
		long firstMinor = (spanStart / minorMs) * minorMs;
		ImGui.pushFont(ImGuiBackend.fontMonoSmall());
		for (long t = firstMinor; t <= spanStart + spanMs; t += minorMs) {
			if (t < spanStart) continue;
			float tx = timeToX(t, spanStart, spanMs, tlLeft, tlW);
			boolean major = (t % majorMs) == 0L;
			float tickH = major ? 5.0f : 3.0f;
			dl.addLine(tx, rulerY + RULER_H - tickH, tx, rulerY + RULER_H,
					major ? ImGuiTheme.TEXT_MUTED : ImGuiTheme.BORDER, 1.0f);
			if (major && tx + 42.0f < tlRight) {
				dl.addText(tx + 3.0f, rulerY + (RULER_H - ImGui.getTextLineHeight()) * 0.5f - 1.0f,
						ImGuiTheme.TEXT_MUTED, ImGuiTheme.formatClock(t));
			}
		}
		ImGui.popFont();

		boolean seqMode = project != null && project.hasMultipleRecordings();
		if (!seqMode) {
			long trimInRel = project == null ? 0L : playback.clipRelativeMs(Math.max(origin, project.trimInMs()));
			long trimOutRel = project == null ? timelineDur : playback.clipRelativeMs(Math.min(clipEnd, project.effectiveOutMs(clipEnd)));
			float inX = timeToX(trimInRel, spanStart, spanMs, tlLeft, tlW);
			float outX = timeToX(trimOutRel, spanStart, spanMs, tlLeft, tlW);
			if (trimInRel > spanStart && inX > tlLeft) {
				dl.addRectFilled(tlLeft, v1Y, inX, tlBottom, ImGuiTheme.abgr(0x90000000));
			}
			if (trimOutRel < spanStart + spanMs && outX < tlRight) {
				dl.addRectFilled(outX, v1Y, tlRight, tlBottom, ImGuiTheme.abgr(0x90000000));
			}
		}

		List<ClipLayout> layouts = computeClipLayouts(playback, project, spanStart, spanMs, tlLeft, tlW, tlRight, v1Y, v1H);
		for (ClipLayout cl : layouts) {
			boolean sel = cl.index() == editor.selectedSegment();
			float y1 = cl.y() + 1.5f;
			float y2 = cl.y() + cl.h() - 1.5f;
			dl.addRectFilled(cl.x1(), y1, cl.x2(), y2, ImGuiTheme.TRACK_V1, 3.0f);
			if (sel) {
				dl.addRect(cl.x1(), y1, cl.x2(), y2, ImGuiTheme.withAlpha(ImGuiTheme.ACCENT_GLOW, 0.70f), 3.0f, 0, 1.0f);
			}

			float cw = cl.x2() - cl.x1();
			if (cw > 34.0f) {
				String baseName = !cl.segment().label().isBlank()
						? cl.segment().label()
						: (!cl.segment().recordingFile().isBlank() ? cl.segment().recordingFile() : "Clip " + (cl.index() + 1));
				String badge = cl.segment().speed() != 1.0
						? baseName + " (" + ReplayEditorScreen.formatSpeed(cl.segment().speed()) + ")"
						: baseName;
				dl.pushClipRect(cl.x1() + 6.0f, y1, cl.x2() - 6.0f, y2, true);
				ImGui.pushFont(ImGuiBackend.fontSmallMedium());
				dl.addText(cl.x1() + 7.0f, y1 + (y2 - y1 - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT, badge);
				ImGui.popFont();
				dl.popClipRect();
			}
		}

		if (!seqMode) {
			for (MomentFormat.Bookmark bm : ReplayManager.activeBookmarks()) {
				if (bm.tRelMs() < origin || bm.tRelMs() > clipEnd) continue;
				long bmRel = playback.clipRelativeMs(bm.tRelMs());
				if (bmRel < spanStart || bmRel > spanStart + spanMs) continue;
				float bx = timeToX(bmRel, spanStart, spanMs, tlLeft, tlW);
				dl.addLine(bx, v1Y + 2.0f, bx, v1Y + v1H - 2.0f, ImGuiTheme.TRACK_KEYFRAME, 1.5f);
				dl.addRectFilled(bx, v1Y + 2.0f, bx + 5.0f, v1Y + 7.0f, ImGuiTheme.TRACK_KEYFRAME, 1.0f);
			}
		}

		if (project != null && project.cameraKeyframes != null && !project.cameraKeyframes.isEmpty()) {
			List<CameraPath.CameraKeyframe> camKfs = project.sortedCameraKeyframes();
			int camCol = ImGuiTheme.abgr(0xFF4CC9F0);
			float cy = camY + camH * 0.5f;
			float r = Math.min(5.5f, Math.max(4.0f, camH * 0.28f));
			if (camKfs.size() >= 2) {
				long firstRel = playback.clipRelativeMs(camKfs.getFirst().atMs());
				long lastRel = playback.clipRelativeMs(camKfs.getLast().atMs());
				float sx = timeToX(Math.max(spanStart, firstRel), spanStart, spanMs, tlLeft, tlW);
				float ex = timeToX(Math.min(spanStart + spanMs, lastRel), spanStart, spanMs, tlLeft, tlW);
				if (ex > sx) {
					dl.addLine(sx, cy, ex, cy, ImGuiTheme.abgr(0x554CC9F0), 2.0f);
				}
			}
			for (int i = 0; i < camKfs.size(); i++) {
				long kfRel = playback.clipRelativeMs(camKfs.get(i).atMs());
				if (kfRel < spanStart || kfRel > spanStart + spanMs) continue;
				float cx = timeToX(kfRel, spanStart, spanMs, tlLeft, tlW);
				int col = (i == editor.selectedCamKf()) ? ImGuiTheme.abgr(0xFFFFFFFF) : camCol;
				dl.addQuadFilled(cx, cy - r, cx + r, cy, cx, cy + r, cx - r, cy, col);
			}
		}

		RenderProfile profile = ReplayManager.activeProfile();
		if (profile != null) {
			List<RenderProfile.Keyframe> envKfs = profile.sortedKeyframes();
			for (int i = 0; i < envKfs.size(); i++) {
				long kfRel = playback.clipRelativeMs(envKfs.get(i).atMs);
				if (kfRel < spanStart || kfRel > spanStart + spanMs) continue;
				float ex = timeToX(kfRel, spanStart, spanMs, tlLeft, tlW);
				float ey = envY + envH * 0.5f;
				int col = (i == editor.selectedEnvKf()) ? ImGuiTheme.abgr(0xFFFFFFFF) : ImGuiTheme.TRACK_KEYFRAME;
				float r = Math.min(5.5f, Math.max(4.0f, envH * 0.24f));
				dl.addQuadFilled(ex, ey - r, ex + r, ey, ex, ey + r, ex - r, ey, col);
			}
		}

		float gameVol = project == null ? 1.0f : project.gameAudioVolume();
		ReplayProject.AudioTrack music = project == null ? null : project.audioTrack();
		if (music != null) {
			String mName = ReplayEditorScreen.safeFileName(music.filePath());
			String mText = "Music: " + mName + " (" + Math.round(music.volume() * 100.0f) + "%, +" + (music.offsetMs() / 1000L) + "s)";
			float musicStartX = Math.min(tlRight - 16.0f, Math.max(tlLeft + 1.0f, timeToX(music.offsetMs(), spanStart, spanMs, tlLeft, tlW)));
			dl.addRectFilled(musicStartX, audY + 1.5f, tlRight - 1.0f, audY + audH - 1.5f, ImGuiTheme.TRACK_AUDIO, 3.0f);
			ImGui.pushFont(ImGuiBackend.fontSmallMedium());
			dl.pushClipRect(musicStartX + 4.0f, audY, tlRight - 4.0f, audY + audH, true);
			dl.addText(musicStartX + 7.0f, audY + (audH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT, mText);
			dl.popClipRect();
			ImGui.popFont();
		} else if (gameVol > 0.01f) {
			dl.addRectFilled(tlLeft + 1.0f, audY + 1.5f, tlRight - 1.0f, audY + audH - 1.5f, ImGuiTheme.TRACK_AUDIO, 3.0f);
			ImGui.pushFont(ImGuiBackend.fontSmallMedium());
			dl.addText(tlLeft + 7.0f, audY + (audH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT,
					"Game Audio (" + Math.round(gameVol * 100.0f) + "%)");
			ImGui.popFont();
		} else {
			ImGui.pushFont(ImGuiBackend.fontSmall());
			dl.addText(tlLeft + 7.0f, audY + (audH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, "Audio Muted");
			ImGui.popFont();
		}

		if (playheadRel >= spanStart && playheadRel <= spanStart + spanMs) {
			float px = timeToX(playheadRel, spanStart, spanMs, tlLeft, tlW);
			dl.addRectFilled(px - 4.0f, rulerY + 1.0f, px + 4.0f, rulerY + 8.0f, ImGuiTheme.PLAYHEAD, 2.0f);
			dl.addLine(px, rulerY + 7.0f, px, tlBottom - 1.0f, ImGuiTheme.PLAYHEAD, 2.0f);
		}

		dl.popClipRect();

		ImGui.setCursorScreenPos(tlLeft, rulerY);
		ImGui.invisibleButton("##tl_canvas", tlW, tlBottom - rulerY);
		boolean hovered = ImGui.isItemHovered();
		boolean active = ImGui.isItemActive();
		ImGuiIO io = ImGui.getIO();
		float mx = io.getMousePosX();
		float my = io.getMousePosY();

		if (hovered && io.getMouseWheel() != 0.0f) {
			float wheel = io.getMouseWheel();
			if (io.getKeyCtrl()) {
				editor.adjustZoom(wheel > 0.0f ? 1.25 : (1.0 / 1.25));
			} else if (editor.timelineZoom() > 1.01) {
				long delta = Math.round(-wheel * Math.max(250L, spanMs / 8L));
				editor.panTimeline(delta, timelineDur, spanMs);
			} else {
				editor.nudge(Math.round(-wheel * 1000.0));
			}
		}

		if (ImGui.isItemActivated()) {
			handleMouseDown(editor, client, playback, project, layouts, mx, my,
					spanStart, spanMs, timelineDur, tlLeft, tlW, v1Y, camY, envY, audY, v1H, camH, envH, audH,
					ImGui.isMouseDoubleClicked(0));
		}
		if (active && editor.isTimelineDragging()) {
			handleMouseDrag(editor, client, playback, project, mx, my, spanStart, spanMs, timelineDur, tlLeft, tlW, v1Y, v1H);
		}
		if (ImGui.isItemDeactivated()) {
			editor.finishTimelineDrag(client, playback, project);
		}
	}

	private static void handleMouseDown(
			ReplayEditorScreen editor,
			MinecraftClient client,
			ReplayPlayback playback,
			ReplayProject project,
			List<ClipLayout> layouts,
			float mx,
			float my,
			long spanStart,
			long spanMs,
			long timelineDur,
			float tlLeft,
			float tlW,
			float v1Y,
			float camY,
			float envY,
			float audY,
			float v1H,
			float camH,
			float envH,
			float audH,
			boolean doubled) {
		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();

		if (my >= v1Y && my <= v1Y + v1H && project != null) {
			for (ClipLayout cl : layouts) {
				if (my >= cl.y() && my <= cl.y() + cl.h() && mx >= cl.x1() - 4.0f && mx <= cl.x2() + 4.0f) {
					editor.setSelectedSegment(cl.index());
					editor.setSelectedEnvKf(-1);
					String segRec = project.recordingForSegment(cl.segment());
					String curRec = ReplayManager.activeFile() == null ? "" : ReplayManager.activeFile().getFileName().toString();
					if (!segRec.isBlank() && !segRec.equals(curRec)) {
						var nextFile = ReplayFiles.resolveRecording(segRec);
						if (nextFile != null) {
							long segStart = cl.segment().startMs();
							ImGuiBackend.runAfterFrame(() -> ReplayManager.switchProjectRecording(client, nextFile, segStart, true));
							return;
						}
					}
					float edgeZone = Math.min(8.0f, Math.max(4.0f, (cl.x2() - cl.x1()) * 0.25f));
					long mouseTime = xToClipRelTime(mx, spanStart, spanMs, timelineDur, tlLeft, tlW);
					ReplayEditorScreen.DragTarget target;
					if (mx <= cl.x1() + edgeZone) {
						target = ReplayEditorScreen.DragTarget.CLIP_TRIM_LEFT;
					} else if (mx >= cl.x2() - edgeZone) {
						target = ReplayEditorScreen.DragTarget.CLIP_TRIM_RIGHT;
					} else {
						target = ReplayEditorScreen.DragTarget.CLIP_MOVE;
					}
					editor.beginClipDrag(target, cl.index(), cl.segment().startMs(), cl.segment().endMs(), mouseTime);
					return;
				}
			}
			if (!project.hasMultipleRecordings()) {
				for (MomentFormat.Bookmark bm : ReplayManager.activeBookmarks()) {
					if (bm.tRelMs() < origin || bm.tRelMs() > clipEnd) continue;
					long bmRel = playback.clipRelativeMs(bm.tRelMs());
					if (bmRel < spanStart || bmRel > spanStart + spanMs) continue;
					float bx = timeToX(bmRel, spanStart, spanMs, tlLeft, tlW);
					if (Math.abs(mx - bx) <= 8.0f) {
						long target = bm.tRelMs();
						ImGuiBackend.runAfterFrame(() -> ReplayManager.seek(client, target));
						return;
					}
				}
			}
		}

		if (my >= camY && my <= camY + camH && project != null) {
			List<CameraPath.CameraKeyframe> camKfs = project.sortedCameraKeyframes();
			for (int i = 0; i < camKfs.size(); i++) {
				long kfRel = playback.clipRelativeMs(camKfs.get(i).atMs());
				if (kfRel < spanStart || kfRel > spanStart + spanMs) continue;
				float cx = timeToX(kfRel, spanStart, spanMs, tlLeft, tlW);
				if (Math.abs(mx - cx) <= 8.0f) {
					CameraPath.CameraKeyframe kf = camKfs.get(i);
					editor.beginCamKfDrag(i);
					long target = kf.atMs();
					ImGuiBackend.runAfterFrame(() -> {
						ReplayManager.seek(client, target);
						ReplayCameraController.setMode(client, CameraMode.FREECAM);
						ReplayCameraController.jumpToPose(kf.x(), kf.y(), kf.z(), kf.yaw(), kf.pitch(), kf.roll(), kf.fov());
					});
					return;
				}
			}
			if (doubled) {
				long relT = xToClipRelTime(mx, spanStart, spanMs, timelineDur, tlLeft, tlW);
				long target = playback.playbackMsFromClip(relT);
				ImGuiBackend.runAfterFrame(() -> {
					ReplayManager.seek(client, target);
					editor.addCameraKeyframe();
				});
				return;
			}
		}

		if (my >= envY && my <= envY + envH) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null) {
				List<RenderProfile.Keyframe> envKfs = profile.sortedKeyframes();
				for (int i = 0; i < envKfs.size(); i++) {
					long kfRel = playback.clipRelativeMs(envKfs.get(i).atMs);
					if (kfRel < spanStart || kfRel > spanStart + spanMs) continue;
					float ex = timeToX(kfRel, spanStart, spanMs, tlLeft, tlW);
					if (Math.abs(mx - ex) <= 8.0f) {
						RenderProfile.Keyframe kf = envKfs.get(i);
						editor.beginEnvKfDrag(i, kf);
						long target = kf.atMs;
						ImGuiBackend.runAfterFrame(() -> ReplayManager.seek(client, target));
						return;
					}
				}
			}
			if (doubled) {
				long relT = xToClipRelTime(mx, spanStart, spanMs, timelineDur, tlLeft, tlW);
				long target = playback.playbackMsFromClip(relT);
				ImGuiBackend.runAfterFrame(() -> {
					ReplayManager.seek(client, target);
					editor.addEnvKeyframe();
				});
				return;
			}
		}

		if (my >= audY && my <= audY + audH && project != null && project.audioTrack() != null) {
			editor.setSelectedEnvKf(-1);
			long mouseTime = xToClipRelTime(mx, spanStart, spanMs, timelineDur, tlLeft, tlW);
			editor.beginAudioDrag(project.audioTrack().offsetMs(), mouseTime);
			return;
		}

		editor.setSelectedCamKf(-1);
		editor.setSelectedEnvKf(-1);
		long rel = xToClipRelTime(mx, spanStart, spanMs, timelineDur, tlLeft, tlW);
		editor.beginPlayheadScrub(client, playback, project, rel);
	}

	private static void handleMouseDrag(
			ReplayEditorScreen editor,
			MinecraftClient client,
			ReplayPlayback playback,
			ReplayProject project,
			float mx,
			float my,
			long spanStart,
			long spanMs,
			long timelineDur,
			float tlLeft,
			float tlW,
			float v1Y,
			float v1H) {
		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		long nowRel = xToClipRelTime(mx, spanStart, spanMs, timelineDur, tlLeft, tlW);

		switch (editor.dragTarget()) {
			case PLAYHEAD -> editor.updatePlayheadScrub(client, playback, project, nowRel);
			case CLIP_TRIM_LEFT -> {
				if (project == null || editor.draggedClipIndex() < 0) return;
				long delta = nowRel - editor.dragStartMouseTimeMs();
				long targetStart = project.hasMultipleRecordings()
						? Math.max(0L, editor.dragOrigStartMs() + delta)
						: Math.max(origin, editor.dragOrigStartMs() + delta);
				project.trimSegmentStart(editor.draggedClipIndex(), targetStart, clipEnd);
			}
			case CLIP_TRIM_RIGHT -> {
				if (project == null || editor.draggedClipIndex() < 0) return;
				long delta = nowRel - editor.dragStartMouseTimeMs();
				long maxDur = project.hasMultipleRecordings() ? 0L : clipEnd;
				project.trimSegmentEnd(editor.draggedClipIndex(), editor.dragOrigEndMs() + delta, maxDur);
			}
			case CLIP_MOVE -> {
				if (project == null || editor.draggedClipIndex() < 0) return;
				int idx = editor.draggedClipIndex();
				List<ReplayProject.ClipSegment> segs = project.exportSegments(clipEnd);
				if (segs.size() > 1) {
					float tlRight = tlLeft + tlW;
					List<ClipLayout> layouts = computeClipLayouts(playback, project, spanStart, spanMs, tlLeft, tlW, tlRight, v1Y, v1H);
					for (ClipLayout cl : layouts) {
						if (cl.index() != idx && mx >= cl.x1() && mx <= cl.x2()) {
							if (project.moveSegment(idx, cl.index(), clipEnd)) {
								editor.updateDraggedClipIndex(cl.index());
							}
							break;
						}
					}
				} else if (!project.hasMultipleRecordings()) {
					long desiredStart = Math.max(origin, editor.dragOrigStartMs() + (nowRel - editor.dragStartMouseTimeMs()));
					long curStart = segs.get(idx).startMs();
					project.shiftSegmentWindow(idx, desiredStart - curStart, clipEnd);
				}
			}
			case CAMERA_KEYFRAME -> {
				if (project != null) {
					long absT = playback.playbackMsFromClip(nowRel);
					editor.moveSelectedCamKfTo(project, Math.max(origin, Math.min(clipEnd, absT)));
				}
			}
			case ENV_KEYFRAME -> {
				RenderProfile profile = ReplayManager.activeProfile();
				RenderProfile.Keyframe dragged = editor.draggedEnvKf();
				if (profile != null && profile.keyframes != null && dragged != null) {
					long absT = playback.playbackMsFromClip(nowRel);
					dragged.atMs = Math.max(origin, Math.min(clipEnd, absT));
					profile.keyframes.sort(Comparator.comparingLong(k -> k.atMs));
					editor.setSelectedEnvKf(profile.keyframes.indexOf(dragged));
				}
			}
			case AUDIO_OFFSET -> {
				if (project != null && project.audioTrack() != null) {
					long newOff = Math.max(0L, editor.dragOrigAudioOffsetMs() + (nowRel - editor.dragStartMouseTimeMs()));
					ReplayProject.AudioTrack cur = project.audioTrack();
					project.setAudioTrack(new ReplayProject.AudioTrack(cur.filePath(), cur.volume(), newOff));
				}
			}
			default -> {
			}
		}
	}

	private static List<ClipLayout> computeClipLayouts(
			ReplayPlayback playback,
			ReplayProject project,
			long spanStart,
			long spanMs,
			float tlLeft,
			float tlW,
			float tlRight,
			float v1Y,
			float v1H) {
		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		List<ReplayProject.ClipSegment> segments = project == null
				? List.of(new ReplayProject.ClipSegment(origin, clipEnd, 1.0))
				: project.exportSegments(clipEnd);
		boolean seqMode = project != null && project.hasMultipleRecordings();
		List<ClipLayout> out = new ArrayList<>(segments.size());
		long cursor = 0L;
		for (int i = 0; i < segments.size(); i++) {
			ReplayProject.ClipSegment seg = segments.get(i);
			long tStart;
			long tEnd;
			if (seqMode) {
				tStart = cursor;
				tEnd = cursor + seg.outputDurationMs();
				cursor = tEnd;
			} else {
				tStart = playback.clipRelativeMs(seg.startMs());
				tEnd = playback.clipRelativeMs(seg.endMs());
			}
			if (tEnd < spanStart || tStart > spanStart + spanMs) continue;
			float sx = timeToX(Math.max(spanStart, tStart), spanStart, spanMs, tlLeft, tlW);
			float ex = Math.min(tlRight, Math.max(sx + 8.0f, timeToX(Math.min(spanStart + spanMs, tEnd), spanStart, spanMs, tlLeft, tlW)));
			out.add(new ClipLayout(i, seg, Math.max(tlLeft, sx), ex, v1Y, v1H));
		}
		return out;
	}

	private static float timeToX(long relMs, long spanStartMs, long spanMs, float left, float width) {
		double ratio = spanMs <= 0L ? 0.0 : Math.max(0.0, Math.min(1.0, (relMs - spanStartMs) / (double) spanMs));
		return left + (float) (ratio * width);
	}

	private static long xToClipRelTime(float x, long spanStartMs, long spanMs, long clipDurMs, float left, float width) {
		double ratio = Math.max(0.0, Math.min(1.0, (x - left) / Math.max(1.0f, width)));
		return Math.max(0L, Math.min(clipDurMs, spanStartMs + Math.round(ratio * spanMs)));
	}

	private static long chooseTickStepMs(long spanMs, float widthPx) {
		long[] candidates = {500L, 1000L, 2000L, 5000L, 10000L, 15000L, 30000L, 60000L, 120000L, 300000L};
		int maxLabels = Math.max(2, (int) (widthPx / 88.0f));
		for (long step : candidates) {
			if (spanMs / step <= maxLabels) {
				return step;
			}
		}
		return 600000L;
	}
}
