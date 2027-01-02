package net.minex.moment.client.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * Suppresses chat HUD/narrator spam during replay seek/pre-roll fast-forward while letting
 * ClientPlayNetworkHandler keep globalChatMessageIndex and signatureStorage intact.
 */
@Mixin(ChatListener.class)
public class MessageHandlerSeekMixin {
	@Inject(
			method = "handlePlayerChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lcom/mojang/authlib/GameProfile;Lnet/minecraft/network/chat/ChatType$Bound;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressChatDuringSeek(PlayerChatMessage message, GameProfile sender,
			ChatType.Bound params, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "handleChatMessageError(Ljava/util/UUID;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/network/chat/ChatType$Bound;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressUnverifiedChatDuringSeek(UUID sender, MessageSignature signature,
			ChatType.Bound parameters, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "handleDisguisedChatMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/ChatType$Bound;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressProfilelessChatDuringSeek(Component content, ChatType.Bound params, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "handleSystemMessage(Lnet/minecraft/network/chat/Component;Z)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressGameMessageDuringSeek(Component message, boolean overlay, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}
}
