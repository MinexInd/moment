package net.minex.moment.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
//? if >=26.2 {
/*import org.joml.Vector3fc;*/
//? }
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;*/
//? } else {
import net.minecraft.world.entity.Entity;
//? if >=1.21.11 {
import net.minecraft.world.level.Level;
//? } else {
/*import net.minecraft.world.level.BlockGetter;*/
//? }
//? }
import net.minex.moment.client.compat.VersionCompat;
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
	//? if >=26.2 {
	/*@Shadow @Final private static Vector3fc FORWARDS;
	@Shadow @Final private static Vector3fc UP;
	@Shadow @Final private static Vector3fc LEFT;*/
	//? } else {
	@Shadow @Final private static Vector3f FORWARDS;
	@Shadow @Final private static Vector3f UP;
	@Shadow @Final private static Vector3f LEFT;
	//? }

	@Shadow private boolean detached;
	@Shadow private float yRot;
	@Shadow private float xRot;
	@Shadow @Final private Quaternionf rotation;
	@Shadow @Final private Vector3f forwards;
	@Shadow @Final private Vector3f up;
	@Shadow @Final private Vector3f left;

	@Shadow protected abstract void setPosition(double x, double y, double z);
	@Shadow protected abstract void setRotation(float yaw, float pitch);

	//? if >=26.1 {
	/*@Inject(method = "alignWithEntity(F)V", at = @At("TAIL"))
	private void moment$applyReplayCamera(float tickProgress, CallbackInfo ci) {*/
	//? } else if >=1.21.11 {
	@Inject(method = "setup(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;ZZF)V", at = @At("TAIL"))
	private void moment$applyReplayCamera(Level area, Entity focusedEntity, boolean thirdPerson, boolean inverseView,
			float tickProgress, CallbackInfo ci) {
	//? } else {
	/*@Inject(method = "setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V", at = @At("TAIL"))
	private void moment$applyReplayCamera(BlockGetter area, Entity focusedEntity, boolean thirdPerson, boolean inverseView,
			float tickProgress, CallbackInfo ci) {*/
	//? }
		if (!ReplayManager.isActive()) {
			return;
		}
		boolean detached = ReplayCameraController.isDetached();
		if (detached) {
			Minecraft client = Minecraft.getInstance();
			if (ReplayCameraController.isFreecam() && !ReplayCameraController.isPathDrivingCamera()
					&& !net.minex.moment.client.export.ReplayExporter.isExporting()) {
				var screen = VersionCompat.screen(client);
				boolean allowMove = screen == null || ReplayEditorScreen.allowsFreecamInput(screen);
				ReplayCameraController.updateFreecam(client, allowMove);
			}
			this.detached = true;
			this.setPosition(ReplayCameraController.x(), ReplayCameraController.y(), ReplayCameraController.z());
		} else if (!ReplayCameraController.isFirstPersonPov()) {
			this.detached = true;
		}

		float baseYaw = detached ? ReplayCameraController.yaw() : this.yRot;
		float basePitch = detached ? ReplayCameraController.pitch() : this.xRot;
		float baseRoll = detached ? ReplayCameraController.roll() : 0.0f;

		float camYaw = baseYaw + ReplayCameraController.shakeYaw();
		float camPitch = Math.max(-89.9f, Math.min(89.9f, basePitch + ReplayCameraController.shakePitch()));
		float camRoll = baseRoll + ReplayCameraController.shakeRoll();

		if (detached || ReplayCameraController.hasShake()) {
			if (Math.abs(camRoll) < 1e-4f) {
				this.setRotation(camYaw, camPitch);
			} else {
				this.yRot = camYaw;
				this.xRot = camPitch;
				float rad = (float) (Math.PI / 180.0);
				this.rotation.rotationYXZ((float) Math.PI - camYaw * rad, -camPitch * rad, camRoll * rad);
				FORWARDS.rotate(this.rotation, this.forwards);
				UP.rotate(this.rotation, this.up);
				LEFT.rotate(this.rotation, this.left);
			}
		}
	}

	//? if >=26.1 {
	/*@Inject(method = "calculateFov(F)F", at = @At("RETURN"), cancellable = true)
	private void moment$overrideFov(float tickProgress, CallbackInfoReturnable<Float> cir) {
		if (ReplayCameraController.isDetached() && ReplayCameraController.fovOverride() > 0.0f) {
			cir.setReturnValue(ReplayCameraController.fovOverride());
		}
	}*/
	//? }
}
