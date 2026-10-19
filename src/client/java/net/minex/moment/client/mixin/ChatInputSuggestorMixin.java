package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatInputSuggestor;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.util.Formatting;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fallback for legacy recordings created before CommandTreeS2CPacket (pid 16) was preserved:
 * when a replay's command dispatcher has no commands loaded, prevents typed slash commands in
 * replayed ChatScreen from rendering in bright red with "Unknown or incomplete command" errors.
 */
@Mixin(ChatInputSuggestor.class)
public class ChatInputSuggestorMixin {
	@Shadow @Final MinecraftClient client;

	@Unique
	private boolean moment$isReplayWithoutCommandTree() {
		if (!ReplayManager.isActive() || client == null || client.player == null || client.player.networkHandler == null) {
			return false;
		}
		var dispatcher = client.player.networkHandler.getCommandDispatcher();
		return dispatcher == null || dispatcher.getRoot().getChildren().isEmpty();
	}

	@Inject(method = "provideRenderText(Ljava/lang/String;I)Lnet/minecraft/text/OrderedText;",
			at = @At("HEAD"), cancellable = true)
	private void moment$avoidRedUnknownCommandWithoutTree(
			String original, int firstCharacterIndex, CallbackInfoReturnable<OrderedText> cir) {
		if (moment$isReplayWithoutCommandTree()) {
			cir.setReturnValue(OrderedText.styledForwardsVisitedString(
					original, Style.EMPTY.withColor(Formatting.GRAY)));
		}
	}

	@Inject(method = "renderMessages(Lnet/minecraft/client/gui/DrawContext;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$suppressUnknownCommandErrorBoxWithoutTree(DrawContext context, CallbackInfo ci) {
		if (moment$isReplayWithoutCommandTree()) {
			ci.cancel();
		}
	}
}
