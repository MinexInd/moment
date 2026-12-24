package net.minex.moment.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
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
 * Tracks S2C handlers that trigger client sounds during live capture so server-driven sounds
 * are not duplicated as client-local events, and skips transient audiovisual packets while seeking.
 */
@Mixin(ClientPlayNetworkHandler.class)
public class ClientPlayNetworkHandlerSoundMixin {
	@Unique
	private static boolean moment$enterS2CSoundIfCapturing() {
		if (!ReplayManager.isActive() && ClientboundCapture.active() != null) {
			MinecraftClient client = MinecraftClient.getInstance();
			if (client != null && client.isOnThread()) {
				ReplayPlayerController.beginS2CSoundPacket();
				return true;
			}
		}
		return false;
	}

	@Unique
	private static void moment$runWithSoundScope(Runnable action) {
		boolean entered = moment$enterS2CSoundIfCapturing();
		try {
			action.run();
		} finally {
			if (entered) {
				ReplayPlayerController.endS2CSoundPacket();
			}
		}
	}

	@Unique
	private static void moment$runWithScreenSwapScope(Runnable action) {
		boolean suppress = moment$shouldSuppressContainerScreenSwap();
		if (suppress) {
			ReplayGuiController.beginSuppressingScreenSwap();
		}
		try {
			action.run();
		} finally {
			if (suppress) {
				ReplayGuiController.endSuppressingScreenSwap();
			}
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

	@WrapMethod(method = "onPlaySound(Lnet/minecraft/network/packet/s2c/play/PlaySoundS2CPacket;)V")
	private void moment$wrapPlaySound(PlaySoundS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onPlaySoundFromEntity(Lnet/minecraft/network/packet/s2c/play/PlaySoundFromEntityS2CPacket;)V")
	private void moment$wrapPlaySoundFromEntity(PlaySoundFromEntityS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onEntityStatus(Lnet/minecraft/network/packet/s2c/play/EntityStatusS2CPacket;)V")
	private void moment$wrapEntityStatus(EntityStatusS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking() && moment$isTransientEntityStatus(packet.getStatus())) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onEntityDamage(Lnet/minecraft/network/packet/s2c/play/EntityDamageS2CPacket;)V")
	private void moment$wrapEntityDamage(EntityDamageS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@Inject(method = "onDamageTilt(Lnet/minecraft/network/packet/s2c/play/DamageTiltS2CPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipDamageTiltDuringSeek(DamageTiltS2CPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@WrapMethod(method = "onExplosion(Lnet/minecraft/network/packet/s2c/play/ExplosionS2CPacket;)V")
	private void moment$wrapExplosion(ExplosionS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onWorldEvent(Lnet/minecraft/network/packet/s2c/play/WorldEventS2CPacket;)V")
	private void moment$wrapWorldEvent(WorldEventS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onGameStateChange(Lnet/minecraft/network/packet/s2c/play/GameStateChangeS2CPacket;)V")
	private void moment$wrapGameStateChange(GameStateChangeS2CPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking() && moment$isTransientGameState(packet.getReason())) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onItemPickupAnimation(Lnet/minecraft/network/packet/s2c/play/ItemPickupAnimationS2CPacket;)V")
	private void moment$wrapItemPickup(ItemPickupAnimationS2CPacket packet, Operation<Void> original) {
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onEntitySpawn(Lnet/minecraft/network/packet/s2c/play/EntitySpawnS2CPacket;)V")
	private void moment$wrapEntitySpawn(EntitySpawnS2CPacket packet, Operation<Void> original) {
		moment$runWithSoundScope(() -> original.call(packet));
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

	@WrapMethod(method = "onOpenScreen(Lnet/minecraft/network/packet/s2c/play/OpenScreenS2CPacket;)V")
	private void moment$wrapOpenScreen(OpenScreenS2CPacket packet, Operation<Void> original) {
		moment$runWithScreenSwapScope(() -> original.call(packet));
	}

	@WrapMethod(method = "onOpenMountScreen(Lnet/minecraft/network/packet/s2c/play/OpenMountScreenS2CPacket;)V")
	private void moment$wrapOpenMountScreen(OpenMountScreenS2CPacket packet, Operation<Void> original) {
		moment$runWithScreenSwapScope(() -> original.call(packet));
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
