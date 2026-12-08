package net.minex.moment.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minex.moment.capture.CaptureConfig;
import net.minex.moment.capture.CaptureContextProvider;
import net.minex.moment.capture.CaptureHealth;
import net.minex.moment.capture.CaptureSession;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.CameraMode;
import net.minex.moment.client.replay.RenderSettingsScreen;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayEditorScreen;
import net.minex.moment.client.replay.ReplayGuiController;
import net.minex.moment.client.replay.ReplayListScreen;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayback;
import net.minex.moment.client.replay.ReplayPlayerController;
import net.minex.moment.client.replay.ReplayProject;
import net.minex.moment.client.replay.MomentSettingsScreen;
import net.minex.moment.client.ui.widget.StudioButton;
import net.minex.moment.replay.ReplayProof;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class MomentClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final boolean SELF_TEST = System.getenv("MOMENT_SELFTEST") != null;

	public enum HudPosition {
		TOP_RIGHT("Top-Right"),
		TOP_LEFT("Top-Left"),
		HIDDEN("Hidden");

		private final String label;

		HudPosition(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}

		public HudPosition next() {
			HudPosition[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	public record MomentSettings(
			boolean autoRecord,
			boolean shadowMode,
			int shadowDurationSec,
			HudPosition hudPosition) {
		public static final MomentSettings DEFAULT = new MomentSettings(true, true, 60, HudPosition.TOP_RIGHT);

		public MomentSettings {
			shadowDurationSec = Math.max(15, Math.min(600, shadowDurationSec));
			hudPosition = hudPosition == null ? HudPosition.TOP_RIGHT : hudPosition;
		}

		public CaptureConfig toCaptureConfig() {
			return new CaptureConfig(autoRecord, shadowMode, shadowDurationSec, 0L);
		}
	}

	private static long selfTestStart;
	private static String lastDimension = "";
	private static MomentSettings settings = MomentSettings.DEFAULT;
	private static KeyBinding recordKey;
	private static boolean shiftHeldPrevTick;

	public static MomentSettings settings() {
		return settings;
	}

	/** Returns the localized label of the primary Start/Stop Recording key (e.g. "F7"). */
	public static String recordKeyLabel() {
		if (recordKey == null || recordKey.isUnbound()) {
			return "Shift+R";
		}
		String label = recordKey.getBoundKeyLocalizedText().getString();
		return (label == null || label.isBlank()) ? "F7" : label;
	}

	public static void updateSettings(MomentSettings updated) {
		if (updated == null) {
			return;
		}
		settings = updated;
		ClientboundCapture.setConfig(updated.toCaptureConfig());
		saveSettings();
	}

	@Override
	public void onInitializeClient() {
		loadSettings();
		ClientboundCapture.setConfig(settings.toCaptureConfig());
		ClientboundCapture.setContextProvider(() -> currentContext(MinecraftClient.getInstance()));
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			ReplayManager.restoreOnShutdown(client);
			ClientboundCapture.onClientStopping();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			if (!ReplayManager.isActive()) {
				ClientboundCapture.onWorldDisconnect();
			}
		});
		Util.getIoWorkerExecutor().execute(ClientboundCapture::recoverOrphanedRecordingsOnce);

		recordKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, KeyBinding.Category.MISC));
		KeyBinding bookmarkKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.bookmark", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F8, KeyBinding.Category.MISC));
		KeyBinding shadowClipKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.shadow_clip", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F9, KeyBinding.Category.MISC));
		KeyBinding libraryKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.replays", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F10, KeyBinding.Category.MISC));
		KeyBinding recordChordKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.toggle_shift", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, KeyBinding.Category.MISC));
		KeyBinding editorKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.replay_editor", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, KeyBinding.Category.MISC));
		KeyBinding freecamKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.camera_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, KeyBinding.Category.MISC));
		KeyBinding pauseKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.replay_pause", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, KeyBinding.Category.MISC));
		KeyBinding speedKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.replay_speed", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O, KeyBinding.Category.MISC));
		KeyBinding rollLeftKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.roll_left", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KeyBinding.Category.MISC));
		KeyBinding rollRightKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.roll_right", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KeyBinding.Category.MISC));
		KeyBinding rollResetKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.moment.roll_reset", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KeyBinding.Category.MISC));
		ReplayCameraController.registerRollKeys(rollLeftKey, rollRightKey, rollResetKey);

		ClientboundCapture.addListener(new ClientboundCapture.Listener() {
			@Override
			public void onRecordingStarted(Path file) {
				MomentHud.pushToast("Recording Started", "Press " + recordKeyLabel() + " to stop & save", 0xFFFF5555);
			}

			@Override
			public void onClipSaving(long durationMs) {
				MomentHud.pushToast("Saving Clip...", clock(durationMs) + " captured", 0xFF38BDF8);
			}

			@Override
			public void onClipDiscarded(long durationMs, boolean noPlayFrames) {
				if (noPlayFrames) {
					MomentHud.pushToast("Recording Stopped", "World is still loading — nothing captured", 0xFFFFB454);
				} else {
					MomentHud.pushToast("Clip Too Short", "Record at least 0.5s to save a clip", 0xFFFFB454);
				}
			}

			@Override
			public void onRecordingSaved(Path file) {
				CaptureSession session = ClientboundCapture.active();
				if (session != null && !session.isClosed()) {
					MomentHud.pushToast("Clip Saved — Ready for Next",
							file.getFileName().toString(), 0xFF3B82F6);
				} else {
					MomentHud.pushToast("Replay Saved", file.getFileName().toString(), 0xFF3B82F6);
				}
			}

			@Override
			public void onShadowClipSaved(Path file, long startMs, long endMs) {
				long sec = Math.max(1L, (endMs - startMs) / 1000L);
				MomentHud.pushToast("Instant Clip Saved (" + sec + "s)", "Open Moment Studio (F10) to edit", 0xFF3B82F6);
			}

			@Override
			public void onBookmarkAdded(long tRelMs, String label) {
				MomentHud.pushToast("Bookmark Dropped", label + " @ " + clock(tRelMs), 0xFFF59E0B);
			}

			@Override
			public void onBackpressure(int queueFillPercent, long droppedFrames) {
				MomentHud.pushToast("Capture Backpressure",
						"Queue " + queueFillPercent + "%, dropped " + droppedFrames, 0xFFEF4444);
			}

			@Override
			public void onCaptureError(String title, String detail) {
				MomentHud.pushToast(title, detail, 0xFFEF4444);
			}
		});

		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			trackDimensionChange(client);
			boolean shiftHeldNow = client.isShiftPressed();
			boolean shiftChordActive = shiftHeldNow || shiftHeldPrevTick;
			shiftHeldPrevTick = shiftHeldNow;

			while (libraryKey.wasPressed()) {
				openLibrary(client);
			}
			while (recordKey.wasPressed()) {
				toggleRecording(client);
			}
			while (bookmarkKey.wasPressed()) {
				triggerBookmark(client);
			}
			while (shadowClipKey.wasPressed()) {
				triggerShadowClip(client);
			}
			while (recordChordKey.wasPressed()) {
				if (shiftChordActive) {
					toggleRecording(client);
				}
			}
			while (editorKey.wasPressed()) {
				if (ReplayManager.isActive() && !ReplayExporter.isExporting()) {
					if (client.currentScreen instanceof ReplayEditorScreen) {
						client.setScreen(null);
					} else if (client.currentScreen == null) {
						ReplayProject activeProj = ReplayManager.activeProject();
						ReplayPlayback pb = ReplayManager.active();
						if (activeProj != null && activeProj.isNamedProject()) {
							client.setScreen(new ReplayEditorScreen());
						} else if (pb != null) {
							String base = pb.header() != null && pb.header().worldName() != null && !pb.header().worldName().isBlank()
									? pb.header().worldName()
									: pb.fileName().replaceFirst("\\.(moment|mrec)$", "");
							client.setScreen(new ReplayListScreen.CreateProjectScreen(
									null, pb.file(), ReplayManager.activeReplayId(), base + " Edit",
									pb.durationMs(), pb.clipOriginMs(), pb.clipEndMs(), base));
						}
					}
				}
			}
			while (freecamKey.wasPressed()) {
				ReplayPlayback playback = ReplayManager.active();
				if (playback != null && !ReplayExporter.isExporting()) {
					if (client.isShiftPressed()) {
						ReplayCameraController.cycleMode(client);
					} else {
						ReplayCameraController.toggleSpectatePov(client);
					}
					MomentHud.pushToast("Camera Mode", ReplayCameraController.mode().fallback(), 0xFF3B82F6);
				}
			}
			while (pauseKey.wasPressed()) {
				ReplayPlayback playback = ReplayManager.active();
				if (playback != null && !ReplayExporter.isExporting()) {
					playback.togglePaused();
				}
			}
			while (speedKey.wasPressed()) {
				ReplayPlayback playback = ReplayManager.active();
				if (playback != null && !ReplayExporter.isExporting()) {
					playback.setSpeed(nextSpeed(playback.speed()));
				}
			}
			ReplayManager.tick(client);
			if (SELF_TEST) {
				selfTest(client);
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!ReplayManager.isActive()) {
				ReplayPlayerController.captureTickPose(client);
			}
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen || screen instanceof GameMenuScreen) {
				Screens.getButtons(screen).add(new StudioButton(scaledWidth - 114, 8, 106, 20,
						Text.translatable("moment.replays"), StudioButton.Style.PRIMARY,
						() -> client.setScreen(new ReplayListScreen(screen))));
			}
			if (screen instanceof GameMenuScreen) {
				addGameMenuControls(client, screen, scaledWidth);
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommandManager.literal("moment")
						.then(ClientCommandManager.literal("play")
								.executes(ctx -> {
									ReplayManager.playLatest(MinecraftClient.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("stop")
								.executes(ctx -> {
									ReplayManager.stop(MinecraftClient.getInstance(), true);
									return 1;
								}))
						.then(ClientCommandManager.literal("verify")
								.executes(ctx -> {
									verifyLatestRecording(MinecraftClient.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("shadow")
								.executes(ctx -> {
									triggerShadowClip(MinecraftClient.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("bookmark")
								.executes(ctx -> {
									triggerBookmark(MinecraftClient.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("record")
								.executes(ctx -> {
									toggleRecording(MinecraftClient.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("export")
								.executes(ctx -> {
									MinecraftClient client = MinecraftClient.getInstance();
									Path file = ReplayManager.activeFile() != null
											? ReplayManager.activeFile() : ReplayManager.latestPlayableFile();
									if (file == null) {
										client.inGameHud.getChatHud().addMessage(Text.translatable("moment.export.nothing"));
									} else {
										ReplayExporter.start(client, file);
									}
									return 1;
								}))));

		HudRenderCallback.EVENT.register(MomentHud::render);
	}

	private static void trackDimensionChange(MinecraftClient client) {
		if (client.world == null) {
			lastDimension = "";
			return;
		}
		String dim = client.world.getRegistryKey().getValue().toString();
		if (!dim.equals(lastDimension)) {
			if (!lastDimension.isEmpty() && !ReplayManager.isActive()) {
				ClientboundCapture.onDimensionChanged(dim);
			}
			lastDimension = dim;
		}
	}

	private static CaptureContextProvider.Context currentContext(MinecraftClient client) {
		if (client == null) {
			return new CaptureContextProvider.Context("session", "unknown", "unknown", "");
		}
		String serverName = "Singleplayer";
		String worldName = "unknown";
		IntegratedServer integrated = client.getServer();
		if (integrated != null) {
			worldName = integrated.getSaveProperties().getLevelName();
			serverName = worldName;
		} else {
			ServerInfo entry = client.getCurrentServerEntry();
			if (entry != null) {
				serverName = entry.name != null && !entry.name.isBlank() ? entry.name : entry.address;
				worldName = serverName;
			}
		}
		String dimension = client.world != null
				? client.world.getRegistryKey().getValue().toString()
				: "unknown";
		String playerName = client.getSession() != null ? client.getSession().getUsername() : "";
		return new CaptureContextProvider.Context(serverName, worldName, dimension, playerName);
	}

	private static Path captureConfigFile() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("capture-config.json");
	}

	private static void loadSettings() {
		Path file = captureConfigFile();
		if (!Files.isRegularFile(file)) {
			settings = MomentSettings.DEFAULT;
			return;
		}
		try {
			MomentSettings loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), MomentSettings.class);
			if (loaded == null) {
				settings = MomentSettings.DEFAULT;
			} else {
				settings = new MomentSettings(
						loaded.autoRecord(),
						loaded.shadowMode(),
						loaded.shadowDurationSec() <= 0 ? 60 : loaded.shadowDurationSec(),
						loaded.hudPosition());
			}
		} catch (Exception e) {
			LOGGER.warn("could not read capture config {}", file, e);
			settings = MomentSettings.DEFAULT;
		}
	}

	private static void saveSettings() {
		Path file = captureConfigFile();
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(settings), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.error("could not save capture config {}", file, e);
		}
	}

	private static void addGameMenuControls(MinecraftClient client, Screen screen, int width) {
		int x = width - 114;
		int y = 32;
		int w = 106;

		if (ReplayExporter.isRunning()) {
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable("moment.menu.cancel_export"), StudioButton.Style.DANGER, () -> {
						ReplayExporter.cancel(client);
						client.setScreen(null);
					}));
			y += 24;
		}
		ReplayPlayback playback = ReplayManager.active();
		if (playback != null) {
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatableWithFallback("moment.menu.open_editor", "Open Studio Editor"),
					StudioButton.Style.DEFAULT, () -> client.setScreen(new ReplayEditorScreen())));
			y += 24;
			StudioButton[] camBtn = new StudioButton[1];
			camBtn[0] = new StudioButton(x, y, w, 20,
					Text.literal("Camera: " + ReplayCameraController.mode().fallback()),
					StudioButton.Style.DEFAULT, () -> {
						ReplayCameraController.cycleMode(client);
						camBtn[0].setMessage(Text.literal("Camera: " + ReplayCameraController.mode().fallback()));
					});
			Screens.getButtons(screen).add(camBtn[0]);
			y += 24;
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable(playback.isPaused() ? "moment.menu.resume_replay" : "moment.menu.pause_replay"),
					StudioButton.Style.DEFAULT, () -> {
						playback.togglePaused();
						client.setScreen(null);
					}));
			y += 24;
			StudioButton[] speedBtn = new StudioButton[1];
			speedBtn[0] = new StudioButton(x, y, w, 20, speedLabel(playback.speed()),
					StudioButton.Style.DEFAULT, () -> {
						playback.setSpeed(nextSpeed(playback.speed()));
						speedBtn[0].setMessage(speedLabel(playback.speed()));
					});
			Screens.getButtons(screen).add(speedBtn[0]);
			y += 24;
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable("moment.replays.render"), StudioButton.Style.DEFAULT,
					() -> client.setScreen(new RenderSettingsScreen(screen,
							ReplayManager.activeFile(), ReplayManager.activeReplayId(), playback.clockMs()))));
			y += 24;
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable("moment.replays.export"), StudioButton.Style.DEFAULT, () -> {
						ReplayProject project = ReplayManager.activeProject();
						long dur = playback.durationMs();
						client.setScreen(new ExportSettingsScreen(screen, ReplayManager.activeFile(), dur, project));
					}));
			y += 24;
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable("moment.menu.restart_replay"), StudioButton.Style.SUBTLE, () -> {
						ReplayManager.restart(client);
						client.setScreen(null);
					}));
			y += 24;
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable("moment.menu.exit_replay"), StudioButton.Style.DANGER, () -> {
						ReplayManager.stop(client, true);
						client.setScreen(new TitleScreen());
					}));
			y += 24;
			Screens.getButtons(screen).add(new TimelineSlider(x, y, w, 20, playback));
			return;
		}

		CaptureSession session = ClientboundCapture.active();
		boolean sessionAlive = session != null && !session.isClosed();
		boolean recording = sessionAlive && session.isRecordingActive();
		if (!recording) {
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.translatable("moment.menu.start_recording"), StudioButton.Style.PRIMARY, () -> {
						toggleRecording(client);
						client.setScreen(null);
					}));
			y += 24;
			if (sessionAlive && settings.shadowMode()) {
				Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
						Text.literal("Save Clip (" + settings.shadowDurationSec() + "s)"),
						StudioButton.Style.DEFAULT, () -> {
							triggerShadowClip(client);
							client.setScreen(null);
						}));
				y += 24;
			}
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.literal("Settings"), StudioButton.Style.SUBTLE,
					() -> client.setScreen(new MomentSettingsScreen(screen))));
			return;
		}

		Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
				Text.translatable("moment.menu.finish_recording"), StudioButton.Style.PRIMARY, () -> {
					toggleRecording(client);
					client.setScreen(null);
				}));
		y += 24;
		Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
				Text.translatable(session.isPaused() ? "moment.menu.resume_recording" : "moment.menu.pause_recording"),
				StudioButton.Style.DEFAULT, () -> {
					boolean nextPaused = !session.isPaused();
					session.setPaused(nextPaused);
					MomentHud.pushToast(
							nextPaused ? "Recording Paused" : "Recording Resumed",
							nextPaused ? "Open Pause menu to resume" : "Capturing gameplay",
							nextPaused ? 0xFFFFB454 : 0xFFFF5555);
					client.setScreen(null);
				}));
		y += 24;
		Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
				Text.translatableWithFallback("moment.menu.bookmark", "Drop Bookmark"),
				StudioButton.Style.DEFAULT, () -> {
					triggerBookmark(client);
					client.setScreen(null);
				}));
		y += 24;
		if (settings.shadowMode()) {
			Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
					Text.literal("Save Clip (" + settings.shadowDurationSec() + "s)"),
					StudioButton.Style.DEFAULT, () -> {
						triggerShadowClip(client);
						client.setScreen(null);
					}));
			y += 24;
		}
		Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
				Text.literal("Settings"), StudioButton.Style.SUBTLE,
				() -> client.setScreen(new MomentSettingsScreen(screen))));
		y += 24;
		Screens.getButtons(screen).add(new StudioButton(x, y, w, 20,
				Text.translatable("moment.menu.cancel_recording"), StudioButton.Style.DANGER, () ->
						client.setScreen(new ConfirmScreen(confirmed -> {
							if (confirmed) {
								if (ClientboundCapture.cancelActiveClip()) {
									MomentHud.pushToast("Recording Cancelled",
											"Ready for a new recording (" + recordKeyLabel() + ")", 0xFFFF5555);
								} else {
									MomentHud.pushToast("No Active Recording", "", 0xFFFFB454);
								}
								client.setScreen(null);
							} else {
								client.setScreen(screen);
							}
						}, Text.translatable("moment.confirm_cancel.title"),
								Text.translatable("moment.confirm_cancel.message")))));
	}

	private static final class TimelineSlider extends SliderWidget {
		private final ReplayPlayback playback;
		private long targetMs;

		TimelineSlider(int x, int y, int width, int height, ReplayPlayback playback) {
			super(x, y, width, height, Text.empty(), playback.durationMs() <= 0 ? 0
					: Math.min(1.0, playback.clockMs() / (double) playback.durationMs()));
			this.playback = playback;
			this.targetMs = playback.clockMs();
			updateMessage();
		}

		@Override
		public void renderWidget(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
			if (playback.durationMs() > 0 && !sliderFocused) {
				value = Math.min(1.0, playback.clockMs() / (double) playback.durationMs());
			}
			updateMessage();
			net.minex.moment.client.ui.core.Palette p = net.minex.moment.client.ui.core.Theme.p();
			int sx = getX();
			int sy = getY();
			int sw = getWidth();
			int sh = getHeight();
			int border = this.isHovered() ? p.borderStrong() : p.border();
			net.minex.moment.client.ui.StudioDraw.drawControl(context, sx, sy, sw, sh, p.surface1(), border);
			int fillW = Math.max(0, Math.round((sw - 4) * (float) this.value));
			if (fillW > 0) {
				net.minex.moment.client.ui.StudioDraw.drawRoundedRect(
						context, sx + 2, sy + 2, fillW, sh - 4, 2, p.accentSoft());
			}
			int kx = sx + 2 + Math.max(0, Math.min(sw - 6, fillW - 1));
			net.minex.moment.client.ui.StudioDraw.drawRoundedRect(
					context, kx, sy + 3, 2, sh - 6, 1, p.accent());
			net.minecraft.client.font.TextRenderer font = MinecraftClient.getInstance().textRenderer;
			String txt = getMessage().getString();
			int tx = sx + Math.max(2, (sw - font.getWidth(txt)) / 2);
			int ty = sy + (sh - font.fontHeight) / 2 + 1;
			net.minex.moment.client.ui.StudioDraw.drawText(context, font, txt, tx, ty, p.text());
		}

		@Override
		protected void updateMessage() {
			long duration = playback.durationMs();
			long at = Math.round(value * duration);
			setMessage(Text.translatable("moment.menu.timeline", clock(at), clock(duration)));
		}

		@Override
		protected void applyValue() {
			targetMs = Math.round(value * playback.durationMs());
		}

		@Override
		public void onRelease(Click click) {
			super.onRelease(click);
			if (Math.abs(targetMs - playback.clockMs()) > 400) {
				ReplayManager.seek(MinecraftClient.getInstance(), targetMs);
			}
		}
	}

	private static String clock(long millis) {
		long totalSeconds = Math.max(0, millis) / 1000L;
		long hours = totalSeconds / 3600L;
		long minutes = totalSeconds % 3600L / 60L;
		long seconds = totalSeconds % 60L;
		if (hours > 0) {
			return String.format("%d:%02d:%02d", hours, minutes, seconds);
		}
		return String.format("%02d:%02d", minutes, seconds);
	}

	private static Text speedLabel(float speed) {
		String value = speed == Math.round(speed) ? String.valueOf((int) speed) : String.valueOf(speed);
		return Text.translatable("moment.menu.speed", value);
	}

	private static float nextSpeed(float current) {
		float[] values = {0.1f, 0.25f, 0.5f, 1.0f, 2.0f, 4.0f, 8.0f};
		for (float value : values) {
			if (current < value - 0.001f) {
				return value;
			}
		}
		return values[0];
	}

	private static void openLibrary(MinecraftClient client) {
		if (!(client.currentScreen instanceof ReplayListScreen)) {
			client.setScreen(new ReplayListScreen(client.currentScreen));
		}
	}

	private static void toggleRecording(MinecraftClient client) {
		if (ReplayManager.isActive()) {
			MomentHud.pushToast("Cannot Record in Replay", "Exit replay first to record", 0xFFFFB454);
			announce(client, Text.translatable("moment.record.blocked"));
			return;
		}
		CaptureSession session = ClientboundCapture.active();
		if (session != null && !session.isClosed()) {
			ClientboundCapture.toggleAsync().whenComplete((path, err) -> {
				if (err != null) {
					LOGGER.error("toggle recording failed", err);
				}
			});
			return;
		}
		if (client.world != null) {
			LOGGER.warn("Start/Stop recording triggered in-world with no active CaptureSession (networkHandler={})",
					client.getNetworkHandler() != null);
			MomentHud.pushToast("Capture Not Ready", "Rejoin world to initialize recording", 0xFFFFB454);
			return;
		}
		boolean nextAuto = !settings.autoRecord();
		updateSettings(new MomentSettings(
				nextAuto, settings.shadowMode(), settings.shadowDurationSec(), settings.hudPosition()));
		MomentHud.pushToast(
				nextAuto ? "Auto-Record: ON" : "Auto-Record: OFF",
				nextAuto ? "Worlds will record automatically" : "Press " + recordKeyLabel() + " in-world to record",
				nextAuto ? 0xFF22C55E : 0xFF94A3B8);
	}

	private static void triggerShadowClip(MinecraftClient client) {
		if (ReplayManager.isActive()) {
			MomentHud.pushToast("Cannot Clip in Replay", "Instant Clip works in live gameplay", 0xFFFFB454);
			return;
		}
		CaptureSession session = ClientboundCapture.active();
		if (session == null || session.isClosed()) {
			MomentHud.pushToast("No Active Session", "Join a world to save an Instant Clip", 0xFFFFB454);
			return;
		}
		MomentHud.pushToast("Saving Instant Clip...", "Last " + settings.shadowDurationSec() + "s", 0xFF38BDF8);
		ClientboundCapture.saveShadowClip().whenComplete((path, err) -> {
			if (err != null) {
				Throwable cause = err.getCause() != null ? err.getCause() : err;
				String msg = cause.getMessage() != null ? cause.getMessage() : "Could not save clip";
				MomentHud.pushToast("Instant Clip Failed", msg, 0xFFEF4444);
			}
		});
	}

	private static void triggerBookmark(MinecraftClient client) {
		if (ReplayManager.isActive()) {
			MomentHud.pushToast("Cannot Bookmark in Replay", "Bookmarks work in live gameplay", 0xFFFFB454);
			return;
		}
		long t = ClientboundCapture.addBookmark("Highlight");
		if (t < 0L) {
			MomentHud.pushToast("No Active Session", "Join a world to drop bookmarks", 0xFFFFB454);
		}
	}

	private static void verifyLatestRecording(MinecraftClient client) {
		DynamicRegistryManager registries = client.world == null ? null : client.world.getRegistryManager();
		String result = ReplayProof.runLatest(registries);
		announce(client, Text.literal(registries == null ? "configuration only: " + result : result));
	}

	private static void announce(MinecraftClient client, Text text) {
		client.inGameHud.getChatHud().addMessage(Text.literal("[Moment] ").append(text));
	}

	private static void selfTest(MinecraftClient client) {
		long now = System.currentTimeMillis();
		if (selfTestStart == 0) {
			selfTestStart = now;
		}
		long elapsed = now - selfTestStart;
		if (elapsed > 5000 && elapsed < 5100) {
			client.setScreen(new ReplayListScreen(client.currentScreen));
		}
		if (elapsed > 7000 && elapsed < 7100) {
			shot(client, "moment-lib-1.png");
		}
		if (elapsed > 8500 && elapsed < 8600) {
			shot(client, "moment-lib-2.png");
		}
		if (elapsed > 9500 && elapsed < 9600) {
			client.setScreen(null);
			ReplayManager.playLatest(client);
		}
		if (elapsed > 17000 && elapsed < 17100) {
			shot(client, "moment-play-1.png");
		}
		if (elapsed > 21000 && elapsed < 21100) {
			shot(client, "moment-play-2.png");
		}
		if (elapsed > 26000) {
			System.out.println("[moment-selftest] world=" + (client.world != null) + " player="
					+ (client.player == null ? "null" : client.player.getBlockPos().toShortString()));
			ReplayManager.stop(client, false);
			client.scheduleStop();
		}
	}

	private static void shot(MinecraftClient client, String name) {
		net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
				client.runDirectory, name, client.getFramebuffer(), 1,
				text -> System.out.println("[moment-selftest] " + text.getString()));
	}
}
