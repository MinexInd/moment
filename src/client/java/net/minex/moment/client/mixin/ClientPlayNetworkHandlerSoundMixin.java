package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.EntityStatuses;
import net.minecraft.network.packet.s2c.play.CloseScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.CooldownUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.DamageTiltS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.ItemPickupAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenMountScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundFromEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.ProfilelessChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.replay.ReplayEditorScreen;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1) Tracks ALL S2C packet handlers that emit client sounds during live capture so
 *    SoundManagerMixin never re-records server-driven sounds as client-local EVT_SOUND duplicates.
 * 2) Short-circuits purely transient audiovisual S2C packets (sounds, particles, world events,
 *    explosions, totem pops, damage flashes, titles/actionbars, chat) while seeking/loading a clip
 *    so pre-roll catchup is fast, silent, and free of spurious overlays or particles.
 */
@Mixin(ClientPlayNetworkHandler.class)
public class ClientPlayNetworkHandlerSoundMixin {
	@Unique
	private static void moment$enterS2CSoundIfCapturing() {
		if (!ReplayManager.isActive() && ClientboundCapture.active() != null) {
			MinecraftClient client = MinecraftClient.getInstance();
			if (client != null && client.isOnThread()) {
				ReplayPlayerController.beginS2CSoundPacket();
			}
		}
	}

	@Unique
	private static void moment$exitS2CSound() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client != null && client.isOnThread() && ReplayPlayerController.isInS2CSoundPacket()) {
			ReplayPlayerController.endS2CSoundPacket();
		}
	}

	@Unique
	private static boolean moment$isTransientEntityStatus(byte status) {
		return switch (status) {
			case EntityStatuses.KINETIC_ATTACK,
					EntityStatuses.PLAY_ATTACK_SOUND,
					EntityStatuses.ADD_NEGATIVE_PLAYER_REACTION_PARTICLES,
					EntityStatuses.ADD_POSITIVE_PLAYER_REACTION_PARTICLES,
					EntityStatuses.ADD_VILLAGER_HEART_PARTICLES,
					EntityStatuses.ADD_VILLAGER_ANGRY_PARTICLES,
					EntityStatuses.ADD_VILLAGER_HAPPY_PARTICLES,
					EntityStatuses.ADD_WITCH_PARTICLES,
					EntityStatuses.PLAY_CURE_ZOMBIE_VILLAGER_SOUND,
					EntityStatuses.EXPLODE_FIREWORK_CLIENT,
					EntityStatuses.ADD_BREEDING_PARTICLES,
					EntityStatuses.PLAY_SPAWN_EFFECTS,
					EntityStatuses.PLAY_GUARDIAN_ATTACK_SOUND,
					EntityStatuses.HIT_ARMOR_STAND,
					EntityStatuses.USE_TOTEM_OF_UNDYING,
					EntityStatuses.ADD_DOLPHIN_HAPPY_VILLAGER_PARTICLES,
					EntityStatuses.ADD_SPLASH_PARTICLES,
					EntityStatuses.CREATE_EATING_PARTICLES,
					EntityStatuses.ADD_PORTAL_PARTICLES,
					EntityStatuses.BREAK_MAINHAND,
					EntityStatuses.BREAK_OFFHAND,
					EntityStatuses.BREAK_HEAD,
					EntityStatuses.BREAK_CHEST,
					EntityStatuses.BREAK_LEGS,
					EntityStatuses.BREAK_FEET,
					EntityStatuses.DRIP_HONEY,
					EntityStatuses.DRIP_RICH_HONEY,
					EntityStatuses.ADD_DEATH_PARTICLES,
					EntityStatuses.SONIC_BOOM,
					EntityStatuses.START_DIGGING,
					EntityStatuses.BREAK_BODY,
					EntityStatuses.ADD_BUBBLE_PARTICLES,
					EntityStatuses.BREAK_SADDLE,
					EntityStatuses.RAVAGER_ROAR -> true;
			default -> false;
		};
	}

	@Unique
	private static boolean moment$isTransientGameState(GameStateChangeS2CPacket.Reason reason) {
		return reason == GameStateChangeS2CPacket.ELDER_GUARDIAN_EFFECT
				|| reason == GameStateChangeS2CPacket.PUFFERFISH_STING
				|| reason == GameStateChangeS2CPacket.PROJECTILE_HIT_PLAYER
				|| reason == GameStateChangeS2CPacket.NO_RESPAWN_BLOCK
				|| reason == GameStateChangeS2CPacket.DEMO_MESSAGE_SHOWN
				|| reason == GameStateChangeS2CPacket.GAME_WON;
	}

	@Inject(method = "onPlaySound(Lnet/minecraft/network/packet/s2c/play/PlaySoundS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterPlaySound(PlaySoundS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onPlaySound(Lnet/minecraft/network/packet/s2c/play/PlaySoundS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitPlaySound(PlaySoundS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onPlaySoundFromEntity(Lnet/minecraft/network/packet/s2c/play/PlaySoundFromEntityS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterPlaySoundFromEntity(PlaySoundFromEntityS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onPlaySoundFromEntity(Lnet/minecraft/network/packet/s2c/play/PlaySoundFromEntityS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitPlaySoundFromEntity(PlaySoundFromEntityS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onEntityStatus(Lnet/minecraft/network/packet/s2c/play/EntityStatusS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterEntityStatus(EntityStatusS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking() && moment$isTransientEntityStatus(packet.getStatus())) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onEntityStatus(Lnet/minecraft/network/packet/s2c/play/EntityStatusS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitEntityStatus(EntityStatusS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onEntityDamage(Lnet/minecraft/network/packet/s2c/play/EntityDamageS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterEntityDamage(EntityDamageS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onEntityDamage(Lnet/minecraft/network/packet/s2c/play/EntityDamageS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitEntityDamage(EntityDamageS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onDamageTilt(Lnet/minecraft/network/packet/s2c/play/DamageTiltS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipDamageTiltDuringSeek(DamageTiltS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onExplosion(Lnet/minecraft/network/packet/s2c/play/ExplosionS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterExplosion(ExplosionS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onExplosion(Lnet/minecraft/network/packet/s2c/play/ExplosionS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitExplosion(ExplosionS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onWorldEvent(Lnet/minecraft/network/packet/s2c/play/WorldEventS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterWorldEvent(WorldEventS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onWorldEvent(Lnet/minecraft/network/packet/s2c/play/WorldEventS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitWorldEvent(WorldEventS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	// Keep chunk/weather/gamemode updates during seek; skip transient notifications like elder guardian.
	@Inject(method = "onGameStateChange(Lnet/minecraft/network/packet/s2c/play/GameStateChangeS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$enterGameStateChange(GameStateChangeS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking() && moment$isTransientGameState(packet.getReason())) {
			ci.cancel();
			return;
		}
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onGameStateChange(Lnet/minecraft/network/packet/s2c/play/GameStateChangeS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitGameStateChange(GameStateChangeS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onItemPickupAnimation(Lnet/minecraft/network/packet/s2c/play/ItemPickupAnimationS2CPacket;)V", at = @At("HEAD"))
	private void moment$enterItemPickup(ItemPickupAnimationS2CPacket packet, CallbackInfo ci) {
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onItemPickupAnimation(Lnet/minecraft/network/packet/s2c/play/ItemPickupAnimationS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitItemPickup(ItemPickupAnimationS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onEntitySpawn(Lnet/minecraft/network/packet/s2c/play/EntitySpawnS2CPacket;)V", at = @At("HEAD"))
	private void moment$enterEntitySpawn(EntitySpawnS2CPacket packet, CallbackInfo ci) {
		moment$enterS2CSoundIfCapturing();
	}

	@Inject(method = "onEntitySpawn(Lnet/minecraft/network/packet/s2c/play/EntitySpawnS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitEntitySpawn(EntitySpawnS2CPacket packet, CallbackInfo ci) {
		moment$exitS2CSound();
	}

	@Inject(method = "onParticle(Lnet/minecraft/network/packet/s2c/play/ParticleS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipParticleDuringSeek(ParticleS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onEntityAnimation(Lnet/minecraft/network/packet/s2c/play/EntityAnimationS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipEntityAnimationDuringSeek(EntityAnimationS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking() && packet.getAnimationId() != EntityAnimationS2CPacket.WAKE_UP) {
			ci.cancel();
			return;
		}
		if (ReplayManager.isActive()
				&& (packet.getAnimationId() == EntityAnimationS2CPacket.SWING_MAIN_HAND
						|| packet.getAnimationId() == EntityAnimationS2CPacket.SWING_OFF_HAND)) {
			MinecraftClient client = MinecraftClient.getInstance();
			if (client != null && client.player != null && packet.getEntityId() == client.player.getId()) {
				ci.cancel();
			}
		}
	}

	// Keep ScreenHandler synced without disrupting Studio or Free Cam overlays.
	@Unique
	private static boolean moment$shouldSuppressContainerScreenSwap() {
		if (!ReplayManager.isActive()) {
			return false;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || !client.isOnThread()) {
			return false;
		}
		return ReplayManager.isSeeking()
				|| client.currentScreen instanceof ReplayEditorScreen
				|| !ReplayGuiController.shouldShowHudAndGuis(client);
	}

	@Inject(method = "onOpenScreen(Lnet/minecraft/network/packet/s2c/play/OpenScreenS2CPacket;)V", at = @At("HEAD"))
	private void moment$enterOpenScreen(OpenScreenS2CPacket packet, CallbackInfo ci) {
		if (moment$shouldSuppressContainerScreenSwap()) {
			ReplayGuiController.beginSuppressingScreenSwap();
		}
	}

	@Inject(method = "onOpenScreen(Lnet/minecraft/network/packet/s2c/play/OpenScreenS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitOpenScreen(OpenScreenS2CPacket packet, CallbackInfo ci) {
		if (ReplayGuiController.isSuppressingScreenSwap()) {
			ReplayGuiController.endSuppressingScreenSwap();
		}
	}

	@Inject(method = "onOpenMountScreen(Lnet/minecraft/network/packet/s2c/play/OpenMountScreenS2CPacket;)V", at = @At("HEAD"))
	private void moment$enterOpenMountScreen(OpenMountScreenS2CPacket packet, CallbackInfo ci) {
		if (moment$shouldSuppressContainerScreenSwap()) {
			ReplayGuiController.beginSuppressingScreenSwap();
		}
	}

	@Inject(method = "onOpenMountScreen(Lnet/minecraft/network/packet/s2c/play/OpenMountScreenS2CPacket;)V", at = @At("RETURN"))
	private void moment$exitOpenMountScreen(OpenMountScreenS2CPacket packet, CallbackInfo ci) {
		if (ReplayGuiController.isSuppressingScreenSwap()) {
			ReplayGuiController.endSuppressingScreenSwap();
		}
	}

	@Inject(method = "onCloseScreen(Lnet/minecraft/network/packet/s2c/play/CloseScreenS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$guardCloseScreenInReplay(CloseScreenS2CPacket packet, CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || !client.isOnThread()) {
			return;
		}
		if (ReplayManager.isSeeking()
				|| client.currentScreen instanceof ReplayEditorScreen
				|| !ReplayGuiController.isReplayedScreen(client.currentScreen)) {
			if (client.player != null) {
				client.player.currentScreenHandler = client.player.playerScreenHandler;
			}
			ReplayGuiController.clearCapturedContainerScreen();
			ci.cancel();
		}
	}

	@Inject(method = "onGameMessage(Lnet/minecraft/network/packet/s2c/play/GameMessageS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipGameMessageDuringSeek(GameMessageS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onProfilelessChatMessage(Lnet/minecraft/network/packet/s2c/play/ProfilelessChatMessageS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipProfilelessChatDuringSeek(ProfilelessChatMessageS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onOverlayMessage(Lnet/minecraft/network/packet/s2c/play/OverlayMessageS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipOverlayMessageDuringSeek(OverlayMessageS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onTitle(Lnet/minecraft/network/packet/s2c/play/TitleS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipTitleDuringSeek(TitleS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onSubtitle(Lnet/minecraft/network/packet/s2c/play/SubtitleS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipSubtitleDuringSeek(SubtitleS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onTitleFade(Lnet/minecraft/network/packet/s2c/play/TitleFadeS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipTitleFadeDuringSeek(TitleFadeS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "onCooldownUpdate(Lnet/minecraft/network/packet/s2c/play/CooldownUpdateS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipStaleCooldownDuringSeek(CooldownUpdateS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}
}
