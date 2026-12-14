package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.fog.FogRenderer;
import net.minex.moment.client.export.ExportProgressOverlay;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayGuiController;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Captures the complete framebuffer (3D world + held items + InGameHud + replayed GUIs + cursor)
 * at the end of GameRenderer#render, then renders ExportProgressOverlay on top so the progress
 * card appears on screen without ever entering the exported video.
 */
// Priority 500 ensures visualTimeWindow activates before Iris's MixinGameRenderer.iris$startFrame (priority 1000).
@Mixin(value = GameRenderer.class, priority = 500)
public class ExportGameRendererMixin {
	@Shadow
	@Final
	private MinecraftClient client;
	@Shadow
	@Final
	private GuiRenderer guiRenderer;
	@Shadow
	@Final
	GuiRenderState guiState;
	@Shadow
	@Final
	private FogRenderer fogRenderer;

	@Inject(method = "render(Lnet/minecraft/client/render/RenderTickCounter;Z)V", at = @At("HEAD"))
	private void moment$beginGameRenderFrame(RenderTickCounter tickCounter, boolean tick, CallbackInfo ci) {
		ReplayExporter.onGameRenderStart();
	}

	@Inject(method = "render(Lnet/minecraft/client/render/RenderTickCounter;Z)V", at = @At("TAIL"))
	private void moment$captureRenderedFrame(RenderTickCounter tickCounter, boolean tick, CallbackInfo ci) {
		ReplayExporter.onWorldRendered(this.client);
		if (ReplayExporter.isExporting()
				&& ReplayExporter.shouldPresentFrame()
				&& !(this.client.currentScreen instanceof GameMenuScreen)
				&& (this.client.currentScreen == null || ReplayGuiController.isReplayedScreen(this.client.currentScreen))) {
			this.guiState.clear();
			DrawContext overlayCtx = new DrawContext(this.client, this.guiState, 0, 0);
			ExportProgressOverlay.renderOverlay(overlayCtx);
			this.guiRenderer.render(this.fogRenderer.getFogBuffer(FogRenderer.FogType.NONE));
		}
	}
}
