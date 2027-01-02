package net.minex.moment.client.replay;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;
import net.minecraft.client.CloudStatus;
//? if >=1.21.11 {
import net.minecraft.client.GraphicsPreset;
//? } else {
/*import net.minecraft.client.GraphicsStatus;*/
//? }
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiIcons;
import net.minex.moment.client.imgui.ImGuiScreen;
import net.minex.moment.client.imgui.ImGuiTheme;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class RenderSettingsScreen extends ImGuiScreen {
	private static final String[] WEATHER_OPTIONS = {"RECORDED", "CLEAR", "RAIN", "THUNDER"};
	private static final String[] LEFT_TABS = {"Shaders", "Resource Packs"};

	private final Screen parent;
	private final Path file;
	private final String replayId;
	private final String fileName;
	private final long keyframeAtMs;
	private final boolean keyframeMode;
	private final ReplayProject project;
	private final RenderProfile profile;
	private final List<String> shaderPacks;
	private final ImString filterBuf = new ImString(128);
	private int leftTabIndex;
	private float leftSplitRatio = 0.45f;
	private List<Pack> cachedPacks;
	private final String initialShaderPack;
	private boolean saved;
	private boolean shaderPreviewed;

	public RenderSettingsScreen(Screen parent, ReplayEntry entry) {
		this(parent, entry.file(), entry.id(), -1, null);
	}

	public RenderSettingsScreen(Screen parent, Path file, String replayId, long keyframeAtMs) {
		this(parent, file, replayId, keyframeAtMs, null);
	}

	public RenderSettingsScreen(Screen parent, Path file, String replayId, long keyframeAtMs, ReplayProject project) {
		super(Component.translatable("moment.render.title"));
		this.parent = parent;
		this.file = file;
		this.replayId = replayId;
		this.fileName = file == null ? "" : file.getFileName().toString();
		this.keyframeAtMs = keyframeAtMs;
		this.keyframeMode = keyframeAtMs >= 0;
		this.project = project;
		RenderProfile loaded = RenderProfiles.load(replayId);
		this.profile = keyframeMode ? loaded.resolveAt(keyframeAtMs) : loaded;
		this.initialShaderPack = this.profile.shaderPack;
		this.shaderPacks = ShaderPacks.list();
		this.leftTabIndex = ShaderPacks.available() ? 0 : 1;
	}

	private void livePreviewNonShader() {
		if (!ReplayManager.isActive() || this.minecraft == null) {
			return;
		}
		RenderProfile preview = profile.copyOptions();
		preview.shaderPack = null;
		preview.resourcePacks = null;
		RenderProfiles.applyState(this.minecraft, preview);
	}

	private void previewShaderNow() {
		if (!ReplayManager.isActive()) {
			return;
		}
		shaderPreviewed = true;
		String targetPack = profile.shaderPack;
		ImGuiBackend.runAfterFrame(() -> {
			if (targetPack == null) {
				RenderProfiles.Snapshot baseline = ReplayManager.baselineRenderSnapshot();
				if (baseline != null && ShaderPacks.wasTouchedInSession()) {
					ShaderPacks.restoreState(baseline.shaderState());
				}
			} else {
				ShaderPacks.apply(targetPack);
			}
		});
	}

	private String shaderSummaryText() {
		if (!ShaderPacks.available()) {
			return "Iris not installed";
		}
		if (profile.shaderPack == null) {
			return "Shader: Keep game setting";
		}
		if (profile.shaderPack.isEmpty()) {
			return "Shader: Off (Vanilla)";
		}
		return "Shader: " + profile.shaderPack;
	}

	private void save() {
		saved = true;
		if (keyframeMode) {
			RenderProfiles.saveKeyframe(replayId, keyframeAtMs, profile);
			ReplayManager.refreshKeyframes(this.minecraft);
			return;
		}
		RenderProfiles.save(replayId, profile);
		if (ReplayManager.isActive()) {
			ReplayManager.refreshKeyframes(this.minecraft);
		}
	}

	private void reset() {
		profile.resourcePacks = null;
		profile.shaderPack = null;
		profile.fov = null;
		profile.renderDistance = null;
		profile.simulationDistance = null;
		profile.gamma = null;
		profile.smoothLighting = null;
		profile.bobbing = null;
		profile.entityShadows = null;
		profile.graphics = null;
		profile.particles = null;
		profile.clouds = null;
		profile.timeOfDay = null;
		profile.weather = null;
		profile.hideHudInFreecam = null;
		RenderProfiles.save(replayId, profile);
		if (ReplayManager.isActive() && this.minecraft != null) {
			RenderProfiles.Snapshot baseline = ReplayManager.baselineRenderSnapshot();
			if (baseline != null) {
				RenderProfiles.restore(this.minecraft, baseline);
			}
			ReplayManager.refreshKeyframes(this.minecraft);
		}
	}

	@Override
	public void onClose() {
		if (!saved && shaderPreviewed && ReplayManager.isActive()) {
			String revertPack = initialShaderPack;
			ImGuiBackend.runAfterFrame(() -> {
				if (revertPack == null) {
					RenderProfiles.Snapshot baseline = ReplayManager.baselineRenderSnapshot();
					if (baseline != null && ShaderPacks.wasTouchedInSession()) {
						ShaderPacks.restoreState(baseline.shaderState());
					}
				} else {
					ShaderPacks.apply(revertPack);
				}
			});
		}
		if (this.minecraft != null) {
			VersionCompat.setScreen(this.minecraft, parent);
		}
	}

	@Override
	public void buildImGui(Minecraft client) {
		if (cachedPacks == null) {
			cachedPacks = client.getResourcePackRepository().getAvailablePacks().stream()
					.filter(pack -> !pack.isFixedPosition())
					.filter(pack -> pack.getPackSource() == PackSource.DEFAULT)
					.sorted(Comparator.comparing(pack -> pack.getTitle().getString(), String.CASE_INSENSITIVE_ORDER))
					.toList();
		}

		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();
		ImDrawList bg = ImGui.getBackgroundDrawList();
		bg.addRectFilled(0, 0, dw, dh, ImGuiTheme.SCRIM);

		float winW = Math.min(860.0f, Math.max(580.0f, dw - 64.0f));
		float winH = Math.min(540.0f, Math.max(380.0f, dh - 64.0f));
		ImGui.setNextWindowPos((dw - winW) * 0.5f, (dh - winH) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(winW, winH, ImGuiCond.Always);

		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;

		String title = keyframeMode
				? "Effects Keyframe (" + ImGuiTheme.formatClock(keyframeAtMs) + ")"
				: "Shaders, Packs & Effects";
		ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		boolean closeClicked = false;
		if (ImGui.begin("##render_settings", flags)) {
			ImGuiTheme.drawWindowShadow();
			float headerH = 38.0f;
			closeClicked = ImGuiTheme.windowHeader("##ren_hdr", "shader", title, headerH);

			float pad = 14.0f;
			float innerW = winW - pad * 2.0f;
			ImGui.setCursorPos(pad, headerH + 8.0f);
			ImGui.pushFont(ImGuiBackend.fontSmall());
			String sub = fileName.isEmpty() ? shaderSummaryText() : fileName + "  |  " + shaderSummaryText();
			ImGui.textColored(ImGuiTheme.TEXT_MUTED, sub);
			ImGui.popFont();

			float gap = 12.0f;
			float minLeft = 200.0f;
			float maxLeft = Math.max(minLeft, innerW - 250.0f);
			float leftW = Math.max(minLeft, Math.min(maxLeft, (innerW - gap) * leftSplitRatio));
			float bodyTop = headerH + 32.0f;
			float bodyH = Math.max(170.0f, winH - bodyTop - 54.0f);
			float wx = ImGui.getWindowPosX();
			float wy = ImGui.getWindowPosY();

			ImGui.setCursorPos(pad, bodyTop);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_SIDEBAR);
			if (ImGui.beginChild("##render_left", leftW, bodyH, false)) {
				leftTabIndex = ImGuiTheme.underlineTabs("##render_ltabs", LEFT_TABS, leftTabIndex, 30.0f);
				ImGui.indent(8.0f);
				ImGuiTheme.searchBox("##render_filter",
						leftTabIndex == 0 ? "Filter shaders..." : "Filter resource packs...",
						filterBuf, leftW - 16.0f);
				ImGui.spacing();

				String q = filterBuf.get().trim().toLowerCase(Locale.ROOT);
				if (leftTabIndex == 0) {
					drawShadersList(q);
				} else {
					drawPacksList(client, q);
				}
				ImGui.unindent(8.0f);
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			float splitX = wx + pad + leftW + gap * 0.5f;
			float splitDx = ImGuiTheme.verticalSplitter("##ren_split", splitX, wy + bodyTop, bodyH);
			if (splitDx != 0.0f) {
				float nextLeft = Math.max(minLeft, Math.min(maxLeft, leftW + splitDx));
				leftSplitRatio = nextLeft / Math.max(1.0f, innerW - gap);
			}

			ImGui.setCursorPos(pad + leftW + gap, bodyTop);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_PANEL_SOLID);
			if (ImGui.beginChild("##render_right", Math.max(180.0f, innerW - leftW - gap), bodyH, false)) {
				drawVisualsPane(client);
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			ImGui.setCursorPos(pad, winH - 42.0f);
			ImGui.beginGroup();
			drawFooterButtons(client, innerW);
			ImGui.endGroup();
		}
		ImGui.end();
		ImGui.popStyleColor();
		ImGui.popStyleVar();
		if (closeClicked) {
			onClose();
		}
	}

	private void drawShadersList(String query) {
		boolean showPreviewBar = ReplayManager.isActive() && ShaderPacks.available();
		float listH = Math.max(80.0f, ImGui.getContentRegionAvailY() - (showPreviewBar ? 38.0f : 6.0f));
		ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_CARD);
		if (ImGui.beginChild("##shader_list", 0.0f, listH, false)) {
			ImGui.indent(6.0f);
			ImGui.spacing();
			if (!ShaderPacks.available()) {
				ImGui.textColored(ImGuiTheme.TEXT_MUTED, "Iris shader loader is not installed.");
			} else {
				drawShaderRow(null, "Keep Game Setting", "Follow global Iris setting");
				drawShaderRow("", "Off (Vanilla)", "Disable shaders for this replay");
				for (String pack : shaderPacks) {
					if (!query.isEmpty() && !pack.toLowerCase(Locale.ROOT).contains(query)) {
						continue;
					}
					drawShaderRow(pack, pack, null);
				}
			}
			ImGui.unindent(6.0f);
		}
		ImGui.endChild();
		ImGui.popStyleColor();

		if (showPreviewBar) {
			ImGui.spacing();
			float gap = 6.0f;
			float bw = (ImGui.getContentRegionAvailX() - gap) * 0.5f;
			if (ImGuiTheme.chromeButton("##sh_prev", null, "Preview Now", bw, 28.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				previewShaderNow();
			}
			ImGuiTheme.tooltip("Load the selected shader in the live replay viewport");
			ImGui.sameLine(0.0f, gap);
			if (ImGuiTheme.chromeButton("##sh_off", null, "Shaders Off", bw, 28.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				profile.shaderPack = "";
				previewShaderNow();
			}
		}
	}

	private void drawShaderRow(String value, String label, String hint) {
		boolean active = Objects.equals(profile.shaderPack, value);
		float w = Math.max(60.0f, ImGui.getContentRegionAvailX() - 6.0f);
		float h = 28.0f;
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		String id = "##sh_" + (value == null ? "__keep__" : (value.isEmpty() ? "__off__" : value));
		boolean clicked = ImGui.invisibleButton(id, w, h);
		boolean hovered = ImGui.isItemHovered();
		boolean dbl = hovered && ImGui.isMouseDoubleClicked(0);

		ImDrawList dl = ImGui.getWindowDrawList();
		if (active) {
			dl.addRectFilled(x, y, x + w, y + h, ImGuiTheme.ACCENT_SOFT, 4.0f);
		} else if (hovered) {
			dl.addRectFilled(x, y, x + w, y + h, ImGuiTheme.abgr(0x12FFFFFF), 4.0f);
		}
		dl.addText(x + 8.0f, y + (h - ImGui.getTextLineHeight()) * 0.5f,
				active ? ImGuiTheme.ACCENT_GLOW : (hovered ? ImGuiTheme.TEXT : ImGuiTheme.TEXT_DIM), label);
		if (clicked) {
			profile.shaderPack = value;
		}
		if (dbl && ReplayManager.isActive()) {
			profile.shaderPack = value;
			previewShaderNow();
		}
		if (hint != null) {
			ImGuiTheme.tooltip(hint);
		}
	}

	private void drawPacksList(Minecraft client, String query) {
		ImGui.pushStyleColor(ImGuiCol.ChildBg, ImGuiTheme.BG_CARD);
		if (ImGui.beginChild("##pack_list", 0.0f, Math.max(80.0f, ImGui.getContentRegionAvailY() - 6.0f), false)) {
			if (cachedPacks == null || cachedPacks.isEmpty()) {
				ImGui.textColored(ImGuiTheme.TEXT_MUTED, "No external resource packs found.");
			} else {
				for (Pack pack : cachedPacks) {
					String name = pack.getTitle().getString();
					if (!query.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(query)) {
						continue;
					}
					boolean on = profile.resourcePacks == null
							? client.options.resourcePacks.contains(pack.getId())
							: profile.resourcePacks.contains(pack.getId());
					float w = ImGui.getContentRegionAvailX();
					float h = 28.0f;
					float x = ImGui.getCursorScreenPosX();
					float y = ImGui.getCursorScreenPosY();
					boolean clicked = ImGui.invisibleButton("##pk_" + pack.getId(), w, h);
					boolean hovered = ImGui.isItemHovered();

					ImDrawList dl = ImGui.getWindowDrawList();
					if (on || hovered) {
						dl.addRectFilled(x, y, x + w, y + h,
								on ? ImGuiTheme.ACCENT_SOFT : ImGuiTheme.BG_HOVER, 4.0f);
					}
					if (on) {
						dl.addRect(x, y, x + w, y + h, ImGuiTheme.ACCENT_HOVER, 4.0f, 0, 1.0f);
					}
					float bx = x + 8.0f;
					float by = y + (h - 14.0f) * 0.5f;
					dl.addRectFilled(bx, by, bx + 14.0f, by + 14.0f,
							on ? ImGuiTheme.ACCENT : ImGuiTheme.BG_CARD, 3.0f);
					dl.addRect(bx, by, bx + 14.0f, by + 14.0f,
							on ? ImGuiTheme.ACCENT_GLOW : ImGuiTheme.BORDER_STRONG, 3.0f, 0, 1.0f);
					if (on) {
						ImGuiIcons.draw(dl, "check", bx + 2.0f, by + 2.0f, 10.0f, ImGuiTheme.TEXT);
					}
					dl.addText(bx + 22.0f, y + (h - ImGui.getTextLineHeight()) * 0.5f,
							on ? ImGuiTheme.TEXT : ImGuiTheme.TEXT_DIM, name);
					if (clicked) {
						if (profile.resourcePacks == null) {
							profile.resourcePacks = new ArrayList<>(client.options.resourcePacks);
						}
						if (!profile.resourcePacks.remove(pack.getId())) {
							profile.resourcePacks.add(pack.getId());
						}
					}
				}
			}
		}
		ImGui.endChild();
		ImGui.popStyleColor();
	}

	private void drawVisualsPane(Minecraft client) {
		ImGuiTheme.sectionTitle("sliders", "Visuals & Environment");
		ImGui.spacing();

		if (ImGuiTheme.beginPropertyTable("##render_props")) {
			ImGuiTheme.propertyRowLabel("FOV");
			int[] fov = {profile.fov == null ? client.options.fov().get() : profile.fov};
			if (ImGuiTheme.thinSliderInt("##fov", fov, 30, 120, -1.0f)) {
				profile.fov = fov[0];
				livePreviewNonShader();
			}
			ImGuiTheme.tooltip(fov[0] + " deg");

			ImGuiTheme.propertyRowLabel("Distance");
			int[] rd = {profile.renderDistance == null ? client.options.renderDistance().get() : profile.renderDistance};
			if (ImGuiTheme.thinSliderInt("##rd", rd, 2, 32, -1.0f)) {
				profile.renderDistance = rd[0];
				livePreviewNonShader();
			}
			ImGuiTheme.tooltip(rd[0] + " chunks");

			ImGuiTheme.propertyRowLabel("Brightness");
			int[] gamma = {(int) Math.round((profile.gamma == null ? client.options.gamma().get() : profile.gamma) * 100.0)};
			if (ImGuiTheme.thinSliderInt("##gamma", gamma, 0, 100, -1.0f)) {
				profile.gamma = gamma[0] / 100.0;
				livePreviewNonShader();
			}
			ImGuiTheme.tooltip(gamma[0] + "%");

			ImGuiTheme.propertyRowLabel("Time");
			int initTime = profile.timeOfDay == null ? -1 : (int) (profile.timeOfDay % 24000L);
			int[] tod = {initTime};
			if (ImGuiTheme.thinSliderInt("##time", tod, -1, 24000, -1.0f)) {
				profile.timeOfDay = tod[0] < 0 ? null : (long) tod[0];
				livePreviewNonShader();
			}
			ImGuiTheme.tooltip(initTime < 0 ? "Recorded" : tod[0] + " ticks");

			ImGuiTheme.propertyRowLabel("Weather");
			String curWeather = profile.weather == null || profile.weather.isBlank() ? "RECORDED" : profile.weather;
			if (ImGuiTheme.beginModernCombo("##weather", ReplayEditorScreen.formatTitleCase(curWeather), -1.0f)) {
				for (String opt : WEATHER_OPTIONS) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(opt), opt.equalsIgnoreCase(curWeather))) {
						profile.weather = "RECORDED".equals(opt) ? null : opt;
						livePreviewNonShader();
					}
				}
				ImGuiTheme.endModernCombo();
			}

			ImGuiTheme.propertyRowLabel("Graphics");
			//? if >=1.21.11 {
			String curGfx = profile.graphics == null ? client.options.graphicsPreset().get().name() : profile.graphics;
			if (ImGuiTheme.beginModernCombo("##gfx", ReplayEditorScreen.formatTitleCase(curGfx), -1.0f)) {
				for (GraphicsPreset gm : GraphicsPreset.values()) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(gm.name()), gm.name().equals(curGfx))) {
						profile.graphics = gm.name();
					}
				}
				ImGuiTheme.endModernCombo();
			}
			//? } else {
			/*String curGfx = profile.graphics == null ? client.options.graphicsMode().get().name() : profile.graphics;
			if (ImGuiTheme.beginModernCombo("##gfx", ReplayEditorScreen.formatTitleCase(curGfx), -1.0f)) {
				for (GraphicsStatus gm : GraphicsStatus.values()) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(gm.name()), gm.name().equals(curGfx))) {
						profile.graphics = gm.name();
					}
				}
				ImGuiTheme.endModernCombo();
			}*/
			//? }

			ImGuiTheme.propertyRowLabel("Particles");
			String curPart = profile.particles == null ? client.options.particles().get().name() : profile.particles;
			if (ImGuiTheme.beginModernCombo("##particles", ReplayEditorScreen.formatTitleCase(curPart), -1.0f)) {
				for (ParticleStatus pm : ParticleStatus.values()) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(pm.name()), pm.name().equals(curPart))) {
						profile.particles = pm.name();
					}
				}
				ImGuiTheme.endModernCombo();
			}

			ImGuiTheme.propertyRowLabel("Clouds");
			String curClouds = profile.clouds == null ? client.options.cloudStatus().get().name() : profile.clouds;
			if (ImGuiTheme.beginModernCombo("##clouds", ReplayEditorScreen.formatTitleCase(curClouds), -1.0f)) {
				for (CloudStatus cm : CloudStatus.values()) {
					if (ImGui.selectable(ReplayEditorScreen.formatTitleCase(cm.name()), cm.name().equals(curClouds))) {
						profile.clouds = cm.name();
					}
				}
				ImGuiTheme.endModernCombo();
			}
			ImGui.endTable();
		}

		ImGui.spacing();
		boolean ao = profile.smoothLighting == null ? client.options.ambientOcclusion().get() : profile.smoothLighting;
		boolean nextAo = ImGuiTheme.miniSwitch("##ao", "Smooth Lighting", ao);
		if (nextAo != ao) {
			profile.smoothLighting = nextAo;
		}
		boolean bob = profile.bobbing == null ? client.options.bobView().get() : profile.bobbing;
		boolean nextBob = ImGuiTheme.miniSwitch("##bob", "View Bobbing", bob);
		if (nextBob != bob) {
			profile.bobbing = nextBob;
		}
	}

	private void drawFooterButtons(Minecraft client, float avail) {
		float gap = 8.0f;
		float bh = 30.0f;
		if (keyframeMode) {
			float bw = (avail - gap) * 0.5f;
			if (ImGuiTheme.chromeButton("##rf_savekf", null, "Save Keyframe", bw, bh, ImGuiTheme.ButtonKind.PRIMARY)) {
				save();
				onClose();
			}
			ImGui.sameLine(0.0f, gap);
			if (ImGuiTheme.chromeButton("##rf_back", null, "Back", bw, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				onClose();
			}
			return;
		}
		if (ReplayManager.isActive()) {
			float wApply = avail * 0.44f;
			float wReset = avail * 0.28f;
			float wBack = avail - wApply - wReset - gap * 2.0f;
			if (ImGuiTheme.chromeButton("##rf_apply", null, "Apply", wApply, bh, ImGuiTheme.ButtonKind.PRIMARY)) {
				save();
				onClose();
			}
			ImGui.sameLine(0.0f, gap);
			if (ImGuiTheme.chromeButton("##rf_reset", null, "Reset", wReset, bh, ImGuiTheme.ButtonKind.DANGER)) {
				reset();
			}
			ImGui.sameLine(0.0f, gap);
			if (ImGuiTheme.chromeButton("##rf_back", null, "Back", wBack, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				onClose();
			}
			return;
		}
		float wPlay = avail * 0.34f;
		float wSave = avail * 0.24f;
		float wReset = avail * 0.21f;
		float wBack = avail - wPlay - wSave - wReset - gap * 3.0f;
		if (ImGuiTheme.chromeButton("##rf_play", "play", "Save & Edit", wPlay, bh, ImGuiTheme.ButtonKind.PRIMARY)) {
			save();
			ImGuiBackend.runAfterFrame(() -> {
				VersionCompat.setScreen(client, null);
				if (project != null) {
					ReplayManager.playProject(client, project);
				} else {
					ReplayManager.playInEditor(client, file);
				}
			});
		}
		ImGui.sameLine(0.0f, gap);
		if (ImGuiTheme.chromeButton("##rf_save", null, "Save", wSave, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			save();
			onClose();
		}
		ImGui.sameLine(0.0f, gap);
		if (ImGuiTheme.chromeButton("##rf_reset", null, "Reset", wReset, bh, ImGuiTheme.ButtonKind.DANGER)) {
			reset();
		}
		ImGui.sameLine(0.0f, gap);
		if (ImGuiTheme.chromeButton("##rf_back", null, "Back", wBack, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			onClose();
		}
	}
}
