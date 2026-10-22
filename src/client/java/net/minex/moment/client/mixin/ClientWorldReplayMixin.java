package net.minex.moment.client.mixin;

import net.minecraft.client.world.ClientWorld;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** Freezes all world time, mobs, and entities when replay playback is paused in the editor. */
@Mixin(ClientWorld.class)
public class ClientWorldReplayMixin {
	@Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"), cancellable = true)
	private void moment$freezeWorldTick(BooleanSupplier shouldKeepTicking, CallbackInfo ci) {
		if (ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(method = "tickEntities()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezeEntitiesTick(CallbackInfo ci) {
		if (ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}
}
