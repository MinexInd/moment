package net.minex.moment.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minex.moment.client.compat.VersionCompat;
//? if >=26.3 {
/*import net.minex.moment.client.imgui.ImGuiBackend;*/
//? }
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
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
@Mixin(KeyboardHandler.class)
public class KeyboardReplayMixin {
	@Shadow @Final private Minecraft minecraft;

	@Inject(method = "keyPress(JILnet/minecraft/client/input/KeyEvent;)V", at = @At("HEAD"), cancellable = true)
	private void moment$guardReplayedScreenKeys(long window, int action, KeyEvent input, CallbackInfo ci) {
		//? if >=26.3 {
		/*if (window == minecraft.getWindow().handle() && input != null) {
			ImGuiBackend.onSdlKey(input.key(), action, input.modifiers());
		}*/
		//? }
		if (!ReplayManager.isActive()
				|| window != minecraft.getWindow().handle()
				|| !ReplayGuiController.isReplayedScreen(VersionCompat.screen(minecraft))) {
			return;
		}
		if (action == InputConstants.PRESS && input != null) {
			ReplayGuiController.handleReplayedScreenKey(minecraft, input.key());
		}
		ci.cancel();
	}

	@Inject(method = "charTyped(JLnet/minecraft/client/input/CharacterEvent;)V", at = @At("HEAD"), cancellable = true)
	private void moment$blockCharOnReplayedScreen(long window, CharacterEvent input, CallbackInfo ci) {
		//? if >=26.3 {
		/*if (window == minecraft.getWindow().handle() && input != null) {
			ImGuiBackend.onSdlChar(input.codepoint());
		}*/
		//? }
		if (ReplayManager.isActive()
				&& window == minecraft.getWindow().handle()
				&& ReplayGuiController.isReplayedScreen(VersionCompat.screen(minecraft))) {
			ci.cancel();
		}
	}
}
