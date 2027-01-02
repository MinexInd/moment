package net.minex.moment.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minex.moment.client.replay.EnvironmentOverride;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Overrides rain/thunder gradients during replay playback when set in RenderProfile. */
@Mixin(Level.class)
public class WorldWeatherMixin {
	@Inject(method = "getRainLevel(F)F", at = @At("HEAD"), cancellable = true)
	private void moment$overrideRain(float delta, CallbackInfoReturnable<Float> cir) {
		if (((Object) this) instanceof ClientLevel && ReplayManager.isActive() && EnvironmentOverride.hasRainOverride()) {
			cir.setReturnValue(EnvironmentOverride.rainGradient());
		}
	}

	@Inject(method = "getThunderLevel(F)F", at = @At("HEAD"), cancellable = true)
	private void moment$overrideThunder(float delta, CallbackInfoReturnable<Float> cir) {
		if (((Object) this) instanceof ClientLevel && ReplayManager.isActive() && EnvironmentOverride.hasRainOverride()) {
			cir.setReturnValue(EnvironmentOverride.thunderGradient());
		}
	}

	//? if >=26.1 {
	/*@Inject(method = {"getOverworldClockTime()J", "getDefaultClockTime()J"}, at = @At("RETURN"), cancellable = true)
	private void moment$overrideTimeOfDay(CallbackInfoReturnable<Long> cir) {
		if (((Object) this) instanceof ClientLevel && ReplayManager.isActive()) {
			Long override = EnvironmentOverride.timeOfDay();
			if (override != null) {
				cir.setReturnValue(override);
			}
		}
	}*/
	//? }
}
