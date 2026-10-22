package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.client.util.Window;
import net.minecraft.resource.ResourceReload;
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

import java.util.Optional;
import java.util.function.Consumer;

@Mixin(SplashOverlay.class)
public class SplashOverlayMixin {
	@Shadow
	@Final
	private MinecraftClient client;
	@Shadow
	@Final
	private ResourceReload reload;
	@Shadow
	@Final
	private Consumer<Optional<Throwable>> exceptionHandler;
	@Shadow
	@Final
	private boolean reloading;
	@Shadow
	private long reloadCompleteTime;

	@Unique
	private boolean moment$shouldSkipSplash() {
		if (!this.reloading) {
			return false;
		}
		return RenderProfiles.isSilentPackReload()
				|| ReplayManager.isActive()
				|| ReplayExporter.isRunning()
				|| this.client.currentScreen instanceof RenderSettingsScreen
				|| this.client.currentScreen instanceof ReplayEditorScreen;
	}

	@Unique
	private boolean moment$completeIfReady() {
		if (!this.reload.isComplete()) {
			return false;
		}
		if (this.reloadCompleteTime == -1L) {
			try {
				this.reload.throwException();
				this.exceptionHandler.accept(Optional.empty());
			} catch (Throwable t) {
				this.exceptionHandler.accept(Optional.of(t));
			}
			this.reloadCompleteTime = 0L;
			if (this.client.currentScreen != null) {
				Window window = this.client.getWindow();
				this.client.currentScreen.init(window.getScaledWidth(), window.getScaledHeight());
			}
		}
		this.client.setOverlay(null);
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

	@Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipSplashRender(DrawContext context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
		if (!moment$shouldSkipSplash()) {
			return;
		}
		// also poll completion during render so offline export (where client tick is suppressed) never stalls
		moment$completeIfReady();
		if (this.client.currentScreen != null) {
			this.client.currentScreen.renderWithTooltip(context, mouseX, mouseY, deltaTicks);
		}
		ci.cancel();
	}
}
