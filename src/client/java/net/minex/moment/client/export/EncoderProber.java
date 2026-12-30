package net.minex.moment.client.export;

import net.minex.moment.client.replay.ReplayProject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Probes available FFmpeg video encoders (hardware + software) and builds deterministic
 * FFmpeg CLI commands with proper BT.709 colorimetry and container flags.
 */
public final class EncoderProber {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");

	public record EncoderSpec(
			String id,
			String displayName,
			String codecFamily,
			boolean hardware,
			boolean available,
			String detail
	) {
	}

	public record ProbeResult(
			String ffmpegExecutable,
			List<EncoderSpec> encoders
	) {
		public List<EncoderSpec> availableEncoders() {
			List<EncoderSpec> out = new ArrayList<>();
			for (EncoderSpec spec : encoders) {
				if (spec.available()) {
					out.add(spec);
				}
			}
			return Collections.unmodifiableList(out);
		}

		public boolean isAvailable(String id) {
			for (EncoderSpec spec : encoders) {
				if (spec.id().equals(id) && spec.available()) {
					return true;
				}
			}
			return false;
		}
	}

	private static volatile ProbeResult cached;
	private static volatile CompletableFuture<ProbeResult> inFlight;

	private EncoderProber() {
	}

	public static synchronized void invalidateCache() {
		cached = null;
		inFlight = null;
	}

	public static ProbeResult cachedResult() {
		return cached;
	}

	public static synchronized CompletableFuture<ProbeResult> probeAsync(String ffmpegExecutable) {
		if (ffmpegExecutable == null || ffmpegExecutable.isBlank()) {
			return CompletableFuture.completedFuture(new ProbeResult("", List.of()));
		}
		ProbeResult current = cached;
		if (current != null && ffmpegExecutable.equals(current.ffmpegExecutable())) {
			return CompletableFuture.completedFuture(current);
		}
		if (inFlight != null && !inFlight.isDone()) {
			return inFlight;
		}
		inFlight = CompletableFuture.supplyAsync(() -> {
			ProbeResult result = probeBlocking(ffmpegExecutable);
			cached = result;
			return result;
		});
		return inFlight;
	}

	public static ProbeResult probeBlocking(String ffmpegExecutable) {
		if (ffmpegExecutable == null || ffmpegExecutable.isBlank()) {
			return new ProbeResult("", List.of());
		}
		List<EncoderSpec> candidates = candidateSpecsForOs(System.getProperty("os.name", ""));
		List<EncoderSpec> results = new ArrayList<>(candidates.size());
		for (EncoderSpec candidate : candidates) {
			String err = testEncode(ffmpegExecutable, candidate.id());
			boolean ok = err == null;
			results.add(new EncoderSpec(
					candidate.id(),
					candidate.displayName(),
					candidate.codecFamily(),
					candidate.hardware(),
					ok,
					ok ? "ok" : err
			));
			if (ok) {
				LOGGER.debug("ffmpeg encoder probe OK: {}", candidate.id());
			} else {
				LOGGER.debug("ffmpeg encoder probe unavailable {}: {}", candidate.id(), err);
			}
		}
		return new ProbeResult(ffmpegExecutable, Collections.unmodifiableList(results));
	}

	static List<EncoderSpec> candidateSpecsForOs(String osName) {
		String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
		List<EncoderSpec> list = new ArrayList<>();
		if (os.contains("win")) {
			list.add(new EncoderSpec("h264_nvenc", "NVIDIA NVENC H.264", "h264", true, false, ""));
			list.add(new EncoderSpec("hevc_nvenc", "NVIDIA NVENC HEVC", "hevc", true, false, ""));
			list.add(new EncoderSpec("h264_amf", "AMD AMF H.264", "h264", true, false, ""));
			list.add(new EncoderSpec("hevc_amf", "AMD AMF HEVC", "hevc", true, false, ""));
			list.add(new EncoderSpec("h264_qsv", "Intel QSV H.264", "h264", true, false, ""));
			list.add(new EncoderSpec("hevc_qsv", "Intel QSV HEVC", "hevc", true, false, ""));
		} else if (os.contains("mac")) {
			list.add(new EncoderSpec("h264_videotoolbox", "Apple VideoToolbox H.264", "h264", true, false, ""));
			list.add(new EncoderSpec("hevc_videotoolbox", "Apple VideoToolbox HEVC", "hevc", true, false, ""));
		} else {
			list.add(new EncoderSpec("h264_nvenc", "NVIDIA NVENC H.264", "h264", true, false, ""));
			list.add(new EncoderSpec("hevc_nvenc", "NVIDIA NVENC HEVC", "hevc", true, false, ""));
			list.add(new EncoderSpec("h264_qsv", "Intel QSV H.264", "h264", true, false, ""));
			list.add(new EncoderSpec("hevc_qsv", "Intel QSV HEVC", "hevc", true, false, ""));
		}
		list.add(new EncoderSpec("libx264", "CPU x264 (H.264)", "h264", false, false, ""));
		list.add(new EncoderSpec("libx265", "CPU x265 (HEVC)", "hevc", false, false, ""));
		list.add(new EncoderSpec("libsvtav1", "CPU SVT-AV1", "av1", false, false, ""));
		return list;
	}

	private static String testEncode(String ffmpeg, String encoderId) {
		List<String> cmd = new ArrayList<>();
		cmd.add(ffmpeg);
		cmd.add("-hide_banner");
		cmd.add("-loglevel");
		cmd.add("error");
		cmd.add("-f");
		cmd.add("lavfi");
		cmd.add("-i");
		cmd.add("testsrc=size=256x256:rate=30");
		cmd.add("-frames:v");
		cmd.add("2");
		cmd.add("-pix_fmt");
		cmd.add("yuv420p");
		cmd.add("-c:v");
		cmd.add(encoderId);
		if ("libsvtav1".equals(encoderId)) {
			cmd.add("-preset");
			cmd.add("10");
		}
		cmd.add("-f");
		cmd.add("null");
		cmd.add("-");
		try {
			Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
			String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
			if (!p.waitFor(8, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return "probe timed out";
			}
			if (p.exitValue() == 0) {
				return null;
			}
			return out.isEmpty() ? "exit " + p.exitValue() : firstLine(out);
		} catch (Exception e) {
			return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
		}
	}

	private static String firstLine(String s) {
		int idx = s.indexOf('\n');
		return idx < 0 ? s : s.substring(0, idx).trim();
	}

	public static String resolveEncoder(ExportSettings settings, ProbeResult probe) {
		String requested = settings.encoderId();
		boolean lossless = settings.rateMode() == ExportSettings.RateMode.CRF && settings.crf() == 0;
		if (lossless) {
			return "libx264";
		}
		if (requested != null && !requested.isBlank() && !"auto".equalsIgnoreCase(requested)) {
			if (probe == null || probe.encoders().isEmpty() || probe.isAvailable(requested)) {
				return requested;
			}
			LOGGER.warn("requested encoder {} is unavailable; falling back to auto", requested);
		}
		if (probe != null) {
			// hardware H.264 encoders cap macroblock rate around 1080p120; prefer HEVC or x264 above 120fps
			if (settings.fps() > 120) {
				for (EncoderSpec spec : probe.encoders()) {
					if (spec.available() && spec.hardware() && "hevc".equals(spec.codecFamily())) {
						return spec.id();
					}
				}
				if (probe.isAvailable("libx264")) {
					return "libx264";
				}
			}
			for (EncoderSpec spec : probe.encoders()) {
				if (spec.available() && spec.hardware() && "h264".equals(spec.codecFamily())) {
					return spec.id();
				}
			}
			if (probe.isAvailable("libx264")) {
				return "libx264";
			}
			for (EncoderSpec spec : probe.encoders()) {
				if (spec.available()) {
					return spec.id();
				}
			}
		}
		return "libx264";
	}

	public static String buildVideoFilter(int sourceW, int sourceH, int targetW, int targetH, boolean flipVertical) {
		return buildVideoFilter(sourceW, sourceH, targetW, targetH, flipVertical, null);
	}

	public static double aspectRatioFor(String aspectCrop) {
		String norm = ExportSettings.normalizeAspectCrop(aspectCrop);
		return switch (norm) {
			case "16:9" -> 16.0 / 9.0;
			case "9:16" -> 9.0 / 16.0;
			case "1:1" -> 1.0;
			case "4:3" -> 4.0 / 3.0;
			default -> -1.0;
		};
	}

	public static int[] computeCropDimensions(int sourceW, int sourceH, String aspectCrop) {
		double ratio = aspectRatioFor(aspectCrop);
		if (ratio <= 0.0 || sourceW <= 0 || sourceH <= 0) {
			return new int[]{Math.max(2, (sourceW / 2) * 2), Math.max(2, (sourceH / 2) * 2)};
		}
		double srcRatio = (double) sourceW / (double) sourceH;
		int cropW;
		int cropH;
		if (srcRatio > ratio) {
			cropH = Math.max(2, (sourceH / 2) * 2);
			cropW = Math.min(sourceW, Math.max(2, ((int) Math.round(cropH * ratio) / 2) * 2));
		} else {
			cropW = Math.max(2, (sourceW / 2) * 2);
			cropH = Math.min(sourceH, Math.max(2, ((int) Math.round(cropW / ratio) / 2) * 2));
		}
		return new int[]{cropW, cropH};
	}

	public static String buildCropFilter(int sourceW, int sourceH, String aspectCrop) {
		String norm = ExportSettings.normalizeAspectCrop(aspectCrop);
		if ("original".equals(norm)) {
			return "";
		}
		int[] dims = computeCropDimensions(sourceW, sourceH, norm);
		if (Math.abs(dims[0] - sourceW) <= 2 && Math.abs(dims[1] - sourceH) <= 2) {
			return "";
		}
		return "crop=" + dims[0] + ":" + dims[1];
	}

	public static String buildVideoFilter(
			int sourceW,
			int sourceH,
			int targetW,
			int targetH,
			boolean flipVertical,
			ReplayProject.VisualEffects effects
	) {
		return buildVideoFilter(sourceW, sourceH, targetW, targetH, flipVertical, effects, "original");
	}

	public static String buildVideoFilter(
			int sourceW,
			int sourceH,
			int targetW,
			int targetH,
			boolean flipVertical,
			ReplayProject.VisualEffects effects,
			String aspectCrop
	) {
		StringBuilder vf = new StringBuilder();
		String crop = buildCropFilter(sourceW, sourceH, aspectCrop);
		int effectiveW = sourceW;
		int effectiveH = sourceH;
		if (!crop.isEmpty()) {
			int[] dims = computeCropDimensions(sourceW, sourceH, aspectCrop);
			effectiveW = dims[0];
			effectiveH = dims[1];
			vf.append(crop).append(',');
		}
		int evenTargetW = targetW > 0 ? Math.max(2, (targetW / 2) * 2) : Math.max(2, (effectiveW / 2) * 2);
		int evenTargetH = targetH > 0 ? Math.max(2, (targetH / 2) * 2) : Math.max(2, (effectiveH / 2) * 2);
		if (!crop.isEmpty() && targetW > 0 && targetH > 0) {
			// Fit inside the requested resolution while preserving the cropped aspect ratio.
			double cropRatio = (double) effectiveW / (double) effectiveH;
			double targetRatio = (double) evenTargetW / (double) evenTargetH;
			if (cropRatio < targetRatio) {
				evenTargetW = Math.max(2, ((int) Math.round(evenTargetH * cropRatio) / 2) * 2);
			} else {
				evenTargetH = Math.max(2, ((int) Math.round(evenTargetW / cropRatio) / 2) * 2);
			}
		}
		if (targetW > 0 && targetH > 0 && (evenTargetW != effectiveW || evenTargetH != effectiveH)) {
			vf.append("scale=")
					.append(evenTargetW).append(':').append(evenTargetH)
					.append(":flags=lanczos:in_color_matrix=bt709:in_range=full:out_range=tv");
		} else {
			vf.append("scale=trunc(iw/2)*2:trunc(ih/2)*2:in_color_matrix=bt709:in_range=full:out_range=tv");
		}

		// Convert to 12-bit yuv420p before vflip so flipping moves ~2.67x fewer bytes; identical on even heights.
		vf.append(",format=yuv420p");
		if (flipVertical) {
			vf.append(",vflip");
		}
		return vf.toString();
	}

	public static List<String> buildCommand(
			String ffmpeg,
			Path output,
			int sourceWidth,
			int sourceHeight,
			ExportSettings settings,
			String resolvedEncoderId,
			boolean flipVertical
	) {
		return buildCommand(ffmpeg, output, sourceWidth, sourceHeight, settings, resolvedEncoderId, flipVertical,
				null, null);
	}

	public static List<String> buildCommand(
			String ffmpeg,
			Path output,
			int sourceWidth,
			int sourceHeight,
			ExportSettings settings,
			String resolvedEncoderId,
			boolean flipVertical,
			ReplayProject.VisualEffects effects,
			ReplayProject.AudioTrack audioTrack
	) {
		boolean hasAudio = audioTrack != null && audioTrack.filePath() != null && !audioTrack.filePath().isBlank();
		List<String> cmd = new ArrayList<>();
		cmd.add(ffmpeg);
		cmd.add("-hide_banner");
		cmd.add("-loglevel");
		cmd.add("error");
		cmd.add("-y");
		cmd.add("-f");
		cmd.add("rawvideo");
		cmd.add("-pixel_format");
		cmd.add("rgb0");
		cmd.add("-video_size");
		cmd.add(sourceWidth + "x" + sourceHeight);
		cmd.add("-framerate");
		cmd.add(String.valueOf(settings.fps()));
		cmd.add("-i");
		cmd.add("pipe:0");

		if (hasAudio) {
			cmd.add("-i");
			cmd.add(audioTrack.filePath());
			cmd.add("-map");
			cmd.add("0:v:0");
			cmd.add("-map");
			cmd.add("1:a:0");
		} else {
			cmd.add("-an");
		}

		int filterThreads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() / 2));
		cmd.add("-filter_threads");
		cmd.add(String.valueOf(filterThreads));
		cmd.add("-vf");
		cmd.add(buildVideoFilter(sourceWidth, sourceHeight, settings.width(), settings.height(),
				flipVertical, effects, settings.aspectCrop()));

		cmd.add("-colorspace");
		cmd.add("bt709");
		cmd.add("-color_primaries");
		cmd.add("bt709");
		cmd.add("-color_trc");
		cmd.add("bt709");
		cmd.add("-color_range");
		cmd.add("tv");

		appendEncoderArgs(cmd, resolvedEncoderId, settings);

		if (hasAudio) {
			float vol = Math.max(0.0f, Math.min(2.0f, audioTrack.volume()));
			long delayMs = Math.max(0L, audioTrack.offsetMs());
			String delayFilter = delayMs > 0L ? ",adelay=" + delayMs + ":all=1" : "";
			cmd.add("-filter:a");
			cmd.add(String.format(Locale.ROOT, "volume=%.2f%s", vol, delayFilter));
			cmd.add("-c:a");
			cmd.add("aac");
			cmd.add("-b:a");
			cmd.add("192k");
			cmd.add("-shortest");
		}

		if ("mp4".equalsIgnoreCase(settings.container())) {
			if (settings.fragmentedPreview()) {
				cmd.add("-movflags");
				cmd.add("+frag_keyframe+empty_moov+default_base_moof");
			} else if (settings.fastStart()) {
				cmd.add("-movflags");
				cmd.add("+faststart");
			}
			cmd.add("-f");
			cmd.add("mp4");
		} else {
			cmd.add("-f");
			cmd.add("matroska");
		}
		cmd.add(output.toString());
		return cmd;
	}

	/**
	 * Builds a fast {@code -c:v copy} mux command combining a rendered video stream with
	 * offline game audio WAV and/or a background music {@link ReplayProject.AudioTrack}.
	 */
	public static List<String> buildAudioMuxCommand(
			String ffmpeg,
			Path videoInput,
			Path gameAudioWav,
			ReplayProject.AudioTrack musicTrack,
			Path finalOutput,
			String container,
			boolean fastStart,
			boolean fragmentedPreview
	) {
		boolean hasGame = gameAudioWav != null;
		boolean hasMusic = musicTrack != null && musicTrack.filePath() != null && !musicTrack.filePath().isBlank();

		List<String> cmd = new ArrayList<>();
		cmd.add(ffmpeg);
		cmd.add("-hide_banner");
		cmd.add("-loglevel");
		cmd.add("error");
		cmd.add("-y");
		cmd.add("-i");
		cmd.add(videoInput.toString());

		if (hasGame) {
			cmd.add("-i");
			cmd.add(gameAudioWav.toString());
		}
		if (hasMusic) {
			cmd.add("-i");
			cmd.add(musicTrack.filePath());
		}

		cmd.add("-c:v");
		cmd.add("copy");

		long delayMs = hasMusic ? Math.max(0L, musicTrack.offsetMs()) : 0L;
		String delayFilter = delayMs > 0L ? ",adelay=" + delayMs + ":all=1" : "";

		if (hasGame && hasMusic) {
			float vol = Math.max(0.0f, Math.min(2.0f, musicTrack.volume()));
			cmd.add("-filter_complex");
			cmd.add(String.format(Locale.ROOT,
					"[1:a]asetpts=PTS-STARTPTS[g];[2:a]volume=%.2f%s,asetpts=PTS-STARTPTS[m];"
							+ "[g][m]amix=inputs=2:duration=first:dropout_transition=2:normalize=0[aout]",
					vol, delayFilter));
			cmd.add("-map");
			cmd.add("0:v:0");
			cmd.add("-map");
			cmd.add("[aout]");
			cmd.add("-c:a");
			cmd.add("aac");
			cmd.add("-b:a");
			cmd.add("192k");
		} else if (hasGame) {
			cmd.add("-map");
			cmd.add("0:v:0");
			cmd.add("-map");
			cmd.add("1:a:0");
			cmd.add("-c:a");
			cmd.add("aac");
			cmd.add("-b:a");
			cmd.add("192k");
		} else if (hasMusic) {
			float vol = Math.max(0.0f, Math.min(2.0f, musicTrack.volume()));
			cmd.add("-map");
			cmd.add("0:v:0");
			cmd.add("-map");
			cmd.add("1:a:0");
			cmd.add("-filter:a");
			cmd.add(String.format(Locale.ROOT, "volume=%.2f%s", vol, delayFilter));
			cmd.add("-c:a");
			cmd.add("aac");
			cmd.add("-b:a");
			cmd.add("192k");
			cmd.add("-shortest");
		} else {
			cmd.add("-map");
			cmd.add("0:v:0");
			cmd.add("-an");
		}

		if ("mp4".equalsIgnoreCase(container)) {
			if (fragmentedPreview) {
				cmd.add("-movflags");
				cmd.add("+frag_keyframe+empty_moov+default_base_moof");
			} else if (fastStart) {
				cmd.add("-movflags");
				cmd.add("+faststart");
			}
			cmd.add("-f");
			cmd.add("mp4");
		} else {
			cmd.add("-f");
			cmd.add("matroska");
		}
		cmd.add(finalOutput.toString());
		return cmd;
	}

	private static void appendEncoderArgs(List<String> cmd, String encoderId, ExportSettings settings) {
		String enc = encoderId == null || encoderId.isBlank() ? "libx264" : encoderId;
		cmd.add("-c:v");
		cmd.add(enc);
		int crf = settings.crf();
		int kbps = settings.bitrateKbps();
		boolean cbr = settings.rateMode() == ExportSettings.RateMode.CBR;
		boolean vbr = settings.rateMode() == ExportSettings.RateMode.VBR;

		switch (enc) {
			case "h264_nvenc", "hevc_nvenc" -> {
				cmd.add("-preset");
				cmd.add("p5");
				if (cbr || vbr) {
					cmd.add("-rc");
					cmd.add(cbr ? "cbr" : "vbr");
					cmd.add("-b:v");
					cmd.add(kbps + "k");
					cmd.add("-maxrate");
					cmd.add((cbr ? kbps : (int) (kbps * 1.5)) + "k");
					cmd.add("-bufsize");
					cmd.add((kbps * 2) + "k");
				} else {
					cmd.add("-rc");
					cmd.add("vbr");
					cmd.add("-cq");
					cmd.add(String.valueOf(Math.max(12, Math.min(35, crf + 3))));
					cmd.add("-b:v");
					cmd.add("0");
				}
			}
			case "h264_amf", "hevc_amf" -> {
				cmd.add("-usage");
				cmd.add("transcoding");
				cmd.add("-quality");
				cmd.add("balanced");
				if (cbr || vbr) {
					cmd.add("-rc");
					cmd.add(cbr ? "cbr" : "vbr_peak");
					cmd.add("-b:v");
					cmd.add(kbps + "k");
				} else {
					cmd.add("-rc");
					cmd.add("cqp");
					cmd.add("-qp_i");
					cmd.add(String.valueOf(Math.max(12, Math.min(35, crf))));
					cmd.add("-qp_p");
					cmd.add(String.valueOf(Math.max(12, Math.min(35, crf))));
				}
			}
			case "h264_qsv", "hevc_qsv" -> {
				cmd.add("-preset");
				cmd.add("medium");
				if (cbr || vbr) {
					cmd.add("-b:v");
					cmd.add(kbps + "k");
				} else {
					cmd.add("-global_quality");
					cmd.add(String.valueOf(Math.max(14, Math.min(35, crf + 3))));
				}
			}
			case "h264_videotoolbox", "hevc_videotoolbox" -> {
				cmd.add("-b:v");
				cmd.add(kbps + "k");
			}
			case "libx265" -> {
				cmd.add("-preset");
				cmd.add("medium");
				if (cbr || vbr) {
					cmd.add("-b:v");
					cmd.add(kbps + "k");
				} else {
					cmd.add("-crf");
					cmd.add(String.valueOf(Math.max(0, Math.min(38, crf + 2))));
				}
			}
			case "libsvtav1" -> {
				cmd.add("-preset");
				cmd.add("8");
				cmd.add("-g");
				cmd.add(String.valueOf(settings.fps() * 4));
				if (cbr || vbr) {
					cmd.add("-b:v");
					cmd.add(kbps + "k");
				} else {
					cmd.add("-crf");
					cmd.add(String.valueOf(Math.max(16, Math.min(45, crf + 10))));
				}
			}
			default -> {
				// libx264
				cmd.add("-preset");
				cmd.add(crf == 0 ? "fast" : "veryfast");
				if (cbr) {
					cmd.add("-b:v");
					cmd.add(kbps + "k");
					cmd.add("-minrate");
					cmd.add(kbps + "k");
					cmd.add("-maxrate");
					cmd.add(kbps + "k");
					cmd.add("-bufsize");
					cmd.add((kbps * 2) + "k");
				} else if (vbr) {
					cmd.add("-b:v");
					cmd.add(kbps + "k");
					cmd.add("-maxrate");
					cmd.add((int) (kbps * 1.5) + "k");
					cmd.add("-bufsize");
					cmd.add((kbps * 2) + "k");
				} else {
					cmd.add("-crf");
					cmd.add(String.valueOf(crf));
				}
			}
		}
	}
}
