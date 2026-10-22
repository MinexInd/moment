package net.minex.moment.client.mixin;

import net.minecraft.client.render.GameRenderer;
import net.minecraft.item.ItemStack;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses floating item animations (e.g. Totem of Undying pop) while seeking or opening a clip. */
@Mixin(GameRenderer.class)
public class GameRendererSeekMixin {
	@Inject(method = "showFloatingItem(Lnet/minecraft/item/ItemStack;)V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressFloatingItemDuringSeek(ItemStack floatingItem, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}
}
