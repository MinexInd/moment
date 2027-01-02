package net.minex.moment.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.minex.moment.client.compat.VersionCompat;
//? if >=26.3 {
/*import net.minex.moment.client.imgui.ImGuiBackend;*/
//? }
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes mouse look and scroll wheel to Freecam during replay playback. */
@Mixin(MouseHandler.class)
public class MouseMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow private double accumulatedDX;
	@Shadow private double accumulatedDY;

	@Inject(method = "turnPlayer(D)V", at = @At("HEAD"), cancellable = true)
	private void moment$handleReplayLook(double timeDelta, CallbackInfo ci) {
		if (!ReplayManager.isActive() || VersionCompat.screen(minecraft) != null) {
			return;
		}
		if (ReplayCameraController.isFreecam()) {
			double sens = minecraft.options.sensitivity().get() * 0.6 + 0.2;
			double mult = sens * sens * sens * 8.0;
			double dx = accumulatedDX * mult;
			double dy = accumulatedDY * mult;
			if (minecraft.options.invertMouseY().get()) {
				dy = -dy;
			}
			ReplayCameraController.onMouseLook(dx, dy);
			accumulatedDX = 0.0;
			accumulatedDY = 0.0;
			ci.cancel();
		} else {
			accumulatedDX = 0.0;
			accumulatedDY = 0.0;
			ci.cancel();
		}
	}

	@Inject(method = "onButton(JLnet/minecraft/client/input/MouseButtonInfo;I)V", at = @At("HEAD"), cancellable = true)
	private void moment$blockClicksOnReplayedScreen(long window, MouseButtonInfo input, int action, CallbackInfo ci) {
		//? if >=26.3 {
		/*if (window == minecraft.getWindow().handle() && input != null) {
			ImGuiBackend.onSdlMouseButton(input.button(), action);
		}*/
		//? }
		if (ReplayManager.isActive()
				&& window == minecraft.getWindow().handle()
				&& ReplayGuiController.isReplayedScreen(VersionCompat.screen(minecraft))) {
			ci.cancel();
		}
	}

	@Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true)
	private void moment$handleFreecamSpeedScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
		//? if >=26.3 {
		/*if (window == minecraft.getWindow().handle()) {
			ImGuiBackend.onSdlScroll(horizontal, vertical);
		}*/
		//? }
		if (!ReplayManager.isActive()) {
			return;
		}
		if (window == minecraft.getWindow().handle() && ReplayGuiController.isReplayedScreen(VersionCompat.screen(minecraft))) {
			ci.cancel();
			return;
		}
		if (VersionCompat.screen(minecraft) != null) {
			return;
		}
		if (window == minecraft.getWindow().handle() && ReplayCameraController.isFreecam()) {
			ReplayCameraController.onMouseScroll(vertical);
			ci.cancel();
		}
	}
}
