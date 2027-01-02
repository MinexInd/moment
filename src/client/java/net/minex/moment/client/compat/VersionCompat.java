package net.minex.moment.client.compat;

//? if >=26.3 {
/*import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.system.MemoryStack;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.Locale;*/
//? } else {
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import java.nio.file.Path;
//? }

/** Isolates small Minecraft client API moves across 1.21.10, 1.21.11, and 26.x. */
public final class VersionCompat {
	private VersionCompat() {
	}

	public static Screen screen(Minecraft mc) {
		if (mc == null) {
			return null;
		}
		//? if >=26.2 {
		/*return mc.gui.screen();*/
		//? } else {
		return mc.screen;
		//? }
	}

	public static void setScreen(Minecraft mc, Screen screen) {
		if (mc == null) {
			return;
		}
		//? if >=26.2 {
		/*mc.gui.setScreen(screen);*/
		//? } else {
		mc.setScreen(screen);
		//? }
	}

	public static Overlay overlay(Minecraft mc) {
		if (mc == null) {
			return null;
		}
		//? if >=26.2 {
		/*return mc.gui.overlay();*/
		//? } else {
		return mc.getOverlay();
		//? }
	}

	public static void setOverlay(Minecraft mc, Overlay overlay) {
		if (mc == null) {
			return;
		}
		//? if >=26.2 {
		/*mc.gui.setOverlay(overlay);*/
		//? } else {
		mc.setOverlay(overlay);
		//? }
	}

	public static boolean isHudHidden(Minecraft mc) {
		if (mc == null) {
			return false;
		}
		//? if >=26.2 {
		/*return mc.gui.hud.isHidden();*/
		//? } else {
		return mc.options.hideGui;
		//? }
	}

	public static void setHudHidden(Minecraft mc, boolean hidden) {
		if (mc == null) {
			return;
		}
		//? if >=26.2 {
		/*if (mc.gui.hud.isHidden() != hidden) {
			mc.gui.hud.toggle();
		}*/
		//? } else {
		mc.options.hideGui = hidden;
		//? }
	}

	public static RenderTarget mainRenderTarget(Minecraft mc) {
		//? if >=26.2 {
		/*return mc.gameRenderer.mainRenderTarget();*/
		//? } else {
		return mc.getMainRenderTarget();
		//? }
	}

	public static Camera mainCamera(Minecraft mc) {
		//? if >=26.2 {
		/*return mc.gameRenderer.mainCamera();*/
		//? } else {
		return mc.gameRenderer.getMainCamera();
		//? }
	}

	public static void addChatMessage(Minecraft mc, Component message) {
		if (mc == null || message == null) {
			return;
		}
		//? if >=26.2 {
		/*mc.gui.hud.getChat().addClientSystemMessage(message);*/
		//? } else if >=26.1 {
		/*mc.gui.getChat().addClientSystemMessage(message);*/
		//? } else {
		mc.gui.getChat().addMessage(message);
		//? }
	}

	public static void openPath(Path path) {
		if (path == null) {
			return;
		}
		//? if >=26.3 {
		/*try {
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			String target = path.toAbsolutePath().toString();
			if (os.contains("win")) {
				new ProcessBuilder("explorer.exe", target).start();
			} else if (os.contains("mac")) {
				new ProcessBuilder("open", target).start();
			} else {
				new ProcessBuilder("xdg-open", target).start();
			}
		} catch (Exception ignored) {
			// best effort shell open
		}*/
		//? } else if >=26.1 {
		/*Util.getPlatform().openPath(path);*/
		//? } else {
		Util.getPlatform().openFile(path.toFile());
		//? }
	}

	public static boolean isWindowMinimized(Minecraft mc) {
		if (mc == null || mc.getWindow() == null) {
			return true;
		}
		//? if >=26.3 {
		/*return mc.getWindow().getWidth() <= 0 || mc.getWindow().getHeight() <= 0;*/
		//? } else {
		return mc.getWindow().isMinimized();
		//? }
	}

	public static float cursorX(Minecraft mc) {
		//? if >=26.3 {
		/*try (MemoryStack stack = MemoryStack.stackPush()) {
			FloatBuffer mx = stack.mallocFloat(1);
			SDLMouse.SDL_GetMouseState(mx, null);
			return mx.get(0);
		}*/
		//? } else {
		return (float) mc.mouseHandler.xpos();
		//? }
	}

	public static float cursorY(Minecraft mc) {
		//? if >=26.3 {
		/*try (MemoryStack stack = MemoryStack.stackPush()) {
			FloatBuffer my = stack.mallocFloat(1);
			SDLMouse.SDL_GetMouseState(null, my);
			return my.get(0);
		}*/
		//? } else {
		return (float) mc.mouseHandler.ypos();
		//? }
	}

	public static int mouseButtonMask(Minecraft mc) {
		//? if >=26.3 {
		/*int state = SDLMouse.SDL_GetMouseState(null, null);
		return ((state & SDLMouse.SDL_BUTTON_LMASK) != 0 ? 1 : 0)
				| ((state & SDLMouse.SDL_BUTTON_RMASK) != 0 ? 2 : 0)
				| ((state & SDLMouse.SDL_BUTTON_MMASK) != 0 ? 4 : 0);*/
		//? } else {
		return (mc.mouseHandler.isLeftPressed() ? 1 : 0)
				| (mc.mouseHandler.isRightPressed() ? 2 : 0)
				| (mc.mouseHandler.isMiddlePressed() ? 4 : 0);
		//? }
	}

	public static boolean isMouseButtonDown(Minecraft mc, int button) {
		//? if >=26.3 {
		/*int state = SDLMouse.SDL_GetMouseState(null, null);
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return (state & SDLMouse.SDL_BUTTON_LMASK) != 0;
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) return (state & SDLMouse.SDL_BUTTON_RMASK) != 0;
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE) return (state & SDLMouse.SDL_BUTTON_MMASK) != 0;
		return false;*/
		//? } else {
		if (mc == null || mc.mouseHandler == null) {
			return false;
		}
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return mc.mouseHandler.isLeftPressed();
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) return mc.mouseHandler.isRightPressed();
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE) return mc.mouseHandler.isMiddlePressed();
		return false;
		//? }
	}

	public static void setVsync(Minecraft mc, boolean enabled) {
		if (mc == null) {
			return;
		}
		//? if >=26.2 {
		/*mc.options.enableVsync().set(enabled);*/
		//? } else {
		mc.getWindow().updateVsync(enabled);
		//? }
	}
}
