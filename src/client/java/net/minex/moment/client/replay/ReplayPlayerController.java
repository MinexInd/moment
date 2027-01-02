package net.minex.moment.client.replay;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.ClientAvatarState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.core.component.DataComponents;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//? } else {
/*import net.minecraft.resources.ResourceLocation;*/
//? }
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ElytraAnimationState;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.phys.Vec3;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.mixin.ClientPlayerLikeStateAccessor;
import net.minex.moment.client.mixin.HeldItemRendererAccessor;
import net.minex.moment.client.mixin.LimbAnimatorAccessor;
import net.minex.moment.client.mixin.LivingEntityReplayAccessor;
import net.minex.moment.rec.MomentFormat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Captures and replays local-player motion, aim, animations, hotbar selection,
 * poses, item-use, cape state, smooth hand swings, and local client sounds.
 */
public final class ReplayPlayerController {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Pose[] ENTITY_POSES = Pose.values();
	private static final SoundSource[] SOUND_CATEGORIES = SoundSource.values();
	private static final long STEADY_SAMPLE_NANOS = 8_000_000L;  // 125 Hz while moving or turning
	private static final long FAST_TURN_NANOS = 4_000_000L;    // 250 Hz on fast flicks
	private static final long HEARTBEAT_NANOS = 250_000_000L;  // 4 Hz when idle
	private static final long MIN_SAMPLE_NANOS = 3_000_000L;
	private static final long LOW_FPS_TICK_NANOS = 45_000_000L;

	private static long lastSampleNanos;
	private static int lastSlot = -1;
	private static int lastPoseOrdinal = -1;
	private static int lastFlags = -1;
	private static double lastSampleX;
	private static double lastSampleY;
	private static double lastSampleZ;
	private static float lastSampleYaw;
	private static float lastSamplePitch;
	private static float lastSampleSwing;
	private static int lastSampleItemUse = -1;
	private static float lastSampleLimbSpeed;
	private static float lastSampleLeaning;
	private static int lastSampleHurtTime = -1;
	private static int lastSampleGlidingTicks = -1;
	private static float lastSampleEquipMain = 1.0f;
	private static float lastSampleEquipOff = 1.0f;
	private static int captureSwingSerial;
	private static int lastSampleSwingSerial;
	private static boolean prevCaptureSwinging;
	private static int prevCaptureSwingTicks;
	private static boolean pendingSwingHook;
	private static float lastSampleVelX;
	private static float lastSampleVelY;
	private static float lastSampleVelZ;

	// Playback state
	private static final ThreadLocal<Integer> S2C_SOUND_DEPTH = ThreadLocal.withInitial(() -> 0);
	private static volatile boolean applyingReplayPose;
	private static boolean pendingSeekReset;
	private static float replayEquipMain = 1.0f;
	private static float replayEquipOff = 1.0f;
	private static double lastAppliedAbsMs = -1.0;
	private static double lastReplayStepMs = -1.0;
	private static double prevStepX;
	private static double prevStepZ;
	private static boolean hasPrevStepPos;
	private static double prevAnimX;
	private static double prevAnimZ;
	private static boolean hasPrevAnimPos;
	private static boolean usingRecordedLimbs;
	private static int lastSoundEventIdx = -1;
	private static int lastSampleIndex = -1;
	private static boolean soundCursorInitialized;
	private static Vec3 legacyPinPos;
	private static double replayTicksSinceAttack = 40.0;
	private static float lastReplayEquipMain = 1.0f;
	private static boolean prevEquipDropping;
	private static int lastReplaySlot = -1;
	private static double replayItemUseProgress;
	private static float replayItemUseTickFrac;
	private static int lastAppliedUseTickInt = -1;
	private static boolean consumeSoundScanDone;
	private static boolean hasRecordedConsumeSounds;
	private static Class<?> debugifyTickerCheckedClass;
	private static Field debugifyTickerField;

	// Capture-time local sound dedup
	private static final long CAPTURE_SOUND_DEDUP_NANOS = 25_000_000L;
	private static final double LOCAL_SOUND_MAX_DIST_SQ = 36.0; // 6 blocks from local player
	//? if >=1.21.11 {
	private static Identifier lastRecordedSoundId;
	//? } else {
	/*private static ResourceLocation lastRecordedSoundId;*/
	//? }
	private static long lastRecordedSoundNanos;

	// Live replay sound storm / duplicate guard (zero-allocation ring buffer)
	private static final int SOUND_RING_SIZE = 48;
	private static final long REPLAY_DUP_WINDOW_MS = 45L;
	private static final double REPLAY_DUP_DIST_SQ = 6.25; // 2.5 blocks
	private static final long REPLAY_SAME_ID_WINDOW_MS = 100L;
	private static final int REPLAY_MAX_SAME_ID_NORMAL = 3;
	private static final int REPLAY_MAX_SAME_ID_FAST = 2;
	private static final long REPLAY_BURST_WINDOW_MS = 50L;
	private static final int REPLAY_MAX_BURST_NORMAL = 12;
	private static final int REPLAY_MAX_BURST_FAST = 6;
	//? if >=1.21.11 {
	private static final Identifier[] recentSoundIds = new Identifier[SOUND_RING_SIZE];
	//? } else {
	/*private static final ResourceLocation[] recentSoundIds = new ResourceLocation[SOUND_RING_SIZE];*/
	//? }
	private static final double[] recentSoundX = new double[SOUND_RING_SIZE];
	private static final double[] recentSoundY = new double[SOUND_RING_SIZE];
	private static final double[] recentSoundZ = new double[SOUND_RING_SIZE];
	private static final boolean[] recentSoundRelative = new boolean[SOUND_RING_SIZE];
	private static final long[] recentSoundMs = new long[SOUND_RING_SIZE];
	private static int recentSoundCursor;

	private ReplayPlayerController() {
	}

	public static boolean isApplyingReplayPose() {
		return applyingReplayPose;
	}

	public static float currentEquipMain() {
		return replayEquipMain;
	}

	public static float currentEquipOff() {
		return replayEquipOff;
	}

	/** Smooth continuous sub-tick progress [0, 1) for item-use animations (eating, drinking, bow, etc.) in replay. */
	public static float currentItemUseTickProgress(float fallback) {
		return ReplayManager.isActive() ? replayItemUseTickFrac : fallback;
	}

	public static void beginS2CSoundPacket() {
		S2C_SOUND_DEPTH.set(S2C_SOUND_DEPTH.get() + 1);
	}

	public static void endS2CSoundPacket() {
		int d = S2C_SOUND_DEPTH.get();
		if (d <= 1) {
			S2C_SOUND_DEPTH.set(0);
		} else {
			S2C_SOUND_DEPTH.set(d - 1);
		}
	}

	public static boolean isInS2CSoundPacket() {
		return S2C_SOUND_DEPTH.get() > 0;
	}

	public static boolean isReplayPlayerLimbAnimator(WalkAnimationState anim) {
		if (!usingRecordedLimbs || anim == null || !ReplayManager.isActive()) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		return client != null && client.player != null && client.player.walkAnimation == anim;
	}

	public static void onReplayStart(Minecraft client) {
		lastAppliedAbsMs = -1.0;
		lastReplayStepMs = -1.0;
		hasPrevAnimPos = false;
		hasPrevStepPos = false;
		usingRecordedLimbs = false;
		lastSoundEventIdx = -1;
		lastSampleIndex = -1;
		soundCursorInitialized = false;
		legacyPinPos = null;
		replayEquipMain = 1.0f;
		replayEquipOff = 1.0f;
		replayTicksSinceAttack = 40.0;
		lastReplayEquipMain = 1.0f;
		prevEquipDropping = false;
		lastReplaySlot = -1;
		replayItemUseProgress = 0.0;
		replayItemUseTickFrac = 0.0f;
		lastAppliedUseTickInt = -1;
		consumeSoundScanDone = false;
		hasRecordedConsumeSounds = false;
		applyingReplayPose = false;
		pendingSeekReset = true;
		resetSoundGuard();
	}

	public static void onSeek() {
		pendingSeekReset = true;
		lastSampleIndex = -1;
	}

	public static void onLiveHandSwing(InteractionHand hand) {
		if (ReplayManager.isActive() || ClientboundCapture.active() == null) {
			return;
		}
		captureSwingSerial++;
		prevCaptureSwinging = true;
		prevCaptureSwingTicks = 0;
		pendingSwingHook = true;
		ClientboundCapture.recordClientEvent(
				MomentFormat.EVT_HAND_SWING,
				hand == InteractionHand.OFF_HAND ? 1 : 0,
				0.0f, 0.0f, "");
	}

	// sample at td=0 to match post-tick render lerp start (lastPos) and avoid backward sawtooth
	public static void captureTickPose(Minecraft client) {
		captureLivePose(client, 0.0f, true);
	}

	public static void onReplayStop(Minecraft client) {
		lastAppliedAbsMs = -1.0;
		lastReplayStepMs = -1.0;
		hasPrevAnimPos = false;
		hasPrevStepPos = false;
		usingRecordedLimbs = false;
		lastSoundEventIdx = -1;
		lastSampleIndex = -1;
		soundCursorInitialized = false;
		legacyPinPos = null;
		replayEquipMain = 1.0f;
		replayEquipOff = 1.0f;
		replayTicksSinceAttack = 40.0;
		lastReplayEquipMain = 1.0f;
		prevEquipDropping = false;
		lastReplaySlot = -1;
		replayItemUseProgress = 0.0;
		replayItemUseTickFrac = 0.0f;
		lastAppliedUseTickInt = -1;
		consumeSoundScanDone = false;
		hasRecordedConsumeSounds = false;
		applyingReplayPose = false;
		pendingSeekReset = false;
		resetSoundGuard();
		if (client != null && client.player != null) {
			client.player.noPhysics = false;
			client.player.setNoGravity(false);
		}
	}

	/** Clears live replay sound deduplication & burst-limiting state (call on seek/start/stop). */
	public static void resetSoundGuard() {
		Arrays.fill(recentSoundIds, null);
		Arrays.fill(recentSoundMs, 0L);
		recentSoundCursor = 0;
	}

	/**
	 * True if a sound event path is eligible for strictly client-local EVT_SOUND capture/replay.
	 * Rejects server-driven combat/status sounds (hurt/death/totem), continuous looping sounds
	 * (elytra flying), and client random-block-tick ambient sounds (water/fire/lava) that already
	 * replay via S2C packets or client world ticks.
	 */
	public static boolean isAllowedLocalSoundPath(String path) {
		if (path == null || path.isEmpty()) {
			return false;
		}
		if (path.equals("item.elytra.flying")
				|| path.equals("item.totem.use")
				|| path.equals("entity.player.hurt")
				|| path.startsWith("entity.player.hurt_")
				|| path.equals("entity.player.death")
				|| path.endsWith(".ambient")
				|| path.endsWith(".loop")
				|| path.endsWith(".crackle")
				|| path.equals("block.lava.pop")
				|| path.startsWith("block.water.")
				|| path.startsWith("block.fire.")
				|| path.startsWith("block.lava.")
				|| path.startsWith("block.portal.")) {
			return false;
		}
		return path.startsWith("step")
				|| path.endsWith(".step")
				|| path.endsWith(".fall")
				|| path.endsWith(".hit")
				|| path.endsWith(".place")
				|| path.endsWith(".break")
				|| path.equals("entity.generic.eat")
				|| path.equals("entity.generic.drink")
				|| path.startsWith("entity.player.")
				|| path.startsWith("ui.button")
				|| path.startsWith("item.");
	}

	/**
	 * Live replay sound storm and duplicate-echo guard. Suppresses exact/near duplicates within 45 ms,
	 * caps identical sound IDs within 100 ms, and caps total sound starts per 50 ms tick window.
	 */
	public static boolean shouldAllowReplaySound(SoundInstance sound) {
		if (sound == null) {
			return false;
		}
		//? if >=1.21.11 {
		Identifier id = sound.getIdentifier();
		//? } else {
		/*ResourceLocation id = sound.getLocation();*/
		//? }
		if (id == null) {
			return false;
		}
		ReplayPlayback active = ReplayManager.active();
		float speed = active != null ? active.speed() : 1.0f;
		long nowMs = System.nanoTime() / 1_000_000L;
		return shouldAllowReplaySound(id, sound.getX(), sound.getY(), sound.getZ(), sound.isRelative(), nowMs, speed);
	}

	/** Pure-argument overload for deterministic unit testing of replay sound deduplication & throttling. */
	public static boolean shouldAllowReplaySound(
			//? if >=1.21.11 {
			Identifier id, double x, double y, double z, boolean relative, long nowMs, float speed) {
			//? } else {
			/*ResourceLocation id, double x, double y, double z, boolean relative, long nowMs, float speed) {*/
			//? }
		if (id == null) {
			return false;
		}
		boolean fast = speed > 2.0f;
		int maxSameId = fast ? REPLAY_MAX_SAME_ID_FAST : REPLAY_MAX_SAME_ID_NORMAL;
		int maxBurst = fast ? REPLAY_MAX_BURST_FAST : REPLAY_MAX_BURST_NORMAL;
		int sameIdCount = 0;
		int burstCount = 0;

		for (int i = 0; i < SOUND_RING_SIZE; i++) {
			//? if >=1.21.11 {
			Identifier prevId = recentSoundIds[i];
			//? } else {
			/*ResourceLocation prevId = recentSoundIds[i];*/
			//? }
			if (prevId == null) {
				continue;
			}
			long age = nowMs - recentSoundMs[i];
			if (age < 0L || age > REPLAY_SAME_ID_WINDOW_MS) {
				continue;
			}
			if (age <= REPLAY_BURST_WINDOW_MS) {
				burstCount++;
			}
			if (prevId.equals(id)) {
				sameIdCount++;
				if (age <= REPLAY_DUP_WINDOW_MS) {
					if (relative || recentSoundRelative[i]) {
						return false;
					}
					double dx = x - recentSoundX[i];
					double dy = y - recentSoundY[i];
					double dz = z - recentSoundZ[i];
					if (dx * dx + dy * dy + dz * dz <= REPLAY_DUP_DIST_SQ) {
						return false;
					}
				}
			}
		}
		if (sameIdCount >= maxSameId || burstCount >= maxBurst) {
			return false;
		}

		int slot = recentSoundCursor;
		recentSoundCursor = (slot + 1) % SOUND_RING_SIZE;
		recentSoundIds[slot] = id;
		recentSoundX[slot] = x;
		recentSoundY[slot] = y;
		recentSoundZ[slot] = z;
		recentSoundRelative[slot] = relative;
		recentSoundMs[slot] = nowMs;
		return true;
	}

	/** Captures client-local sounds not echoed by server packets during live recording. */
	public static void recordLocalSound(SoundInstance sound) {
		if (sound == null || ReplayManager.isActive() || ReplayManager.isSeeking()
				|| ClientboundCapture.active() == null) {
			return;
		}
		if (sound.isLooping() || sound instanceof TickableSoundInstance) {
			return;
		}
		//? if >=1.21.11 {
		Identifier id = sound.getIdentifier();
		//? } else {
		/*ResourceLocation id = sound.getLocation();*/
		//? }
		if (id == null) {
			return;
		}
		String path = id.getPath();
		if (!isAllowedLocalSoundPath(path)) {
			return;
		}
		SoundSource cat = sound.getSource() != null ? sound.getSource() : SoundSource.PLAYERS;
		if (cat != SoundSource.PLAYERS && cat != SoundSource.BLOCKS && cat != SoundSource.UI
				&& !(cat == SoundSource.MASTER && path.startsWith("ui.button"))) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (cat != SoundSource.UI && !sound.isRelative() && client != null && client.player != null) {
			double dx = sound.getX() - client.player.getX();
			double dy = sound.getY() - client.player.getY();
			double dz = sound.getZ() - client.player.getZ();
			if (dx * dx + dy * dy + dz * dz > LOCAL_SOUND_MAX_DIST_SQ) {
				return;
			}
		}
		long nowNanos = System.nanoTime();
		if (id.equals(lastRecordedSoundId) && (nowNanos - lastRecordedSoundNanos) < CAPTURE_SOUND_DEDUP_NANOS) {
			return;
		}
		if (sound.getSound() == null && client != null && client.getSoundManager() != null) {
			//? if >=26.4 {
			/*sound.resolveAndSelectSound(client.getSoundManager());*/
			//? } else if >=26.3 {
			/*sound.getOrResolve(client.getSoundManager());*/
			//? } else {
			sound.resolve(client.getSoundManager());
			//? }
		}
		if (sound.getSound() == null) {
			return;
		}
		lastRecordedSoundId = id;
		lastRecordedSoundNanos = nowNanos;
		String text = String.format(Locale.ROOT, "%s|%.2f|%.2f|%.2f",
				id.toString(), sound.getX(), sound.getY(), sound.getZ());
		ClientboundCapture.recordClientEvent(
				MomentFormat.EVT_SOUND,
				cat.ordinal(),
				sound.getVolume(),
				sound.getPitch(),
				text);
	}

	public static void captureFrame(Minecraft client) {
		captureLivePose(client);
	}

	public static void captureFrame(Minecraft client, float tickDelta) {
		captureLivePose(client, tickDelta, false);
	}

	/** Captures lerped local player pose & real vanilla animation state during live gameplay. */
	public static void captureLivePose(Minecraft client) {
		float td = client != null && client.getDeltaTracker() != null
				? client.getDeltaTracker().getGameTimeDeltaPartialTick(false)
				: 1.0f;
		captureLivePose(client, td, false);
	}

	private static void captureLivePose(Minecraft client, float tickDelta, boolean fromTick) {
		if (ReplayManager.isActive() || client == null || client.player == null || client.level == null) {
			if (client == null || client.level == null) {
				prevCaptureSwinging = false;
				prevCaptureSwingTicks = 0;
				pendingSwingHook = false;
				lastSlot = -1;
				lastPoseOrdinal = -1;
				lastFlags = -1;
			}
			return;
		}
		if (ClientboundCapture.active() == null) {
			return;
		}
		var player = client.player;
		float td = Math.max(0.0f, Math.min(1.0f, tickDelta));
		long now = System.nanoTime();
		int slot = player.getInventory().getSelectedSlot();
		int poseOrdinal = player.getPose().ordinal();

		int flags = 0;
		if (player.onGround()) flags |= MomentFormat.FLAG_ON_GROUND;
		if (player.isSprinting()) flags |= MomentFormat.FLAG_SPRINTING;
		if (player.isShiftKeyDown()) flags |= MomentFormat.FLAG_SNEAKING;
		if (player.isFallFlying()) flags |= MomentFormat.FLAG_GLIDING;
		if (player.isSwimming()) flags |= MomentFormat.FLAG_SWIMMING;
		if (player.isUsingItem()) flags |= MomentFormat.FLAG_USING_ITEM;
		if (player.getUsedItemHand() == InteractionHand.OFF_HAND) flags |= MomentFormat.FLAG_ACTIVE_OFFHAND;
		if (player.isInWater()) flags |= MomentFormat.FLAG_IN_WATER;
		//? if >=26.3 {
		/*if (player.isSwinging()) flags |= MomentFormat.FLAG_HAND_SWINGING;
		var curSwing = player.getCurrentSwing();
		if (curSwing != null && curSwing.hand() == InteractionHand.OFF_HAND) flags |= MomentFormat.FLAG_SWING_OFFHAND;*/
		//? } else {
		if (player.swinging) flags |= MomentFormat.FLAG_HAND_SWINGING;
		if (player.swingingArm == InteractionHand.OFF_HAND) flags |= MomentFormat.FLAG_SWING_OFFHAND;
		//? }

		CameraType persp = client.options.getCameraType();
		int perspBits = switch (persp) {
			case FIRST_PERSON -> 0;
			case THIRD_PERSON_BACK -> 1;
			case THIRD_PERSON_FRONT -> 2;
		};
		flags |= (perspBits << MomentFormat.FLAG_PERSPECTIVE_SHIFT) & MomentFormat.FLAG_PERSPECTIVE_MASK;

		//? if >=26.3 {
		/*boolean swingingNow = player.isSwinging();
		float swingNow = player.getSwingAnimation(td);*/
		//? } else {
		boolean swingingNow = player.swinging;
		float swingNow = player.getAttackAnim(td);
		//? }
		// fallback when swing didn't come through ClientPlayerEntity.swingHand
		if (pendingSwingHook) {
			pendingSwingHook = false;
		} else if (swingingNow && (!prevCaptureSwinging || swingNow < lastSampleSwing - 0.15f)) {
			captureSwingSerial++;
		}
		prevCaptureSwinging = swingingNow;
		//? if <26.3 {
		prevCaptureSwingTicks = player.swingTime;
		//? }

		float equipMain = 1.0f;
		float equipOff = 1.0f;
		//? if >=26.3 {
		/*if (player.firstPersonHandsAndItems() != null) {
			HeldItemRendererAccessor hir = (HeldItemRendererAccessor) (Object) player.firstPersonHandsAndItems();
			equipMain = Math.clamp(
					Mth.lerp(td, hir.moment$getLastEquipProgressMainHand(), hir.moment$getEquipProgressMainHand()),
					0.0f, 1.0f);
			equipOff = Math.clamp(
					Mth.lerp(td, hir.moment$getLastEquipProgressOffHand(), hir.moment$getEquipProgressOffHand()),
					0.0f, 1.0f);
		}*/
		//? } else {
		if (client.gameRenderer != null && client.gameRenderer.itemInHandRenderer != null) {
			HeldItemRendererAccessor hir = (HeldItemRendererAccessor) client.gameRenderer.itemInHandRenderer;
			equipMain = Math.clamp(
					Mth.lerp(td, hir.moment$getLastEquipProgressMainHand(), hir.moment$getEquipProgressMainHand()),
					0.0f, 1.0f);
			equipOff = Math.clamp(
					Mth.lerp(td, hir.moment$getLastEquipProgressOffHand(), hir.moment$getEquipProgressOffHand()),
					0.0f, 1.0f);
		}
		//? }

		boolean stateChanged = slot != lastSlot
				|| poseOrdinal != lastPoseOrdinal
				|| flags != lastFlags
				|| captureSwingSerial != lastSampleSwingSerial
				|| Math.abs(equipMain - lastSampleEquipMain) > 0.10f
				|| Math.abs(equipOff - lastSampleEquipOff) > 0.10f
				|| player.getTicksUsingItem() != lastSampleItemUse
				|| player.hurtTime != lastSampleHurtTime;
		long elapsed = now - lastSampleNanos;
		// at normal framerates render frames already sample at 125-250Hz; only force tick samples on state changes or <22fps
		if (fromTick && !stateChanged && elapsed < LOW_FPS_TICK_NANOS) {
			return;
		}
		if (!fromTick && elapsed < MIN_SAMPLE_NANOS && !stateChanged) {
			return;
		}

		float yaw = player.getYRot();
		float pitch = player.getXRot();
		float yawDelta = Math.abs(Mth.wrapDegrees(yaw - lastSampleYaw));
		float pitchDelta = Math.abs(pitch - lastSamplePitch);
		boolean fastTurn = yawDelta > 1.0f || pitchDelta > 1.0f;
		// bypass frame-rate gating on ticks so 20Hz animations stay intact at low framerates
		if (!fromTick && !stateChanged && !(fastTurn && elapsed >= FAST_TURN_NANOS) && elapsed < STEADY_SAMPLE_NANOS) {
			return;
		}

		double x = Mth.lerp(td, player.xo, player.getX());
		double y = Mth.lerp(td, player.yo, player.getY());
		double z = Mth.lerp(td, player.zo, player.getZ());
		float swing = swingNow;
		int itemUse = player.getTicksUsingItem();
		float limbSpeed = Mth.lerp(td,
				((LimbAnimatorAccessor) player.walkAnimation).moment$getLastSpeed(),
				player.walkAnimation.speed());
		float limbPos = player.walkAnimation.position(td);
		float leaningPitch = player.getSwimAmount(td);
		int hurtTime = player.hurtTime;
		int glidingTicks = player.getFallFlyingTicks();
		Vec3 vel = player.getDeltaMovement();
		float vx = (float) vel.x;
		float vy = (float) vel.y;
		float vz = (float) vel.z;

		boolean movedOrAnimated = stateChanged || fastTurn
				|| yawDelta > 0.02f
				|| pitchDelta > 0.02f
				|| Math.abs(x - lastSampleX) > 1e-4
				|| Math.abs(y - lastSampleY) > 1e-4
				|| Math.abs(z - lastSampleZ) > 1e-4
				|| Math.abs(swing - lastSampleSwing) > 1e-3
				|| itemUse != lastSampleItemUse
				|| Math.abs(limbSpeed - lastSampleLimbSpeed) > 1e-3
				|| Math.abs(leaningPitch - lastSampleLeaning) > 1e-3
				|| hurtTime != lastSampleHurtTime
				|| glidingTicks != lastSampleGlidingTicks
				|| Math.abs(equipMain - lastSampleEquipMain) > 1e-3f
				|| Math.abs(equipOff - lastSampleEquipOff) > 1e-3f
				|| Math.abs(vx - lastSampleVelX) > 1e-3f
				|| Math.abs(vy - lastSampleVelY) > 1e-3f
				|| Math.abs(vz - lastSampleVelZ) > 1e-3f;

		if (!movedOrAnimated && elapsed < HEARTBEAT_NANOS) {
			return;
		}

		lastSampleNanos = now;
		lastSlot = slot;
		lastPoseOrdinal = poseOrdinal;
		lastFlags = flags;
		lastSampleX = x;
		lastSampleY = y;
		lastSampleZ = z;
		lastSampleYaw = yaw;
		lastSamplePitch = pitch;
		lastSampleSwing = swing;
		lastSampleItemUse = itemUse;
		lastSampleLimbSpeed = limbSpeed;
		lastSampleLeaning = leaningPitch;
		lastSampleHurtTime = hurtTime;
		lastSampleGlidingTicks = glidingTicks;
		lastSampleEquipMain = equipMain;
		lastSampleEquipOff = equipOff;
		lastSampleSwingSerial = captureSwingSerial;
		lastSampleVelX = vx;
		lastSampleVelY = vy;
		lastSampleVelZ = vz;

		float headYaw = Mth.rotLerp(td, player.yHeadRotO, player.yHeadRot);
		float bodyYaw = Mth.rotLerp(td, player.yBodyRotO, player.yBodyRot);

		ClientboundCapture.recordPlayerSample(
				x, y, z, yaw, pitch, headYaw, bodyYaw,
				slot, poseOrdinal, flags, swing, itemUse,
				limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks,
				equipMain, equipOff, captureSwingSerial, vx, vy, vz);
	}

	/** Applies smooth zero-overshoot interpolated recorded player pose & animations at {@code replayTimeMs}. */
	public static void applyAt(Minecraft client, ReplayPlayback playback, double replayTimeMs) {
		if (client == null || client.player == null || playback == null) {
			return;
		}
		var player = client.player;
		boolean paused = ReplayManager.isWorldFrozen();

		List<MomentFormat.PlayerSample> samples = playback.playerSamples();
		if (samples == null || samples.isEmpty()) {
			replayEquipMain = 1.0f;
			replayEquipOff = 1.0f;
			applyingReplayPose = true;
			try {
				player.noPhysics = true;
				player.setNoGravity(true);
				player.setDeltaMovement(Vec3.ZERO);
				if (legacyPinPos == null && (player.getX() != 0.0 || player.getY() != 0.0 || player.getZ() != 0.0)) {
					legacyPinPos = new Vec3(player.getX(), player.getY(), player.getZ());
				}
				if (legacyPinPos != null) {
					player.setPosRaw(legacyPinPos.x, legacyPinPos.y, legacyPinPos.z);
					player.xo = legacyPinPos.x;
					player.yo = legacyPinPos.y;
					player.zo = legacyPinPos.z;
					player.xOld = legacyPinPos.x;
					player.yOld = legacyPinPos.y;
					player.zOld = legacyPinPos.z;
				}
				float curYaw = player.getYRot();
				float curPitch = player.getXRot();
				player.yBob = player.yBobO = curYaw;
				player.xBob = player.xBobO = curPitch;
			} finally {
				applyingReplayPose = false;
			}
			ReplayCameraController.ensureFreecamSpawned(client);
			return;
		}

		double absMs = playback.absoluteStreamMs(replayTimeMs);
		MomentFormat.PlayerSample sPrev = null;
		MomentFormat.PlayerSample s0;
		MomentFormat.PlayerSample s1;
		MomentFormat.PlayerSample sNext = null;
		double alpha;

		if (absMs <= samples.getFirst().tRelMs() || samples.size() == 1) {
			s0 = s1 = samples.getFirst();
			alpha = 0.0;
		} else if (absMs >= samples.getLast().tRelMs()) {
			s0 = s1 = samples.getLast();
			alpha = 0.0;
		} else {
			int idx = findSampleIndex(samples, absMs);
			s0 = samples.get(idx);
			int prevIdx = idx - 1;
			while (prevIdx >= 0 && samples.get(prevIdx).tRelMs() >= s0.tRelMs()) {
				prevIdx--;
			}
			if (prevIdx >= 0) {
				sPrev = samples.get(prevIdx);
			}
			int nextIdx = idx + 1;
			while (nextIdx < samples.size() && samples.get(nextIdx).tRelMs() <= s0.tRelMs()) {
				nextIdx++;
			}
			if (nextIdx >= samples.size()) {
				s1 = s0;
				alpha = 0.0;
			} else {
				s1 = samples.get(nextIdx);
				int afterIdx = nextIdx + 1;
				while (afterIdx < samples.size() && samples.get(afterIdx).tRelMs() <= s1.tRelMs()) {
					afterIdx++;
				}
				if (afterIdx < samples.size()) {
					sNext = samples.get(afterIdx);
				}
				long dtMs = s1.tRelMs() - s0.tRelMs();
				alpha = dtMs <= 0L ? 0.0 : Math.max(0.0, Math.min(1.0, (absMs - s0.tRelMs()) / (double) dtMs));
			}
		}

		// snap across teleports instead of lerping across the world
		double dxSpan = s1.x() - s0.x();
		double dySpan = s1.y() - s0.y();
		double dzSpan = s1.z() - s0.z();
		boolean spatialTeleport = (dxSpan * dxSpan + dySpan * dySpan + dzSpan * dzSpan) > 144.0;
		double posAlpha = spatialTeleport ? (alpha < 0.5 ? 0.0 : 1.0) : alpha;

		double x;
		double y;
		double z;
		float yaw;
		float pitch;
		float headYaw;
		float bodyYaw;
		boolean canCubic = !spatialTeleport && s0 != s1 && (s1.tRelMs() - s0.tRelMs()) <= 120L;
		if (canCubic) {
			MomentFormat.PlayerSample pPrev = isContinuousNeighbor(sPrev, s0) ? sPrev : null;
			MomentFormat.PlayerSample pNext = isContinuousNeighbor(s1, sNext) ? sNext : null;
			long t0 = s0.tRelMs();
			long t1 = s1.tRelMs();
			long tPrev = pPrev != null ? pPrev.tRelMs() : t0;
			long tNext = pNext != null ? pNext.tRelMs() : t1;
			x = monotoneCubic(pPrev != null ? pPrev.x() : s0.x(), s0.x(), s1.x(), pNext != null ? pNext.x() : s1.x(),
					pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha);
			y = monotoneCubic(pPrev != null ? pPrev.y() : s0.y(), s0.y(), s1.y(), pNext != null ? pNext.y() : s1.y(),
					pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha);
			z = monotoneCubic(pPrev != null ? pPrev.z() : s0.z(), s0.z(), s1.z(), pNext != null ? pNext.z() : s1.z(),
					pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha);
			yaw = monotoneCubicAngle(pPrev != null ? pPrev.yaw() : s0.yaw(), s0.yaw(), s1.yaw(),
					pNext != null ? pNext.yaw() : s1.yaw(), pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha);
			pitch = (float) Math.clamp(monotoneCubic(pPrev != null ? pPrev.pitch() : s0.pitch(), s0.pitch(), s1.pitch(),
					pNext != null ? pNext.pitch() : s1.pitch(), pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha), -90.0, 90.0);
			headYaw = monotoneCubicAngle(pPrev != null ? pPrev.headYaw() : s0.headYaw(), s0.headYaw(), s1.headYaw(),
					pNext != null ? pNext.headYaw() : s1.headYaw(), pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha);
			bodyYaw = monotoneCubicAngle(pPrev != null ? pPrev.bodyYaw() : s0.bodyYaw(), s0.bodyYaw(), s1.bodyYaw(),
					pNext != null ? pNext.bodyYaw() : s1.bodyYaw(), pPrev != null, pNext != null, tPrev, t0, t1, tNext, alpha);
		} else {
			x = lerp(s0.x(), s1.x(), posAlpha);
			y = lerp(s0.y(), s1.y(), posAlpha);
			z = lerp(s0.z(), s1.z(), posAlpha);
			yaw = lerpAngleDeg(s0.yaw(), s1.yaw(), posAlpha);
			pitch = (float) lerp(s0.pitch(), s1.pitch(), posAlpha);
			headYaw = lerpAngleDeg(s0.headYaw(), s1.headYaw(), posAlpha);
			bodyYaw = lerpAngleDeg(s0.bodyYaw(), s1.bodyYaw(), posAlpha);
		}
		float equipMain = Math.clamp((float) lerp(s0.equipMain(), s1.equipMain(), alpha), 0.0f, 1.0f);
		float equipOff = Math.clamp((float) lerp(s0.equipOff(), s1.equipOff(), alpha), 0.0f, 1.0f);
		replayEquipMain = equipMain;
		replayEquipOff = equipOff;
		float vx = (float) lerp(s0.velX(), s1.velX(), posAlpha);
		float vy = (float) lerp(s0.velY(), s1.velY(), posAlpha);
		float vz = (float) lerp(s0.velZ(), s1.velZ(), posAlpha);

		// only hard-reset on seeks, teleports, or >2s gaps so brief frame hitches don't restart animations
		boolean jump = pendingSeekReset
				|| !hasPrevAnimPos
				|| lastAppliedAbsMs < 0.0
				|| absMs < lastAppliedAbsMs - 1.0
				|| (absMs - lastAppliedAbsMs) > 2000.0
				|| spatialTeleport;
		pendingSeekReset = false;
		int flags = s0.flags();
		boolean onGround = (flags & MomentFormat.FLAG_ON_GROUND) != 0;
		boolean gliding = (flags & MomentFormat.FLAG_GLIDING) != 0;
		boolean swimming = (flags & MomentFormat.FLAG_SWIMMING) != 0;

		applyingReplayPose = true;
		try {
			player.noPhysics = true;
			player.setNoGravity(true);
			player.setPosRaw(x, y, z);
			player.xo = x;
			player.yo = y;
			player.zo = z;
			player.xOld = x;
			player.yOld = y;
			player.zOld = z;
			player.setDeltaMovement(vx, vy, vz);

			player.setYRot(yaw);
			player.yRotO = yaw;
			player.setXRot(pitch);
			player.xRotO = pitch;
			player.yHeadRot = headYaw;
			player.yHeadRotO = headYaw;
			player.yBodyRot = bodyYaw;
			player.yBodyRotO = bodyYaw;

			if (jump) {
				player.yBob = player.yBobO = yaw;
				player.xBob = player.xBobO = pitch;
			} else if (paused && Math.abs(absMs - lastAppliedAbsMs) < 1e-6) {
				player.yBobO = player.yBob;
				player.xBobO = player.xBob;
			} else {
				double dtSec = Math.max(0.0, Math.min(0.1, (absMs - lastAppliedAbsMs) / 1000.0));
				float decay = (float) Math.exp(-dtSec * 22.0);
				float dYaw = Mth.wrapDegrees(yaw - player.yBob);
				float dPitch = Math.clamp(pitch - player.xBob, -45.0f, 45.0f);
				player.yBobO = player.yBob;
				player.xBobO = player.xBob;
				player.yBob = yaw - Math.clamp(dYaw * decay, -8.0f, 8.0f);
				player.xBob = pitch - Math.clamp(dPitch * decay, -8.0f, 8.0f);
			}

			int slot = Math.max(0, Math.min(8, s0.selectedSlot()));
			if (player.getInventory().getSelectedSlot() != slot) {
				player.getInventory().setSelectedSlot(slot);
			}

			int poseIdx = Math.max(0, Math.min(ENTITY_POSES.length - 1, s0.poseOrdinal()));
			player.setPose(ENTITY_POSES[poseIdx]);

			player.setOnGround(onGround);
			player.setSprinting((flags & MomentFormat.FLAG_SPRINTING) != 0);
			player.setShiftKeyDown((flags & MomentFormat.FLAG_SNEAKING) != 0);
			player.setSwimming(swimming);
			if (gliding && !player.isFallFlying()) {
				player.startFallFlying();
			} else if (!gliding && player.isFallFlying()) {
				player.stopFallFlying();
			}

			// Smooth forward-only circular hand-swing interpolation (eliminates early-serial double-swing
			// and backward wrap snaps on both existing and newly captured recordings).
			float p0 = s0.handSwingProgress();
			float p1 = s1.handSwingProgress();
			boolean s1Swinging = (s1.flags() & MomentFormat.FLAG_HAND_SWINGING) != 0;
			float swingProg = computeSwingProgress(p0, p1, s1Swinging, alpha);
			boolean wrappedNewSwing = p1 < p0 && (s1Swinging || p1 > 0.001f);
			int activeSwingFlags = (wrappedNewSwing && alpha >= 0.5) ? s1.flags() : flags;
			boolean swingOffhand = (activeSwingFlags & MomentFormat.FLAG_SWING_OFFHAND) != 0;
			boolean swinging = swingProg > 0.001f
					|| (alpha >= 0.5 ? s1Swinging : (flags & MomentFormat.FLAG_HAND_SWINGING) != 0);
			// Keep lastHandSwingProgress equal to handSwingProgress so vanilla's wraparound
			// adjustment (if f < 0 -> f += 1.0f) never triggers a 360-degree backward arm spasm.
			LivingEntityReplayAccessor livingAcc = (LivingEntityReplayAccessor) player;
			//? if >=26.3 {
			/*if (wrappedNewSwing && swinging && !player.isSwinging()) {
				InteractionHand swingHand = swingOffhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
				player.swing(swingHand, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
			}*/
			//? } else {
			livingAcc.moment$setLastHandSwingProgress(swingProg);
			player.attackAnim = swingProg;
			player.swinging = swinging;
			player.swingingArm = swingOffhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
			//? }

			// Drive vanilla attack cooldown (ticksSinceLastAttack / ticksSinceHandEquipping) from recorded
			// equipMain dips and hotbar slot changes so crosshair & hotbar attack cooldown indicators match live gameplay.
			float cooldownTicks = Math.max(1.0f, player.getCurrentItemAttackStrengthDelay());
			if (jump) {
				replayTicksSinceAttack = estimateCooldownTicksFromEquip(equipMain, cooldownTicks);
				prevEquipDropping = false;
			} else if (!paused && absMs > lastAppliedAbsMs) {
				double dtMs = Math.min(1000.0, absMs - lastAppliedAbsMs);
				boolean slotChanged = lastReplaySlot >= 0 && slot != lastReplaySlot;
				boolean equipDroppingNow = equipMain < lastReplayEquipMain - 0.015f && equipMain < 0.96f;
				boolean attackReset = slotChanged || (equipDroppingNow && !prevEquipDropping);
				replayTicksSinceAttack = advanceAttackCooldownTicks(
						replayTicksSinceAttack, dtMs, equipMain, cooldownTicks, attackReset);
				prevEquipDropping = equipDroppingNow;
			}
			lastReplayEquipMain = equipMain;
			lastReplaySlot = slot;
			int cooldownInt = Math.max(0, (int) Math.floor(replayTicksSinceAttack));
			livingAcc.moment$setTicksSinceLastAttack(cooldownInt);
			//? if >=1.21.11 {
			livingAcc.moment$setTicksSinceHandEquipping(cooldownInt);
			//? }
			syncDebugifyAttackTicker(player, cooldownInt);

			//? if >=26.3 {
			/*if (player.firstPersonHandsAndItems() != null) {
				HeldItemRendererAccessor hir = (HeldItemRendererAccessor) (Object) player.firstPersonHandsAndItems();
				hir.moment$setMainHand(player.getMainHandItem());
				hir.moment$setOffHand(player.getOffhandItem());
				hir.moment$setLastEquipProgressMainHand(equipMain);
				hir.moment$setEquipProgressMainHand(equipMain);
				hir.moment$setLastEquipProgressOffHand(equipOff);
				hir.moment$setEquipProgressOffHand(equipOff);
			}*/
			//? } else {
			if (client.gameRenderer != null && client.gameRenderer.itemInHandRenderer != null) {
				HeldItemRendererAccessor hir = (HeldItemRendererAccessor) client.gameRenderer.itemInHandRenderer;
				hir.moment$setMainHand(player.getMainHandItem());
				hir.moment$setOffHand(player.getOffhandItem());
				hir.moment$setLastEquipProgressMainHand(equipMain);
				hir.moment$setEquipProgressMainHand(equipMain);
				hir.moment$setLastEquipProgressOffHand(equipOff);
				hir.moment$setEquipProgressOffHand(equipOff);
			}
			//? }

			// Item-use animations (eating, drinking, bow draw, shield block, trident charge) + consumption effects
			boolean usingItem = (flags & MomentFormat.FLAG_USING_ITEM) != 0;
			InteractionHand activeHand = (flags & MomentFormat.FLAG_ACTIVE_OFFHAND) != 0 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
			if (usingItem) {
				ItemStack handStack = player.getItemInHand(activeHand);
				boolean needResetHand = !player.isUsingItem()
						|| player.getUsedItemHand() != activeHand
						|| (!handStack.isEmpty() && !ItemStack.isSameItem(player.getUseItem(), handStack));
				if (needResetHand) {
					if (player.isUsingItem()) {
						player.stopUsingItem();
					}
					if (!handStack.isEmpty()) {
						player.startUsingItem(activeHand);
					}
				}
				if (player.isUsingItem()) {
					ItemStack activeStack = player.getUseItem();
					int maxUse = activeStack.getUseDuration(player);
					if (maxUse > 0) {
						double dtMs = (!jump && !paused && absMs > lastAppliedAbsMs)
								? Math.min(1000.0, absMs - lastAppliedAbsMs)
								: 0.0;
						boolean s1Using = (s1.flags() & MomentFormat.FLAG_USING_ITEM) != 0;
						boolean restartUse = needResetHand || jump || lastAppliedUseTickInt < 0
								|| s0.itemUseTicks() < lastAppliedUseTickInt;
						double smoothUsed = computeSmoothItemUseTicks(
								s0.itemUseTicks(), s1.itemUseTicks(), s1Using, alpha,
								replayItemUseProgress, dtMs, restartUse, paused);
						replayItemUseProgress = smoothUsed;
						int wholeUsed = Math.max(0, (int) Math.floor(smoothUsed));
						replayItemUseTickFrac = Math.clamp((float) (smoothUsed - wholeUsed), 0.0f, 0.9999f);
						livingAcc.moment$setItemUseTimeLeft(Math.max(1, maxUse - wholeUsed));

						if (!consumeSoundScanDone) {
							hasRecordedConsumeSounds = scanForRecordedConsumeSounds(playback.clientEvents());
							consumeSoundScanDone = true;
						}
						if (restartUse) {
							lastAppliedUseTickInt = wholeUsed;
						} else if (wholeUsed > lastAppliedUseTickInt) {
							boolean allowEffects = !paused && !ReplayManager.isSeeking() && !playback.isSeeking()
									&& (ReplayExporter.isExporting() || playback.speed() <= 2.5f);
							if (allowEffects) {
								Consumable consumable = activeStack.get(DataComponents.CONSUMABLE);
								if (consumable != null) {
									int startTick = Math.max(lastAppliedUseTickInt + 1, wholeUsed - 4);
									for (int usedTick = startTick; usedTick <= wholeUsed; usedTick++) {
										int remTick = maxUse - usedTick;
										if (remTick > 0 && consumable.shouldEmitParticlesAndSounds(remTick)) {
											if (hasRecordedConsumeSounds) {
												if (consumable.hasConsumeParticles()) {
													player.spawnItemParticles(activeStack, 5);
												}
											} else {
												consumable.emitParticlesAndSounds(player.getRandom(), player, activeStack, 5);
											}
										}
									}
								}
							}
							lastAppliedUseTickInt = wholeUsed;
						}
					}
				}
			} else {
				if (player.isUsingItem()) {
					player.stopUsingItem();
				}
				replayItemUseProgress = 0.0;
				replayItemUseTickFrac = 0.0f;
				lastAppliedUseTickInt = -1;
			}

			// Real vanilla limb animation, leaning, hurt flash & elytra gliding ticks
			float leaning = (float) lerp(s0.leaningPitch(), s1.leaningPitch(), alpha);
			livingAcc.moment$setLastLeaningPitch(leaning);
			livingAcc.moment$setLeaningPitch(leaning);
			livingAcc.moment$setGlidingTicks(s0.glidingTicks());
			player.hurtTime = s0.hurtTime();

			boolean hasRecordedLimbs = s0.limbPos() != 0.0f || s0.limbSpeed() != 0.0f
					|| s1.limbPos() != 0.0f || s1.limbSpeed() != 0.0f;
			usingRecordedLimbs = hasRecordedLimbs;
			if (hasRecordedLimbs) {
				float limbSpeed = (float) lerp(s0.limbSpeed(), s1.limbSpeed(), alpha);
				float limbPos = (float) lerp(s0.limbPos(), s1.limbPos(), alpha);
				LimbAnimatorAccessor limbAcc = (LimbAnimatorAccessor) player.walkAnimation;
				limbAcc.moment$setLastSpeed(limbSpeed);
				limbAcc.moment$setSpeed(limbSpeed);
				limbAcc.moment$setAnimationProgress(limbPos);
			} else if (!paused && !jump && absMs > lastAppliedAbsMs) {
				double dtSec = Math.max(0.001, (absMs - lastAppliedAbsMs) / 1000.0);
				float dtTicks = (float) (dtSec * 20.0);
				float blend = (float) (1.0 - Math.exp(-dtTicks * 0.4));
				double dist = Math.hypot(x - prevAnimX, z - prevAnimZ);
				float targetSpeed = (onGround && !gliding && !swimming)
						? (float) Math.min(1.0, (dist / dtSec) / 4.3)
						: 0.0f;
				player.walkAnimation.update(targetSpeed, blend, dtTicks);
			} else if (jump) {
				player.walkAnimation.setSpeed(0.0f);
			}

			// 20Hz replay-tick step for cape motion (ClientPlayerLikeState) and elytra wings (frozen on pause)
			if (jump || lastReplayStepMs < 0.0 || absMs < lastReplayStepMs) {
				snapCapeState(player.avatarState(), x, y, z, vx, vy, vz);
				clearInventoryItemBobbing(player);
				lastReplayStepMs = absMs;
				prevStepX = x;
				prevStepZ = z;
				hasPrevStepPos = true;
			} else if (paused) {
				freezeCapeState(player.avatarState());
			} else {
				int steps = 0;
				while (absMs - lastReplayStepMs >= 50.0 && steps < 20) {
					lastReplayStepMs += 50.0;
					steps++;
					double dxz = hasPrevStepPos ? Math.hypot(x - prevStepX, z - prevStepZ) : 0.0;
					prevStepX = x;
					prevStepZ = z;
					hasPrevStepPos = true;
					ClientAvatarState state = player.avatarState();
					if (state != null) {
						state.tick(new Vec3(x, y, z), new Vec3(vx, vy, vz));
						float horizSpeed = (float) Math.hypot(vx, vz);
						if (horizSpeed < 1e-5f && dxz > 1e-5) {
							horizSpeed = (float) dxz;
						}
						float moveInput = (onGround && !swimming) ? Math.min(0.1f, horizSpeed) : 0.0f;
						state.updateBob(moveInput);
						state.addWalkDistance((float) (dxz * 0.6));
					}
					ElytraAnimationState elytra = livingAcc.moment$getElytraFlightController();
					if (elytra != null) {
						elytra.tick();
					}
					player.tickCount++;
					player.getCooldowns().tick();
				}
				if (absMs - lastReplayStepMs >= 50.0) {
					lastReplayStepMs = absMs;
				}
			}
		} finally {
			applyingReplayPose = false;
		}

		ReplayCameraController.ensureFreecamSpawned(client);
		replayLocalSounds(client, playback, absMs, jump);

		prevAnimX = x;
		prevAnimZ = z;
		hasPrevAnimPos = true;
		lastAppliedAbsMs = absMs;

		if (ReplayCameraController.mode() == CameraMode.FIRST_PERSON && !ReplayCameraController.isDetached()) {
			if (client.options.getCameraType() != CameraType.FIRST_PERSON) {
				client.options.setCameraType(CameraType.FIRST_PERSON);
			}
		}
	}

	private static void freezeCapeState(ClientAvatarState state) {
		if (state == null) {
			return;
		}
		ClientPlayerLikeStateAccessor acc = (ClientPlayerLikeStateAccessor) state;
		acc.moment$setLastX(acc.moment$getX());
		acc.moment$setLastY(acc.moment$getY());
		acc.moment$setLastZ(acc.moment$getZ());
		acc.moment$setLastMovement(acc.moment$getMovement());
		acc.moment$setLastDistanceMoved(acc.moment$getDistanceMoved());
	}

	private static void snapCapeState(ClientAvatarState state, double x, double y, double z,
			float vx, float vy, float vz) {
		if (state == null) {
			return;
		}
		ClientPlayerLikeStateAccessor acc = (ClientPlayerLikeStateAccessor) state;
		acc.moment$setLastX(x);
		acc.moment$setLastY(y);
		acc.moment$setLastZ(z);
		acc.moment$setX(x);
		acc.moment$setY(y);
		acc.moment$setZ(z);
		acc.moment$setVelocity(new Vec3(vx, vy, vz));
		acc.moment$setMovement(0.0f);
		acc.moment$setLastMovement(0.0f);
		acc.moment$setDistanceMoved(0.0f);
		acc.moment$setLastDistanceMoved(0.0f);
	}

	private static int findSampleIndex(List<MomentFormat.PlayerSample> samples, double absMs) {
		int maxIdx = samples.size() - 2;
		int cached = lastSampleIndex;
		if (cached >= 0 && cached <= maxIdx) {
			if (absMs >= samples.get(cached).tRelMs() && absMs <= samples.get(cached + 1).tRelMs()) {
				return cached;
			}
			int next = cached + 1;
			if (next <= maxIdx && absMs >= samples.get(next).tRelMs() && absMs <= samples.get(next + 1).tRelMs()) {
				lastSampleIndex = next;
				return next;
			}
		}
		int lo = 0;
		int hi = maxIdx;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			long t0 = samples.get(mid).tRelMs();
			long t1 = samples.get(mid + 1).tRelMs();
			if (absMs < t0) {
				hi = mid - 1;
			} else if (absMs > t1) {
				lo = mid + 1;
			} else {
				lastSampleIndex = mid;
				return mid;
			}
		}
		int result = Math.max(0, Math.min(maxIdx, lo));
		lastSampleIndex = result;
		return result;
	}

	private static void replayLocalSounds(Minecraft client, ReplayPlayback playback, double absMs, boolean jump) {
		List<MomentFormat.ClientEvent> events = playback.clientEvents();
		if (events == null || events.isEmpty() || client.getSoundManager() == null) {
			return;
		}
		if (!soundCursorInitialized || absMs < lastAppliedAbsMs || jump) {
			lastSoundEventIdx = findEventIndexLe(events, absMs);
			soundCursorInitialized = true;
			return;
		}
		if (ReplayManager.isSeeking() || playback.isSeeking()
				|| (playback.isPaused() && !ReplayExporter.isExporting())) {
			return;
		}
		if (!ReplayExporter.isExporting() && playback.speed() > 2.5f) {
			lastSoundEventIdx = findEventIndexLe(events, absMs);
			return;
		}
		int played = 0;
		while (lastSoundEventIdx + 1 < events.size()) {
			MomentFormat.ClientEvent ev = events.get(lastSoundEventIdx + 1);
			if (ev.tRelMs() > absMs) {
				break;
			}
			lastSoundEventIdx++;
			if (ev.type() != MomentFormat.EVT_SOUND || ev.text().isEmpty()) {
				continue;
			}
			if (absMs - ev.tRelMs() > 150.0) {
				continue;
			}
			if (played >= 3) {
				continue;
			}
			String[] parts = ev.text().split("\\|", -1);
			//? if >=1.21.11 {
			Identifier id = Identifier.tryParse(parts[0]);
			//? } else {
			/*ResourceLocation id = ResourceLocation.tryParse(parts[0]);*/
			//? }
			if (id == null || !isAllowedLocalSoundPath(id.getPath())) {
				continue;
			}
			double sx = parts.length > 1 ? parseDoubleSafe(parts[1]) : 0.0;
			double sy = parts.length > 2 ? parseDoubleSafe(parts[2]) : 0.0;
			double sz = parts.length > 3 ? parseDoubleSafe(parts[3]) : 0.0;
			SoundSource cat = SOUND_CATEGORIES[Math.max(0, Math.min(SOUND_CATEGORIES.length - 1, ev.intArg()))];
			boolean uiSound = cat == SoundSource.UI;
			client.getSoundManager().play(new SimpleSoundInstance(
					id,
					cat,
					Math.max(0.0f, ev.floatA()),
					Math.max(0.25f, Math.min(4.0f, ev.floatB())),
					SoundInstance.createUnseededRandom(),
					false,
					0,
					uiSound ? SoundInstance.Attenuation.NONE : SoundInstance.Attenuation.LINEAR,
					sx, sy, sz,
					uiSound));
			played++;
		}
	}

	private static int findEventIndexLe(List<MomentFormat.ClientEvent> events, double absMs) {
		int lo = 0;
		int hi = events.size() - 1;
		int best = -1;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			if (events.get(mid).tRelMs() <= absMs) {
				best = mid;
				lo = mid + 1;
			} else {
				hi = mid - 1;
			}
		}
		return best;
	}

	private static double parseDoubleSafe(String raw) {
		try {
			return Double.parseDouble(raw);
		} catch (NumberFormatException ignored) {
			return 0.0;
		}
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	/**
	 * Monotonic forward-only circular phase interpolation for {@code handSwingProgress} in {@code [0, 1)}.
	 * Never snaps backward when a rapid re-click wraps past 1.0 or when {@code swingSerial} bumps mid-swing.
	 */
	public static float computeSwingProgress(float p0, float p1, boolean s1Swinging, double alpha) {
		float clamped0 = Math.max(0.0f, Math.min(0.9999f, p0));
		float clamped1 = Math.max(0.0f, Math.min(0.9999f, p1));
		double a = Math.max(0.0, Math.min(1.0, alpha));
		if (clamped1 >= clamped0) {
			return (float) (clamped0 + (clamped1 - clamped0) * a);
		}
		if (!s1Swinging && clamped1 <= 0.001f) {
			float finished = (float) (clamped0 + (1.0 - clamped0) * a);
			return finished >= 0.995f ? 0.0f : finished;
		}
		float forwardDelta = (1.0f - clamped0) + clamped1;
		float wrapped = clamped0 + (float) (forwardDelta * a);
		if (wrapped >= 1.0f) {
			wrapped -= 1.0f;
		}
		return Math.max(0.0f, Math.min(0.9999f, wrapped));
	}

	/** Estimates vanilla {@code ticksSinceLastAttack} from a snapshot's {@code equipMain} after a seek/jump. */
	public static double estimateCooldownTicksFromEquip(float equipMain, float cooldownTicks) {
		float cd = Math.max(1.0f, cooldownTicks);
		if (equipMain >= 0.985f) {
			return Math.ceil(cd) + 5.0;
		}
		float clamped = Math.max(0.0f, Math.min(1.0f, equipMain));
		return Math.cbrt(clamped) * cd;
	}

	/** Advances simulated attack cooldown ticks cleanly from replay time and recorded equip dips. */
	public static double advanceAttackCooldownTicks(
			double currentTicks, double dtMs, float equipMain, float cooldownTicks, boolean attackReset) {
		float cd = Math.max(1.0f, cooldownTicks);
		double maxReady = Math.ceil(cd) + 5.0;
		if (attackReset) {
			return 0.0;
		}
		double next = currentTicks + Math.max(0.0, dtMs) / 50.0;
		if (equipMain >= 0.995f && next >= cd * 0.75) {
			return maxReady;
		}
		return Math.min(maxReady, next);
	}

	/**
	 * Computes monotonic continuous item-use progress in ticks so eating/drinking/bow animations
	 * render smoothly at any framerate/speed without sawtooth phase jumps against RenderTickCounter.
	 */
	public static double computeSmoothItemUseTicks(
			int u0, int u1, boolean s1Using, double alpha,
			double prevSmooth, double dtMs, boolean restart, boolean paused) {
		double base = Math.max(0, u0);
		double a = Math.max(0.0, Math.min(1.0, alpha));
		if (restart) {
			if (s1Using && u1 > u0) {
				return base + (u1 - base) * a;
			}
			return base;
		}
		if (paused) {
			return Math.max(base, Math.min(base + 0.9999, prevSmooth));
		}
		if (s1Using && u1 > u0) {
			double interp = base + (u1 - base) * a;
			double advanced = prevSmooth + Math.max(0.0, dtMs) / 50.0;
			// Blend smoothly toward bracket interpolation while never stepping backward
			double candidate = Math.max(interp, Math.min(u1, advanced));
			return Math.max(prevSmooth, Math.min(u1, candidate));
		}
		double advanced = Math.max(base, prevSmooth + Math.max(0.0, dtMs) / 50.0);
		return Math.min(base + 0.9999, advanced);
	}

	private static boolean scanForRecordedConsumeSounds(List<MomentFormat.ClientEvent> events) {
		if (events == null || events.isEmpty()) {
			return false;
		}
		for (MomentFormat.ClientEvent ev : events) {
			if (ev.type() == MomentFormat.EVT_SOUND && ev.text() != null
					&& (ev.text().startsWith("minecraft:entity.generic.eat|")
							|| ev.text().startsWith("minecraft:entity.generic.drink|")
							|| ev.text().startsWith("minecraft:item.honey_bottle.drink|"))) {
				return true;
			}
		}
		return false;
	}

	public static void tickInventoryItemAnimations(net.minecraft.client.player.LocalPlayer player) {
		var inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack stack = inv.getItem(i);
			if (!stack.isEmpty() && stack.getPopTime() > 0) {
				stack.setPopTime(stack.getPopTime() - 1);
			}
		}
	}

	private static void clearInventoryItemBobbing(net.minecraft.client.player.LocalPlayer player) {
		var inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack stack = inv.getItem(i);
			if (!stack.isEmpty() && stack.getPopTime() > 0) {
				stack.setPopTime(0);
			}
		}
	}

	private static boolean isContinuousNeighbor(MomentFormat.PlayerSample a, MomentFormat.PlayerSample b) {
		if (a == null || b == null) {
			return false;
		}
		long dt = b.tRelMs() - a.tRelMs();
		if (dt <= 0L || dt > 120L) {
			return false;
		}
		double dx = b.x() - a.x();
		double dy = b.y() - a.y();
		double dz = b.z() - a.z();
		return (dx * dx + dy * dy + dz * dz) <= 144.0;
	}

	// Fritsch-Carlson monotone cubic Hermite: C1 smooth without overshoot at stops or corners
	private static double monotoneCubic(
			double pPrev, double p0, double p1, double pNext,
			boolean hasPrev, boolean hasNext,
			long tPrev, long t0, long t1, long tNext, double u) {
		double dt = t1 - t0;
		if (dt <= 0.0) {
			return p0;
		}
		double dMid = (p1 - p0) / dt;
		double m0;
		if (hasPrev && t0 > tPrev) {
			double dPrev = (p0 - pPrev) / (t0 - tPrev);
			m0 = clampedSlope(dPrev, dMid);
		} else {
			m0 = dMid;
		}
		double m1;
		if (hasNext && tNext > t1) {
			double dNext = (pNext - p1) / (tNext - t1);
			m1 = clampedSlope(dMid, dNext);
		} else {
			m1 = dMid;
		}
		double u2 = u * u;
		double u3 = u2 * u;
		double h00 = 2.0 * u3 - 3.0 * u2 + 1.0;
		double h10 = u3 - 2.0 * u2 + u;
		double h01 = -2.0 * u3 + 3.0 * u2;
		double h11 = u3 - u2;
		return h00 * p0 + h10 * (m0 * dt) + h01 * p1 + h11 * (m1 * dt);
	}

	private static double clampedSlope(double dA, double dB) {
		if (dA == 0.0 || dB == 0.0 || (dA > 0.0) != (dB > 0.0)) {
			return 0.0;
		}
		double avg = 0.5 * (dA + dB);
		double limit = 2.5 * Math.min(Math.abs(dA), Math.abs(dB));
		return Math.max(-limit, Math.min(limit, avg));
	}

	private static float monotoneCubicAngle(
			float aPrev, float a0, float a1, float aNext,
			boolean hasPrev, boolean hasNext,
			long tPrev, long t0, long t1, long tNext, double u) {
		double base = a0;
		double p1 = base + wrapDeg(a1 - a0);
		double pPrev = hasPrev ? base + wrapDeg(aPrev - a0) : base;
		double pNext = hasNext ? p1 + wrapDeg(aNext - a1) : p1;
		return (float) monotoneCubic(pPrev, base, p1, pNext, hasPrev, hasNext, tPrev, t0, t1, tNext, u);
	}

	private static double wrapDeg(double delta) {
		return ((delta % 360.0) + 540.0) % 360.0 - 180.0;
	}

	// Debugify MC-118740 tracks a separate ticker in PlayerEntity.tick(), which replay cancels.
	static void syncDebugifyAttackTicker(Object player, int ticks) {
		Class<?> type = player.getClass();
		Field field = debugifyTickerField;
		if (type != debugifyTickerCheckedClass) {
			field = findDeclaredIntField(type, "visualAttackStrengthTicker");
			debugifyTickerField = field;
			debugifyTickerCheckedClass = type;
		}
		if (field == null) {
			return;
		}
		try {
			field.setInt(player, ticks);
		} catch (IllegalAccessException | RuntimeException e) {
			LOGGER.debug("disabling Debugify attack ticker sync: {}", e.toString());
			debugifyTickerField = null;
		}
	}

	private static Field findDeclaredIntField(Class<?> type, String name) {
		for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
			try {
				Field f = cur.getDeclaredField(name);
				if (f.getType() != int.class) {
					return null;
				}
				f.setAccessible(true);
				return f;
			} catch (NoSuchFieldException ignored) {
				// Not mixed into this class; keep walking up the hierarchy.
			} catch (RuntimeException e) {
				LOGGER.debug("could not access {}: {}", name, e.toString());
				return null;
			}
		}
		return null;
	}

	private static float lerpAngleDeg(float a, float b, double t) {
		float delta = ((b - a) % 360.0f + 540.0f) % 360.0f - 180.0f;
		return a + (float) (delta * t);
	}
}
