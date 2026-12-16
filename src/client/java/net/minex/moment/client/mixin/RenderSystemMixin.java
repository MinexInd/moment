package net.minex.moment.client.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.util.Window;
import net.minecraft.client.util.tracy.TracyFrameCapturer;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.imgui.ImGuiBackend;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
public class RenderSystemMixin {
	@Inject(
			method = "flipFrame(Lnet/minecraft/client/util/Window;Lnet/minecraft/client/util/tracy/TracyFrameCapturer;)V",
			at = @At("HEAD")
	)
	private static void moment$renderImGui(Window window, TracyFrameCapturer capturer, CallbackInfo ci) {
		if (window != null) {
			ImGuiBackend.renderFrame(window.getHandle());
		}
	}

	// Keeps event polling and uniform/buffer rotation active while skipping window swaps when preview render is off.
	@Redirect(
			method = "flipFrame(Lnet/minecraft/client/util/Window;Lnet/minecraft/client/util/tracy/TracyFrameCapturer;)V",
			at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false)
	)
	private static void moment$skipSwapBuffersWhenPreviewOff(long window) {
		if (ReplayExporter.shouldPresentFrame()) {
			GLFW.glfwSwapBuffers(window);
		}
	}
}
