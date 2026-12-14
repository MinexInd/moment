package net.minex.moment.client.mixin;

import net.minecraft.client.render.RenderTickCounter;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderTickCounter.Dynamic.class)
public class ExportRenderTickMixin {
	@Shadow
	private float dynamicDeltaTicks;
	@Shadow
	private float tickProgress;
	@Shadow
	private float fixedDeltaTicks;
	@Shadow
	private float tickProgressBeforePause;
	@Shadow
	private long lastTimeMillis;
	@Shadow
	private long timeMillis;
	@Shadow
	private boolean paused;
	@Shadow
	private boolean tickFrozen;

	@Unique
	private boolean moment$frozenActive;
	@Unique
	private float moment$frozenTickProgress = 1.0f;
	@Unique
	private int moment$lastSeekGen;

	@Unique
	private void moment$syncPauseFreezeState() {
		int seekGen = ReplayManager.pauseSeekGeneration();
		if (ReplayManager.isWorldFrozen()) {
			if (!this.moment$frozenActive) {
				// Snap to 1.0 after a seek/initial paused load; otherwise hold the exact sub-tick pause fraction.
				this.moment$frozenTickProgress = (seekGen != this.moment$lastSeekGen) ? 1.0f : this.tickProgress;
				this.moment$frozenActive = true;
				this.moment$lastSeekGen = seekGen;
			} else if (seekGen != this.moment$lastSeekGen) {
				this.moment$frozenTickProgress = 1.0f;
				this.moment$lastSeekGen = seekGen;
			}
		} else {
			if (this.moment$frozenActive) {
				this.tickProgress = this.moment$frozenTickProgress;
				this.moment$frozenActive = false;
			}
			this.moment$lastSeekGen = seekGen;
		}
	}

	@Inject(method = "beginRenderTick(JZ)I", at = @At("HEAD"), cancellable = true)
	private void moment$deterministicTickDelta(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
		if (!ReplayExporter.isSteppingFrame()) {
			moment$syncPauseFreezeState();
			return;
		}
		this.moment$frozenActive = false;
		float tickDelta = ReplayExporter.currentTickDelta();
		float dynamicDelta = ReplayExporter.currentDynamicDelta();
		this.tickProgress = tickDelta;
		this.tickProgressBeforePause = tickDelta;
		this.dynamicDeltaTicks = dynamicDelta;
		this.fixedDeltaTicks = dynamicDelta;
		this.lastTimeMillis = timeMillis;
		this.timeMillis = timeMillis;
		this.paused = false;
		this.tickFrozen = false;
		cir.setReturnValue(0);
	}

	@Inject(method = "getTickProgress(Z)F", at = @At("HEAD"), cancellable = true)
	private void moment$freezeTickProgressWhenPaused(boolean ignoreFreeze, CallbackInfoReturnable<Float> cir) {
		if (!ReplayExporter.isSteppingFrame() && ReplayManager.isWorldFrozen()) {
			moment$syncPauseFreezeState();
			cir.setReturnValue(this.moment$frozenTickProgress);
		}
	}

	@Inject(method = "beginRenderTick(JZ)I", at = @At("RETURN"))
	private void moment$afterRenderTick(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
		ReplayExporter.onPostRenderTick(cir.getReturnValueI());
	}
}
