package net.minex.moment.client.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleEffect;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Freezes particles on replay pause and suppresses particle & emitter spawns (including totem emitters) during seeks. */
@Mixin(ParticleManager.class)
public class ParticleManagerReplayMixin {
	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezeParticlesOnPause(CallbackInfo ci) {
		if (ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(method = "addParticle(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipParticleObjDuringSeek(Particle particle, CallbackInfo ci) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "addParticle(Lnet/minecraft/particle/ParticleEffect;DDDDDD)Lnet/minecraft/client/particle/Particle;",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$skipParticleDuringSeek(
			ParticleEffect parameters, double x, double y, double z,
			double velocityX, double velocityY, double velocityZ,
			CallbackInfoReturnable<Particle> cir) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			cir.setReturnValue(null);
		}
	}

	@Inject(
			method = "addEmitter(Lnet/minecraft/entity/Entity;Lnet/minecraft/particle/ParticleEffect;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$skipEmitterDuringSeek(Entity entity, ParticleEffect parameters, CallbackInfo ci) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "addEmitter(Lnet/minecraft/entity/Entity;Lnet/minecraft/particle/ParticleEffect;I)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$skipTimedEmitterDuringSeek(Entity entity, ParticleEffect parameters, int maxAge, CallbackInfo ci) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}
}
