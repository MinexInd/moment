package net.minex.moment.client.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Freezes particles on replay pause and suppresses particle & emitter spawns (including totem emitters) during seeks. */
@Mixin(ParticleEngine.class)
public class ParticleManagerReplayMixin {
	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezeParticlesOnPause(CallbackInfo ci) {
		if (ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipParticleObjDuringSeek(Particle particle, CallbackInfo ci) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$skipParticleDuringSeek(
			ParticleOptions parameters, double x, double y, double z,
			double velocityX, double velocityY, double velocityZ,
			CallbackInfoReturnable<Particle> cir) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			cir.setReturnValue(null);
		}
	}

	@Inject(
			method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$skipEmitterDuringSeek(Entity entity, ParticleOptions parameters, CallbackInfo ci) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$skipTimedEmitterDuringSeek(Entity entity, ParticleOptions parameters, int maxAge, CallbackInfo ci) {
		if (ReplayManager.isSeeking() || ReplayManager.isWorldFrozen()) {
			ci.cancel();
		}
	}
}
