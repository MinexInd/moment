package net.minex.moment.client.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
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
@Mixin(CommandSuggestions.class)
public class ChatInputSuggestorMixin {
	@Shadow @Final Minecraft minecraft;

	@Unique
	private boolean moment$isReplayWithoutCommandTree() {
		if (!ReplayManager.isActive() || minecraft == null || minecraft.player == null || minecraft.player.connection == null) {
			return false;
		}
		//? if >=26.3 {
		/*return true;*/
		//? } else {
		var dispatcher = minecraft.player.connection.getCommands();
		return dispatcher == null || dispatcher.getRoot().getChildren().isEmpty();
		//? }
	}

	@Inject(method = "formatChat(Ljava/lang/String;I)Lnet/minecraft/util/FormattedCharSequence;",
			at = @At("HEAD"), cancellable = true)
	private void moment$avoidRedUnknownCommandWithoutTree(
			String original, int firstCharacterIndex, CallbackInfoReturnable<FormattedCharSequence> cir) {
		if (moment$isReplayWithoutCommandTree()) {
			cir.setReturnValue(FormattedCharSequence.forward(
					original, Style.EMPTY.withColor(ChatFormatting.GRAY)));
		}
	}

	//? if >=26.1 {
	/*@Inject(method = "extractUsage(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$suppressUnknownCommandErrorBoxWithoutTree(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (moment$isReplayWithoutCommandTree()) {
			ci.cancel();
		}
	}*/
	//? } else {
	@Inject(method = "renderUsage(Lnet/minecraft/client/gui/GuiGraphics;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$suppressUnknownCommandErrorBoxWithoutTree(GuiGraphics context, CallbackInfo ci) {
		if (moment$isReplayWithoutCommandTree()) {
			ci.cancel();
		}
	}
	//? }
}
