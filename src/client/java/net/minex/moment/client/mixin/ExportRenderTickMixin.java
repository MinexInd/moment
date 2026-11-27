package net.minex.moment.client.mixin;

import net.minecraft.client.render.RenderTickCounter;
import net.minex.moment.client.export.ReplayExporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Locks render tick delta to the exporter's deterministic replay clock during offline renders. */
@Mixin(RenderTickCounter.Dynamic.class)
public class ExportRenderTickMixin {
	@Shadow
	private float dynamicDeltaTicks;
	@Shadow
	private float tickProgress;
	@Shadow
	private float fixedDeltaTicks;
	@Shadow
	private long lastTimeMillis;
	@Shadow
	private long timeMillis;

	@Inject(method = "beginRenderTick(JZ)I", at = @At("HEAD"), cancellable = true)
	private void moment$deterministicTickDelta(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
		if (!ReplayExporter.isSteppingFrame()) {
			return;
		}
		float tickDelta = ReplayExporter.currentTickDelta();
		float dynamicDelta = ReplayExporter.currentDynamicDelta();
		this.tickProgress = tickDelta;
		this.dynamicDeltaTicks = dynamicDelta;
		this.fixedDeltaTicks = dynamicDelta;
		this.lastTimeMillis = timeMillis;
		this.timeMillis = timeMillis;
		cir.setReturnValue(0);
	}

	@Inject(method = "beginRenderTick(JZ)I", at = @At("RETURN"))
	private void moment$afterRenderTick(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
		ReplayExporter.onPostRenderTick(cir.getReturnValueI());
	}
}
