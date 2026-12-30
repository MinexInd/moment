package net.minex.moment.client.export;

import java.util.List;

/** Creator export presets modeled after standard YouTube / archival workflows. */
public final class ExportPresets {
	public record Preset(
			String id,
			String displayName,
			String description,
			ExportSettings settings
	) {
	}

	private static final ExportSettings YOUTUBE_1080P60 = new ExportSettings(
			1920, 1080, 60, "youtube_1080p60", "auto", "mp4",
			ExportSettings.RateMode.CRF, 18, 18_000, 0L, -1L, true, true, false, true, 1
	);
	private static final ExportSettings SMOOTH_1080P60 = new ExportSettings(
			1920, 1080, 60, "smooth_1080p60", "auto", "mp4",
			ExportSettings.RateMode.CRF, 18, 22_000, 0L, -1L, true, true, false, true, 4
	);
	private static final ExportSettings YOUTUBE_1440P60 = new ExportSettings(
			2560, 1440, 60, "youtube_1440p60", "auto", "mp4",
			ExportSettings.RateMode.CRF, 17, 32_000, 0L, -1L, true, true, false, true, 1
	);
	private static final ExportSettings HIGH_FPS_1080P240 = new ExportSettings(
			1920, 1080, 240, "high_fps_1080p240", "auto", "mp4",
			ExportSettings.RateMode.CRF, 18, 45_000, 0L, -1L, true, true, false, true, 1
	);
	private static final ExportSettings YOUTUBE_4K60 = new ExportSettings(
			3840, 2160, 60, "youtube_4k60", "auto", "mp4",
			ExportSettings.RateMode.CRF, 16, 55_000, 0L, -1L, true, true, false, true, 1
	);
	private static final ExportSettings FAST_PREVIEW = new ExportSettings(
			1280, 720, 30, "fast_preview", "auto", "mp4",
			ExportSettings.RateMode.CRF, 24, 6_000, 0L, -1L, true, true, false, true, 1
	);
	private static final ExportSettings LOSSLESS = new ExportSettings(
			0, 0, 60, "lossless", "libx264", "mkv",
			ExportSettings.RateMode.CRF, 0, 80_000, 0L, -1L, true, false, false, true, 1
	);

	private static final ExportSettings DISCORD_10MB = withTargetSize(
			1280, 720, 30, "discord_10mb", 10);
	private static final ExportSettings DISCORD_25MB = withTargetSize(
			1280, 720, 60, "discord_25mb", 25);
	private static final ExportSettings DISCORD_50MB = withTargetSize(
			1920, 1080, 60, "discord_50mb", 50);

	private static ExportSettings withTargetSize(int w, int h, int fps, String id, int mb) {
		ExportSettings s = new ExportSettings(
				w, h, fps, id, "auto", "mp4",
				ExportSettings.RateMode.VBR, 23, 4_000, 0L, -1L, true, true, false, true, 1);
		s.setTargetSizeMb(mb);
		return s;
	}

	private static final List<Preset> ALL = List.of(
			new Preset("youtube_1080p60", "YouTube 1080p60", "1920x1080 @ 60fps, MP4, CRF 18", YOUTUBE_1080P60),
			new Preset("smooth_1080p60", "1080p60 Smooth (4x Blur)", "1920x1080 @ 60fps with 240fps frame-blended motion blur", SMOOTH_1080P60),
			new Preset("youtube_1440p60", "YouTube 1440p60", "2560x1440 @ 60fps, MP4, CRF 17", YOUTUBE_1440P60),
			new Preset("high_fps_1080p240", "1080p240 High-FPS", "1920x1080 @ 240fps raw high-framerate MP4", HIGH_FPS_1080P240),
			new Preset("youtube_4k60", "YouTube 4K60", "3840x2160 @ 60fps, MP4, CRF 16", YOUTUBE_4K60),
			new Preset("discord_10mb", "Discord 10 MB", "720p30 MP4 auto-sized to fit under 10 MB", DISCORD_10MB),
			new Preset("discord_25mb", "Discord 25 MB", "720p60 MP4 auto-sized to fit under 25 MB", DISCORD_25MB),
			new Preset("discord_50mb", "Discord 50 MB", "1080p60 MP4 auto-sized to fit under 50 MB", DISCORD_50MB),
			new Preset("fast_preview", "Fast Preview", "1280x720 @ 30fps, MP4, CRF 24", FAST_PREVIEW),
			new Preset("lossless", "Lossless", "Window Res @ 60fps, MKV, x264 CRF 0", LOSSLESS)
	);

	private ExportPresets() {
	}

	public static List<Preset> all() {
		return ALL;
	}

	public static ExportSettings youtube1080p60() {
		return YOUTUBE_1080P60;
	}

	public static ExportSettings byId(String id) {
		if (id != null) {
			for (Preset preset : ALL) {
				if (preset.id().equals(id)) {
					return preset.settings().copy();
				}
			}
		}
		return null;
	}

	public static Preset findPreset(String id) {
		if (id != null) {
			for (Preset preset : ALL) {
				if (preset.id().equals(id)) {
					return preset;
				}
			}
		}
		return null;
	}
}
