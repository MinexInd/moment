package net.minex.moment.client.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.world.LevelLoadingScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.MomentClient;
import net.minex.moment.client.MomentHud;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.mixin.ChatScreenAccessor;
import net.minex.moment.rec.MomentFormat;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Captures and replays gameplay GUI open/close state (Inventory, Creative, Chests/Containers, Chat),
 * inventory slot clicks, live chat drafts, and mouse cursor movement in both Watch mode and Studio 1P POV.
 */
public final class ReplayGuiController {
	private static String lastCapturedScreenKind = "";
	private static String lastCapturedChatDraft = "";
	private static long lastCursorNanos;
	private static float lastCursorX = -1.0f;
	private static float lastCursorY = -1.0f;

	// Playback state
	private static final ThreadLocal<Integer> SUPPRESS_SCREEN_SWAP_DEPTH = ThreadLocal.withInitial(() -> 0);
	private static Screen syntheticScreen;
	private static Screen capturedContainerScreen;
	private static String activeReplayedKind = "";
	private static float replayCursorX = 0.5f;
	private static float replayCursorY = 0.5f;
	private static boolean hasReplayCursor;
	private static int lastAppliedSlotEventIdx = -1;
	private static int scanEventIdx = -1;
	private static double lastAppliedAbsMs = -1.0;
	private static String trackedDesiredScreen = "";
	private static String trackedChatDraft = null;
	private static MomentFormat.ClientEvent prevCursorEvt = null;
	private static MomentFormat.ClientEvent nextCursorEvt = null;

	private ReplayGuiController() {
	}

	public static void onReplayStart() {
		syntheticScreen = null;
		capturedContainerScreen = null;
		activeReplayedKind = "";
		replayCursorX = 0.5f;
		replayCursorY = 0.5f;
		hasReplayCursor = false;
		lastAppliedSlotEventIdx = -1;
		scanEventIdx = -1;
		lastAppliedAbsMs = -1.0;
		trackedDesiredScreen = "";
		trackedChatDraft = null;
		prevCursorEvt = null;
		nextCursorEvt = null;
	}

	public static void onReplayStop(MinecraftClient client) {
		if (client != null && ((syntheticScreen != null && client.currentScreen == syntheticScreen)
				|| (capturedContainerScreen != null && client.currentScreen == capturedContainerScreen)
				|| client.currentScreen instanceof DeathScreen)) {
			client.setScreen(null);
		}
		syntheticScreen = null;
		capturedContainerScreen = null;
		activeReplayedKind = "";
		hasReplayCursor = false;
		lastAppliedSlotEventIdx = -1;
		scanEventIdx = -1;
		lastAppliedAbsMs = -1.0;
		trackedDesiredScreen = "";
		trackedChatDraft = null;
		prevCursorEvt = null;
		nextCursorEvt = null;
	}

	public static void beginSuppressingScreenSwap() {
		SUPPRESS_SCREEN_SWAP_DEPTH.set(SUPPRESS_SCREEN_SWAP_DEPTH.get() + 1);
	}

	public static void endSuppressingScreenSwap() {
		int d = SUPPRESS_SCREEN_SWAP_DEPTH.get();
		SUPPRESS_SCREEN_SWAP_DEPTH.set(d <= 1 ? 0 : d - 1);
	}

	public static boolean isSuppressingScreenSwap() {
		return SUPPRESS_SCREEN_SWAP_DEPTH.get() > 0;
	}

	public static void captureContainerScreen(Screen screen) {
		if (screen instanceof HandledScreen<?>) {
			capturedContainerScreen = screen;
		}
	}

	public static void clearCapturedContainerScreen() {
		capturedContainerScreen = null;
	}

	public static String activeReplayedKind() {
		return activeReplayedKind;
	}

	public static String trackedDesiredScreen() {
		return trackedDesiredScreen;
	}

	/** Captures client-side screen opens/closes, chat typing, and normalized cursor positions during live play. */
	public static void captureFrame(MinecraftClient client) {
		if (ReplayManager.isActive() || client == null || client.world == null) {
			return;
		}
		if (client.currentScreen == null && lastCapturedScreenKind.isEmpty()) {
			return;
		}
		String kind = classifyScreen(client.currentScreen);
		if (!kind.equals(lastCapturedScreenKind)) {
			if (kind.isEmpty()) {
				ClientboundCapture.recordClientEvent(MomentFormat.EVT_SCREEN_CLOSE, 0, 0.0f, 0.0f, "");
			} else {
				ClientboundCapture.recordClientEvent(MomentFormat.EVT_SCREEN_OPEN, 0, 0.0f, 0.0f, kind);
			}
			lastCapturedScreenKind = kind;
			lastCapturedChatDraft = "";
			lastCursorX = -1.0f;
			lastCursorY = -1.0f;
		}

		if (client.currentScreen instanceof ChatScreen chat) {
			TextFieldWidget field = ((ChatScreenAccessor) chat).moment$getChatField();
			if (field != null) {
				String text = field.getText();
				if (!text.equals(lastCapturedChatDraft)) {
					lastCapturedChatDraft = text;
					ClientboundCapture.recordClientEvent(MomentFormat.EVT_CHAT_DRAFT, 0, 0.0f, 0.0f, text);
				}
			}
		}

		if (!kind.isEmpty() && client.getWindow() != null) {
			long now = System.nanoTime();
			int w = Math.max(1, client.getWindow().getWidth());
			int h = Math.max(1, client.getWindow().getHeight());
			float nx = Math.max(0.0f, Math.min(1.0f, (float) (client.mouse.getX() / w)));
			float ny = Math.max(0.0f, Math.min(1.0f, (float) (client.mouse.getY() / h)));
			int buttons = (client.mouse.wasLeftButtonClicked() ? 1 : 0)
					| (client.mouse.wasRightButtonClicked() ? 2 : 0)
					| (client.mouse.wasMiddleButtonClicked() ? 4 : 0);
			if (Math.abs(nx - lastCursorX) > 0.002f || Math.abs(ny - lastCursorY) > 0.002f
					|| now - lastCursorNanos >= 33_000_000L) {
				lastCursorNanos = now;
				lastCursorX = nx;
				lastCursorY = ny;
				ClientboundCapture.recordClientEvent(MomentFormat.EVT_CURSOR_MOVE, buttons, nx, ny, "");
			}
		}
	}

	public static boolean hasReplayCursor() {
		return hasReplayCursor;
	}

	public static int scaledCursorX(int screenWidth) {
		return Math.round(replayCursorX * screenWidth);
	}

	public static int scaledCursorY(int screenHeight) {
		return Math.round(replayCursorY * screenHeight);
	}

	public static boolean shouldShowHudAndGuis(MinecraftClient client) {
		if (!ReplayManager.isActive() || client == null) {
			return false;
		}
		if (!ReplayCameraController.isFirstPersonPov()) {
			return false;
		}
		if (ReplayExporter.isExporting()) {
			return ReplayExporter.shouldShowHudInExport();
		}
		ReplayProject project = ReplayManager.activeProject();
		if (project != null && !project.includeHudAndGuis()) {
			return false;
		}
		if (client.currentScreen instanceof ReplayEditorScreen) {
			return false;
		}
		return !(client.currentScreen instanceof GameMenuScreen)
				&& !(client.currentScreen instanceof RenderSettingsScreen)
				&& !(client.currentScreen instanceof ExportSettingsScreen)
				&& !(client.currentScreen instanceof ReplayListScreen)
				&& !(client.currentScreen instanceof MomentSettingsScreen);
	}

	/** True when Studio is open in 1st-person POV and Inventory & GUIs preview should render inside the viewport. */
	public static boolean shouldRenderEmbeddedInEditor(MinecraftClient client) {
		if (!ReplayManager.isActive() || client == null || ReplayExporter.isExporting()) {
			return false;
		}
		if (!(client.currentScreen instanceof ReplayEditorScreen)) {
			return false;
		}
		if (!ReplayCameraController.isFirstPersonPov()) {
			return false;
		}
		ReplayProject project = ReplayManager.activeProject();
		return project == null || project.includeHudAndGuis();
	}

	public static void closeIfNeeded(MinecraftClient client) {
		if (client != null && ((syntheticScreen != null && client.currentScreen == syntheticScreen)
				|| (capturedContainerScreen != null && client.currentScreen == capturedContainerScreen)
				|| isReplayedScreen(client.currentScreen))) {
			client.setScreen(null);
		}
		syntheticScreen = null;
		activeReplayedKind = "";
		hasReplayCursor = false;
	}

	public static boolean isReplayedScreen(Screen screen) {
		if (screen == null || !ReplayManager.isActive()) {
			return false;
		}
		if (screen instanceof GameMenuScreen
				|| screen instanceof ReplayEditorScreen
				|| screen instanceof RenderSettingsScreen
				|| screen instanceof ExportSettingsScreen
				|| screen instanceof ReplayListScreen
				|| screen instanceof MomentSettingsScreen
				|| screen instanceof TitleScreen
				|| screen instanceof DisconnectedScreen
				|| screen instanceof LevelLoadingScreen) {
			return false;
		}
		return screen == syntheticScreen
				|| screen == capturedContainerScreen
				|| screen instanceof InventoryScreen
				|| screen instanceof CreativeInventoryScreen
				|| screen instanceof HandledScreen<?>
				|| screen instanceof ChatScreen
				|| screen instanceof DeathScreen;
	}

	/**
	 * Monotonically applies all recorded {@code EVT_SLOT_CLICK} inventory mutations up to {@code absMs}
	 * in exact chronological order (interleaved with S2C container/slot packets during both seeks and live playback).
	 * Runs unconditionally regardless of camera mode or open editor so player inventory & hotbar stay instant and exact.
	 */
	public static void applyInventoryEventsUpTo(MinecraftClient client, ReplayPlayback playback, double absMs) {
		if (client == null || client.player == null || playback == null) {
			return;
		}
		List<MomentFormat.ClientEvent> events = playback.clientEvents();
		if (events == null || events.isEmpty()) {
			return;
		}
		while (lastAppliedSlotEventIdx + 1 < events.size()) {
			MomentFormat.ClientEvent evt = events.get(lastAppliedSlotEventIdx + 1);
			if (evt.tRelMs() > absMs) {
				break;
			}
			lastAppliedSlotEventIdx++;
			if (evt.type() == MomentFormat.EVT_SLOT_CLICK) {
				applySlotClick(client, evt);
			}
		}
	}

	/**
	 * Synchronizes inventory state (always), replayed Inventory/Creative/Chat/Handled screens,
	 * chat draft, and recorded mouse cursor at {@code replayTimeMs} in both Watch mode and Studio 1P POV.
	 */
	public static void applyAt(MinecraftClient client, ReplayPlayback playback, double replayTimeMs) {
		if (client == null || playback == null || client.player == null) {
			return;
		}
		List<MomentFormat.ClientEvent> events = playback.clientEvents();
		double absMs = playback.absoluteStreamMs(replayTimeMs);

		// Keep inventory state chronologically synchronized before camera/overlay gating.
		if (events != null && !events.isEmpty()) {
			applyInventoryEventsUpTo(client, playback, playback.safeInventoryEventCeilingMs(absMs));
		}

		if (client.currentScreen instanceof GameMenuScreen) {
			return;
		}

		boolean directShow = shouldShowHudAndGuis(client);
		boolean embeddedShow = shouldRenderEmbeddedInEditor(client);
		if (!directShow && !embeddedShow) {
			closeIfNeeded(client);
			lastAppliedAbsMs = absMs;
			return;
		}

		if (events != null && !events.isEmpty()) {
			boolean jump = lastAppliedAbsMs < 0.0 || absMs < lastAppliedAbsMs || Math.abs(absMs - lastAppliedAbsMs) > 500.0;
			lastAppliedAbsMs = absMs;

			if (jump) {
				int targetIdx = findEventIndexLe(events, absMs);
				trackedDesiredScreen = "";
				trackedChatDraft = null;
				prevCursorEvt = null;
				nextCursorEvt = null;
				for (int i = targetIdx; i >= 0; i--) {
					MomentFormat.ClientEvent evt = events.get(i);
					int type = evt.type();
					if (type == MomentFormat.EVT_CURSOR_MOVE && prevCursorEvt == null) {
						prevCursorEvt = evt;
					} else if (type == MomentFormat.EVT_CHAT_DRAFT && trackedChatDraft == null) {
						trackedChatDraft = evt.text() == null ? "" : evt.text();
					} else if (type == MomentFormat.EVT_SCREEN_CLOSE) {
						trackedDesiredScreen = "";
						if (trackedChatDraft == null) trackedChatDraft = "";
						break;
					} else if (type == MomentFormat.EVT_SCREEN_OPEN) {
						trackedDesiredScreen = evt.text() == null ? "" : evt.text();
						if (trackedChatDraft == null) trackedChatDraft = "";
						break;
					}
				}
				scanEventIdx = targetIdx;
			} else {
				while (scanEventIdx + 1 < events.size()) {
					MomentFormat.ClientEvent evt = events.get(scanEventIdx + 1);
					if (evt.tRelMs() > absMs) {
						break;
					}
					scanEventIdx++;
					int type = evt.type();
					if (type == MomentFormat.EVT_SCREEN_OPEN) {
						trackedDesiredScreen = evt.text() == null ? "" : evt.text();
						trackedChatDraft = "";
						nextCursorEvt = null;
					} else if (type == MomentFormat.EVT_SCREEN_CLOSE) {
						trackedDesiredScreen = "";
						trackedChatDraft = "";
						nextCursorEvt = null;
						capturedContainerScreen = null;
					} else if (type == MomentFormat.EVT_CURSOR_MOVE) {
						prevCursorEvt = evt;
						if (nextCursorEvt == evt) {
							nextCursorEvt = null;
						}
					} else if (type == MomentFormat.EVT_CHAT_DRAFT) {
						trackedChatDraft = evt.text() == null ? "" : evt.text();
					}
				}
			}

			if (!trackedDesiredScreen.isEmpty() && (nextCursorEvt == null || nextCursorEvt.tRelMs() <= absMs)) {
				nextCursorEvt = null;
				for (int i = scanEventIdx + 1; i < events.size(); i++) {
					MomentFormat.ClientEvent evt = events.get(i);
					int type = evt.type();
					if (type == MomentFormat.EVT_SCREEN_CLOSE || type == MomentFormat.EVT_SCREEN_OPEN) {
						break;
					}
					if (type == MomentFormat.EVT_CURSOR_MOVE) {
						nextCursorEvt = evt;
						break;
					}
				}
			}
		} else {
			lastAppliedAbsMs = absMs;
		}

		String desiredScreen = trackedDesiredScreen;
		String latestChatDraft = trackedChatDraft;
		MomentFormat.ClientEvent prevCursor = prevCursorEvt;
		MomentFormat.ClientEvent nextCursor = nextCursorEvt;

		if (embeddedShow) {
			syncEmbeddedScreen(client, desiredScreen, latestChatDraft);
		} else if (directShow) {
			syncDirectScreen(client, desiredScreen, latestChatDraft);
		}

		if (prevCursor != null) {
			boolean anyActiveScreen = !desiredScreen.isEmpty()
					|| capturedContainerScreen != null
					|| isReplayedScreen(client.currentScreen);
			hasReplayCursor = anyActiveScreen;
			if (nextCursor != null && nextCursor.tRelMs() > prevCursor.tRelMs()) {
				double u = (absMs - prevCursor.tRelMs()) / (double) (nextCursor.tRelMs() - prevCursor.tRelMs());
				u = Math.max(0.0, Math.min(1.0, u));
				replayCursorX = (float) (prevCursor.floatA() + (nextCursor.floatA() - prevCursor.floatA()) * u);
				replayCursorY = (float) (prevCursor.floatB() + (nextCursor.floatB() - prevCursor.floatB()) * u);
			} else {
				replayCursorX = prevCursor.floatA();
				replayCursorY = prevCursor.floatB();
			}
		} else {
			hasReplayCursor = false;
		}
	}

	private static void syncDirectScreen(MinecraftClient client, String desiredScreen, String latestChatDraft) {
		if (!desiredScreen.equals(activeReplayedKind)
				|| (!desiredScreen.isEmpty() && client.currentScreen == null)) {
			activeReplayedKind = desiredScreen;
			if (desiredScreen.isEmpty()) {
				if ((syntheticScreen != null && client.currentScreen == syntheticScreen)
						|| (capturedContainerScreen != null && client.currentScreen == capturedContainerScreen)
						|| client.currentScreen instanceof HandledScreen<?>
						|| client.currentScreen instanceof DeathScreen) {
					client.setScreen(null);
				}
				syntheticScreen = null;
				capturedContainerScreen = null;
			} else if ("death".equals(desiredScreen) && client.currentScreen instanceof DeathScreen) {
				// Keep vanilla's packet-opened DeathScreen so the recorded death message and score stay intact.
				syntheticScreen = null;
			} else if (client.currentScreen == null
					|| client.currentScreen == syntheticScreen
					|| client.currentScreen == capturedContainerScreen
					|| client.currentScreen instanceof DeathScreen) {
				Screen next = createReplayedScreen(client, desiredScreen, latestChatDraft);
				if (next != null) {
					syntheticScreen = (next == capturedContainerScreen) ? null : next;
					client.setScreen(next);
				}
			}
		}

		if (client.currentScreen instanceof ChatScreen chat && latestChatDraft != null) {
			syncChatField(chat, latestChatDraft);
		}
	}

	private static void syncEmbeddedScreen(MinecraftClient client, String desiredScreen, String latestChatDraft) {
		if (!desiredScreen.equals(activeReplayedKind) || (!desiredScreen.isEmpty() && syntheticScreen == null && capturedContainerScreen == null)) {
			activeReplayedKind = desiredScreen;
			if (desiredScreen.isEmpty()) {
				syntheticScreen = null;
				capturedContainerScreen = null;
			} else {
				Screen next = createReplayedScreen(client, desiredScreen, latestChatDraft);
				syntheticScreen = (next == capturedContainerScreen) ? null : next;
			}
		}

		Screen embedded = activeEmbeddedScreen();
		if (embedded instanceof ChatScreen chat && latestChatDraft != null) {
			syncChatField(chat, latestChatDraft);
		}
	}

	private static Screen activeEmbeddedScreen() {
		if ("container".equals(activeReplayedKind) && capturedContainerScreen != null) {
			return capturedContainerScreen;
		}
		if (syntheticScreen != null) {
			return syntheticScreen;
		}
		return capturedContainerScreen;
	}

	private static Screen createReplayedScreen(MinecraftClient client, String kind, String chatDraft) {
		if ("creative".equals(kind)) {
			try {
				if (client.player != null && client.player.networkHandler != null) {
					return new CreativeInventoryScreen(
							client.player,
							client.player.networkHandler.getEnabledFeatures(),
							client.options.getOperatorItemsTab().getValue());
				}
			} catch (Throwable ignored) {
				// Fallback to survival inventory screen if creative features are unavailable
			}
			return new InventoryScreen(client.player);
		}
		if ("inventory".equals(kind)) {
			return new InventoryScreen(client.player);
		}
		if ("chat".equals(kind)) {
			return new ChatScreen(chatDraft == null ? "" : chatDraft, false);
		}
		if ("death".equals(kind)) {
			boolean hardcore = client.world != null && client.world.getLevelProperties().isHardcore();
			return new DeathScreen(net.minecraft.text.Text.empty(), hardcore, client.player);
		}
		if ("container".equals(kind) && capturedContainerScreen != null) {
			return capturedContainerScreen;
		}
		return null;
	}

	private static void syncChatField(ChatScreen chat, String latestChatDraft) {
		TextFieldWidget field = ((ChatScreenAccessor) chat).moment$getChatField();
		if (field != null && !latestChatDraft.equals(field.getText())) {
			field.setText(latestChatDraft);
			field.setCursorToEnd(false);
		}
	}

	/**
	 * Renders the currently open recorded screen (Inventory, Creative, Chest/Container, or Chat input)
	 * clipped cleanly inside {@link ReplayEditorScreen}'s 3D viewport when spectating 1st-person POV.
	 */
	public static void renderEmbeddedInEditor(
			DrawContext context, MinecraftClient client, int vpX, int vpY, int vpW, int vpH, float deltaTicks) {
		if (!shouldRenderEmbeddedInEditor(client) || vpW < 64 || vpH < 64) {
			return;
		}
		Screen embedded = activeEmbeddedScreen();
		if (embedded == null) {
			return;
		}
		if (embedded.width != vpW || embedded.height != vpH) {
			try {
				embedded.init(vpW, vpH);
				if (embedded instanceof ChatScreen chat && trackedChatDraft != null) {
					syncChatField(chat, trackedChatDraft);
				}
			} catch (Throwable ignored) {
				return;
			}
		}
		int mx = hasReplayCursor ? scaledCursorX(vpW) : vpW / 2;
		int my = hasReplayCursor ? scaledCursorY(vpH) : vpH / 2;
		context.enableScissor(vpX, vpY, vpX + vpW, vpY + vpH);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(vpX, vpY);
		try {
			embedded.renderBackground(context, mx, my, deltaTicks);
			embedded.render(context, mx, my, deltaTicks);
			if (hasReplayCursor) {
				drawCursorAt(context, mx, my);
			}
		} catch (Throwable ignored) {
			// Never disrupt Studio UI rendering if a container screen requires live server state
		} finally {
			context.getMatrices().popMatrix();
			context.disableScissor();
		}
	}

	/**
	 * Routes viewer playback/navigation hotkeys while a read-only replayed GUI screen is open in Watch mode
	 * so ESC/M/V/Space/J/O/F10 always remain responsive without letting the viewer edit the replayed screen.
	 */
	public static void handleReplayedScreenKey(MinecraftClient client, int keyCode) {
		if (client == null || !ReplayManager.isActive() || ReplayExporter.isExporting()) {
			return;
		}
		ReplayPlayback playback = ReplayManager.active();
		if (playback == null) {
			return;
		}
		switch (keyCode) {
			case GLFW.GLFW_KEY_ESCAPE -> client.setScreen(new GameMenuScreen(true));
			case GLFW.GLFW_KEY_M -> MomentClient.openStudioEditor(client);
			case GLFW.GLFW_KEY_V -> {
				ReplayCameraController.toggleSpectatePov(client);
				MomentHud.pushToast("Camera Mode", ReplayCameraController.mode().fallback(), 0xFF3B82F6);
			}
			case GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_J -> playback.togglePaused();
			case GLFW.GLFW_KEY_O -> MomentClient.cycleReplaySpeed(playback);
			case GLFW.GLFW_KEY_F10 -> client.setScreen(new ReplayListScreen(null));
			default -> {
				// Swallow all other gameplay/GUI keys so replayed screens remain strictly read-only.
			}
		}
	}

	private static int findEventIndexLe(List<MomentFormat.ClientEvent> events, double absMs) {
		int lo = 0;
		int hi = events.size() - 1;
		int best = -1;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			if (events.get(mid).tRelMs() <= absMs) {
				best = mid;
				lo = mid + 1;
			} else {
				hi = mid - 1;
			}
		}
		return best;
	}

	private static void applySlotClick(MinecraftClient client, MomentFormat.ClientEvent evt) {
		if (client.player == null) {
			return;
		}
		int targetSyncId = parseSyncId(evt.text());
		ScreenHandler handler;
		if (targetSyncId == 0) {
			handler = client.player.playerScreenHandler;
		} else if (client.player.currentScreenHandler != null
				&& client.player.currentScreenHandler.syncId == targetSyncId) {
			handler = client.player.currentScreenHandler;
		} else {
			return;
		}
		if (handler == null) {
			return;
		}
		try {
			SlotActionType[] types = SlotActionType.values();
			int typeIdx = Math.max(0, Math.min(types.length - 1, Math.round(evt.floatB())));
			int button = Math.round(evt.floatA());
			handler.onSlotClick(evt.intArg(), button, types[typeIdx], client.player);
		} catch (Throwable ignored) {
			// Guard against mismatched container syncIds across seeks/cuts
		}
	}

	public static int parseSyncId(String raw) {
		if (raw == null || raw.isEmpty()) {
			return 0;
		}
		try {
			return Integer.parseInt(raw);
		} catch (NumberFormatException ignored) {
			return 0;
		}
	}

	/** Draws a crisp pointer cursor on top of replayed GUI screens. */
	public static void renderRecordedCursor(DrawContext context) {
		if (!hasReplayCursor) {
			return;
		}
		int x = Math.round(replayCursorX * context.getScaledWindowWidth());
		int y = Math.round(replayCursorY * context.getScaledWindowHeight());
		drawCursorAt(context, x, y);
	}

	private static void drawCursorAt(DrawContext context, int x, int y) {
		int[] widths = {1, 2, 3, 4, 5, 6, 7, 4, 2, 2};
		for (int dy = 0; dy < widths.length; dy++) {
			int w = widths[dy];
			context.fill(x - 1, y + dy - 1, x + w + 1, y + dy + 2, 0xFF000000);
		}
		for (int dy = 0; dy < widths.length; dy++) {
			int w = widths[dy];
			context.fill(x, y + dy, x + w, y + dy + 1, 0xFFFFFFFF);
		}
	}

	private static String classifyScreen(Screen screen) {
		if (screen == null
				|| screen instanceof GameMenuScreen
				|| screen instanceof TitleScreen
				|| screen instanceof LevelLoadingScreen
				|| screen instanceof DisconnectedScreen) {
			return "";
		}
		String pkg = screen.getClass().getPackageName();
		if (pkg.startsWith("net.minex.moment")) {
			return "";
		}
		if (screen instanceof CreativeInventoryScreen) {
			return "creative";
		}
		if (screen instanceof InventoryScreen) {
			return "inventory";
		}
		if (screen instanceof ChatScreen) {
			return "chat";
		}
		if (screen instanceof DeathScreen) {
			return "death";
		}
		if (screen instanceof HandledScreen<?>) {
			return "container";
		}
		return "other";
	}
}
