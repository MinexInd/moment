package net.minex.moment.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundCooldownPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
//? if >=1.21.11 {
import net.minecraft.network.protocol.game.ClientboundMountScreenOpenPacket;
//? } else {
/*import net.minecraft.network.protocol.game.ClientboundHorseScreenOpenPacket;*/
//? }
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.compat.VersionCompat;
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
@Mixin(ClientPacketListener.class)
public class ClientPlayNetworkHandlerSoundMixin {
	@Unique
	private static boolean moment$enterS2CSoundIfCapturing() {
		if (!ReplayManager.isActive() && ClientboundCapture.active() != null) {
			Minecraft client = Minecraft.getInstance();
			if (client != null && client.isSameThread()) {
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
			case
					//? if >=1.21.11 {
					EntityEvent.KINETIC_HIT,
					//? }
					EntityEvent.START_ATTACKING,
					EntityEvent.TAMING_FAILED,
					EntityEvent.TAMING_SUCCEEDED,
					EntityEvent.LOVE_HEARTS,
					EntityEvent.VILLAGER_ANGRY,
					EntityEvent.VILLAGER_HAPPY,
					EntityEvent.WITCH_HAT_MAGIC,
					EntityEvent.ZOMBIE_CONVERTING,
					EntityEvent.FIREWORKS_EXPLODE,
					EntityEvent.IN_LOVE_HEARTS,
					EntityEvent.SILVERFISH_MERGE_ANIM,
					EntityEvent.GUARDIAN_ATTACK_SOUND,
					EntityEvent.ARMORSTAND_WOBBLE,
					EntityEvent.PROTECTED_FROM_DEATH,
					EntityEvent.DOLPHIN_LOOKING_FOR_TREASURE,
					EntityEvent.VILLAGER_SWEAT,
					EntityEvent.FOX_EAT,
					EntityEvent.TELEPORT,
					EntityEvent.MAINHAND_BREAK,
					EntityEvent.OFFHAND_BREAK,
					EntityEvent.HEAD_BREAK,
					EntityEvent.CHEST_BREAK,
					EntityEvent.LEGS_BREAK,
					EntityEvent.FEET_BREAK,
					EntityEvent.HONEY_SLIDE,
					EntityEvent.HONEY_JUMP,
					EntityEvent.POOF,
					EntityEvent.SONIC_CHARGE,
					EntityEvent.SNIFFER_DIGGING_SOUND,
					EntityEvent.BODY_BREAK,
					EntityEvent.DROWN_PARTICLES,
					EntityEvent.SADDLE_BREAK,
					EntityEvent.RAVAGER_ROARED -> true;
			default -> false;
		};
	}

	@Unique
	private static boolean moment$isTransientGameState(ClientboundGameEventPacket.Type reason) {
		return reason == ClientboundGameEventPacket.GUARDIAN_ELDER_EFFECT
				|| reason == ClientboundGameEventPacket.PUFFER_FISH_STING
				|| reason == ClientboundGameEventPacket.PLAY_ARROW_HIT_SOUND
				|| reason == ClientboundGameEventPacket.NO_RESPAWN_BLOCK_AVAILABLE
				|| reason == ClientboundGameEventPacket.DEMO_EVENT
				|| reason == ClientboundGameEventPacket.WIN_GAME;
	}

	@WrapMethod(method = "handleSoundEvent(Lnet/minecraft/network/protocol/game/ClientboundSoundPacket;)V")
	private void moment$wrapPlaySound(ClientboundSoundPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleSoundEntityEvent(Lnet/minecraft/network/protocol/game/ClientboundSoundEntityPacket;)V")
	private void moment$wrapPlaySoundFromEntity(ClientboundSoundEntityPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleEntityEvent(Lnet/minecraft/network/protocol/game/ClientboundEntityEventPacket;)V")
	private void moment$wrapEntityStatus(ClientboundEntityEventPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking() && moment$isTransientEntityStatus(packet.getEventId())) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleDamageEvent(Lnet/minecraft/network/protocol/game/ClientboundDamageEventPacket;)V")
	private void moment$wrapEntityDamage(ClientboundDamageEventPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@Inject(method = "handleHurtAnimation(Lnet/minecraft/network/protocol/game/ClientboundHurtAnimationPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipDamageTiltDuringSeek(ClientboundHurtAnimationPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@WrapMethod(method = "handleExplosion(Lnet/minecraft/network/protocol/game/ClientboundExplodePacket;)V")
	private void moment$wrapExplosion(ClientboundExplodePacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleLevelEvent(Lnet/minecraft/network/protocol/game/ClientboundLevelEventPacket;)V")
	private void moment$wrapWorldEvent(ClientboundLevelEventPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking()) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleGameEvent(Lnet/minecraft/network/protocol/game/ClientboundGameEventPacket;)V")
	private void moment$wrapGameStateChange(ClientboundGameEventPacket packet, Operation<Void> original) {
		if (ReplayManager.isSeeking() && moment$isTransientGameState(packet.getEvent())) {
			return;
		}
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleTakeItemEntity(Lnet/minecraft/network/protocol/game/ClientboundTakeItemEntityPacket;)V")
	private void moment$wrapItemPickup(ClientboundTakeItemEntityPacket packet, Operation<Void> original) {
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@WrapMethod(method = "handleAddEntity(Lnet/minecraft/network/protocol/game/ClientboundAddEntityPacket;)V")
	private void moment$wrapEntitySpawn(ClientboundAddEntityPacket packet, Operation<Void> original) {
		moment$runWithSoundScope(() -> original.call(packet));
	}

	@Inject(method = "handleParticleEvent(Lnet/minecraft/network/protocol/game/ClientboundLevelParticlesPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipParticleDuringSeek(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "handleAnimate(Lnet/minecraft/network/protocol/game/ClientboundAnimatePacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipEntityAnimationDuringSeek(ClientboundAnimatePacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking() && packet.getAction() != ClientboundAnimatePacket.WAKE_UP) {
			ci.cancel();
			return;
		}
		//? if <26.3 {
		if (ReplayManager.isActive()
				&& (packet.getAction() == ClientboundAnimatePacket.SWING_MAIN_HAND
						|| packet.getAction() == ClientboundAnimatePacket.SWING_OFF_HAND)) {
			Minecraft client = Minecraft.getInstance();
			if (client != null && client.player != null && packet.getId() == client.player.getId()) {
				ci.cancel();
			}
		}
		//? }
	}

	@Unique
	private static boolean moment$shouldSuppressContainerScreenSwap() {
		if (!ReplayManager.isActive()) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || !client.isSameThread()) {
			return false;
		}
		return ReplayManager.isSeeking()
				|| VersionCompat.screen(client) instanceof ReplayEditorScreen
				|| !ReplayGuiController.shouldShowHudAndGuis(client);
	}

	@WrapMethod(method = "handleOpenScreen(Lnet/minecraft/network/protocol/game/ClientboundOpenScreenPacket;)V")
	private void moment$wrapOpenScreen(ClientboundOpenScreenPacket packet, Operation<Void> original) {
		moment$runWithScreenSwapScope(() -> original.call(packet));
	}

	//? if >=1.21.11 {
	@WrapMethod(method = "handleMountScreenOpen(Lnet/minecraft/network/protocol/game/ClientboundMountScreenOpenPacket;)V")
	private void moment$wrapOpenMountScreen(ClientboundMountScreenOpenPacket packet, Operation<Void> original) {
		moment$runWithScreenSwapScope(() -> original.call(packet));
	}
	//? } else {
	/*@WrapMethod(method = "handleHorseScreenOpen(Lnet/minecraft/network/protocol/game/ClientboundHorseScreenOpenPacket;)V")
	private void moment$wrapOpenMountScreen(ClientboundHorseScreenOpenPacket packet, Operation<Void> original) {
		moment$runWithScreenSwapScope(() -> original.call(packet));
	}*/
	//? }

	@Inject(method = "handleContainerClose(Lnet/minecraft/network/protocol/game/ClientboundContainerClosePacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$guardCloseScreenInReplay(ClientboundContainerClosePacket packet, CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || !client.isSameThread()) {
			return;
		}
		if (ReplayManager.isSeeking()
				|| VersionCompat.screen(client) instanceof ReplayEditorScreen
				|| !ReplayGuiController.isReplayedScreen(VersionCompat.screen(client))) {
			if (client.player != null) {
				client.player.containerMenu = client.player.inventoryMenu;
			}
			ReplayGuiController.clearCapturedContainerScreen();
			ci.cancel();
		}
	}

	@Inject(method = "handleSystemChat(Lnet/minecraft/network/protocol/game/ClientboundSystemChatPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipGameMessageDuringSeek(ClientboundSystemChatPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "handleDisguisedChat(Lnet/minecraft/network/protocol/game/ClientboundDisguisedChatPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipProfilelessChatDuringSeek(ClientboundDisguisedChatPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "setActionBarText(Lnet/minecraft/network/protocol/game/ClientboundSetActionBarTextPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipOverlayMessageDuringSeek(ClientboundSetActionBarTextPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "setTitleText(Lnet/minecraft/network/protocol/game/ClientboundSetTitleTextPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipTitleDuringSeek(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "setSubtitleText(Lnet/minecraft/network/protocol/game/ClientboundSetSubtitleTextPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipSubtitleDuringSeek(ClientboundSetSubtitleTextPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "setTitlesAnimation(Lnet/minecraft/network/protocol/game/ClientboundSetTitlesAnimationPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipTitleFadeDuringSeek(ClientboundSetTitlesAnimationPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(method = "handleItemCooldown(Lnet/minecraft/network/protocol/game/ClientboundCooldownPacket;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipStaleCooldownDuringSeek(ClientboundCooldownPacket packet, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}
}
