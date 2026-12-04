package net.minex.moment.client.export;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Discovers, validates, configures, and optionally downloads FFmpeg binaries.
 */
public final class FfmpegManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Pattern VERSION_PATTERN = Pattern.compile("ffmpeg version\\s+([^\\s]+)", Pattern.CASE_INSENSITIVE);
	private static final Pattern MAJOR_PATTERN = Pattern.compile("^(\\d+)");

	public record Status(
			boolean installed,
			String executable,
			String versionText,
			int majorVersion,
			String sourceLabel
	) {
		public static final Status MISSING = new Status(false, null, "", 0, "none");
	}

	public record DownloadSpec(
			String url,
			String sourceName,
			String estimatedSize,
			boolean supported
	) {
	}

	private static final class StoredConfig {
		String customPath;
	}

	private static volatile Status cachedStatus;

	private FfmpegManager() {
	}

	public static synchronized Status status() {
		if (cachedStatus == null) {
			cachedStatus = probeNow();
		}
		return cachedStatus;
	}

	public static synchronized Status refresh() {
		cachedStatus = probeNow();
		return cachedStatus;
	}

	public static String locate() {
		Status s = status();
		return s.installed() ? s.executable() : null;
	}

	public static Path configFile() {
		return gameDir().resolve("moment").resolve("ffmpeg-config.json");
	}

	public static Path managedBinDir() {
		return gameDir().resolve("moment").resolve("ffmpeg").resolve("bin");
	}

	public static String loadCustomPath() {
		Path file = configFile();
		if (!Files.exists(file)) {
			return "";
		}
		try {
			StoredConfig cfg = GSON.fromJson(Files.readString(file), StoredConfig.class);
			return cfg == null ? "" : normalizeCustomPath(cfg.customPath);
		} catch (Exception e) {
			return "";
		}
	}

	public static synchronized Status setCustomPath(String rawPath) {
		StoredConfig cfg = new StoredConfig();
		cfg.customPath = normalizeCustomPath(rawPath);
		Path file = configFile();
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(cfg));
		} catch (IOException e) {
			LOGGER.warn("failed to persist ffmpeg config to {}", file, e);
		}
		EncoderProber.invalidateCache();
		return refresh();
	}

	private static String normalizeCustomPath(String raw) {
		if (raw == null) {
			return "";
		}
		String trimmed = raw.trim();
		if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
			trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
		}
		return trimmed;
	}

	public static DownloadSpec downloadSpecForCurrentOs() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			return new DownloadSpec(
					"https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip",
					"gyan.dev FFmpeg Release Essentials (Win64)",
					"~85 MB",
					true
			);
		}
		if (os.contains("mac")) {
			String url = arch.contains("aarch64") || arch.contains("arm")
					? "https://evermeet.cx/ffmpeg/getrelease/zip"
					: "https://evermeet.cx/ffmpeg/getrelease/zip";
			return new DownloadSpec(url, "evermeet.cx FFmpeg Release (macOS)", "~40 MB", true);
		}
		if (os.contains("linux")) {
			return new DownloadSpec(
					"https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-linux64-gpl.tar.xz",
					"BtbN FFmpeg GPL Build (Linux x64)",
					"~50 MB",
					false
			);
		}
		return new DownloadSpec("", "Unsupported OS", "", false);
	}

	public static CompletableFuture<Status> downloadAndInstall(BiConsumer<String, Double> progressCallback) {
		return CompletableFuture.supplyAsync(() -> {
			DownloadSpec spec = downloadSpecForCurrentOs();
			if (!spec.supported() || spec.url().isBlank()) {
				throw new IllegalStateException("One-click download is unavailable for this OS; install ffmpeg manually.");
			}
			Path binDir = managedBinDir();
			Path tempArchive = null;
			try {
				Files.createDirectories(binDir);
				tempArchive = Files.createTempFile("moment-ffmpeg-", ".zip");
				notify(progressCallback, "Downloading FFmpeg...", 0.05);

				HttpClient http = HttpClient.newBuilder()
						.followRedirects(HttpClient.Redirect.NORMAL)
						.connectTimeout(Duration.ofSeconds(20))
						.build();
				HttpRequest req = HttpRequest.newBuilder(URI.create(spec.url()))
						.header("User-Agent", "Moment-Client")
						.timeout(Duration.ofMinutes(5))
						.GET()
						.build();
				HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
				if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
					throw new IOException("HTTP " + resp.statusCode() + " downloading FFmpeg");
				}
				long contentLength = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
				try (InputStream in = resp.body(); var out = Files.newOutputStream(tempArchive)) {
					byte[] buf = new byte[65_536];
					long total = 0L;
					int read;
					while ((read = in.read(buf)) >= 0) {
						out.write(buf, 0, read);
						total += read;
						if (contentLength > 0) {
							double pct = Math.min(0.85, 0.05 + 0.80 * (total / (double) contentLength));
							notify(progressCallback, String.format(Locale.ROOT, "Downloading %.1f / %.1f MB",
									total / (1024.0 * 1024.0), contentLength / (1024.0 * 1024.0)), pct);
						} else {
							notify(progressCallback, String.format(Locale.ROOT, "Downloading %.1f MB...",
									total / (1024.0 * 1024.0)), 0.45);
						}
					}
				}

				notify(progressCallback, "Extracting FFmpeg...", 0.90);
				extractBinariesFromZip(tempArchive, binDir);

				notify(progressCallback, "Verifying FFmpeg...", 0.96);
				EncoderProber.invalidateCache();
				Status result = refresh();
				if (!result.installed()) {
					throw new IOException("Downloaded FFmpeg binary failed -version check");
				}
				notify(progressCallback, "FFmpeg ready (" + result.versionText() + ")", 1.0);
				return result;
			} catch (Exception e) {
				throw new RuntimeException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
			} finally {
				if (tempArchive != null) {
					try {
						Files.deleteIfExists(tempArchive);
					} catch (IOException ignored) {
						// temporary archive cleanup is best-effort
					}
				}
			}
		});
	}

	public static void extractBinariesFromZip(Path zipPath, Path targetBinDir) throws IOException {
		boolean windows = isWindows();
		String ffmpegTarget = windows ? "ffmpeg.exe" : "ffmpeg";
		String ffprobeTarget = windows ? "ffprobe.exe" : "ffprobe";
		boolean foundFfmpeg = false;
		try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipPath))) {
			ZipEntry entry;
			while ((entry = zis.getNextEntry()) != null) {
				if (entry.isDirectory()) {
					continue;
				}
				String entryName = entry.getName().replace('\\', '/');
				String baseName = entryName.contains("/") ? entryName.substring(entryName.lastIndexOf('/') + 1) : entryName;
				if (baseName.equalsIgnoreCase(ffmpegTarget) || baseName.equalsIgnoreCase(ffprobeTarget)) {
					Path out = targetBinDir.resolve(baseName.toLowerCase(Locale.ROOT));
					Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
					out.toFile().setExecutable(true, false);
					if (baseName.equalsIgnoreCase(ffmpegTarget)) {
						foundFfmpeg = true;
					}
				}
			}
		}
		if (!foundFfmpeg) {
			throw new IOException("Archive did not contain " + ffmpegTarget);
		}
	}

	private static void notify(BiConsumer<String, Double> callback, String message, double progress) {
		if (callback != null) {
			callback.accept(message, progress);
		}
	}

	private static Status probeNow() {
		boolean windows = isWindows();
		String exeName = windows ? "ffmpeg.exe" : "ffmpeg";
		List<Candidate> candidates = new ArrayList<>();

		String custom = loadCustomPath();
		if (!custom.isBlank()) {
			addPathCandidate(candidates, Path.of(custom), exeName, "Custom Path");
		}
		candidates.add(new Candidate(exeName, "PATH", false));

		Path base = gameDir().resolve("moment");
		addFileCandidate(candidates, base.resolve("ffmpeg").resolve("bin").resolve(exeName), "Moment Managed");
		addFileCandidate(candidates, base.resolve("ffmpeg").resolve(exeName), "Moment Local");

		if (windows) {
			addFileCandidate(candidates, Path.of("C:\\ffmpeg\\bin\\ffmpeg.exe"), "System C:\\ffmpeg");
			addFileCandidate(candidates, Path.of("C:\\ffmpeg\\ffmpeg.exe"), "System C:\\ffmpeg");
			addFileCandidate(candidates, Path.of("C:\\Program Files\\ffmpeg\\bin\\ffmpeg.exe"), "Program Files");
			String localAppData = System.getenv("LOCALAPPDATA");
			if (localAppData != null && !localAppData.isBlank()) {
				addFileCandidate(candidates, Path.of(localAppData, "Microsoft", "WinGet", "Links", "ffmpeg.exe"), "WinGet");
			}
			String userHome = System.getProperty("user.home", "");
			if (!userHome.isBlank()) {
				addFileCandidate(candidates, Path.of(userHome, "scoop", "shims", "ffmpeg.exe"), "Scoop");
			}
			addFileCandidate(candidates, Path.of("C:\\ProgramData\\chocolatey\\bin\\ffmpeg.exe"), "Chocolatey");
		} else if (isMac()) {
			addFileCandidate(candidates, Path.of("/opt/homebrew/bin/ffmpeg"), "Homebrew");
			addFileCandidate(candidates, Path.of("/usr/local/bin/ffmpeg"), "Homebrew");
		} else {
			addFileCandidate(candidates, Path.of("/usr/bin/ffmpeg"), "System");
			addFileCandidate(candidates, Path.of("/usr/local/bin/ffmpeg"), "System");
			addFileCandidate(candidates, Path.of("/snap/bin/ffmpeg"), "Snap");
		}

		for (Candidate c : candidates) {
			if (c.requireExistingFile() && !Files.isRegularFile(Path.of(c.executable()))) {
				continue;
			}
			Status probed = probeCandidate(c.executable(), c.sourceLabel());
			if (probed.installed()) {
				return probed;
			}
		}
		return Status.MISSING;
	}

	private static void addFileCandidate(List<Candidate> out, Path path, String label) {
		out.add(new Candidate(path.toString(), label, true));
	}

	private static void addPathCandidate(List<Candidate> out, Path path, String exeName, String label) {
		if (Files.isDirectory(path)) {
			out.add(new Candidate(path.resolve(exeName).toString(), label, true));
			out.add(new Candidate(path.resolve("bin").resolve(exeName).toString(), label, true));
		} else {
			out.add(new Candidate(path.toString(), label, false));
		}
	}

	public static Status probeCandidate(String executable, String sourceLabel) {
		if (executable == null || executable.isBlank()) {
			return Status.MISSING;
		}
		try {
			Process process = new ProcessBuilder(executable, "-version")
					.redirectErrorStream(true)
					.start();
			byte[] outputBytes = process.getInputStream().readAllBytes();
			if (!process.waitFor(5, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				return Status.MISSING;
			}
			if (process.exitValue() != 0) {
				return Status.MISSING;
			}
			String output = new String(outputBytes, StandardCharsets.UTF_8);
			String versionText = parseVersionText(output);
			int major = parseMajorVersion(versionText);
			return new Status(true, executable, versionText, major, sourceLabel);
		} catch (Exception e) {
			return Status.MISSING;
		}
	}

	public static String parseVersionText(String output) {
		if (output == null) {
			return "";
		}
		Matcher m = VERSION_PATTERN.matcher(output);
		if (m.find()) {
			return m.group(1).trim();
		}
		return "";
	}

	public static int parseMajorVersion(String versionText) {
		if (versionText == null || versionText.isBlank()) {
			return 0;
		}
		Matcher m = MAJOR_PATTERN.matcher(versionText);
		if (m.find()) {
			try {
				return Integer.parseInt(m.group(1));
			} catch (NumberFormatException ignored) {
				return 0;
			}
		}
		return 0;
	}

	private static boolean isWindows() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
	}

	private static boolean isMac() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
	}

	private static Path gameDir() {
		try {
			return FabricLoader.getInstance().getGameDir();
		} catch (Throwable ignored) {
			return Path.of(".").toAbsolutePath().normalize();
		}
	}

	private record Candidate(String executable, String sourceLabel, boolean requireExistingFile) {
	}
}
