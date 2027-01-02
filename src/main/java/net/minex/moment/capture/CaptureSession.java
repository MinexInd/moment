package net.minex.moment.capture;

import com.github.luben.zstd.Zstd;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentWriter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.LongSupplier;

/**
 * One live connection capture session: owns the {@link MomentWriter}, the monotonic
 * {@code tRelMs} origin, active vs. standby recording states, bookmarks, and
 * zero-recompression clip/shadow extraction. Live data streams into a
 * {@code .live-*.moment.part} file and promotes to {@code <world>_<timestamp>.moment}
 * only when a non-empty clip/session is saved.
 */
public final class CaptureSession implements AutoCloseable {
	public static final long MIN_SAVE_DURATION_MS = 500L;
	static final long SOUND_DEDUP_MS = 40L;
	static final int MAX_LOCAL_SOUNDS_PER_SEC = 20;
	private static final int SOUND_RECENT_RING = 8;

	private static final AtomicLong SESSION_IDS = new AtomicLong();
	private static final AtomicLong CLONE_IDS = new AtomicLong();
	private static final DateTimeFormatter FILE_TIMESTAMP =
			DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneId.systemDefault());

	// Native presence is probed once up front, not lazily per segment.
	private static final boolean ZSTD_NATIVE = zstdProbe();

	private static boolean zstdProbe() {
		try {
			Zstd.compress(new byte[0], 1);
			return true;
		} catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
			CaptureLog.LOGGER.warn("zstd native library unavailable, falling back to deflate segments");
			return false;
		}
	}

	private final long id;
	private final Path recordingsDir;
	private final Path partFile;
	private final MomentWriter writer;
	private final LongSupplier nanoClock;
	private final Executor ioExecutor;
	private volatile Object ownerChannel;
	private final long startNanos;
	private final long createdEpochUtc;
	private final boolean playable;

	private final Object clockLock = new Object();
	private final Object toggleLock = new Object();
	private final Object soundLock = new Object();
	private boolean paused;
	private long pausedAtNanos;
	private long pausedTotalNanos;
	private long lastElapsedMs;

	private final String[] recentSoundTexts = new String[SOUND_RECENT_RING];
	private final long[] recentSoundTimesMs = new long[SOUND_RECENT_RING];
	private int recentSoundCursor;
	private final long[] soundWindowMs = new long[MAX_LOCAL_SOUNDS_PER_SEC];
	private int soundWindowCursor;
	private int soundWindowCount;

	private final ReentrantReadWriteLock fileLifecycleLock = new ReentrantReadWriteLock();
	private final AtomicBoolean closed = new AtomicBoolean();
	private final AtomicBoolean sizeFinalizing = new AtomicBoolean();
	private final java.util.concurrent.atomic.AtomicInteger pendingClones = new java.util.concurrent.atomic.AtomicInteger();
	private final AtomicLong totalPlayFrames = new AtomicLong();
	private final AtomicLong activeClipPlayFrames = new AtomicLong();

	private volatile boolean recordingActive;
	private volatile boolean shadowOnly;
	private volatile long clipMarkStartMs;
	private volatile boolean enteredPlay;
	private volatile MomentFormat.HeaderInfo headerInfo;
	private volatile Path finalFile;
	private volatile String lastError;

	private CaptureSession(
			long id,
			Path recordingsDir,
			Path partFile,
			MomentWriter writer,
			MomentFormat.HeaderInfo headerInfo,
			long createdEpochUtc,
			boolean playable,
			boolean standby,
			LongSupplier nanoClock,
			Executor ioExecutor,
			Object ownerChannel) {
		this.id = id;
		this.recordingsDir = recordingsDir;
		this.partFile = partFile;
		this.writer = writer;
		this.headerInfo = headerInfo;
		this.createdEpochUtc = createdEpochUtc;
		this.playable = playable;
		this.recordingActive = !standby;
		this.shadowOnly = standby;
		this.nanoClock = nanoClock;
		this.ioExecutor = ioExecutor;
		this.ownerChannel = ownerChannel;
		this.startNanos = nanoClock.getAsLong();
	}

	static CaptureSession start(
			String origin,
			boolean playable,
			boolean standby,
			CaptureContextProvider.Context ctx,
			CaptureConfig config) throws IOException {
		return start(defaultRecordingsDir(), origin, playable, standby, ctx, config,
				Util::getNanos, Util.ioPool(), null);
	}

	public static CaptureSession start(
			Path recordingsDir,
			String origin,
			boolean playable,
			boolean standby,
			CaptureContextProvider.Context ctx,
			CaptureConfig config) throws IOException {
		return start(recordingsDir, origin, playable, standby, ctx, config,
				Util::getNanos, Util.ioPool(), null);
	}

	public static CaptureSession start(
			Path recordingsDir,
			String origin,
			boolean playable,
			boolean standby,
			CaptureContextProvider.Context ctx,
			CaptureConfig config,
			LongSupplier nanoClock,
			Executor ioExecutor) throws IOException {
		return start(recordingsDir, origin, playable, standby, ctx, config, nanoClock, ioExecutor, null);
	}

	public static CaptureSession start(
			Path recordingsDir,
			String origin,
			boolean playable,
			boolean standby,
			CaptureContextProvider.Context ctx,
			CaptureConfig config,
			LongSupplier nanoClock,
			Executor ioExecutor,
			Object ownerChannel) throws IOException {
		long id = SESSION_IDS.incrementAndGet();
		long nowMs = System.currentTimeMillis();
		CaptureContextProvider.Context safeCtx = ctx == null ? CaptureContextProvider.Context.EMPTY : ctx;
		CaptureConfig safeCfg = config == null ? CaptureConfig.DEFAULT : config;

		Path partFile = recordingsDir.resolve(".live-" + id + "-" + nowMs + ".moment.part");
		String gameVersion = detectGameVersion();
		int protocol = detectProtocol();
		MomentFormat.HeaderInfo info = new MomentFormat.HeaderInfo(
				gameVersion,
				protocol,
				0L,
				nowMs,
				safeCtx.serverName(),
				safeCtx.worldName(),
				safeCtx.dimension(),
				safeCtx.playerName(),
				MomentFormat.DEFAULT_SEGMENT_SIZE,
				UUID.randomUUID().toString(),
				playable,
				"session",
				0L,
				-1L);

		byte alg = ZSTD_NATIVE ? MomentFormat.ALG_ZSTD : MomentFormat.ALG_DEFLATE;
		MomentWriter writer = new MomentWriter(partFile, info, alg, safeCfg.maxFileSizeBytes());
		CaptureLog.LOGGER.info("capture started (origin={}, playable={}, standby={}): {}",
				origin, playable, standby, partFile);
		return new CaptureSession(id, recordingsDir, partFile, writer, info, nowMs,
				playable, standby, nanoClock, ioExecutor, ownerChannel);
	}

	static Path defaultRecordingsDir() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("recordings");
	}

	public void offerFrame(byte[] frame) {
		if (closed.get()) {
			return;
		}
		long t;
		synchronized (clockLock) {
			if (paused && recordingActive) {
				return;
			}
			t = elapsedMsLocked();
		}
		if (enteredPlay) {
			totalPlayFrames.incrementAndGet();
			if (recordingActive) {
				activeClipPlayFrames.incrementAndGet();
			}
		}
		boolean accepted = writer.offer(t, frame);
		if (!accepted || writer.queueFillPercent() >= 75) {
			ClientboundCapture.maybeNotifyBackpressure(writer.queueFillPercent(), writer.dropped());
		}
		if (writer.isSizeLimitReached() && sizeFinalizing.compareAndSet(false, true)) {
			lastError = "Recording reached configured max file size";
			ioExecutor.execute(() -> {
				try {
					close();
				} catch (IOException e) {
					lastError = e.getMessage();
					CaptureLog.LOGGER.error("failed to finalize size-capped recording {}", partFile, e);
				}
			});
		}
	}

	public void setPaused(boolean paused) {
		synchronized (clockLock) {
			if (!recordingActive && paused) {
				// Standby stream must never drop incoming world/entity packets.
				return;
			}
			long now = nanoClock.getAsLong();
			if (paused == this.paused) {
				return;
			}
			if (paused) {
				pausedAtNanos = now;
			} else {
				pausedTotalNanos += now - pausedAtNanos;
			}
			this.paused = paused;
		}
	}

	public boolean isPaused() {
		synchronized (clockLock) {
			return paused;
		}
	}

	public boolean isRecordingActive() {
		return !closed.get() && recordingActive;
	}

	public boolean isClosed() {
		return closed.get();
	}

	/**
	 * Returns true iff {@code channel} matches the Netty channel that owns this session.
	 * Prevents unrelated connections (e.g. multiplayer server-list ping sockets) from
	 * feeding packets into or closing the active gameplay capture session.
	 */
	public boolean matchesOwner(Object channel) {
		Object owner = this.ownerChannel;
		if (owner == null) {
			return channel == null;
		}
		return owner == channel;
	}

	void bindOwnerChannelIfMissing(Object channel) {
		if (channel != null && this.ownerChannel == null) {
			this.ownerChannel = channel;
		}
	}

	public boolean isShadowOnly() {
		return shadowOnly;
	}

	public boolean isPlayable() {
		return playable;
	}

	public boolean hasEnteredPlay() {
		return enteredPlay;
	}

	public void markEnteredPlay(CaptureContextProvider.Context ctx) {
		this.enteredPlay = true;
		refreshContext(ctx);
	}

	/** Starts a new marked clip on an already-running standby session (mid-world F7 / Shift+R). */
	public boolean startManualClip(CaptureContextProvider.Context ctx) {
		synchronized (toggleLock) {
			if (closed.get() || recordingActive) {
				return false;
			}
			refreshContext(ctx);
			long markMs = elapsedMs();
			this.clipMarkStartMs = markMs;
			this.activeClipPlayFrames.set(0L);
			this.recordingActive = true;
			this.shadowOnly = false;
			if (markMs > 0L) {
				MomentFormat.HeaderInfo clipHeader = this.headerInfo.withClip("clip", markMs, -1L);
				this.headerInfo = clipHeader;
				writer.updateHeader(clipHeader);
				writer.addBookmark(new MomentFormat.Bookmark(markMs, "Clip Start", "clip_start"));
			}
			return true;
		}
	}

	/**
	 * Discards the current active recording/clip without saving and returns to playable standby,
	 * so the player can immediately start another recording in the same world.
	 */
	public boolean cancelActiveClip() {
		synchronized (toggleLock) {
			if (closed.get() || !recordingActive) {
				return false;
			}
			setPaused(false);
			this.recordingActive = false;
			this.shadowOnly = true;
			this.clipMarkStartMs = 0L;
			this.activeClipPlayFrames.set(0L);
			return true;
		}
	}

	/**
	 * Stops active recording and returns the live stream to standby mode, cloning a
	 * self-contained playable clip if at least {@value #MIN_SAVE_DURATION_MS} ms and
	 * PLAY state were captured; otherwise discards the stub and notifies listeners.
	 */
	public CompletableFuture<Path> stopToStandbyAndSaveClip(CaptureContextProvider.Context ctx) {
		long startMs;
		long endMs;
		long clipDurMs;
		MomentFormat.HeaderInfo clipHeader;
		String prefix;
		long savedEpoch;
		boolean noPlayFrames;
		synchronized (toggleLock) {
			if (closed.get() || !recordingActive) {
				return CompletableFuture.completedFuture(null);
			}
			setPaused(false);
			refreshContext(ctx);
			endMs = elapsedMs();
			startMs = this.clipMarkStartMs;
			clipDurMs = endMs - startMs;
			long clipFrames = activeClipPlayFrames.get();
			noPlayFrames = totalPlayFrames.get() == 0L;
			boolean hasEnough = !noPlayFrames
					&& (startMs > 0L || clipFrames > 0L)
					&& clipDurMs >= MIN_SAVE_DURATION_MS;

			this.recordingActive = false;
			this.shadowOnly = true;
			this.clipMarkStartMs = 0L;
			this.activeClipPlayFrames.set(0L);

			if (!hasEnough) {
				CaptureLog.LOGGER.info("discarding short/empty clip ({} ms, {} play frames, totalPlay={}); returning to standby",
						clipDurMs, clipFrames, totalPlayFrames.get());
				ClientboundCapture.notifyClipDiscarded(clipDurMs, noPlayFrames);
				return CompletableFuture.completedFuture(null);
			}

			String clipType = startMs > 0L ? "clip" : "session";
			savedEpoch = System.currentTimeMillis();
			clipHeader = this.headerInfo.withClip(
					UUID.randomUUID().toString(), savedEpoch, clipType, startMs, endMs);
			prefix = (startMs > 0L ? "clip_" : "") + sanitizeStem(bestWorldOrServerName(clipHeader));
		}
		ClientboundCapture.notifyClipSaving(clipDurMs);
		return cloneRangeToFile(clipHeader, startMs, endMs, false, prefix, savedEpoch);
	}

	public void refreshContext(CaptureContextProvider.Context ctx) {
		if (ctx == null || closed.get()) {
			return;
		}
		MomentFormat.HeaderInfo cur = this.headerInfo;
		String server = !ctx.serverName().isBlank() ? ctx.serverName() : cur.serverName();
		String world = !ctx.worldName().isBlank() ? ctx.worldName() : cur.worldName();
		String dim = !ctx.dimension().isBlank() ? ctx.dimension() : cur.dimension();
		String player = !ctx.playerName().isBlank() ? ctx.playerName() : cur.playerName();
		MomentFormat.HeaderInfo updated = cur.withContext(server, world, dim, player);
		if (!updated.equals(cur)) {
			this.headerInfo = updated;
			writer.updateHeader(updated);
		}
	}

	void onDimensionChanged(String dimension, CaptureContextProvider.Context ctx) {
		if (dimension == null || dimension.isBlank() || closed.get()) {
			return;
		}
		String previousDim = this.headerInfo.dimension();
		CaptureContextProvider.Context merged = ctx == null
				? new CaptureContextProvider.Context(headerInfo.serverName(), headerInfo.worldName(), dimension, headerInfo.playerName())
				: new CaptureContextProvider.Context(ctx.serverName(), ctx.worldName(), dimension, ctx.playerName());
		refreshContext(merged);
		if (enteredPlay && !previousDim.isBlank() && !previousDim.equals(dimension)) {
			long t = elapsedMs();
			String label = "Dimension: " + shortDimension(dimension);
			writer.addBookmark(new MomentFormat.Bookmark(t, label, "dimension"));
			ClientboundCapture.notifyBookmarkAdded(t, label);
		}
	}

	public long addBookmark(String label) {
		if (closed.get()) {
			return -1L;
		}
		long t = elapsedMs();
		String clean = (label == null || label.isBlank()) ? "Bookmark" : label.trim();
		writer.addBookmark(new MomentFormat.Bookmark(t, clean, "bookmark"));
		ClientboundCapture.notifyBookmarkAdded(t, clean);
		return t;
	}

	public void recordPlayerSample(
			double x, double y, double z,
			float yaw, float pitch, float headYaw, float bodyYaw,
			int selectedSlot, int poseOrdinal, int flags,
			float handSwingProgress, int itemUseTicks) {
		recordPlayerSample(
				x, y, z, yaw, pitch, headYaw, bodyYaw,
				selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
				0.0f, 0.0f, 0.0f, 0, 0);
	}

	public void recordPlayerSample(
			double x, double y, double z,
			float yaw, float pitch, float headYaw, float bodyYaw,
			int selectedSlot, int poseOrdinal, int flags,
			float handSwingProgress, int itemUseTicks,
			float limbSpeed, float limbPos, float leaningPitch,
			int hurtTime, int glidingTicks) {
		recordPlayerSample(
				x, y, z, yaw, pitch, headYaw, bodyYaw,
				selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
				limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks,
				1.0f, 1.0f, 0, 0.0f, 0.0f, 0.0f);
	}

	public void recordPlayerSample(
			double x, double y, double z,
			float yaw, float pitch, float headYaw, float bodyYaw,
			int selectedSlot, int poseOrdinal, int flags,
			float handSwingProgress, int itemUseTicks,
			float limbSpeed, float limbPos, float leaningPitch,
			int hurtTime, int glidingTicks,
			float equipMain, float equipOff, int swingSerial,
			float velX, float velY, float velZ) {
		if (closed.get()) {
			return;
		}
		long t;
		synchronized (clockLock) {
			if (paused && recordingActive) {
				return;
			}
			t = elapsedMsLocked();
		}
		writer.addPlayerSample(new MomentFormat.PlayerSample(
				t, x, y, z, yaw, pitch, headYaw, bodyYaw,
				selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
				limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks,
				equipMain, equipOff, swingSerial, velX, velY, velZ));
	}

	public void recordClientEvent(int type, int intArg, float floatA, float floatB, String text) {
		if (closed.get()) {
			return;
		}
		long t;
		synchronized (clockLock) {
			if (paused && recordingActive) {
				return;
			}
			t = elapsedMsLocked();
		}
		if (type == MomentFormat.EVT_SOUND && !allowSoundEvent(t, text)) {
			return;
		}
		writer.addClientEvent(new MomentFormat.ClientEvent(t, type, intArg, floatA, floatB, text));
	}

	private boolean allowSoundEvent(long tRelMs, String text) {
		String key = text == null ? "" : text;
		synchronized (soundLock) {
			for (int i = 0; i < SOUND_RECENT_RING; i++) {
				if (recentSoundTexts[i] != null
						&& tRelMs - recentSoundTimesMs[i] < SOUND_DEDUP_MS
						&& Objects.equals(recentSoundTexts[i], key)) {
					return false;
				}
			}
			if (soundWindowCount == MAX_LOCAL_SOUNDS_PER_SEC) {
				long oldest = soundWindowMs[soundWindowCursor];
				if (tRelMs - oldest < 1000L) {
					return false;
				}
			}
			recentSoundTexts[recentSoundCursor] = key;
			recentSoundTimesMs[recentSoundCursor] = tRelMs;
			recentSoundCursor = (recentSoundCursor + 1) % SOUND_RECENT_RING;

			soundWindowMs[soundWindowCursor] = tRelMs;
			soundWindowCursor = (soundWindowCursor + 1) % MAX_LOCAL_SOUNDS_PER_SEC;
			if (soundWindowCount < MAX_LOCAL_SOUNDS_PER_SEC) {
				soundWindowCount++;
			}
			return true;
		}
	}

	public CompletableFuture<Path> saveShadowClip(CaptureContextProvider.Context ctx, int shadowDurationSec) {
		if (closed.get()) {
			return CompletableFuture.failedFuture(new IllegalStateException("recording session already closed"));
		}
		if (totalPlayFrames.get() == 0L) {
			return CompletableFuture.failedFuture(new IllegalStateException("world is still loading"));
		}
		refreshContext(ctx);
		long nowMs = elapsedMs();
		int sec = Math.max(1, shadowDurationSec);
		long clipStartMs = Math.max(0L, nowMs - sec * 1000L);
		long savedEpoch = System.currentTimeMillis();
		MomentFormat.HeaderInfo shadowHeader = this.headerInfo.withShadowClip(
				UUID.randomUUID().toString(), savedEpoch, clipStartMs, nowMs);
		String prefix = "shadow_" + sanitizeStem(bestWorldOrServerName(shadowHeader));
		return cloneRangeToFile(shadowHeader, clipStartMs, nowMs, true, prefix, savedEpoch);
	}

	private CompletableFuture<Path> cloneRangeToFile(
			MomentFormat.HeaderInfo targetHeader,
			long startMs,
			long endMs,
			boolean isShadow,
			String filePrefix,
			long savedEpoch) {
		pendingClones.incrementAndGet();
		return writer.flushAndSnapshot().handleAsync((snapshot, flushErr) -> {
			if (flushErr != null) {
				pendingClones.decrementAndGet();
				throw flushErr instanceof CompletionException ce ? ce : new CompletionException(flushErr);
			}
			fileLifecycleLock.readLock().lock();
			try {
				Path sourceFile = Files.exists(partFile) ? partFile : finalFile;
				if (sourceFile == null || !Files.exists(sourceFile)) {
					throw new IllegalStateException("source recording no longer exists");
				}
				List<MomentFormat.Bookmark> bookmarks = new ArrayList<>(snapshot.bookmarks());
				if (isShadow) {
					bookmarks.add(new MomentFormat.Bookmark(startMs, "Shadow In", "shadow_in"));
					bookmarks.add(new MomentFormat.Bookmark(endMs, "Shadow Out", "shadow_out"));
				} else if (startMs > 0L) {
					bookmarks.add(new MomentFormat.Bookmark(endMs, "Clip End", "clip_end"));
				}

				long cloneId = CLONE_IDS.incrementAndGet();
				Path tempPart = recordingsDir.resolve(".shadow-" + id + "-" + cloneId + ".moment.part");
				MomentWriter.writeShadowClone(sourceFile, snapshot, targetHeader, bookmarks, tempPart, endMs);

				Path outFile = uniqueTargetPath(recordingsDir, filePrefix, savedEpoch);
				moveWithRetry(tempPart, outFile);
				if (isShadow) {
					CaptureLog.LOGGER.info("shadow clip saved ({}..{} ms): {}", startMs, endMs, outFile);
					ClientboundCapture.notifyShadowClipSaved(outFile, startMs, endMs);
				} else {
					CaptureLog.LOGGER.info("clip saved ({}..{} ms): {}", startMs, endMs, outFile);
					ClientboundCapture.notifySaved(outFile);
				}
				return outFile;
			} catch (IOException e) {
				lastError = e.getMessage();
				CaptureLog.LOGGER.error("failed to save clip {}", filePrefix, e);
				ClientboundCapture.notifyError(isShadow ? "Instant Clip Failed" : "Failed to Save Clip",
						e.getMessage() == null ? "I/O error" : e.getMessage());
				throw new CompletionException(e);
			} finally {
				fileLifecycleLock.readLock().unlock();
				pendingClones.decrementAndGet();
			}
		}, ioExecutor);
	}

	public CaptureHealth health() {
		return health(ClientboundCapture.config().shadowMode());
	}

	public CaptureHealth health(boolean shadowModeEnabled) {
		IOException fail = writer.failure();
		String err = fail != null ? fail.getMessage() : lastError;
		boolean active = isRecordingActive();
		boolean standbyShadow = !closed.get() && !recordingActive && shadowModeEnabled;
		long totalMs = elapsedMs();
		long displayMs = active ? Math.max(0L, totalMs - clipMarkStartMs) : totalMs;
		return new CaptureHealth(
				active,
				active && isPaused(),
				standbyShadow,
				displayMs,
				writer.bytesWritten(),
				writer.queueFillPercent(),
				writer.dropped(),
				writer.bookmarkCount(),
				writer.payloadAlg() == MomentFormat.ALG_DEFLATE,
				err);
	}

	@Override
	public void close() throws IOException {
		if (!closed.compareAndSet(false, true)) {
			return;
		}
		ClientboundCapture.stop(this);

		long endMs;
		long startMs;
		boolean shouldSave;
		synchronized (toggleLock) {
			endMs = elapsedMs();
			startMs = this.clipMarkStartMs;
			long clipDurMs = endMs - startMs;
			shouldSave = this.recordingActive
					&& totalPlayFrames.get() > 0
					&& (startMs > 0L || activeClipPlayFrames.get() > 0)
					&& clipDurMs >= MIN_SAVE_DURATION_MS;
		}

		if (!shouldSave) {
			long deadline = System.currentTimeMillis() + 3_000L;
			while (pendingClones.get() > 0 && System.currentTimeMillis() < deadline) {
				try {
					Thread.sleep(15L);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					break;
				}
			}
			fileLifecycleLock.writeLock().lock();
			try {
				if (pendingClones.get() > 0) {
					writer.close();
				} else {
					writer.abort();
				}
			} finally {
				fileLifecycleLock.writeLock().unlock();
			}
			CaptureLog.LOGGER.info("capture buffer discarded on close (standby={}, playFrames={}, durationMs={}): {}",
					!recordingActive, activeClipPlayFrames.get(), endMs - startMs, partFile.getFileName());
			return;
		}

		if (startMs > 0L) {
			MomentFormat.HeaderInfo clipHeader = this.headerInfo.withClip("clip", startMs, endMs);
			this.headerInfo = clipHeader;
			writer.updateHeader(clipHeader);
			writer.addBookmark(new MomentFormat.Bookmark(endMs, "Clip End", "clip_end"));
		}

		writer.close();
		fileLifecycleLock.writeLock().lock();
		try {
			if (Files.exists(partFile)) {
				String prefix = (startMs > 0L ? "clip_" : "") + sanitizeStem(bestWorldOrServerName(headerInfo));
				long stampEpoch = startMs > 0L ? System.currentTimeMillis() : createdEpochUtc;
				Path target = uniqueTargetPath(recordingsDir, prefix, stampEpoch);
				moveWithRetry(partFile, target);
				this.finalFile = target;
				CaptureLog.LOGGER.info("recording saved: {}", target);
				ClientboundCapture.notifySaved(target);
			}
		} finally {
			fileLifecycleLock.writeLock().unlock();
		}
	}

	public Path file() {
		Path finalized = finalFile;
		return finalized != null ? finalized : partFile;
	}

	public long elapsedMs() {
		synchronized (clockLock) {
			return elapsedMsLocked();
		}
	}

	private long elapsedMsLocked() {
		long now = nanoClock.getAsLong();
		long pausedNow = paused ? now - pausedAtNanos : 0;
		long elapsed = Math.max(0L, (now - startNanos - pausedTotalNanos - pausedNow) / 1_000_000L);
		if (elapsed < lastElapsedMs) {
			elapsed = lastElapsedMs;
		} else {
			lastElapsedMs = elapsed;
		}
		return elapsed;
	}

	public void cancel() {
		if (!closed.compareAndSet(false, true)) {
			return;
		}
		ClientboundCapture.stop(this);
		fileLifecycleLock.writeLock().lock();
		try {
			writer.abort();
			if (finalFile != null) {
				Files.deleteIfExists(finalFile);
			}
		} catch (IOException e) {
			CaptureLog.LOGGER.warn("failed to delete cancelled recording {}", partFile, e);
		} finally {
			fileLifecycleLock.writeLock().unlock();
		}
	}

	static String bestWorldOrServerName(MomentFormat.HeaderInfo info) {
		if (info != null) {
			if (!info.worldName().isBlank()) {
				return info.worldName();
			}
			if (!info.serverName().isBlank()) {
				return info.serverName();
			}
		}
		return "session";
	}

	static String sanitizeStem(String raw) {
		if (raw == null || raw.isBlank()) {
			return "world";
		}
		StringBuilder sb = new StringBuilder(raw.length());
		boolean prevUnderscore = false;
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			boolean ok = (c >= 'a' && c <= 'z')
					|| (c >= 'A' && c <= 'Z')
					|| (c >= '0' && c <= '9')
					|| c == '-' || c == '.';
			if (ok) {
				sb.append(c);
				prevUnderscore = false;
			} else if (!prevUnderscore) {
				sb.append('_');
				prevUnderscore = true;
			}
		}
		String cleaned = sb.toString().replaceAll("^[_.]+|[_.]+$", "");
		if (cleaned.isEmpty()) {
			return "world";
		}
		return cleaned.length() > 48 ? cleaned.substring(0, 48) : cleaned;
	}

	static Path uniqueTargetPath(Path dir, String stem, long epochUtc) {
		String stamp = FILE_TIMESTAMP.format(Instant.ofEpochMilli(epochUtc));
		Path candidate = dir.resolve(stem + "_" + stamp + MomentFormat.FILE_EXTENSION);
		if (!Files.exists(candidate)) {
			return candidate;
		}
		for (int n = 2; n < 10_000; n++) {
			Path next = dir.resolve(stem + "_" + stamp + "_" + n + MomentFormat.FILE_EXTENSION);
			if (!Files.exists(next)) {
				return next;
			}
		}
		return dir.resolve(stem + "_" + stamp + "_" + System.nanoTime() + MomentFormat.FILE_EXTENSION);
	}

	// retry briefly on Windows where defender/indexer can transiently lock a freshly closed file
	private static void moveWithRetry(Path src, Path dst) throws IOException {
		IOException last = null;
		for (int attempt = 0; attempt < 4; attempt++) {
			try {
				Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
				return;
			} catch (IOException e) {
				last = e;
				if (attempt == 3) {
					break;
				}
				try {
					Thread.sleep(50L * (attempt + 1));
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					throw e;
				}
			}
		}
		throw last;
	}

	private static String shortDimension(String dimension) {
		int colon = dimension.indexOf(':');
		return colon >= 0 && colon + 1 < dimension.length() ? dimension.substring(colon + 1) : dimension;
	}

	private static String detectGameVersion() {
		try {
			return SharedConstants.getCurrentVersion().name();
		} catch (Throwable ignored) {
			return "1.21.11";
		}
	}

	private static int detectProtocol() {
		try {
			return SharedConstants.getProtocolVersion();
		} catch (Throwable ignored) {
			return 0;
		}
	}
}
