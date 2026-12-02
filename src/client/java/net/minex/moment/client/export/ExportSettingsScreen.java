package net.minex.moment.client.export;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minex.moment.client.replay.ReplayProject;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import net.minex.moment.client.ui.widget.StudioButton;
import net.minex.moment.client.ui.widget.StudioCheckbox;
import net.minex.moment.client.ui.widget.StudioSlider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Video export settings dialog with presets, summary card, HUD toggle, and advanced drawer.
 */
public final class ExportSettingsScreen extends Screen {
	private static final int[][] RESOLUTIONS = {
			{0, 0},
			{1280, 720},
			{1920, 1080},
			{2560, 1440},
			{3840, 2160}
	};
	private static final int[] FPS_OPTIONS = {24, 30, 60, 120};
	private static final String[] SIMPLE_PRESETS = {
			"youtube_1080p60",
			"youtube_1440p60",
			"youtube_4k60",
			"fast_preview"
	};

	private final Screen parent;
	private final Path replayFile;
	private final long durationMs;
	private final ReplayProject project;
	private final ExportSettings settings;

	private FfmpegManager.Status ffmpegStatus;
	private EncoderProber.ProbeResult probeResult;
	private List<String> encoderChoices = List.of("auto", "libx264");
	private boolean showAdvanced;
	private boolean confirmDownloadModal;

	private StudioButton resolutionButton;
	private StudioButton fpsButton;
	private StudioButton containerButton;
	private StudioButton rateModeButton;
	private StudioButton encoderButton;
	private StudioButton startButton;
	private StudioButton downloadButton;
	private TextFieldWidget ffmpegPathField;

	private int panelLeft;
	private int panelTop;
	private int panelW;
	private int panelH;
	private int summaryY;
	private int summaryH;
	private int advBoxY;
	private int advBoxH;
	private int ffInputX;
	private int ffInputY;
	private int ffInputW;

	private volatile boolean downloading;
	private volatile String downloadMessage = "";
	private volatile double downloadProgress;
	private String statusNote = "";

	public ExportSettingsScreen(Screen parent, Path replayFile, long durationMs, ReplayProject project) {
		super(Text.translatableWithFallback("moment.export.settings.title", "Export Video"));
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

	@Override
	protected void init() {
		if (confirmDownloadModal) {
			initConfirmDownloadModal();
			return;
		}

		panelW = Math.min(460, this.width - Theme.S6);
		int contentW = panelW - Theme.S5 * 2;
		boolean compact = this.height < 360;
		int rowH = compact ? 18 : Theme.CONTROL_H;
		int gap = compact ? Theme.S2 : Theme.S3;

		summaryH = 68;
		int headerH = Theme.S4 + 22 + gap;
		int presetH = rowH + gap;
		int hudRowH = rowH + gap;
		int ctaH = rowH + gap;
		int footerH = rowH + Theme.S4;

		advBoxH = showAdvanced ? ((rowH + Theme.S2) * 5 + Theme.S3 + rowH + Theme.S4 * 2) : 0;
		int advBlockH = showAdvanced ? (advBoxH + gap) : 0;

		panelH = headerH + presetH + summaryH + gap + hudRowH + ctaH + advBlockH + footerH;
		panelLeft = (this.width - panelW) / 2;
		panelTop = Math.max(Theme.S2, (this.height - panelH) / 2);

		int contentX = panelLeft + Theme.S5;
		int y = panelTop + headerH;

		int pGap = Theme.S2;
		int presetW = (contentW - pGap * (SIMPLE_PRESETS.length - 1)) / SIMPLE_PRESETS.length;
		for (int i = 0; i < SIMPLE_PRESETS.length; i++) {
			String presetId = SIMPLE_PRESETS[i];
			ExportPresets.Preset p = ExportPresets.findPreset(presetId);
			if (p == null) {
				continue;
			}
			boolean active = presetId.equals(settings.presetId());
			StudioButton btn = new StudioButton(
					contentX + i * (presetW + pGap), y, presetW, rowH,
					Text.literal(presetCardTitle(presetId)),
					StudioButton.Style.DEFAULT,
					() -> applyPreset(p)
			).withActive(active).withTooltipText(p.description());
			addDrawableChild(btn);
		}
		y += presetH;

		summaryY = y;
		y += summaryH + gap;

		addDrawableChild(new StudioCheckbox(
				contentX, y, contentW, rowH,
				Text.literal(hudCheckboxLabel()),
				settings.includeHud(),
				checked -> settings.setIncludeHud(checked)
		));
		y += hudRowH;

		int advW = 128;
		int exportW = contentW - advW - Theme.S3;
		boolean canOfferDownload = !ffmpegStatus.installed() && FfmpegManager.downloadSpecForCurrentOs().supported();
		if (canOfferDownload) {
			int half = (exportW - Theme.S2) / 2;
			startButton = addDrawableChild(new StudioButton(
					contentX, y, half, rowH,
					Text.translatableWithFallback("moment.export.start_render", "Export Video"),
					StudioButton.Style.PRIMARY,
					this::startExport
			));
			downloadButton = addDrawableChild(new StudioButton(
					contentX + half + Theme.S2, y, exportW - half - Theme.S2, rowH,
					downloadButtonLabel(),
					StudioButton.Style.DEFAULT,
					this::promptDownloadFfmpeg
			));
		} else {
			startButton = addDrawableChild(new StudioButton(
					contentX, y, exportW, rowH,
					Text.translatableWithFallback("moment.export.start_render", "Export Video"),
					StudioButton.Style.PRIMARY,
					this::startExport
			));
			downloadButton = null;
		}

		addDrawableChild(new StudioButton(
				contentX + exportW + Theme.S3, y, advW, rowH,
				Text.literal(showAdvanced ? "Advanced v" : "Advanced >"),
				StudioButton.Style.GHOST,
				() -> {
					showAdvanced = !showAdvanced;
					clearAndInit();
				}
		));
		y += ctaH;

		if (showAdvanced) {
			advBoxY = y;
			int innerX = contentX + Theme.S3;
			int innerW = contentW - Theme.S3 * 2;
			int colW = (innerW - Theme.S3) / 2;
			int rightX = innerX + colW + Theme.S3;
			int advY = advBoxY + Theme.S4 + 8;
			int advStep = rowH + Theme.S2;

			resolutionButton = addDrawableChild(new StudioButton(
					innerX, advY, colW, rowH, resolutionLabel(), StudioButton.Style.DEFAULT, this::cycleResolution));
			fpsButton = addDrawableChild(new StudioButton(
					innerX, advY + advStep, colW, rowH, fpsLabel(), StudioButton.Style.DEFAULT, this::cycleFps));
			containerButton = addDrawableChild(new StudioButton(
					innerX, advY + advStep * 2, colW, rowH, containerLabel(), StudioButton.Style.DEFAULT, this::toggleContainer));
			rateModeButton = addDrawableChild(new StudioButton(
					innerX, advY + advStep * 3, colW, rowH, rateModeLabel(), StudioButton.Style.DEFAULT, this::cycleRateMode));

			if (settings.rateMode() == ExportSettings.RateMode.CRF) {
				addDrawableChild(new StudioSlider(
						innerX, advY + advStep * 4, colW, rowH,
						"Quality CRF", 0.0, 35.0, settings.crf(),
						v -> {
							int crf = (int) Math.round(v);
							return crf == 0 ? "0 (Lossless)" : String.valueOf(crf);
						},
						v -> {
							settings.setPresetId("custom");
							settings.setCrf((int) Math.round(v));
						}
				).withStep(1.0).withDefaultValue(18.0));
			} else {
				addDrawableChild(new StudioSlider(
						innerX, advY + advStep * 4, colW, rowH,
						"Bitrate", 2.0, 100.0, settings.bitrateKbps() / 1000.0,
						v -> Math.round(v) + " Mbps",
						v -> {
							settings.setPresetId("custom");
							settings.setBitrateKbps((int) Math.round(v) * 1000);
						}
				).withStep(1.0).withDefaultValue(18.0));
			}

			encoderButton = addDrawableChild(new StudioButton(
					rightX, advY, colW, rowH, encoderLabel(), StudioButton.Style.DEFAULT, this::cycleEncoder));
			boolean mp4 = "mp4".equals(settings.container());
			StudioCheckbox fastStartBox = new StudioCheckbox(
					rightX, advY + advStep, colW, rowH,
					Text.literal("MP4 FastStart"), settings.fastStart(),
					v -> {
						settings.setFastStart(v);
						settings.setPresetId("custom");
					}
			);
			fastStartBox.active = mp4;
			addDrawableChild(fastStartBox);
			StudioCheckbox fragBox = new StudioCheckbox(
					rightX, advY + advStep * 2, colW, rowH,
					Text.literal("Streaming Frag"), settings.fragmentedPreview(),
					v -> {
						settings.setFragmentedPreview(v);
						settings.setPresetId("custom");
					}
			);
			fragBox.active = mp4;
			addDrawableChild(fragBox);

			ExportPresets.Preset lossless = ExportPresets.findPreset("lossless");
			boolean losslessActive = "lossless".equals(settings.presetId());
			addDrawableChild(new StudioButton(
					rightX, advY + advStep * 4, colW, rowH,
					Text.literal("Lossless MKV Preset"),
					StudioButton.Style.DEFAULT,
					() -> {
						if (lossless != null) {
							applyPreset(lossless);
						}
					}
			).withActive(losslessActive));

			ffInputY = advY + advStep * 5 + Theme.S2;
			ffInputX = innerX;
			int btnApplyW = 54;
			int btnGetW = 76;
			ffInputW = innerW - btnApplyW - btnGetW - Theme.S2 * 2;

			ffmpegPathField = new TextFieldWidget(
					this.textRenderer, ffInputX + Theme.S2, ffInputY + (rowH - 9) / 2,
					ffInputW - Theme.S3, 12,
					Text.translatableWithFallback("moment.export.ffmpeg.path", "FFmpeg Path")
			);
			ffmpegPathField.setDrawsBackground(false);
			ffmpegPathField.setTextShadow(false);
			ffmpegPathField.setEditableColor(Theme.p().text());
			ffmpegPathField.setMaxLength(512);
			ffmpegPathField.setPlaceholder(Text.literal("Paste FFmpeg folder or executable path..."));
			String savedCustom = FfmpegManager.loadCustomPath();
			if (!savedCustom.isEmpty()) {
				ffmpegPathField.setText(savedCustom);
			}
			addDrawableChild(ffmpegPathField);

			addDrawableChild(new StudioButton(
					ffInputX + ffInputW + Theme.S2, ffInputY, btnApplyW, rowH,
					Text.translatableWithFallback("moment.export.ffmpeg.apply", "Apply"),
					StudioButton.Style.DEFAULT, this::applyManualFfmpeg
			));
			downloadButton = addDrawableChild(new StudioButton(
					ffInputX + ffInputW + btnApplyW + Theme.S2 * 2, ffInputY, btnGetW, rowH,
					downloadButtonLabel(), StudioButton.Style.DEFAULT, this::promptDownloadFfmpeg
			));
			y += advBlockH;
		} else {
			resolutionButton = null;
			fpsButton = null;
			containerButton = null;
			rateModeButton = null;
			encoderButton = null;
			ffmpegPathField = null;
		}

		int footerGap = Theme.S3;
		int footerBtnW = (contentW - footerGap) / 2;
		addDrawableChild(new StudioButton(
				contentX, y, footerBtnW, rowH,
				Text.translatableWithFallback("moment.export.open_renders", "Open Renders"),
				StudioButton.Style.GHOST,
				this::openRendersFolder
		));
		addDrawableChild(new StudioButton(
				contentX + footerBtnW + footerGap, y, footerBtnW, rowH,
				Text.translatableWithFallback("moment.render.back", "Back"),
				StudioButton.Style.DEFAULT,
				this::close
		));

		refreshFfmpegAndEncoders();
		updateWidgetStates();
	}

	private void initConfirmDownloadModal() {
		int modalW = Math.min(340, this.width - Theme.S6);
		int modalH = 132;
		int left = (this.width - modalW) / 2;
		int top = (this.height - modalH) / 2;
		int btnY = top + modalH - Theme.S4 - Theme.CONTROL_H;
		int gap = Theme.S3;
		int btnW = (modalW - Theme.S5 * 2 - gap) / 2;

		addDrawableChild(new StudioButton(
				left + Theme.S5, btnY, btnW, Theme.CONTROL_H,
				Text.literal("Cancel"), StudioButton.Style.DEFAULT,
				() -> {
					confirmDownloadModal = false;
					clearAndInit();
				}
		));
		addDrawableChild(new StudioButton(
				left + Theme.S5 + btnW + gap, btnY, btnW, Theme.CONTROL_H,
				Text.literal("Download & Install"), StudioButton.Style.PRIMARY,
				() -> {
					confirmDownloadModal = false;
					clearAndInit();
					startDownloadFfmpeg();
				}
		));
	}

	private void refreshFfmpegAndEncoders() {
		ffmpegStatus = FfmpegManager.status();
		if (!ffmpegStatus.installed()) {
			encoderChoices = List.of("auto", "libx264");
			updateWidgetStates();
			return;
		}
		EncoderProber.ProbeResult cached = EncoderProber.cachedResult();
		if (cached != null && ffmpegStatus.executable().equals(cached.ffmpegExecutable())) {
			applyProbeResult(cached);
			return;
		}
		EncoderProber.probeAsync(ffmpegStatus.executable()).thenAccept(result -> {
			if (this.client != null) {
				this.client.execute(() -> {
					if (this.client.currentScreen == this) {
						applyProbeResult(result);
					}
				});
			}
		});
	}

	private void applyProbeResult(EncoderProber.ProbeResult result) {
		this.probeResult = result;
		List<String> list = new ArrayList<>();
		list.add("auto");
		for (EncoderProber.EncoderSpec spec : result.availableEncoders()) {
			list.add(spec.id());
		}
		if (!list.contains("libx264")) {
			list.add("libx264");
		}
		this.encoderChoices = list;
		if (encoderButton != null) {
			encoderButton.setMessage(encoderLabel());
		}
		updateWidgetStates();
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
		settings.save();
		clearAndInit();
	}

	private void cycleResolution() {
		int idx = 0;
		for (int i = 0; i < RESOLUTIONS.length; i++) {
			if (RESOLUTIONS[i][0] == settings.width() && RESOLUTIONS[i][1] == settings.height()) {
				idx = i;
				break;
			}
		}
		int next = (idx + 1) % RESOLUTIONS.length;
		settings.setWidth(RESOLUTIONS[next][0]);
		settings.setHeight(RESOLUTIONS[next][1]);
		settings.setPresetId("custom");
		resolutionButton.setMessage(resolutionLabel());
	}

	private void cycleFps() {
		int idx = 0;
		for (int i = 0; i < FPS_OPTIONS.length; i++) {
			if (FPS_OPTIONS[i] == settings.fps()) {
				idx = i;
				break;
			}
		}
		settings.setFps(FPS_OPTIONS[(idx + 1) % FPS_OPTIONS.length]);
		settings.setPresetId("custom");
		fpsButton.setMessage(fpsLabel());
	}

	private void toggleContainer() {
		settings.setContainer("mp4".equals(settings.container()) ? "mkv" : "mp4");
		settings.setPresetId("custom");
		clearAndInit();
	}

	private void cycleRateMode() {
		ExportSettings.RateMode[] modes = ExportSettings.RateMode.values();
		int next = (settings.rateMode().ordinal() + 1) % modes.length;
		settings.setRateMode(modes[next]);
		settings.setPresetId("custom");
		clearAndInit();
	}

	private void cycleEncoder() {
		if (encoderChoices.isEmpty()) {
			return;
		}
		int idx = encoderChoices.indexOf(settings.encoderId());
		String next = encoderChoices.get((idx + 1) % encoderChoices.size());
		settings.setEncoderId(next);
		settings.setPresetId("custom");
		encoderButton.setMessage(encoderLabel());
	}

	private void applyManualFfmpeg() {
		String raw = ffmpegPathField == null ? "" : ffmpegPathField.getText();
		ffmpegStatus = FfmpegManager.setCustomPath(raw);
		statusNote = ffmpegStatus.installed()
				? "Using FFmpeg " + ffmpegStatus.versionText()
				: "No working FFmpeg found at path";
		refreshFfmpegAndEncoders();
		updateWidgetStates();
	}

	private void promptDownloadFfmpeg() {
		if (downloading || this.client == null) {
			return;
		}
		FfmpegManager.DownloadSpec spec = FfmpegManager.downloadSpecForCurrentOs();
		if (!spec.supported()) {
			statusNote = "Manual FFmpeg install required on this OS.";
			return;
		}
		confirmDownloadModal = true;
		clearAndInit();
	}

	private void startDownloadFfmpeg() {
		downloading = true;
		downloadMessage = "Starting download...";
		downloadProgress = 0.02;
		updateWidgetStates();
		FfmpegManager.downloadAndInstall((msg, pct) -> {
			downloadMessage = msg;
			downloadProgress = pct;
		}).whenComplete((status, err) -> {
			if (this.client == null) {
				return;
			}
			this.client.execute(() -> {
				downloading = false;
				if (err != null) {
					Throwable cause = err.getCause() != null ? err.getCause() : err;
					statusNote = "Download failed: " + cause.getMessage();
				} else {
					ffmpegStatus = status;
					statusNote = "Installed FFmpeg " + status.versionText();
					refreshFfmpegAndEncoders();
				}
				clearAndInit();
			});
		});
	}

	private void startExport() {
		if (this.client == null || replayFile == null || !ffmpegStatus.installed()) {
			return;
		}
		settings.save();
		Path out = ReplayExporter.start(this.client, replayFile, settings);
		if (out != null) {
			this.client.setScreen(null);
		} else {
			statusNote = "Could not start export (check logs)";
		}
	}

	private void openRendersFolder() {
		if (this.client == null) {
			return;
		}
		Path dir = this.client.runDirectory.toPath().resolve("moment").resolve("renders");
		try {
			Files.createDirectories(dir);
		} catch (Exception ignored) {
			// best effort
		}
		Util.getOperatingSystem().open(dir.toFile());
	}

	private void updateWidgetStates() {
		if (startButton != null) {
			boolean ready = ffmpegStatus != null && ffmpegStatus.installed() && !downloading
					&& !ReplayExporter.isRunning() && replayFile != null;
			startButton.active = ready;
		}
		if (downloadButton != null) {
			downloadButton.active = !downloading && FfmpegManager.downloadSpecForCurrentOs().supported();
			downloadButton.setMessage(downloadButtonLabel());
		}
	}

	@Override
	public void close() {
		if (confirmDownloadModal) {
			confirmDownloadModal = false;
			clearAndInit();
			return;
		}
		settings.save();
		if (this.client != null) {
			this.client.setScreen(parent);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();

		if (confirmDownloadModal) {
			renderConfirmModal(context, mouseX, mouseY, deltaTicks, p);
			return;
		}

		StudioDraw.drawCardWithShadow(context, panelLeft, panelTop, panelW, panelH, p.surface0(), p.borderStrong());

		int contentX = panelLeft + Theme.S5;
		int contentW = panelW - Theme.S5 * 2;

		// Header
		StudioDraw.drawVectorIcon(context, "export", contentX, panelTop + Theme.S4 + 2, 10, p.accent());
		StudioDraw.drawText(context, this.textRenderer, this.title, contentX + 15, panelTop + Theme.S4 + 2, p.text());
		String titleSub = project != null && !project.displayName().isBlank()
				? project.displayName()
				: (replayFile == null ? "" : replayFile.getFileName().toString());
		String fittedSub = TextFit.ellipsize(titleSub, contentW - 15, this.textRenderer::getWidth);
		StudioDraw.drawText(context, this.textRenderer, fittedSub, contentX + 15, panelTop + Theme.S4 + 13, p.textDim());

		// Summary card
		StudioDraw.drawCard(context, contentX, summaryY, contentW, summaryH, p.surface1(), p.border());
		StudioDraw.drawSectionHeader(context, this.textRenderer, "Summary",
				contentX + Theme.S3, summaryY + Theme.S2, contentW - Theme.S3 * 2);

		int rowX = contentX + Theme.S3;
		int rowY = summaryY + 18;
		drawSummaryRow(context, rowX, rowY, contentW - Theme.S3 * 2, "Output", summarizeClips(), p.text(), p);
		drawSummaryRow(context, rowX, rowY + 12, contentW - Theme.S3 * 2, "Visuals", summarizeEffects(), p.text(), p);
		drawSummaryRow(context, rowX, rowY + 24, contentW - Theme.S3 * 2, "Audio", summarizeMusic(), p.text(), p);
		boolean ffOk = ffmpegStatus != null && ffmpegStatus.installed();
		drawSummaryRow(context, rowX, rowY + 36, contentW - Theme.S3 * 2, "Encoder", summarizeEncoder(),
				ffOk ? p.success() : p.danger(), p);

		if (showAdvanced) {
			StudioDraw.drawCard(context, contentX, advBoxY, contentW, advBoxH, p.surface1(), p.border());
			StudioDraw.drawSectionHeader(context, this.textRenderer, "Advanced Options",
					contentX + Theme.S3, advBoxY + Theme.S2, contentW - Theme.S3 * 2);

			if (ffmpegPathField != null) {
				int boxH = this.height < 360 ? 18 : Theme.CONTROL_H;
				int border = ffmpegPathField.isFocused() ? p.accent() : p.border();
				StudioDraw.drawControl(context, ffInputX, ffInputY, ffInputW, boxH, p.surface0(), border);
			}
		}

		super.render(context, mouseX, mouseY, deltaTicks);

		if (downloading) {
			int dlW = Math.min(280, contentW);
			int dlX = panelLeft + (panelW - dlW) / 2;
			int dlY = panelTop + panelH + Theme.S2;
			if (dlY + 16 <= this.height) {
				StudioDraw.drawText(context, this.textRenderer, downloadMessage, dlX, dlY, p.accentHover());
				StudioDraw.drawRoundedRect(context, dlX, dlY + 11, dlW, 4, 2, p.surface3());
				int fill = (int) Math.round(dlW * Math.max(0.0, Math.min(1.0, downloadProgress)));
				if (fill >= 4) {
					StudioDraw.drawRoundedRect(context, dlX, dlY + 11, fill, 4, 2, p.accent());
				} else if (fill > 0) {
					context.fill(dlX, dlY + 11, dlX + fill, dlY + 15, p.accent());
				}
			}
		} else if (!statusNote.isEmpty()) {
			int noteY = Math.min(this.height - 12, panelTop + panelH + Theme.S2);
			StudioDraw.drawCenteredText(context, this.textRenderer, statusNote, this.width / 2, noteY, p.warning());
		}
	}

	private void renderConfirmModal(DrawContext context, int mouseX, int mouseY, float deltaTicks, Palette p) {
		int modalW = Math.min(340, this.width - Theme.S6);
		int modalH = 132;
		int left = (this.width - modalW) / 2;
		int top = (this.height - modalH) / 2;
		int innerW = modalW - Theme.S5 * 2;

		context.fill(0, 0, this.width, this.height, p.scrim());
		StudioDraw.drawCardWithShadow(context, left, top, modalW, modalH, p.surface0(), p.borderStrong());

		super.render(context, mouseX, mouseY, deltaTicks);

		FfmpegManager.DownloadSpec spec = FfmpegManager.downloadSpecForCurrentOs();
		int x = left + Theme.S5;
		StudioDraw.drawText(context, this.textRenderer, "Download FFmpeg?", x, top + Theme.S4, p.text());
		StudioDraw.drawText(context, this.textRenderer,
				TextFit.ellipsize(spec.sourceName() + " (" + spec.estimatedSize() + ")", innerW, this.textRenderer::getWidth),
				x, top + Theme.S4 + 16, p.textDim());
		StudioDraw.drawText(context, this.textRenderer,
				TextFit.ellipsize("URL: " + spec.url(), innerW, this.textRenderer::getWidth),
				x, top + Theme.S4 + 32, p.textDim());
		StudioDraw.drawText(context, this.textRenderer,
				TextFit.ellipsize("Target: " + FfmpegManager.managedBinDir(), innerW, this.textRenderer::getWidth),
				x, top + Theme.S4 + 46, p.textDim());
	}

	private void drawSummaryRow(
			DrawContext context,
			int x,
			int y,
			int w,
			String label,
			String value,
			int valueColor,
			Palette p
	) {
		StudioDraw.drawText(context, this.textRenderer, label, x, y, p.textDim());
		int labelPad = 52;
		String fitted = TextFit.ellipsize(value, Math.max(20, w - labelPad), this.textRenderer::getWidth);
		StudioDraw.drawRightText(context, this.textRenderer, fitted, x + w, y, valueColor);
	}

	private String hudCheckboxLabel() {
		if (project != null && settings.includeHud()
				&& (!project.showHud() || !project.showChat() || !project.showBossBar() || !project.showScoreboard())) {
			return "Capture HUD & GUIs (Custom Studio HUD)";
		}
		return "Capture HUD & GUIs";
	}

	private String summarizeClips() {
		String res = settings.width() > 0 && settings.height() > 0
				? settings.width() + "x" + settings.height() : "Window";
		if (project != null && durationMs > 0) {
			List<ReplayProject.ClipSegment> segs = project.exportSegments(durationMs);
			long totalFrames = ReplayExporter.estimateTotalFrames(segs, settings.fps());
			double outSec = totalFrames / (double) settings.fps();
			String clipWord = segs.size() == 1 ? "clip" : "clips";
			return String.format(Locale.ROOT, "%s @ %dfps %s  ·  %d %s (%.1fs)",
					res, settings.fps(), settings.container().toUpperCase(Locale.ROOT), segs.size(), clipWord, outSec);
		}
		long endMs = settings.outMs() > settings.inMs() ? settings.outMs() : durationMs;
		double sec = endMs > 0 ? Math.max(0L, endMs - settings.inMs()) / 1000.0 : 0.0;
		return sec > 0.0
				? String.format(Locale.ROOT, "%s @ %dfps %s  ·  %.1fs",
				res, settings.fps(), settings.container().toUpperCase(Locale.ROOT), sec)
				: String.format(Locale.ROOT, "%s @ %dfps %s",
				res, settings.fps(), settings.container().toUpperCase(Locale.ROOT));
	}

	private String summarizeEffects() {
		if (project == null) {
			return settings.includeHud() ? "Default (With HUD)" : "Clean";
		}
		List<String> active = new ArrayList<>();
		ReplayProject.VisualEffects fx = project.effects();
		if (fx != null && fx.cameraShake() > 0.01f) {
			active.add("Shake");
		}
		return active.isEmpty() ? "Vanilla" : String.join(", ", active);
	}

	private String summarizeMusic() {
		int gamePct = project == null ? 100 : Math.round(project.gameAudioVolume() * 100.0f);
		String gameText = gamePct <= 0 ? "Game Muted" : String.format(Locale.ROOT, "Game %d%%", gamePct);
		ReplayProject.AudioTrack audio = project == null ? null : project.audioTrack();
		if (audio == null || audio.filePath() == null || audio.filePath().isBlank()) {
			return gameText + "  ·  Music None";
		}
		String fileName = Path.of(audio.filePath()).getFileName().toString();
		int pct = Math.round(audio.volume() * 100.0f);
		return String.format(Locale.ROOT, "%s  ·  %s (%d%%)", gameText, fileName, pct);
	}

	private String summarizeEncoder() {
		if (ffmpegStatus == null || !ffmpegStatus.installed()) {
			return "FFmpeg missing (click Get FFmpeg)";
		}
		String enc = EncoderProber.resolveEncoder(settings, probeResult);
		return friendlyEncoderName(enc);
	}

	private static String friendlyEncoderName(String enc) {
		return switch (enc) {
			case "h264_nvenc" -> "NVIDIA NVENC (Hardware)";
			case "hevc_nvenc" -> "NVIDIA NVENC HEVC (Hardware)";
			case "h264_amf" -> "AMD AMF (Hardware)";
			case "hevc_amf" -> "AMD AMF HEVC (Hardware)";
			case "h264_qsv" -> "Intel QSV (Hardware)";
			case "hevc_qsv" -> "Intel QSV HEVC (Hardware)";
			case "h264_videotoolbox" -> "Apple VideoToolbox (Hardware)";
			case "hevc_videotoolbox" -> "Apple VideoToolbox HEVC (Hardware)";
			case "libx265" -> "CPU x265 (HEVC)";
			case "libsvtav1" -> "CPU SVT-AV1";
			default -> "CPU x264";
		};
	}

	private static String presetCardTitle(String id) {
		return switch (id) {
			case "youtube_1080p60" -> "1080p60";
			case "youtube_1440p60" -> "1440p60";
			case "youtube_4k60" -> "4K60";
			case "fast_preview" -> "Fast Preview";
			default -> id;
		};
	}

	private Text resolutionLabel() {
		if (settings.width() <= 0 || settings.height() <= 0) {
			return Text.literal("Resolution: Window");
		}
		return Text.literal("Resolution: " + settings.width() + "x" + settings.height());
	}

	private Text fpsLabel() {
		return Text.literal("Framerate: " + settings.fps() + " fps");
	}

	private Text containerLabel() {
		return Text.literal("Container: " + settings.container().toUpperCase(Locale.ROOT));
	}

	private Text rateModeLabel() {
		return Text.literal("Rate Control: " + settings.rateMode().name());
	}

	private Text encoderLabel() {
		String id = settings.encoderId();
		if ("auto".equalsIgnoreCase(id)) {
			String resolved = probeResult != null ? EncoderProber.resolveEncoder(settings, probeResult) : "...";
			return Text.literal("Encoder: Auto (" + resolved + ")");
		}
		return Text.literal("Encoder: " + id);
	}

	private Text downloadButtonLabel() {
		if (downloading) {
			return Text.literal("Downloading");
		}
		return Text.literal(ffmpegStatus != null && ffmpegStatus.installed() ? "Reinstall" : "Get FFmpeg");
	}
}
