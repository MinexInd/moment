package net.minex.moment.client.replay;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.particle.ParticlesMode;
import net.minex.moment.client.export.ExportSettings;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiIcons;
import net.minex.moment.client.imgui.ImGuiTheme;

import java.nio.file.Path;
import java.util.List;

final class EditorInspectorPanel {
	static final float DEFAULT_WIDTH = 296.0f;
	private static final String[] TABS = {"Scene", "Camera"};
	private static final String[] WEATHER_OPTIONS = {"RECORDED", "CLEAR", "RAIN", "THUNDER"};
	private static final String[] GUIDE_VALUES = {"original", "16:9", "9:16", "1:1", "4:3"};
	private static final String[] GUIDE_LABELS = {"Off", "16:9", "9:16", "1:1", "4:3"};

	private static final ImBoolean OPEN_OVERLAYS = new ImBoolean(true);
	private static final ImBoolean OPEN_WORLD = new ImBoolean(true);
	private static final ImBoolean OPEN_ENV = new ImBoolean(true);
	private static final ImBoolean OPEN_AUDIO = new ImBoolean(false);
	private static final ImBoolean OPEN_PERSP = new ImBoolean(true);
	private static final ImBoolean OPEN_CAM_PATH = new ImBoolean(true);
	private static final ImBoolean OPEN_FLY = new ImBoolean(true);
	private static final ImBoolean OPEN_CUTS = new ImBoolean(true);

	private EditorInspectorPanel() {
	}

	static void draw(ReplayEditorScreen editor, MinecraftClient client, float displayW, float displayH) {
		float top = EditorTopBar.HEIGHT;
		float width = editor.inspectorWidth();
		float h = Math.max(80.0f, displayH - top - editor.timelineHeight());

		int flags = ImGuiWindowFlags.NoTitleBar
				| ImGuiWindowFlags.NoResize
				| ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse
				| ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar
				| ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.setNextWindowPos(displayW - width, top, ImGuiCond.Always);
		ImGui.setNextWindowSize(width, h, ImGuiCond.Always);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowRounding, 0.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowBorderSize, 0.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.WindowBg, ImGuiTheme.abgr(0xFA14151B));
		try {
			if (!ImGui.begin("##editor_inspector", flags)) {
				return;
			}
			float wx = ImGui.getWindowPosX();
			float wy = ImGui.getWindowPosY();
			ImDrawList dl = ImGui.getWindowDrawList();

			float hdrH = 34.0f;
			dl.addRectFilled(wx + 1.0f, wy, wx + width, wy + hdrH, ImGuiTheme.BG_HEADER);
			dl.addLine(wx + 1.0f, wy + hdrH, wx + width, wy + hdrH, ImGuiTheme.BORDER, 1.0f);
			ImGuiIcons.draw(dl, "gear", wx + 13.0f, wy + (hdrH - 14.0f) * 0.5f, 14.0f, ImGuiTheme.TEXT_DIM);
			ImGui.pushFont(ImGuiBackend.fontMedium());
			dl.addText(wx + 33.0f, wy + (hdrH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT, "Inspector");
			ImGui.popFont();

			ImGui.setCursorPos(6.0f, hdrH + 1.0f);
			int nextTab = ImGuiTheme.underlineTabs("##insp_tabs", TABS, editor.inspectorTab(), 30.0f);
			if (nextTab != editor.inspectorTab()) {
				editor.setInspectorTab(nextTab);
			}

			ImGui.setCursorPos(12.0f, hdrH + 38.0f);
			float bodyH = Math.max(40.0f, h - hdrH - 42.0f);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
			if (ImGui.beginChild("##insp_body", Math.max(80.0f, width - 16.0f), bodyH, false)) {
				if (editor.inspectorTab() == 0) {
					drawSceneTab(editor, client);
				} else {
					drawCameraTab(editor, client);
				}
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			float splitDx = ImGuiTheme.verticalSplitter("##insp_split", wx, wy, h, wx);
			if (splitDx != 0.0f) {
				editor.setInspectorWidth(width - splitDx, displayW);
			}
		} finally {
			ImGui.end();
			ImGui.popStyleColor();
			ImGui.popStyleVar(3);
		}
	}

	private static void drawSceneTab(ReplayEditorScreen editor, MinecraftClient client) {
		ReplayProject project = ReplayManager.activeProject();
		RenderProfile prof = editor.ensureActiveProfile();
		float fullW = ImGui.getContentRegionAvailX();

		if (ImGuiTheme.collapsibleSection("##sec_overlays", "Overlays", OPEN_OVERLAYS)) {
			ImGui.indent(4.0f);
			boolean showHud = EnvironmentOverride.showHud();
			if (ImGuiTheme.customCheckbox("##ov_hud", "Hotbar & Crosshair", showHud) != showHud) {
				if (project != null) {
					editor.pushUndoSnapshot();
					project.setShowHud(!showHud);
					project.save();
				}
				EnvironmentOverride.setShowHud(!showHud);
			}
			boolean showChat = EnvironmentOverride.showChat();
			if (ImGuiTheme.customCheckbox("##ov_chat", "Chat", showChat) != showChat) {
				if (project != null) {
					editor.pushUndoSnapshot();
					project.setShowChat(!showChat);
					project.save();
				}
				EnvironmentOverride.setShowChat(!showChat);
			}
			boolean showBoss = EnvironmentOverride.showBossBar();
			if (ImGuiTheme.customCheckbox("##ov_boss", "Boss Bar", showBoss) != showBoss) {
				if (project != null) {
					editor.pushUndoSnapshot();
					project.setShowBossBar(!showBoss);
					project.save();
				}
				EnvironmentOverride.setShowBossBar(!showBoss);
			}
			boolean showSb = EnvironmentOverride.showScoreboard();
			if (ImGuiTheme.customCheckbox("##ov_sb", "Scoreboard", showSb) != showSb) {
				if (project != null) {
					editor.pushUndoSnapshot();
					project.setShowScoreboard(!showSb);
					project.save();
				}
				EnvironmentOverride.setShowScoreboard(!showSb);
			}
			boolean showGuis = ReplayEditorScreen.hudGuisEnabled();
			if (ImGuiTheme.customCheckbox("##ov_guis", "Inventory & GUIs", showGuis) != showGuis) {
				if (project != null) {
					editor.pushUndoSnapshot();
					project.setIncludeHudAndGuis(!showGuis);
					project.save();
				}
			}
			boolean thirds = EnvironmentOverride.ruleOfThirds();
			if (ImGuiTheme.customCheckbox("##ov_thirds", "Rule of Thirds", thirds) != thirds) {
				if (project != null) {
					project.setRuleOfThirds(!thirds);
					project.save();
				}
				EnvironmentOverride.setRuleOfThirds(!thirds);
			}
			String curGuide = EnvironmentOverride.aspectGuide();
			int guideIdx = 0;
			for (int i = 0; i < GUIDE_VALUES.length; i++) {
				if (GUIDE_VALUES[i].equals(curGuide)) {
					guideIdx = i;
					break;
				}
			}
			float guideW = ImGui.getContentRegionAvailX();
			if (ImGuiTheme.beginModernCombo("##ov_guide", "Frame Guide: " + GUIDE_LABELS[guideIdx], guideW)) {
				for (int i = 0; i < GUIDE_VALUES.length; i++) {
					if (ImGui.selectable(GUIDE_LABELS[i], i == guideIdx)) {
						EnvironmentOverride.setAspectGuide(GUIDE_VALUES[i]);
						ExportSettings saved = ExportSettings.loadSaved();
						saved.setAspectCrop(GUIDE_VALUES[i]);
						saved.save();
					}
				}
				ImGuiTheme.endModernCombo();
			}
			ImGui.unindent(4.0f);
		}

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		if (ImGuiTheme.collapsibleSection("##sec_world", "World", OPEN_WORLD)) {
			ImGui.indent(4.0f);
			float w = ImGui.getContentRegionAvailX();
			String curPart = prof.particles != null ? prof.particles : "Recorded";
			if (ImGuiTheme.beginModernCombo("##w_particles", "Particles: " + ReplayEditorScreen.formatTitleCase(curPart), w)) {
				if (ImGui.selectable("Recorded", prof.particles == null)) {
					prof.particles = null;
					editor.saveAndRefreshProfile(prof);
				}
				for (ParticlesMode pm : ParticlesMode.values()) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(pm.name()), pm.name().equalsIgnoreCase(prof.particles))) {
						prof.particles = pm.name();
						editor.saveAndRefreshProfile(prof);
					}
				}
				ImGuiTheme.endModernCombo();
			}

			String curClouds = prof.clouds != null ? prof.clouds : "Recorded";
			if (ImGuiTheme.beginModernCombo("##w_clouds", "Clouds: " + ReplayEditorScreen.formatTitleCase(curClouds), w)) {
				if (ImGui.selectable("Recorded", prof.clouds == null)) {
					prof.clouds = null;
					editor.saveAndRefreshProfile(prof);
				}
				for (CloudRenderMode cm : CloudRenderMode.values()) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(cm.name()), cm.name().equalsIgnoreCase(prof.clouds))) {
						prof.clouds = cm.name();
						editor.saveAndRefreshProfile(prof);
					}
				}
				ImGuiTheme.endModernCombo();
			}

			boolean smoothAo = prof.smoothLighting != null
					? prof.smoothLighting
					: (client.options != null && client.options.getAo().getValue());
			if (ImGuiTheme.miniSwitch("##w_ao", "Smooth Lighting", smoothAo) != smoothAo) {
				prof.smoothLighting = !smoothAo;
				editor.saveAndRefreshProfile(prof);
			}

			boolean entShad = prof.entityShadows != null
					? prof.entityShadows
					: (client.options != null && client.options.getEntityShadows().getValue());
			if (ImGuiTheme.miniSwitch("##w_eshad", "Entity Shadows", entShad) != entShad) {
				prof.entityShadows = !entShad;
				editor.saveAndRefreshProfile(prof);
			}

			if (ShaderPacks.available()) {
				String activeShader = prof.shaderPack;
				String label;
				boolean shaderOn;
				if (activeShader != null && !activeShader.isEmpty()) {
					label = "Shader: " + activeShader;
					shaderOn = true;
				} else if (activeShader != null) {
					label = "Shader: Off";
					shaderOn = false;
				} else {
					String live = ShaderPacks.activePack();
					label = live.isEmpty() ? "Shader: Off" : "Shader: " + live;
					shaderOn = !live.isEmpty();
				}
				float togW = 42.0f;
				if (ImGuiTheme.chromeButton("##sh_pick", null, truncate(label, 22), "chevron_right",
						w - togW - 4.0f, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
					editor.openVisuals();
				}
				ImGui.sameLine(0.0f, 4.0f);
				if (ImGuiTheme.chromeButton("##sh_tog", null, shaderOn ? "On" : "Off", togW, 27.0f,
						shaderOn ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
					editor.quickToggleShader();
				}
			} else if (ImGuiTheme.chromeButton("##sh_open", null, "Shaders & Packs...", "chevron_right",
					w, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.openVisuals();
			}
			ImGui.unindent(4.0f);
		}

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		if (ImGuiTheme.collapsibleSection("##sec_env", "Environment", OPEN_ENV)) {
			ImGui.indent(4.0f);
			if (ImGuiTheme.beginPropertyTable("##env_props")) {
				ImGuiTheme.propertyRowLabel("Weather");
				String curWeather = prof.weather == null || prof.weather.isBlank() ? "RECORDED" : prof.weather;
				if (ImGuiTheme.beginModernCombo("##e_weather", ReplayEditorScreen.formatTitleCase(curWeather), -1.0f)) {
					for (String opt : WEATHER_OPTIONS) {
						if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(opt), opt.equalsIgnoreCase(curWeather))) {
							prof.weather = "RECORDED".equals(opt) ? null : opt;
							editor.saveAndRefreshProfile(prof);
						}
					}
					ImGuiTheme.endModernCombo();
				}

				ImGuiTheme.propertyRowLabel("Override Time");
				int[] t = {(int) editor.timeOverrideValue()};
				if (ImGuiTheme.thinSliderInt("##e_time", t, 0, 24000, -1.0f)) {
					editor.setTimeOverrideEnabled(true);
					editor.setTimeOverrideValue(t[0]);
				}
				if (ImGui.isItemHovered()) {
					ImGuiTheme.tooltip(editor.isTimeOverrideEnabled()
							? ReplayEditorScreen.formatMinecraftTime(t[0]) + " (" + t[0] + ") - Right-click to reset"
							: "Recorded - Drag to override");
					if (ImGui.isMouseClicked(1)) {
						editor.setTimeOverrideEnabled(false);
					}
				}

				ImGuiTheme.propertyRowLabel("Brightness");
				int[] g = {(int) Math.round(editor.gammaOverrideValue() * 100.0)};
				if (ImGuiTheme.thinSliderInt("##e_gamma", g, 0, 100, -1.0f)) {
					editor.setGammaOverrideEnabled(true);
					editor.setGammaOverrideValue(g[0] / 100.0);
				}
				if (ImGui.isItemHovered()) {
					ImGuiTheme.tooltip(editor.isGammaOverrideEnabled()
							? g[0] + "% - Right-click to reset"
							: "Recorded - Drag to override");
					if (ImGui.isMouseClicked(1)) {
						editor.setGammaOverrideEnabled(false);
					}
				}

				ImGuiTheme.propertyRowLabel("Override FOV");
				int[] f = {Math.round(editor.fovOverrideValue())};
				if (ImGuiTheme.thinSliderInt("##e_fov", f, 30, 120, -1.0f)) {
					editor.setFovOverrideEnabled(true);
					editor.setFovOverrideValue(f[0]);
				}
				if (ImGui.isItemHovered()) {
					ImGuiTheme.tooltip(editor.isFovOverrideEnabled()
							? f[0] + " deg - Right-click to reset"
							: "Recorded - Drag to override");
					if (ImGui.isMouseClicked(1)) {
						editor.setFovOverrideEnabled(false);
					}
				}
				ImGui.endTable();
			}

			float w = ImGui.getContentRegionAvailX();
			float tw = (w - 8.0f) / 3.0f;
			if (ImGuiTheme.chromeButton("##t_day", null, "Day", tw, 25.0f, ImGuiTheme.ButtonKind.SUBTLE)) editor.applyVanillaTime(6000L);
			ImGui.sameLine(0.0f, 4.0f);
			if (ImGuiTheme.chromeButton("##t_sun", null, "Sunset", tw, 25.0f, ImGuiTheme.ButtonKind.SUBTLE)) editor.applyVanillaTime(12500L);
			ImGui.sameLine(0.0f, 4.0f);
			if (ImGuiTheme.chromeButton("##t_ngt", null, "Night", tw, 25.0f, ImGuiTheme.ButtonKind.SUBTLE)) editor.applyVanillaTime(18000L);

			if (ImGuiTheme.chromeButton("##e_kf", "plus", "Keyframe", w, 28.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.addEnvKeyframe();
			}
			ImGuiTheme.tooltip("Save current Time, Weather, Brightness and FOV on the Env track");
			ImGui.unindent(4.0f);
		}

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		if (ImGuiTheme.collapsibleSection("##sec_audio", "Audio", OPEN_AUDIO)) {
			ImGui.indent(4.0f);
			float w = ImGui.getContentRegionAvailX();
			ReplayProject.AudioTrack track = project == null ? null : project.audioTrack();

			if (ImGuiTheme.beginPropertyTable("##audio_props")) {
				ImGuiTheme.propertyRowLabel("Game Vol");
				float initGameVol = project == null ? 1.0f : project.gameAudioVolume();
				int[] gVol = {Math.round(initGameVol * 100.0f)};
				if (ImGuiTheme.thinSliderInt("##a_game", gVol, 0, 200, -1.0f) && project != null) {
					project.setGameAudioVolume(gVol[0] / 100.0f);
					project.save();
				}
				ImGuiTheme.tooltip(gVol[0] + "%");

				ImGuiTheme.propertyRowLabel("Music Vol");
				int[] mVol = {Math.round((track == null ? 1.0f : track.volume()) * 100.0f)};
				if (ImGuiTheme.thinSliderInt("##a_mvol", mVol, 0, 200, -1.0f) && project != null) {
					editor.updateMusicSettings(mVol[0] / 100.0f, track == null ? 0L : track.offsetMs());
				}
				ImGuiTheme.tooltip(mVol[0] + "%");

				ImGuiTheme.propertyRowLabel("Offset");
				int[] mOff = {(int) Math.round((track == null ? 0L : track.offsetMs()) / 1000.0)};
				if (ImGuiTheme.thinSliderInt("##a_moff", mOff, 0, 60, -1.0f) && project != null) {
					editor.updateMusicSettings(track == null ? 1.0f : track.volume(), mOff[0] * 1000L);
				}
				ImGuiTheme.tooltip(mOff[0] + "s");
				ImGui.endTable();
			}

			ImGui.setNextItemWidth(w);
			ImGui.inputTextWithHint("##a_music_path", "Music path (.mp3/.wav/.ogg)", editor.musicPathBuf());

			float halfW = (w - 4.0f) * 0.5f;
			if (ImGuiTheme.chromeButton("##a_browse", "music", "Browse...", halfW, 27.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
				editor.browseMusicFile();
			}
			ImGui.sameLine(0.0f, 4.0f);
			if (ImGuiTheme.chromeButton("##a_apply", null, "Apply", halfW, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.pushUndoSnapshot();
				editor.applyMusicTrack();
			}
			if (ImGuiTheme.chromeButton("##a_dir", "folder", "Dir", halfW, 26.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.openMusicFolder();
			}
			ImGui.sameLine(0.0f, 4.0f);
			if (ImGuiTheme.chromeButton("##a_clear", "trash", "Clear", halfW, 26.0f, ImGuiTheme.ButtonKind.DANGER)) {
				editor.clearMusicTrack();
			}

			List<Path> tracks = ReplayEditorScreen.scanMusicFolder();
			for (int i = 0; i < Math.min(3, tracks.size()); i++) {
				Path file = tracks.get(i);
				if (ImGui.selectable(truncate(file.getFileName().toString(), 26) + "##mquick_" + i, false)) {
					editor.selectQuickMusic(file);
				}
			}
			ImGui.unindent(4.0f);
		}
		if (fullW < 0.0f) {
			ImGui.spacing();
		}
	}

	private static void drawCameraTab(ReplayEditorScreen editor, MinecraftClient client) {
		if (ImGuiTheme.collapsibleSection("##sec_persp", "Perspective", OPEN_PERSP)) {
			ImGui.indent(4.0f);
			float w = ImGui.getContentRegionAvailX();
			float bw = (w - 8.0f) / 3.0f;
			CameraMode cur = ReplayCameraController.mode();
			if (ImGuiTheme.chromeButton("##c_free", null, "Free", bw, 27.0f,
					cur == CameraMode.FREECAM ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.selectCameraMode(CameraMode.FREECAM);
			}
			ImGui.sameLine(0.0f, 4.0f);
			if (ImGuiTheme.chromeButton("##c_1p", null, "1P", bw, 27.0f,
					cur == CameraMode.FIRST_PERSON ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.selectCameraMode(CameraMode.FIRST_PERSON);
			}
			ImGui.sameLine(0.0f, 4.0f);
			if (ImGuiTheme.chromeButton("##c_3p", null, "3P", bw, 27.0f,
					cur == CameraMode.SPECTATOR_FOLLOW ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.selectCameraMode(CameraMode.SPECTATOR_FOLLOW);
			}

			if (ImGuiTheme.chromeButton("##c_find", "target", "Find Player", w, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				ReplayCameraController.setMode(client, CameraMode.FREECAM);
				ReplayCameraController.focusOnPlayer(client);
			}
			if (ImGuiTheme.chromeButton("##c_fly", "camera", "Fly Mode (Hide UI)", w, 28.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
				editor.enterFlyMode();
			}
			ImGui.unindent(4.0f);
		}

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		if (ImGuiTheme.collapsibleSection("##sec_cam_path", "Camera Path", OPEN_CAM_PATH)) {
			ImGui.indent(4.0f);
			float w = ImGui.getContentRegionAvailX();
			ReplayProject project = ReplayManager.activeProject();
			if (project != null) {
				if (ImGuiTheme.chromeButton("##cp_add", "plus", "Add Keyframe", w, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
					editor.addCameraKeyframe();
				}
				boolean follow = project.useCameraPath();
				if (ImGuiTheme.customCheckbox("##cp_follow", "Follow Path", follow) != follow) {
					project.setUseCameraPath(!follow);
					project.save();
				}
				boolean show3d = project.showCameraPath();
				if (ImGuiTheme.customCheckbox("##cp_show3d", "Show 3D Path", show3d) != show3d) {
					project.setShowCameraPath(!show3d);
					project.save();
				}
				List<CameraPath.CameraKeyframe> camKfs = project.sortedCameraKeyframes();
				int selIdx = editor.selectedCamKf();
				if (selIdx >= 0 && selIdx < camKfs.size()) {
					CameraPath.CameraKeyframe kf = camKfs.get(selIdx);
					CameraPath.Easing[] easings = CameraPath.Easing.values();
					if (ImGuiTheme.beginPropertyTable("##cp_props")) {
						ImGuiTheme.propertyRowLabel("Easing");
						if (ImGuiTheme.beginModernCombo("##cp_ease", kf.easing().name(), -1.0f)) {
							for (CameraPath.Easing e : easings) {
								if (ImGui.selectable(e.name(), e == kf.easing())) {
									editor.setSelectedCameraKeyframeEasing(e);
								}
							}
							ImGuiTheme.endModernCombo();
						}
						ImGuiTheme.propertyRowLabel("FOV");
						float[] fov = {kf.fov() > 0.0f ? kf.fov() : 70.0f};
						if (ImGuiTheme.thinSliderFloat("##cp_fov", fov, 20.0f, 150.0f, -1.0f)) {
							editor.setSelectedCameraKeyframeFov(fov[0]);
							ReplayCameraController.setFovOverride(fov[0]);
						}
						ImGuiTheme.tooltip(kf.fov() > 0.0f ? Math.round(kf.fov()) + " deg" : "Default");
						ImGui.endTable();
					}
					float half = (w - 4.0f) * 0.5f;
					if (ImGuiTheme.chromeButton("##cp_upd", null, "Update Pose", half, 26.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
						editor.updateSelectedCameraKeyframePose();
					}
					ImGui.sameLine(0.0f, 4.0f);
					if (ImGuiTheme.chromeButton("##cp_del", "trash", "Delete", half, 26.0f, ImGuiTheme.ButtonKind.DANGER)) {
						editor.deleteSelectedCameraKeyframe();
					}
				} else {
					ImGui.textColored(ImGuiTheme.TEXT_MUTED, camKfs.size() + " keyframe(s)");
				}
			}
			ImGui.unindent(4.0f);
		}

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		if (ImGuiTheme.collapsibleSection("##sec_fly", "Fly Cam", OPEN_FLY)) {
			ImGui.indent(4.0f);
			float w = ImGui.getContentRegionAvailX();
			if (ImGuiTheme.beginPropertyTable("##cam_props")) {
				ImGuiTheme.propertyRowLabel("Speed");
				float[] spd = {(float) ReplayCameraController.flySpeed()};
				if (ImGuiTheme.thinSliderFloat("##c_spd", spd, 1.0f, 60.0f, -1.0f)) {
					ReplayCameraController.setFlySpeed(spd[0]);
				}
				ImGuiTheme.tooltip(String.format("%.1f b/s", spd[0]));

				ImGuiTheme.propertyRowLabel("Roll");
				float[] roll = {ReplayCameraController.roll()};
				if (ImGuiTheme.thinSliderFloat("##c_roll", roll, -45.0f, 45.0f, -1.0f)) {
					if (!ReplayCameraController.isFreecam()) {
						editor.selectCameraMode(CameraMode.FREECAM);
					}
					ReplayCameraController.setRoll(roll[0]);
				}
				ImGuiTheme.tooltip(String.format("%+.0f deg", roll[0]));

				ImGuiTheme.propertyRowLabel("Shake");
				int[] shake = {Math.round(editor.fxShake() * 100.0f)};
				if (ImGuiTheme.thinSliderInt("##c_shake", shake, 0, 100, -1.0f)) {
					editor.setFxShake(shake[0] / 100.0f);
				}
				ImGuiTheme.tooltip(shake[0] + "%");
				ImGui.endTable();
			}
			if (ImGuiTheme.chromeButton("##c_r0", null, "Reset Roll (0 deg)", w, 26.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				ReplayCameraController.setRoll(0.0f);
			}
			ImGui.unindent(4.0f);
		}

		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		if (ImGuiTheme.collapsibleSection("##sec_cuts", "Clip & Cuts", OPEN_CUTS)) {
			ImGui.indent(4.0f);
			float w = ImGui.getContentRegionAvailX();
			if (ImGuiTheme.chromeButton("##c_split", "scissors", "Split at Playhead", w, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.splitAtPlayhead();
			}
			if (ImGuiTheme.chromeButton("##c_sspd", null, "Segment Speed: " + editor.selectedSpeedText(), w, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.cycleSelectedSegmentSpeed();
			}
			int undoCount = editor.undoCount();
			ImGui.beginDisabled(undoCount == 0);
			if (ImGuiTheme.chromeButton("##c_undo", "undo", "Undo" + (undoCount == 0 ? "" : " (" + undoCount + ")"),
					w, 27.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.undoEdit();
			}
			ImGui.endDisabled();
			if (ImGuiTheme.chromeButton("##c_reset", "trash", "Reset Cuts", w, 27.0f, ImGuiTheme.ButtonKind.DANGER)) {
				editor.resetAllCuts();
			}
			ImGui.unindent(4.0f);
		}
	}

	private static String truncate(String s, int max) {
		if (s == null || s.length() <= max) {
			return s == null ? "" : s;
		}
		return s.substring(0, Math.max(1, max - 3)) + "...";
	}
}
