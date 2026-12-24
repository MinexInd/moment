package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.client.sound.SoundSystem;
import net.minecraft.client.sound.TickableSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minex.moment.capture.ClientboundCapture;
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
	private static boolean moment$shouldSuppressReplaySound(MinecraftClient client, SoundInstance sound, boolean checkDedup) {
		if (ReplayManager.isSeeking()) {
			return true;
		}
		if (!ReplayManager.isActive()) {
			return false;
		}
		boolean isModUiSound = sound.getCategory() == SoundCategory.UI
				&& client != null
				&& client.currentScreen != null
				&& !ReplayGuiController.isReplayedScreen(client.currentScreen);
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
			method = "play(Lnet/minecraft/client/sound/SoundInstance;)Lnet/minecraft/client/sound/SoundSystem$PlayResult;",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$onPlay(SoundInstance sound, CallbackInfoReturnable<SoundSystem.PlayResult> cir) {
		if (sound == null) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (ReplayExporter.onSoundPlayed(client, sound)) {
			cir.setReturnValue(SoundSystem.PlayResult.NOT_STARTED);
			return;
		}
		if (moment$shouldSuppressReplaySound(client, sound, true)) {
			cir.setReturnValue(SoundSystem.PlayResult.NOT_STARTED);
		}
	}

	@Inject(
			method = "play(Lnet/minecraft/client/sound/SoundInstance;I)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$onPlayDelayed(SoundInstance sound, int delay, CallbackInfo ci) {
		if (sound == null) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (ReplayExporter.onSoundPlayed(client, sound, delay)) {
			ci.cancel();
			return;
		}
		if (moment$shouldSuppressReplaySound(client, sound, true)) {
			ci.cancel();
		}
	}

	@Inject(
			method = "playNextTick(Lnet/minecraft/client/sound/TickableSoundInstance;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$onPlayNextTick(TickableSoundInstance sound, CallbackInfo ci) {
		if (sound == null) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (ReplayExporter.isExporting() || moment$shouldSuppressReplaySound(client, sound, false)) {
			ci.cancel();
		}
	}

	@Inject(
			method = "play(Lnet/minecraft/client/sound/SoundInstance;)Lnet/minecraft/client/sound/SoundSystem$PlayResult;",
			at = @At("RETURN")
	)
	private void moment$afterPlay(SoundInstance sound, CallbackInfoReturnable<SoundSystem.PlayResult> cir) {
		if (sound == null || ReplayManager.isActive() || ReplayManager.isSeeking() || ReplayExporter.isExporting()) {
			return;
		}
		if (cir.getReturnValue() == SoundSystem.PlayResult.NOT_STARTED) {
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
