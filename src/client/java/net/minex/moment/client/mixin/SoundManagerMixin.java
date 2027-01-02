package net.minex.moment.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayerController;
import net.minex.moment.client.replay.ReplayProject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts all SoundManager play entrypoints (play, delayed play, playNextTick) to route
 * export audio cleanly, mute sounds during replay seek/loading/pause/warmup, deduplicate and
 * throttle replay sound storms, and record strictly client-local sounds during live capture.
 */
@Mixin(SoundManager.class)
public class SoundManagerMixin {
	@Unique
	private static boolean moment$shouldSuppressReplaySound(Minecraft client, SoundInstance sound, boolean checkDedup) {
		if (ReplayManager.isSeeking()) {
			return true;
		}
		if (!ReplayManager.isActive()) {
			return false;
		}
		boolean isModUiSound = sound.getSource() == SoundSource.UI
				&& client != null
				&& VersionCompat.screen(client) != null
				&& !ReplayGuiController.isReplayedScreen(VersionCompat.screen(client));
		if (isModUiSound) {
			return false;
		}
		ReplayProject proj = ReplayManager.activeProject();
		boolean muted = proj != null && proj.gameAudioVolume() <= 0.01f;
		if (ReplayManager.isWorldFrozen() || ReplayExporter.isWarmingUp() || muted) {
			return true;
		}
		return checkDedup && !ReplayExporter.isExporting() && !ReplayPlayerController.shouldAllowReplaySound(sound);
	}

	@Inject(
			method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$onPlay(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (sound == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (ReplayExporter.onSoundPlayed(client, sound)) {
			cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
			return;
		}
		if (moment$shouldSuppressReplaySound(client, sound, true)) {
			cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
		}
	}

	@Inject(
			method = "playDelayed(Lnet/minecraft/client/resources/sounds/SoundInstance;I)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$onPlayDelayed(SoundInstance sound, int delay, CallbackInfo ci) {
		if (sound == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (ReplayExporter.onSoundPlayed(client, sound, delay)) {
			ci.cancel();
			return;
		}
		if (moment$shouldSuppressReplaySound(client, sound, true)) {
			ci.cancel();
		}
	}

	@Inject(
			method = "queueTickingSound(Lnet/minecraft/client/resources/sounds/TickableSoundInstance;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$onPlayNextTick(TickableSoundInstance sound, CallbackInfo ci) {
		if (sound == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (ReplayExporter.isExporting() || moment$shouldSuppressReplaySound(client, sound, false)) {
			ci.cancel();
		}
	}

	@Inject(
			method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			at = @At("RETURN")
	)
	private void moment$afterPlay(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (sound == null || ReplayManager.isActive() || ReplayManager.isSeeking() || ReplayExporter.isExporting()) {
			return;
		}
		if (cir.getReturnValue() == SoundEngine.PlayResult.NOT_STARTED) {
			return;
		}
		if (ReplayPlayerController.isInS2CSoundPacket()) {
			return;
		}
		if (ClientboundCapture.active() != null) {
			ReplayPlayerController.recordLocalSound(sound);
		}
	}
}
