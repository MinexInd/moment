package net.minex.moment.client.mixin;

import net.minecraft.client.DeltaTracker;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DeltaTracker.Timer.class)
public class ExportRenderTickMixin {
	@Shadow
	private float deltaTicks;
	@Shadow
	private float deltaTickResidual;
	@Shadow
	private float realtimeDeltaTicks;
	@Shadow
	private float pausedDeltaTickResidual;
	@Shadow
	private long lastMs;
	@Shadow
	private long lastUiMs;
	@Shadow
	private boolean paused;
	@Shadow
	private boolean frozen;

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
				this.moment$frozenTickProgress = (seekGen != this.moment$lastSeekGen) ? 1.0f : this.deltaTickResidual;
				this.moment$frozenActive = true;
				this.moment$lastSeekGen = seekGen;
			} else if (seekGen != this.moment$lastSeekGen) {
				this.moment$frozenTickProgress = 1.0f;
				this.moment$lastSeekGen = seekGen;
			}
		} else {
			if (this.moment$frozenActive) {
				this.deltaTickResidual = this.moment$frozenTickProgress;
				this.moment$frozenActive = false;
			}
			this.moment$lastSeekGen = seekGen;
		}
	}

	//? if >=26.1 {
	/*@Inject(method = "advanceGameTime(J)I", at = @At("HEAD"), cancellable = true)
	private void moment$deterministicTickDelta(long timeMillis, CallbackInfoReturnable<Integer> cir) {
		if (!ReplayExporter.isSteppingFrame()) {
			moment$syncPauseFreezeState();
			return;
		}
		this.moment$frozenActive = false;
		float tickDelta = ReplayExporter.currentTickDelta();
		float dynamicDelta = ReplayExporter.currentDynamicDelta();
		this.deltaTickResidual = tickDelta;
		this.pausedDeltaTickResidual = tickDelta;
		this.deltaTicks = dynamicDelta;
		this.realtimeDeltaTicks = dynamicDelta;
		this.lastMs = timeMillis;
		this.lastUiMs = timeMillis;
		this.paused = false;
		this.frozen = false;
		cir.setReturnValue(0);
	}

	@Inject(method = "advanceRealTime(J)V", at = @At("HEAD"), cancellable = true)
	private void moment$deterministicRealTime(long timeMillis, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (!ReplayExporter.isSteppingFrame()) {
			return;
		}
		this.realtimeDeltaTicks = ReplayExporter.currentDynamicDelta();
		this.lastUiMs = timeMillis;
		ci.cancel();
	}

	@Inject(method = "getGameTimeDeltaPartialTick(Z)F", at = @At("HEAD"), cancellable = true)
	private void moment$freezeTickProgressWhenPaused(boolean ignoreFreeze, CallbackInfoReturnable<Float> cir) {
		if (!ReplayExporter.isSteppingFrame() && ReplayManager.isWorldFrozen()) {
			moment$syncPauseFreezeState();
			cir.setReturnValue(this.moment$frozenTickProgress);
		}
	}

	@Inject(method = "advanceGameTime(J)I", at = @At("RETURN"))
	private void moment$afterRenderTick(long timeMillis, CallbackInfoReturnable<Integer> cir) {
		ReplayExporter.onPostRenderTick(cir.getReturnValueI());
	}*/
	//? } else {
	@Inject(method = "advanceTime(JZ)I", at = @At("HEAD"), cancellable = true)
	private void moment$deterministicTickDelta(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
		if (!ReplayExporter.isSteppingFrame()) {
			moment$syncPauseFreezeState();
			return;
		}
		this.moment$frozenActive = false;
		float tickDelta = ReplayExporter.currentTickDelta();
		float dynamicDelta = ReplayExporter.currentDynamicDelta();
		this.deltaTickResidual = tickDelta;
		this.pausedDeltaTickResidual = tickDelta;
		this.deltaTicks = dynamicDelta;
		this.realtimeDeltaTicks = dynamicDelta;
		this.lastMs = timeMillis;
		this.lastUiMs = timeMillis;
		this.paused = false;
		this.frozen = false;
		cir.setReturnValue(0);
	}

	@Inject(method = "getGameTimeDeltaPartialTick(Z)F", at = @At("HEAD"), cancellable = true)
	private void moment$freezeTickProgressWhenPaused(boolean ignoreFreeze, CallbackInfoReturnable<Float> cir) {
		if (!ReplayExporter.isSteppingFrame() && ReplayManager.isWorldFrozen()) {
			moment$syncPauseFreezeState();
			cir.setReturnValue(this.moment$frozenTickProgress);
		}
	}

	@Inject(method = "advanceTime(JZ)I", at = @At("RETURN"))
	private void moment$afterRenderTick(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
		ReplayExporter.onPostRenderTick(cir.getReturnValueI());
	}
	//? }
}
