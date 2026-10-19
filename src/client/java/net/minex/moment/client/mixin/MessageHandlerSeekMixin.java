package net.minex.moment.client.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.network.message.MessageHandler;
import net.minecraft.network.message.MessageSignatureData;
import net.minecraft.network.message.MessageType;
import net.minecraft.network.message.SignedMessage;
import net.minecraft.text.Text;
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
@Mixin(MessageHandler.class)
public class MessageHandlerSeekMixin {
	@Inject(
			method = "onChatMessage(Lnet/minecraft/network/message/SignedMessage;Lcom/mojang/authlib/GameProfile;Lnet/minecraft/network/message/MessageType$Parameters;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressChatDuringSeek(SignedMessage message, GameProfile sender,
			MessageType.Parameters params, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "onUnverifiedMessage(Ljava/util/UUID;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/network/message/MessageType$Parameters;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressUnverifiedChatDuringSeek(UUID sender, MessageSignatureData signature,
			MessageType.Parameters parameters, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "onProfilelessMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageType$Parameters;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressProfilelessChatDuringSeek(Text content, MessageType.Parameters params, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}

	@Inject(
			method = "onGameMessage(Lnet/minecraft/text/Text;Z)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void moment$suppressGameMessageDuringSeek(Text message, boolean overlay, CallbackInfo ci) {
		if (ReplayManager.isSeeking()) {
			ci.cancel();
		}
	}
}
