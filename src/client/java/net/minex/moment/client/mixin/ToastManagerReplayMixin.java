package net.minex.moment.client.mixin;

import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses vanilla advancement, recipe, tutorial, and system toasts during replay playback. */
@Mixin(ToastManager.class)
public class ToastManagerReplayMixin {
	@Inject(method = "addToast(Lnet/minecraft/client/gui/components/toasts/Toast;)V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressVanillaToastsInReplay(Toast toast, CallbackInfo ci) {
		if (ReplayManager.isActive()) {
			ci.cancel();
		}
	}
}
