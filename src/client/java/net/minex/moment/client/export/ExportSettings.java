package net.minex.moment.client.export;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minex.moment.client.replay.ReplayProject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Configuration for an offline video export. */
public final class ExportSettings {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public enum RateMode {
		CRF,
		VBR,
		CBR
	}

	private int width;
	private int height;
	private int fps;
	private String presetId;
	private String encoderId;
	private String container;
	private RateMode rateMode;
	private int crf;
	private int bitrateKbps;
	private long inMs;
	private long outMs;
	private boolean fastStart;
	private boolean fragmentedPreview;
	private Boolean includeHud;
	private Integer motionBlurSamples;
	private Boolean previewRender;
	private Integer targetSizeMb;
	private String aspectCrop;
	private transient ReplayProject project;

	public ExportSettings() {
		this(0, 0, 60, "custom", "auto", "mp4", RateMode.CRF, 18, 18_000, 0L, -1L, true, true, false, true);
	}

	public ExportSettings(
			int width,
			int height,
			int fps,
			String presetId,
			String encoderId,
			String container,
			RateMode rateMode,
			int crf,
			int bitrateKbps,
			long inMs,
			long outMs,
			boolean useCameraPath,
			boolean fastStart,
			boolean fragmentedPreview
	) {
		this(width, height, fps, presetId, encoderId, container, rateMode, crf, bitrateKbps,
				inMs, outMs, useCameraPath, fastStart, fragmentedPreview, true);
	}

	public ExportSettings(
			int width,
			int height,
			int fps,
			String presetId,
			String encoderId,
			String container,
			RateMode rateMode,
			int crf,
			int bitrateKbps,
			long inMs,
			long outMs,
			boolean useCameraPath,
			boolean fastStart,
			boolean fragmentedPreview,
			boolean includeHud
	) {
		this(width, height, fps, presetId, encoderId, container, rateMode, crf, bitrateKbps,
				inMs, outMs, useCameraPath, fastStart, fragmentedPreview, includeHud, 1, true);
	}

	public ExportSettings(
			int width,
			int height,
			int fps,
			String presetId,
			String encoderId,
			String container,
			RateMode rateMode,
			int crf,
			int bitrateKbps,
			long inMs,
			long outMs,
			boolean useCameraPath,
			boolean fastStart,
			boolean fragmentedPreview,
			boolean includeHud,
			int motionBlurSamples
	) {
		this(width, height, fps, presetId, encoderId, container, rateMode, crf, bitrateKbps,
				inMs, outMs, useCameraPath, fastStart, fragmentedPreview, includeHud, motionBlurSamples, true);
	}

	public ExportSettings(
			int width,
			int height,
			int fps,
			String presetId,
			String encoderId,
			String container,
			RateMode rateMode,
			int crf,
			int bitrateKbps,
			long inMs,
			long outMs,
			boolean useCameraPath,
			boolean fastStart,
			boolean fragmentedPreview,
			boolean includeHud,
			int motionBlurSamples,
			boolean previewRender
	) {
		this.width = Math.max(0, width);
		this.height = Math.max(0, height);
		this.fps = Math.max(1, Math.min(360, fps));
		this.presetId = presetId == null || presetId.isBlank() ? "custom" : presetId;
		this.encoderId = encoderId == null || encoderId.isBlank() ? "auto" : encoderId;
		this.container = normalizeContainer(container);
		this.rateMode = rateMode == null ? RateMode.CRF : rateMode;
		this.crf = Math.max(0, Math.min(51, crf));
		this.bitrateKbps = Math.max(300, Math.min(250_000, bitrateKbps));
		this.inMs = Math.max(0L, inMs);
		this.outMs = outMs < 0 ? -1L : outMs;
		this.fastStart = fastStart;
		this.fragmentedPreview = fragmentedPreview;
		this.includeHud = includeHud;
		this.motionBlurSamples = normalizeBlurSamples(motionBlurSamples);
		this.previewRender = previewRender;
	}

	public static ExportSettings defaults() {
		return new ExportSettings(0, 0, 60, "window_60", "auto", "mp4", RateMode.CRF, 18, 18_000, 0L, -1L, true, true, false, true);
	}

	public static ExportSettings loadSaved() {
		Path path = configPath();
		if (!Files.exists(path)) {
			return ExportPresets.youtube1080p60().copy();
		}
		try {
			ExportSettings loaded = GSON.fromJson(Files.readString(path), ExportSettings.class);
			if (loaded == null) {
				return ExportPresets.youtube1080p60().copy();
			}
			return loaded.sanitized();
		} catch (Exception e) {
			LOGGER.warn("could not read export settings from {}", path, e);
			return ExportPresets.youtube1080p60().copy();
		}
	}

	public void save() {
		Path path = configPath();
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, GSON.toJson(this));
		} catch (IOException e) {
			LOGGER.warn("could not save export settings to {}", path, e);
		}
	}

	public ExportSettings sanitized() {
		boolean hud = includeHud == null || includeHud;
		ExportSettings copy = new ExportSettings(
				width, height, fps, presetId, encoderId, container,
				rateMode, crf, bitrateKbps, inMs, outMs, false, fastStart, fragmentedPreview,
				hud, motionBlurSamples(), previewRender()
		);
		copy.targetSizeMb = targetSizeMb();
		copy.aspectCrop = aspectCrop();
		copy.project = this.project;
		return copy;
	}

	public ExportSettings copy() {
		return sanitized();
	}

	public ExportSettings withTrim(long newInMs, long newOutMs) {
		boolean hud = includeHud == null || includeHud;
		ExportSettings copy = new ExportSettings(
				width, height, fps, presetId, encoderId, container,
				rateMode, crf, bitrateKbps, newInMs, newOutMs, false, fastStart, fragmentedPreview,
				hud, motionBlurSamples(), previewRender()
		);
		copy.targetSizeMb = targetSizeMb();
		copy.aspectCrop = aspectCrop();
		copy.project = this.project;
		return copy;
	}

	public ExportSettings withIncludeHud(boolean includeHud) {
		ExportSettings copy = sanitized();
		copy.includeHud = includeHud;
		return copy;
	}

	public ExportSettings withPreviewRender(boolean previewRender) {
		ExportSettings copy = sanitized();
		copy.previewRender = previewRender;
		return copy;
	}

	public ExportSettings withProject(ReplayProject project) {
		ExportSettings copy = sanitized();
		copy.project = project;
		return copy;
	}

	public ReplayProject project() {
		return project;
	}

	public void setProject(ReplayProject project) {
		this.project = project;
	}

	public static Path configPath() {
		Path base;
		try {
			base = FabricLoader.getInstance().getGameDir();
		} catch (Throwable ignored) {
			base = Path.of(".").toAbsolutePath().normalize();
		}
		return base.resolve("moment").resolve("export-settings.json");
	}

	private static String normalizeContainer(String value) {
		if (value == null) {
			return "mp4";
		}
		String lower = value.toLowerCase(Locale.ROOT).trim();
		return "mkv".equals(lower) ? "mkv" : "mp4";
	}

	public int width() {
		return width;
	}

	public void setWidth(int width) {
		this.width = Math.max(0, width);
	}

	public int height() {
		return height;
	}

	public void setHeight(int height) {
		this.height = Math.max(0, height);
	}

	public int fps() {
		return fps;
	}

	public void setFps(int fps) {
		this.fps = Math.max(1, Math.min(360, fps));
	}

	public int motionBlurSamples() {
		return normalizeBlurSamples(motionBlurSamples == null ? 1 : motionBlurSamples);
	}

	public void setMotionBlurSamples(int samples) {
		this.motionBlurSamples = normalizeBlurSamples(samples);
	}

	private static int normalizeBlurSamples(int samples) {
		if (samples >= 8) {
			return 8;
		}
		if (samples >= 4) {
			return 4;
		}
		if (samples >= 2) {
			return 2;
		}
		return 1;
	}

	public String presetId() {
		return presetId;
	}

	public void setPresetId(String presetId) {
		this.presetId = presetId == null || presetId.isBlank() ? "custom" : presetId;
	}

	public String encoderId() {
		return encoderId;
	}

	public void setEncoderId(String encoderId) {
		this.encoderId = encoderId == null || encoderId.isBlank() ? "auto" : encoderId;
	}

	public String container() {
		return container;
	}

	public void setContainer(String container) {
		this.container = normalizeContainer(container);
	}

	public RateMode rateMode() {
		return rateMode;
	}

	public void setRateMode(RateMode rateMode) {
		this.rateMode = rateMode == null ? RateMode.CRF : rateMode;
	}

	public int crf() {
		return crf;
	}

	public void setCrf(int crf) {
		this.crf = Math.max(0, Math.min(51, crf));
	}

	public int bitrateKbps() {
		return bitrateKbps;
	}

	public void setBitrateKbps(int bitrateKbps) {
		this.bitrateKbps = Math.max(300, Math.min(250_000, bitrateKbps));
	}

	public long inMs() {
		return inMs;
	}

	public void setInMs(long inMs) {
		this.inMs = Math.max(0L, inMs);
	}

	public long outMs() {
		return outMs;
	}

	public void setOutMs(long outMs) {
		this.outMs = outMs < 0 ? -1L : outMs;
	}

	public boolean fastStart() {
		return fastStart;
	}

	public void setFastStart(boolean fastStart) {
		this.fastStart = fastStart;
	}

	public boolean fragmentedPreview() {
		return fragmentedPreview;
	}

	public void setFragmentedPreview(boolean fragmentedPreview) {
		this.fragmentedPreview = fragmentedPreview;
	}

	public boolean includeHud() {
		return includeHud == null || includeHud;
	}

	public void setIncludeHud(boolean includeHud) {
		this.includeHud = includeHud;
	}

	public boolean previewRender() {
		return previewRender == null || previewRender;
	}

	public void setPreviewRender(boolean previewRender) {
		this.previewRender = previewRender;
	}

	public int targetSizeMb() {
		return targetSizeMb == null ? 0 : Math.max(0, Math.min(2000, targetSizeMb));
	}

	public void setTargetSizeMb(int mb) {
		this.targetSizeMb = Math.max(0, Math.min(2000, mb));
	}

	public String aspectCrop() {
		return normalizeAspectCrop(aspectCrop);
	}

	public void setAspectCrop(String crop) {
		this.aspectCrop = normalizeAspectCrop(crop);
	}

	public static String normalizeAspectCrop(String raw) {
		if (raw == null || raw.isBlank()) {
			return "original";
		}
		return switch (raw.trim().toLowerCase(Locale.ROOT)) {
			case "16:9", "9:16", "1:1", "4:3" -> raw.trim().toLowerCase(Locale.ROOT);
			default -> "original";
		};
	}

	/**
	 * Computes a target video bitrate (kbps) that fits inside {@code targetSizeMb} with a
	 * 6% safety margin for container overhead and keyframe spikes. Returns -1 when disabled.
	 */
	public static int computeTargetVideoBitrateKbps(int targetSizeMb, long durationMs, int audioBitrateKbps) {
		if (targetSizeMb <= 0 || durationMs <= 0L) {
			return -1;
		}
		double seconds = Math.max(0.5, durationMs / 1000.0);
		double usableBits = targetSizeMb * 1024.0 * 1024.0 * 8.0 * 0.94;
		double totalKbps = (usableBits / seconds) / 1000.0;
		double videoKbps = totalKbps - Math.max(0, audioBitrateKbps);
		return (int) Math.max(300L, Math.min(100_000L, Math.round(videoKbps)));
	}
}
