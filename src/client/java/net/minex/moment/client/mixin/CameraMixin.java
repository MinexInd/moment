package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayEditorScreen;
import net.minex.moment.client.replay.ReplayManager;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overrides the client camera with Freecam, CameraPath pose, and deterministic camera shake during replay playback. */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow @Final private static Vector3f HORIZONTAL;
	@Shadow @Final private static Vector3f VERTICAL;
	@Shadow @Final private static Vector3f DIAGONAL;

	@Shadow private boolean thirdPerson;
	@Shadow private float yaw;
	@Shadow private float pitch;
	@Shadow @Final private Quaternionf rotation;
	@Shadow @Final private Vector3f horizontalPlane;
	@Shadow @Final private Vector3f verticalPlane;
	@Shadow @Final private Vector3f diagonalPlane;

	@Shadow protected abstract void setPos(double x, double y, double z);
	@Shadow protected abstract void setRotation(float yaw, float pitch);

	@Inject(method = "update(Lnet/minecraft/world/World;Lnet/minecraft/entity/Entity;ZZF)V", at = @At("TAIL"))
	private void moment$applyReplayCamera(World area, Entity focusedEntity, boolean thirdPerson, boolean inverseView,
			float tickProgress, CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		boolean detached = ReplayCameraController.isDetached();
		if (detached) {
			MinecraftClient client = MinecraftClient.getInstance();
			if (ReplayCameraController.isFreecam() && !ReplayCameraController.isPathDrivingCamera()
					&& !net.minex.moment.client.export.ReplayExporter.isExporting()) {
				boolean allowMove = client.currentScreen == null || ReplayEditorScreen.allowsFreecamInput(client.currentScreen);
				ReplayCameraController.updateFreecam(client, allowMove);
			}
			this.thirdPerson = true;
			this.setPos(ReplayCameraController.x(), ReplayCameraController.y(), ReplayCameraController.z());
		} else if (!ReplayCameraController.isFirstPersonPov()) {
			this.thirdPerson = true;
		}

		float baseYaw = detached ? ReplayCameraController.yaw() : this.yaw;
		float basePitch = detached ? ReplayCameraController.pitch() : this.pitch;
		float baseRoll = detached ? ReplayCameraController.roll() : 0.0f;

		float camYaw = baseYaw + ReplayCameraController.shakeYaw();
		float camPitch = Math.max(-89.9f, Math.min(89.9f, basePitch + ReplayCameraController.shakePitch()));
		float camRoll = baseRoll + ReplayCameraController.shakeRoll();

		if (detached || ReplayCameraController.hasShake()) {
			if (Math.abs(camRoll) < 1e-4f) {
				this.setRotation(camYaw, camPitch);
			} else {
				this.yaw = camYaw;
				this.pitch = camPitch;
				float rad = (float) (Math.PI / 180.0);
				this.rotation.rotationYXZ((float) Math.PI - camYaw * rad, -camPitch * rad, camRoll * rad);
				HORIZONTAL.rotate(this.rotation, this.horizontalPlane);
				VERTICAL.rotate(this.rotation, this.verticalPlane);
				DIAGONAL.rotate(this.rotation, this.diagonalPlane);
			}
		}
	}
}
