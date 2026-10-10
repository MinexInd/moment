package net.minex.moment.client.mixin;

import net.minecraft.entity.LimbAnimator;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents vanilla's getAnimationProgress(tickProgress) back-projection from subtracting
 * speed * (1 - tickProgress) 20 times/sec on recorded limb progress during replay.
 */
@Mixin(LimbAnimator.class)
public class LimbAnimatorMixin {
	@Shadow
	private float animationProgress;

	@Inject(method = "getAnimationProgress(F)F", at = @At("HEAD"), cancellable = true)
	private void moment$exactReplayProgress(float tickProgress, CallbackInfoReturnable<Float> cir) {
		if (ReplayPlayerController.isReplayPlayerLimbAnimator((LimbAnimator) (Object) this)) {
			cir.setReturnValue(this.animationProgress);
		}
	}
}
