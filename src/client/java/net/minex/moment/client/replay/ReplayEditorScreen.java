package net.minex.moment.client.replay;

import com.mojang.blaze3d.platform.InputConstants;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import net.minex.moment.client.MomentClient;
import net.minex.moment.client.MomentHud;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.EncoderProber;
import net.minex.moment.client.export.ExportSettings;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiScreen;
import net.minex.moment.client.imgui.ImGuiTheme;
//? if >=26.3 {
/*import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;*/
//? } else {
import org.lwjgl.PointerBuffer;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
//? }
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class ReplayEditorScreen extends ImGuiScreen {
	private static final int MAX_UNDO_STEPS = 20;
	private static final double[] SEGMENT_SPEEDS = {0.25, 0.5, 1.0, 2.0, 4.0};

	enum DragTarget {
		NONE,
		PLAYHEAD,
		CLIP_TRIM_LEFT,
		CLIP_TRIM_RIGHT,
		CLIP_MOVE,
		CAMERA_KEYFRAME,
		ENV_KEYFRAME,
		AUDIO_OFFSET,
		VIEWPORT_LOOK
	}

	private final Deque<String> undoStack = new ArrayDeque<>();
	private final ImString musicPathBuf = new ImString(512);

	private boolean inspectorOpen = true;
	private boolean inspectorUserToggled;
	private int inspectorTab;
	private boolean helpOpen;
	private boolean cleanPreview;
	private boolean addClipPickerOpen;
	private List<ReplayEntry> pickerEntries = List.of();
	private boolean modalsNeedOpen;
	private boolean helpNeedsOpen;

	private String lastChosenShaderPack = "";
	private volatile boolean musicDialogOpen;

	private DragTarget dragTarget = DragTarget.NONE;
	private int selectedCamKf = -1;
	private int selectedEnvKf = -1;
	private RenderProfile.Keyframe draggedEnvKf;
	private volatile boolean pickerLoading;
	private int selectedSegment;
	private int draggedClipIndex = -1;
	private long dragOrigStartMs;
	private long dragOrigEndMs;
	private long dragStartMouseTimeMs;
	private long dragOrigAudioOffsetMs;
	private long scrubTargetRelMs = -1L;
	private long lastScrubSeekMs;

	private double lastDragX;
	private double lastDragY;
	private boolean viewportPendingDrag;
	private double viewportClickX;
	private double viewportClickY;

	private double timelineZoom = 1.0;
	private long viewStartRelMs;

	private boolean fovOverrideEnabled;
	private float fovOverrideValue = 70.0f;
	private boolean timeOverrideEnabled;
	private long timeOverrideValue = 6000L;
	private boolean gammaOverrideEnabled;
	private double gammaOverrideValue = 0.5;
	private float fxShake;

	// Last viewport bounds in ImGui framebuffer coordinates.
	private float vpX1;
	private float vpY1;
	private float vpX2;
	private float vpY2;
	private boolean overlayActive;

	private float inspectorWidth = EditorInspectorPanel.DEFAULT_WIDTH;
	private float timelineHeight = EditorTimelinePanel.DEFAULT_HEIGHT;

	public ReplayEditorScreen() {
		super(Component.translatableWithFallback("moment.editor.title", "Moment Studio"));
	}

	public static boolean allowsFreecamInput(Screen screen) {
		if (!(screen instanceof ReplayEditorScreen)) {
			return false;
		}
		return !ImGuiBackend.wantsTextInput();
	}

	public static boolean isCleanPreviewActive(Screen screen) {
		return screen instanceof ReplayEditorScreen editor && editor.cleanPreview;
	}

	@Override
	protected void init() {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			onClose();
			return;
		}
		if (!inspectorUserToggled && this.minecraft != null && this.minecraft.getWindow() != null) {
			inspectorOpen = this.minecraft.getWindow().getWidth() >= 700;
		}
		ReplayProject project = ReplayManager.activeProject();
		syncFxFields(project);
		syncProfileOverrides();
		EnvironmentOverride.setAspectGuide(ExportSettings.loadSaved().aspectCrop());
		if (project != null && project.audioTrack() != null) {
			musicPathBuf.set(project.audioTrack().filePath());
		} else {
			musicPathBuf.set("");
		}
		if (net.minex.moment.client.export.EncoderProber.cachedResult() == null) {
			//? if >=1.21.11 {
			net.minecraft.util.Util.ioPool().execute(() -> {
			//? } else {
			/*net.minecraft.Util.ioPool().execute(() -> {*/
			//? }
				String ffmpeg = net.minex.moment.client.export.FfmpegManager.locate();
				if (ffmpeg != null) {
					net.minex.moment.client.export.EncoderProber.probeAsync(ffmpeg);
				}
			});
		}
	}

	//? if >=26.4 {
	/*@Override
	public void extractRenderState(GuiGraphicsExtractor context) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null || this.minecraft == null) {
			onClose();
			return;
		}
		double scale = this.minecraft.getWindow().getGuiScale();
		if (scale <= 0.0) scale = 1.0;
		int embedX = 0;
		int embedY = cleanPreview ? 0 : (int) Math.round(EditorTopBar.HEIGHT / scale);
		int dockScaledH = cleanPreview ? 0 : (int) Math.round(timelineHeight / scale);
		int inspScaledW = (cleanPreview || !inspectorOpen) ? 0 : (int) Math.round(inspectorWidth / scale);
		int embedW = Math.max(1, this.width - inspScaledW);
		int embedH = Math.max(1, this.height - embedY - dockScaledH);
		ReplayGuiController.renderEmbeddedInEditor(context, this.minecraft, embedX, embedY, embedW, embedH, 0.0f);
	}*/
	//? } else if >=26.1 {
	/*@Override
	public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null || this.minecraft == null) {
			onClose();
			return;
		}
		double scale = this.minecraft.getWindow().getGuiScale();
		if (scale <= 0.0) scale = 1.0;
		int embedX = 0;
		int embedY = cleanPreview ? 0 : (int) Math.round(EditorTopBar.HEIGHT / scale);
		int dockScaledH = cleanPreview ? 0 : (int) Math.round(timelineHeight / scale);
		int inspScaledW = (cleanPreview || !inspectorOpen) ? 0 : (int) Math.round(inspectorWidth / scale);
		int embedW = Math.max(1, this.width - inspScaledW);
		int embedH = Math.max(1, this.height - embedY - dockScaledH);
		ReplayGuiController.renderEmbeddedInEditor(context, this.minecraft, embedX, embedY, embedW, embedH, deltaTicks);
	}*/
	//? } else {
	@Override
	public void render(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null || this.minecraft == null) {
			onClose();
			return;
		}
		// Render embedded 1P GUIs underneath ImGui using MC scaled coordinates matching the ImGui viewport cutout.
		double scale = this.minecraft.getWindow().getGuiScale();
		if (scale <= 0.0) scale = 1.0;
		int embedX = 0;
		int embedY = cleanPreview ? 0 : (int) Math.round(EditorTopBar.HEIGHT / scale);
		int dockScaledH = cleanPreview ? 0 : (int) Math.round(timelineHeight / scale);
		int inspScaledW = (cleanPreview || !inspectorOpen) ? 0 : (int) Math.round(inspectorWidth / scale);
		int embedW = Math.max(1, this.width - inspScaledW);
		int embedH = Math.max(1, this.height - embedY - dockScaledH);
		ReplayGuiController.renderEmbeddedInEditor(context, this.minecraft, embedX, embedY, embedW, embedH, deltaTicks);
	}
	//? }

	@Override
	public void buildImGui(Minecraft client) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			onClose();
			return;
		}
		float displayW = ImGui.getIO().getDisplaySizeX();
		float displayH = ImGui.getIO().getDisplaySizeY();

		setInspectorWidth(inspectorWidth, displayW);
		setTimelineHeight(timelineHeight, displayH);

		vpX1 = 0.0f;
		vpY1 = cleanPreview ? 0.0f : EditorTopBar.HEIGHT;
		vpX2 = (cleanPreview || !inspectorOpen) ? displayW : Math.max(0.0f, displayW - inspectorWidth);
		vpY2 = cleanPreview ? displayH : Math.max(vpY1, displayH - timelineHeight);

		if (cleanPreview) {
			overlayActive = false;
			EditorTopBar.drawCleanPreviewBadge(displayW);
			return;
		}

		drawViewportGuides(vpX1, vpY1, vpX2, vpY2);

		// Focus ring around the open 3D viewport cutout.
		int vpBorder = dragTarget == DragTarget.VIEWPORT_LOOK
				? ImGuiTheme.BORDER_STRONG
				: ImGuiTheme.withAlpha(ImGuiTheme.BORDER, 0.7f);
		ImGui.getBackgroundDrawList().addRect(vpX1, vpY1, vpX2, vpY2, vpBorder, 0.0f, 0, 1.0f);

		EditorTopBar.draw(this, client, displayW);
		if (inspectorOpen) {
			EditorInspectorPanel.draw(this, client, displayW, displayH);
		}
		EditorTimelinePanel.draw(this, client, playback, displayW, displayH);

		if (modalsNeedOpen) {
			modalsNeedOpen = false;
			ImGui.openPopup("Add Clip to Project##add_clip_modal");
		}
		if (helpNeedsOpen) {
			helpNeedsOpen = false;
			ImGui.openPopup("Studio Shortcuts##help_modal");
		}
		drawAddClipModal();
		drawHelpModal();

		overlayActive = addClipPickerOpen || helpOpen || ImGui.isPopupOpen("", 0);
	}

	private void drawAddClipModal() {
		float mw = 520.0f;
		float mh = 368.0f;
		ImGui.setNextWindowPos(ImGui.getIO().getDisplaySizeX() * 0.5f,
				ImGui.getIO().getDisplaySizeY() * 0.5f, ImGuiCond.Always, 0.5f, 0.5f);
		ImGui.setNextWindowSize(mw, mh, ImGuiCond.Always);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.PopupBg, ImGuiTheme.BG_PANEL_SOLID);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;
		if (ImGui.beginPopupModal("Add Clip to Project##add_clip_modal", flags)) {
			ImGuiTheme.drawWindowShadow();
			boolean hdrClose = ImGuiTheme.windowHeader("##ac_hdr", "plus", "Add Clip to Project", 36.0f);
			ImGui.setCursorPos(16.0f, 48.0f);
			ImGui.pushFont(ImGuiBackend.fontSmall());
			ImGui.textColored(ImGuiTheme.TEXT_MUTED, "Pick a recording to append to the timeline.");
			ImGui.popFont();

			ImGui.setCursorPos(16.0f, 72.0f);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_CARD);
			if (ImGui.beginChild("##add_clip_list", mw - 32.0f, mh - 128.0f, false)) {
				if (pickerLoading) {
					ImGui.setCursorPos(12.0f, 12.0f);
					ImGui.textColored(ImGuiTheme.TEXT_DIM, "Scanning recordings...");
				} else if (pickerEntries.isEmpty()) {
					ImGui.setCursorPos(12.0f, 12.0f);
					ImGui.textColored(ImGuiTheme.TEXT_DIM, "No playable recordings found.");
				} else {
					ImGui.setCursorPos(6.0f, 6.0f);
					float availW = Math.max(120.0f, ImGui.getContentRegionAvailX() - 6.0f);
					ImDrawList dl = ImGui.getWindowDrawList();
					for (int i = 0; i < pickerEntries.size(); i++) {
						ReplayEntry entry = pickerEntries.get(i);
						ImGui.setCursorPosX(6.0f);
						float rx = ImGui.getCursorScreenPosX();
						float ry = ImGui.getCursorScreenPosY();
						float rh = 32.0f;
						boolean clicked = ImGui.invisibleButton("##ac_row_" + i, availW, rh);
						boolean hovered = ImGui.isItemHovered();
						if (hovered) {
							dl.addRectFilled(rx, ry + 1.0f, rx + availW, ry + rh - 1.0f, ImGuiTheme.ACCENT_ROW, 5.0f);
						}
						dl.addText(rx + 10.0f, ry + (rh - ImGui.getTextLineHeight()) * 0.5f,
								hovered ? ImGuiTheme.TEXT : ImGuiTheme.TEXT_DIM, entry.effectiveTitle());
						ImGui.pushFont(ImGuiBackend.fontMonoSmall());
						String dur = ImGuiTheme.formatClock(entry.clipDurationMs());
						float dw = ImGui.calcTextSize(dur).x;
						dl.addText(rx + availW - dw - 10.0f, ry + (rh - ImGui.getTextLineHeight()) * 0.5f,
								ImGuiTheme.TEXT_MUTED, dur);
						ImGui.popFont();
						if (clicked) {
							appendRecordingToProject(entry);
							addClipPickerOpen = false;
							ImGui.closeCurrentPopup();
						}
					}
				}
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			ImGui.setCursorPos(mw - 116.0f, mh - 42.0f);
			if (hdrClose || ImGuiTheme.chromeButton("##ac_cancel", null, "Cancel", 100.0f, 28.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				addClipPickerOpen = false;
				ImGui.closeCurrentPopup();
			}
			ImGui.endPopup();
		} else {
			addClipPickerOpen = false;
		}
		ImGui.popStyleColor(2);
		ImGui.popStyleVar();
	}

	private void drawHelpModal() {
		float mw = 510.0f;
		float mh = 420.0f;
		ImGui.setNextWindowPos(ImGui.getIO().getDisplaySizeX() * 0.5f,
				ImGui.getIO().getDisplaySizeY() * 0.5f, ImGuiCond.Always, 0.5f, 0.5f);
		ImGui.setNextWindowSize(mw, mh, ImGuiCond.Always);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.PopupBg, ImGuiTheme.BG_PANEL_SOLID);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;
		if (ImGui.beginPopupModal("Studio Shortcuts##help_modal", flags)) {
			ImGuiTheme.drawWindowShadow();
			boolean hdrClose = ImGuiTheme.windowHeader("##help_hdr", "info", "Studio Shortcuts", 36.0f);

			ImGui.setCursorPos(18.0f, 48.0f);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
			if (ImGui.beginChild("##help_rows", mw - 36.0f, mh - 104.0f, false)) {
				helpRow("Space / J", "Play / Pause");
				helpRow("O", "Cycle playback speed");
				helpRow("Left / Right", "Step 1s (Shift: 0.1s)");
				helpRow("Double-Click Viewport", "Toggle Free Cam / Player POV");
				helpRow("Drag Viewport", "Look around (auto-switches to Free Cam)");
				helpRow("Scroll Viewport", "Zoom / Dolly Free Cam");
				helpRow("V / Shift+V", "Toggle POV / Cycle Camera Mode");
				helpRow("S / B / Ctrl+B", "Split clip at playhead");
				helpRow("Delete / Backspace", "Delete selected clip or env keyframe");
				helpRow("Ctrl+Z", "Undo last edit");
				helpRow("Ctrl+Scroll Timeline", "Zoom timeline in / out");
				helpRow("F1", "Hide / Show Studio UI");
				helpRow("H", "Toggle this shortcuts panel");
				helpRow("M / Esc", "Return to playback");
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			ImDrawList dl = ImGui.getWindowDrawList();
			float wx = ImGui.getWindowPosX();
			float wy = ImGui.getWindowPosY();
			dl.addLine(wx, wy + mh - 48.0f, wx + mw, wy + mh - 48.0f, ImGuiTheme.BORDER, 1.0f);
			ImGui.setCursorPos(mw - 116.0f, mh - 38.0f);
			if (hdrClose || ImGuiTheme.chromeButton("##help_close", null, "Close", 100.0f, 28.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
				helpOpen = false;
				ImGui.closeCurrentPopup();
			}
			ImGui.endPopup();
		} else {
			helpOpen = false;
		}
		ImGui.popStyleColor(2);
		ImGui.popStyleVar();
	}

	private static void helpRow(String key, String desc) {
		ImGui.pushFont(ImGuiBackend.fontMonoSmall());
		ImGui.textColored(ImGuiTheme.ACCENT_GLOW, key);
		ImGui.popFont();
		ImGui.sameLine(196.0f);
		ImGui.textColored(ImGuiTheme.TEXT_DIM, desc);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (cleanPreview) {
			cleanPreview = false;
			return true;
		}
		if (overlayActive || ImGuiBackend.wantsCaptureMouse()) {
			return false;
		}
		if ((click.button() == 0 || click.button() == 1) && isInsideViewport(click.x(), click.y())) {
			if (click.button() == 0 && doubled) {
				viewportPendingDrag = false;
				dragTarget = DragTarget.NONE;
				ReplayCameraController.toggleSpectatePov(this.minecraft);
				return true;
			}
			lastDragX = click.x();
			lastDragY = click.y();
			if (ReplayCameraController.isFreecam()) {
				dragTarget = DragTarget.VIEWPORT_LOOK;
				viewportPendingDrag = false;
			} else {
				viewportPendingDrag = true;
				viewportClickX = click.x();
				viewportClickY = click.y();
			}
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
		if (viewportPendingDrag && Math.hypot(click.x() - viewportClickX, click.y() - viewportClickY) >= 3.0) {
			viewportPendingDrag = false;
			selectCameraMode(CameraMode.FREECAM);
			dragTarget = DragTarget.VIEWPORT_LOOK;
			lastDragX = click.x();
			lastDragY = click.y();
		}
		if (dragTarget == DragTarget.VIEWPORT_LOOK) {
			double dx = click.x() - lastDragX;
			double dy = click.y() - lastDragY;
			lastDragX = click.x();
			lastDragY = click.y();
			ReplayCameraController.onMouseLook(dx * 1.4, dy * 1.4);
			return true;
		}
		return super.mouseDragged(click, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		viewportPendingDrag = false;
		if (dragTarget == DragTarget.VIEWPORT_LOOK) {
			dragTarget = DragTarget.NONE;
			return true;
		}
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!overlayActive && !ImGuiBackend.wantsCaptureMouse()
				&& isInsideViewport(mouseX, mouseY) && ReplayCameraController.isFreecam()) {
			ReplayCameraController.onMouseScroll(verticalAmount);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	private boolean isInsideViewport(double scaledX, double scaledY) {
		if (this.minecraft == null || this.minecraft.getWindow() == null) {
			return false;
		}
		double scale = this.minecraft.getWindow().getGuiScale();
		float fbScaleX = ImGuiBackend.isInitialized() ? ImGui.getIO().getDisplayFramebufferScaleX() : 1.0f;
		float fbScaleY = ImGuiBackend.isInitialized() ? ImGui.getIO().getDisplayFramebufferScaleY() : 1.0f;
		double px = (scaledX * scale) / (fbScaleX > 0.0f ? fbScaleX : 1.0f);
		double py = (scaledY * scale) / (fbScaleY > 0.0f ? fbScaleY : 1.0f);
		return px >= vpX1 && px <= vpX2 && py >= vpY1 && py <= vpY2;
	}

	@Override
	public boolean keyPressed(KeyEvent input) {
		if (ImGuiBackend.wantsTextInput()) {
			return false;
		}
		ReplayPlayback playback = ReplayManager.active();
		int key = input.key();
		//? if >=26.3 {
		/*boolean ctrl = input.hasControlDown();
		boolean shift = input.hasShiftDown();*/
		//? } else {
		boolean ctrl = (input.modifiers() & (InputConstants.MOD_CONTROL | InputConstants.MOD_SUPER)) != 0;
		boolean shift = (input.modifiers() & InputConstants.MOD_SHIFT) != 0;
		//? }

		if (ctrl && key == InputConstants.KEY_Z) {
			undoEdit();
			return true;
		}
		if (ctrl && key == InputConstants.KEY_B) {
			splitAtPlayhead();
			return true;
		}
		if (key == InputConstants.KEY_F1) {
			cleanPreview = !cleanPreview;
			return true;
		}
		if (key == InputConstants.KEY_ESCAPE) {
			if (addClipPickerOpen || helpOpen) {
				addClipPickerOpen = false;
				helpOpen = false;
				return true;
			}
			if (cleanPreview) {
				cleanPreview = false;
				return true;
			}
			onClose();
			return true;
		}
		if ((key == InputConstants.KEY_SPACE || key == InputConstants.KEY_J) && playback != null
				&& !ReplayCameraController.matchesMovementKey(this.minecraft, key)) {
			playback.togglePaused();
			return true;
		}
		if (key == InputConstants.KEY_O && playback != null && !ReplayCameraController.matchesMovementKey(this.minecraft, key)) {
			MomentClient.cycleReplaySpeed(playback);
			return true;
		}
		if (key == InputConstants.KEY_LEFT) {
			nudge(shift ? -100L : -1000L);
			return true;
		}
		if (key == InputConstants.KEY_RIGHT) {
			nudge(shift ? 100L : 1000L);
			return true;
		}
		if (key == InputConstants.KEY_DELETE || key == InputConstants.KEY_BACKSPACE) {
			deleteSelectedItem();
			return true;
		}
		if (ReplayCameraController.matchesMovementKey(this.minecraft, key)) {
			return false;
		}
		if (key == InputConstants.KEY_H) {
			toggleHelp();
			return true;
		}
		if (key == InputConstants.KEY_S || key == InputConstants.KEY_B) {
			splitAtPlayhead();
			return true;
		}
		if (key == InputConstants.KEY_V) {
			if (shift) {
				ReplayCameraController.cycleMode(this.minecraft);
			} else {
				ReplayCameraController.toggleSpectatePov(this.minecraft);
			}
			return true;
		}
		if (key == InputConstants.KEY_M) {
			onClose();
			return true;
		}
		return super.keyPressed(input);
	}

	@Override
	public void onFilesDrop(List<Path> paths) {
		if (paths == null || paths.isEmpty()) {
			return;
		}
		for (Path dropped : paths) {
			if (dropped != null && Files.isRegularFile(dropped) && isSupportedAudioFile(dropped)) {
				pushUndoSnapshot();
				String abs = dropped.toAbsolutePath().toString();
				musicPathBuf.set(abs);
				applyMusicPath(abs);
				return;
			}
		}
		MomentHud.pushToast("Unsupported File", "Drop an .mp3, .wav, .ogg, .flac, .m4a, or .aac file", 0xFFF59E0B);
	}

	boolean isInspectorOpen() {
		return inspectorOpen;
	}

	float inspectorWidth() {
		return inspectorWidth;
	}

	void setInspectorWidth(float width, float displayW) {
		float maxW = Math.max(240.0f, Math.min(500.0f, displayW * 0.45f));
		this.inspectorWidth = Math.max(220.0f, Math.min(maxW, width));
	}

	float timelineHeight() {
		return timelineHeight;
	}

	void setTimelineHeight(float height, float displayH) {
		float maxH = Math.max(164.0f, Math.min(340.0f, displayH * 0.48f));
		this.timelineHeight = Math.max(140.0f, Math.min(maxH, height));
	}

	void toggleInspector() {
		inspectorUserToggled = true;
		inspectorOpen = !inspectorOpen;
	}

	int inspectorTab() {
		return inspectorTab;
	}

	void setInspectorTab(int tab) {
		this.inspectorTab = tab;
	}

	boolean isHelpOpen() {
		return helpOpen;
	}

	void toggleHelp() {
		helpOpen = !helpOpen;
		if (helpOpen) {
			helpNeedsOpen = true;
		}
	}

	void toggleCleanPreview() {
		cleanPreview = !cleanPreview;
	}

	boolean isTimeOverrideEnabled() {
		return timeOverrideEnabled;
	}

	void setTimeOverrideEnabled(boolean on) {
		timeOverrideEnabled = on;
		RenderProfile p = ensureActiveProfile();
		p.timeOfDay = on ? timeOverrideValue : null;
		saveAndRefreshProfile(p);
	}

	long timeOverrideValue() {
		return timeOverrideValue;
	}

	void setTimeOverrideValue(long ticks) {
		timeOverrideValue = ticks;
		if (timeOverrideEnabled) {
			RenderProfile p = ensureActiveProfile();
			p.timeOfDay = ticks;
			saveAndRefreshProfile(p);
		}
	}

	void applyVanillaTime(long ticks) {
		timeOverrideEnabled = true;
		timeOverrideValue = ticks;
		RenderProfile p = ensureActiveProfile();
		p.timeOfDay = ticks;
		saveAndRefreshProfile(p);
	}

	boolean isGammaOverrideEnabled() {
		return gammaOverrideEnabled;
	}

	void setGammaOverrideEnabled(boolean on) {
		gammaOverrideEnabled = on;
		RenderProfile p = ensureActiveProfile();
		p.gamma = on ? gammaOverrideValue : null;
		saveAndRefreshProfile(p);
	}

	double gammaOverrideValue() {
		return gammaOverrideValue;
	}

	void setGammaOverrideValue(double val) {
		gammaOverrideValue = Math.max(0.0, Math.min(1.0, val));
		if (gammaOverrideEnabled) {
			RenderProfile p = ensureActiveProfile();
			p.gamma = gammaOverrideValue;
			saveAndRefreshProfile(p);
		}
	}

	boolean isFovOverrideEnabled() {
		return fovOverrideEnabled;
	}

	void setFovOverrideEnabled(boolean on) {
		fovOverrideEnabled = on;
		RenderProfile p = ensureActiveProfile();
		p.fov = on ? Math.round(fovOverrideValue) : null;
		saveAndRefreshProfile(p);
	}

	float fovOverrideValue() {
		return fovOverrideValue;
	}

	void setFovOverrideValue(float val) {
		fovOverrideValue = val;
		if (fovOverrideEnabled) {
			RenderProfile p = ensureActiveProfile();
			p.fov = Math.round(val);
			saveAndRefreshProfile(p);
		}
	}

	float fxShake() {
		return fxShake;
	}

	void setFxShake(float val) {
		fxShake = val;
		ReplayProject project = ReplayManager.activeProject();
		ReplayPlayback playback = ReplayManager.active();
		if (project == null) return;
		project.setEffects(new ReplayProject.VisualEffects(fxShake));
		project.save();
		if (playback != null) {
			ReplayManager.applyFrameState(this.minecraft, playback.currentTimeMs());
		}
	}

	ImString musicPathBuf() {
		return musicPathBuf;
	}

	void updateMusicSettings(float volume, long offsetMs) {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null) return;
		String path = normalizeAudioPath(musicPathBuf.get());
		if (!path.isEmpty()) {
			proj.setAudioTrack(new ReplayProject.AudioTrack(path, volume, offsetMs));
			proj.save();
		}
	}

	void browseMusicFile() {
		if (musicDialogOpen) {
			return;
		}
		musicDialogOpen = true;
		String initialPath = musicDir().toAbsolutePath() + java.io.File.separator;
		String cur = normalizeAudioPath(musicPathBuf.get());
		if (!cur.isEmpty()) {
			try {
				Path p = Path.of(cur);
				if (Files.isRegularFile(p)) {
					initialPath = p.toAbsolutePath().toString();
				} else if (Files.isDirectory(p)) {
					initialPath = p.toAbsolutePath() + java.io.File.separator;
				}
			} catch (Exception e) {
				org.slf4j.LoggerFactory.getLogger("moment").debug("ignoring invalid initial music path {}: {}", cur, e.toString());
			}
		}
		final String defaultPath = initialPath;
		//? if >=26.3 {
		/*try (MemoryStack stack = MemoryStack.stackPush()) {
			SDL_DialogFileFilter.Buffer filters = SDL_DialogFileFilter.malloc(1, stack);
			filters.get(0).name(stack.UTF8("Audio files")).pattern(stack.UTF8("mp3;wav;ogg;flac;m4a;aac"));
			long window = this.minecraft != null && this.minecraft.getWindow() != null
					? this.minecraft.getWindow().handle() : 0L;
			SDLDialog.SDL_ShowOpenFileDialog((userdata, filelist, filter) -> {
				musicDialogOpen = false;
				if (filelist == 0L || this.minecraft == null) {
					return;
				}
				org.lwjgl.PointerBuffer list = org.lwjgl.system.MemoryUtil.memPointerBuffer(filelist, 1);
				long first = list.get(0);
				if (first == 0L) {
					return;
				}
				String picked = org.lwjgl.system.MemoryUtil.memUTF8Safe(first);
				if (picked != null && !picked.isBlank()) {
					this.minecraft.execute(() -> {
						pushUndoSnapshot();
						musicPathBuf.set(picked);
						applyMusicPath(picked);
					});
				}
			}, 0L, window, filters, defaultPath, false);
		} catch (Throwable t) {
			musicDialogOpen = false;
			org.slf4j.LoggerFactory.getLogger("moment").warn("music file picker failed: {}", t.toString());
		}*/
		//? } else {
		Thread picker = new Thread(() -> {
			String selected = null;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				PointerBuffer filters = stack.mallocPointer(6);
				filters.put(stack.UTF8("*.mp3"));
				filters.put(stack.UTF8("*.wav"));
				filters.put(stack.UTF8("*.ogg"));
				filters.put(stack.UTF8("*.flac"));
				filters.put(stack.UTF8("*.m4a"));
				filters.put(stack.UTF8("*.aac"));
				filters.flip();
				selected = TinyFileDialogs.tinyfd_openFileDialog(
						"Select Music File",
						defaultPath,
						filters,
						"Audio files (*.mp3, *.wav, *.ogg, *.flac, *.m4a, *.aac)",
						false);
			} catch (Throwable t) {
				org.slf4j.LoggerFactory.getLogger("moment").warn("music file picker failed: {}", t.toString());
			} finally {
				musicDialogOpen = false;
			}
			if (selected != null && !selected.isBlank() && this.minecraft != null) {
				final String picked = selected;
				this.minecraft.execute(() -> {
					pushUndoSnapshot();
					musicPathBuf.set(picked);
					applyMusicPath(picked);
				});
			}
		}, "moment-music-picker");
		picker.setDaemon(true);
		picker.start();
		//? }
	}

	void applyMusicTrack() {
		applyMusicPath(musicPathBuf.get());
	}

	void clearMusicTrack() {
		pushUndoSnapshot();
		musicPathBuf.set("");
		ReplayProject proj = ReplayManager.activeProject();
		if (proj != null) {
			proj.setAudioTrack(null);
			proj.save();
		}
	}

	void selectQuickMusic(Path file) {
		pushUndoSnapshot();
		String abs = file.toAbsolutePath().toString();
		musicPathBuf.set(abs);
		applyMusicPath(abs);
	}

	private void applyMusicPath(String rawPath) {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null) return;
		String path = normalizeAudioPath(rawPath);
		musicPathBuf.set(path);
		if (path.isEmpty()) {
			proj.setAudioTrack(null);
			proj.save();
			return;
		}
		try {
			Path file = Path.of(path);
			if (!Files.isRegularFile(file)) {
				MomentHud.pushToast("Music File Not Found", safeFileName(path), 0xFFEF4444);
				return;
			}
			String normalized = file.toAbsolutePath().toString();
			musicPathBuf.set(normalized);
			float vol = proj.audioTrack() == null ? 1.0f : proj.audioTrack().volume();
			long off = proj.audioTrack() == null ? 0L : proj.audioTrack().offsetMs();
			proj.setAudioTrack(new ReplayProject.AudioTrack(normalized, vol, off));
			proj.save();
			ReplayMusicPlayer.resetErrorState();
			if (!ReplayMusicPlayer.isWavFile(normalized)
					&& net.minex.moment.client.export.FfmpegManager.locate() == null) {
				MomentHud.pushToast("Music Added (No Preview)",
						"Install FFmpeg to preview " + safeFileName(normalized), 0xFFF59E0B);
			} else {
				MomentHud.pushToast("Music Track Added", safeFileName(normalized), 0xFF3B82F6);
			}
		} catch (Exception e) {
			MomentHud.pushToast("Invalid Music Path", safeFileName(path), 0xFFEF4444);
		}
	}

	void openMusicFolder() {
		Path dir = musicDir();
		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger("moment").warn("could not create music dir {}: {}", dir, e.toString());
		}
		VersionCompat.openPath(dir);
	}

	static List<Path> scanMusicFolder() {
		Path dir = musicDir();
		if (!Files.isDirectory(dir)) return List.of();
		try (Stream<Path> s = Files.list(dir)) {
			return s.filter(Files::isRegularFile)
					.filter(ReplayEditorScreen::isSupportedAudioFile)
					.limit(5)
					.toList();
		} catch (IOException e) {
			return List.of();
		}
	}

	private static Path musicDir() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("music");
	}

	private static boolean isSupportedAudioFile(Path p) {
		Path name = p.getFileName();
		if (name == null) return false;
		String n = name.toString().toLowerCase(Locale.ROOT);
		return n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".ogg")
				|| n.endsWith(".flac") || n.endsWith(".m4a") || n.endsWith(".aac");
	}

	private static String normalizeAudioPath(String raw) {
		String s = raw == null ? "" : raw.trim();
		while (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
			s = s.substring(1, s.length() - 1).trim();
		}
		return s;
	}

	static String safeFileName(String path) {
		String clean = normalizeAudioPath(path);
		if (clean.isEmpty()) return "";
		try {
			Path pName = Path.of(clean).getFileName();
			if (pName != null) return pName.toString();
		} catch (Exception e) {
			org.slf4j.LoggerFactory.getLogger("moment").debug("falling back to string filename parse for {}", clean);
		}
		int slash = Math.max(clean.lastIndexOf('/'), clean.lastIndexOf('\\'));
		return slash >= 0 && slash + 1 < clean.length() ? clean.substring(slash + 1) : clean;
	}

	RenderProfile ensureActiveProfile() {
		RenderProfile p = ReplayManager.activeProfile();
		if (p != null) return p;
		return RenderProfiles.load(ReplayManager.activeProfileKey());
	}

	void saveAndRefreshProfile(RenderProfile profile) {
		RenderProfiles.save(ReplayManager.activeProfileKey(), profile);
		ReplayManager.refreshKeyframes(this.minecraft);
	}

	static boolean hudGuisEnabled() {
		ReplayProject proj = ReplayManager.activeProject();
		return proj == null || proj.includeHudAndGuis();
	}

	int undoCount() {
		return undoStack.size();
	}

	void pushUndoSnapshot() {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null) return;
		String json = proj.snapshotJson();
		if (!undoStack.isEmpty() && undoStack.peek().equals(json)) return;
		undoStack.push(json);
		while (undoStack.size() > MAX_UNDO_STEPS) {
			undoStack.removeLast();
		}
	}

	void undoEdit() {
		ReplayProject proj = ReplayManager.activeProject();
		ReplayPlayback playback = ReplayManager.active();
		if (proj == null || undoStack.isEmpty()) return;
		if (proj.restoreJson(undoStack.pop())) {
			proj.save();
			EnvironmentOverride.syncFromProject(proj);
			syncFxFields(proj);
			musicPathBuf.set(proj.audioTrack() == null ? "" : proj.audioTrack().filePath());
			if (playback != null) {
				ReplayManager.applyFrameState(this.minecraft, playback.currentTimeMs());
			}
		}
	}

	void selectCameraMode(CameraMode mode) {
		ReplayCameraController.setMode(this.minecraft, mode);
	}

	void handleSpectateButton() {
		if (!ReplayCameraController.isSpectatingPlayer()) {
			ReplayCameraController.toggleSpectatePov(this.minecraft);
		} else {
			CameraMode next = ReplayCameraController.isFirstPersonPov()
					? CameraMode.SPECTATOR_FOLLOW
					: CameraMode.FIRST_PERSON;
			ReplayCameraController.setMode(this.minecraft, next);
		}
	}

	void enterFlyMode() {
		ReplayCameraController.setMode(this.minecraft, CameraMode.FREECAM);
		if (this.minecraft != null) {
			VersionCompat.setScreen(this.minecraft, null);
		}
	}

	void openLibrary() {
		if (this.minecraft == null) return;
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> {
			ReplayManager.stopPlayback(mc);
			VersionCompat.setScreen(mc, new ReplayListScreen(new TitleScreen()));
		});
	}

	void openVisuals() {
		if (ReplayManager.active() == null || this.minecraft == null) return;
		VersionCompat.setScreen(this.minecraft, new RenderSettingsScreen(this,
				ReplayManager.activeFile(), ReplayManager.activeProfileKey(), -1L, ReplayManager.activeProject()));
	}

	void openExport() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || ReplayManager.activeFile() == null || this.minecraft == null) return;
		VersionCompat.setScreen(this.minecraft, new ExportSettingsScreen(this, ReplayManager.activeFile(), playback.durationMs(), project));
	}

	void quickToggleShader() {
		if (!ShaderPacks.available()) {
			return;
		}
		RenderProfile p = ensureActiveProfile();
		boolean currentlyOn = (p.shaderPack != null && !p.shaderPack.isEmpty())
				|| (p.shaderPack == null && ShaderPacks.enabled());
		if (currentlyOn) {
			String currentName = (p.shaderPack != null && !p.shaderPack.isEmpty())
					? p.shaderPack
					: ShaderPacks.activePack();
			if (!currentName.isEmpty()) {
				lastChosenShaderPack = currentName;
			}
			p.shaderPack = "";
		} else {
			String target = lastChosenShaderPack;
			if (target == null || target.isEmpty()) {
				String configured = ShaderPacks.configuredPackName();
				if (!configured.isEmpty()) {
					target = configured;
				} else {
					List<String> available = ShaderPacks.list();
					if (available.isEmpty()) {
						openVisuals();
						return;
					}
					target = available.getFirst();
				}
			}
			lastChosenShaderPack = target;
			p.shaderPack = target;
		}
		ImGuiBackend.runAfterFrame(() -> saveAndRefreshProfile(p));
	}

	void addCameraKeyframe() {
		ReplayPlayback pb = ReplayManager.active();
		ReplayProject proj = ReplayManager.activeProject();
		if (pb == null || proj == null) return;
		if (this.minecraft != null && !ReplayCameraController.isFreecam()) {
			ReplayCameraController.setMode(this.minecraft, CameraMode.FREECAM);
			ReplayCameraController.ensureFreecamSpawned(this.minecraft);
		}
		pushUndoSnapshot();
		CameraPath.Easing easing = CameraPath.Easing.SMOOTH;
		List<CameraPath.CameraKeyframe> sorted = proj.sortedCameraKeyframes();
		if (selectedCamKf >= 0 && selectedCamKf < sorted.size()) {
			easing = sorted.get(selectedCamKf).easing();
		}
		CameraPath.CameraKeyframe kf = new CameraPath.CameraKeyframe(
				pb.clockMs(),
				ReplayCameraController.x(),
				ReplayCameraController.y(),
				ReplayCameraController.z(),
				ReplayCameraController.yaw(),
				ReplayCameraController.pitch(),
				ReplayCameraController.roll(),
				ReplayCameraController.fovOverride(),
				easing);
		int idx = proj.putCameraKeyframe(kf);
		setSelectedCamKf(idx);
		selectedEnvKf = -1;
		proj.save();
	}

	void updateSelectedCameraKeyframePose() {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null) return;
		List<CameraPath.CameraKeyframe> sorted = proj.sortedCameraKeyframes();
		if (selectedCamKf < 0 || selectedCamKf >= sorted.size()) return;
		pushUndoSnapshot();
		CameraPath.CameraKeyframe cur = sorted.get(selectedCamKf);
		CameraPath.CameraKeyframe updated = new CameraPath.CameraKeyframe(
				cur.atMs(),
				ReplayCameraController.x(),
				ReplayCameraController.y(),
				ReplayCameraController.z(),
				ReplayCameraController.yaw(),
				ReplayCameraController.pitch(),
				ReplayCameraController.roll(),
				ReplayCameraController.fovOverride(),
				cur.easing());
		setSelectedCamKf(proj.putCameraKeyframe(updated));
		proj.save();
	}

	void setSelectedCameraKeyframeEasing(CameraPath.Easing easing) {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null || easing == null) return;
		List<CameraPath.CameraKeyframe> sorted = proj.sortedCameraKeyframes();
		if (selectedCamKf < 0 || selectedCamKf >= sorted.size()) return;
		pushUndoSnapshot();
		CameraPath.CameraKeyframe updated = sorted.get(selectedCamKf).withEasing(easing);
		setSelectedCamKf(proj.putCameraKeyframe(updated));
		proj.save();
	}

	void setSelectedCameraKeyframeFov(float fov) {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null) return;
		List<CameraPath.CameraKeyframe> sorted = proj.sortedCameraKeyframes();
		if (selectedCamKf < 0 || selectedCamKf >= sorted.size()) return;
		CameraPath.CameraKeyframe updated = sorted.get(selectedCamKf).withFov(fov);
		setSelectedCamKf(proj.putCameraKeyframe(updated));
		proj.save();
	}

	void deleteSelectedCameraKeyframe() {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null || selectedCamKf < 0) return;
		pushUndoSnapshot();
		if (proj.removeCameraKeyframeAt(selectedCamKf)) {
			int remaining = proj.sortedCameraKeyframes().size();
			setSelectedCamKf(Math.min(selectedCamKf, remaining - 1));
			proj.save();
		} else if (!undoStack.isEmpty()) {
			undoStack.pop();
		}
	}

	void addEnvKeyframe() {
		ReplayPlayback pb = ReplayManager.active();
		if (pb == null) return;
		RenderProfile p = ensureActiveProfile();
		RenderProfile snap = new RenderProfile();
		if (timeOverrideEnabled) snap.timeOfDay = timeOverrideValue;
		if (gammaOverrideEnabled) snap.gamma = gammaOverrideValue;
		if (fovOverrideEnabled) snap.fov = Math.round(fovOverrideValue);
		if (p.weather != null) snap.weather = p.weather;
		p.putKeyframe(pb.clockMs(), snap);
		saveAndRefreshProfile(p);
	}

	void openAddClipPicker() {
		pickerEntries = List.of();
		pickerLoading = true;
		addClipPickerOpen = true;
		modalsNeedOpen = true;
		Minecraft mc = this.minecraft;
		java.util.concurrent.CompletableFuture.supplyAsync(() -> {
			try {
				return ReplayFiles.scan().stream().filter(ReplayEntry::playable).toList();
			} catch (IOException e) {
				return List.<ReplayEntry>of();
			}
		}, Util.ioPool()).whenComplete((entries, err) -> {
			if (mc == null) {
				pickerLoading = false;
				return;
			}
			mc.execute(() -> {
				pickerEntries = err != null || entries == null ? List.of() : entries;
				pickerLoading = false;
			});
		});
	}

	private void appendRecordingToProject(ReplayEntry entry) {
		ReplayProject project = ReplayManager.activeProject();
		ReplayPlayback playback = ReplayManager.active();
		if (project == null || playback == null || entry == null) return;
		pushUndoSnapshot();
		long start = Math.max(0L, entry.clipStartMs());
		long end = entry.clipEndMs() > start ? Math.min(entry.durationMs(), entry.clipEndMs()) : entry.durationMs();
		if (end <= start) {
			end = Math.max(start + 1000L, entry.durationMs());
		}
		int idx = project.addRecordingClip(entry.fileName(), start, end, entry.effectiveTitle(), 0, playback.clipEndMs());
		if (idx >= 0) {
			selectedSegment = idx;
			project.save();
		}
	}

	void splitAtPlayhead() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		int idx = project.splitSegmentAt(playback.clockMs(), playback.clipEndMs());
		if (idx >= 0) {
			selectedSegment = idx;
			project.save();
		} else if (!undoStack.isEmpty()) {
			undoStack.pop();
		}
	}

	void deleteSelectedItem() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (selectedCamKf >= 0 && project != null) {
			deleteSelectedCameraKeyframe();
			return;
		}
		if (selectedEnvKf >= 0) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null && profile.keyframes != null) {
				List<RenderProfile.Keyframe> sorted = profile.sortedKeyframes();
				if (selectedEnvKf < sorted.size()) {
					profile.keyframes.remove(sorted.get(selectedEnvKf));
					selectedEnvKf = Math.min(selectedEnvKf, profile.keyframes.size() - 1);
					saveAndRefreshProfile(profile);
					return;
				}
			}
		}
		if (project == null) return;
		pushUndoSnapshot();
		if (playback != null && project.deleteSegmentAt(selectedSegment, playback.clipEndMs())) {
			selectedSegment = Math.max(0, Math.min(selectedSegment, project.exportSegments(playback.clipEndMs()).size() - 1));
			project.save();
			return;
		}
		if (!undoStack.isEmpty()) {
			undoStack.pop();
		}
	}

	void resetAllCuts() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		project.resetSegments(playback.clipOriginMs(), playback.clipEndMs());
		selectedSegment = 0;
		project.save();
	}

	void cycleSelectedSegmentSpeed() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		long clipEnd = playback.clipEndMs();
		List<ReplayProject.ClipSegment> segs = project.exportSegments(clipEnd);
		if (selectedSegment < 0 || selectedSegment >= segs.size()) selectedSegment = 0;
		double cur = segs.get(selectedSegment).speed();
		double next = SEGMENT_SPEEDS[0];
		for (double s : SEGMENT_SPEEDS) {
			if (cur < s - 0.01) {
				next = s;
				break;
			}
		}
		project.setSegmentSpeed(selectedSegment, next, clipEnd);
		project.save();
		playback.invalidateSegmentSpeedCache();
	}

	String selectedSpeedText() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		double spd = 1.0;
		if (playback != null && project != null) {
			List<ReplayProject.ClipSegment> segs = project.exportSegments(playback.clipEndMs());
			int idx = Math.max(0, Math.min(selectedSegment, segs.size() - 1));
			spd = segs.get(idx).speed();
		}
		return formatSpeed(spd);
	}

	static String formatSpeed(double spd) {
		return (spd == Math.round(spd) ? String.valueOf((int) spd) : String.valueOf(spd)) + "x";
	}

	// Timeline helpers accessed by EditorTimelinePanel.
	DragTarget dragTarget() { return dragTarget; }
	boolean isTimelineDragging() { return dragTarget != DragTarget.NONE && dragTarget != DragTarget.VIEWPORT_LOOK; }
	int selectedSegment() { return selectedSegment; }
	void setSelectedSegment(int idx) { this.selectedSegment = idx; }
	int selectedEnvKf() { return selectedEnvKf; }
	void setSelectedEnvKf(int idx) { this.selectedEnvKf = idx; }
	int draggedClipIndex() { return draggedClipIndex; }
	long dragOrigStartMs() { return dragOrigStartMs; }
	long dragOrigEndMs() { return dragOrigEndMs; }
	long dragStartMouseTimeMs() { return dragStartMouseTimeMs; }
	long dragOrigAudioOffsetMs() { return dragOrigAudioOffsetMs; }
	double timelineZoom() { return timelineZoom; }

	void updateDraggedClipIndex(int idx) {
		draggedClipIndex = idx;
		selectedSegment = idx;
	}

	void beginClipDrag(DragTarget target, int index, long origStart, long origEnd, long mouseTimeMs) {
		pushUndoSnapshot();
		dragTarget = target;
		draggedClipIndex = index;
		dragOrigStartMs = origStart;
		dragOrigEndMs = origEnd;
		dragStartMouseTimeMs = mouseTimeMs;
	}

	int selectedCamKf() { return selectedCamKf; }

	void setSelectedCamKf(int idx) {
		selectedCamKf = idx;
		CameraPathRenderer.setSelectedIndex(idx);
	}

	void beginCamKfDrag(int kfIdx) {
		pushUndoSnapshot();
		setSelectedCamKf(kfIdx);
		selectedEnvKf = -1;
		dragTarget = DragTarget.CAMERA_KEYFRAME;
	}

	void moveSelectedCamKfTo(ReplayProject project, long absTargetMs) {
		if (project == null || selectedCamKf < 0) return;
		List<CameraPath.CameraKeyframe> sorted = project.sortedCameraKeyframes();
		if (selectedCamKf >= sorted.size()) return;
		CameraPath.CameraKeyframe updated = sorted.get(selectedCamKf).withTime(absTargetMs);
		List<CameraPath.CameraKeyframe> next = new java.util.ArrayList<>(sorted);
		next.set(selectedCamKf, updated);
		project.cameraKeyframes = new java.util.ArrayList<>(CameraPath.sort(next));
		setSelectedCamKf(project.cameraKeyframes.indexOf(updated));
	}

	RenderProfile.Keyframe draggedEnvKf() { return draggedEnvKf; }

	void beginEnvKfDrag(int kfIdx, RenderProfile.Keyframe kf) {
		selectedEnvKf = kfIdx;
		draggedEnvKf = kf;
		dragTarget = DragTarget.ENV_KEYFRAME;
	}

	void beginAudioDrag(long origOffsetMs, long mouseTimeMs) {
		pushUndoSnapshot();
		dragOrigAudioOffsetMs = origOffsetMs;
		dragStartMouseTimeMs = mouseTimeMs;
		dragTarget = DragTarget.AUDIO_OFFSET;
	}

	void beginPlayheadScrub(Minecraft client, ReplayPlayback playback, ReplayProject project, long relMs) {
		dragTarget = DragTarget.PLAYHEAD;
		scrubTargetRelMs = relMs;
		if (project == null || !project.hasMultipleRecordings()) {
			long initialAbs = playback.playbackMsFromClip(relMs);
			if (initialAbs >= playback.clockMs()) {
				ReplayManager.seek(client, initialAbs);
			}
		}
		lastScrubSeekMs = System.currentTimeMillis();
	}

	void updatePlayheadScrub(Minecraft client, ReplayPlayback playback, ReplayProject project, long relMs) {
		scrubTargetRelMs = relMs;
		if (project == null || !project.hasMultipleRecordings()) {
			long nowMs = System.currentTimeMillis();
			long absTarget = playback.playbackMsFromClip(relMs);
			if (absTarget >= playback.clockMs() && nowMs - lastScrubSeekMs >= 120L) {
				lastScrubSeekMs = nowMs;
				ReplayManager.seek(client, absTarget);
			}
		}
	}

	void finishTimelineDrag(Minecraft client, ReplayPlayback playback, ReplayProject project) {
		if (dragTarget == DragTarget.PLAYHEAD && playback != null && scrubTargetRelMs >= 0L) {
			long relTarget = scrubTargetRelMs;
			scrubTargetRelMs = -1L;
			if (project != null && project.hasMultipleRecordings()) {
				ImGuiBackend.runAfterFrame(() -> seekInSequence(project, playback, relTarget));
			} else {
				long targetMs = playback.playbackMsFromClip(relTarget);
				ImGuiBackend.runAfterFrame(() -> ReplayManager.seek(client, targetMs));
			}
		} else if (dragTarget == DragTarget.ENV_KEYFRAME) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null) {
				saveAndRefreshProfile(profile);
			}
		} else if ((dragTarget == DragTarget.CAMERA_KEYFRAME || dragTarget == DragTarget.CLIP_TRIM_LEFT
				|| dragTarget == DragTarget.CLIP_TRIM_RIGHT || dragTarget == DragTarget.CLIP_MOVE
				|| dragTarget == DragTarget.AUDIO_OFFSET) && project != null) {
			project.save();
		}
		draggedEnvKf = null;
		draggedClipIndex = -1;
		dragTarget = DragTarget.NONE;
	}

	private void seekInSequence(ReplayProject project, ReplayPlayback playback, long seqRelMs) {
		List<ReplayProject.ClipSegment> segs = project.exportSegments(playback.clipEndMs());
		long cursor = 0L;
		for (int i = 0; i < segs.size(); i++) {
			ReplayProject.ClipSegment seg = segs.get(i);
			long segOut = seg.outputDurationMs();
			if (seqRelMs <= cursor + segOut || i == segs.size() - 1) {
				selectedSegment = i;
				long localOut = Math.max(0L, Math.min(segOut, seqRelMs - cursor));
				long targetSrcMs = seg.startMs() + Math.round(localOut * seg.speed());
				String segRec = project.recordingForSegment(seg);
				String curRec = ReplayManager.activeFile() == null ? "" : ReplayManager.activeFile().getFileName().toString();
				if (!segRec.isBlank() && !segRec.equals(curRec)) {
					Path nextFile = ReplayFiles.resolveRecording(segRec);
					if (nextFile != null) {
						ReplayManager.switchProjectRecording(this.minecraft, nextFile, targetSrcMs, true);
						return;
					}
				}
				ReplayManager.seek(this.minecraft, targetSrcMs);
				return;
			}
			cursor += segOut;
		}
	}

	long activeTimelineDurationMs(ReplayPlayback playback, ReplayProject project) {
		if (project != null && project.hasMultipleRecordings()) {
			return Math.max(1000L, project.totalExportDurationMs(playback.clipEndMs()));
		}
		return Math.max(1L, playback.clipDurationMs());
	}

	long activePlayheadRelMs(ReplayPlayback playback, ReplayProject project) {
		if (scrubTargetRelMs >= 0L) {
			return scrubTargetRelMs;
		}
		if (project != null && project.hasMultipleRecordings()) {
			String curFile = ReplayManager.activeFile() == null ? "" : ReplayManager.activeFile().getFileName().toString();
			List<ReplayProject.ClipSegment> segs = project.exportSegments(playback.clipEndMs());
			long cursor = 0L;
			long clock = playback.clockMs();
			for (int i = 0; i < segs.size(); i++) {
				ReplayProject.ClipSegment seg = segs.get(i);
				String segRec = project.recordingForSegment(seg);
				if ((i == selectedSegment || selectedSegment < 0) && (segRec.isBlank() || segRec.equals(curFile))) {
					long clamped = Math.max(seg.startMs(), Math.min(seg.endMs(), clock));
					return cursor + Math.round((clamped - seg.startMs()) / seg.speed());
				}
				cursor += seg.outputDurationMs();
			}
		}
		return playback.clipRelativeMs(playback.clockMs());
	}

	void adjustZoom(double factor) {
		ReplayPlayback playback = ReplayManager.active();
		timelineZoom = Math.max(1.0, Math.min(8.0, timelineZoom * factor));
		if (playback != null) {
			long clipDuration = Math.max(1L, playback.clipDurationMs());
			long spanMs = visibleSpanMs(clipDuration);
			long playheadRel = playback.clipRelativeMs(playback.clockMs());
			viewStartRelMs = Math.max(0L, Math.min(Math.max(0L, clipDuration - spanMs), playheadRel - spanMs / 2L));
		}
	}

	void panTimeline(long deltaMs, long clipDuration, long spanMs) {
		viewStartRelMs = Math.max(0L, Math.min(Math.max(0L, clipDuration - spanMs), viewStartRelMs + deltaMs));
	}

	long visibleSpanMs(long clipDuration) {
		return Math.max(500L, Math.round(clipDuration / timelineZoom));
	}

	long clampViewStart(long clipDuration, long spanMs) {
		long maxStart = Math.max(0L, clipDuration - spanMs);
		viewStartRelMs = Math.max(0L, Math.min(maxStart, viewStartRelMs));
		return viewStartRelMs;
	}

	void nudge(long deltaMs) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) return;
		long target = Math.max(playback.clipOriginMs(), Math.min(playback.clipEndMs(), playback.clockMs() + deltaMs));
		keepPlayheadInView(playback.clipRelativeMs(target), Math.max(1L, playback.clipDurationMs()));
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> ReplayManager.seek(mc, target));
	}

	void keepPlayheadInView(long playheadRel, long clipDuration) {
		long spanMs = visibleSpanMs(clipDuration);
		if (playheadRel < viewStartRelMs) {
			viewStartRelMs = playheadRel;
		} else if (playheadRel > viewStartRelMs + spanMs) {
			viewStartRelMs = Math.max(0L, playheadRel - spanMs);
		}
		clampViewStart(clipDuration, spanMs);
	}

	void jumpToTrimIn() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null) return;
		long origin = playback.clipOriginMs();
		long target = project == null ? origin : Math.max(origin, project.trimInMs());
		keepPlayheadInView(playback.clipRelativeMs(target), Math.max(1L, playback.clipDurationMs()));
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> ReplayManager.seek(mc, target));
	}

	void jumpToTrimOut() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null) return;
		long clipEnd = playback.clipEndMs();
		long target = project == null ? clipEnd : Math.min(clipEnd, project.effectiveOutMs(clipEnd));
		keepPlayheadInView(playback.clipRelativeMs(target), Math.max(1L, playback.clipDurationMs()));
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> ReplayManager.seek(mc, target));
	}

	private void syncFxFields(ReplayProject project) {
		if (project == null) return;
		fxShake = project.effects().cameraShake();
	}

	private void syncProfileOverrides() {
		RenderProfile profile = ReplayManager.activeProfile();
		if (profile != null) {
			fovOverrideEnabled = profile.fov != null;
			fovOverrideValue = profile.fov != null
					? profile.fov
					: (this.minecraft != null && this.minecraft.options != null ? this.minecraft.options.fov().get() : 70.0f);
			timeOverrideEnabled = profile.timeOfDay != null;
			if (profile.timeOfDay != null) {
				timeOverrideValue = profile.timeOfDay % 24000L;
			}
			gammaOverrideEnabled = profile.gamma != null;
			gammaOverrideValue = profile.gamma != null
					? Math.max(0.0, Math.min(1.0, profile.gamma))
					: (this.minecraft != null && this.minecraft.options != null
							? Math.max(0.0, Math.min(1.0, this.minecraft.options.gamma().get())) : 0.5);
		} else if (this.minecraft != null && this.minecraft.options != null) {
			fovOverrideValue = this.minecraft.options.fov().get();
			gammaOverrideValue = Math.max(0.0, Math.min(1.0, this.minecraft.options.gamma().get()));
		}
	}

	static String formatTitleCase(String raw) {
		if (raw == null || raw.isBlank()) return "Recorded";
		String lower = raw.toLowerCase(Locale.ROOT);
		return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
	}

	private static void drawViewportGuides(float x1, float y1, float x2, float y2) {
		float vpW = x2 - x1;
		float vpH = y2 - y1;
		if (vpW <= 60.0f || vpH <= 60.0f) {
			return;
		}
		ImDrawList bg = ImGui.getBackgroundDrawList();
		float gx1 = x1;
		float gy1 = y1;
		float gx2 = x2;
		float gy2 = y2;
		double targetRatio = EncoderProber.aspectRatioFor(EnvironmentOverride.aspectGuide());
		if (targetRatio > 0.0) {
			double vpRatio = vpW / vpH;
			if (vpRatio > targetRatio) {
				float boxW = (float) (vpH * targetRatio);
				gx1 = x1 + (vpW - boxW) * 0.5f;
				gx2 = gx1 + boxW;
			} else {
				float boxH = (float) (vpW / targetRatio);
				gy1 = y1 + (vpH - boxH) * 0.5f;
				gy2 = gy1 + boxH;
			}
			int maskCol = ImGuiTheme.abgr(0x7A000000);
			if (gx1 > x1 + 0.5f) {
				bg.addRectFilled(x1, y1, gx1, y2, maskCol);
				bg.addRectFilled(gx2, y1, x2, y2, maskCol);
			}
			if (gy1 > y1 + 0.5f) {
				bg.addRectFilled(x1, y1, x2, gy1, maskCol);
				bg.addRectFilled(x1, gy2, x2, y2, maskCol);
			}
			bg.addRect(gx1, gy1, gx2, gy2, ImGuiTheme.abgr(0x90FFFFFF), 0.0f, 0, 1.0f);
		}
		if (EnvironmentOverride.ruleOfThirds()) {
			int lineCol = ImGuiTheme.abgr(0x38FFFFFF);
			float gw = gx2 - gx1;
			float gh = gy2 - gy1;
			bg.addLine(gx1 + gw / 3.0f, gy1, gx1 + gw / 3.0f, gy2, lineCol, 1.0f);
			bg.addLine(gx1 + (gw * 2.0f) / 3.0f, gy1, gx1 + (gw * 2.0f) / 3.0f, gy2, lineCol, 1.0f);
			bg.addLine(gx1, gy1 + gh / 3.0f, gx2, gy1 + gh / 3.0f, lineCol, 1.0f);
			bg.addLine(gx1, gy1 + (gh * 2.0f) / 3.0f, gx2, gy1 + (gh * 2.0f) / 3.0f, lineCol, 1.0f);
		}
	}

	static String formatMinecraftTime(long ticks) {
		long t = ((ticks % 24000L) + 24000L) % 24000L;
		if (t < 2000L) return "Sunrise";
		if (t < 8000L) return "Day";
		if (t < 12500L) return "Sunset";
		if (t < 22000L) return "Night";
		return "Dawn";
	}
}
