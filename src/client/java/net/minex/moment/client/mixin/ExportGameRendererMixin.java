package net.minex.moment.client.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.GameRenderState;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;
//? }
//? if <26.2 {
import net.minecraft.client.renderer.fog.FogRenderer;
//? }
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minex.moment.client.compat.VersionCompat;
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
	private Minecraft minecraft;
	@Shadow
	@Final
	private GuiRenderer guiRenderer;
	//? if >=26.1 {
	/*@Shadow
	@Final
	private GameRenderState gameRenderState;*/
	//? } else {
	@Shadow
	@Final
	GuiRenderState guiRenderState;
	//? }
	//? if <26.2 {
	@Shadow
	@Final
	private FogRenderer fogRenderer;
	//? }

	//? if >=26.3 {
	/*@Inject(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"))
	private void moment$beginGameRenderFrame(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
		ReplayExporter.onGameRenderStart();
	}

	@Inject(method = "render()V", at = @At("TAIL"))
	private void moment$captureRenderedFrame(CallbackInfo ci) {
		ReplayExporter.onWorldRendered(this.minecraft);
		if (ReplayExporter.isExporting()
				&& ReplayExporter.shouldPresentFrame()
				&& !(VersionCompat.screen(this.minecraft) instanceof PauseScreen)
				&& (VersionCompat.screen(this.minecraft) == null || ReplayGuiController.isReplayedScreen(VersionCompat.screen(this.minecraft)))) {
			this.gameRenderState.guiRenderState.reset();
			GuiGraphicsExtractor overlayCtx = new GuiGraphicsExtractor(this.minecraft, this.gameRenderState.guiRenderState, 0, 0);
			ExportProgressOverlay.renderOverlay(overlayCtx);
			this.guiRenderer.render();
		}
	}*/
	//? } else {
	@Inject(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"))
	private void moment$beginGameRenderFrame(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
		ReplayExporter.onGameRenderStart();
	}

	@Inject(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("TAIL"))
	private void moment$captureRenderedFrame(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
		ReplayExporter.onWorldRendered(this.minecraft);
		if (ReplayExporter.isExporting()
				&& ReplayExporter.shouldPresentFrame()
				&& !(VersionCompat.screen(this.minecraft) instanceof PauseScreen)
				&& (VersionCompat.screen(this.minecraft) == null || ReplayGuiController.isReplayedScreen(VersionCompat.screen(this.minecraft)))) {
			//? if >=26.2 {
			/*this.gameRenderState.guiRenderState.reset();
			GuiGraphicsExtractor overlayCtx = new GuiGraphicsExtractor(this.minecraft, this.gameRenderState.guiRenderState, 0, 0);
			ExportProgressOverlay.renderOverlay(overlayCtx);
			this.guiRenderer.render();*/
			//? } else if >=26.1 {
			/*this.gameRenderState.guiRenderState.reset();
			GuiGraphicsExtractor overlayCtx = new GuiGraphicsExtractor(this.minecraft, this.gameRenderState.guiRenderState, 0, 0);
			ExportProgressOverlay.renderOverlay(overlayCtx);
			this.guiRenderer.render(this.fogRenderer.getBuffer(FogRenderer.FogMode.NONE));*/
			//? } else {
			this.guiRenderState.reset();
			//? if >=1.21.11 {
			GuiGraphics overlayCtx = new GuiGraphics(this.minecraft, this.guiRenderState, 0, 0);
			//? } else {
			/*GuiGraphics overlayCtx = new GuiGraphics(this.minecraft, this.guiRenderState);*/
			//? }
			ExportProgressOverlay.renderOverlay(overlayCtx);
			this.guiRenderer.render(this.fogRenderer.getBuffer(FogRenderer.FogMode.NONE));
			//? }
		}
	}
	//? }
}
