package net.minex.moment.client.mixin;

import net.minecraft.client.world.ClientWorld;
import net.minex.moment.client.replay.EnvironmentOverride;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Overrides sky time-of-day during replay playback when set in RenderProfile. */
@Mixin(ClientWorld.Properties.class)
public class ClientWorldPropertiesMixin {
	@Inject(method = "getTimeOfDay()J", at = @At("RETURN"), cancellable = true)
	private void moment$overrideTimeOfDay(CallbackInfoReturnable<Long> cir) {
		if (ReplayManager.isActive()) {
			Long override = EnvironmentOverride.timeOfDay();
			if (override != null) {
				cir.setReturnValue(override);
			}
		}
	}
}
