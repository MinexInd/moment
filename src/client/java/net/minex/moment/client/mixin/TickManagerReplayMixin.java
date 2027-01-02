package net.minex.moment.client.mixin;

import net.minecraft.world.TickRateManager;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TickRateManager.class)
public class TickManagerReplayMixin {
	// Freezes animated textures, block entities, weather ticks, and ambient block particles on replay pause.
	@Inject(method = "runsNormally()Z", at = @At("HEAD"), cancellable = true)
	private void moment$freezeTickManagerOnPause(CallbackInfoReturnable<Boolean> cir) {
		if (ReplayManager.isWorldFrozen()) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "isFrozen()Z", at = @At("HEAD"), cancellable = true)
	private void moment$reportFrozenOnPause(CallbackInfoReturnable<Boolean> cir) {
		if (ReplayManager.isWorldFrozen()) {
			cir.setReturnValue(true);
		}
	}
}
