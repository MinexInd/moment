package net.minex.moment.client.replay;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.CommonListenerCookie;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.telemetry.TelemetryEventSender;
import net.minecraft.client.telemetry.WorldSessionTelemetryManager;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.server.ServerLinks;
import net.minecraft.world.flag.FeatureFlags;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plays a .moment recording inside the running client. Configuration frames go
 * through the real {@link ClientConfigurationPacketListenerImpl}, which hands over
 * to a real {@link ClientPacketListener} and builds the world the same way
 * a join does. Play frames are then released in recorded time order.
 */
public final class ReplayPlayback {
	private static final int MAX_CONFIG_FRAMES = 50_000;
	private static final int MAX_FRAMES_PER_TICK = 16_000;
	private static final int MAX_DETERMINISTIC_TICKS_PER_STEP = 2_000;
	private static final long CATCHUP_SUPPRESS_LAG_MS = 250L;

	private final Minecraft client;
	private final Path file;
	private final MomentReader reader;
	private final FrameCursor cursor;
	private final EmbeddedChannel channel;
	private final ReplayConnection connection;
	private final long recordingEndMs;
	private final long playStartMs;
	private final MomentFormat.HeaderInfo header;
	private final List<MomentFormat.Bookmark> bookmarks;
	private final List<MomentFormat.PlayerSample> playerSamples;
	private final List<MomentFormat.ClientEvent> clientEvents;

	private double playTicks;
	private double currentTimeMs;
	private double smoothTimeMs;
	private long lastWallNanos;
	private boolean externalClock;
	private float speed = 1.0f;
	// Segment speeds are a project effect: cache the export timeline so the preview
	// clock can apply the same timing as the exporter without per-frame allocation.
	private ReplayProject cachedSpeedProject;
	private long cachedSpeedClipEnd = Long.MIN_VALUE;
	private List<ReplayProject.ClipSegment> cachedSpeedSegments;
	private boolean paused;
	private long lastFrameMs;
	private long framesApplied;
	private volatile boolean seeking;
	private volatile boolean catchupSuppressing;
	private boolean ended;
	private boolean stopped;
	private Throwable failure;

	private ReplayPlayback(Minecraft client, Path file) throws IOException {
		this.client = client;
		this.file = file;
		this.reader = new MomentReader(file);
		this.header = reader.header();
		this.bookmarks = List.copyOf(reader.bookmarks());
		this.playerSamples = List.copyOf(reader.playerSamples());
		this.clientEvents = List.copyOf(reader.clientEvents());
		this.cursor = new FrameCursor(reader);
		long endMs = Math.max(reader.durationMs(), lastSegmentEnd(reader));
		if (header.clipEndMs() > 0L) {
			endMs = Math.max(endMs, header.clipEndMs());
		}
		if (!playerSamples.isEmpty()) {
			endMs = Math.max(endMs, playerSamples.getLast().tRelMs());
		}
		this.recordingEndMs = endMs;
		this.connection = new ReplayConnection();
		this.channel = new EmbeddedChannel(
				new UnconfiguredPipelineHandler.Inbound(),
				new UnconfiguredPipelineHandler.Outbound(),
				connection);

		ClientConfigurationPacketListenerImpl configuration =
				new ClientConfigurationPacketListenerImpl(client, connection, connectionState(client));
		connection.setupInboundProtocol(ConfigurationProtocols.CLIENTBOUND, configuration);
		this.playStartMs = bootConfiguration();
		this.lastFrameMs = playStartMs;
		this.lastWallNanos = System.nanoTime();
	}

	public static ReplayPlayback open(Minecraft client, Path file) throws IOException {
		return new ReplayPlayback(client, file);
	}

	/** Feeds configuration frames until vanilla swaps in the play handler; returns that frame's time. */
	private long bootConfiguration() throws IOException {
		seeking = true;
		try {
			long lastT = 0;
			for (int i = 0; i < MAX_CONFIG_FRAMES; i++) {
				MomentReader.Frame frame = cursor.peek();
				if (frame == null) {
					break;
				}
				feed(frame);
				cursor.advance();
				framesApplied++;
				lastFrameMs = frame.tRelMs();
				lastT = frame.tRelMs();
				if (connection.getPacketListener() instanceof ClientPacketListener) {
					return lastT;
				}
			}
			throw new IOException("recording has no play phase (only configuration-phase captures can be played)");
		} finally {
			seeking = false;
		}
	}

	/** Advances and returns continuous nanosecond wall-clock replay time in ms. */
	public double advanceSmoothClock() {
		long now = System.nanoTime();
		if (lastWallNanos == 0L) {
			lastWallNanos = now;
			return smoothTimeMs;
		}
		long dtNanos = Math.max(0L, now - lastWallNanos);
		lastWallNanos = now;
		if (!stopped && !ended && !paused && !externalClock && !seeking && !ReplayManager.isMenuPaused()) {
			double dtMs = Math.min(100.0, dtNanos / 1_000_000.0);
			double duration = durationMs();
			double advance = dtMs * speed * segmentSpeedAt(smoothTimeMs);
			smoothTimeMs = duration > 0.0
					? Math.min(duration, smoothTimeMs + advance)
					: smoothTimeMs + advance;
			currentTimeMs = smoothTimeMs;
			playTicks = smoothTimeMs / 50.0;
		}
		return smoothTimeMs;
	}

	/** Resets the wall-clock anchor so the next rendered frame starts with zero elapsed delta. */
	public void resetWallClock() {
		this.lastWallNanos = System.nanoTime();
	}

	/** Call after a segment speed changes so the preview timeline is rebuilt. */
	public void invalidateSegmentSpeedCache() {
		this.cachedSpeedProject = null;
	}

	/** Playback speed of the project segment containing {@code srcMs} (1.0 when none). */
	private double segmentSpeedAt(double srcMs) {
		ReplayProject project = ReplayManager.activeProject();
		if (project == null) {
			return 1.0;
		}
		long clipEnd = clipEndMs();
		if (project != cachedSpeedProject || clipEnd != cachedSpeedClipEnd) {
			cachedSpeedProject = project;
			cachedSpeedClipEnd = clipEnd;
			cachedSpeedSegments = project.exportSegments(clipEnd);
		}
		if (cachedSpeedSegments != null) {
			for (ReplayProject.ClipSegment seg : cachedSpeedSegments) {
				if (srcMs >= seg.startMs() && srcMs < seg.endMs()) {
					return seg.speed();
				}
			}
		}
		return 1.0;
	}

	/** Releases every play frame whose recorded time has arrived. Called once per client tick. */
	public void tick() throws IOException {
		if (stopped || ended || paused || externalClock || seeking) {
			return;
		}
		if (isChannelClosed()) {
			ended = true;
			return;
		}
		double clock = advanceSmoothClock();
		pumpDueFrames(clock);
	}

	/**
	 * Pumps every S2C packet frame whose timestamp {@code <= playStartMs + clockMs} in exact
	 * chronological interleaving with recorded {@code EVT_SLOT_CLICK} inventory mutations.
	 * Invoked from both the render loop (120+ Hz instant item/world updates) and client tick fallback.
	 */
	public void pumpDueFrames(double clock) throws IOException {
		if (stopped || ended || paused || externalClock || seeking) {
			return;
		}
		if (isChannelClosed()) {
			ended = true;
			return;
		}
		long target = playStartMs + Math.round(clock);
		int applied = 0;
		try {
			while (applied < MAX_FRAMES_PER_TICK) {
				if (isChannelClosed()) {
					ended = true;
					return;
				}
				MomentReader.Frame frame = cursor.peek();
				if (frame == null) {
					long dur = durationMs();
					if (dur <= 0L || clock >= dur - 1.0) {
						ended = true;
					}
					return;
				}
				if (frame.tRelMs() > target) {
					return;
				}
				// Defensive guard: if packet cursor ever lags significantly behind the clock,
				// suppress stale transient audio/particles until catching up near target.
				catchupSuppressing = (target - frame.tRelMs()) > CATCHUP_SUPPRESS_LAG_MS;
				ReplayGuiController.applyInventoryEventsUpTo(client, this, frame.tRelMs());
				feed(frame);
				if (ended) {
					return;
				}
				cursor.advance();
				framesApplied++;
				lastFrameMs = frame.tRelMs();
				applied++;
			}
		} finally {
			catchupSuppressing = false;
		}
	}

	public boolean stepDeterministicTo(double targetMs, Minecraft client) throws IOException {
		if (stopped) {
			return false;
		}
		double duration = durationMs();
		if (targetMs < 0.0) {
			targetMs = 0.0;
		}
		if (duration > 0.0 && targetMs > duration) {
			ended = true;
			return false;
		}

		long prevTick = (long) Math.floor(currentTimeMs / 50.0);
		long nextTick = (long) Math.floor(targetMs / 50.0);
		Minecraft effectiveClient = client != null ? client : this.client;

		if (client != null && client.level != null) {
			long ticksToRun = Math.min(MAX_DETERMINISTIC_TICKS_PER_STEP, Math.max(0L, nextTick - prevTick));
			for (long i = 1; i <= ticksToRun; i++) {
				double tickMs = Math.min(targetMs, (prevTick + i) * 50.0);
				pumpFramesUpTo(playStartMs + Math.round(tickMs), duration, tickMs, effectiveClient);
				if (ended) {
					break;
				}
				currentTimeMs = tickMs;
				smoothTimeMs = tickMs;
				playTicks = tickMs / 50.0;
				ReplayPlayerController.applyAt(effectiveClient, this, tickMs);
				ReplayGuiController.applyAt(effectiveClient, this, tickMs);

				client.level.tick(() -> true);
				client.level.tickEntities();
				if (effectiveClient != null && effectiveClient.player != null) {
					ReplayPlayerController.tickInventoryItemAnimations(effectiveClient.player);
				}
				if (client.particleEngine != null) {
					client.particleEngine.tick();
				}
				if (client.gui != null) {
					//? if >=26.2 {
					/*client.gui.tick();*/
					//? } else {
					client.gui.tick(false);
					//? }
				}
				//? if <26.3 {
				if (client.getTextureManager() != null) {
					client.getTextureManager().tick();
				}
				//? }
				if (client.gameRenderer != null) {
					client.gameRenderer.tick();
					//? if <26.1 {
					if (client.levelRenderer != null) {
						client.levelRenderer.tick(VersionCompat.mainCamera(client));
					}
					//? }
				}
				if (VersionCompat.screen(client) != null && ReplayGuiController.isReplayedScreen(VersionCompat.screen(client))) {
					VersionCompat.screen(client).tick();
				}
			}
		}

		pumpFramesUpTo(playStartMs + Math.round(targetMs), duration, targetMs, effectiveClient);

		currentTimeMs = targetMs;
		smoothTimeMs = targetMs;
		lastWallNanos = System.nanoTime();
		playTicks = targetMs / 50.0;
		ReplayPlayerController.applyAt(effectiveClient, this, targetMs);
		ReplayGuiController.applyAt(effectiveClient, this, targetMs);
		return !(duration <= 0.0 && ended);
	}

	private void pumpFramesUpTo(long targetFrameT, double duration, double targetMs, Minecraft effectiveClient) throws IOException {
		while (!isChannelClosed()) {
			MomentReader.Frame frame = cursor.peek();
			if (frame == null) {
				if (duration <= 0.0 || targetMs >= duration) {
					ended = true;
				}
				break;
			}
			if (frame.tRelMs() > targetFrameT) {
				break;
			}
			ReplayGuiController.applyInventoryEventsUpTo(effectiveClient, this, frame.tRelMs());
			feed(frame);
			if (ended) {
				break;
			}
			cursor.advance();
			framesApplied++;
			lastFrameMs = frame.tRelMs();
		}
	}

	public void setExternalClock(boolean enabled) {
		this.externalClock = enabled;
		this.lastWallNanos = System.nanoTime();
	}

	public boolean isExternalClock() {
		return externalClock;
	}

	public float deterministicTickDelta() {
		double rem = currentTimeMs % 50.0;
		if (rem < 0.0) {
			rem += 50.0;
		}
		return (float) Math.max(0.0, Math.min(0.9999, rem / 50.0));
	}

	public double currentTimeMs() {
		return currentTimeMs;
	}

	public boolean isSeeking() {
		return seeking || catchupSuppressing;
	}

	/** Fast-forwards to a recorded time. Backward seeks are the caller's job (reopen). */
	public void seekTo(long targetMs) throws IOException {
		if (stopped || isChannelClosed()) {
			ended = true;
			return;
		}
		long clamped = Math.max(0, Math.min(durationMs(), targetMs));
		if (clamped < clockMs()) {
			return;
		}
		playTicks = clamped / 50.0;
		currentTimeMs = clamped;
		smoothTimeMs = clamped;
		ended = false;
		long target = playStartMs + clamped;
		ReplayPlayerController.onSeek();
		seeking = true;
		try {
			// Pump every frame up to target without an arbitrary frame cap so long pre-rolls
			// (e.g. 3M+ frames before clipOriginMs) finish silently and completely before playback resumes.
			while (!isChannelClosed()) {
				MomentReader.Frame frame = cursor.peek();
				if (frame == null) {
					ReplayGuiController.applyInventoryEventsUpTo(client, this, target);
					long dur = durationMs();
					if (dur <= 0L || clamped >= dur) {
						ended = true;
					}
					return;
				}
				if (frame.tRelMs() > target) {
					ReplayGuiController.applyInventoryEventsUpTo(client, this, target);
					return;
				}
				ReplayGuiController.applyInventoryEventsUpTo(client, this, frame.tRelMs());
				feed(frame);
				if (ended) {
					return;
				}
				cursor.advance();
				framesApplied++;
				lastFrameMs = frame.tRelMs();
			}
			ended = true;
		} finally {
			seeking = false;
			lastWallNanos = System.nanoTime();
		}
	}

	public boolean isChannelClosed() {
		return stopped || !connection.isConnected() || !channel.isOpen();
	}

	private void feed(MomentReader.Frame frame) throws IOException {
		if (isChannelClosed()) {
			ended = true;
			return;
		}
		try {
			channel.writeInbound(Unpooled.wrappedBuffer(frame.data()));
		} catch (Throwable t) {
			if (t instanceof java.nio.channels.ClosedChannelException || isChannelClosed()) {
				ended = true;
				return;
			}
			failure = t;
			throw t instanceof IOException io ? io : new IOException("replay frame at " + frame.tRelMs() + " ms failed", t);
		}
	}

	public void stop() {
		if (stopped) {
			return;
		}
		stopped = true;
		try {
			if (connection.isConnected()) {
				connection.disconnect(Component.translatable("moment.replay.end"));
				connection.handleDisconnection();
			}
		} finally {
			try {
				channel.finishAndReleaseAll();
			} finally {
				try {
					reader.close();
				} catch (IOException ignored) {
					// reader is only read on the client thread; nothing to recover here
				}
			}
		}
	}

	private static CommonListenerCookie connectionState(Minecraft client) {
		UUID uuid = client.getUser().getProfileId();
		GameProfile profile = new GameProfile(uuid == null ? new UUID(0L, 0L) : uuid, client.getUser().getName());
		ServerData serverInfo = new ServerData("Moment Replay", "moment:replay", ServerData.Type.OTHER);
		return new CommonListenerCookie(
				new LevelLoadTracker(),
				profile,
				//? if >=26.2 {
				/*new WorldSessionTelemetryManager(TelemetryEventSender.DISABLED, false, null, null, null),*/
				//? } else {
				new WorldSessionTelemetryManager(TelemetryEventSender.DISABLED, false, null, null),
				//? }
				RegistryAccess.EMPTY,
				FeatureFlags.DEFAULT_FLAGS,
				null,
				serverInfo,
				null,
				Map.of(),
				null,
				Map.of(),
				ServerLinks.EMPTY,
				Map.of(),
				//? if >=26.4 {
				/*true,
				net.minecraft.commands.SuggestionBox.EMPTY);*/
				//? } else {
				true);
				//? }
	}

	private static long lastSegmentEnd(MomentReader reader) {
		long end = 0;
		for (MomentReader.Segment segment : reader.segments()) {
			end = Math.max(end, segment.tEndMs());
		}
		return end;
	}

	public Path file() {
		return file;
	}

	public String fileName() {
		return file.getFileName().toString();
	}

	public MomentFormat.HeaderInfo header() {
		return header;
	}

	public List<MomentFormat.Bookmark> bookmarks() {
		return bookmarks;
	}

	public List<MomentFormat.PlayerSample> playerSamples() {
		return playerSamples;
	}

	public List<MomentFormat.ClientEvent> clientEvents() {
		return clientEvents;
	}

	public long playStartMs() {
		return playStartMs;
	}

	public double absoluteStreamMs(double replayTimeMs) {
		return playStartMs + Math.max(0.0, replayTimeMs);
	}

	/** Clamps inventory-event playback so EVT_SLOT_CLICK never executes ahead of an unpumped S2C packet. */
	public double safeInventoryEventCeilingMs(double requestedAbsMs) {
		if (stopped || seeking) {
			return lastFrameMs;
		}
		try {
			MomentReader.Frame next = cursor.peek();
			if (next != null && next.tRelMs() <= requestedAbsMs) {
				return next.tRelMs() - 1L;
			}
		} catch (IOException ignored) {
			return lastFrameMs;
		}
		return requestedAbsMs;
	}

	public long positionMs() {
		return Math.max(0, lastFrameMs - playStartMs);
	}

	/** Playback clock in recorded milliseconds, independent of how far packets have been applied. */
	public long clockMs() {
		return Math.max(0, Math.min(durationMs(), Math.round(currentTimeMs)));
	}

	public boolean isPaused() {
		return paused;
	}

	public void setPaused(boolean paused) {
		this.paused = paused;
		this.lastWallNanos = System.nanoTime();
		if (paused) {
			stopAllSoundsQuietly();
		}
	}

	public void togglePaused() {
		paused = !paused;
		this.lastWallNanos = System.nanoTime();
		if (paused) {
			stopAllSoundsQuietly();
		}
	}

	private static void stopAllSoundsQuietly() {
		Minecraft client = Minecraft.getInstance();
		if (client != null && client.getSoundManager() != null) {
			client.getSoundManager().stop();
		}
	}

	public float speed() {
		return speed;
	}

	public void setSpeed(float speed) {
		this.speed = Math.max(0.05f, Math.min(8.0f, speed));
		this.lastWallNanos = System.nanoTime();
	}

	public long durationMs() {
		return Math.max(0, recordingEndMs - playStartMs);
	}

	/** Playback-clock start of the user-visible clip (hides shadow/mid-session pre-roll). */
	public long clipOriginMs() {
		long start = header.clipStartMs() > playStartMs ? header.clipStartMs() - playStartMs : 0L;
		return Math.max(0L, Math.min(durationMs(), start));
	}

	/** Playback-clock end of the user-visible clip. */
	public long clipEndMs() {
		long origin = clipOriginMs();
		long dur = durationMs();
		if (header.clipEndMs() > header.clipStartMs()) {
			long end = header.clipEndMs() > playStartMs ? header.clipEndMs() - playStartMs : dur;
			return Math.max(origin, Math.min(dur, end));
		}
		return dur;
	}

	/** Duration of the user-visible clip in ms (without pre-roll). */
	public long clipDurationMs() {
		return Math.max(0L, clipEndMs() - clipOriginMs());
	}

	public long clipRelativeMs(long playbackMs) {
		return Math.max(0L, Math.min(clipDurationMs(), playbackMs - clipOriginMs()));
	}

	public long playbackMsFromClip(long clipRelMs) {
		return Math.max(clipOriginMs(), Math.min(clipEndMs(), clipOriginMs() + Math.max(0L, clipRelMs)));
	}

	public long framesApplied() {
		return framesApplied;
	}

	public long droppedOutgoing() {
		return connection.sentPackets();
	}

	public boolean ended() {
		return ended;
	}

	public Throwable failure() {
		return failure;
	}

	/** Reads one segment at a time so a long recording never sits fully in memory. */
	private static final class FrameCursor {
		private final MomentReader reader;
		private final List<MomentReader.Segment> segments;
		private int segmentIndex;
		private List<MomentReader.Frame> frames = List.of();
		private int frameIndex;

		FrameCursor(MomentReader reader) {
			this.reader = reader;
			this.segments = reader.segments();
		}

		MomentReader.Frame peek() throws IOException {
			while (frameIndex >= frames.size()) {
				if (segmentIndex >= segments.size()) {
					return null;
				}
				frames = reader.readSegment(segments.get(segmentIndex++));
				frameIndex = 0;
			}
			return frames.get(frameIndex);
		}

		void advance() {
			frameIndex++;
		}
	}
}
