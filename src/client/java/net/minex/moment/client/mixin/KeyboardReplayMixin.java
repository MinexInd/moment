package net.minex.moment.client.mixin;

import net.minecraft.client.Keyboard;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps replayed Inventory/Creative/Container/Chat screens read-only in Watch mode while routing
 * playback navigation shortcuts (Esc, M Studio, V Free Cam, Space/J Pause, F10 Library) cleanly.
 */
@Mixin(Keyboard.class)
public class KeyboardReplayMixin {
	@Shadow @Final private MinecraftClient client;

	@Inject(method = "onKey(JILnet/minecraft/client/input/KeyInput;)V", at = @At("HEAD"), cancellable = true)
	private void moment$guardReplayedScreenKeys(long window, int action, KeyInput input, CallbackInfo ci) {
		if (!ReplayManager.isActive()
				|| window != client.getWindow().getHandle()
				|| !ReplayGuiController.isReplayedScreen(client.currentScreen)) {
			return;
		}
		if (action == GLFW.GLFW_PRESS && input != null) {
			ReplayGuiController.handleReplayedScreenKey(client, input.key());
		}
		ci.cancel();
	}

	@Inject(method = "onChar(JLnet/minecraft/client/input/CharInput;)V", at = @At("HEAD"), cancellable = true)
	private void moment$blockCharOnReplayedScreen(long window, CharInput input, CallbackInfo ci) {
		if (ReplayManager.isActive()
				&& window == client.getWindow().getHandle()
				&& ReplayGuiController.isReplayedScreen(client.currentScreen)) {
			ci.cancel();
		}
	}
}
