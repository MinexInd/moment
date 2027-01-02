package net.minex.moment.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
//? if <26.1 {
import net.minex.moment.client.replay.EnvironmentOverride;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? }
import org.spongepowered.asm.mixin.Mixin;

/** Overrides sky time-of-day during replay playback when set in RenderProfile. */
@Mixin(ClientLevel.ClientLevelData.class)
public class ClientWorldPropertiesMixin {
	//? if <26.1 {
	@Inject(method = "getDayTime()J", at = @At("RETURN"), cancellable = true)
	private void moment$overrideTimeOfDay(CallbackInfoReturnable<Long> cir) {
		if (ReplayManager.isActive()) {
			Long override = EnvironmentOverride.timeOfDay();
			if (override != null) {
				cir.setReturnValue(override);
			}
		}
	}
	//? }
}
