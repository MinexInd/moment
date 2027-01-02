package net.minex.moment.client.mixin;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minex.moment.client.imgui.ImGuiBackend;*/
//? } else if >=26.2 {
/*import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuSurface;
import com.mojang.blaze3d.systems.SurfaceException;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minex.moment.client.imgui.ImGuiBackend;*/
//? } else {
import com.mojang.blaze3d.pipeline.RenderTarget;
//? }
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import net.minecraft.client.Minecraft;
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
@Mixin(Minecraft.class)
public class MinecraftClientRenderMixin {
	//? if >=26.3 {
	/*@Inject(method = "renderFrame(Z)V", at = @At("HEAD"))
	private void moment$beginExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderStart((Minecraft) (Object) this);
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V")
	)
	private void moment$skipAcquireWhenPreviewOff(GpuSurface surface) throws SurfaceException {
		if (ReplayExporter.shouldPresentFrame()) {
			surface.acquireNextTexture();
		}
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;blitFromTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V")
	)
	private void moment$skipPreviewBlitWhenDisabled(GpuSurface surface, CommandEncoder encoder, GpuTextureView texture) {
		if (ReplayExporter.shouldPresentFrame()) {
			Minecraft mc = (Minecraft) (Object) this;
			if (mc.getWindow() != null) {
				ImGuiBackend.renderFrame(mc.getWindow().handle());
			}
			surface.blitFromTexture(encoder, texture);
		}
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;getFramerateLimit()I")
	)
	private int moment$uncapFpsDuringExport(FramerateLimitTracker instance) {
		if (ReplayExporter.isRunning()) {
			return 260;
		}
		return instance.getFramerateLimit();
	}

	@Inject(method = "renderFrame(Z)V", at = @At("TAIL"))
	private void moment$captureExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderEnd((Minecraft) (Object) this);
	}*/
	//? } else if >=26.2 {
	/*@Inject(method = "renderFrame(Z)V", at = @At("HEAD"))
	private void moment$beginExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderStart((Minecraft) (Object) this);
	}

	// Skip acquiring the swapchain image when preview render is off so GpuSurface never stays stuck acquired.
	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuSurface;acquireNextTexture()V")
	)
	private void moment$skipAcquireWhenPreviewOff(GpuSurface surface) throws SurfaceException {
		if (ReplayExporter.shouldPresentFrame()) {
			surface.acquireNextTexture();
		}
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuSurface;blitFromTexture(Lcom/mojang/blaze3d/systems/CommandEncoder;Lcom/mojang/blaze3d/textures/GpuTextureView;)V")
	)
	private void moment$skipPreviewBlitWhenDisabled(GpuSurface surface, CommandEncoder encoder, GpuTextureView texture) {
		if (ReplayExporter.shouldPresentFrame()) {
			surface.blitFromTexture(encoder, texture);
		}
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuSurface;present()V")
	)
	private void moment$renderImGuiAndPresent(GpuSurface surface) {
		Minecraft mc = (Minecraft) (Object) this;
		if (mc.getWindow() != null) {
			ImGuiBackend.renderFrame(mc.getWindow().handle());
		}
		surface.present();
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;getFramerateLimit()I")
	)
	private int moment$uncapFpsDuringExport(FramerateLimitTracker instance) {
		if (ReplayExporter.isRunning()) {
			return 260;
		}
		return instance.getFramerateLimit();
	}

	@Inject(method = "renderFrame(Z)V", at = @At("TAIL"))
	private void moment$captureExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderEnd((Minecraft) (Object) this);
	}*/
	//? } else if >=26.1 {
	/*@Inject(method = "renderFrame(Z)V", at = @At("HEAD"))
	private void moment$beginExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderStart((Minecraft) (Object) this);
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V")
	)
	private void moment$skipPreviewBlitWhenDisabled(RenderTarget framebuffer) {
		if (ReplayExporter.shouldPresentFrame()) {
			framebuffer.blitToScreen();
		}
	}

	@Redirect(
			method = "renderFrame(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;getFramerateLimit()I")
	)
	private int moment$uncapFpsDuringExport(FramerateLimitTracker instance) {
		if (ReplayExporter.isRunning()) {
			return 260;
		}
		return instance.getFramerateLimit();
	}

	@Inject(method = "renderFrame(Z)V", at = @At("TAIL"))
	private void moment$captureExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderEnd((Minecraft) (Object) this);
	}*/
	//? } else {
	@Inject(method = "runTick(Z)V", at = @At("HEAD"))
	private void moment$beginExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderStart((Minecraft) (Object) this);
	}

	@Redirect(
			method = "runTick(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V")
	)
	private void moment$skipPreviewBlitWhenDisabled(RenderTarget framebuffer) {
		if (ReplayExporter.shouldPresentFrame()) {
			framebuffer.blitToScreen();
		}
	}

	@Redirect(
			method = "runTick(Z)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;getFramerateLimit()I")
	)
	private int moment$uncapFpsDuringExport(FramerateLimitTracker instance) {
		if (ReplayExporter.isRunning()) {
			return 260;
		}
		return instance.getFramerateLimit();
	}

	@Inject(method = "runTick(Z)V", at = @At("TAIL"))
	private void moment$captureExportFrame(boolean tick, CallbackInfo ci) {
		ReplayExporter.onRenderEnd((Minecraft) (Object) this);
	}
	//? }
}
