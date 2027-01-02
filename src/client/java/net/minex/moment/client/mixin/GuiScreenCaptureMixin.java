package net.minex.moment.client.mixin;

import net.minecraft.client.gui.Gui;
//? if >=26.2 {
/*import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;*/
//? }
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Gui.class)
public class GuiScreenCaptureMixin {
	//? if >=26.2 {
	/*@Inject(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"), cancellable = true)
	private void moment$captureContainerScreenWithoutSwap(Screen screen, CallbackInfo ci) {
		if (ReplayManager.isActive()
				&& ReplayGuiController.isSuppressingScreenSwap()
				&& screen instanceof AbstractContainerScreen<?>) {
			ReplayGuiController.captureContainerScreen(screen);
			ci.cancel();
		}
	}*/
	//? }
}
