package net.minex.moment.client.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minex.moment.client.replay.ReplayGuiController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Injects recorded mouse coordinates into replayed GUI screens (slot highlights + tooltips) and draws the cursor. */
@Mixin(Screen.class)
public class ScreenMixin {
	@ModifyVariable(method = "renderWithTooltip(Lnet/minecraft/client/gui/DrawContext;IIF)V",
			at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int moment$overrideMouseX(int mouseX) {
		Screen self = (Screen) (Object) this;
		if (ReplayGuiController.isReplayedScreen(self) && ReplayGuiController.hasReplayCursor()) {
			return ReplayGuiController.scaledCursorX(self.width);
		}
		return mouseX;
	}

	@ModifyVariable(method = "renderWithTooltip(Lnet/minecraft/client/gui/DrawContext;IIF)V",
			at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private int moment$overrideMouseY(int mouseY) {
		Screen self = (Screen) (Object) this;
		if (ReplayGuiController.isReplayedScreen(self) && ReplayGuiController.hasReplayCursor()) {
			return ReplayGuiController.scaledCursorY(self.height);
		}
		return mouseY;
	}

	@Inject(method = "renderWithTooltip(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("TAIL"))
	private void moment$renderRecordedCursor(DrawContext context, int mouseX, int mouseY, float deltaTicks,
			CallbackInfo ci) {
		if (ReplayGuiController.isReplayedScreen((Screen) (Object) this)) {
			ReplayGuiController.renderRecordedCursor(context);
		}
	}
}
