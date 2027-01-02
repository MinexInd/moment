package net.minex.moment.client.mixin;

//? if >=26.3 {
/*import net.minecraft.client.player.LocalPlayer;*/
//? } else {
import net.minecraft.client.renderer.GameRenderer;
//? }
import net.minecraft.world.item.ItemStack;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses floating item animations (e.g. Totem of Undying pop) while seeking or opening a clip. */
//? if >=26.3 {
/*@Mixin(LocalPlayer.class)*/
//? } else {
@Mixin(GameRenderer.class)
//? }
public class GameRendererSeekMixin {
	@Inject(method = "displayItemActivation(Lnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressFloatingItemDuringSeek(ItemStack floatingItem, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}
}
