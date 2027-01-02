package net.minex.moment.client.export;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiScreen;
import net.minex.moment.client.imgui.ImGuiTheme;
import net.minex.moment.client.replay.EnvironmentOverride;
import net.minex.moment.client.replay.ReplayProject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExportSettingsScreen extends ImGuiScreen {
	private static final int[][] RESOLUTIONS = {
			{0, 0},
			{1280, 720},
			{1920, 1080},
			{2560, 1440},
			{3840, 2160}
	};
	private static final String[] RESOLUTION_LABELS = {
			"Match Window", "1280x720 (720p)", "1920x1080 (1080p)", "2560x1440 (1440p)", "3840x2160 (4K)"
	};
	private static final int[] FPS_OPTIONS = {30, 60, 120, 144, 240, 360};
	private static final String[] FPS_LABELS = {"30 fps", "60 fps", "120 fps", "144 fps", "240 fps", "360 fps"};
	private static final int[] BLUR_OPTIONS = {1, 2, 4, 8};
	private static final String[] BLUR_LABELS = {"Off (1x)", "2x Blend", "4x Blend", "8x Blend"};
	private static final String[] ASPECT_VALUES = {"original", "16:9", "9:16", "1:1", "4:3"};
	private static final String[] ASPECT_LABELS = {"Original", "16:9 Wide", "9:16 Shorts", "1:1 Square", "4:3 Classic"};
	private static final int[] TARGET_SIZE_VALUES = {0, 10, 25, 50};
	private static final String[] TARGET_SIZE_LABELS = {"Off", "10 MB (Discord)", "25 MB (Discord)", "50 MB (Discord)"};
	private static final String[] SIMPLE_PRESETS = {
			"youtube_1080p60",
			"smooth_1080p60",
			"youtube_1440p60",
			"high_fps_1080p240"
	};

	private final Screen parent;
	private final Path replayFile;
	private final long durationMs;
	private final ReplayProject project;
	private final ExportSettings settings;
	private final ImString ffmpegPathBuf = new ImString(512);

	private FfmpegManager.Status ffmpegStatus;
	private List<String> encoderChoices = List.of("auto", "libx264");
	private boolean showAdvanced;
	private boolean confirmDownloadModal;
	private boolean probedOnOpen;

	private volatile boolean downloading;
	private volatile String downloadMessage = "";
	private volatile double downloadProgress;
	private String statusNote = "";

	public ExportSettingsScreen(Screen parent, Path replayFile, long durationMs, ReplayProject project) {
		super(Component.translatableWithFallback("moment.export.settings.title", "Export Video"));
		this.parent = parent;
		this.replayFile = replayFile;
		this.durationMs = Math.max(0L, durationMs);
		this.project = project;
		long in = project != null ? Math.max(0L, project.trimInMs()) : 0L;
		long out = project != null ? project.trimOutMs() : (durationMs > 0 ? durationMs : -1L);
		ExportSettings base = ExportSettings.loadSaved().withTrim(in, out).withProject(project);
		if (project != null) {
			base = base.withIncludeHud(project.includeHudAndGuis());
		}
		this.settings = base;
		this.ffmpegStatus = FfmpegManager.status();
		this.showAdvanced = !this.ffmpegStatus.installed();
		String savedCustom = FfmpegManager.loadCustomPath();
		if (!savedCustom.isEmpty()) {
			this.ffmpegPathBuf.set(savedCustom);
		}
	}

	public ExportSettingsScreen(Screen parent, Path replayFile, long durationMs, long trimInMs, long trimOutMs) {
		this(parent, replayFile, durationMs, buildFallbackProject(trimInMs, trimOutMs));
	}

	public ExportSettingsScreen(Screen parent, Path replayFile) {
		this(parent, replayFile, 0L, null);
	}

	private static ReplayProject buildFallbackProject(long trimInMs, long trimOutMs) {
		if (trimInMs <= 0L && trimOutMs < 0L) {
			return null;
		}
		ReplayProject p = new ReplayProject();
		p.trimInMs = Math.max(0L, trimInMs);
		p.trimOutMs = trimOutMs;
		return p;
	}

	private void refreshFfmpegAndEncoders() {
		ffmpegStatus = FfmpegManager.status();
		if (!ffmpegStatus.installed()) {
			encoderChoices = List.of("auto", "libx264");
			return;
		}
		EncoderProber.ProbeResult cached = EncoderProber.cachedResult();
		if (cached != null && ffmpegStatus.executable().equals(cached.ffmpegExecutable())) {
			applyProbeResult(cached);
			return;
		}
		EncoderProber.probeAsync(ffmpegStatus.executable()).thenAccept(result -> {
			if (this.minecraft != null) {
				this.minecraft.execute(() -> {
					if (VersionCompat.screen(this.minecraft) == this) {
						applyProbeResult(result);
					}
				});
			}
		});
	}

	private void applyProbeResult(EncoderProber.ProbeResult result) {
		List<String> list = new ArrayList<>();
		list.add("auto");
		for (EncoderProber.EncoderSpec spec : result.availableEncoders()) {
			list.add(spec.id());
		}
		if (!list.contains("libx264")) {
			list.add("libx264");
		}
		this.encoderChoices = list;
	}

	private void applyPreset(ExportPresets.Preset preset) {
		ExportSettings p = preset.settings();
		settings.setWidth(p.width());
		settings.setHeight(p.height());
		settings.setFps(p.fps());
		settings.setPresetId(preset.id());
		settings.setEncoderId(p.encoderId());
		settings.setContainer(p.container());
		settings.setRateMode(p.rateMode());
		settings.setCrf(p.crf());
		settings.setBitrateKbps(p.bitrateKbps());
		settings.setFastStart(p.fastStart());
		settings.setFragmentedPreview(p.fragmentedPreview());
		settings.setMotionBlurSamples(p.motionBlurSamples());
		settings.setTargetSizeMb(p.targetSizeMb());
		settings.save();
	}

	private void applyManualFfmpeg() {
		ffmpegStatus = FfmpegManager.setCustomPath(ffmpegPathBuf.get());
		statusNote = ffmpegStatus.installed()
				? "Using FFmpeg " + ffmpegStatus.versionText()
				: "No working FFmpeg found at path";
		refreshFfmpegAndEncoders();
	}

	private void startDownloadFfmpeg() {
		downloading = true;
		downloadMessage = "Starting download...";
		downloadProgress = 0.02;
		FfmpegManager.downloadAndInstall((msg, pct) -> {
			downloadMessage = msg;
			downloadProgress = pct;
		}).whenComplete((status, err) -> {
			if (this.minecraft == null) {
				return;
			}
			this.minecraft.execute(() -> {
				downloading = false;
				if (err != null) {
					Throwable cause = err.getCause() != null ? err.getCause() : err;
					statusNote = "Download failed: " + cause.getMessage();
				} else {
					ffmpegStatus = status;
					statusNote = "Installed FFmpeg " + status.versionText();
					refreshFfmpegAndEncoders();
				}
			});
		});
	}

	private void startExport() {
		if (this.minecraft == null || replayFile == null || !ffmpegStatus.installed()) {
			return;
		}
		settings.save();
		EnvironmentOverride.setAspectGuide(settings.aspectCrop());
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> {
			Path out = ReplayExporter.start(mc, replayFile, settings);
			if (out != null) {
				VersionCompat.setScreen(mc, null);
			} else {
				statusNote = "Could not start export (check logs)";
			}
		});
	}

	private void openRendersFolder() {
		if (this.minecraft == null) {
			return;
		}
		Path dir = this.minecraft.gameDirectory.toPath().resolve("moment").resolve("renders");
		try {
			Files.createDirectories(dir);
		} catch (Exception e) {
			org.slf4j.LoggerFactory.getLogger("moment").warn("could not create renders dir {}: {}", dir, e.toString());
		}
		VersionCompat.openPath(dir);
	}

	@Override
	public void onClose() {
		settings.save();
		EnvironmentOverride.setAspectGuide(settings.aspectCrop());
		if (this.minecraft != null) {
			VersionCompat.setScreen(this.minecraft, parent);
		}
	}

	@Override
	public void buildImGui(Minecraft client) {
		if (!probedOnOpen) {
			probedOnOpen = true;
			refreshFfmpegAndEncoders();
		}

		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();
		ImDrawList bg = ImGui.getBackgroundDrawList();
		bg.addRectFilled(0, 0, dw, dh, ImGuiTheme.SCRIM);

		if (confirmDownloadModal) {
			buildConfirmDownloadModal(dw, dh);
			return;
		}

		float winW = Math.min(640.0f, Math.max(480.0f, dw - 64.0f));
		float winH = showAdvanced ? Math.min(646.0f, dh - 48.0f) : Math.min(352.0f, dh - 48.0f);
		ImGui.setNextWindowPos((dw - winW) * 0.5f, (dh - winH) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(winW, winH, ImGuiCond.Always);

		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		boolean closeClicked = false;
		if (ImGui.begin("##export_settings", flags)) {
			ImGuiTheme.drawWindowShadow();
			float headerH = 38.0f;
			closeClicked = ImGuiTheme.windowHeader("##exp_hdr", "export", "Export Video", headerH);

			float pad = 16.0f;
			float innerW = winW - pad * 2.0f;
			ImGui.setCursorPos(pad, headerH + 10.0f);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
			if (ImGui.beginChild("##export_body", innerW, winH - headerH - 20.0f, false, ImGuiWindowFlags.NoScrollbar)) {
				String fileName = replayFile == null ? "" : replayFile.getFileName().toString();
				ImGui.pushFont(ImGuiBackend.fontSmall());
				ImGui.textColored(ImGuiTheme.TEXT_MUTED, fileName);
				ImGui.popFont();
				ImGui.spacing();

				float gap = 6.0f;
				float presetW = (innerW - gap * (SIMPLE_PRESETS.length - 1)) / SIMPLE_PRESETS.length;
				for (int i = 0; i < SIMPLE_PRESETS.length; i++) {
					String id = SIMPLE_PRESETS[i];
					ExportPresets.Preset p = ExportPresets.findPreset(id);
					if (p == null) continue;
					if (i > 0) ImGui.sameLine(0.0f, gap);
					boolean active = id.equals(settings.presetId());
					if (ImGuiTheme.chromeButton("##pre_" + id, null, presetCardTitle(id), presetW, 30.0f,
							active ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
						applyPreset(p);
					}
					ImGuiTheme.tooltip(p.description());
				}
				ImGui.spacing();

				ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_CARD);
				if (ImGui.beginChild("##export_summary", innerW, 82.0f, false, ImGuiWindowFlags.NoScrollbar)) {
					String res = settings.width() > 0 && settings.height() > 0
							? settings.width() + "x" + settings.height()
							: "Match Window";
					String blur = settings.motionBlurSamples() > 1
							? settings.motionBlurSamples() + "x (" + (settings.fps() * settings.motionBlurSamples()) + "fps)"
							: "Off";
					String extra = "";
					if (!"original".equals(settings.aspectCrop())) {
						extra += "  |  " + settings.aspectCrop();
					}
					if (settings.targetSizeMb() > 0) {
						extra += "  |  <=" + settings.targetSizeMb() + " MB";
					}
					String ff = ffmpegStatus.installed() ? "Ready (" + ffmpegStatus.versionText() + ")" : "Not found";

					ImGui.pushFont(ImGuiBackend.fontMonoSmall());
					ImGui.setCursorPos(12.0f, 10.0f);
					ImGui.textUnformatted(res + "  |  " + settings.fps() + " fps  |  "
							+ settings.container().toUpperCase(Locale.ROOT) + "  |  " + settings.encoderId() + extra);
					ImGui.setCursorPosX(12.0f);
					ImGui.textColored(ImGuiTheme.TEXT_DIM, "Motion Blur: " + blur + "  |  Length: "
							+ ImGuiTheme.formatClock(effectiveDurationMs()));
					ImGui.setCursorPosX(12.0f);
					ImGui.textColored(ffmpegStatus.installed() ? ImGuiTheme.SUCCESS : ImGuiTheme.WARNING, "FFmpeg: " + ff);
					ImGui.popFont();
				}
				ImGui.endChild();
				ImGui.popStyleColor();
				ImGui.spacing();

				float halfW = (innerW - 12.0f) * 0.5f;
				ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
				if (ImGui.beginChild("##exp_tog_l", halfW, 28.0f, false, ImGuiWindowFlags.NoScrollbar)) {
					boolean hud = ImGuiTheme.customCheckbox("##inc_hud", "Capture HUD & GUIs", settings.includeHud());
					if (hud != settings.includeHud()) settings.setIncludeHud(hud);
				}
				ImGui.endChild();
				ImGui.sameLine(0.0f, 12.0f);
				if (ImGui.beginChild("##exp_tog_r", halfW, 28.0f, false, ImGuiWindowFlags.NoScrollbar)) {
					boolean prev = ImGuiTheme.customCheckbox("##prev_ren", "Preview Render", settings.previewRender());
					if (prev != settings.previewRender()) settings.setPreviewRender(prev);
					ImGuiTheme.tooltip("Show live frames while rendering. Turn off to reduce GPU usage and export faster.");
				}
				ImGui.endChild();
				ImGui.popStyleColor();

				if (downloading) {
					ImGui.progressBar((float) Math.max(0.0, Math.min(1.0, downloadProgress)), -1.0f, 16.0f, downloadMessage);
				} else if (!statusNote.isEmpty()) {
					ImGui.textColored(ImGuiTheme.TEXT_DIM, statusNote);
				}

				ImGui.spacing();
				float advBtnW = 124.0f;
				float ctaW = innerW - advBtnW - gap;
				boolean canDownload = !ffmpegStatus.installed() && FfmpegManager.downloadSpecForCurrentOs().supported();
				if (canDownload) {
					float split = (ctaW - gap) * 0.5f;
					ImGui.beginDisabled(true);
					ImGuiTheme.chromeButton("##exp_go_dis", "export", "Export Video", split, 32.0f, ImGuiTheme.ButtonKind.PRIMARY);
					ImGui.endDisabled();
					ImGui.sameLine(0.0f, gap);
					if (ImGuiTheme.chromeButton("##exp_dl", null, downloading ? "Downloading..." : "Install FFmpeg",
							split, 32.0f, ImGuiTheme.ButtonKind.SUBTLE) && !downloading) {
						confirmDownloadModal = true;
					}
				} else {
					ImGui.beginDisabled(!ffmpegStatus.installed());
					if (ImGuiTheme.chromeButton("##exp_go", "export", "Export Video", ctaW, 32.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
						startExport();
					}
					ImGui.endDisabled();
				}
				ImGui.sameLine(0.0f, gap);
				if (ImGuiTheme.chromeButton("##exp_adv_btn", null, "Advanced",
						showAdvanced ? "chevron_down" : "chevron_right", advBtnW, 32.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
					showAdvanced = !showAdvanced;
				}

				if (showAdvanced) {
					ImGui.spacing();
					float advH = Math.max(120.0f, ImGui.getContentRegionAvailY() - 42.0f);
					ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_CARD);
					if (ImGui.beginChild("##export_adv", innerW, advH, false)) {
						ImGui.setCursorPos(10.0f, 8.0f);
						ImGui.beginGroup();
						drawAdvancedBody(innerW - 20.0f);
						ImGui.endGroup();
					}
					ImGui.endChild();
					ImGui.popStyleColor();
				}

				ImGui.spacing();
				float footW = (innerW - gap) * 0.5f;
				if (ImGuiTheme.chromeButton("##exp_folder", "folder", "Open Renders Folder", footW, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
					openRendersFolder();
				}
				ImGui.sameLine(0.0f, gap);
				if (ImGuiTheme.chromeButton("##exp_back", null, "Back", footW, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
					onClose();
				}
			}
			ImGui.endChild();
			ImGui.popStyleColor();
		}
		ImGui.end();
		ImGui.popStyleColor();
		ImGui.popStyleVar();
		if (closeClicked) {
			onClose();
		}
	}

	private void drawAdvancedBody(float availW) {
		ImGuiTheme.sectionTitle("sliders", "Encoding & FFmpeg");
		float colGap = 14.0f;
		float colW = (availW - colGap) * 0.5f;

		ImGui.beginGroup();
		int resIdx = 0;
		for (int i = 0; i < RESOLUTIONS.length; i++) {
			if (RESOLUTIONS[i][0] == settings.width() && RESOLUTIONS[i][1] == settings.height()) {
				resIdx = i;
				break;
			}
		}
		if (ImGuiTheme.beginModernCombo("##res", RESOLUTION_LABELS[resIdx], colW)) {
			for (int i = 0; i < RESOLUTIONS.length; i++) {
				if (ImGui.selectable(RESOLUTION_LABELS[i], i == resIdx)) {
					settings.setWidth(RESOLUTIONS[i][0]);
					settings.setHeight(RESOLUTIONS[i][1]);
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}

		int fpsIdx = 0;
		for (int i = 0; i < FPS_OPTIONS.length; i++) {
			if (FPS_OPTIONS[i] == settings.fps()) {
				fpsIdx = i;
				break;
			}
		}
		if (ImGuiTheme.beginModernCombo("##fps", FPS_LABELS[fpsIdx], colW)) {
			for (int i = 0; i < FPS_OPTIONS.length; i++) {
				if (ImGui.selectable(FPS_LABELS[i], i == fpsIdx)) {
					settings.setFps(FPS_OPTIONS[i]);
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}

		String curContainer = settings.container().toUpperCase(Locale.ROOT);
		if (ImGuiTheme.beginModernCombo("##container", "Container: " + curContainer, colW)) {
			if (ImGui.selectable("MP4", "mp4".equals(settings.container()))) {
				settings.setContainer("mp4");
				settings.setPresetId("custom");
			}
			if (ImGui.selectable("MKV", "mkv".equals(settings.container()))) {
				settings.setContainer("mkv");
				settings.setPresetId("custom");
			}
			ImGuiTheme.endModernCombo();
		}

		ExportSettings.RateMode mode = settings.rateMode();
		if (ImGuiTheme.beginModernCombo("##ratemode", "Rate Mode: " + mode.name(), colW)) {
			for (ExportSettings.RateMode m : ExportSettings.RateMode.values()) {
				if (ImGui.selectable(m.name(), m == mode)) {
					settings.setRateMode(m);
					if (m == ExportSettings.RateMode.CRF) {
						settings.setTargetSizeMb(0);
					}
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}

		if (settings.targetSizeMb() > 0) {
			ImGui.beginDisabled(true);
			ImGui.textColored(ImGuiTheme.TEXT_DIM, "Auto bitrate (<= " + settings.targetSizeMb() + " MB)");
			ImGui.endDisabled();
		} else if (settings.rateMode() == ExportSettings.RateMode.CRF) {
			int[] crf = {settings.crf()};
			if (ImGuiTheme.thinSliderInt("##crf", crf, 0, 35, colW)) {
				settings.setCrf(crf[0]);
				settings.setPresetId("custom");
			}
			ImGuiTheme.tooltip(crf[0] == 0 ? "CRF 0 (Lossless)" : "CRF " + crf[0]);
		} else {
			int[] mbps = {Math.max(2, settings.bitrateKbps() / 1000)};
			if (ImGuiTheme.thinSliderInt("##bitrate", mbps, 2, 100, colW)) {
				settings.setBitrateKbps(mbps[0] * 1000);
				settings.setPresetId("custom");
			}
			ImGuiTheme.tooltip(mbps[0] + " Mbps");
		}
		ImGui.endGroup();

		ImGui.sameLine(0.0f, colGap);
		ImGui.beginGroup();
		if (ImGuiTheme.beginModernCombo("##encoder", "Encoder: " + settings.encoderId(), colW)) {
			for (String enc : encoderChoices) {
				if (ImGui.selectable(enc, enc.equals(settings.encoderId()))) {
					settings.setEncoderId(enc);
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}

		int blurIdx = 0;
		for (int i = 0; i < BLUR_OPTIONS.length; i++) {
			if (BLUR_OPTIONS[i] == settings.motionBlurSamples()) {
				blurIdx = i;
				break;
			}
		}
		if (ImGuiTheme.beginModernCombo("##blur", "Blur: " + BLUR_LABELS[blurIdx], colW)) {
			for (int i = 0; i < BLUR_OPTIONS.length; i++) {
				if (ImGui.selectable(BLUR_LABELS[i], i == blurIdx)) {
					settings.setMotionBlurSamples(BLUR_OPTIONS[i]);
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}
		ImGuiTheme.tooltip("Sub-frame blending for smooth motion blur (2x/4x/8x renders extra frames per output frame)");

		int aspectIdx = 0;
		for (int i = 0; i < ASPECT_VALUES.length; i++) {
			if (ASPECT_VALUES[i].equals(settings.aspectCrop())) {
				aspectIdx = i;
				break;
			}
		}
		if (ImGuiTheme.beginModernCombo("##aspect", "Aspect: " + ASPECT_LABELS[aspectIdx], colW)) {
			for (int i = 0; i < ASPECT_VALUES.length; i++) {
				if (ImGui.selectable(ASPECT_LABELS[i], i == aspectIdx)) {
					settings.setAspectCrop(ASPECT_VALUES[i]);
					EnvironmentOverride.setAspectGuide(ASPECT_VALUES[i]);
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}

		int sizeIdx = 0;
		for (int i = 0; i < TARGET_SIZE_VALUES.length; i++) {
			if (TARGET_SIZE_VALUES[i] == settings.targetSizeMb()) {
				sizeIdx = i;
				break;
			}
		}
		if (ImGuiTheme.beginModernCombo("##target_mb", "Target Size: " + TARGET_SIZE_LABELS[sizeIdx], colW)) {
			for (int i = 0; i < TARGET_SIZE_VALUES.length; i++) {
				if (ImGui.selectable(TARGET_SIZE_LABELS[i], i == sizeIdx)) {
					settings.setTargetSizeMb(TARGET_SIZE_VALUES[i]);
					if (TARGET_SIZE_VALUES[i] > 0) {
						settings.setRateMode(ExportSettings.RateMode.VBR);
					}
					settings.setPresetId("custom");
				}
			}
			ImGuiTheme.endModernCombo();
		}

		boolean mp4 = "mp4".equals(settings.container());
		ImGui.beginDisabled(!mp4);
		ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
		if (ImGui.beginChild("##mp4_opts", colW, 56.0f, false, ImGuiWindowFlags.NoScrollbar)) {
			boolean fs = ImGuiTheme.miniSwitch("##faststart", "MP4 FastStart", settings.fastStart());
			if (fs != settings.fastStart()) {
				settings.setFastStart(fs);
				settings.setPresetId("custom");
			}
			boolean frag = ImGuiTheme.miniSwitch("##frag", "Streaming Frag", settings.fragmentedPreview());
			if (frag != settings.fragmentedPreview()) {
				settings.setFragmentedPreview(frag);
				settings.setPresetId("custom");
			}
		}
		ImGui.endChild();
		ImGui.popStyleColor();
		ImGui.endDisabled();

		ExportPresets.Preset lossless = ExportPresets.findPreset("lossless");
		boolean losslessActive = "lossless".equals(settings.presetId());
		if (ImGuiTheme.chromeButton("##pre_lossless", null, "Lossless MKV Preset", colW, 28.0f,
				losslessActive ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE) && lossless != null) {
			applyPreset(lossless);
		}
		ImGui.endGroup();

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		float applyW = 74.0f;
		float getW = 118.0f;
		float pathW = Math.max(80.0f, availW - applyW - getW - 14.0f);
		ImGui.setNextItemWidth(pathW);
		ImGui.inputTextWithHint("##ffmpeg_path", "FFmpeg folder or executable path...", ffmpegPathBuf);
		ImGui.sameLine(0.0f, 7.0f);
		if (ImGuiTheme.chromeButton("##ff_apply", null, "Apply", applyW, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
			applyManualFfmpeg();
		}
		ImGui.sameLine(0.0f, 7.0f);
		ImGui.beginDisabled(downloading || !FfmpegManager.downloadSpecForCurrentOs().supported());
		if (ImGuiTheme.chromeButton("##ff_dl", null, downloading ? "Getting..." : "Install FFmpeg", getW, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
			confirmDownloadModal = true;
		}
		ImGui.endDisabled();
	}

	private void buildConfirmDownloadModal(float dw, float dh) {
		float w = 460.0f;
		float h = 186.0f;
		ImGui.setNextWindowPos((dw - w) * 0.5f, (dh - h) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(w, h, ImGuiCond.Always);
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoScrollbar;
		ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.WindowBg, ImGuiTheme.BG_PANEL_SOLID);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		boolean closeModal = false;
		if (ImGui.begin("##confirm_ff_dl", flags)) {
			ImGuiTheme.drawWindowShadow();
			closeModal = ImGuiTheme.windowHeader("##ff_dl_hdr", "export", "Download FFmpeg?", 36.0f);
			ImGui.setCursorPos(16.0f, 52.0f);
			ImGui.pushTextWrapPos(w - 16.0f);
			ImGui.textColored(ImGuiTheme.TEXT_DIM,
					"Moment will download FFmpeg into moment/ffmpeg/ so you can export videos directly without installing it system-wide.");
			ImGui.popTextWrapPos();
			float bw = (w - 40.0f) * 0.5f;
			ImGui.setCursorPos(16.0f, h - 44.0f);
			if (ImGuiTheme.chromeButton("##ff_cancel", null, "Cancel", bw, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				confirmDownloadModal = false;
			}
			ImGui.sameLine(0.0f, 8.0f);
			if (ImGuiTheme.chromeButton("##ff_confirm", null, "Download & Install", bw, 30.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
				confirmDownloadModal = false;
				startDownloadFfmpeg();
			}
		}
		ImGui.end();
		ImGui.popStyleColor(2);
		ImGui.popStyleVar();
		if (closeModal) {
			confirmDownloadModal = false;
		}
	}

	private long effectiveDurationMs() {
		if (project != null && durationMs > 0) {
			long out = project.effectiveOutMs(durationMs);
			return Math.max(0L, out - Math.max(0L, project.trimInMs()));
		}
		return Math.max(0L, durationMs);
	}

	private static String presetCardTitle(String id) {
		return switch (id) {
			case "youtube_1080p60" -> "1080p60";
			case "smooth_1080p60" -> "1080p60 Smooth";
			case "youtube_1440p60" -> "1440p60";
			case "high_fps_1080p240" -> "1080p240";
			case "youtube_4k60" -> "4K60";
			case "discord_10mb" -> "Discord 10MB";
			case "discord_25mb" -> "Discord 25MB";
			case "discord_50mb" -> "Discord 50MB";
			case "fast_preview" -> "Fast Preview";
			default -> id;
		};
	}
}
