package net.minex.moment.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;*/
//? } else if >=26.1 {
/*import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;*/
//? } else {
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? }
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayback;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drives 125+ Hz lerped local-player/GUI capture during live play, continuous
 * nanosecond pose interpolation during live replay, FOV overrides, and Freecam hand suppression.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Shadow @Final private Minecraft minecraft;
	//? if >=26.1 {
	/*@Shadow @Final private LightmapRenderStateExtractor lightmapRenderStateExtractor;*/
	//? } else {
	@Shadow @Final private LightTexture lightTexture;
	//? }

	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezeGameRendererOnPause(CallbackInfo ci) {
		if (ReplayManager.isWorldFrozen() && this.minecraft.getCameraEntity() != null) {
			// Keep lightmap updates alive so time-of-day and brightness overrides apply while paused.
			//? if >=26.1 {
			/*this.lightmapRenderStateExtractor.tick();*/
			//? } else {
			this.lightTexture.tick();
			//? }
			ci.cancel();
		}
	}

	//? if >=26.3 {
	/*@Inject(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"))*/
	//? } else {
	@Inject(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"))
	//? }
	private void moment$captureOrSmoothReplayFrame(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			ReplayPlayerController.captureFrame(minecraft, tickCounter.getGameTimeDeltaPartialTick(false));
			ReplayGuiController.captureFrame(minecraft);
			return;
		}
		if (ReplayExporter.isExporting()) {
			return;
		}
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null || minecraft.player == null) {
			return;
		}
		double smoothMs = playback.advanceSmoothClock();
		if (!ReplayManager.isMenuPaused(minecraft)) {
			try {
				playback.pumpDueFrames(smoothMs);
			} catch (java.io.IOException e) {
				org.slf4j.LoggerFactory.getLogger("moment").warn("failed to pump replay frames at {} ms: {}",
						Math.round(smoothMs), e.toString());
			}
		}
		ReplayPlayerController.applyAt(minecraft, playback, smoothMs);
		ReplayGuiController.applyAt(minecraft, playback, smoothMs);
		ReplayCameraController.applyPathAt(smoothMs);
	}

	//? if >=26.3 {
	/*@Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V", at = @At("HEAD"), cancellable = true)
	private void moment$hideHandInFreecam(CameraRenderState cameraState, PlayerRenderState playerState, GpuTextureView target,
			CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipHurtTiltInFreecam(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipBobViewInFreecam(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}*/
	//? } else if >=26.1 {
	/*@Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V", at = @At("HEAD"), cancellable = true)
	private void moment$hideHandInFreecam(CameraRenderState cameraState, float tickProgress, Matrix4fc positionMatrix,
			CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipHurtTiltInFreecam(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipBobViewInFreecam(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}*/
	//? } else {
	@Inject(method = "getFov(Lnet/minecraft/client/Camera;FZ)F", at = @At("RETURN"), cancellable = true)
	private void moment$overrideFov(Camera camera, float tickProgress, boolean changingFov,
			CallbackInfoReturnable<Float> cir) {
		if (changingFov && ReplayCameraController.isDetached() && ReplayCameraController.fovOverride() > 0.0f) {
			cir.setReturnValue(ReplayCameraController.fovOverride());
		}
	}

	@Inject(method = "renderItemInHand(FZLorg/joml/Matrix4f;)V", at = @At("HEAD"), cancellable = true)
	private void moment$hideHandInFreecam(float tickProgress, boolean sleeping, Matrix4f positionMatrix,
			CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipHurtTiltInFreecam(PoseStack matrices, float tickProgress, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipBobViewInFreecam(PoseStack matrices, float tickProgress, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}
	//? }
}
