package net.minex.moment.client.mixin;

//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.screens.Screen;
import net.minex.moment.client.replay.ReplayGuiController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Injects recorded mouse coordinates into replayed GUI screens (slot highlights + tooltips) and draws the cursor. */
@Mixin(Screen.class)
public class ScreenMixin {
	//? if >=26.4 {
	/*@Inject(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("TAIL"))
	private void moment$renderRecordedCursor(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayGuiController.isReplayedScreen((Screen) (Object) this)) {
			ReplayGuiController.renderRecordedCursor(context);
		}
	}*/
	//? } else if >=26.1 {
	/*@ModifyVariable(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
			at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int moment$overrideMouseX(int mouseX) {
		Screen self = (Screen) (Object) this;
		if (ReplayGuiController.isReplayedScreen(self) && ReplayGuiController.hasReplayCursor()) {
			return ReplayGuiController.scaledCursorX(self.width);
		}
		return mouseX;
	}

	@ModifyVariable(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
			at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private int moment$overrideMouseY(int mouseY) {
		Screen self = (Screen) (Object) this;
		if (ReplayGuiController.isReplayedScreen(self) && ReplayGuiController.hasReplayCursor()) {
			return ReplayGuiController.scaledCursorY(self.height);
		}
		return mouseY;
	}

	@Inject(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("TAIL"))
	private void moment$renderRecordedCursor(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks,
			CallbackInfo ci) {
		if (ReplayGuiController.isReplayedScreen((Screen) (Object) this)) {
			ReplayGuiController.renderRecordedCursor(context);
		}
	}*/
	//? } else {
	@ModifyVariable(method = "renderWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
			at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int moment$overrideMouseX(int mouseX) {
		Screen self = (Screen) (Object) this;
		if (ReplayGuiController.isReplayedScreen(self) && ReplayGuiController.hasReplayCursor()) {
			return ReplayGuiController.scaledCursorX(self.width);
		}
		return mouseX;
	}

	@ModifyVariable(method = "renderWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
			at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private int moment$overrideMouseY(int mouseY) {
		Screen self = (Screen) (Object) this;
		if (ReplayGuiController.isReplayedScreen(self) && ReplayGuiController.hasReplayCursor()) {
			return ReplayGuiController.scaledCursorY(self.height);
		}
		return mouseY;
	}

	@Inject(method = "renderWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("TAIL"))
	private void moment$renderRecordedCursor(GuiGraphics context, int mouseX, int mouseY, float deltaTicks,
			CallbackInfo ci) {
		if (ReplayGuiController.isReplayedScreen((Screen) (Object) this)) {
			ReplayGuiController.renderRecordedCursor(context);
		}
	}
	//? }
}
