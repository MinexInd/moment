package net.minex.moment.client.imgui;

import imgui.ImFont;
import imgui.ImFontAtlas;
import imgui.ImFontConfig;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiConfigFlags;
import imgui.gl3.ImGuiImplGl3;
import imgui.glfw.ImGuiImplGlfw;
import imgui.internal.ImGuiContext;
import net.minecraft.client.MinecraftClient;
import net.minex.moment.client.export.ExportProgressOverlay;
import net.minex.moment.client.export.ReplayExporter;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCharCallback;
import org.lwjgl.glfw.GLFWCursorEnterCallback;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.lwjgl.glfw.GLFWScrollCallback;
import org.lwjgl.glfw.GLFWWindowFocusCallback;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public final class ImGuiBackend {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");

	public static final float FONT_SIZE_UI = 15.0f;
	public static final float FONT_SIZE_SMALL = 13.0f;
	public static final float FONT_SIZE_TITLE = 16.0f;
	public static final float FONT_SIZE_MONO = 13.5f;

	private static ImGuiContext momentContext;
	private static ImGuiImplGlfw implGlfw;
	private static ImGuiImplGl3 implGl3;
	private static boolean initialized;
	private static boolean initFailed;
	private static long boundWindow;
	private static boolean wasActiveLastFrame;
	private static boolean wasInputActiveLastFrame;
	private static boolean inFrame;
	private static boolean callbacksInstalled;
	private static volatile int renderErrorCount;
	private static final double[] CURSOR_X_BUF = new double[1];
	private static final double[] CURSOR_Y_BUF = new double[1];
	private static final List<Runnable> POST_FRAME_ACTIONS = new ArrayList<>();

	private static GLFWWindowFocusCallback prevWindowFocus;
	private static GLFWCursorEnterCallback prevCursorEnter;
	private static GLFWCursorPosCallback prevCursorPos;
	private static GLFWMouseButtonCallback prevMouseButton;
	private static GLFWScrollCallback prevScroll;
	private static GLFWKeyCallback prevKey;
	private static GLFWCharCallback prevChar;

	private static ImFont fontRegular;
	private static ImFont fontMedium;
	private static ImFont fontSemiBold;
	private static ImFont fontTitle;
	private static ImFont fontSmall;
	private static ImFont fontSmallMedium;
	private static ImFont fontMono;
	private static ImFont fontMonoSmall;
	private static final List<byte[]> PINNED_FONT_BYTES = new ArrayList<>();

	private ImGuiBackend() {
	}

	public static ImFont fontRegular() {
		return fontRegular;
	}

	public static ImFont fontMedium() {
		return fontMedium != null ? fontMedium : fontRegular;
	}

	public static ImFont fontSemiBold() {
		return fontSemiBold != null ? fontSemiBold : fontMedium();
	}

	public static ImFont fontTitle() {
		return fontTitle != null ? fontTitle : fontSemiBold();
	}

	public static ImFont fontSmall() {
		return fontSmall != null ? fontSmall : fontRegular;
	}

	public static ImFont fontSmallMedium() {
		return fontSmallMedium != null ? fontSmallMedium : fontSmall();
	}

	public static ImFont fontMono() {
		return fontMono != null ? fontMono : fontRegular;
	}

	public static ImFont fontMonoSmall() {
		return fontMonoSmall != null ? fontMonoSmall : fontMono();
	}

	public static boolean isInitialized() {
		return initialized;
	}

	public static int renderErrorCount() {
		return renderErrorCount;
	}

	public static long boundWindow() {
		return boundWindow;
	}

	private static boolean isAcceptingInput() {
		MinecraftClient client = MinecraftClient.getInstance();
		return initialized
				&& momentContext != null
				&& implGlfw != null
				&& client != null
				&& client.currentScreen instanceof ImGuiScreen;
	}

	public static boolean isActive() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null) {
			return false;
		}
		return client.currentScreen instanceof ImGuiScreen
				|| (ReplayExporter.isExporting() && ReplayExporter.shouldPresentFrame());
	}

	public static void runAfterFrame(Runnable action) {
		if (action == null) {
			return;
		}
		if (inFrame) {
			POST_FRAME_ACTIONS.add(action);
		} else {
			action.run();
		}
	}

	public static boolean wantsCaptureKeyboard() {
		if (!initialized || !isActive() || momentContext == null) {
			return false;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			return ImGui.getIO().getWantCaptureKeyboard();
		} finally {
			restoreContext(prev);
		}
	}

	public static boolean wantsCaptureMouse() {
		if (!initialized || !isActive() || momentContext == null) {
			return false;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			return ImGui.getIO().getWantCaptureMouse();
		} finally {
			restoreContext(prev);
		}
	}

	public static boolean wantsTextInput() {
		if (!initialized || !isActive() || momentContext == null) {
			return false;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			return ImGui.getIO().getWantTextInput();
		} finally {
			restoreContext(prev);
		}
	}

	private static void restoreContext(ImGuiContext prev) {
		if (prev != null && prev.ptr != 0L && prev.ptr != (momentContext == null ? 0L : momentContext.ptr)) {
			ImGui.setCurrentContext(prev);
		}
	}

	private static boolean ensureInitialized(MinecraftClient client) {
		if (initFailed) {
			return false;
		}
		long window = client.getWindow().getHandle();
		if (initialized && boundWindow == window) {
			return true;
		}
		if (initialized) {
			shutdown();
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		try {
			momentContext = ImGui.createContext();
			ImGui.setCurrentContext(momentContext);
			ImGuiIO io = ImGui.getIO();
			io.setIniFilename(null);
			io.setLogFilename(null);
			io.addConfigFlags(ImGuiConfigFlags.NavEnableKeyboard);

			loadFonts(io.getFonts());
			ImGuiTheme.apply();

			implGlfw = new ImGuiImplGlfw();
			// Register gated wrappers instead of auto-installed callbacks so gameplay events do not flood ImGui.
			implGlfw.init(window, false);
			installGatedCallbacks(window);
			implGl3 = new ImGuiImplGl3();
			implGl3.init("#version 150");

			boundWindow = window;
			initialized = true;
			LOGGER.info("ImGui backend initialized");
			return true;
		} catch (Throwable t) {
			initFailed = true;
			try {
				if (implGl3 != null) implGl3.shutdown();
			} catch (Throwable ignored) {
				LOGGER.debug("ImGui GL3 cleanup failed after init error");
			}
			restoreGatedCallbacks(window);
			try {
				if (implGlfw != null) implGlfw.shutdown();
			} catch (Throwable ignored) {
				LOGGER.debug("ImGui GLFW cleanup failed after init error");
			}
			try {
				if (momentContext != null) ImGui.destroyContext(momentContext);
			} catch (Throwable ignored) {
				LOGGER.debug("ImGui context cleanup failed after init error");
			}
			implGl3 = null;
			implGlfw = null;
			momentContext = null;
			LOGGER.error("failed to initialize ImGui backend", t);
			return false;
		} finally {
			restoreContext(prev);
		}
	}

	private static void loadFonts(ImFontAtlas atlas) {
		PINNED_FONT_BYTES.clear();
		fontRegular = loadFont(atlas, "/assets/moment/fonts/Inter-Regular.ttf", FONT_SIZE_UI);
		fontMedium = loadFont(atlas, "/assets/moment/fonts/Inter-Medium.ttf", FONT_SIZE_UI);
		fontSemiBold = loadFont(atlas, "/assets/moment/fonts/Inter-SemiBold.ttf", FONT_SIZE_UI);
		fontTitle = loadFont(atlas, "/assets/moment/fonts/Inter-SemiBold.ttf", FONT_SIZE_TITLE);
		fontSmall = loadFont(atlas, "/assets/moment/fonts/Inter-Regular.ttf", FONT_SIZE_SMALL);
		fontSmallMedium = loadFont(atlas, "/assets/moment/fonts/Inter-Medium.ttf", FONT_SIZE_SMALL);
		fontMono = loadFont(atlas, "/assets/moment/fonts/JetBrainsMono-Regular.ttf", FONT_SIZE_MONO);
		fontMonoSmall = loadFont(atlas, "/assets/moment/fonts/JetBrainsMono-Regular.ttf", 12.5f);
		if (fontRegular == null) {
			fontRegular = atlas.addFontDefault();
		}
		atlas.build();
	}

	private static ImFont loadFont(ImFontAtlas atlas, String resourcePath, float sizePx) {
		try (InputStream in = ImGuiBackend.class.getResourceAsStream(resourcePath)) {
			if (in == null) {
				LOGGER.warn("missing font resource {}", resourcePath);
				return null;
			}
			byte[] bytes = in.readAllBytes();
			PINNED_FONT_BYTES.add(bytes);
			ImFontConfig cfg = new ImFontConfig();
			// Keep JVM byte[] pinned for process lifetime so native atlas teardown never frees JVM memory.
			cfg.setFontDataOwnedByAtlas(false);
			cfg.setOversampleH(3);
			cfg.setOversampleV(2);
			cfg.setPixelSnapH(true);
			try {
				return atlas.addFontFromMemoryTTF(bytes, sizePx, cfg);
			} finally {
				cfg.destroy();
			}
		} catch (Throwable t) {
			LOGGER.warn("could not load font {}: {}", resourcePath, t.toString());
			return null;
		}
	}

	public static void renderFrame(long windowHandle) {
		// Prevent re-entrant frames when UI actions trigger nested flipFrame calls (disconnect/reload screens).
		if (inFrame) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.getWindow() == null || client.getWindow().getHandle() != windowHandle) {
			return;
		}
		if (client.getWindow().hasZeroWidthOrHeight()) {
			return;
		}
		ImGuiScreen activeScreen = client.currentScreen instanceof ImGuiScreen s ? s : null;
		boolean showExportOverlay = ReplayExporter.isExporting()
				&& ReplayExporter.shouldPresentFrame()
				&& activeScreen == null;

		if (activeScreen == null && wasInputActiveLastFrame) {
			clearQueuedInput();
			wasInputActiveLastFrame = false;
		}

		if (activeScreen == null && !showExportOverlay) {
			if (wasActiveLastFrame) {
				wasActiveLastFrame = false;
				GLFW.glfwSetCursor(windowHandle, 0L);
			}
			return;
		}
		if (!ensureInitialized(client)) {
			return;
		}
		wasActiveLastFrame = true;

		ImGuiContext prevContext = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		GlStateGuard state = GlStateGuard.capture();
		inFrame = true;
		boolean frameStarted = false;
		boolean frameEnded = false;
		try {
			if (activeScreen != null && !wasInputActiveLastFrame) {
				syncInputStateOnActivate(windowHandle);
				wasInputActiveLastFrame = true;
			}
			int fbW = client.getWindow().getFramebufferWidth();
			int fbH = client.getWindow().getFramebufferHeight();
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
			GL11.glViewport(0, 0, fbW, fbH);

			implGl3.newFrame();
			implGlfw.newFrame();
			ImGui.newFrame();
			frameStarted = true;

			if (activeScreen != null) {
				ImGui.pushFont(fontRegular);
				try {
					activeScreen.buildImGui(client);
				} finally {
					ImGui.popFont();
				}
			}
			if (showExportOverlay) {
				ImGui.pushFont(fontRegular);
				try {
					ExportProgressOverlay.renderImGui();
				} finally {
					ImGui.popFont();
				}
			}

			ImGui.render();
			frameEnded = true;
			implGl3.renderDrawData(ImGui.getDrawData());
		} catch (Throwable t) {
			renderErrorCount++;
			LOGGER.error("ImGui render failed", t);
			if (frameStarted && !frameEnded) {
				try {
					ImGui.endFrame();
				} catch (Throwable endErr) {
					LOGGER.debug("ImGui endFrame recovery failed: {}", endErr.toString());
				}
			}
		} finally {
			inFrame = false;
			state.restore();
			restoreContext(prevContext);
		}

		if (!POST_FRAME_ACTIONS.isEmpty()) {
			List<Runnable> pending = new ArrayList<>(POST_FRAME_ACTIONS);
			POST_FRAME_ACTIONS.clear();
			for (Runnable action : pending) {
				try {
					action.run();
				} catch (Throwable t) {
					LOGGER.error("deferred UI action failed", t);
				}
			}
		}
	}

	public static void shutdown() {
		if (!initialized) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		try {
			if (momentContext != null) {
				ImGui.setCurrentContext(momentContext);
			}
			if (implGl3 != null) {
				implGl3.shutdown();
			}
			restoreGatedCallbacks(boundWindow);
			if (implGlfw != null) {
				implGlfw.shutdown();
			}
			if (momentContext != null) {
				ImGui.destroyContext(momentContext);
			}
		} catch (Throwable t) {
			LOGGER.warn("error shutting down ImGui backend: {}", t.toString());
		} finally {
			if (prev != null && prev.ptr != 0L && prev != momentContext) {
				ImGui.setCurrentContext(prev);
			}
			momentContext = null;
			implGl3 = null;
			implGlfw = null;
			fontRegular = null;
			fontMedium = null;
			fontSemiBold = null;
			fontTitle = null;
			fontSmall = null;
			fontSmallMedium = null;
			fontMono = null;
			fontMonoSmall = null;
			PINNED_FONT_BYTES.clear();
			POST_FRAME_ACTIONS.clear();
			initialized = false;
			inFrame = false;
			boundWindow = 0L;
			wasActiveLastFrame = false;
			wasInputActiveLastFrame = false;
		}
	}

	private static void installGatedCallbacks(long window) {
		prevWindowFocus = GLFW.glfwSetWindowFocusCallback(window, ImGuiBackend::onWindowFocus);
		prevCursorEnter = GLFW.glfwSetCursorEnterCallback(window, ImGuiBackend::onCursorEnter);
		prevCursorPos = GLFW.glfwSetCursorPosCallback(window, ImGuiBackend::onCursorPos);
		prevMouseButton = GLFW.glfwSetMouseButtonCallback(window, ImGuiBackend::onMouseButton);
		prevScroll = GLFW.glfwSetScrollCallback(window, ImGuiBackend::onScroll);
		prevKey = GLFW.glfwSetKeyCallback(window, ImGuiBackend::onKey);
		prevChar = GLFW.glfwSetCharCallback(window, ImGuiBackend::onChar);
		callbacksInstalled = true;
	}

	private static void restoreGatedCallbacks(long window) {
		if (!callbacksInstalled) {
			return;
		}
		callbacksInstalled = false;
		if (window != 0L) {
			freeCallback(GLFW.glfwSetWindowFocusCallback(window, prevWindowFocus));
			freeCallback(GLFW.glfwSetCursorEnterCallback(window, prevCursorEnter));
			freeCallback(GLFW.glfwSetCursorPosCallback(window, prevCursorPos));
			freeCallback(GLFW.glfwSetMouseButtonCallback(window, prevMouseButton));
			freeCallback(GLFW.glfwSetScrollCallback(window, prevScroll));
			freeCallback(GLFW.glfwSetKeyCallback(window, prevKey));
			freeCallback(GLFW.glfwSetCharCallback(window, prevChar));
		}
		prevWindowFocus = null;
		prevCursorEnter = null;
		prevCursorPos = null;
		prevMouseButton = null;
		prevScroll = null;
		prevKey = null;
		prevChar = null;
	}

	private static void freeCallback(org.lwjgl.system.Callback callback) {
		if (callback != null) {
			callback.free();
		}
	}

	private static void clearQueuedInput() {
		if (!initialized || momentContext == null) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			ImGuiIO io = ImGui.getIO();
			io.clearEventsQueue();
			io.clearInputKeys();
			io.clearInputMouse();
		} finally {
			restoreContext(prev);
		}
	}

	private static void syncInputStateOnActivate(long windowHandle) {
		ImGuiIO io = ImGui.getIO();
		io.clearEventsQueue();
		io.clearInputKeys();
		io.clearInputMouse();
		boolean focused = GLFW.glfwGetWindowAttrib(windowHandle, GLFW.GLFW_FOCUSED) != 0;
		io.addFocusEvent(focused);
		GLFW.glfwGetCursorPos(windowHandle, CURSOR_X_BUF, CURSOR_Y_BUF);
		io.addMousePosEvent((float) CURSOR_X_BUF[0], (float) CURSOR_Y_BUF[0]);
	}

	public static void onWindowFocus(long window, boolean focused) {
		if (prevWindowFocus != null) {
			prevWindowFocus.invoke(window, focused);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.windowFocusCallback(window, focused);
		} finally {
			restoreContext(prev);
		}
	}

	public static void onCursorEnter(long window, boolean entered) {
		if (prevCursorEnter != null) {
			prevCursorEnter.invoke(window, entered);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.cursorEnterCallback(window, entered);
		} finally {
			restoreContext(prev);
		}
	}

	public static void onCursorPos(long window, double xpos, double ypos) {
		if (prevCursorPos != null) {
			prevCursorPos.invoke(window, xpos, ypos);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.cursorPosCallback(window, xpos, ypos);
		} finally {
			restoreContext(prev);
		}
	}

	public static void onMouseButton(long window, int button, int action, int mods) {
		if (prevMouseButton != null) {
			prevMouseButton.invoke(window, button, action, mods);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.mouseButtonCallback(window, button, action, mods);
		} finally {
			restoreContext(prev);
		}
	}

	public static void onScroll(long window, double xoffset, double yoffset) {
		if (prevScroll != null) {
			prevScroll.invoke(window, xoffset, yoffset);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.scrollCallback(window, xoffset, yoffset);
		} finally {
			restoreContext(prev);
		}
	}

	public static void onKey(long window, int key, int scancode, int action, int mods) {
		if (prevKey != null) {
			prevKey.invoke(window, key, scancode, action, mods);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.keyCallback(window, key, scancode, action, mods);
		} finally {
			restoreContext(prev);
		}
	}

	public static void onChar(long window, int codepoint) {
		if (prevChar != null) {
			prevChar.invoke(window, codepoint);
		}
		if (window != boundWindow || !isAcceptingInput()) {
			return;
		}
		ImGuiContext prev = ImGui.getCurrentContext();
		ImGui.setCurrentContext(momentContext);
		try {
			implGlfw.charCallback(window, codepoint);
		} finally {
			restoreContext(prev);
		}
	}

	// Isolates ImGui GL3 state mutations from Blaze3D, Sodium, and Iris.
	private static final class GlStateGuard {
		private final int lastProgram;
		private final int lastVao;
		private final int lastArrayBuffer;
		private final int lastElementBuffer;
		private final int lastActiveTexture;
		private final int lastTexture;
		private final int lastSampler;
		private final int lastReadFbo;
		private final int lastDrawFbo;
		private final int[] lastViewport = new int[4];
		private final int[] lastScissorBox = new int[4];
		private final int lastBlendSrcRgb;
		private final int lastBlendDstRgb;
		private final int lastBlendSrcAlpha;
		private final int lastBlendDstAlpha;
		private final int lastBlendEqRgb;
		private final int lastBlendEqAlpha;
		private final boolean blendEnabled;
		private final boolean cullEnabled;
		private final boolean depthEnabled;
		private final boolean scissorEnabled;
		private final boolean stencilEnabled;
		private final boolean depthMask;
		private final int lastPolygonMode;

		private GlStateGuard() {
			lastProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
			lastVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
			lastArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
			lastElementBuffer = GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
			lastActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
			lastTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
			lastSampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
			lastReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
			lastDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
			GL11.glGetIntegerv(GL11.GL_VIEWPORT, lastViewport);
			GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, lastScissorBox);
			lastBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
			lastBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
			lastBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
			lastBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
			lastBlendEqRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
			lastBlendEqAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
			blendEnabled = GL11.glIsEnabled(GL11.GL_BLEND);
			cullEnabled = GL11.glIsEnabled(GL11.GL_CULL_FACE);
			depthEnabled = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
			scissorEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
			stencilEnabled = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
			depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
			lastPolygonMode = GL11.glGetInteger(GL11.GL_POLYGON_MODE);
		}

		static GlStateGuard capture() {
			return new GlStateGuard();
		}

		void restore() {
			GL20.glUseProgram(lastProgram);
			GL13.glActiveTexture(lastActiveTexture);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, lastTexture);
			int texUnit = lastActiveTexture - GL13.GL_TEXTURE0;
			if (texUnit >= 0) {
				GL33.glBindSampler(texUnit, lastSampler);
			}
			GL30.glBindVertexArray(lastVao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, lastArrayBuffer);
			GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, lastElementBuffer);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, lastReadFbo);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, lastDrawFbo);
			GL20.glBlendEquationSeparate(lastBlendEqRgb, lastBlendEqAlpha);
			GL14.glBlendFuncSeparate(lastBlendSrcRgb, lastBlendDstRgb, lastBlendSrcAlpha, lastBlendDstAlpha);
			setCap(GL11.GL_BLEND, blendEnabled);
			setCap(GL11.GL_CULL_FACE, cullEnabled);
			setCap(GL11.GL_DEPTH_TEST, depthEnabled);
			setCap(GL11.GL_SCISSOR_TEST, scissorEnabled);
			setCap(GL11.GL_STENCIL_TEST, stencilEnabled);
			GL11.glDepthMask(depthMask);
			if (lastPolygonMode != 0) {
				GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, lastPolygonMode);
			}
			GL11.glViewport(lastViewport[0], lastViewport[1], lastViewport[2], lastViewport[3]);
			GL11.glScissor(lastScissorBox[0], lastScissorBox[1], lastScissorBox[2], lastScissorBox[3]);
		}

		private static void setCap(int cap, boolean enabled) {
			if (enabled) {
				GL11.glEnable(cap);
			} else {
				GL11.glDisable(cap);
			}
		}
	}
}
