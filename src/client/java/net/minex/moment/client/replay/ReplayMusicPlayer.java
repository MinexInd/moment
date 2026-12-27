package net.minex.moment.client.replay;

import net.minex.moment.client.export.FfmpegManager;
import net.minex.moment.client.MomentHud;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Streams an imported project music track inside Moment Studio using a dedicated
 * SourceDataLine so preview audio stays isolated from Minecraft's OpenAL sound pool
 * and SoundManagerMixin replay muting.
 */
public final class ReplayMusicPlayer {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	static final int SAMPLE_RATE = 48_000;
	static final int CHANNELS = 2;
	static final int BYTES_PER_FRAME = CHANNELS * 2;
	private static final int CHUNK_BYTES = 4096;
	private static final int LINE_BUFFER_BYTES = SAMPLE_RATE / 10 * BYTES_PER_FRAME;
	private static final double SEEK_DRIFT_THRESHOLD_MS = 300.0;
	private static final long WAIT_POLL_MS = 40L;
	private static final long IDLE_SHUTDOWN_MS = 2_000L;

	private static final AudioFormat PCM_FORMAT = new AudioFormat(SAMPLE_RATE, 16, CHANNELS, true, false);

	private record SyncState(
			String filePath,
			float volume,
			long offsetMs,
			double timelineMs,
			double speed,
			boolean shouldPlay,
			long capturedNanos
	) {
		static final SyncState IDLE = new SyncState("", 1.0f, 0L, 0.0, 1.0, false, 0L);

		boolean hasTrack() {
			return shouldPlay && filePath != null && !filePath.isBlank();
		}

		double expectedTimelineMs(long nowNanos) {
			if (!shouldPlay) {
				return timelineMs;
			}
			double elapsedMs = Math.max(0.0, (nowNanos - capturedNanos) / 1_000_000.0);
			// Cap extrapolation so a stalled client tick doesn't jump ahead indefinitely.
			return timelineMs + Math.min(250.0, elapsedMs) * speed;
		}
	}

	private interface DecoderSession extends AutoCloseable {
		int read(byte[] buffer) throws IOException;

		@Override
		void close();
	}

	private static final Object LOCK = new Object();
	private static volatile SyncState target = SyncState.IDLE;
	private static Thread worker;
	private static String lastErrorKey = "";
	private static boolean audioLineWarningLogged;

	private ReplayMusicPlayer() {
	}

	public static void sync(ReplayProject project, double timelineMs, double speed, boolean shouldPlay) {
		ReplayProject.AudioTrack track = project == null ? null : project.audioTrack();
		if (!shouldPlay || track == null || track.filePath() == null || track.filePath().isBlank()) {
			stop();
			return;
		}
		double clampedSpeed = clampSpeed(speed);
		double clampedTimeline = Math.max(0.0, timelineMs);
		float clampedVol = Math.max(0.0f, Math.min(2.0f, track.volume()));
		long clampedOffset = Math.max(0L, track.offsetMs());
		SyncState prev = target;
		SyncState next = new SyncState(
				track.filePath(), clampedVol, clampedOffset, clampedTimeline, clampedSpeed, true, System.nanoTime());
		target = next;
		boolean needsWake = !prev.hasTrack()
				|| !prev.filePath().equals(next.filePath())
				|| prev.offsetMs() != next.offsetMs()
				|| Math.abs(prev.speed() - next.speed()) >= 0.01
				|| Math.abs(prev.expectedTimelineMs(next.capturedNanos()) - next.timelineMs()) > SEEK_DRIFT_THRESHOLD_MS;
		synchronized (LOCK) {
			if (worker == null || !worker.isAlive()) {
				worker = new Thread(ReplayMusicPlayer::runLoop, "moment-music-preview");
				worker.setDaemon(true);
				worker.start();
			} else if (needsWake) {
				LOCK.notifyAll();
			}
		}
	}

	public static void stop() {
		SyncState prev = target;
		target = SyncState.IDLE;
		if (prev.hasTrack()) {
			synchronized (LOCK) {
				LOCK.notifyAll();
			}
		}
	}

	public static void resetErrorState() {
		lastErrorKey = "";
	}

	static double clampSpeed(double speed) {
		if (!Double.isFinite(speed)) {
			return 1.0;
		}
		return Math.max(0.25, Math.min(4.0, speed));
	}

	static double trackPositionMs(double timelineMs, long offsetMs) {
		return timelineMs - Math.max(0L, offsetMs);
	}

	/** Builds an FFmpeg atempo filter chain covering speeds outside a single stage's [0.5, 2.0] range. */
	static String buildAtempoFilter(double speed) {
		double s = clampSpeed(speed);
		if (Math.abs(s - 1.0) < 0.01) {
			return "";
		}
		StringBuilder filter = new StringBuilder();
		double remaining = s;
		while (remaining < 0.5) {
			appendFilter(filter, 0.5);
			remaining /= 0.5;
		}
		while (remaining > 2.0) {
			appendFilter(filter, 2.0);
			remaining /= 2.0;
		}
		appendFilter(filter, remaining);
		return filter.toString();
	}

	private static void appendFilter(StringBuilder sb, double stage) {
		if (!sb.isEmpty()) {
			sb.append(',');
		}
		sb.append(String.format(Locale.ROOT, "atempo=%.4f", stage));
	}

	static List<String> buildDecodeCommand(String ffmpeg, String filePath, long trackPosMs, double speed) {
		List<String> cmd = new ArrayList<>();
		cmd.add(ffmpeg);
		cmd.add("-hide_banner");
		cmd.add("-loglevel");
		cmd.add("error");
		if (trackPosMs > 0L) {
			cmd.add("-ss");
			cmd.add(String.format(Locale.ROOT, "%.3f", trackPosMs / 1000.0));
		}
		cmd.add("-i");
		cmd.add(filePath);
		cmd.add("-vn");
		String atempo = buildAtempoFilter(speed);
		if (!atempo.isEmpty()) {
			cmd.add("-af");
			cmd.add(atempo);
		}
		cmd.add("-ac");
		cmd.add(String.valueOf(CHANNELS));
		cmd.add("-ar");
		cmd.add(String.valueOf(SAMPLE_RATE));
		cmd.add("-f");
		cmd.add("s16le");
		cmd.add("pipe:1");
		return cmd;
	}

	static void scalePcm16Le(byte[] buffer, int length, float volume) {
		if (length <= 0) {
			return;
		}
		float v = Math.max(0.0f, Math.min(2.0f, volume));
		if (Math.abs(v - 1.0f) < 0.005f) {
			return;
		}
		if (v <= 0.001f) {
			Arrays.fill(buffer, 0, length, (byte) 0);
			return;
		}
		int evenLen = length & ~1;
		for (int i = 0; i < evenLen; i += 2) {
			short sample = (short) ((buffer[i] & 0xFF) | (buffer[i + 1] << 8));
			int scaled = Math.round(sample * v);
			if (scaled > Short.MAX_VALUE) {
				scaled = Short.MAX_VALUE;
			} else if (scaled < Short.MIN_VALUE) {
				scaled = Short.MIN_VALUE;
			}
			buffer[i] = (byte) (scaled & 0xFF);
			buffer[i + 1] = (byte) ((scaled >>> 8) & 0xFF);
		}
	}

	private static void runLoop() {
		DecoderSession session = null;
		SourceDataLine line = null;
		String openPath = "";
		long openOffsetMs = -1L;
		double openSpeed = 1.0;
		double openTimelineMs = 0.0;
		long framesRead = 0L;
		boolean eofReached = false;
		boolean lineUnavailable = false;
		byte[] pcmBuf = new byte[CHUNK_BYTES];
		long idleSinceNanos = 0L;

		try {
			while (true) {
				SyncState st = target;
				if (!st.hasTrack()) {
					if (session != null) {
						session.close();
						session = null;
					}
					if (line != null) {
						line.stop();
						line.flush();
						line.close();
						line = null;
					}
					openPath = "";
					openOffsetMs = -1L;
					eofReached = false;
					lineUnavailable = false;
					if (idleSinceNanos == 0L) {
						idleSinceNanos = System.nanoTime();
					} else if ((System.nanoTime() - idleSinceNanos) / 1_000_000L >= IDLE_SHUTDOWN_MS) {
						return;
					}
					waitForSignal();
					continue;
				}
				idleSinceNanos = 0L;

				long now = System.nanoTime();
				double expectedTimeline = st.expectedTimelineMs(now);
				double trackPos = trackPositionMs(expectedTimeline, st.offsetMs());

				boolean trackChanged = !st.filePath().equals(openPath)
						|| st.offsetMs() != openOffsetMs
						|| Math.abs(st.speed() - openSpeed) >= 0.01;
				if (trackChanged) {
					if (session != null) {
						session.close();
						session = null;
					}
					if (line != null) {
						line.flush();
					}
					openPath = st.filePath();
					openOffsetMs = st.offsetMs();
					openSpeed = st.speed();
					eofReached = false;
					framesRead = 0L;
					openTimelineMs = expectedTimeline;
				}

				if (trackPos < 0.0) {
					if (session != null) {
						session.close();
						session = null;
					}
					if (line != null) {
						line.flush();
					}
					eofReached = false;
					openTimelineMs = expectedTimeline;
					framesRead = 0L;
					waitForSignal();
					continue;
				}

				double decoderTimeline = openTimelineMs + (framesRead * 1000.0 / SAMPLE_RATE) * openSpeed;
				if (Math.abs(expectedTimeline - decoderTimeline) > SEEK_DRIFT_THRESHOLD_MS) {
					if (session != null) {
						session.close();
						session = null;
					}
					if (line != null) {
						line.flush();
					}
					eofReached = false;
					openTimelineMs = expectedTimeline;
					framesRead = 0L;
				}

				if (eofReached || lineUnavailable) {
					waitForSignal();
					continue;
				}

				if (session == null) {
					long seekMs = Math.max(0L, Math.round(trackPos));
					session = openDecoder(st.filePath(), seekMs, st.speed());
					if (session == null) {
						eofReached = true;
						continue;
					}
					openTimelineMs = expectedTimeline;
					framesRead = 0L;
				}

				if (line == null) {
					line = openLine();
					if (line == null) {
						lineUnavailable = true;
						continue;
					}
				}

				int read = session.read(pcmBuf);
				if (read < 0) {
					eofReached = true;
					continue;
				}
				if (read == 0) {
					continue;
				}
				int aligned = read - (read % BYTES_PER_FRAME);
				if (aligned <= 0) {
					continue;
				}
				// Read the latest volume right before writing so slider drags respond without reopening FFmpeg.
				SyncState latest = target;
				if (!latest.hasTrack() || !latest.filePath().equals(openPath)) {
					continue;
				}
				scalePcm16Le(pcmBuf, aligned, latest.volume());
				line.write(pcmBuf, 0, aligned);
				framesRead += aligned / BYTES_PER_FRAME;
			}
		} catch (IOException e) {
			LOGGER.debug("music preview stream error: {}", e.toString());
		} finally {
			if (session != null) {
				session.close();
			}
			if (line != null) {
				line.stop();
				line.flush();
				line.close();
			}
		}
	}

	private static void waitForSignal() {
		synchronized (LOCK) {
			try {
				LOCK.wait(WAIT_POLL_MS);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static SourceDataLine openLine() {
		try {
			SourceDataLine line = AudioSystem.getSourceDataLine(PCM_FORMAT);
			line.open(PCM_FORMAT, LINE_BUFFER_BYTES);
			line.start();
			return line;
		} catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
			if (!audioLineWarningLogged) {
				audioLineWarningLogged = true;
				LOGGER.warn("music preview audio device unavailable: {}", e.toString());
			}
			return null;
		}
	}

	private static DecoderSession openDecoder(String filePath, long trackPosMs, double speed) {
		Path path;
		try {
			path = Path.of(filePath);
		} catch (RuntimeException e) {
			notifyOnce("invalid:" + filePath, "Music File Invalid", ReplayEditorScreen.safeFileName(filePath));
			return null;
		}
		if (!Files.isRegularFile(path)) {
			notifyOnce("missing:" + filePath, "Music File Not Found", ReplayEditorScreen.safeFileName(filePath));
			return null;
		}

		// Try native JavaSound for uncompressed PCM WAV so preview works even without FFmpeg.
		if (isWavFile(filePath) && Math.abs(speed - 1.0) < 0.01) {
			DecoderSession wav = tryOpenWavDecoder(path, trackPosMs);
			if (wav != null) {
				return wav;
			}
		}

		String ffmpeg = FfmpegManager.locate();
		if (ffmpeg == null) {
			notifyOnce("ffmpeg:" + filePath, "FFmpeg Needed for Music Preview", ReplayEditorScreen.safeFileName(filePath));
			return null;
		}
		try {
			List<String> cmd = buildDecodeCommand(ffmpeg, path.toAbsolutePath().toString(), trackPosMs, speed);
			Process proc = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			InputStream stdout = new BufferedInputStream(proc.getInputStream(), CHUNK_BYTES * 2);
			return new DecoderSession() {
				@Override
				public int read(byte[] buffer) throws IOException {
					return stdout.read(buffer);
				}

				@Override
				public void close() {
					try {
						stdout.close();
					} catch (IOException ignored) {
						// Process is being terminated immediately below.
					}
					proc.destroyForcibly();
				}
			};
		} catch (IOException e) {
			LOGGER.warn("failed to start FFmpeg music preview for {}: {}", filePath, e.toString());
			notifyOnce("decode:" + filePath, "Music Preview Failed", ReplayEditorScreen.safeFileName(filePath));
			return null;
		}
	}

	private static DecoderSession tryOpenWavDecoder(Path path, long trackPosMs) {
		AudioInputStream raw = null;
		AudioInputStream pcm = null;
		try {
			raw = AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(path)));
			pcm = AudioSystem.getAudioInputStream(PCM_FORMAT, raw);
			long bytesToSkip = Math.max(0L, Math.round(trackPosMs * (SAMPLE_RATE / 1000.0)) * BYTES_PER_FRAME);
			while (bytesToSkip > 0L) {
				long skipped = pcm.skip(bytesToSkip);
				if (skipped <= 0L) {
					if (pcm.read() < 0) {
						break;
					}
					skipped = 1L;
				}
				bytesToSkip -= skipped;
			}
			final AudioInputStream stream = pcm;
			return new DecoderSession() {
				@Override
				public int read(byte[] buffer) throws IOException {
					return stream.read(buffer);
				}

				@Override
				public void close() {
					try {
						stream.close();
					} catch (IOException ignored) {
						// Best-effort close on worker stop.
					}
				}
			};
		} catch (Exception e) {
			if (pcm != null) {
				try {
					pcm.close();
				} catch (IOException ignored) {
					// Closing fallback attempt before trying FFmpeg.
				}
			} else if (raw != null) {
				try {
					raw.close();
				} catch (IOException ignored) {
					// Closing fallback attempt before trying FFmpeg.
				}
			}
			LOGGER.debug("JavaSound WAV preview fallback to FFmpeg for {}: {}", path.getFileName(), e.toString());
			return null;
		}
	}

	static boolean isWavFile(String filePath) {
		return filePath != null && filePath.toLowerCase(Locale.ROOT).endsWith(".wav");
	}

	private static void notifyOnce(String key, String title, String detail) {
		if (key.equals(lastErrorKey)) {
			return;
		}
		lastErrorKey = key;
		MomentHud.pushToast(title, detail, 0xFFF59E0B);
	}
}
