package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses vanilla attack/use/hotbar/drop actions while watching a replay, and captures
 * server-opened container screens without closing Studio or interrupting Free Cam / seeks.
 */
@Mixin(MinecraftClient.class)
public class MinecraftClientInputMixin {
	@Inject(method = "handleInputEvents()V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressVanillaInputEventsInReplay(CallbackInfo ci) {
		if (ReplayManager.isActive()) {
			ci.cancel();
		}
	}

	@Inject(method = "setScreen(Lnet/minecraft/client/gui/screen/Screen;)V", at = @At("HEAD"), cancellable = true)
	private void moment$captureContainerScreenWithoutSwap(Screen screen, CallbackInfo ci) {
		if (ReplayManager.isActive()
				&& ReplayGuiController.isSuppressingScreenSwap()
				&& screen instanceof HandledScreen<?>) {
			ReplayGuiController.captureContainerScreen(screen);
			ci.cancel();
		}
	}
}
