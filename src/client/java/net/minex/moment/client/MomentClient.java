package net.minex.moment.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
//? if >=26.1 {
/*import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.resources.ResourceLocation;*/
/*import net.minecraft.Util;*/
//? }
import net.minex.moment.capture.CaptureConfig;
import net.minex.moment.capture.CaptureContextProvider;
import net.minex.moment.capture.CaptureSession;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.replay.CameraPathRenderer;
import net.minex.moment.client.replay.RenderSettingsScreen;
import net.minex.moment.client.replay.RecordingSessionTracker;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayEditorScreen;
import net.minex.moment.client.replay.ReplayListScreen;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayback;
import net.minex.moment.client.replay.ReplayPlayerController;
import net.minex.moment.client.replay.ReplayProject;
import net.minex.moment.client.replay.MomentSettingsScreen;
import net.minex.moment.replay.ReplayProof;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class MomentClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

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
			HudPosition hudPosition,
			Boolean keepAcrossServers) {
		public static final MomentSettings DEFAULT = new MomentSettings(true, true, 60, HudPosition.TOP_RIGHT, true);

		public MomentSettings(boolean autoRecord, boolean shadowMode, int shadowDurationSec, HudPosition hudPosition) {
			this(autoRecord, shadowMode, shadowDurationSec, hudPosition, true);
		}

		public MomentSettings {
			shadowDurationSec = Math.max(15, Math.min(600, shadowDurationSec));
			hudPosition = hudPosition == null ? HudPosition.TOP_RIGHT : hudPosition;
			keepAcrossServers = keepAcrossServers == null ? true : keepAcrossServers;
		}

		public boolean keepRecordingAcrossServers() {
			return keepAcrossServers == null || keepAcrossServers;
		}

		public CaptureConfig toCaptureConfig() {
			return new CaptureConfig(autoRecord, shadowMode, shadowDurationSec, 0L);
		}
	}

	private static final KeyMapping.Category MOMENT_CATEGORY =
			//? if >=1.21.11 {
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath("moment", "controls"));
			//? } else {
			/*KeyMapping.Category.register(ResourceLocation.fromNamespaceAndPath("moment", "controls"));*/
			//? }
	private static String lastDimension = "";
	private static MomentSettings settings = MomentSettings.DEFAULT;
	private static KeyMapping recordKey;
	private static boolean shiftHeldPrevTick;

	public static MomentSettings settings() {
		return settings;
	}

	/** Returns the localized label of the primary Start/Stop Recording key (e.g. "F7"). */
	public static String recordKeyLabel() {
		if (recordKey == null || recordKey.isUnbound()) {
			return "Shift+R";
		}
		String label = recordKey.getTranslatedKeyMessage().getString();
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

	private static KeyMapping registerKey(String translationKey, int keyCode) {
		//? if >=26.3 {
		/*KeyMapping mapping = new KeyMapping(translationKey, InputConstants.Type.KEYBOARD, keyCode, MOMENT_CATEGORY);*/
		//? } else {
		KeyMapping mapping = new KeyMapping(translationKey, InputConstants.Type.KEYSYM, keyCode, MOMENT_CATEGORY);
		//? }
		//? if >=26.1 {
		/*return KeyMappingHelper.registerKeyMapping(mapping);*/
		//? } else {
		return KeyBindingHelper.registerKeyBinding(mapping);
		//? }
	}

	@Override
	public void onInitializeClient() {
		loadSettings();
		ClientboundCapture.setConfig(settings.toCaptureConfig());
		ClientboundCapture.setContextProvider(() -> currentContext(Minecraft.getInstance()));
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			ImGuiBackend.shutdown();
			ReplayManager.restoreOnShutdown(client);
			ClientboundCapture.setSessionArmed(false);
			ClientboundCapture.onClientStopping();
			RecordingSessionTracker.finishSession();
		});
		CameraPathRenderer.register();
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			if (!ReplayManager.isActive()) {
				RecordingSessionTracker.onWorldDisconnect(System.currentTimeMillis());
				ClientboundCapture.onWorldDisconnect();
			}
		});
		Util.ioPool().execute(ClientboundCapture::recoverOrphanedRecordingsOnce);

		recordKey = registerKey("key.moment.toggle", InputConstants.KEY_F7);
		KeyMapping bookmarkKey = registerKey("key.moment.bookmark", InputConstants.KEY_F8);
		KeyMapping shadowClipKey = registerKey("key.moment.shadow_clip", InputConstants.KEY_F9);
		KeyMapping libraryKey = registerKey("key.moment.replays", InputConstants.KEY_F10);
		KeyMapping recordChordKey = registerKey("key.moment.toggle_shift", InputConstants.UNKNOWN.getValue());
		KeyMapping editorKey = registerKey("key.moment.replay_editor", InputConstants.KEY_M);
		KeyMapping freecamKey = registerKey("key.moment.camera_mode", InputConstants.KEY_V);
		KeyMapping pauseKey = registerKey("key.moment.replay_pause", InputConstants.KEY_J);
		KeyMapping speedKey = registerKey("key.moment.replay_speed", InputConstants.KEY_O);
		KeyMapping rollLeftKey = registerKey("key.moment.roll_left", InputConstants.UNKNOWN.getValue());
		KeyMapping rollRightKey = registerKey("key.moment.roll_right", InputConstants.UNKNOWN.getValue());
		KeyMapping rollResetKey = registerKey("key.moment.roll_reset", InputConstants.UNKNOWN.getValue());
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
					MomentHud.pushToast("Recording Stopped", "World is still loading - nothing captured", 0xFFFFB454);
				} else {
					MomentHud.pushToast("Clip Too Short", "Record at least 0.5s to save a clip", 0xFFFFB454);
				}
			}

			@Override
			public void onRecordingSaved(Path file) {
				ReplayProject sessionProj = RecordingSessionTracker.onRecordingSaved(
						file, settings.keepRecordingAcrossServers(), settings.autoRecord());
				if (sessionProj != null) {
					MomentHud.pushToast(
							"Session Updated (" + RecordingSessionTracker.chapterCount() + " clips)",
							sessionProj.displayName, 0xFF3B82F6);
					return;
				}
				CaptureSession session = ClientboundCapture.active();
				if (session != null && !session.isClosed()) {
					MomentHud.pushToast("Clip Saved - Ready for Next",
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
			boolean shiftHeldNow = client.hasShiftDown();
			boolean shiftChordActive = shiftHeldNow || shiftHeldPrevTick;
			shiftHeldPrevTick = shiftHeldNow;

			while (libraryKey.consumeClick()) {
				openLibrary(client);
			}
			while (recordKey.consumeClick()) {
				toggleRecording(client);
			}
			while (bookmarkKey.consumeClick()) {
				triggerBookmark(client);
			}
			while (shadowClipKey.consumeClick()) {
				triggerShadowClip(client);
			}
			while (recordChordKey.consumeClick()) {
				if (shiftChordActive) {
					toggleRecording(client);
				}
			}
			while (editorKey.consumeClick()) {
				if (ReplayManager.isActive() && !ReplayExporter.isExporting()) {
					if (VersionCompat.screen(client) instanceof ReplayEditorScreen) {
						VersionCompat.setScreen(client, null);
					} else if (VersionCompat.screen(client) == null) {
						openStudioEditor(client);
					}
				}
			}
			while (freecamKey.consumeClick()) {
				ReplayPlayback playback = ReplayManager.active();
				if (playback != null && !ReplayExporter.isExporting()) {
					if (client.hasShiftDown()) {
						ReplayCameraController.cycleMode(client);
					} else {
						ReplayCameraController.toggleSpectatePov(client);
					}
					MomentHud.pushToast("Camera Mode", ReplayCameraController.mode().fallback(), 0xFF3B82F6);
				}
			}
			while (pauseKey.consumeClick()) {
				ReplayPlayback playback = ReplayManager.active();
				if (playback != null && !ReplayExporter.isExporting()) {
					playback.togglePaused();
				}
			}
			while (speedKey.consumeClick()) {
				ReplayPlayback playback = ReplayManager.active();
				if (playback != null && !ReplayExporter.isExporting()) {
					cycleReplaySpeed(playback);
				}
			}
			ReplayManager.tick(client);
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!ReplayManager.isActive()) {
				ReplayPlayerController.captureTickPose(client);
			}
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen || screen instanceof PauseScreen) {
				screenWidgets(screen).add(Button.builder(
						Component.translatable("moment.replays"),
						b -> VersionCompat.setScreen(client, new ReplayListScreen(screen)))
						.bounds(scaledWidth - 114, 8, 106, 20).build());
			}
			if (screen instanceof PauseScreen) {
				addGameMenuControls(client, screen, scaledWidth);
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
				//? if >=26.1 {
				/*var root = ClientCommands.literal("moment")
						.then(ClientCommands.literal("play")
								.executes(ctx -> {
									ReplayManager.playLatest(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommands.literal("stop")
								.executes(ctx -> {
									ReplayManager.stop(Minecraft.getInstance(), true);
									return 1;
								}))
						.then(ClientCommands.literal("verify")
								.executes(ctx -> {
									verifyLatestRecording(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommands.literal("shadow")
								.executes(ctx -> {
									triggerShadowClip(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommands.literal("bookmark")
								.executes(ctx -> {
									triggerBookmark(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommands.literal("record")
								.executes(ctx -> {
									toggleRecording(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommands.literal("export")
								.executes(ctx -> {
									Minecraft client = Minecraft.getInstance();
									Path file = ReplayManager.activeFile() != null
											? ReplayManager.activeFile() : ReplayManager.latestPlayableFile();
									if (file == null) {
										VersionCompat.addChatMessage(client, Component.translatable("moment.export.nothing"));
									} else {
										ReplayExporter.start(client, file);
									}
									return 1;
								}));*/
				//? } else {
				var root = ClientCommandManager.literal("moment")
						.then(ClientCommandManager.literal("play")
								.executes(ctx -> {
									ReplayManager.playLatest(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("stop")
								.executes(ctx -> {
									ReplayManager.stop(Minecraft.getInstance(), true);
									return 1;
								}))
						.then(ClientCommandManager.literal("verify")
								.executes(ctx -> {
									verifyLatestRecording(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("shadow")
								.executes(ctx -> {
									triggerShadowClip(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("bookmark")
								.executes(ctx -> {
									triggerBookmark(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("record")
								.executes(ctx -> {
									toggleRecording(Minecraft.getInstance());
									return 1;
								}))
						.then(ClientCommandManager.literal("export")
								.executes(ctx -> {
									Minecraft client = Minecraft.getInstance();
									Path file = ReplayManager.activeFile() != null
											? ReplayManager.activeFile() : ReplayManager.latestPlayableFile();
									if (file == null) {
										VersionCompat.addChatMessage(client, Component.translatable("moment.export.nothing"));
									} else {
										ReplayExporter.start(client, file);
									}
									return 1;
								}));
				//? }
				dispatcher.register(root);
		});

		//? if >=26.1 {
		/*HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("moment", "hud"), MomentHud::render);*/
		//? } else {
		HudRenderCallback.EVENT.register(MomentHud::render);
		//? }
	}

	private static void trackDimensionChange(Minecraft client) {
		if (client.level == null) {
			lastDimension = "";
			return;
		}
		//? if >=1.21.11 {
		String dim = client.level.dimension().identifier().toString();
		//? } else {
		/*String dim = client.level.dimension().location().toString();*/
		//? }
		if (!dim.equals(lastDimension)) {
			if (!lastDimension.isEmpty() && !ReplayManager.isActive()) {
				ClientboundCapture.onDimensionChanged(dim);
			}
			lastDimension = dim;
		}
	}

	private static CaptureContextProvider.Context currentContext(Minecraft client) {
		if (client == null) {
			return new CaptureContextProvider.Context("session", "unknown", "unknown", "");
		}
		String serverName = "Singleplayer";
		String worldName = "unknown";
		IntegratedServer integrated = client.getSingleplayerServer();
		if (integrated != null) {
			worldName = integrated.getWorldData().getLevelName();
			serverName = worldName;
		} else {
			ServerData entry = client.getCurrentServer();
			if (entry != null) {
				serverName = entry.name != null && !entry.name.isBlank() ? entry.name : entry.ip;
				worldName = serverName;
			}
		}
		//? if >=1.21.11 {
		String dimension = client.level != null ? client.level.dimension().identifier().toString() : "unknown";
		//? } else {
		/*String dimension = client.level != null ? client.level.dimension().location().toString() : "unknown";*/
		//? }
		String playerName = client.getUser() != null ? client.getUser().getName() : "";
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
						loaded.hudPosition(),
						loaded.keepRecordingAcrossServers());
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

	private static List<AbstractWidget> screenWidgets(Screen screen) {
		//? if >=26.1 {
		/*return Screens.getWidgets(screen);*/
		//? } else {
		return Screens.getButtons(screen);
		//? }
	}

	private static void addGameMenuControls(Minecraft client, Screen screen, int width) {
		int x = width - 114;
		int y = 32;
		int w = 106;

		if (ReplayExporter.isRunning()) {
			screenWidgets(screen).add(Button.builder(
					Component.translatable("moment.menu.cancel_export"), b -> {
						ReplayExporter.cancel(client);
						VersionCompat.setScreen(client, null);
					}).bounds(x, y, w, 20).build());
			y += 24;
		}
		ReplayPlayback playback = ReplayManager.active();
		if (playback != null) {
			screenWidgets(screen).add(Button.builder(
					Component.translatableWithFallback("moment.menu.open_editor", "Open Studio Editor"),
					b -> VersionCompat.setScreen(client, new ReplayEditorScreen())).bounds(x, y, w, 20).build());
			y += 24;
			Button[] camBtn = new Button[1];
			camBtn[0] = Button.builder(
					Component.literal("Camera: " + ReplayCameraController.mode().fallback()), b -> {
						ReplayCameraController.cycleMode(client);
						camBtn[0].setMessage(Component.literal("Camera: " + ReplayCameraController.mode().fallback()));
					}).bounds(x, y, w, 20).build();
			screenWidgets(screen).add(camBtn[0]);
			y += 24;
			screenWidgets(screen).add(Button.builder(
					Component.translatable(playback.isPaused() ? "moment.menu.resume_replay" : "moment.menu.pause_replay"),
					b -> {
						playback.togglePaused();
						VersionCompat.setScreen(client, null);
					}).bounds(x, y, w, 20).build());
			y += 24;
			Button[] speedBtn = new Button[1];
			speedBtn[0] = Button.builder(speedLabel(playback.speed()), b -> {
				playback.setSpeed(nextSpeed(playback.speed()));
				speedBtn[0].setMessage(speedLabel(playback.speed()));
			}).bounds(x, y, w, 20).build();
			screenWidgets(screen).add(speedBtn[0]);
			y += 24;
			screenWidgets(screen).add(Button.builder(
					Component.translatable("moment.replays.render"),
					b -> VersionCompat.setScreen(client, new RenderSettingsScreen(screen,
							ReplayManager.activeFile(), ReplayManager.activeReplayId(), playback.clockMs())))
					.bounds(x, y, w, 20).build());
			y += 24;
			screenWidgets(screen).add(Button.builder(
					Component.translatable("moment.replays.export"), b -> {
						ReplayProject project = ReplayManager.activeProject();
						long dur = playback.durationMs();
						VersionCompat.setScreen(client, new ExportSettingsScreen(screen, ReplayManager.activeFile(), dur, project));
					}).bounds(x, y, w, 20).build());
			y += 24;
			screenWidgets(screen).add(Button.builder(
					Component.translatable("moment.menu.restart_replay"), b -> {
						ReplayManager.restart(client);
						VersionCompat.setScreen(client, null);
					}).bounds(x, y, w, 20).build());
			y += 24;
			screenWidgets(screen).add(Button.builder(
					Component.translatable("moment.menu.exit_replay"), b -> {
						ReplayManager.stop(client, true);
						VersionCompat.setScreen(client, new TitleScreen());
					}).bounds(x, y, w, 20).build());
			y += 24;
			screenWidgets(screen).add(new TimelineSlider(x, y, w, 20, playback));
			return;
		}

		CaptureSession session = ClientboundCapture.active();
		boolean sessionAlive = session != null && !session.isClosed();
		boolean recording = sessionAlive && session.isRecordingActive();
		if (!recording) {
			screenWidgets(screen).add(Button.builder(
					Component.translatable("moment.menu.start_recording"), b -> {
						toggleRecording(client);
						VersionCompat.setScreen(client, null);
					}).bounds(x, y, w, 20).build());
			y += 24;
			if (sessionAlive && settings.shadowMode()) {
				screenWidgets(screen).add(Button.builder(
						Component.literal("Save Clip (" + settings.shadowDurationSec() + "s)"), b -> {
							triggerShadowClip(client);
							VersionCompat.setScreen(client, null);
						}).bounds(x, y, w, 20).build());
				y += 24;
			}
			screenWidgets(screen).add(Button.builder(
					Component.literal("Settings"),
					b -> VersionCompat.setScreen(client, new MomentSettingsScreen(screen))).bounds(x, y, w, 20).build());
			return;
		}

		screenWidgets(screen).add(Button.builder(
				Component.translatable("moment.menu.finish_recording"), b -> {
					toggleRecording(client);
					VersionCompat.setScreen(client, null);
				}).bounds(x, y, w, 20).build());
		y += 24;
		screenWidgets(screen).add(Button.builder(
				Component.translatable(session.isPaused() ? "moment.menu.resume_recording" : "moment.menu.pause_recording"),
				b -> {
					boolean nextPaused = !session.isPaused();
					session.setPaused(nextPaused);
					MomentHud.pushToast(
							nextPaused ? "Recording Paused" : "Recording Resumed",
							nextPaused ? "Open Pause menu to resume" : "Capturing gameplay",
							nextPaused ? 0xFFFFB454 : 0xFFFF5555);
					VersionCompat.setScreen(client, null);
				}).bounds(x, y, w, 20).build());
		y += 24;
		screenWidgets(screen).add(Button.builder(
				Component.translatableWithFallback("moment.menu.bookmark", "Drop Bookmark"), b -> {
					triggerBookmark(client);
					VersionCompat.setScreen(client, null);
				}).bounds(x, y, w, 20).build());
		y += 24;
		if (settings.shadowMode()) {
			screenWidgets(screen).add(Button.builder(
					Component.literal("Save Clip (" + settings.shadowDurationSec() + "s)"), b -> {
						triggerShadowClip(client);
						VersionCompat.setScreen(client, null);
					}).bounds(x, y, w, 20).build());
			y += 24;
		}
		screenWidgets(screen).add(Button.builder(
				Component.literal("Settings"),
				b -> VersionCompat.setScreen(client, new MomentSettingsScreen(screen))).bounds(x, y, w, 20).build());
		y += 24;
		screenWidgets(screen).add(Button.builder(
				Component.translatable("moment.menu.cancel_recording"), b ->
						VersionCompat.setScreen(client, new ConfirmScreen(confirmed -> {
							if (confirmed) {
								if (ClientboundCapture.cancelActiveClip()) {
									MomentHud.pushToast("Recording Cancelled",
											"Ready for a new recording (" + recordKeyLabel() + ")", 0xFFFF5555);
								} else {
									MomentHud.pushToast("No Active Recording", "", 0xFFFFB454);
								}
								VersionCompat.setScreen(client, null);
							} else {
								VersionCompat.setScreen(client, screen);
							}
						}, Component.translatable("moment.confirm_cancel.title"),
								Component.translatable("moment.confirm_cancel.message")))).bounds(x, y, w, 20).build());
	}

	private static final class TimelineSlider extends AbstractSliderButton {
		private final ReplayPlayback playback;
		private long targetMs;
		private boolean scrubbing;

		TimelineSlider(int x, int y, int width, int height, ReplayPlayback playback) {
			super(x, y, width, height, Component.empty(), playback.durationMs() <= 0 ? 0
					: Math.min(1.0, playback.clockMs() / (double) playback.durationMs()));
			this.playback = playback;
			this.targetMs = playback.clockMs();
			updateMessage();
		}

		//? if >=26.4 {
		/*@Override
		public void extractWidgetRenderState(GuiGraphicsExtractor context) {
			if (playback.durationMs() > 0 && !scrubbing) {
				value = Math.min(1.0, playback.clockMs() / (double) playback.durationMs());
			}
			updateMessage();
			int sx = getX();
			int sy = getY();
			int sw = getWidth();
			int sh = getHeight();
			int border = this.isHovered() ? 0xFF2D4068 : 0xFF1F2D4A;
			context.fill(sx, sy, sx + sw, sy + sh, 0xF012192A);
			context.fill(sx, sy, sx + sw, sy + 1, border);
			context.fill(sx, sy + sh - 1, sx + sw, sy + sh, border);
			context.fill(sx, sy, sx + 1, sy + sh, border);
			context.fill(sx + sw - 1, sy, sx + sw, sy + sh, border);
			int fillW = Math.max(0, Math.round((sw - 4) * (float) this.value));
			if (fillW > 0) {
				context.fill(sx + 2, sy + 2, sx + 2 + fillW, sy + sh - 2, 0x442563EB);
			}
			int kx = sx + 2 + Math.max(0, Math.min(sw - 6, fillW - 1));
			context.fill(kx, sy + 3, kx + 2, sy + sh - 3, 0xFF38BDF8);
			net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
			String txt = getMessage().getString();
			int tx = sx + Math.max(2, (sw - font.width(txt)) / 2);
			int ty = sy + (sh - font.lineHeight) / 2 + 1;
			context.text(font, txt, tx, ty, 0xFFEEF2FF);
		}*/
		//? } else if >=26.1 {
		/*@Override
		public void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {
			if (playback.durationMs() > 0 && !scrubbing) {
				value = Math.min(1.0, playback.clockMs() / (double) playback.durationMs());
			}
			updateMessage();
			int sx = getX();
			int sy = getY();
			int sw = getWidth();
			int sh = getHeight();
			int border = this.isHovered() ? 0xFF2D4068 : 0xFF1F2D4A;
			context.fill(sx, sy, sx + sw, sy + sh, 0xF012192A);
			context.fill(sx, sy, sx + sw, sy + 1, border);
			context.fill(sx, sy + sh - 1, sx + sw, sy + sh, border);
			context.fill(sx, sy, sx + 1, sy + sh, border);
			context.fill(sx + sw - 1, sy, sx + sw, sy + sh, border);
			int fillW = Math.max(0, Math.round((sw - 4) * (float) this.value));
			if (fillW > 0) {
				context.fill(sx + 2, sy + 2, sx + 2 + fillW, sy + sh - 2, 0x442563EB);
			}
			int kx = sx + 2 + Math.max(0, Math.min(sw - 6, fillW - 1));
			context.fill(kx, sy + 3, kx + 2, sy + sh - 3, 0xFF38BDF8);
			net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
			String txt = getMessage().getString();
			int tx = sx + Math.max(2, (sw - font.width(txt)) / 2);
			int ty = sy + (sh - font.lineHeight) / 2 + 1;
			context.text(font, txt, tx, ty, 0xFFEEF2FF);
		}*/
		//? } else {
		@Override
		public void renderWidget(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
			if (playback.durationMs() > 0 && !scrubbing) {
				value = Math.min(1.0, playback.clockMs() / (double) playback.durationMs());
			}
			updateMessage();
			int sx = getX();
			int sy = getY();
			int sw = getWidth();
			int sh = getHeight();
			int border = this.isHovered() ? 0xFF2D4068 : 0xFF1F2D4A;
			context.fill(sx, sy, sx + sw, sy + sh, 0xF012192A);
			context.fill(sx, sy, sx + sw, sy + 1, border);
			context.fill(sx, sy + sh - 1, sx + sw, sy + sh, border);
			context.fill(sx, sy, sx + 1, sy + sh, border);
			context.fill(sx + sw - 1, sy, sx + sw, sy + sh, border);
			int fillW = Math.max(0, Math.round((sw - 4) * (float) this.value));
			if (fillW > 0) {
				context.fill(sx + 2, sy + 2, sx + 2 + fillW, sy + sh - 2, 0x442563EB);
			}
			int kx = sx + 2 + Math.max(0, Math.min(sw - 6, fillW - 1));
			context.fill(kx, sy + 3, kx + 2, sy + sh - 3, 0xFF38BDF8);
			net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
			String txt = getMessage().getString();
			int tx = sx + Math.max(2, (sw - font.width(txt)) / 2);
			int ty = sy + (sh - font.lineHeight) / 2 + 1;
			context.drawString(font, txt, tx, ty, 0xFFEEF2FF);
		}
		//? }

		@Override
		protected void updateMessage() {
			long duration = playback.durationMs();
			long at = Math.round(value * duration);
			setMessage(Component.translatable("moment.menu.timeline", clock(at), clock(duration)));
		}

		@Override
		protected void applyValue() {
			targetMs = Math.round(value * playback.durationMs());
		}

		@Override
		public void onClick(MouseButtonEvent click, boolean doubled) {
			scrubbing = true;
			super.onClick(click, doubled);
		}

		@Override
		public void onRelease(MouseButtonEvent click) {
			scrubbing = false;
			super.onRelease(click);
			if (Math.abs(targetMs - playback.clockMs()) > 400) {
				ReplayManager.seek(Minecraft.getInstance(), targetMs);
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

	private static Component speedLabel(float speed) {
		String value = speed == Math.round(speed) ? String.valueOf((int) speed) : String.valueOf(speed);
		return Component.translatable("moment.menu.speed", value);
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

	private static void openLibrary(Minecraft client) {
		if (!(VersionCompat.screen(client) instanceof ReplayListScreen)) {
			VersionCompat.setScreen(client, new ReplayListScreen(VersionCompat.screen(client)));
		}
	}

	private static void toggleRecording(Minecraft client) {
		if (ReplayManager.isActive()) {
			MomentHud.pushToast("Cannot Record in Replay", "Exit replay first to record", 0xFFFFB454);
			announce(client, Component.translatable("moment.record.blocked"));
			return;
		}
		CaptureSession session = ClientboundCapture.active();
		if (session != null && !session.isClosed()) {
			boolean wasRecording = session.isRecordingActive();
			if (wasRecording) {
				ClientboundCapture.setSessionArmed(false);
			} else if (settings.keepRecordingAcrossServers()) {
				RecordingSessionTracker.arm(System.currentTimeMillis());
				ClientboundCapture.setSessionArmed(true);
			}
			ClientboundCapture.toggleAsync().whenComplete((path, err) -> {
				if (err != null) {
					LOGGER.error("toggle recording failed", err);
				}
				if (wasRecording) {
					RecordingSessionTracker.finishSession();
				}
			});
			return;
		}
		if (client.level != null) {
			LOGGER.warn("Start/Stop recording triggered in-world with no active CaptureSession (networkHandler={})",
					client.getConnection() != null);
			MomentHud.pushToast("Capture Not Ready", "Rejoin world to initialize recording", 0xFFFFB454);
			return;
		}
		MomentHud.pushToast("No Active World", "Join a world to start recording", 0xFFFFB454);
	}

	public static void openStudioEditor(Minecraft client) {
		if (client == null || !ReplayManager.isActive() || ReplayExporter.isExporting()) {
			return;
		}
		ReplayProject activeProj = ReplayManager.activeProject();
		ReplayPlayback pb = ReplayManager.active();
		if (activeProj != null && activeProj.isNamedProject()) {
			VersionCompat.setScreen(client, new ReplayEditorScreen());
		} else if (pb != null) {
			String base = pb.header() != null && pb.header().worldName() != null && !pb.header().worldName().isBlank()
					? pb.header().worldName()
					: pb.fileName().replaceFirst("\\.(moment|mrec)$", "");
			VersionCompat.setScreen(client, new ReplayListScreen.CreateProjectScreen(
					null, pb.file(), ReplayManager.activeReplayId(), base + " Edit",
					pb.durationMs(), pb.clipOriginMs(), pb.clipEndMs(), base));
		}
	}

	public static void cycleReplaySpeed(ReplayPlayback playback) {
		if (playback != null) {
			playback.setSpeed(nextSpeed(playback.speed()));
		}
	}

	private static void triggerShadowClip(Minecraft client) {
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

	private static void triggerBookmark(Minecraft client) {
		if (ReplayManager.isActive()) {
			MomentHud.pushToast("Cannot Bookmark in Replay", "Bookmarks work in live gameplay", 0xFFFFB454);
			return;
		}
		long t = ClientboundCapture.addBookmark("Highlight");
		if (t < 0L) {
			MomentHud.pushToast("No Active Session", "Join a world to drop bookmarks", 0xFFFFB454);
		}
	}

	private static void verifyLatestRecording(Minecraft client) {
		RegistryAccess registries = client.level == null ? null : client.level.registryAccess();
		String result = ReplayProof.runLatest(registries);
		announce(client, Component.literal(registries == null ? "configuration only: " + result : result));
	}

	private static void announce(Minecraft client, Component text) {
		VersionCompat.addChatMessage(client, Component.literal("[Moment] ").append(text));
	}
}
