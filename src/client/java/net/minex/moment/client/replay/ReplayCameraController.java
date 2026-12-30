package net.minex.moment.client.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.Vec3d;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.mixin.KeyBindingAccessor;
import org.lwjgl.glfw.GLFW;

/**
 * Manages replay camera modes (First-Person, Spectator/3rd-Person, Detached Freecam),
 * smooth damped flight, roll, FOV zoom, deterministic camera shake, and spline path playback.
 */
public final class ReplayCameraController {
	private static final double MIN_FLY_SPEED = 0.5;
	private static final double MAX_FLY_SPEED = 120.0;
	private static final double DEFAULT_FLY_SPEED = 10.9;

	private static CameraMode mode = CameraMode.FREECAM;
	private static boolean poseInitialized;
	private static boolean freecamInitialized;
	private static boolean pathDriving;

	private static double x;
	private static double y;
	private static double z;
	private static double vx;
	private static double vy;
	private static double vz;
	private static float yaw;
	private static float pitch;
	private static float roll;
	private static float fovOverride = -1.0f;
	private static float shakeYaw;
	private static float shakePitch;
	private static float shakeRoll;
	private static double flySpeed = DEFAULT_FLY_SPEED;
	private static long lastFrameNanos;
	private static Perspective savedPerspective;
	private static KeyBinding rollLeftKey;
	private static KeyBinding rollRightKey;
	private static KeyBinding rollResetKey;

	private ReplayCameraController() {
	}

	public static void registerRollKeys(KeyBinding left, KeyBinding right, KeyBinding reset) {
		rollLeftKey = left;
		rollRightKey = right;
		rollResetKey = reset;
	}

	public static void onReplayStart(MinecraftClient client) {
		onReplayStart(client, ReplayExporter.isExporting());
	}

	public static void onReplayStart(MinecraftClient client, boolean startInFirstPerson) {
		mode = startInFirstPerson ? CameraMode.FIRST_PERSON : CameraMode.FREECAM;
		poseInitialized = false;
		freecamInitialized = false;
		pathDriving = false;
		vx = vy = vz = 0.0;
		roll = 0.0f;
		shakeYaw = shakePitch = shakeRoll = 0.0f;
		fovOverride = -1.0f;
		flySpeed = DEFAULT_FLY_SPEED;
		lastFrameNanos = System.nanoTime();
		if (client != null && client.options != null) {
			savedPerspective = client.options.getPerspective();
			if (startInFirstPerson) {
				client.options.setPerspective(Perspective.FIRST_PERSON);
			}
		}
	}

	public static void onReplayStop(MinecraftClient client) {
		mode = CameraMode.FREECAM;
		poseInitialized = false;
		freecamInitialized = false;
		pathDriving = false;
		vx = vy = vz = 0.0;
		roll = 0.0f;
		shakeYaw = shakePitch = shakeRoll = 0.0f;
		fovOverride = -1.0f;
		if (client != null && client.options != null && savedPerspective != null) {
			client.options.setPerspective(savedPerspective);
		}
		savedPerspective = null;
	}

	public static CameraMode mode() {
		return mode;
	}

	public static boolean isPoseInitialized() {
		return poseInitialized;
	}

	public static void setMode(MinecraftClient client, CameraMode newMode) {
		if (newMode == null || mode == newMode) {
			return;
		}
		if (newMode == CameraMode.FREECAM && mode != CameraMode.FREECAM) {
			seedFreecamFromPlayer(client);
		}
		mode = newMode;
		if (newMode != CameraMode.FREECAM) {
			vx = vy = vz = 0.0;
			roll = 0.0f;
			fovOverride = -1.0f;
		}
		if (client != null && client.options != null) {
			if (newMode == CameraMode.FIRST_PERSON) {
				client.options.setPerspective(Perspective.FIRST_PERSON);
			} else if (newMode == CameraMode.SPECTATOR_FOLLOW) {
				client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
			}
		}
		if (!isFirstPersonPov()) {
			ReplayGuiController.closeIfNeeded(client);
		}
	}

	/** Toggles cleanly between Free Cam and 1st-person Spectate Player POV. */
	public static void toggleSpectatePov(MinecraftClient client) {
		if (mode == CameraMode.FREECAM) {
			setMode(client, CameraMode.FIRST_PERSON);
		} else {
			setMode(client, CameraMode.FREECAM);
		}
	}

	public static CameraMode cycleMode(MinecraftClient client) {
		CameraMode next = switch (mode) {
			case FREECAM -> CameraMode.FIRST_PERSON;
			case FIRST_PERSON -> CameraMode.SPECTATOR_FOLLOW;
			case SPECTATOR_FOLLOW -> CameraMode.FREECAM;
		};
		setMode(client, next);
		return next;
	}

	/** True only when actively spectating the player's 1st-person POV (isolated from Freecam/3rd-person). */
	public static boolean isFirstPersonPov() {
		if (!ReplayManager.isActive() || mode != CameraMode.FIRST_PERSON) {
			return false;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		return client == null || client.options == null || client.options.getPerspective().isFirstPerson();
	}

	/** True when camera is attached to the recorded player in either 1st-person or 3rd-person follow mode. */
	public static boolean isSpectatingPlayer() {
		return ReplayManager.isActive()
				&& (mode == CameraMode.FIRST_PERSON || mode == CameraMode.SPECTATOR_FOLLOW);
	}

	/** True whenever the camera is detached from the recorded player entity. */
	public static boolean isDetached() {
		return ReplayManager.isActive() && mode == CameraMode.FREECAM;
	}

	public static boolean isFreecam() {
		return ReplayManager.isActive() && mode == CameraMode.FREECAM;
	}

	public static boolean shouldHideVanillaHud() {
		return shouldHideHudElement(EnvironmentOverride.HudElement.MAIN);
	}

	public static boolean shouldHideHudElement(EnvironmentOverride.HudElement elem) {
		if (!ReplayManager.isActive()) {
			return false;
		}
		if (!isFirstPersonPov()) {
			return true;
		}
		if (ReplayExporter.isExporting()) {
			return !ReplayExporter.shouldShowHudInExport() || !EnvironmentOverride.isElementVisible(elem);
		}
		if (MinecraftClient.getInstance().currentScreen instanceof ReplayEditorScreen) {
			return !EnvironmentOverride.isElementVisible(elem);
		}
		if (!EnvironmentOverride.isElementVisible(elem)) {
			return true;
		}
		ReplayProject project = ReplayManager.activeProject();
		return project != null && !project.includeHudAndGuis();
	}

	public static void ensureFreecamSpawned(MinecraftClient client) {
		if (isFreecam() && !freecamInitialized && client != null && client.player != null) {
			focusOnPlayer(client);
		}
	}

	/** Places Free Cam ~3.0 blocks behind and ~1.6 blocks above the recorded player looking slightly down (~18 deg). */
	public static void focusOnPlayer(MinecraftClient client) {
		if (client == null || client.player == null) {
			return;
		}
		var player = client.player;
		float pyaw = player.getYaw();
		double yawRad = Math.toRadians(pyaw);
		double fx = -Math.sin(yawRad);
		double fz = Math.cos(yawRad);
		x = player.getX() - fx * 3.0;
		y = player.getY() + 1.6;
		z = player.getZ() - fz * 3.0;
		yaw = pyaw;
		pitch = 18.0f;
		roll = 0.0f;
		vx = vy = vz = 0.0;
		poseInitialized = true;
		freecamInitialized = true;
	}

	private static void seedFreecamFromPlayer(MinecraftClient client) {
		if (client == null) {
			return;
		}
		Camera cam = client.gameRenderer != null ? client.gameRenderer.getCamera() : null;
		if (mode == CameraMode.SPECTATOR_FOLLOW && cam != null && cam.isReady()) {
			Vec3d pos = cam.getCameraPos();
			x = pos.x;
			y = pos.y;
			z = pos.z;
			yaw = cam.getYaw();
			pitch = clampPitch(cam.getPitch());
			roll = 0.0f;
			vx = vy = vz = 0.0;
			poseInitialized = true;
			freecamInitialized = true;
			return;
		}
		if (client.player != null) {
			var player = client.player;
			float pyaw = player.getYaw();
			double yawRad = Math.toRadians(pyaw);
			double fx = -Math.sin(yawRad);
			double fz = Math.cos(yawRad);
			x = player.getX() - fx * 1.8;
			y = player.getEyeY() + 0.4;
			z = player.getZ() - fz * 1.8;
			yaw = pyaw;
			pitch = clampPitch(player.getPitch());
			roll = 0.0f;
			vx = vy = vz = 0.0;
			poseInitialized = true;
			freecamInitialized = true;
			return;
		}
		seedFromClientCamera(client);
	}

	public static void seedFromClientCamera(MinecraftClient client) {
		if (client == null) {
			return;
		}
		Camera cam = client.gameRenderer != null ? client.gameRenderer.getCamera() : null;
		if (cam != null && cam.isReady()) {
			Vec3d pos = cam.getCameraPos();
			x = pos.x;
			y = pos.y;
			z = pos.z;
			yaw = cam.getYaw();
			pitch = clampPitch(cam.getPitch());
			roll = 0.0f;
			poseInitialized = true;
			freecamInitialized = true;
			return;
		}
		if (client.player != null) {
			focusOnPlayer(client);
		}
	}

	public static boolean isPathDrivingCamera() {
		return pathDriving;
	}

	/**
	 * Evaluates the active project's camera spline at {@code tMs}. Drives the camera during
	 * offline export or live playback in Free Cam; yields to manual flight while paused.
	 */
	public static boolean applyPathAt(double tMs) {
		if (!ReplayManager.isActive()) {
			pathDriving = false;
			return false;
		}
		ReplayProject project = ReplayManager.activeProject();
		if (project == null || !project.useCameraPath()
				|| project.cameraKeyframes == null || project.cameraKeyframes.isEmpty()) {
			pathDriving = false;
			return false;
		}
		boolean exporting = ReplayExporter.isExporting();
		ReplayPlayback pb = ReplayManager.active();
		boolean livePlaying = pb != null && !pb.isPaused() && mode == CameraMode.FREECAM;
		if (!exporting && !livePlaying) {
			pathDriving = false;
			return false;
		}
		CameraPath.Pose pose = CameraPath.evaluate(project.cameraKeyframes, tMs);
		if (pose == null) {
			pathDriving = false;
			return false;
		}
		if (exporting && mode != CameraMode.FREECAM) {
			mode = CameraMode.FREECAM;
		}
		jumpToPose(pose.x(), pose.y(), pose.z(), pose.yaw(), pose.pitch(), pose.roll(), pose.fov());
		pathDriving = true;
		return true;
	}

	public static void jumpToPose(double px, double py, double pz, float pyaw, float ppitch, float proll, float pfov) {
		x = px;
		y = py;
		z = pz;
		yaw = pyaw;
		pitch = clampPitch(ppitch);
		roll = normalizeAngle(proll);
		fovOverride = pfov > 0 ? pfov : -1.0f;
		vx = vy = vz = 0.0;
		poseInitialized = true;
		freecamInitialized = true;
	}

	/** Deterministic multi-octave handheld shake seeded purely by replay timestamp {@code tMs}. */
	public static void applyShakeAt(double tMs, float strength) {
		if (strength <= 0.005f) {
			shakeYaw = 0.0f;
			shakePitch = 0.0f;
			shakeRoll = 0.0f;
			return;
		}
		double s = strength * strength;
		double t = tMs * 0.001;
		shakeYaw = (float) ((Math.sin(t * 7.3) * 0.55 + Math.sin(t * 17.9 + 1.4) * 0.30 + Math.sin(t * 31.1 + 2.7) * 0.15) * 2.4 * s);
		shakePitch = (float) ((Math.sin(t * 8.1 + 0.9) * 0.55 + Math.sin(t * 19.3 + 2.1) * 0.30 + Math.sin(t * 29.7 + 0.4) * 0.15) * 2.0 * s);
		shakeRoll = (float) ((Math.sin(t * 6.4 + 2.3) * 0.60 + Math.sin(t * 14.7 + 0.7) * 0.40) * 1.8 * s);
	}

	public static boolean hasShake() {
		return Math.abs(shakeYaw) > 1e-4f || Math.abs(shakePitch) > 1e-4f || Math.abs(shakeRoll) > 1e-4f;
	}

	public static float shakeYaw() {
		return shakeYaw;
	}

	public static float shakePitch() {
		return shakePitch;
	}

	public static float shakeRoll() {
		return shakeRoll;
	}

	public static void updateFreecam(MinecraftClient client, boolean allowKeyboardMotion) {
		long now = System.nanoTime();
		double dt = lastFrameNanos == 0L ? 0.016 : Math.min(0.1, (now - lastFrameNanos) / 1_000_000_000.0);
		lastFrameNanos = now;

		if (!isFreecam()) {
			return;
		}
		if (!freecamInitialized || !poseInitialized) {
			focusOnPlayer(client);
			if (!poseInitialized) {
				seedFromClientCamera(client);
			}
		}
		if (!allowKeyboardMotion || client == null || client.options == null) {
			double damp = Math.exp(-dt * 14.0);
			vx *= damp;
			vy *= damp;
			vz *= damp;
			x += vx * dt;
			y += vy * dt;
			z += vz * dt;
			return;
		}

		double forward = 0.0;
		if (isKeyHeld(client, client.options.forwardKey)) forward += 1.0;
		if (isKeyHeld(client, client.options.backKey)) forward -= 1.0;

		double strafe = 0.0;
		if (isKeyHeld(client, client.options.rightKey)) strafe += 1.0;
		if (isKeyHeld(client, client.options.leftKey)) strafe -= 1.0;

		double vertical = 0.0;
		if (isKeyHeld(client, client.options.jumpKey)) vertical += 1.0;
		if (isKeyHeld(client, client.options.sneakKey)) vertical -= 1.0;

		// Only apply camera roll via explicit user-bound roll keys (unbound by default so ESDF never rolls!)
		if (isKeyHeld(client, rollResetKey)) {
			roll = 0.0f;
		} else {
			boolean rollL = isKeyHeld(client, rollLeftKey);
			boolean rollR = isKeyHeld(client, rollRightKey);
			if (rollL && rollR) {
				roll = 0.0f;
			} else if (rollL) {
				roll = Math.max(-45.0f, roll - (float) (45.0 * dt));
			} else if (rollR) {
				roll = Math.min(45.0f, roll + (float) (45.0 * dt));
			}
		}

		double speed = flySpeed * (isKeyHeld(client, client.options.sprintKey) ? 2.0 : 1.0);
		double yawRad = Math.toRadians(yaw);

		// Creative-mode horizontal plane: WASD stays level regardless of pitch; Space/Shift move straight up/down
		double fx = -Math.sin(yawRad);
		double fz = Math.cos(yawRad);
		double rx = -Math.cos(yawRad);
		double rz = -Math.sin(yawRad);

		double hx = fx * forward + rx * strafe;
		double hz = fz * forward + rz * strafe;
		double hLen = Math.hypot(hx, hz);
		if (hLen > 1e-6) {
			hx = (hx / hLen) * speed;
			hz = (hz / hLen) * speed;
		}
		double ty = vertical * speed;

		double blend = 1.0 - Math.exp(-dt * 24.0);
		vx += (hx - vx) * blend;
		vy += (ty - vy) * blend;
		vz += (hz - vz) * blend;

		x += vx * dt;
		y += vy * dt;
		z += vz * dt;
	}

	public static void onMouseLook(double deltaX, double deltaY) {
		if (!isFreecam() || pathDriving) {
			return;
		}
		yaw += (float) (deltaX * 0.15);
		pitch = clampPitch(pitch + (float) (deltaY * 0.15));
	}

	public static void onMouseScroll(double vertical) {
		if (!isFreecam() || vertical == 0.0) {
			return;
		}
		flySpeed = Math.max(MIN_FLY_SPEED, Math.min(MAX_FLY_SPEED, flySpeed * Math.pow(1.16, vertical)));
	}

	public static double x() {
		return x;
	}

	public static double y() {
		return y;
	}

	public static double z() {
		return z;
	}

	public static float yaw() {
		return yaw;
	}

	public static float pitch() {
		return pitch;
	}

	public static float roll() {
		return roll;
	}

	public static float fovOverride() {
		return fovOverride;
	}

	public static void setFovOverride(float fov) {
		fovOverride = fov;
	}

	public static double flySpeed() {
		return flySpeed;
	}

	public static void setFlySpeed(double speed) {
		flySpeed = Math.max(MIN_FLY_SPEED, Math.min(MAX_FLY_SPEED, speed));
	}

	public static void setRoll(float degrees) {
		roll = Math.max(-45.0f, Math.min(45.0f, degrees));
	}

	/** Checks both KeyBinding.isPressed() and raw GLFW bound key state so ESDF/custom binds fly inside Screens too. */
	public static boolean isKeyHeld(MinecraftClient client, KeyBinding kb) {
		if (kb == null || kb.isUnbound()) {
			return false;
		}
		if (kb.isPressed()) {
			return true;
		}
		if (client == null || client.getWindow() == null) {
			return false;
		}
		InputUtil.Key bound = ((KeyBindingAccessor) kb).moment$getBoundKey();
		if (bound == null || bound == InputUtil.UNKNOWN_KEY) {
			return false;
		}
		if (bound.getCategory() == InputUtil.Type.KEYSYM) {
			return InputUtil.isKeyPressed(client.getWindow(), bound.getCode());
		}
		if (bound.getCategory() == InputUtil.Type.MOUSE) {
			return GLFW.glfwGetMouseButton(client.getWindow().getHandle(), bound.getCode()) == GLFW.GLFW_PRESS;
		}
		return false;
	}

	/** True when {@code keyCode} is bound to any movement/jump/sneak/sprint key so single-letter shortcuts never collide with ESDF. */
	public static boolean matchesMovementKey(MinecraftClient client, int keyCode) {
		if (client == null || client.options == null || keyCode == GLFW.GLFW_KEY_UNKNOWN) {
			return false;
		}
		return matchesKey(client.options.forwardKey, keyCode)
				|| matchesKey(client.options.backKey, keyCode)
				|| matchesKey(client.options.leftKey, keyCode)
				|| matchesKey(client.options.rightKey, keyCode)
				|| matchesKey(client.options.jumpKey, keyCode)
				|| matchesKey(client.options.sneakKey, keyCode)
				|| matchesKey(client.options.sprintKey, keyCode);
	}

	private static boolean matchesKey(KeyBinding kb, int keyCode) {
		if (kb == null || kb.isUnbound()) return false;
		InputUtil.Key bound = ((KeyBindingAccessor) kb).moment$getBoundKey();
		return bound != null && bound.getCategory() == InputUtil.Type.KEYSYM && bound.getCode() == keyCode;
	}

	private static float clampPitch(float p) {
		return Math.max(-89.9f, Math.min(89.9f, p));
	}

	private static float normalizeAngle(float a) {
		float r = a % 360.0f;
		if (r > 180.0f) r -= 360.0f;
		if (r < -180.0f) r += 360.0f;
		return r;
	}
}
