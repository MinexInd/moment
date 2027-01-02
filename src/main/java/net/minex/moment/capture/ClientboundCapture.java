package net.minex.moment.capture;

import net.minecraft.network.ConnectionProtocol;
//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import net.minex.moment.rec.MomentReader;
import net.minex.moment.rec.MomentWriter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import java.util.stream.Stream;

/**
 * Owns the single active {@link CaptureSession}, configuration, context provider,
 * shadow-clip saves, bookmarks, proxy/server switch rotation, and orphan recovery.
 *
 * <p>Every world join starts a playable background session at {@code CONFIGURATION}
 * so mid-world manual recordings and shadow clips always contain full registry,
 * join, chunk, and entity sync packets. When {@code autoRecord} is off or the user
 * stops a clip mid-world, the session stays in silent standby and discards its
 * temporary buffer on disconnect if nothing was saved.
 */
public final class ClientboundCapture {
	/** Client-side observers for recording lifecycle UI. Called from whichever thread emits the event. */
	public interface Listener {
		default void onRecordingStarted(Path file) {
		}

		default void onClipSaving(long durationMs) {
		}

		default void onClipDiscarded(long durationMs, boolean noPlayFrames) {
		}

		default void onRecordingSaved(Path file) {
		}

		default void onShadowClipSaved(Path file, long startMs, long endMs) {
		}

		default void onBookmarkAdded(long tRelMs, String label) {
		}

		default void onBackpressure(int queueFillPercent, long droppedFrames) {
		}

		default void onCaptureError(String title, String detail) {
		}
	}

	private static final long BACKPRESSURE_WARN_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(2);

	private static final AtomicReference<CaptureSession> ACTIVE = new AtomicReference<>();
	private static volatile boolean sessionArmed;
	private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
	private static final AtomicBoolean ORPHANS_RECOVERED = new AtomicBoolean();
	private static final AtomicLong LAST_BACKPRESSURE_WARN_NANOS = new AtomicLong();
	private static final Set<CompletableFuture<Void>> PENDING_CLOSES = ConcurrentHashMap.newKeySet();
	private static final Set<Path> FINALIZING_FILES = ConcurrentHashMap.newKeySet();
	private static final ExecutorService FINALIZER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "moment-finalizer");
		t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
		// daemon so a JVM crash doesn't hang; onClientStopping() explicitly joins pending closes
		t.setDaemon(true);
		return t;
	});

	private static volatile CaptureContextProvider contextProvider = () -> CaptureContextProvider.Context.EMPTY;
	private static volatile CaptureConfig config = CaptureConfig.DEFAULT;
	private static volatile Path recordingsDirOverride;
	private static volatile LongSupplier nanoClockOverride;

	public static void setTestHooks(Path recordingsDir, LongSupplier nanoClock) {
		recordingsDirOverride = recordingsDir;
		nanoClockOverride = nanoClock;
		ORPHANS_RECOVERED.set(false);
	}

	public static void clearTestHooks() {
		CaptureSession session = ACTIVE.getAndSet(null);
		if (session != null) {
			session.cancel();
		}
		awaitPendingCloses(5_000L);
		recordingsDirOverride = null;
		nanoClockOverride = null;
		sessionArmed = false;
		config = CaptureConfig.DEFAULT;
		contextProvider = () -> CaptureContextProvider.Context.EMPTY;
	}

	public static CaptureSession active() {
		return ACTIVE.get();
	}

	/**
	 * Returns the active {@link CaptureSession} only if it is owned by {@code channel}.
	 * Prevents unrelated connections (e.g. multiplayer server-list ping sockets) from
	 * injecting packets into the live gameplay capture stream.
	 */
	public static CaptureSession activeForChannel(Object channel) {
		CaptureSession session = ACTIVE.get();
		return session != null && session.matchesOwner(channel) ? session : null;
	}

	public static boolean isRecordingActive() {
		CaptureSession session = ACTIVE.get();
		return session != null && session.isRecordingActive();
	}

	public static void addListener(Listener listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	public static void setContextProvider(CaptureContextProvider provider) {
		contextProvider = provider != null ? provider : () -> CaptureContextProvider.Context.EMPTY;
	}

	public static boolean isSessionArmed() {
		return sessionArmed;
	}

	public static void setSessionArmed(boolean armed) {
		sessionArmed = armed;
	}

	public static void setConfig(CaptureConfig newConfig) {
		config = newConfig != null ? newConfig : CaptureConfig.DEFAULT;
	}

	public static CaptureConfig config() {
		return config;
	}

	public static void onListenerTransition(ConnectionProtocol phase) {
		onListenerTransition(phase, null);
	}

	public static void onListenerTransition(ConnectionProtocol phase, Object ownerChannel) {
		recoverOrphanedRecordingsOnce();
		CaptureConfig cfg = config;
		if (phase == ConnectionProtocol.CONFIGURATION) {
			CaptureSession current = ACTIVE.get();
			CaptureSession toClose = null;
			if (current != null) {
				if (current.matchesOwner(ownerChannel) && !current.hasEnteredPlay()) {
					// Duplicate config transition during initial handshake on the same connection.
					current.refreshContext(readContext());
					return;
				}
				// proxy reconfiguration on the same connection: rotate before incoming CONFIG packets arrive
				current.refreshContext(readContext());
				if (ACTIVE.compareAndSet(current, null)) {
					toClose = current;
				}
			}
			boolean standby = !cfg.autoRecord() && !sessionArmed;
			beginIfAbsent("config", true, standby, ownerChannel);
			if (toClose != null) {
				closeSessionAsync(toClose);
			}
		} else if (phase == ConnectionProtocol.PLAY) {
			CaptureSession current = ACTIVE.get();
			if (current != null && current.matchesOwner(ownerChannel)) {
				current.markEnteredPlay(readContext());
			} else {
				CaptureSession toClose = null;
				if (current != null) {
					current.refreshContext(readContext());
					if (ACTIVE.compareAndSet(current, null)) {
						toClose = current;
					}
				}
				boolean standby = !cfg.autoRecord() && !sessionArmed;
				beginIfAbsent("play", false, standby, ownerChannel);
				CaptureSession started = ACTIVE.get();
				if (started != null && started.matchesOwner(ownerChannel)) {
					started.markEnteredPlay(readContext());
				}
				if (toClose != null) {
					closeSessionAsync(toClose);
				}
			}
		}
	}

	/**
	 * Toggle recording (F7 / Shift+R / Pause Menu):
	 * - Inside a live world: stops & saves a playable clip while keeping the background stream
	 *   in standby, or starts a new marked clip from standby.
	 * - Outside a world (e.g. Title Screen): toggles {@code autoRecord} without blocking
	 *   background CONFIGURATION capture on future joins.
	 */
	public static void toggle() {
		toggleAsync();
	}

	public static CompletableFuture<Path> toggleAsync() {
		CaptureSession session = ACTIVE.get();
		if (session != null && !session.isClosed()) {
			if (session.isRecordingActive()) {
				return session.stopToStandbyAndSaveClip(readContext());
			}
			if (session.startManualClip(readContext())) {
				notifyStarted(session.file());
			} else {
				notifyError("Could Not Start Recording", "Session closed - rejoin world to record");
			}
			return CompletableFuture.completedFuture(null);
		}
		CaptureConfig cur = config;
		config = new CaptureConfig(!cur.autoRecord(), cur.shadowMode(), cur.shadowDurationSec(), cur.maxFileSizeBytes());
		return CompletableFuture.completedFuture(null);
	}

	/** Saves the trailing N seconds into a standalone playable shadow clip without stopping live capture. */
	public static CompletableFuture<Path> saveShadowClip() {
		CaptureSession session = ACTIVE.get();
		if (session == null) {
			return CompletableFuture.failedFuture(new IllegalStateException("no active capture session"));
		}
		return session.saveShadowClip(readContext(), config.shadowDurationSec());
	}

	/** Records an in-game highlight bookmark at the active session's current timestamp. */
	public static long addBookmark(String label) {
		CaptureSession session = ACTIVE.get();
		if (session == null) {
			return -1L;
		}
		session.refreshContext(readContext());
		return session.addBookmark(label);
	}

	/** Records a high-frequency local player pose/state sample stamped on the active session clock. */
	public static void recordPlayerSample(
			double x, double y, double z,
			float yaw, float pitch, float headYaw, float bodyYaw,
			int selectedSlot, int poseOrdinal, int flags,
			float handSwingProgress, int itemUseTicks) {
		recordPlayerSample(
				x, y, z, yaw, pitch, headYaw, bodyYaw,
				selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
				0.0f, 0.0f, 0.0f, 0, 0);
	}

	/** Records a high-frequency local player pose and vanilla animation sample stamped on the active session clock. */
	public static void recordPlayerSample(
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

	/** Records a high-frequency local player pose, animation, equip/swing, and velocity sample stamped on the active session clock. */
	public static void recordPlayerSample(
			double x, double y, double z,
			float yaw, float pitch, float headYaw, float bodyYaw,
			int selectedSlot, int poseOrdinal, int flags,
			float handSwingProgress, int itemUseTicks,
			float limbSpeed, float limbPos, float leaningPitch,
			int hurtTime, int glidingTicks,
			float equipMain, float equipOff, int swingSerial,
			float velX, float velY, float velZ) {
		CaptureSession session = ACTIVE.get();
		if (session != null) {
			session.recordPlayerSample(
					x, y, z, yaw, pitch, headYaw, bodyYaw,
					selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
					limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks,
					equipMain, equipOff, swingSerial, velX, velY, velZ);
		}
	}

	/** Records a client-side discrete event (hand swing, hotbar swap, GUI open/close/cursor, chat draft). */
	public static void recordClientEvent(int type, int intArg, float floatA, float floatB, String text) {
		CaptureSession session = ACTIVE.get();
		if (session != null) {
			session.recordClientEvent(type, intArg, floatA, floatB, text);
		}
	}

	/** Returns a health snapshot for the active recording/standby stream, or {@link CaptureHealth#INACTIVE}. */
	public static CaptureHealth health() {
		CaptureSession session = ACTIVE.get();
		return session != null ? session.health(config.shadowMode()) : CaptureHealth.INACTIVE;
	}

	/** Updates active dimension metadata and inserts a dimension marker on mid-session switches. */
	public static void onDimensionChanged(String dimension) {
		CaptureSession session = ACTIVE.get();
		if (session != null) {
			session.onDimensionChanged(dimension, readContext());
		}
	}

	/** Throws away the active recording session entirely (file included). */
	public static void cancel() {
		CaptureSession session = ACTIVE.get();
		if (session != null) {
			session.cancel();
		}
	}

	/**
	 * Discards the current active recording/clip without saving and keeps the background
	 * session in playable standby so the user can start a new recording in the same world.
	 */
	public static boolean cancelActiveClip() {
		CaptureSession session = ACTIVE.get();
		return session != null && session.cancelActiveClip();
	}

	public static void onConnectionClosed() {
		CaptureSession session = ACTIVE.getAndSet(null);
		if (session != null) {
			session.refreshContext(readContext());
			closeSession(session);
		}
		awaitPendingCloses(15_000L);
	}

	public static void bindOwnerChannelIfMissing(Object channel) {
		CaptureSession session = ACTIVE.get();
		if (session != null && channel != null) {
			session.bindOwnerChannelIfMissing(channel);
		}
	}

	// Called from ClientPlayConnectionEvents.DISCONNECT while client.world is still non-null for accurate metadata.
	public static void onWorldDisconnect() {
		CaptureSession session = ACTIVE.getAndSet(null);
		if (session != null) {
			session.refreshContext(readContext());
			closeSessionAsync(session);
		}
	}

	// finalize off the Netty EventLoop so compression and fsync don't stall I/O threads
	public static void onConnectionClosed(Object ownerChannel) {
		CaptureSession session = ACTIVE.get();
		if (session != null && session.matchesOwner(ownerChannel) && ACTIVE.compareAndSet(session, null)) {
			session.refreshContext(readContext());
			closeSessionAsync(session);
		}
	}

	public static void onClientStopping() {
		CaptureSession session = ACTIVE.getAndSet(null);
		if (session != null) {
			session.refreshContext(readContext());
			closeSession(session);
		}
		awaitPendingCloses(15_000L);
	}

	public static void awaitPendingCloses(long timeoutMs) {
		if (PENDING_CLOSES.isEmpty()) {
			return;
		}
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMs));
		for (CompletableFuture<Void> f : List.copyOf(PENDING_CLOSES)) {
			long remMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
			if (remMs <= 0L) {
				break;
			}
			try {
				f.get(remMs, TimeUnit.MILLISECONDS);
			} catch (Exception e) {
				CaptureLog.LOGGER.debug("pending recording finalizer wait interrupted: {}", e.toString());
			}
		}
	}

	private static void closeSessionAsync(CaptureSession session) {
		Path partPath = session.file().toAbsolutePath().normalize();
		FINALIZING_FILES.add(partPath);
		CompletableFuture<Void> future = new CompletableFuture<>();
		PENDING_CLOSES.add(future);
		FINALIZER.execute(() -> {
			try {
				closeSession(session);
			} finally {
				FINALIZING_FILES.remove(partPath);
				PENDING_CLOSES.remove(future);
				future.complete(null);
			}
		});
	}

	private static void closeSession(CaptureSession session) {
		try {
			session.close();
		} catch (IOException e) {
			CaptureLog.LOGGER.error("failed to finalize recording {}", session.file(), e);
		}
	}

	private static void beginIfAbsent(String origin, boolean playable, boolean standby, Object ownerChannel) {
		if (ACTIVE.get() != null) {
			return;
		}
		try {
			Path dir = recordingsDirOverride != null ? recordingsDirOverride : CaptureSession.defaultRecordingsDir();
			LongSupplier clock = nanoClockOverride != null ? nanoClockOverride : Util::getNanos;
			CaptureSession session = CaptureSession.start(
					dir, origin, playable, standby, readContext(), config, clock, Util.ioPool(), ownerChannel);
			if (!ACTIVE.compareAndSet(null, session)) {
				session.cancel();
				return;
			}
			if (!standby) {
				notifyStarted(session.file());
			}
		} catch (IOException e) {
			CaptureLog.LOGGER.error("failed to start recording", e);
			notifyError("Recording Failed to Start", e.getMessage() == null ? "I/O error" : e.getMessage());
		}
	}

	private static CaptureContextProvider.Context readContext() {
		try {
			CaptureContextProvider.Context ctx = contextProvider.current();
			return ctx != null ? ctx : CaptureContextProvider.Context.EMPTY;
		} catch (RuntimeException e) {
			return CaptureContextProvider.Context.EMPTY;
		}
	}

	/** Recovers orphaned {@code .live-*.part} crash files and cleans stale shadow temp files. */
	public static void recoverOrphanedRecordingsOnce() {
		if (!ORPHANS_RECOVERED.compareAndSet(false, true)) {
			return;
		}
		Path dir = recordingsDirOverride != null ? recordingsDirOverride : CaptureSession.defaultRecordingsDir();
		recoverOrphanedRecordings(dir);
	}

	static void recoverOrphanedRecordings(Path dir) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		CaptureSession active = ACTIVE.get();
		Path activeFile = active == null ? null : active.file().toAbsolutePath().normalize();
		try (Stream<Path> files = Files.list(dir)) {
			for (Path path : files.toList()) {
				String name = path.getFileName().toString();
				Path normalized = path.toAbsolutePath().normalize();
				if ((activeFile != null && normalized.equals(activeFile)) || FINALIZING_FILES.contains(normalized)) {
					continue;
				}
				if (name.startsWith(".shadow-") && (name.endsWith(".moment.part") || name.endsWith(".mrec.part"))) {
					Files.deleteIfExists(path);
					continue;
				}
				if (name.startsWith(".live-") && (name.endsWith(".moment.part") || name.endsWith(".mrec.part"))) {
					recoverSingleOrphan(dir, path);
				}
			}
		} catch (IOException e) {
			CaptureLog.LOGGER.warn("orphan recording scan failed in {}", dir, e);
		}
	}

	private static void recoverSingleOrphan(Path dir, Path partFile) {
		Path sidecar = MomentWriter.sidecarPathFor(partFile);
		Path plrSidecar = MomentWriter.plrSidecarPathFor(partFile);
		try {
			String stem;
			long epoch;
			boolean keep;
			try (MomentReader reader = new MomentReader(partFile)) {
				keep = reader.header().playable()
						&& !reader.segments().isEmpty()
						&& reader.durationMs() >= CaptureSession.MIN_SAVE_DURATION_MS;
				stem = CaptureSession.sanitizeStem(CaptureSession.bestWorldOrServerName(reader.header())) + "_recovered";
				epoch = reader.header().createdEpochUtc() > 0
						? reader.header().createdEpochUtc()
						: Files.getLastModifiedTime(partFile).toMillis();
			}
			if (!keep) {
				Files.deleteIfExists(partFile);
				Files.deleteIfExists(sidecar);
				Files.deleteIfExists(plrSidecar);
				return;
			}
			Path target = CaptureSession.uniqueTargetPath(dir, stem, epoch);
			Files.move(partFile, target, StandardCopyOption.REPLACE_EXISTING);
			if (Files.isRegularFile(sidecar)) {
				Files.move(sidecar, MomentWriter.sidecarPathFor(target), StandardCopyOption.REPLACE_EXISTING);
			}
			if (Files.isRegularFile(plrSidecar)) {
				Files.move(plrSidecar, MomentWriter.plrSidecarPathFor(target), StandardCopyOption.REPLACE_EXISTING);
			}
			CaptureLog.LOGGER.info("recovered crashed recording {} -> {}", partFile.getFileName(), target.getFileName());
		} catch (IOException e) {
			CaptureLog.LOGGER.warn("discarding unreadable orphan recording {}", partFile.getFileName(), e);
			try {
				Files.deleteIfExists(partFile);
				Files.deleteIfExists(sidecar);
				Files.deleteIfExists(plrSidecar);
			} catch (IOException delErr) {
				CaptureLog.LOGGER.debug("could not delete unreadable orphan {}: {}", partFile.getFileName(), delErr.toString());
			}
		} catch (RuntimeException e) {
			// Keep the file: an unchecked parse failure may still be recoverable by a later reader
			// or a fixed build, and one bad orphan must not abort recovery of the rest.
			CaptureLog.LOGGER.warn("skipping orphan recording {} that failed to parse; file kept", partFile.getFileName(), e);
		}
	}

	static void stop(CaptureSession session) {
		ACTIVE.compareAndSet(session, null);
	}

	static void notifySaved(Path file) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onRecordingSaved(file);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("recording save listener failed", e);
			}
		}
	}

	static void notifyStarted(Path file) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onRecordingStarted(file);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("recording start listener failed", e);
			}
		}
	}

	static void notifyClipSaving(long durationMs) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onClipSaving(durationMs);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("clip saving listener failed", e);
			}
		}
	}

	static void notifyClipDiscarded(long durationMs, boolean noPlayFrames) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onClipDiscarded(durationMs, noPlayFrames);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("clip discarded listener failed", e);
			}
		}
	}

	static void notifyError(String title, String detail) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onCaptureError(title, detail);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("capture error listener failed", e);
			}
		}
	}

	static void notifyShadowClipSaved(Path file, long startMs, long endMs) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onShadowClipSaved(file, startMs, endMs);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("shadow clip listener failed", e);
			}
		}
	}

	static void notifyBookmarkAdded(long tRelMs, String label) {
		for (Listener listener : LISTENERS) {
			try {
				listener.onBookmarkAdded(tRelMs, label);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("bookmark listener failed", e);
			}
		}
	}

	static void maybeNotifyBackpressure(int queueFillPercent, long droppedFrames) {
		long now = System.nanoTime();
		long prev = LAST_BACKPRESSURE_WARN_NANOS.get();
		if (now - prev < BACKPRESSURE_WARN_INTERVAL_NANOS) {
			return;
		}
		if (!LAST_BACKPRESSURE_WARN_NANOS.compareAndSet(prev, now)) {
			return;
		}
		for (Listener listener : LISTENERS) {
			try {
				listener.onBackpressure(queueFillPercent, droppedFrames);
			} catch (RuntimeException e) {
				CaptureLog.LOGGER.warn("backpressure listener failed", e);
			}
		}
	}

	private ClientboundCapture() {
	}
}
