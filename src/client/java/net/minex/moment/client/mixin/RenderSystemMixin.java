package net.minex.moment.client.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
//? if >=26.1 && <26.2 {
/*import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.GpuDevice;
import net.minecraft.client.Minecraft;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.imgui.ImGuiBackend;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;*/
//? } else if <26.1 {
import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.imgui.ImGuiBackend;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? }
import org.spongepowered.asm.mixin.Mixin;

@Mixin(RenderSystem.class)
public class RenderSystemMixin {
	//? if >=26.1 && <26.2 {
	/*@Inject(
			method = "flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V",
			at = @At("HEAD")
	)
	private static void moment$renderImGui(TracyFrameCapture capturer, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		Window window = mc != null ? mc.getWindow() : null;
		if (window != null) {
			ImGuiBackend.renderFrame(window.handle());
		}
	}

	@Redirect(
			method = "flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuDevice;presentFrame()V")
	)
	private static void moment$skipPresentWhenPreviewOff(GpuDevice device) {
		if (ReplayExporter.shouldPresentFrame()) {
			device.presentFrame();
		}
	}*/
	//? } else if <26.1 {
	@Inject(
			method = "flipFrame(Lcom/mojang/blaze3d/platform/Window;Lcom/mojang/blaze3d/TracyFrameCapture;)V",
			at = @At("HEAD")
	)
	private static void moment$renderImGui(Window window, TracyFrameCapture capturer, CallbackInfo ci) {
		if (window != null) {
			ImGuiBackend.renderFrame(window.handle());
		}
	}

	// Keeps event polling and uniform/buffer rotation active while skipping window swaps when preview render is off.
	@Redirect(
			method = "flipFrame(Lcom/mojang/blaze3d/platform/Window;Lcom/mojang/blaze3d/TracyFrameCapture;)V",
			at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false)
	)
	private static void moment$skipSwapBuffersWhenPreviewOff(long window) {
		if (ReplayExporter.shouldPresentFrame()) {
			GLFW.glfwSwapBuffers(window);
		}
	}
	//? }
}
