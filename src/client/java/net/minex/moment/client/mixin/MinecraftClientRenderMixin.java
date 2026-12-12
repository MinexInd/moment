package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.option.InactivityFpsLimiter;
import net.minex.moment.client.export.ReplayExporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drives deterministic offline frame-stepping around MinecraftClient.render and prevents
 * inactivity FPS throttling while an offline export is running.
 */
@Mixin(MinecraftClient.class)
public class MinecraftClientRenderMixin {
	@Inject(method = "render(Z)V", at = @At("HEAD"))
	private void moment$beginExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderStart((MinecraftClient) (Object) this);
	}

	@Redirect(
			method = "render(Z)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gl/Framebuffer;blitToScreen()V")
	)
	private void moment$skipPreviewBlitWhenDisabled(Framebuffer framebuffer) {
		if (ReplayExporter.shouldPresentFrame()) {
			framebuffer.blitToScreen();
		}
	}

	@Redirect(
			method = "render(Z)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/InactivityFpsLimiter;update()I")
	)
	private int moment$uncapFpsDuringExport(InactivityFpsLimiter instance) {
		if (ReplayExporter.isRunning()) {
			return 260;
		}
		return instance.update();
	}

	@Inject(method = "render(Z)V", at = @At("TAIL"))
	private void moment$captureExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderEnd((MinecraftClient) (Object) this);
	}
}
