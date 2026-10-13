package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.input.MouseInput;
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
@Mixin(Mouse.class)
public class MouseMixin {
	@Shadow @Final private MinecraftClient client;
	@Shadow private double cursorDeltaX;
	@Shadow private double cursorDeltaY;

	@Inject(method = "updateMouse(D)V", at = @At("HEAD"), cancellable = true)
	private void moment$handleReplayLook(double timeDelta, CallbackInfo ci) {
		if (!ReplayManager.isActive() || client.currentScreen != null) {
			return;
		}
		if (ReplayCameraController.isFreecam()) {
			double sens = client.options.getMouseSensitivity().getValue() * 0.6 + 0.2;
			double mult = sens * sens * sens * 8.0;
			double dx = cursorDeltaX * mult;
			double dy = cursorDeltaY * mult;
			if (client.options.getInvertMouseY().getValue()) {
				dy = -dy;
			}
			ReplayCameraController.onMouseLook(dx, dy);
			cursorDeltaX = 0.0;
			cursorDeltaY = 0.0;
			ci.cancel();
		} else {
			cursorDeltaX = 0.0;
			cursorDeltaY = 0.0;
			ci.cancel();
		}
	}

	@Inject(method = "onMouseButton(JLnet/minecraft/client/input/MouseInput;I)V", at = @At("HEAD"), cancellable = true)
	private void moment$blockClicksOnReplayedScreen(long window, MouseInput input, int action, CallbackInfo ci) {
		if (ReplayManager.isActive()
				&& window == client.getWindow().getHandle()
				&& ReplayGuiController.isReplayedScreen(client.currentScreen)) {
			ci.cancel();
		}
	}

	@Inject(method = "onMouseScroll(JDD)V", at = @At("HEAD"), cancellable = true)
	private void moment$handleFreecamSpeedScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		if (window == client.getWindow().getHandle() && ReplayGuiController.isReplayedScreen(client.currentScreen)) {
			ci.cancel();
			return;
		}
		if (client.currentScreen != null) {
			return;
		}
		if (window == client.getWindow().getHandle() && ReplayCameraController.isFreecam()) {
			ReplayCameraController.onMouseScroll(vertical);
			ci.cancel();
		}
	}
}
