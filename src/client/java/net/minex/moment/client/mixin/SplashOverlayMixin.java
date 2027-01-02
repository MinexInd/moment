package net.minex.moment.client.mixin;

import net.minecraft.client.Minecraft;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.RenderProfiles;
import net.minex.moment.client.replay.RenderSettingsScreen;
import net.minex.moment.client.replay.ReplayEditorScreen;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.platform.Window;
import java.util.Optional;
import java.util.function.Consumer;

@Mixin(LoadingOverlay.class)
public class SplashOverlayMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Final
	private ReloadInstance reload;
	@Shadow
	@Final
	private Consumer<Optional<Throwable>> onFinish;
	@Shadow
	@Final
	private boolean fadeIn;
	@Shadow
	private long fadeOutStart;

	@Unique
	private boolean moment$shouldSkipSplash() {
		if (!this.fadeIn) {
			return false;
		}
		return RenderProfiles.isSilentPackReload()
				|| ReplayManager.isActive()
				|| ReplayExporter.isRunning()
				|| VersionCompat.screen(this.minecraft) instanceof RenderSettingsScreen
				|| VersionCompat.screen(this.minecraft) instanceof ReplayEditorScreen;
	}

	@Unique
	private boolean moment$completeIfReady() {
		if (!this.reload.isDone()) {
			return false;
		}
		if (this.fadeOutStart == -1L) {
			try {
				this.reload.checkExceptions();
				this.onFinish.accept(Optional.empty());
			} catch (Throwable t) {
				this.onFinish.accept(Optional.of(t));
			}
			this.fadeOutStart = 0L;
			if (VersionCompat.screen(this.minecraft) != null) {
				Window window = this.minecraft.getWindow();
				//? if >=1.21.11 {
				VersionCompat.screen(this.minecraft).init(window.getGuiScaledWidth(), window.getGuiScaledHeight());
				//? } else {
				/*VersionCompat.screen(this.minecraft).init(this.minecraft, window.getGuiScaledWidth(), window.getGuiScaledHeight());*/
				//? }
			}
		}
		VersionCompat.setOverlay(this.minecraft, null);
		RenderProfiles.finishSilentPackReload();
		return true;
	}

	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$fastCompleteOnTick(CallbackInfo ci) {
		if (!moment$shouldSkipSplash()) {
			return;
		}
		// bypass vanilla's 1000ms grace period so pack switches finish immediately
		moment$completeIfReady();
		ci.cancel();
	}

	//? if >=26.4 {
	/*@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipSplashRender(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (!moment$shouldSkipSplash()) {
			return;
		}
		moment$completeIfReady();
		if (VersionCompat.screen(this.minecraft) != null) {
			VersionCompat.screen(this.minecraft).extractRenderStateWithTooltipAndSubtitles(context);
		}
		ci.cancel();
	}*/
	//? } else if >=26.1 {
	/*@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipSplashRender(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
		if (!moment$shouldSkipSplash()) {
			return;
		}
		moment$completeIfReady();
		if (VersionCompat.screen(this.minecraft) != null) {
			VersionCompat.screen(this.minecraft).extractRenderStateWithTooltipAndSubtitles(context, mouseX, mouseY, deltaTicks);
		}
		ci.cancel();
	}*/
	//? } else {
	@Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipSplashRender(GuiGraphics context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
		if (!moment$shouldSkipSplash()) {
			return;
		}
		// also poll completion during render so offline export (where client tick is suppressed) never stalls
		moment$completeIfReady();
		if (this.minecraft.screen != null) {
			this.minecraft.screen.renderWithTooltipAndSubtitles(context, mouseX, mouseY, deltaTicks);
		}
		ci.cancel();
	}
	//? }
}
