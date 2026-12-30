package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.math.MatrixStack;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayback;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Drives 125+ Hz lerped local-player/GUI capture during live play, continuous
 * nanosecond pose interpolation during live replay, FOV overrides, and Freecam hand suppression.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Shadow @Final private MinecraftClient client;
	@Shadow @Final private LightmapTextureManager lightmapTextureManager;

	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezeGameRendererOnPause(CallbackInfo ci) {
		if (ReplayManager.isWorldFrozen() && this.client.getCameraEntity() != null) {
			// Keep lightmap updates alive so time-of-day and brightness overrides apply while paused.
			this.lightmapTextureManager.tick();
			ci.cancel();
		}
	}

	@Inject(method = "render(Lnet/minecraft/client/render/RenderTickCounter;Z)V", at = @At("HEAD"))
	private void moment$captureOrSmoothReplayFrame(RenderTickCounter tickCounter, boolean tick, CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			ReplayPlayerController.captureFrame(client, tickCounter.getTickProgress(false));
			ReplayGuiController.captureFrame(client);
			return;
		}
		if (ReplayExporter.isExporting()) {
			return;
		}
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null || client.player == null) {
			return;
		}
		double smoothMs = playback.advanceSmoothClock();
		if (!ReplayManager.isMenuPaused(client)) {
			try {
				playback.pumpDueFrames(smoothMs);
			} catch (java.io.IOException e) {
				org.slf4j.LoggerFactory.getLogger("moment").warn("failed to pump replay frames at {} ms: {}",
						Math.round(smoothMs), e.toString());
			}
		}
		ReplayPlayerController.applyAt(client, playback, smoothMs);
		ReplayGuiController.applyAt(client, playback, smoothMs);
		ReplayCameraController.applyPathAt(smoothMs);
	}

	@Inject(method = "getFov(Lnet/minecraft/client/render/Camera;FZ)F", at = @At("RETURN"), cancellable = true)
	private void moment$overrideFov(Camera camera, float tickProgress, boolean changingFov,
			CallbackInfoReturnable<Float> cir) {
		if (changingFov && ReplayCameraController.isDetached() && ReplayCameraController.fovOverride() > 0.0f) {
			cir.setReturnValue(ReplayCameraController.fovOverride());
		}
	}

	@Inject(method = "renderHand(FZLorg/joml/Matrix4f;)V", at = @At("HEAD"), cancellable = true)
	private void moment$hideHandInFreecam(float tickProgress, boolean sleeping, Matrix4f positionMatrix,
			CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "tiltViewWhenHurt(Lnet/minecraft/client/util/math/MatrixStack;F)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipHurtTiltInFreecam(MatrixStack matrices, float tickProgress, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}

	@Inject(method = "bobView(Lnet/minecraft/client/util/math/MatrixStack;F)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipBobViewInFreecam(MatrixStack matrices, float tickProgress, CallbackInfo ci) {
		if (ReplayManager.isActive() && !ReplayCameraController.isFirstPersonPov()) {
			ci.cancel();
		}
	}
}
