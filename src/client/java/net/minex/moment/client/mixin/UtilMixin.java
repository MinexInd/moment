package net.minex.moment.client.mixin;

//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import net.minex.moment.client.export.ReplayExporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Util.class)
public class UtilMixin {
	// Locks wall-clock render animations (glint UV scroll, world border, bossbar/marquee fades) to exported video time.
	@Inject(method = "getMillis()J", at = @At("HEAD"), cancellable = true)
	private static void moment$deterministicVisualTimeMs(CallbackInfoReturnable<Long> cir) {
		if (ReplayExporter.shouldUseDeterministicVisualTime()) {
			cir.setReturnValue(ReplayExporter.deterministicVisualTimeMs());
		}
	}

	// Locks nanosecond render timers (e.g. Iris SystemTimeUniforms.TIMER for waving grass/water) to exported video time.
	@Inject(method = "getNanos()J", at = @At("HEAD"), cancellable = true)
	private static void moment$deterministicVisualTimeNano(CallbackInfoReturnable<Long> cir) {
		if (ReplayExporter.shouldUseDeterministicVisualTime()) {
			cir.setReturnValue(ReplayExporter.deterministicVisualTimeNanos());
		}
	}
}
