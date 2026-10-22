package net.minex.moment.client.mixin;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.World;
import net.minex.moment.client.replay.EnvironmentOverride;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Overrides rain/thunder gradients during replay playback when set in RenderProfile. */
@Mixin(World.class)
public class WorldWeatherMixin {
	@Inject(method = "getRainGradient(F)F", at = @At("HEAD"), cancellable = true)
	private void moment$overrideRain(float delta, CallbackInfoReturnable<Float> cir) {
		if (((Object) this) instanceof ClientWorld && ReplayManager.isActive() && EnvironmentOverride.hasRainOverride()) {
			cir.setReturnValue(EnvironmentOverride.rainGradient());
		}
	}

	@Inject(method = "getThunderGradient(F)F", at = @At("HEAD"), cancellable = true)
	private void moment$overrideThunder(float delta, CallbackInfoReturnable<Float> cir) {
		if (((Object) this) instanceof ClientWorld && ReplayManager.isActive() && EnvironmentOverride.hasRainOverride()) {
			cir.setReturnValue(EnvironmentOverride.thunderGradient());
		}
	}
}
