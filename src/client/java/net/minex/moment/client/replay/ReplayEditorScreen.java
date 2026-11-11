package net.minex.moment.client.replay;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.util.InputUtil;
import net.minecraft.particle.ParticlesMode;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.Smooth;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import net.minex.moment.client.ui.widget.StudioButton;
import net.minex.moment.client.ui.widget.StudioCheckbox;
import net.minex.moment.client.ui.widget.StudioSlider;
import net.minex.moment.rec.MomentFormat;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Moment Studio Editor:
 * - Slim 28px neutral charcoal top bar (Replays/Effects/Export | Free Cam/Spectate POV/Find Player/+ Keyframe | Fly/Inspector/Hide UI)
 * - Uncluttered 3D viewport with double-click POV toggle and smooth Free Cam drag-look
 * - Clean 184px right Inspector dock (Visuals | Camera) with 20px+ comfortable rows and isolated wheel scroll
 * - Clean 96px bottom Timeline dock (24px transport bar + 62px card with dynamic ruler, trim window, segments, and keyframes)
 */
public final class ReplayEditorScreen extends Screen {
	private static final int TOP_BAR_H = 28;
	private static final int DOCK_H = 118;
	private static final int INSPECTOR_W = 184;
	private static final int INSPECTOR_PAD = 10;
	private static final int TAB_HEADER_H = 30;

	private static final int TIMELINE_PAD_X = 10;
	private static final int TRACK_HEADER_W = 48;
	private static final int CARD_H = 86;
	private static final int RULER_H = 14;
	private static final int V1_H = 20;
	private static final int V2_H = 16;
	private static final int ENV_H = 15;
	private static final int AUD_H = 15;
	private static final int LANE_GAP = 1;
	private static final int MAX_UNDO_STEPS = 20;

	private static final double[] SEGMENT_SPEEDS = {0.25, 0.5, 1.0, 2.0, 4.0};
	private static final String[] WEATHER_OPTIONS = {"RECORDED", "CLEAR", "RAIN", "THUNDER"};

	private enum InspectorTab {
		VISUALS("Scene", "moment.editor.tab.visuals"),
		CAMERA("Camera", "moment.editor.tab.camera");

		final String fallback;
		final String key;

		InspectorTab(String fallback, String key) {
			this.fallback = fallback;
			this.key = key;
		}
	}

	private enum DragTarget {
		NONE,
		PLAYHEAD,
		TRIM_IN,
		TRIM_OUT,
		CLIP_TRIM_LEFT,
		CLIP_TRIM_RIGHT,
		CLIP_MOVE,
		ENV_KEYFRAME,
		AUDIO_OFFSET,
		VIEWPORT_LOOK
	}

	private record InspectorEntry(ClickableWidget widget, int baseY, int height) {}
	private record InspectorSection(String title, int baseY, String subtitle) {}
	private record TooltipZone(int x, int y, int w, int h, String tip) {
		boolean contains(double mx, double my) {
			return mx >= x && mx <= x + w && my >= y && my <= y + h;
		}
	}

	private final List<ClickableWidget> chromeWidgets = new ArrayList<>();
	private final List<InspectorEntry> inspectorEntries = new ArrayList<>();
	private final List<InspectorSection> inspectorSections = new ArrayList<>();
	private final List<TooltipZone> tooltips = new ArrayList<>();
	private final Deque<String> undoStack = new ArrayDeque<>();

	private InspectorTab activeTab = InspectorTab.VISUALS;
	private boolean inspectorOpen = true;
	private boolean inspectorUserToggled = false;
	private boolean weatherPopupOpen = false;
	private int weatherBtnX, weatherBtnY, weatherBtnW;
	private boolean helpOpen;
	private boolean cleanPreview;

	private final Smooth inspectorScroll = new Smooth(0f, 18f);
	private int inspectorContentHeight;

	private StudioButton freeCamTopBtn;
	private StudioButton spectateTopBtn;
	private StudioButton findPlayerTopBtn;
	private StudioButton inspectorToggleBtn;

	private StudioButton visTabBtn;
	private StudioButton camTabBtn;

	private StudioButton camTab1stBtn;
	private StudioButton camTab3rdBtn;
	private StudioButton camTabFreeBtn;
	private StudioButton particlesBtn;
	private StudioButton cloudsBtn;
	private StudioButton weatherDropBtn;
	private StudioSlider fovSlider;
	private StudioSlider timeSlider;
	private StudioSlider gammaSlider;
	private StudioSlider rollSlider;

	private StudioButton playPauseBtn;
	private StudioButton speedBadgeBtn;
	private StudioButton undoBtn;
	private StudioButton tabSpeedBtn;
	private StudioButton tabUndoBtn;
	private TextFieldWidget musicPathField;
	private int musicFieldBoxX, musicFieldBoxY, musicFieldBoxW, musicFieldBoxH;

	private DragTarget dragTarget = DragTarget.NONE;
	private int selectedEnvKf = -1;
	private int selectedSegment = 0;
	private int draggedClipIndex = -1;
	private long dragOrigStartMs;
	private long dragOrigEndMs;
	private long dragStartMouseTimeMs;
	private long dragOrigAudioOffsetMs;
	private long scrubTargetRelMs = -1L;
	private long lastScrubSeekMs = 0L;
	private double lastDragX;
	private double lastDragY;
	private boolean viewportPendingDrag;
	private double viewportClickX;
	private double viewportClickY;
	private boolean addClipPickerOpen;
	private List<ReplayEntry> pickerEntries = List.of();

	private double timelineZoom = 1.0;
	private long viewStartRelMs = 0L;

	private boolean fovOverrideEnabled;
	private float fovOverrideValue = 70.0f;
	private boolean timeOverrideEnabled;
	private long timeOverrideValue = 6000L;
	private boolean gammaOverrideEnabled;
	private double gammaOverrideValue = 0.5;
	private float fxShake;

	private int timeReadoutX;
	private int timeReadoutW;

	public ReplayEditorScreen() {
		super(Text.translatableWithFallback("moment.editor.title", "Moment Studio"));
	}

	public static boolean allowsFreecamInput(Screen screen) {
		if (!(screen instanceof ReplayEditorScreen editor)) {
			return false;
		}
		return editor.musicPathField == null || !editor.musicPathField.isFocused();
	}

	public static boolean isCleanPreviewActive(Screen screen) {
		return screen instanceof ReplayEditorScreen editor && editor.cleanPreview;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		// Keep the live 3D Minecraft viewport crisp and unobstructed.
	}

	@Override
	protected void init() {
		chromeWidgets.clear();
		inspectorEntries.clear();
		inspectorSections.clear();
		tooltips.clear();
		weatherPopupOpen = false;
		musicFieldBoxW = 0;

		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			close();
			return;
		}
		if (!inspectorUserToggled) {
			inspectorOpen = this.width >= 500;
		}
		syncFxFields(ReplayManager.activeProject());
		syncProfileOverrides();

		initTopBar();
		if (inspectorOpen) {
			initInspectorTabs();
			initInspectorBody();
		}
		initTimelineBar(playback);

		int tlLeft = timelineLeft();
		int tlRight = timelineRight();
		int tlW = Math.max(1, tlRight - tlLeft);
		tooltips.add(new TooltipZone(tlLeft, v1Top(), tlW, V1_H,
				"V1 Video: Drag clip edges to trim, drag body to move/reorder, B to split"));
		tooltips.add(new TooltipZone(tlLeft, v2Top(), tlW, V2_H,
				"V2 Video: Secondary track (drag clips up/down between V1 and V2)"));
		tooltips.add(new TooltipZone(tlLeft, envTop(), tlW, ENV_H,
				"Env Track: Double-click or click +Env to keyframe Time, Weather, Brightness & FOV"));
		tooltips.add(new TooltipZone(tlLeft, audioTop(), tlW, AUD_H,
				"Audio Track: Drag music bar horizontally to adjust start offset"));

		refreshChromeVisibility();
	}

	private int btnFitW(Text text, int padX, int minW) {
		return Math.max(minW, this.textRenderer.getWidth(text) + padX);
	}

	private void initTopBar() {
		int y = 4;
		int h = Theme.CONTROL_H;
		boolean roomy = this.width >= 680;
		boolean medium = this.width >= 520;
		int gap = medium ? 6 : 3;
		int pad = 14;

		// Left cluster: Replays/Clips | Effects/FX | Export
		int lx = Theme.S3;
		Text replaysTxt = roomy ? Text.translatableWithFallback("moment.editor.replays", "Replays") : Text.literal("Clips");
		int replaysW = btnFitW(replaysTxt, pad, 34);
		addChrome(new StudioButton(lx, y, replaysW, h,
				replaysTxt, StudioButton.Style.SUBTLE, this::openLibrary)
				.withTooltipText("Return to Moment Library"));
		lx += replaysW + gap;

		Text fxTxt = medium ? Text.translatable("moment.replays.render") : Text.literal("FX");
		int fxW = btnFitW(fxTxt, pad, 24);
		addChrome(new StudioButton(lx, y, fxW, h,
				fxTxt, StudioButton.Style.SUBTLE, this::openVisuals)
				.withTooltipText("Shaders, resource packs & render settings"));
		lx += fxW + gap;

		Text expTxt = roomy ? Text.translatableWithFallback("moment.editor.export_short", "Export") : Text.literal("Export");
		int expW = btnFitW(expTxt, pad, 38);
		addChrome(new StudioButton(lx, y, expW, h,
				expTxt, StudioButton.Style.PRIMARY, this::openExport)
				.withTooltipText("Export clip to MP4/MKV"));
		int leftEnd = lx + expW;

		// Right cluster: Fly | Inspector/Panel | Hide UI
		int rx = this.width - Theme.S3;
		Text hideTxt = roomy ? Text.translatableWithFallback("moment.editor.hide_ui", "Hide UI") : Text.literal("Hide");
		int hideW = btnFitW(hideTxt, pad, 30);
		rx -= hideW;
		addChrome(new StudioButton(rx, y, hideW, h,
				hideTxt, StudioButton.Style.GHOST, () -> {
					cleanPreview = !cleanPreview;
					refreshChromeVisibility();
				}).withTooltipText("Hide Studio UI (F1)"));

		Text inspTxt = roomy ? Text.translatableWithFallback("moment.editor.inspector", "Inspector") : Text.literal("Panel");
		int inspW = btnFitW(inspTxt, pad, 34);
		rx -= inspW + gap;
		inspectorToggleBtn = addChrome(new StudioButton(rx, y, inspW, h,
				inspTxt, StudioButton.Style.SUBTLE, () -> {
					inspectorUserToggled = true;
					inspectorOpen = !inspectorOpen;
					this.clearAndInit();
				}).withActive(inspectorOpen).withTooltipText("Show or hide the Inspector dock"));

		Text flyTxt = Text.translatableWithFallback("moment.editor.fly", "Fly");
		int flyW = btnFitW(flyTxt, pad, 26);
		rx -= flyW + gap;
		addChrome(new StudioButton(rx, y, flyW, h,
				flyTxt, StudioButton.Style.SUBTLE, this::enterFlyMode)
				.withTooltipText("Lock cursor & fly freely with movement keys (press M to return)"));
		int rightStart = rx;

		// Camera cluster centered between Left and Right clusters without overlapping
		CameraMode mode = ReplayCameraController.mode();
		boolean isFreecam = mode == CameraMode.FREECAM;
		boolean isSpectating = ReplayCameraController.isSpectatingPlayer();

		int camGap = medium ? 4 : 3;
		Text freeTxt = roomy ? Text.translatableWithFallback("moment.editor.freecam", "Free Cam") : Text.literal("Free");
		int freeW = btnFitW(freeTxt, pad, 30);
		Text povTxt = spectateButtonLabel(roomy, medium);
		int povW = btnFitW(povTxt, pad, 30);
		Text findTxt = roomy ? Text.translatableWithFallback("moment.editor.find_player", "Find Player")
				: (medium ? Text.literal("Player") : Text.empty());
		int findW = mode == CameraMode.FREECAM ? (roomy || medium ? btnFitW(findTxt, pad, 40) : 20) : 0;

		int availMid = Math.max(0, rightStart - leftEnd - 6);
		int clusterW = freeW + camGap + povW + (findW > 0 ? camGap + findW : 0);
		boolean showFind = findW > 0 && clusterW <= availMid;
		if (!showFind && findW > 0) {
			clusterW = freeW + camGap + povW;
		}
		int cx = Math.max(leftEnd + 3, (leftEnd + rightStart - clusterW) / 2);
		if (cx + clusterW > rightStart - 3) {
			cx = Math.max(leftEnd + 2, rightStart - 3 - clusterW);
		}

		freeCamTopBtn = addChrome(new StudioButton(cx, y, freeW, h,
				freeTxt, StudioButton.Style.GHOST, () -> selectCameraMode(CameraMode.FREECAM))
				.withPill(true)
				.withActive(isFreecam)
				.withTooltipText("Detached Free Camera (drag viewport to look)"));
		cx += freeW + camGap;

		spectateTopBtn = addChrome(new StudioButton(cx, y, povW, h,
				povTxt, StudioButton.Style.GHOST, this::handleSpectateButton)
				.withPill(true)
				.withActive(isSpectating)
				.withTooltipText("Switch Free Cam <-> Player POV (V). Click again while spectating for 1P / 3P"));
		cx += povW + camGap;

		if (showFind) {
			findPlayerTopBtn = addChrome(new StudioButton(cx, y, findW, h,
					findTxt, StudioButton.Style.SUBTLE, () -> ReplayCameraController.focusOnPlayer(this.client))
					.withIcon(roomy || medium ? null : "target")
					.withTooltipText("Snap Free Cam right behind the recorded player"));
		} else {
			findPlayerTopBtn = null;
		}
	}

	private Text spectateButtonLabel(boolean roomy, boolean medium) {
		if (ReplayCameraController.isFirstPersonPov()) {
			return Text.literal(roomy ? "Spectate: 1P" : (medium ? "POV: 1P" : "1P"));
		}
		if (ReplayCameraController.isSpectatingPlayer()) {
			return Text.literal(roomy ? "Spectate: 3P" : (medium ? "POV: 3P" : "3P"));
		}
		return roomy ? Text.translatableWithFallback("moment.editor.spectate_pov", "Spectate POV")
				: Text.literal(medium ? "Spectate" : "POV");
	}

	private void handleSpectateButton() {
		if (!ReplayCameraController.isSpectatingPlayer()) {
			ReplayCameraController.toggleSpectatePov(this.client);
		} else {
			CameraMode next = ReplayCameraController.isFirstPersonPov()
					? CameraMode.SPECTATOR_FOLLOW
					: CameraMode.FIRST_PERSON;
			ReplayCameraController.setMode(this.client, next);
		}
		this.clearAndInit();
	}

	private void initInspectorTabs() {
		int ix = this.width - INSPECTOR_W + INSPECTOR_PAD;
		int iw = INSPECTOR_W - INSPECTOR_PAD * 2;
		int tabY = TOP_BAR_H + 5;
		int gap = Theme.S2;
		int tw = (iw - gap) / 2;
		visTabBtn = addTabHeaderBtn(ix, tabY, tw, Theme.CONTROL_H, InspectorTab.VISUALS);
		camTabBtn = addTabHeaderBtn(ix + tw + gap, tabY, iw - tw - gap, Theme.CONTROL_H, InspectorTab.CAMERA);
	}

	private StudioButton addTabHeaderBtn(int x, int y, int w, int h, InspectorTab tab) {
		StudioButton btn = new StudioButton(x, y, w, h,
				Text.translatableWithFallback(tab.key, tab.fallback),
				StudioButton.Style.GHOST, () -> {
					if (activeTab != tab) {
						activeTab = tab;
						inspectorScroll.snap(0f);
						this.clearAndInit();
					}
				}).withActive(activeTab == tab);
		return addChrome(btn);
	}

	private void initInspectorBody() {
		int x = this.width - INSPECTOR_W + INSPECTOR_PAD;
		int w = INSPECTOR_W - INSPECTOR_PAD * 2;
		int baseStart = TOP_BAR_H + TAB_HEADER_H + Theme.S3;
		int y = baseStart;
		int rowH = Theme.CONTROL_H;
		int rowStep = rowH + Theme.S2;
		int sliderH = Theme.ROW_H;
		int sliderStep = sliderH + Theme.S2;

		ReplayProject project = ReplayManager.activeProject();
		switch (activeTab) {
			case VISUALS -> {
				addSection("Overlays", y, "1P overlays apply in 1st-person POV");
				y += 26;
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Hotbar & Crosshair"),
						EnvironmentOverride.showHud(), on -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								pushUndoSnapshot();
								proj.setShowHud(on);
								proj.save();
							}
							EnvironmentOverride.setShowHud(on);
						}).withTooltipText("Hotbar, hearts & crosshair (applies while spectating 1st-person POV)"), y, rowH);
				y += rowStep;
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Chat"),
						EnvironmentOverride.showChat(), on -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								pushUndoSnapshot();
								proj.setShowChat(on);
								proj.save();
							}
							EnvironmentOverride.setShowChat(on);
						}).withTooltipText("Recorded chat messages (applies while spectating 1st-person POV)"), y, rowH);
				y += rowStep;
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Boss Bar"),
						EnvironmentOverride.showBossBar(), on -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								pushUndoSnapshot();
								proj.setShowBossBar(on);
								proj.save();
							}
							EnvironmentOverride.setShowBossBar(on);
						}).withTooltipText("Boss health bars (applies while spectating 1st-person POV)"), y, rowH);
				y += rowStep;
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Scoreboard"),
						EnvironmentOverride.showScoreboard(), on -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								pushUndoSnapshot();
								proj.setShowScoreboard(on);
								proj.save();
							}
							EnvironmentOverride.setShowScoreboard(on);
						}).withTooltipText("Sidebar scoreboard (applies while spectating 1st-person POV)"), y, rowH);
				y += rowStep;
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Inventory & GUIs"),
						hudGuisEnabled(), on -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								pushUndoSnapshot();
								proj.setIncludeHudAndGuis(on);
								proj.save();
							}
						}).withTooltipText("Recorded chests, inventories & cursor (applies in 1st-person POV)"), y, rowH);
				y += rowStep;
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Rule of Thirds"),
						EnvironmentOverride.ruleOfThirds(), on -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								proj.setRuleOfThirds(on);
								proj.save();
							}
							EnvironmentOverride.setRuleOfThirds(on);
						}).withTooltipText("3x3 viewport framing guide (never exported)"), y, rowH);
				y += rowStep + Theme.S3;

				addSection("World", y, null);
				y += 16;
				particlesBtn = new StudioButton(x, y, w, rowH, particlesLabel(), StudioButton.Style.SUBTLE, this::cycleParticles);
				addInspectorRow(particlesBtn, y, rowH);
				y += rowStep;
				cloudsBtn = new StudioButton(x, y, w, rowH, cloudsLabel(), StudioButton.Style.SUBTLE, this::cycleClouds);
				addInspectorRow(cloudsBtn, y, rowH);
				y += rowStep;
				RenderProfile activeProf = ensureActiveProfile();
				boolean smoothAo = activeProf.smoothLighting != null
						? activeProf.smoothLighting
						: (this.client != null && this.client.options != null && this.client.options.getAo().getValue());
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Smooth Lighting"), smoothAo, on -> {
					RenderProfile p = ensureActiveProfile();
					p.smoothLighting = on;
					RenderProfiles.save(ReplayManager.activeProfileKey(), p);
					ReplayManager.refreshKeyframes(this.client);
				}), y, rowH);
				y += rowStep;
				boolean entShad = activeProf.entityShadows != null
						? activeProf.entityShadows
						: (this.client != null && this.client.options != null && this.client.options.getEntityShadows().getValue());
				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Entity Shadows"), entShad, on -> {
					RenderProfile p = ensureActiveProfile();
					p.entityShadows = on;
					RenderProfiles.save(ReplayManager.activeProfileKey(), p);
					ReplayManager.refreshKeyframes(this.client);
				}), y, rowH);
				y += rowStep;
				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("Shaders & Packs..."),
						StudioButton.Style.DEFAULT, this::openVisuals)
						.withTooltipText("Configure shader packs, resource packs & render distance"), y, rowH);
				y += rowStep + Theme.S3;

				addSection("Environment (Vanilla)", y, null);
				y += 16;
				weatherBtnX = x;
				weatherBtnY = y;
				weatherBtnW = w;
				weatherDropBtn = new StudioButton(x, y, w, rowH, weatherLabel(EnvironmentOverride.weather()),
						StudioButton.Style.SUBTLE, () -> weatherPopupOpen = !weatherPopupOpen)
						.withIcon("chevron_down")
						.withTooltipText("Override replay weather condition");
				addInspectorRow(weatherDropBtn, y, rowH);
				y += rowStep;

				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Override Time"),
						timeOverrideEnabled, on -> {
							timeOverrideEnabled = on;
							RenderProfile p = ensureActiveProfile();
							p.timeOfDay = on ? timeOverrideValue : null;
							RenderProfiles.save(ReplayManager.activeProfileKey(), p);
							ReplayManager.refreshKeyframes(this.client);
							if (timeSlider != null) timeSlider.active = on;
						}), y, rowH);
				y += rowStep;
				timeSlider = new StudioSlider(x, y, w, sliderH, "Time", 0.0, 24000.0, timeOverrideValue,
						v -> formatMinecraftTime(Math.round(v)), v -> {
							timeOverrideValue = Math.round(v);
							if (timeOverrideEnabled) {
								RenderProfile p = ensureActiveProfile();
								p.timeOfDay = timeOverrideValue;
								RenderProfiles.save(ReplayManager.activeProfileKey(), p);
								ReplayManager.refreshKeyframes(this.client);
							}
						}).withDefaultValue(6000.0).withStep(250.0);
				timeSlider.active = timeOverrideEnabled;
				addInspectorRow(timeSlider, y, sliderH);
				y += sliderStep;

				int tw3 = (w - Theme.S2 * 2) / 3;
				addInspectorRow(new StudioButton(x, y, tw3, rowH, Text.literal("Day"), StudioButton.Style.SUBTLE,
						() -> applyVanillaTime(6000L)), y, rowH);
				addInspectorRow(new StudioButton(x + tw3 + Theme.S2, y, tw3, rowH, Text.literal("Sunset"),
						StudioButton.Style.SUBTLE, () -> applyVanillaTime(12500L)), y, rowH);
				addInspectorRow(new StudioButton(x + (tw3 + Theme.S2) * 2, y, w - (tw3 + Theme.S2) * 2, rowH,
						Text.literal("Night"), StudioButton.Style.SUBTLE, () -> applyVanillaTime(18000L)), y, rowH);
				y += rowStep;

				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Override Brightness"),
						gammaOverrideEnabled, on -> {
							gammaOverrideEnabled = on;
							RenderProfile p = ensureActiveProfile();
							p.gamma = on ? gammaOverrideValue : null;
							RenderProfiles.save(ReplayManager.activeProfileKey(), p);
							ReplayManager.refreshKeyframes(this.client);
							if (gammaSlider != null) gammaSlider.active = on;
						}), y, rowH);
				y += rowStep;
				gammaSlider = new StudioSlider(x, y, w, sliderH, "Brightness", 0.0, 100.0, gammaOverrideValue * 100.0,
						v -> Math.round(v) + "%", v -> {
							gammaOverrideValue = Math.max(0.0, Math.min(1.0, v / 100.0));
							if (gammaOverrideEnabled) {
								RenderProfile p = ensureActiveProfile();
								p.gamma = gammaOverrideValue;
								RenderProfiles.save(ReplayManager.activeProfileKey(), p);
								ReplayManager.refreshKeyframes(this.client);
							}
						}).withDefaultValue(50.0).withStep(5.0);
				gammaSlider.active = gammaOverrideEnabled;
				addInspectorRow(gammaSlider, y, sliderH);
				y += sliderStep;

				addInspectorRow(new StudioCheckbox(x, y, w, rowH, Text.literal("Override FOV"),
						fovOverrideEnabled, on -> {
							fovOverrideEnabled = on;
							RenderProfile p = ensureActiveProfile();
							p.fov = on ? Math.round(fovOverrideValue) : null;
							RenderProfiles.save(ReplayManager.activeProfileKey(), p);
							ReplayManager.refreshKeyframes(this.client);
							if (fovSlider != null) fovSlider.active = on;
						}), y, rowH);
				y += rowStep;
				fovSlider = new StudioSlider(x, y, w, sliderH, "FOV", 30.0, 120.0, fovOverrideValue,
						v -> Math.round(v) + "\u00B0", v -> {
							fovOverrideValue = (float) v;
							if (fovOverrideEnabled) {
								RenderProfile p = ensureActiveProfile();
								p.fov = Math.round((float) v);
								RenderProfiles.save(ReplayManager.activeProfileKey(), p);
								ReplayManager.refreshKeyframes(this.client);
							}
						}).withDefaultValue(70.0).withStep(1.0);
				fovSlider.active = fovOverrideEnabled;
				addInspectorRow(fovSlider, y, sliderH);
				y += sliderStep;

				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("+ Keyframe Env at Playhead"),
						StudioButton.Style.DEFAULT, this::addEnvKeyframe)
						.withTooltipText("Save current Time, Weather, Brightness & FOV on the Env track"), y, rowH);
				y += rowStep + Theme.S3;

				addSection("Audio", y, null);
				y += 16;
				float initGameVol = project == null ? 1.0f : project.gameAudioVolume();
				addInspectorRow(new StudioSlider(x, y, w, sliderH, "Game Audio", 0.0, 200.0, initGameVol * 100.0,
						v -> Math.round(v) + "%", v -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								proj.setGameAudioVolume((float) (v / 100.0));
								proj.save();
							}
						}).withDefaultValue(100.0).withStep(5.0)
						.withTooltipText("Minecraft gameplay audio volume in export"), y, sliderH);
				y += sliderStep;

				ReplayProject.AudioTrack track = project == null ? null : project.audioTrack();
				musicPathField = new TextFieldWidget(this.textRenderer, x + 5, y + 6, w - 10, 12, Text.literal("Music Path"));
				musicPathField.setDrawsBackground(false);
				musicPathField.setTextShadow(false);
				musicPathField.setEditableColor(Theme.p().text());
				musicPathField.setMaxLength(512);
				musicPathField.setPlaceholder(Text.literal("Paste .mp3 / .wav / .ogg..."));
				musicPathField.setText(track == null ? "" : track.filePath());
				musicFieldBoxX = x;
				musicFieldBoxY = y;
				musicFieldBoxW = w;
				musicFieldBoxH = rowH;
				addInspectorRow(musicPathField, y + 6, rowH);
				y += rowStep;

				float initMusicVol = track == null ? 1.0f : track.volume();
				addInspectorRow(new StudioSlider(x, y, w, sliderH, "Music Volume", 0.0, 200.0, initMusicVol * 100.0,
						v -> Math.round(v) + "%", v -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj == null || musicPathField == null) return;
							String path = musicPathField.getText().trim();
							if (!path.isEmpty()) {
								long off = proj.audioTrack() == null ? 0L : proj.audioTrack().offsetMs();
								proj.setAudioTrack(new ReplayProject.AudioTrack(path, (float) (v / 100.0), off));
								proj.save();
							}
						}).withDefaultValue(100.0).withStep(5.0), y, sliderH);
				y += sliderStep;

				long initOff = track == null ? 0L : Math.round(track.offsetMs() / 1000.0);
				addInspectorRow(new StudioSlider(x, y, w, sliderH, "Music Offset", 0.0, 60.0, initOff,
						v -> Math.round(v) + "s", v -> {
							ReplayProject proj = ReplayManager.activeProject();
							if (proj == null || musicPathField == null) return;
							String path = musicPathField.getText().trim();
							if (!path.isEmpty()) {
								float vol = proj.audioTrack() == null ? 1.0f : proj.audioTrack().volume();
								proj.setAudioTrack(new ReplayProject.AudioTrack(path, vol, Math.round(v * 1000.0)));
								proj.save();
							}
						}).withDefaultValue(0.0).withStep(1.0), y, sliderH);
				y += sliderStep;

				int half = (w - Theme.S2) / 2;
				addInspectorRow(new StudioButton(x, y, half, rowH, Text.literal("Apply"),
						StudioButton.Style.DEFAULT, () -> {
							pushUndoSnapshot();
							applyMusicTrack();
						}).withIcon("music"), y, rowH);
				addInspectorRow(new StudioButton(x + half + Theme.S2, y, w - half - Theme.S2, rowH, Text.literal("Clear"),
						StudioButton.Style.DANGER, () -> {
							pushUndoSnapshot();
							if (musicPathField != null) musicPathField.setText("");
							ReplayProject proj = ReplayManager.activeProject();
							if (proj != null) {
								proj.setAudioTrack(null);
								proj.save();
							}
						}), y, rowH);
				y += rowStep;

				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("Open moment/music"),
						StudioButton.Style.GHOST, this::openMusicFolder), y, rowH);
				y += rowStep;

				List<Path> tracks = scanMusicFolder();
				for (int i = 0; i < Math.min(3, tracks.size()); i++) {
					Path trackFile = tracks.get(i);
					addInspectorRow(new StudioButton(x, y, w, rowH,
							Text.literal(trackFile.getFileName().toString()), StudioButton.Style.SUBTLE, () -> {
								pushUndoSnapshot();
								if (musicPathField != null) musicPathField.setText(trackFile.toAbsolutePath().toString());
								applyMusicTrack();
							}), y, rowH);
					y += rowStep;
				}
			}
			case CAMERA -> {
				addSection("Perspective", y, null);
				y += 16;
				int bw = (w - Theme.S2 * 2) / 3;
				CameraMode cur = ReplayCameraController.mode();
				camTabFreeBtn = new StudioButton(x, y, bw, rowH, Text.literal("Free"),
						StudioButton.Style.DEFAULT, () -> selectCameraMode(CameraMode.FREECAM))
						.withActive(cur == CameraMode.FREECAM);
				camTab1stBtn = new StudioButton(x + bw + Theme.S2, y, bw, rowH, Text.literal("1P"),
						StudioButton.Style.DEFAULT, () -> selectCameraMode(CameraMode.FIRST_PERSON))
						.withActive(cur == CameraMode.FIRST_PERSON);
				camTab3rdBtn = new StudioButton(x + (bw + Theme.S2) * 2, y, w - (bw + Theme.S2) * 2, rowH,
						Text.literal("3P"), StudioButton.Style.DEFAULT,
						() -> selectCameraMode(CameraMode.SPECTATOR_FOLLOW))
						.withActive(cur == CameraMode.SPECTATOR_FOLLOW);
				addInspectorRow(camTabFreeBtn, y, rowH);
				addInspectorRow(camTab1stBtn, y, rowH);
				addInspectorRow(camTab3rdBtn, y, rowH);
				y += rowStep;

				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("Find Player"),
						StudioButton.Style.SUBTLE, () -> {
							ReplayCameraController.setMode(this.client, CameraMode.FREECAM);
							ReplayCameraController.focusOnPlayer(this.client);
							this.clearAndInit();
						}).withIcon("target").withTooltipText("Snap Free Cam right behind recorded player"), y, rowH);
				y += rowStep;

				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("Fly Mode (Hide UI)"),
						StudioButton.Style.PRIMARY, this::enterFlyMode)
						.withTooltipText("Close Studio & fly freely with movement keys; press M to return"), y, rowH);
				y += rowStep + Theme.S3;

				addSection("Fly Cam", y, null);
				y += 16;
				addInspectorRow(new StudioSlider(x, y, w, sliderH, "Speed", 1.0, 60.0, ReplayCameraController.flySpeed(),
						v -> String.format(Locale.ROOT, "%.1f b/s", v),
						ReplayCameraController::setFlySpeed).withDefaultValue(10.9).withStep(0.5), y, sliderH);
				y += sliderStep;

				rollSlider = new StudioSlider(x, y, w - 34, sliderH, "Roll", -45.0, 45.0, ReplayCameraController.roll(),
						v -> String.format(Locale.ROOT, "%+.0f\u00B0", v), v -> {
							if (!ReplayCameraController.isFreecam()) {
								selectCameraMode(CameraMode.FREECAM);
							}
							ReplayCameraController.setRoll((float) v);
						}).withDefaultValue(0.0).withStep(1.0);
				addInspectorRow(rollSlider, y, sliderH);
				addInspectorRow(new StudioButton(x + w - 30, y + 2, 30, rowH, Text.literal("0\u00B0"),
						StudioButton.Style.SUBTLE, () -> {
							ReplayCameraController.setRoll(0.0f);
							if (rollSlider != null) rollSlider.setValueSilent(0.0);
						}).withTooltipText("Reset roll to level (0 degrees)"), y + 2, rowH);
				y += sliderStep;

				addInspectorRow(new StudioSlider(x, y, w, sliderH, "Cam Shake", 0.0, 100.0, fxShake * 100.0,
						v -> Math.round(v) + "%", v -> {
							fxShake = (float) (v / 100.0);
							pushEffectsLive();
						}).withDefaultValue(0.0).withStep(2.0), y, sliderH);
				y += sliderStep + Theme.S3;

				addSection("Clip & Cuts", y, null);
				y += 16;
				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("Split at Playhead (Ctrl+B)"),
						StudioButton.Style.DEFAULT, this::splitAtPlayhead).withIcon("split"), y, rowH);
				y += rowStep;
				tabSpeedBtn = new StudioButton(x, y, w, rowH, Text.literal("Segment Speed: " + selectedSpeedText()),
						StudioButton.Style.SUBTLE, this::cycleSelectedSegmentSpeed);
				addInspectorRow(tabSpeedBtn, y, rowH);
				y += rowStep;
				tabUndoBtn = new StudioButton(x, y, w, rowH,
						Text.literal("Undo (Ctrl+Z)" + (undoStack.isEmpty() ? "" : " [" + undoStack.size() + "]")),
						StudioButton.Style.SUBTLE, this::undoEdit).withIcon("undo");
				tabUndoBtn.active = !undoStack.isEmpty();
				addInspectorRow(tabUndoBtn, y, rowH);
				y += rowStep;
				addInspectorRow(new StudioButton(x, y, w, rowH, Text.literal("Reset Cuts"),
						StudioButton.Style.DANGER, this::resetAllCuts), y, rowH);
				y += rowStep;
			}
		}

		inspectorContentHeight = Math.max(0, y - baseStart);
		applyInspectorScrollOffset();
	}

	private void initTimelineBar(ReplayPlayback playback) {
		int dockTop = this.height - DOCK_H;
		int rowY = dockTop + 4;
		int bh = 18;
		boolean roomy = this.width >= 600;
		boolean compact = this.width < 500;

		int lx = TIMELINE_PAD_X;
		addChrome(new StudioButton(lx, rowY, 18, bh, Text.empty(), StudioButton.Style.GHOST, this::jumpToTrimIn)
				.withIcon("prev").withTooltipText("Jump to Trim In"));
		lx += 20;
		addChrome(new StudioButton(lx, rowY, 18, bh, Text.empty(), StudioButton.Style.GHOST, () -> nudge(-5000L))
				.withIcon("step_back").withTooltipText("Back 5s (Left: -1s, Shift+Left: -0.1s)"));
		lx += 20;
		playPauseBtn = addChrome(new StudioButton(lx, rowY, 22, bh, Text.empty(), StudioButton.Style.PRIMARY, () -> {
			playback.togglePaused();
			updatePlayPauseIcon();
		}).withIcon(playback.isPaused() ? "play" : "pause")
				.withTooltipText("Play / Pause (Space)"));
		lx += 24;
		addChrome(new StudioButton(lx, rowY, 18, bh, Text.empty(), StudioButton.Style.GHOST, () -> nudge(5000L))
				.withIcon("step_fwd").withTooltipText("Forward 5s (Right: +1s, Shift+Right: +0.1s)"));
		lx += 20;
		addChrome(new StudioButton(lx, rowY, 18, bh, Text.empty(), StudioButton.Style.GHOST, this::jumpToTrimOut)
				.withIcon("next").withTooltipText("Jump to Trim Out"));
		lx += 24;

		// Reserve space for crisp tabular monospace timecode
		timeReadoutX = lx;
		timeReadoutW = this.textRenderer.getWidth("00:00.0 / 00:00.0") + 6;
		lx += timeReadoutW + 4;

		// Right cluster: In | Out | +Cam | Del (14px fits StudioButton padX*2+2 cleanly)
		int tlPad = 14;
		int rx = this.width - TIMELINE_PAD_X;
		Text delTxt = Text.literal("Del");
		int delW = btnFitW(delTxt, tlPad, 26);
		rx -= delW;
		addChrome(new StudioButton(rx, rowY, delW, bh, delTxt,
				StudioButton.Style.DANGER, this::deleteSelectedItem)
				.withTooltipText("Remove selected clip or keyframe (Del)"));

		Text addEnvTxt = Text.literal(compact ? "+Env" : "+ Env");
		int addEnvW = btnFitW(addEnvTxt, tlPad, 30);
		rx -= addEnvW + 3;
		addChrome(new StudioButton(rx, rowY, addEnvW, bh, addEnvTxt,
				StudioButton.Style.SUBTLE, this::addEnvKeyframe)
				.withTooltipText("Keyframe Time, Weather, Brightness & FOV at playhead"));

		Text addClipTxt = Text.literal(compact ? "+Clip" : "+ Clip");
		int addClipW = btnFitW(addClipTxt, tlPad, 34);
		rx -= addClipW + 3;
		addChrome(new StudioButton(rx, rowY, addClipW, bh, addClipTxt,
				StudioButton.Style.DEFAULT, this::openAddClipPicker)
				.withTooltipText("Load another recording into this project"));

		Text splitTxt = Text.literal("Split");
		int splitW = btnFitW(splitTxt, tlPad, 30);
		rx -= splitW + 3;
		addChrome(new StudioButton(rx, rowY, splitW, bh, splitTxt,
				StudioButton.Style.DEFAULT, this::splitAtPlayhead)
				.withIcon(roomy ? "split" : null)
				.withTooltipText("Cut clip at playhead (B / Ctrl+B). Drag clip edges to trim or body to move."));

		if (roomy) {
			rx -= 20 + 4;
			addChrome(new StudioButton(rx, rowY, 18, bh, Text.empty(), StudioButton.Style.GHOST, () -> adjustZoom(1.5))
					.withIcon("plus").withTooltipText("Zoom in timeline (Ctrl+Scroll)"));
			rx -= 18 + 2;
			addChrome(new StudioButton(rx, rowY, 18, bh, Text.empty(), StudioButton.Style.GHOST, () -> adjustZoom(1.0 / 1.5))
					.withIcon("minus").withTooltipText("Zoom out timeline (Ctrl+Scroll)"));
		}

		// Speed + Undo placed after timecode if room permits
		int speedW = roomy ? 54 : 38;
		if (lx + speedW + 4 <= rx) {
			speedBadgeBtn = addChrome(new StudioButton(lx, rowY, speedW, bh,
					Text.literal((roomy ? "Speed " : "") + selectedSpeedText()),
					StudioButton.Style.SUBTLE, this::cycleSelectedSegmentSpeed)
					.withTooltipText("Cycle segment playback speed (0.25x - 4x)"));
			lx += speedW + 4;
		} else {
			speedBadgeBtn = null;
		}
		int undoW = roomy ? 42 : 20;
		if (lx + undoW + 4 <= rx) {
			undoBtn = addChrome(new StudioButton(lx, rowY, undoW, bh,
					roomy ? Text.translatableWithFallback("moment.editor.undo", "Undo") : Text.empty(),
					StudioButton.Style.SUBTLE, this::undoEdit)
					.withIcon(roomy ? null : "undo")
					.withTooltipText("Undo last edit (Ctrl+Z)"));
			undoBtn.active = !undoStack.isEmpty();
		} else {
			undoBtn = null;
		}
	}

	private void addSection(String title, int baseY, String subtitle) {
		inspectorSections.add(new InspectorSection(title, baseY, subtitle));
	}

	private void addInspectorRow(ClickableWidget widget, int baseY, int height) {
		inspectorEntries.add(new InspectorEntry(widget, baseY, height));
		addDrawableChild(widget);
	}

	private <T extends ClickableWidget> T addChrome(T w) {
		chromeWidgets.add(w);
		return addDrawableChild(w);
	}

	private void applyInspectorScrollOffset() {
		int dockTop = this.height - DOCK_H;
		int bodyTop = TOP_BAR_H + TAB_HEADER_H + 1;
		int bodyH = Math.max(1, dockTop - bodyTop);
		int maxScroll = Math.max(0, inspectorContentHeight - bodyH + Theme.S3);
		float target = Math.max(0f, Math.min(maxScroll, inspectorScroll.target()));
		inspectorScroll.setTarget(target);
		int offset = Math.round(Math.max(0f, Math.min(maxScroll, inspectorScroll.get())));
		boolean show = !cleanPreview && inspectorOpen;
		for (InspectorEntry entry : inspectorEntries) {
			entry.widget().setY(entry.baseY() - offset);
			boolean inBody = entry.widget().getY() + entry.height() > bodyTop && entry.widget().getY() < dockTop;
			entry.widget().visible = show && inBody;
			if (entry.widget() == fovSlider) {
				entry.widget().active = show && fovOverrideEnabled;
			} else if (entry.widget() == timeSlider) {
				entry.widget().active = show && timeOverrideEnabled;
			} else if (entry.widget() == gammaSlider) {
				entry.widget().active = show && gammaOverrideEnabled;
			} else if (entry.widget() == tabUndoBtn) {
				entry.widget().active = show && !undoStack.isEmpty();
			} else {
				entry.widget().active = show;
			}
		}
	}

	private void refreshChromeVisibility() {
		boolean show = !cleanPreview;
		for (ClickableWidget w : chromeWidgets) {
			w.visible = show;
			if (w == undoBtn) {
				w.active = show && !undoStack.isEmpty();
			} else {
				w.active = show;
			}
		}
		if (inspectorToggleBtn != null) {
			inspectorToggleBtn.setActiveState(inspectorOpen);
		}
		applyInspectorScrollOffset();
		refreshCameraStates();
		updatePlayPauseIcon();
	}

	private void updatePlayPauseIcon() {
		ReplayPlayback pb = ReplayManager.active();
		if (playPauseBtn != null && pb != null) {
			playPauseBtn.withIcon(pb.isPaused() ? "play" : "pause");
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			close();
			return;
		}
		Palette p = Theme.p();
		updatePlayPauseIcon();

		int dockTop = this.height - DOCK_H;
		int vpRight = (cleanPreview || !inspectorOpen) ? this.width : this.width - INSPECTOR_W;

		// Live 1st-person POV preview of recorded Inventory, Creative, Chest/Container, and Chat screens
		int embedY = cleanPreview ? 0 : TOP_BAR_H;
		int embedH = (cleanPreview ? this.height : dockTop) - embedY;
		ReplayGuiController.renderEmbeddedInEditor(context, this.client, 0, embedY, vpRight, embedH, deltaTicks);

		// Subtle Rule of Thirds guide over center 3D viewport (never exported)
		if (EnvironmentOverride.ruleOfThirds()) {
			int vy = cleanPreview ? 0 : TOP_BAR_H;
			int vh = (cleanPreview ? this.height : dockTop) - vy;
			if (vpRight > 40 && vh > 40) {
				int lineCol = 0x33FFFFFF;
				context.fill(vpRight / 3, vy, vpRight / 3 + 1, vy + vh, lineCol);
				context.fill((vpRight * 2) / 3, vy, (vpRight * 2) / 3 + 1, vy + vh, lineCol);
				context.fill(0, vy + vh / 3, vpRight, vy + vh / 3 + 1, lineCol);
				context.fill(0, vy + (vh * 2) / 3, vpRight, vy + (vh * 2) / 3 + 1, lineCol);
			}
		}

		if (cleanPreview) {
			String badge = "Hide UI Active  \u00B7  Press F1 or Esc to restore Studio";
			int bw = this.textRenderer.getWidth(badge) + 18;
			int bx = (this.width - bw) / 2;
			StudioDraw.drawControl(context, bx, 8, bw, 18, p.backdrop(), p.border());
			StudioDraw.drawCenteredText(context, this.textRenderer, badge, this.width / 2, 13, p.textDim());
			return;
		}

		if (inspectorOpen) {
			applyInspectorScrollOffset();
		}

		// Subtle 1px focus frame around uncluttered 3D viewport
		int vpBorder = dragTarget == DragTarget.VIEWPORT_LOOK
				? p.borderStrong()
				: Colors.withAlpha(p.border(), 0.65f);
		StudioDraw.drawPanel(context, 0, TOP_BAR_H, vpRight, dockTop - TOP_BAR_H, 0, vpBorder);

		context.fill(0, 0, this.width, TOP_BAR_H, p.dock());
		StudioDraw.drawHairlineH(context, 0, TOP_BAR_H - 1, this.width, p.border());

		// Right Inspector Dock (184px)
		if (inspectorOpen) {
			int ix = this.width - INSPECTOR_W;
			context.fill(ix, TOP_BAR_H, this.width, dockTop, p.surface1());
			StudioDraw.drawHairlineV(context, ix, TOP_BAR_H, dockTop - TOP_BAR_H, p.border());
			StudioDraw.drawHairlineH(context, ix + 1, TOP_BAR_H + TAB_HEADER_H, INSPECTOR_W - 1, p.border());
			// Crisp 2px active tab underline
			StudioButton activeTabBtn = activeTab == InspectorTab.VISUALS ? visTabBtn : camTabBtn;
			if (activeTabBtn != null) {
				context.fill(activeTabBtn.getX() + 4, TOP_BAR_H + TAB_HEADER_H - 1,
						activeTabBtn.getX() + activeTabBtn.getWidth() - 4, TOP_BAR_H + TAB_HEADER_H + 1, p.accent());
			}
		}

		// Bottom Timeline Dock (96px)
		ReplayProject project = ReplayManager.activeProject();
		renderTimelineDock(context, playback, project, dockTop);

		// Render non-inspector chrome widgets
		for (ClickableWidget w : chromeWidgets) {
			if (w.visible) {
				w.render(context, mouseX, mouseY, deltaTicks);
			}
		}

		// Render clipped scrollable Inspector body
		if (inspectorOpen) {
			int ix = this.width - INSPECTOR_W;
			int bodyTop = TOP_BAR_H + TAB_HEADER_H + 1;
			context.enableScissor(ix + 1, bodyTop, this.width, dockTop);
			int offset = Math.round(inspectorScroll.get());
			int secX = ix + INSPECTOR_PAD;
			int secW = INSPECTOR_W - INSPECTOR_PAD * 2;
			for (InspectorSection sec : inspectorSections) {
				int sy = sec.baseY() - offset;
				if (sy + 26 > bodyTop && sy < dockTop) {
					StudioDraw.drawSectionHeader(context, this.textRenderer, sec.title(), secX, sy, secW);
					if (sec.subtitle() != null && !sec.subtitle().isEmpty()) {
						String sub = TextFit.ellipsize(sec.subtitle(), secW, this.textRenderer::getWidth);
						StudioDraw.drawText(context, this.textRenderer, sub, secX, sy + 14, p.textMuted());
					}
				}
			}
			if (activeTab == InspectorTab.VISUALS && musicFieldBoxW > 0) {
				int fy = musicFieldBoxY - offset;
				if (fy + musicFieldBoxH > bodyTop && fy < dockTop) {
					int borderCol = musicPathField != null && musicPathField.isFocused() ? p.accent() : p.border();
					StudioDraw.drawControl(context, musicFieldBoxX, fy, musicFieldBoxW, musicFieldBoxH,
							p.surface0(), borderCol);
				}
			}
			for (InspectorEntry entry : inspectorEntries) {
				if (entry.widget().visible) {
					entry.widget().render(context, mouseX, mouseY, deltaTicks);
				}
			}
			context.disableScissor();

			// Slim 3px scrollbar
			int bodyH = Math.max(1, dockTop - bodyTop);
			if (inspectorContentHeight > bodyH) {
				int maxScroll = Math.max(1, inspectorContentHeight - bodyH + Theme.S3);
				int thumbH = Math.max(16, Math.round(bodyH * (bodyH / (float) inspectorContentHeight)));
				int thumbY = bodyTop + Math.round((bodyH - thumbH) * (offset / (float) maxScroll));
				StudioDraw.drawRoundedRect(context, this.width - Theme.SCROLLBAR_W - 2, thumbY,
						Theme.SCROLLBAR_W, thumbH, 1, p.borderStrong());
			}
		}

		if (weatherPopupOpen && inspectorOpen && activeTab == InspectorTab.VISUALS) {
			renderWeatherDropdown(context, mouseX, mouseY);
		}
		if (addClipPickerOpen) {
			renderAddClipPickerModal(context, mouseX, mouseY, dockTop);
		}
		if (helpOpen) {
			renderHelpModal(context, dockTop);
		}

		if (project != null && project.isNamedProject() && !addClipPickerOpen && !helpOpen) {
			String pTag = "Project: " + project.displayName();
			int clips = Math.max(1, project.clipSegments.size());
			int recs = Math.max(1, project.distinctRecordingCount());
			if (recs > 1) {
				pTag += "  \u00B7  " + clips + " clips (" + recs + " recs)";
			} else if (clips > 1) {
				pTag += "  \u00B7  " + clips + " clips";
			}
			int maxW = Math.max(60, vpRight - 24);
			String fitted = TextFit.ellipsize(pTag, maxW - 12, this.textRenderer::getWidth);
			int pw = this.textRenderer.getWidth(fitted) + 12;
			StudioDraw.drawControl(context, 8, TOP_BAR_H + 6, pw, 16, Colors.withAlpha(p.dock(), 0.85f), p.border());
			StudioDraw.drawText(context, this.textRenderer, fitted, 14, TOP_BAR_H + 10, p.textDim());
		}

		// Hover Tooltips
		if (dragTarget == DragTarget.NONE && !weatherPopupOpen && !helpOpen && !addClipPickerOpen) {
			renderHoverTooltips(context, playback, mouseX, mouseY, dockTop);
		}
	}

	private record ClipLayout(
			int index,
			ReplayProject.ClipSegment segment,
			int track,
			int x1,
			int x2,
			int y,
			int h,
			long timelineStartMs,
			long timelineEndMs) {}

	private long activeTimelineDurationMs(ReplayPlayback playback, ReplayProject project) {
		if (project != null && project.hasMultipleRecordings()) {
			return Math.max(1000L, project.totalExportDurationMs(playback.clipEndMs()));
		}
		return Math.max(1L, playback.clipDurationMs());
	}

	private List<ClipLayout> computeClipLayouts(
			ReplayPlayback playback, ReplayProject project, long spanStart, long spanMs) {
		int tlLeft = timelineLeft();
		int tlRight = timelineRight();
		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		List<ReplayProject.ClipSegment> segments = project == null
				? List.of(new ReplayProject.ClipSegment(origin, clipEnd, 1.0))
				: project.exportSegments(clipEnd);
		boolean seqMode = project != null && project.hasMultipleRecordings();
		List<ClipLayout> layouts = new ArrayList<>(segments.size());
		long seqCursor = 0L;
		for (int i = 0; i < segments.size(); i++) {
			ReplayProject.ClipSegment seg = segments.get(i);
			long tStart;
			long tEnd;
			if (seqMode) {
				tStart = seqCursor;
				tEnd = seqCursor + seg.outputDurationMs();
				seqCursor = tEnd;
			} else {
				tStart = playback.clipRelativeMs(seg.startMs());
				tEnd = playback.clipRelativeMs(seg.endMs());
			}
			if (tEnd < spanStart || tStart > spanStart + spanMs) {
				continue;
			}
			int sx = timeToX(Math.max(spanStart, tStart), spanStart, spanMs);
			int ex = Math.min(tlRight, Math.max(sx + 6, timeToX(Math.min(spanStart + spanMs, tEnd), spanStart, spanMs)));
			int tr = seg.track() == 1 ? 1 : 0;
			int ly = tr == 1 ? v2Top() : v1Top();
			int lh = tr == 1 ? V2_H : V1_H;
			layouts.add(new ClipLayout(i, seg, tr, Math.max(tlLeft, sx), ex, ly, lh, tStart, tEnd));
		}
		return layouts;
	}

	private long activePlayheadRelMs(ReplayPlayback playback, ReplayProject project) {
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

	private void renderTimelineDock(
			DrawContext context, ReplayPlayback playback, ReplayProject project, int dockTop) {
		Palette p = Theme.p();
		context.fill(0, dockTop, this.width, this.height, p.dock());
		StudioDraw.drawHairlineH(context, 0, dockTop, this.width, p.border());

		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		long timelineDur = activeTimelineDurationMs(playback, project);
		long playheadRel = activePlayheadRelMs(playback, project);

		if (!playback.isPaused() && timelineZoom > 1.0 && dragTarget == DragTarget.NONE) {
			keepPlayheadInView(playheadRel, timelineDur);
		}

		String timeStr = clockPrecise(playheadRel) + " / " + clockPrecise(timelineDur);
		if (timeReadoutX + this.textRenderer.getWidth(timeStr) < this.width - 170) {
			StudioDraw.drawText(context, this.textRenderer, timeStr, timeReadoutX, dockTop + 9, p.text());
		}

		long spanMs = visibleSpanMs(timelineDur);
		long spanStart = clampViewStart(timelineDur, spanMs);

		int cardX = TIMELINE_PAD_X;
		int cardY = dockTop + 26;
		int cardW = Math.max(120, this.width - TIMELINE_PAD_X * 2);
		StudioDraw.drawCard(context, cardX, cardY, cardW, CARD_H, p.surface1(), p.border());

		int headerLeftX = trackHeaderLeft();
		int tlLeft = timelineLeft();
		int tlRight = timelineRight();
		int rulerTop = rulerTop();
		int v1Top = v1Top();
		int v2Top = v2Top();
		int envTop = envTop();
		int audTop = audioTop();
		int tlBottom = audTop + AUD_H;

		StudioDraw.drawHairlineV(context, tlLeft - 1, cardY + 2, CARD_H - 4, p.border());
		String zoomTxt = timelineZoom > 1.01 ? String.format(Locale.ROOT, "%.1fx", timelineZoom) : "Tracks";
		StudioDraw.drawText(context, this.textRenderer, zoomTxt, headerLeftX + 5, rulerTop + 3, p.textMuted());
		StudioDraw.drawText(context, this.textRenderer, "V1", headerLeftX + 5, v1Top + 6, p.accentHover());
		StudioDraw.drawText(context, this.textRenderer, "V2", headerLeftX + 5, v2Top + 4, 0xFF22D3EE);
		StudioDraw.drawText(context, this.textRenderer, "Env", headerLeftX + 5, envTop + 4, 0xFF34D399);
		StudioDraw.drawText(context, this.textRenderer, "Audio", headerLeftX + 5, audTop + 4, 0xFFA78BFA);

		drawRulerTicks(context, tlLeft, tlRight, rulerTop, spanStart, spanMs);
		int laneW = Math.max(0, tlRight - tlLeft);
		StudioDraw.drawHairlineH(context, tlLeft, rulerTop + RULER_H, laneW, p.border());
		context.fill(tlLeft, v1Top, tlRight, v1Top + V1_H, p.surface0());
		StudioDraw.drawHairlineH(context, tlLeft, v1Top + V1_H, laneW, p.border());
		context.fill(tlLeft, v2Top, tlRight, v2Top + V2_H, p.surface0());
		StudioDraw.drawHairlineH(context, tlLeft, v2Top + V2_H, laneW, p.border());
		context.fill(tlLeft, envTop, tlRight, envTop + ENV_H, p.surface0());
		StudioDraw.drawHairlineH(context, tlLeft, envTop + ENV_H, laneW, p.border());
		context.fill(tlLeft, audTop, tlRight, audTop + AUD_H, p.surface0());

		context.enableScissor(tlLeft, rulerTop, tlRight + 1, tlBottom + 1);

		boolean seqMode = project != null && project.hasMultipleRecordings();
		if (!seqMode) {
			long trimInRel = project == null ? 0L : playback.clipRelativeMs(Math.max(origin, project.trimInMs()));
			long trimOutRel = project == null ? timelineDur : playback.clipRelativeMs(Math.min(clipEnd, project.effectiveOutMs(clipEnd)));
			int inX = timeToX(trimInRel, spanStart, spanMs);
			int outX = timeToX(trimOutRel, spanStart, spanMs);
			if (trimInRel > spanStart && inX > tlLeft) {
				context.fill(tlLeft, v1Top, inX, tlBottom, 0x55090A0D);
			}
			if (trimOutRel < spanStart + spanMs && outX < tlRight) {
				context.fill(outX, v1Top, tlRight, tlBottom, 0x55090A0D);
			}
		}

		List<ClipLayout> layouts = computeClipLayouts(playback, project, spanStart, spanMs);
		for (ClipLayout cl : layouts) {
			boolean sel = (cl.index() == selectedSegment);
			int baseAccent = cl.track() == 1 ? 0xFF06B6D4 : p.accent();
			int segFill = Colors.withAlpha(baseAccent, sel ? 0.34f : 0.16f);
			int segRing = sel ? baseAccent : Colors.withAlpha(p.borderStrong(), 0.9f);
			int cw = Math.max(6, cl.x2() - cl.x1());
			StudioDraw.drawControl(context, cl.x1(), cl.y() + 1, cw, cl.h() - 2, segFill, segRing);

			if (cw >= 14) {
				int handleCol = sel ? p.text() : Colors.withAlpha(baseAccent, 0.85f);
				context.fill(cl.x1() + 1, cl.y() + 3, cl.x1() + 3, cl.y() + cl.h() - 3, handleCol);
				context.fill(cl.x2() - 3, cl.y() + 3, cl.x2() - 1, cl.y() + cl.h() - 3, handleCol);
			}

			if (cw > 34) {
				String baseName = !cl.segment().label().isBlank()
						? cl.segment().label()
						: (!cl.segment().recordingFile().isBlank() ? cl.segment().recordingFile() : "Clip " + (cl.index() + 1));
				String badge = cl.segment().speed() != 1.0 ? baseName + " (" + formatSpeed(cl.segment().speed()) + ")" : baseName;
				String fitted = TextFit.ellipsize(badge, cw - 12, this.textRenderer::getWidth);
				StudioDraw.drawText(context, this.textRenderer, fitted, cl.x1() + 6, cl.y() + (cl.h() - 8) / 2, p.text());
			}
		}

		if (!seqMode) {
			for (MomentFormat.Bookmark bm : ReplayManager.activeBookmarks()) {
				if (bm.tRelMs() < origin || bm.tRelMs() > clipEnd) continue;
				long bmRel = playback.clipRelativeMs(bm.tRelMs());
				if (bmRel < spanStart || bmRel > spanStart + spanMs) continue;
				int bx = timeToX(bmRel, spanStart, spanMs);
				context.fill(bx, v1Top + 1, bx + 1, v1Top + V1_H - 1, p.warning());
				context.fill(bx + 1, v1Top + 1, bx + 4, v1Top + 4, p.warning());
			}
		}

		RenderProfile profile = ReplayManager.activeProfile();
		if (profile != null) {
			List<RenderProfile.Keyframe> envKfs = profile.sortedKeyframes();
			for (int i = 0; i < envKfs.size(); i++) {
				long kfRel = playback.clipRelativeMs(envKfs.get(i).atMs);
				if (kfRel < spanStart || kfRel > spanStart + spanMs) continue;
				int ex = timeToX(kfRel, spanStart, spanMs);
				int col = (i == selectedEnvKf) ? p.warning() : 0xFF10B981;
				drawDiamond(context, ex, envTop + ENV_H / 2, 3, col);
			}
		}

		float gameVol = project == null ? 1.0f : project.gameAudioVolume();
		if (gameVol > 0.01f) {
			StudioDraw.drawControl(context, tlLeft + 1, audTop + 2, Math.max(4, tlRight - tlLeft - 2), AUD_H - 4,
					Colors.withAlpha(0xFF8B5CF6, 0.16f), Colors.withAlpha(0xFF8B5CF6, 0.45f));
		}
		ReplayProject.AudioTrack music = project == null ? null : project.audioTrack();
		if (music != null) {
			String mName = Path.of(music.filePath()).getFileName().toString();
			String mText = "Music: " + mName + " (" + Math.round(music.volume() * 100f) + "%, +" + (music.offsetMs() / 1000L) + "s)";
			StudioDraw.drawControl(context, tlLeft + 2, audTop + 2, Math.max(8, tlRight - tlLeft - 4), AUD_H - 4,
					Colors.withAlpha(0xFFA78BFA, 0.28f), 0xFFA78BFA);
			StudioDraw.drawText(context, this.textRenderer,
					TextFit.ellipsize(mText, Math.max(20, tlRight - tlLeft - 12), this.textRenderer::getWidth),
					tlLeft + 6, audTop + 4, p.text());
		} else if (gameVol > 0.01f) {
			StudioDraw.drawText(context, this.textRenderer,
					"Game Audio (" + Math.round(gameVol * 100f) + "%)", tlLeft + 6, audTop + 4, p.textMuted());
		} else {
			StudioDraw.drawText(context, this.textRenderer, "Audio Muted", tlLeft + 6, audTop + 4, p.textMuted());
		}

		if (playheadRel >= spanStart && playheadRel <= spanStart + spanMs) {
			int px = timeToX(playheadRel, spanStart, spanMs);
			for (int row = 0; row < 5; row++) {
				int half = 4 - row;
				context.fill(px - half, rulerTop + row, px + half + 1, rulerTop + row + 1, p.accentHover());
			}
			context.fill(px, rulerTop + 5, px + 1, tlBottom, p.accent());
		}

		context.disableScissor();
	}

	private void drawRulerTicks(DrawContext context, int left, int right, int top, long spanStartMs, long spanMs) {
		Palette p = Theme.p();
		int width = right - left;
		long majorMs = chooseTickStepMs(spanMs, width);
		long minorMs = Math.max(100L, majorMs / 5L);

		long firstMinor = (spanStartMs / minorMs) * minorMs;
		for (long t = firstMinor; t <= spanStartMs + spanMs; t += minorMs) {
			if (t < spanStartMs) continue;
			int x = timeToX(t, spanStartMs, spanMs);
			boolean isMajor = (t % majorMs) == 0L;
			int tickH = isMajor ? 5 : 3;
			int tickCol = isMajor ? p.textDim() : p.borderStrong();
			context.fill(x, top + RULER_H - tickH, x + 1, top + RULER_H, tickCol);
			if (isMajor && x + 28 < right) {
				StudioDraw.drawText(context, this.textRenderer, clock(t), x + 3, top + 2, p.textDim());
			}
		}
	}

	private static long chooseTickStepMs(long spanMs, int widthPx) {
		long[] candidates = {500L, 1000L, 2000L, 5000L, 10000L, 15000L, 30000L, 60000L, 120000L, 300000L};
		int maxLabels = Math.max(2, widthPx / 64);
		for (long step : candidates) {
			if (spanMs / step <= maxLabels) {
				return step;
			}
		}
		return 600000L;
	}

	private static void drawDiamond(DrawContext context, int cx, int cy, int r, int color) {
		for (int dy = -r; dy <= r; dy++) {
			int halfW = r - Math.abs(dy);
			context.fill(cx - halfW, cy + dy, cx + halfW + 1, cy + dy + 1, color);
		}
	}

	private void renderWeatherDropdown(DrawContext context, int mouseX, int mouseY) {
		Palette p = Theme.p();
		int rowH = 20;
		int pw = weatherBtnW;
		int ph = WEATHER_OPTIONS.length * rowH + Theme.S2 * 2;
		int offset = Math.round(inspectorScroll.get());
		int px = weatherBtnX;
		int py = weatherBtnY - offset + Theme.CONTROL_H + 2;
		if (py + ph > this.height - DOCK_H) {
			py = Math.max(TOP_BAR_H + TAB_HEADER_H + 2, weatherBtnY - offset - ph - 2);
		}
		StudioDraw.drawCardWithShadow(context, px, py, pw, ph, p.surface2(), p.borderStrong());
		String cur = EnvironmentOverride.weather() == null ? "RECORDED" : EnvironmentOverride.weather();
		for (int i = 0; i < WEATHER_OPTIONS.length; i++) {
			int ry = py + Theme.S2 + i * rowH;
			boolean hov = mouseX >= px + 2 && mouseX <= px + pw - 2 && mouseY >= ry && mouseY < ry + rowH;
			boolean sel = WEATHER_OPTIONS[i].equalsIgnoreCase(cur);
			if (hov || sel) {
				StudioDraw.drawControl(context, px + 3, ry + 1, pw - 6, rowH - 2,
						sel ? p.accentSoft() : p.surface3(), 0);
			}
			String name = formatWeatherName(WEATHER_OPTIONS[i]);
			StudioDraw.drawText(context, this.textRenderer, name, px + Theme.S3, ry + 6, sel ? p.accentHover() : p.text());
		}
	}

	private void renderAddClipPickerModal(DrawContext context, int mouseX, int mouseY, int dockTop) {
		Palette p = Theme.p();
		int mw = Math.min(340, this.width - 32);
		int visibleRows = Math.min(6, Math.max(1, pickerEntries.size()));
		int rowH = 26;
		int mh = 54 + visibleRows * rowH;
		int mx = (this.width - mw) / 2;
		int my = TOP_BAR_H + Math.max(8, (dockTop - TOP_BAR_H - mh) / 2);

		context.fill(0, 0, this.width, this.height, p.scrim());
		StudioDraw.drawCardWithShadow(context, mx, my, mw, mh, p.surface0(), p.borderStrong());
		StudioDraw.drawText(context, this.textRenderer, "Add Recording to Project", mx + Theme.S4, my + Theme.S4, p.text());
		StudioDraw.drawHairlineH(context, mx + Theme.S4, my + 24, mw - Theme.S4 * 2, p.border());

		int ry = my + 30;
		if (pickerEntries.isEmpty()) {
			StudioDraw.drawCenteredText(context, this.textRenderer, "No playable recordings found",
					mx + mw / 2, ry + 6, p.textDim());
		} else {
			for (int i = 0; i < visibleRows; i++) {
				ReplayEntry e = pickerEntries.get(i);
				boolean hov = mouseX >= mx + Theme.S3 && mouseX <= mx + mw - Theme.S3
						&& mouseY >= ry && mouseY < ry + rowH - 2;
				StudioDraw.drawControl(context, mx + Theme.S3, ry, mw - Theme.S3 * 2, rowH - 2,
						hov ? p.accentSoft() : p.surface1(), hov ? p.accent() : p.border());
				String label = e.effectiveTitle() + "  (" + clock(e.clipDurationMs()) + ")";
				StudioDraw.drawText(context, this.textRenderer,
						TextFit.ellipsize(label, mw - Theme.S4 * 2 - 8, this.textRenderer::getWidth),
						mx + Theme.S4 + 2, ry + 8, p.text());
				ry += rowH;
			}
		}
		StudioDraw.drawCenteredText(context, this.textRenderer, "Click a recording to append  \u00B7  Esc to cancel",
				mx + mw / 2, my + mh - 14, p.textMuted());
	}

	private void renderHelpModal(DrawContext context, int dockTop) {
		Palette p = Theme.p();
		int hw = Math.min(360, this.width - 24);
		int hh = 152;
		int hx = (this.width - hw) / 2;
		int hy = TOP_BAR_H + Math.max(8, (dockTop - TOP_BAR_H - hh) / 2);

		context.fill(0, 0, this.width, this.height, p.scrim());
		StudioDraw.drawCardWithShadow(context, hx, hy, hw, hh, p.surface0(), p.borderStrong());
		StudioDraw.drawText(context, this.textRenderer, "Studio Editing Guide", hx + Theme.S4, hy + Theme.S4, p.text());
		StudioDraw.drawHairlineH(context, hx + Theme.S4, hy + 24, hw - Theme.S4 * 2, p.border());

		String[] lines = {
				"Trim: Drag left/right edges of any clip on V1 or V2",
				"Move / Reorder: Drag clip body left/right, or up/down between V1 & V2",
				"Split: B or Ctrl+B at playhead   |   Add Clip: + Clip combines recordings",
				"Space: Play/Pause  |  V: Free Cam / POV  |  Shift+V: Cycle 1P / 3P / Free",
				"+Env: Keyframe Time/Weather/FOV  |  Del: Delete  |  Ctrl+Z: Undo  |  F1: Hide UI"
		};
		int ly = hy + 32;
		for (String line : lines) {
			StudioDraw.drawText(context, this.textRenderer,
					TextFit.ellipsize(line, hw - Theme.S4 * 2, this.textRenderer::getWidth),
					hx + Theme.S4, ly, p.textDim());
			ly += 18;
		}
		StudioDraw.drawCenteredText(context, this.textRenderer, "Click anywhere or press Esc to close",
				hx + hw / 2, hy + hh - 16, p.textMuted());
	}

	private void renderHoverTooltips(DrawContext context, ReplayPlayback playback, int mouseX, int mouseY, int dockTop) {
		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		long clipDuration = Math.max(1L, playback.clipDurationMs());
		long spanMs = visibleSpanMs(clipDuration);
		long spanStart = clampViewStart(clipDuration, spanMs);
		int v1 = v1Top();
		if (mouseY >= v1 && mouseY <= v1 + V1_H) {
			for (MomentFormat.Bookmark bm : ReplayManager.activeBookmarks()) {
				if (bm.tRelMs() < origin || bm.tRelMs() > clipEnd) continue;
				long bmRel = playback.clipRelativeMs(bm.tRelMs());
				if (bmRel < spanStart || bmRel > spanStart + spanMs) continue;
				int bx = timeToX(bmRel, spanStart, spanMs);
				if (Math.abs(mouseX - bx) <= 6) {
					String label = (bm.label() == null || bm.label().isBlank()) ? "Bookmark" : bm.label();
					context.drawTooltip(this.textRenderer,
							Text.literal(label + " (" + clockPrecise(bmRel) + ")"), bx, v1 - 4);
					return;
				}
			}
		}

		for (ClickableWidget w : chromeWidgets) {
			if (w.visible && w.isHovered() && w instanceof StudioButton b && b.tooltipText() != null) {
				context.drawTooltip(this.textRenderer, Text.literal(b.tooltipText()), mouseX, mouseY);
				return;
			}
		}
		int bodyTop = TOP_BAR_H + TAB_HEADER_H + 1;
		if (inspectorOpen && mouseX >= this.width - INSPECTOR_W && mouseY >= bodyTop && mouseY < dockTop) {
			for (InspectorEntry entry : inspectorEntries) {
				ClickableWidget w = entry.widget();
				if (!w.visible || !w.isMouseOver(mouseX, mouseY)) continue;
				String tip = null;
				if (w instanceof StudioButton b) tip = b.tooltipText();
				else if (w instanceof StudioCheckbox c) tip = c.tooltipText();
				else if (w instanceof StudioSlider s) tip = s.tooltipText();
				if (tip != null && !tip.isEmpty()) {
					context.drawTooltip(this.textRenderer, Text.literal(tip), mouseX, mouseY);
					return;
				}
			}
		}

		for (TooltipZone zone : tooltips) {
			if (zone.contains(mouseX, mouseY)) {
				context.drawTooltip(this.textRenderer, Text.literal(zone.tip()), mouseX, mouseY);
				return;
			}
		}
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (cleanPreview) {
			cleanPreview = false;
			refreshChromeVisibility();
			return true;
		}
		double mx = click.x();
		double my = click.y();
		int dockTop = this.height - DOCK_H;

		if (helpOpen) {
			helpOpen = false;
			return true;
		}

		if (addClipPickerOpen) {
			int mw = Math.min(340, this.width - 32);
			int visibleRows = Math.min(6, Math.max(1, pickerEntries.size()));
			int rowH = 26;
			int mh = 54 + visibleRows * rowH;
			int mxBox = (this.width - mw) / 2;
			int myBox = TOP_BAR_H + Math.max(8, (dockTop - TOP_BAR_H - mh) / 2);
			int ry = myBox + 30;
			for (int i = 0; i < visibleRows && i < pickerEntries.size(); i++) {
				if (mx >= mxBox + Theme.S3 && mx <= mxBox + mw - Theme.S3 && my >= ry && my < ry + rowH - 2) {
					ReplayEntry picked = pickerEntries.get(i);
					appendRecordingToProject(picked);
					addClipPickerOpen = false;
					return true;
				}
				ry += rowH;
			}
			addClipPickerOpen = false;
			return true;
		}

		// Handle weather dropdown click if open
		if (weatherPopupOpen && inspectorOpen && activeTab == InspectorTab.VISUALS) {
			int rowH = 20;
			int pw = weatherBtnW;
			int ph = WEATHER_OPTIONS.length * rowH + Theme.S2 * 2;
			int offset = Math.round(inspectorScroll.get());
			int px = weatherBtnX;
			int py = weatherBtnY - offset + Theme.CONTROL_H + 2;
			if (py + ph > dockTop) {
				py = Math.max(TOP_BAR_H + TAB_HEADER_H + 2, weatherBtnY - offset - ph - 2);
			}
			if (mx >= px && mx <= px + pw && my >= py && my <= py + ph) {
				int idx = (int) ((my - (py + Theme.S2)) / rowH);
				if (idx >= 0 && idx < WEATHER_OPTIONS.length) {
					RenderProfile p = ensureActiveProfile();
					p.weather = "RECORDED".equals(WEATHER_OPTIONS[idx]) ? null : WEATHER_OPTIONS[idx];
					RenderProfiles.save(ReplayManager.activeProfileKey(), p);
					ReplayManager.refreshKeyframes(this.client);
					if (weatherDropBtn != null) weatherDropBtn.setMessage(weatherLabel(p.weather));
				}
				weatherPopupOpen = false;
				return true;
			}
			weatherPopupOpen = false;
		}

		int bodyTop = TOP_BAR_H + TAB_HEADER_H + 1;
		if (inspectorOpen && mx >= this.width - INSPECTOR_W && (my < bodyTop || my >= dockTop)) {
			if (musicPathField != null && my < bodyTop) {
				musicPathField.setFocused(false);
			}
		}

		if (super.mouseClicked(click, doubled)) {
			return true;
		}
		if (musicPathField != null && musicPathField.isFocused()) {
			musicPathField.setFocused(false);
		}

		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			return false;
		}

		// Center 3D Viewport interaction
		int vpRight = inspectorOpen ? this.width - INSPECTOR_W : this.width;
		if ((click.button() == 0 || click.button() == 1) && my > TOP_BAR_H && my < dockTop && mx < vpRight) {
			if (click.button() == 0 && doubled) {
				viewportPendingDrag = false;
				dragTarget = DragTarget.NONE;
				ReplayCameraController.toggleSpectatePov(this.client);
				this.clearAndInit();
				return true;
			}
			lastDragX = mx;
			lastDragY = my;
			if (ReplayCameraController.isFreecam()) {
				dragTarget = DragTarget.VIEWPORT_LOOK;
				viewportPendingDrag = false;
			} else {
				viewportPendingDrag = true;
				viewportClickX = mx;
				viewportClickY = my;
			}
			return true;
		}

		if (click.button() != 0) {
			return false;
		}

		int headerLeft = trackHeaderLeft();
		int tlLeft = timelineLeft();
		int tlRight = timelineRight();
		int rulerTop = rulerTop();
		int v1Top = v1Top();
		int v2Top = v2Top();
		int envTop = envTop();
		int audTop = audioTop();
		int tlBottom = audTop + AUD_H;

		if (mx < headerLeft || mx > tlRight + 6 || my < rulerTop || my > tlBottom) {
			return false;
		}

		if (mx < tlLeft) {
			if (my >= v1Top && my <= tlBottom) {
				activeTab = InspectorTab.VISUALS;
				inspectorOpen = true;
				inspectorUserToggled = true;
				this.clearAndInit();
			}
			return true;
		}

		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		long timelineDur = activeTimelineDurationMs(playback, ReplayManager.activeProject());
		long spanMs = visibleSpanMs(timelineDur);
		long spanStart = clampViewStart(timelineDur, spanMs);
		ReplayProject project = ReplayManager.activeProject();

		if (my >= v1Top && my <= v2Top + V2_H && project != null) {
			List<ClipLayout> layouts = computeClipLayouts(playback, project, spanStart, spanMs);
			for (ClipLayout cl : layouts) {
				if (my >= cl.y() && my <= cl.y() + cl.h() && mx >= cl.x1() - 3 && mx <= cl.x2() + 3) {
					selectedSegment = cl.index();
					selectedEnvKf = -1;
					updateSpeedLabels();
					refreshCameraStates();

					String segRec = project.recordingForSegment(cl.segment());
					String curRec = ReplayManager.activeFile() == null ? "" : ReplayManager.activeFile().getFileName().toString();
					if (!segRec.isBlank() && !segRec.equals(curRec)) {
						Path nextFile = ReplayFiles.resolveRecording(segRec);
						if (nextFile != null) {
							ReplayManager.switchProjectRecording(this.client, nextFile, cl.segment().startMs(), true);
							return true;
						}
					}

					int edgeZone = Math.min(6, Math.max(3, (cl.x2() - cl.x1()) / 4));
					draggedClipIndex = cl.index();
					dragOrigStartMs = cl.segment().startMs();
					dragOrigEndMs = cl.segment().endMs();
					dragStartMouseTimeMs = xToClipRelTime(mx, spanStart, spanMs, timelineDur);
					pushUndoSnapshot();
					if (mx <= cl.x1() + edgeZone) {
						dragTarget = DragTarget.CLIP_TRIM_LEFT;
					} else if (mx >= cl.x2() - edgeZone) {
						dragTarget = DragTarget.CLIP_TRIM_RIGHT;
					} else {
						dragTarget = DragTarget.CLIP_MOVE;
					}
					return true;
				}
			}
			if (!project.hasMultipleRecordings()) {
				for (MomentFormat.Bookmark bm : ReplayManager.activeBookmarks()) {
					if (bm.tRelMs() < origin || bm.tRelMs() > clipEnd) continue;
					long bmRel = playback.clipRelativeMs(bm.tRelMs());
					if (bmRel < spanStart || bmRel > spanStart + spanMs) continue;
					int bx = timeToX(bmRel, spanStart, spanMs);
					if (Math.abs(mx - bx) <= 6) {
						ReplayManager.seek(this.client, bm.tRelMs());
						return true;
					}
				}
			}
		}

		if (my >= envTop && my <= envTop + ENV_H) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null) {
				List<RenderProfile.Keyframe> envKfs = profile.sortedKeyframes();
				for (int i = 0; i < envKfs.size(); i++) {
					long kfRel = playback.clipRelativeMs(envKfs.get(i).atMs);
					if (kfRel < spanStart || kfRel > spanStart + spanMs) continue;
					int ex = timeToX(kfRel, spanStart, spanMs);
					if (Math.abs(mx - ex) <= 6) {
						selectedEnvKf = i;
						dragTarget = DragTarget.ENV_KEYFRAME;
						ReplayManager.seek(this.client, envKfs.get(i).atMs);
						return true;
					}
				}
			}
			if (doubled) {
				long relT = xToClipRelTime(mx, spanStart, spanMs, timelineDur);
				ReplayManager.seek(this.client, playback.playbackMsFromClip(relT));
				addEnvKeyframe();
				return true;
			}
		}

		if (my >= audTop && my <= audTop + AUD_H && project != null && project.audioTrack() != null) {
			pushUndoSnapshot();
			dragOrigAudioOffsetMs = project.audioTrack().offsetMs();
			dragStartMouseTimeMs = xToClipRelTime(mx, spanStart, spanMs, timelineDur);
			dragTarget = DragTarget.AUDIO_OFFSET;
			return true;
		}

		dragTarget = DragTarget.PLAYHEAD;
		scrubTargetRelMs = xToClipRelTime(mx, spanStart, spanMs, timelineDur);
		if (project == null || !project.hasMultipleRecordings()) {
			long initialAbs = playback.playbackMsFromClip(scrubTargetRelMs);
			if (initialAbs >= playback.clockMs()) {
				ReplayManager.seek(this.client, initialAbs);
			}
		}
		lastScrubSeekMs = System.currentTimeMillis();
		return true;
	}

	@Override
	public boolean mouseDragged(Click click, double deltaX, double deltaY) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			return super.mouseDragged(click, deltaX, deltaY);
		}
		if (viewportPendingDrag) {
			double dist = Math.hypot(click.x() - viewportClickX, click.y() - viewportClickY);
			if (dist >= 3.0) {
				viewportPendingDrag = false;
				selectCameraMode(CameraMode.FREECAM);
				dragTarget = DragTarget.VIEWPORT_LOOK;
				lastDragX = click.x();
				lastDragY = click.y();
			}
		}

		long origin = playback.clipOriginMs();
		long clipEnd = playback.clipEndMs();
		ReplayProject project = ReplayManager.activeProject();
		long timelineDur = activeTimelineDurationMs(playback, project);
		long spanMs = visibleSpanMs(timelineDur);
		long spanStart = clampViewStart(timelineDur, spanMs);

		if (dragTarget == DragTarget.VIEWPORT_LOOK) {
			double dx = click.x() - lastDragX;
			double dy = click.y() - lastDragY;
			lastDragX = click.x();
			lastDragY = click.y();
			ReplayCameraController.onMouseLook(dx * 1.4, dy * 1.4);
			return true;
		}
		if (dragTarget == DragTarget.PLAYHEAD) {
			scrubTargetRelMs = xToClipRelTime(click.x(), spanStart, spanMs, timelineDur);
			if (project == null || !project.hasMultipleRecordings()) {
				long nowMs = System.currentTimeMillis();
				long absTarget = playback.playbackMsFromClip(scrubTargetRelMs);
				if (absTarget >= playback.clockMs() && nowMs - lastScrubSeekMs >= 120L) {
					lastScrubSeekMs = nowMs;
					ReplayManager.seek(this.client, absTarget);
				}
			}
			return true;
		}
		if (dragTarget == DragTarget.CLIP_TRIM_LEFT && project != null && draggedClipIndex >= 0) {
			long nowRel = xToClipRelTime(click.x(), spanStart, spanMs, timelineDur);
			long delta = nowRel - dragStartMouseTimeMs;
			long targetStart = project.hasMultipleRecordings()
					? Math.max(0L, dragOrigStartMs + delta)
					: Math.max(origin, dragOrigStartMs + delta);
			project.trimSegmentStart(draggedClipIndex, targetStart, clipEnd);
			return true;
		}
		if (dragTarget == DragTarget.CLIP_TRIM_RIGHT && project != null && draggedClipIndex >= 0) {
			long nowRel = xToClipRelTime(click.x(), spanStart, spanMs, timelineDur);
			long delta = nowRel - dragStartMouseTimeMs;
			long maxDur = project.hasMultipleRecordings() ? 0L : clipEnd;
			project.trimSegmentEnd(draggedClipIndex, dragOrigEndMs + delta, maxDur);
			return true;
		}
		if (dragTarget == DragTarget.CLIP_MOVE && project != null && draggedClipIndex >= 0) {
			int targetTrack = click.y() >= v2Top() ? 1 : 0;
			project.setSegmentTrack(draggedClipIndex, targetTrack, clipEnd);

			List<ClipLayout> layouts = computeClipLayouts(playback, project, spanStart, spanMs);
			if (project.exportSegments(clipEnd).size() > 1) {
				for (ClipLayout cl : layouts) {
					if (cl.index() != draggedClipIndex && click.x() >= cl.x1() && click.x() <= cl.x2()) {
						if (project.moveSegment(draggedClipIndex, cl.index(), clipEnd)) {
							draggedClipIndex = cl.index();
							selectedSegment = cl.index();
						}
						break;
					}
				}
			} else if (!project.hasMultipleRecordings()) {
				long nowRel = xToClipRelTime(click.x(), spanStart, spanMs, timelineDur);
				long desiredStart = Math.max(origin, dragOrigStartMs + (nowRel - dragStartMouseTimeMs));
				long curStart = project.exportSegments(clipEnd).get(draggedClipIndex).startMs();
				project.shiftSegmentWindow(draggedClipIndex, desiredStart - curStart, clipEnd);
			}
			return true;
		}
		if (dragTarget == DragTarget.TRIM_IN && project != null) {
			long absT = playback.playbackMsFromClip(xToClipRelTime(click.x(), spanStart, spanMs, timelineDur));
			long out = Math.min(clipEnd, project.effectiveOutMs(clipEnd));
			project.setTrimIn(Math.max(origin, Math.min(absT, out)));
			return true;
		}
		if (dragTarget == DragTarget.TRIM_OUT && project != null) {
			long absT = playback.playbackMsFromClip(xToClipRelTime(click.x(), spanStart, spanMs, timelineDur));
			project.setTrimOut(Math.min(clipEnd, Math.max(absT, Math.max(origin, project.trimInMs()))));
			return true;
		}
		if (dragTarget == DragTarget.ENV_KEYFRAME && selectedEnvKf >= 0) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null && profile.keyframes != null) {
				List<RenderProfile.Keyframe> sorted = profile.sortedKeyframes();
				if (selectedEnvKf < sorted.size()) {
					long absT = playback.playbackMsFromClip(xToClipRelTime(click.x(), spanStart, spanMs, timelineDur));
					sorted.get(selectedEnvKf).atMs = Math.max(origin, Math.min(clipEnd, absT));
					profile.keyframes.sort(java.util.Comparator.comparingLong(k -> k.atMs));
				}
			}
			return true;
		}
		if (dragTarget == DragTarget.AUDIO_OFFSET && project != null && project.audioTrack() != null) {
			long nowRel = xToClipRelTime(click.x(), spanStart, spanMs, timelineDur);
			long newOff = Math.max(0L, dragOrigAudioOffsetMs + (nowRel - dragStartMouseTimeMs));
			ReplayProject.AudioTrack cur = project.audioTrack();
			project.setAudioTrack(new ReplayProject.AudioTrack(cur.filePath(), cur.volume(), newOff));
			return true;
		}
		return super.mouseDragged(click, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		viewportPendingDrag = false;
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (dragTarget == DragTarget.PLAYHEAD && playback != null && scrubTargetRelMs >= 0L) {
			long relTarget = scrubTargetRelMs;
			scrubTargetRelMs = -1L;
			if (project != null && project.hasMultipleRecordings()) {
				seekInSequence(project, playback, relTarget);
			} else {
				ReplayManager.seek(this.client, playback.playbackMsFromClip(relTarget));
			}
		} else if (dragTarget == DragTarget.ENV_KEYFRAME) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null) {
				RenderProfiles.save(ReplayManager.activeProfileKey(), profile);
				ReplayManager.refreshKeyframes(this.client);
			}
		} else if ((dragTarget == DragTarget.TRIM_IN || dragTarget == DragTarget.TRIM_OUT
				|| dragTarget == DragTarget.CLIP_TRIM_LEFT || dragTarget == DragTarget.CLIP_TRIM_RIGHT
				|| dragTarget == DragTarget.CLIP_MOVE || dragTarget == DragTarget.AUDIO_OFFSET) && project != null) {
			project.save();
		}
		draggedClipIndex = -1;
		dragTarget = DragTarget.NONE;
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		int dockTop = this.height - DOCK_H;
		// Scroll ONLY the right dock when cursor is over it
		if (inspectorOpen && mouseX >= this.width - INSPECTOR_W && mouseY > TOP_BAR_H && mouseY < dockTop) {
			int bodyH = Math.max(1, dockTop - (TOP_BAR_H + TAB_HEADER_H + 1));
			int maxScroll = Math.max(0, inspectorContentHeight - bodyH + Theme.S3);
			if (maxScroll > 0) {
				inspectorScroll.setTarget(Math.max(0f, Math.min(maxScroll,
						inspectorScroll.target() - (float) (verticalAmount * 24.0))));
			}
			return true;
		}
		int vpRight = inspectorOpen ? this.width - INSPECTOR_W : this.width;
		if (mouseY > TOP_BAR_H && mouseY < dockTop && mouseX < vpRight && ReplayCameraController.isFreecam()) {
			ReplayCameraController.onMouseScroll(verticalAmount);
			return true;
		}
		if (mouseY >= dockTop) {
			var win = MinecraftClient.getInstance().getWindow();
			boolean ctrl = win != null && (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_LEFT_CONTROL)
					|| InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_RIGHT_CONTROL));
			if (ctrl) {
				adjustZoom(verticalAmount > 0 ? 1.25 : (1.0 / 1.25));
			} else if (timelineZoom > 1.01) {
				ReplayPlayback pb = ReplayManager.active();
				if (pb != null) {
					long clipDur = Math.max(1L, pb.clipDurationMs());
					long span = visibleSpanMs(clipDur);
					long delta = Math.round(-verticalAmount * Math.max(250L, span / 8L));
					viewStartRelMs = Math.max(0L, Math.min(Math.max(0L, clipDur - span), viewStartRelMs + delta));
				}
			} else {
				nudge(Math.round(-verticalAmount * 1000.0));
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean keyPressed(KeyInput input) {
		if (musicPathField != null && musicPathField.isFocused()) {
			if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
				musicPathField.setFocused(false);
				return true;
			}
			return super.keyPressed(input);
		}
		ReplayPlayback playback = ReplayManager.active();
		int key = input.key();
		boolean ctrl = (input.modifiers() & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SUPER)) != 0;
		boolean shift = (input.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;

		if (ctrl && key == GLFW.GLFW_KEY_Z) {
			undoEdit();
			return true;
		}
		if (ctrl && key == GLFW.GLFW_KEY_B) {
			splitAtPlayhead();
			return true;
		}
		if (key == GLFW.GLFW_KEY_F1) {
			cleanPreview = !cleanPreview;
			refreshChromeVisibility();
			return true;
		}
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			if (addClipPickerOpen) {
				addClipPickerOpen = false;
				return true;
			}
			if (weatherPopupOpen) {
				weatherPopupOpen = false;
				return true;
			}
			if (helpOpen) {
				helpOpen = false;
				return true;
			}
			if (cleanPreview) {
				cleanPreview = false;
				refreshChromeVisibility();
				return true;
			}
			close();
			return true;
		}
		if (key == GLFW.GLFW_KEY_SPACE && playback != null && !ReplayCameraController.matchesMovementKey(this.client, key)) {
			playback.togglePaused();
			updatePlayPauseIcon();
			return true;
		}
		if (key == GLFW.GLFW_KEY_LEFT) {
			nudge(shift ? -100L : -1000L);
			return true;
		}
		if (key == GLFW.GLFW_KEY_RIGHT) {
			nudge(shift ? 100L : 1000L);
			return true;
		}
		if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
			deleteSelectedItem();
			return true;
		}

		// Never steal ESDF or custom movement keys when single-letter shortcuts are pressed!
		if (ReplayCameraController.matchesMovementKey(this.client, key)) {
			return false;
		}
		if (key == GLFW.GLFW_KEY_H) {
			helpOpen = !helpOpen;
			return true;
		}
		if (key == GLFW.GLFW_KEY_S || key == GLFW.GLFW_KEY_B) {
			splitAtPlayhead();
			return true;
		}
		if (key == GLFW.GLFW_KEY_V) {
			if (shift) {
				ReplayCameraController.cycleMode(this.client);
			} else {
				ReplayCameraController.toggleSpectatePov(this.client);
			}
			this.clearAndInit();
			return true;
		}
		if (key == GLFW.GLFW_KEY_M) {
			close();
			return true;
		}
		return super.keyPressed(input);
	}

	private void syncFxFields(ReplayProject project) {
		if (project == null) return;
		ReplayProject.VisualEffects fx = project.effects();
		fxShake = fx.cameraShake();
	}

	private void syncProfileOverrides() {
		RenderProfile profile = ReplayManager.activeProfile();
		if (profile != null) {
			fovOverrideEnabled = profile.fov != null;
			if (profile.fov != null) {
				fovOverrideValue = profile.fov;
			} else if (this.client != null && this.client.options != null) {
				fovOverrideValue = this.client.options.getFov().getValue();
			}
			timeOverrideEnabled = profile.timeOfDay != null;
			if (profile.timeOfDay != null) {
				timeOverrideValue = profile.timeOfDay % 24000L;
			}
			gammaOverrideEnabled = profile.gamma != null;
			if (profile.gamma != null) {
				gammaOverrideValue = Math.max(0.0, Math.min(1.0, profile.gamma));
			} else if (this.client != null && this.client.options != null) {
				gammaOverrideValue = Math.max(0.0, Math.min(1.0, this.client.options.getGamma().getValue()));
			}
		} else if (this.client != null && this.client.options != null) {
			fovOverrideValue = this.client.options.getFov().getValue();
			gammaOverrideValue = Math.max(0.0, Math.min(1.0, this.client.options.getGamma().getValue()));
		}
	}

	private void applyVanillaTime(long ticks) {
		timeOverrideEnabled = true;
		timeOverrideValue = ticks;
		RenderProfile p = ensureActiveProfile();
		p.timeOfDay = ticks;
		RenderProfiles.save(ReplayManager.activeProfileKey(), p);
		ReplayManager.refreshKeyframes(this.client);
		this.clearAndInit();
	}

	private void addEnvKeyframe() {
		ReplayPlayback pb = ReplayManager.active();
		if (pb == null) return;
		RenderProfile p = ensureActiveProfile();
		RenderProfile snap = new RenderProfile();
		if (timeOverrideEnabled) snap.timeOfDay = timeOverrideValue;
		if (gammaOverrideEnabled) snap.gamma = gammaOverrideValue;
		if (fovOverrideEnabled) snap.fov = Math.round(fovOverrideValue);
		if (p.weather != null) snap.weather = p.weather;
		p.putKeyframe(pb.clockMs(), snap);
		RenderProfiles.save(ReplayManager.activeProfileKey(), p);
		ReplayManager.refreshKeyframes(this.client);
	}

	private void openAddClipPicker() {
		try {
			pickerEntries = ReplayFiles.scan().stream().filter(ReplayEntry::playable).toList();
		} catch (IOException e) {
			pickerEntries = List.of();
		}
		addClipPickerOpen = true;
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
			updateSpeedLabels();
		}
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
						ReplayManager.switchProjectRecording(this.client, nextFile, targetSrcMs, true);
						return;
					}
				}
				ReplayManager.seek(this.client, targetSrcMs);
				return;
			}
			cursor += segOut;
		}
	}

	private void cycleParticles() {
		RenderProfile p = ensureActiveProfile();
		String fallback = this.client != null && this.client.options != null
				? this.client.options.getParticles().getValue().name() : "ALL";
		p.particles = nextEnumName(ParticlesMode.class, p.particles, fallback);
		RenderProfiles.save(ReplayManager.activeProfileKey(), p);
		ReplayManager.refreshKeyframes(this.client);
		if (particlesBtn != null) particlesBtn.setMessage(particlesLabel());
	}

	private void cycleClouds() {
		RenderProfile p = ensureActiveProfile();
		String fallback = this.client != null && this.client.options != null
				? this.client.options.getCloudRenderMode().getValue().name() : "FANCY";
		p.clouds = nextEnumName(CloudRenderMode.class, p.clouds, fallback);
		RenderProfiles.save(ReplayManager.activeProfileKey(), p);
		ReplayManager.refreshKeyframes(this.client);
		if (cloudsBtn != null) cloudsBtn.setMessage(cloudsLabel());
	}

	private Text particlesLabel() {
		RenderProfile p = ReplayManager.activeProfile();
		String cur = p != null && p.particles != null ? p.particles : "Recorded";
		return Text.literal("Particles: " + formatTitleCase(cur));
	}

	private Text cloudsLabel() {
		RenderProfile p = ReplayManager.activeProfile();
		String cur = p != null && p.clouds != null ? p.clouds : "Recorded";
		return Text.literal("Clouds: " + formatTitleCase(cur));
	}

	private static <T extends Enum<T>> String nextEnumName(Class<T> type, String current, String fallback) {
		T[] values = type.getEnumConstants();
		String name = current == null ? fallback : current;
		for (int i = 0; i < values.length; i++) {
			if (values[i].name().equalsIgnoreCase(name)) {
				return values[(i + 1) % values.length].name();
			}
		}
		return values[0].name();
	}

	private static String formatTitleCase(String raw) {
		if (raw == null || raw.isBlank()) return "Recorded";
		String lower = raw.toLowerCase(Locale.ROOT);
		return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
	}

	private void pushEffectsLive() {
		ReplayProject project = ReplayManager.activeProject();
		ReplayPlayback playback = ReplayManager.active();
		if (project == null) return;
		project.setEffects(new ReplayProject.VisualEffects(fxShake));
		project.save();
		if (playback != null) {
			ReplayManager.applyFrameState(this.client, playback.currentTimeMs());
		}
	}

	private void applyMusicTrack() {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null || musicPathField == null) return;
		String path = musicPathField.getText().trim();
		if (path.isEmpty()) {
			proj.setAudioTrack(null);
		} else {
			float vol = proj.audioTrack() == null ? 1.0f : proj.audioTrack().volume();
			long off = proj.audioTrack() == null ? 0L : proj.audioTrack().offsetMs();
			proj.setAudioTrack(new ReplayProject.AudioTrack(path, vol, off));
		}
		proj.save();
	}

	private static Path musicDir() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("music");
	}

	private void openMusicFolder() {
		Path dir = musicDir();
		try {
			Files.createDirectories(dir);
		} catch (IOException ignored) {
		}
		Util.getOperatingSystem().open(dir.toFile());
	}

	private static List<Path> scanMusicFolder() {
		Path dir = musicDir();
		if (!Files.isDirectory(dir)) return List.of();
		try (Stream<Path> s = Files.list(dir)) {
			return s.filter(Files::isRegularFile)
					.filter(p -> {
						String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
						return n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".ogg")
								|| n.endsWith(".flac") || n.endsWith(".m4a");
					})
					.limit(5)
					.toList();
		} catch (IOException e) {
			return List.of();
		}
	}

	private RenderProfile ensureActiveProfile() {
		RenderProfile p = ReplayManager.activeProfile();
		if (p != null) return p;
		return RenderProfiles.load(ReplayManager.activeProfileKey());
	}

	private static boolean hudGuisEnabled() {
		ReplayProject proj = ReplayManager.activeProject();
		return proj == null || proj.includeHudAndGuis();
	}

	private void pushUndoSnapshot() {
		ReplayProject proj = ReplayManager.activeProject();
		if (proj == null) return;
		String json = proj.snapshotJson();
		if (!undoStack.isEmpty() && undoStack.peek().equals(json)) return;
		undoStack.push(json);
		while (undoStack.size() > MAX_UNDO_STEPS) {
			undoStack.removeLast();
		}
		refreshChromeVisibility();
	}

	private void undoEdit() {
		ReplayProject proj = ReplayManager.activeProject();
		ReplayPlayback playback = ReplayManager.active();
		if (proj == null || undoStack.isEmpty()) return;
		if (proj.restoreJson(undoStack.pop())) {
			proj.save();
			EnvironmentOverride.syncFromProject(proj);
			syncFxFields(proj);
			if (playback != null) {
				ReplayManager.applyFrameState(this.client, playback.currentTimeMs());
			}
			this.clearAndInit();
		}
	}

	private void selectCameraMode(CameraMode mode) {
		ReplayCameraController.setMode(this.client, mode);
		this.clearAndInit();
	}

	private void enterFlyMode() {
		ReplayCameraController.setMode(this.client, CameraMode.FREECAM);
		if (this.client != null) {
			this.client.setScreen(null);
		}
	}

	private void openLibrary() {
		if (this.client == null) return;
		ReplayManager.stopPlayback(this.client);
		this.client.setScreen(new ReplayListScreen(new TitleScreen()));
	}

	private void refreshCameraStates() {
		CameraMode cur = ReplayCameraController.mode();
		boolean isFreecam = cur == CameraMode.FREECAM;
		boolean isSpec = ReplayCameraController.isSpectatingPlayer();
		if (freeCamTopBtn != null) freeCamTopBtn.setActiveState(isFreecam);
		if (spectateTopBtn != null) {
			spectateTopBtn.setActiveState(isSpec);
			spectateTopBtn.setMessage(spectateButtonLabel(this.width >= 660, this.width >= 520));
		}
		if (findPlayerTopBtn != null) {
			findPlayerTopBtn.visible = !cleanPreview && cur == CameraMode.FREECAM;
			findPlayerTopBtn.active = findPlayerTopBtn.visible;
		}
		if (camTab1stBtn != null) camTab1stBtn.setActiveState(cur == CameraMode.FIRST_PERSON);
		if (camTab3rdBtn != null) camTab3rdBtn.setActiveState(cur == CameraMode.SPECTATOR_FOLLOW);
		if (camTabFreeBtn != null) camTabFreeBtn.setActiveState(isFreecam);
	}

	private void setTrimInAtPlayhead() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		long clipEnd = playback.clipEndMs();
		long out = Math.min(clipEnd, project.effectiveOutMs(clipEnd));
		project.setTrimIn(Math.max(playback.clipOriginMs(), Math.min(playback.clockMs(), out)));
		project.save();
	}

	private void setTrimOutAtPlayhead() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		long in = Math.max(playback.clipOriginMs(), project.trimInMs());
		project.setTrimOut(Math.min(playback.clipEndMs(), Math.max(playback.clockMs(), in)));
		project.save();
	}

	private void splitAtPlayhead() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		int idx = project.splitSegmentAt(playback.clockMs(), playback.clipEndMs());
		if (idx >= 0) {
			selectedSegment = idx;
			project.save();
			updateSpeedLabels();
		} else if (!undoStack.isEmpty()) {
			undoStack.pop();
			refreshChromeVisibility();
		}
	}

	private void deleteSelectedItem() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (selectedEnvKf >= 0) {
			RenderProfile profile = ReplayManager.activeProfile();
			if (profile != null && profile.keyframes != null) {
				List<RenderProfile.Keyframe> sorted = profile.sortedKeyframes();
				if (selectedEnvKf < sorted.size()) {
					profile.keyframes.remove(sorted.get(selectedEnvKf));
					selectedEnvKf = Math.min(selectedEnvKf, profile.keyframes.size() - 1);
					RenderProfiles.save(ReplayManager.activeProfileKey(), profile);
					ReplayManager.refreshKeyframes(this.client);
					return;
				}
			}
		}
		if (project == null) return;
		pushUndoSnapshot();
		if (playback != null && project.deleteSegmentAt(selectedSegment, playback.clipEndMs())) {
			selectedSegment = Math.max(0, Math.min(selectedSegment, project.exportSegments(playback.clipEndMs()).size() - 1));
			project.save();
			updateSpeedLabels();
			return;
		}
		if (!undoStack.isEmpty()) {
			undoStack.pop();
			refreshChromeVisibility();
		}
	}

	private void resetAllCuts() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || project == null) return;
		pushUndoSnapshot();
		project.resetSegments(playback.clipOriginMs(), playback.clipEndMs());
		selectedSegment = 0;
		project.save();
		updateSpeedLabels();
	}

	private void cycleSelectedSegmentSpeed() {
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
		updateSpeedLabels();
	}

	private void updateSpeedLabels() {
		boolean roomy = this.width >= 600;
		if (speedBadgeBtn != null) {
			speedBadgeBtn.setMessage(Text.literal((roomy ? "Speed " : "") + selectedSpeedText()));
		}
		if (tabSpeedBtn != null) {
			tabSpeedBtn.setMessage(Text.literal("Segment Speed: " + selectedSpeedText()));
		}
	}

	private String selectedSpeedText() {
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

	private static String formatSpeed(double spd) {
		return (spd == Math.round(spd) ? String.valueOf((int) spd) : String.valueOf(spd)) + "x";
	}

	private void adjustZoom(double factor) {
		ReplayPlayback playback = ReplayManager.active();
		timelineZoom = Math.max(1.0, Math.min(8.0, timelineZoom * factor));
		if (playback != null) {
			long clipDuration = Math.max(1L, playback.clipDurationMs());
			long spanMs = visibleSpanMs(clipDuration);
			long playheadRel = playback.clipRelativeMs(playback.clockMs());
			viewStartRelMs = Math.max(0L, Math.min(Math.max(0L, clipDuration - spanMs), playheadRel - spanMs / 2L));
		}
	}

	private long visibleSpanMs(long clipDuration) {
		return Math.max(500L, Math.round(clipDuration / timelineZoom));
	}

	private long clampViewStart(long clipDuration, long spanMs) {
		long maxStart = Math.max(0L, clipDuration - spanMs);
		viewStartRelMs = Math.max(0L, Math.min(maxStart, viewStartRelMs));
		return viewStartRelMs;
	}

	private void nudge(long deltaMs) {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) return;
		long target = Math.max(playback.clipOriginMs(), Math.min(playback.clipEndMs(), playback.clockMs() + deltaMs));
		ReplayManager.seek(this.client, target);
		keepPlayheadInView(playback.clipRelativeMs(target), Math.max(1L, playback.clipDurationMs()));
	}

	private void keepPlayheadInView(long playheadRel, long clipDuration) {
		long spanMs = visibleSpanMs(clipDuration);
		if (playheadRel < viewStartRelMs) {
			viewStartRelMs = playheadRel;
		} else if (playheadRel > viewStartRelMs + spanMs) {
			viewStartRelMs = Math.max(0L, playheadRel - spanMs);
		}
		clampViewStart(clipDuration, spanMs);
	}

	private void jumpToTrimIn() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null) return;
		long origin = playback.clipOriginMs();
		long target = project == null ? origin : Math.max(origin, project.trimInMs());
		ReplayManager.seek(this.client, target);
		keepPlayheadInView(playback.clipRelativeMs(target), Math.max(1L, playback.clipDurationMs()));
	}

	private void jumpToTrimOut() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null) return;
		long clipEnd = playback.clipEndMs();
		long target = project == null ? clipEnd : Math.min(clipEnd, project.effectiveOutMs(clipEnd));
		ReplayManager.seek(this.client, target);
		keepPlayheadInView(playback.clipRelativeMs(target), Math.max(1L, playback.clipDurationMs()));
	}

	private void openVisuals() {
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) return;
		this.client.setScreen(new RenderSettingsScreen(this,
				ReplayManager.activeFile(), ReplayManager.activeProfileKey(), -1L));
	}

	private void openExport() {
		ReplayPlayback playback = ReplayManager.active();
		ReplayProject project = ReplayManager.activeProject();
		if (playback == null || ReplayManager.activeFile() == null) return;
		this.client.setScreen(new ExportSettingsScreen(this, ReplayManager.activeFile(), playback.durationMs(), project));
	}

	private int trackHeaderLeft() {
		return TIMELINE_PAD_X + 1;
	}

	private int timelineLeft() {
		return TIMELINE_PAD_X + TRACK_HEADER_W;
	}

	private int timelineRight() {
		return this.width - TIMELINE_PAD_X - 1;
	}

	private int rulerTop() {
		return this.height - DOCK_H + 27;
	}

	private int v1Top() {
		return rulerTop() + RULER_H + 1;
	}

	private int v2Top() {
		return v1Top() + V1_H + LANE_GAP;
	}

	private int envTop() {
		return v2Top() + V2_H + LANE_GAP;
	}

	private int audioTop() {
		return envTop() + ENV_H + LANE_GAP;
	}

	private int timeToX(long relMs, long spanStartMs, long spanMs) {
		int left = timelineLeft();
		int width = Math.max(1, timelineRight() - left);
		double ratio = spanMs <= 0L ? 0.0 : Math.max(0.0, Math.min(1.0, (relMs - spanStartMs) / (double) spanMs));
		return left + (int) Math.round(ratio * width);
	}

	private long xToClipRelTime(double x, long spanStartMs, long spanMs, long clipDurationMs) {
		int left = timelineLeft();
		int width = Math.max(1, timelineRight() - left);
		double ratio = Math.max(0.0, Math.min(1.0, (x - left) / width));
		return Math.max(0L, Math.min(clipDurationMs, spanStartMs + Math.round(ratio * spanMs)));
	}

	private static Text weatherLabel(String weather) {
		return Text.literal("Weather: " + formatWeatherName(weather));
	}

	private static String formatWeatherName(String raw) {
		if (raw == null || raw.isBlank() || "RECORDED".equalsIgnoreCase(raw)) return "Recorded";
		String lower = raw.toLowerCase(Locale.ROOT);
		return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
	}

	private static String formatMinecraftTime(long ticks) {
		long t = ((ticks % 24000L) + 24000L) % 24000L;
		if (t < 2000L) return "Sunrise";
		if (t < 8000L) return "Day";
		if (t < 12500L) return "Sunset";
		if (t < 22000L) return "Night";
		return "Dawn";
	}

	private static String clock(long millis) {
		long totalSeconds = Math.max(0L, millis) / 1000L;
		long hours = totalSeconds / 3600L;
		long minutes = totalSeconds % 3600L / 60L;
		long seconds = totalSeconds % 60L;
		if (hours > 0) {
			return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
		}
		return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
	}

	private static String clockPrecise(long millis) {
		long clamped = Math.max(0L, millis);
		long tenths = (clamped % 1000L) / 100L;
		return clock(clamped) + "." + tenths;
	}
}
