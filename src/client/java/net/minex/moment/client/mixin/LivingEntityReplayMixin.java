package net.minex.moment.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if >=26.3 {
/*import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;*/
//? }
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents vanilla hand-swing and active-item ticking from fighting recorded
 * swingProgress and item-use animations on the local replay player.
 */
@Mixin(LivingEntity.class)
public class LivingEntityReplayMixin {
	//? if >=26.3 {
	/*@Redirect(
			method = "baseTick()V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity$SwingState;tick()V")
	)
	private void moment$suppressTickHandSwing(LivingEntity.SwingState swingState) {
		if (ReplayManager.isActive() && (Object) this == Minecraft.getInstance().player) {
			return;
		}
		swingState.tick();
	}

	@Inject(
			method = "swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z",
			at = @At("RETURN")
	)
	private void moment$captureLiveSwing(InteractionHand hand, SwingAnimation animation, boolean sendToServer,
			CallbackInfoReturnable<Boolean> cir) {
		if (ReplayManager.isActive() || !cir.getReturnValueZ()) {
			return;
		}
		if ((Object) this == Minecraft.getInstance().player) {
			ReplayPlayerController.onLiveHandSwing(hand);
		}
	}*/
	//? } else {
	@Inject(method = "updateSwingTime()V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressTickHandSwing(CallbackInfo ci) {
		if (ReplayManager.isActive() && (Object) this == Minecraft.getInstance().player) {
			ci.cancel();
		}
	}
	//? }

	@Inject(method = "updatingUsingItem()V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressTickActiveItem(CallbackInfo ci) {
		if (ReplayManager.isActive() && (Object) this == Minecraft.getInstance().player) {
			ci.cancel();
		}
	}
}
