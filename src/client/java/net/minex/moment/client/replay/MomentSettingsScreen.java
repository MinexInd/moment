package net.minex.moment.client.replay;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiWindowFlags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minex.moment.client.MomentClient;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiScreen;
import net.minex.moment.client.imgui.ImGuiTheme;

public final class MomentSettingsScreen extends ImGuiScreen {
	private static final int[] SHADOW_DURATIONS = {15, 30, 60, 120, 300};
	private static final String[] SHADOW_LABELS = {"15s", "30s", "60s", "2m", "5m"};
	private static final String[] HUD_LABELS = {"Top-Right", "Top-Left", "Hidden"};

	private enum Tab { GENERAL, CONTROLS, CREDITS }

	private final Screen parent;
	private boolean autoRecord;
	private boolean keepAcrossServers;
	private boolean shadowMode;
	private int shadowDurationSec;
	private MomentClient.HudPosition hudPosition;
	private Tab tab = Tab.GENERAL;

	public MomentSettingsScreen(Screen parent) {
		super(Component.translatableWithFallback("moment.settings.title", "Moment Settings"));
		this.parent = parent;
		MomentClient.MomentSettings current = MomentClient.settings();
		this.autoRecord = current.autoRecord();
		this.keepAcrossServers = current.keepRecordingAcrossServers();
		this.shadowMode = current.shadowMode();
		this.shadowDurationSec = current.shadowDurationSec();
		this.hudPosition = current.hudPosition();
	}

	private void save() {
		MomentClient.updateSettings(new MomentClient.MomentSettings(
				autoRecord, shadowMode, shadowDurationSec, hudPosition, keepAcrossServers));
	}

	@Override
	public void onClose() {
		save();
		if (this.minecraft != null) {
			VersionCompat.setScreen(this.minecraft, parent);
		}
	}

	@Override
	public void buildImGui(Minecraft client) {
		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();
		ImDrawList bg = ImGui.getBackgroundDrawList();
		bg.addRectFilled(0, 0, dw, dh, ImGuiTheme.SCRIM);

		float winW = Math.min(640.0f, Math.max(480.0f, dw - 64.0f));
		float winH = Math.min(480.0f, Math.max(360.0f, dh - 64.0f));
		ImGui.setNextWindowPos((dw - winW) * 0.5f, (dh - winH) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(winW, winH, ImGuiCond.Always);

		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		boolean closeClicked = false;
		if (ImGui.begin("##moment_settings", flags)) {
			ImGuiTheme.drawWindowShadow();
			float headerH = 38.0f;
			closeClicked = ImGuiTheme.windowHeader("##set_hdr", "gear", "Moment Settings", headerH);

			ImGui.setCursorPos(0.0f, headerH + 1.0f);
			String[] tabNames = {"General", "Controls", "Credits"};
			int nextTab = ImGuiTheme.underlineTabs("##settings_tabs", tabNames, tab.ordinal(), 30.0f);
			if (nextTab != tab.ordinal()) {
				tab = Tab.values()[nextTab];
			}

			ImGui.setCursorPos(16.0f, headerH + 40.0f);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
			if (ImGui.beginChild("##settings_body", winW - 32.0f, winH - headerH - 92.0f, false)) {
				switch (tab) {
					case GENERAL -> drawGeneralTab();
					case CONTROLS -> drawControlsTab();
					case CREDITS -> drawCreditsTab();
				}
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			ImDrawList dl = ImGui.getWindowDrawList();
			float wy = ImGui.getWindowPosY();
			float wx = ImGui.getWindowPosX();
			dl.addLine(wx, wy + winH - 48.0f, wx + winW, wy + winH - 48.0f, ImGuiTheme.BORDER, 1.0f);
			float doneW = 94.0f;
			ImGui.setCursorPos(winW - doneW - 16.0f, winH - 38.0f);
			if (ImGuiTheme.chromeButton("##set_done", null, "Done", doneW, 30.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
				onClose();
			}
		}
		ImGui.end();
		ImGui.popStyleColor();
		ImGui.popStyleVar();
		if (closeClicked) {
			onClose();
		}
	}

	private void drawGeneralTab() {
		ImGuiTheme.sectionTitle("sliders", "Capture & HUD");
		ImGui.spacing();

		boolean nextAuto = ImGuiTheme.toggleSwitch("##auto_rec", "Auto-record when joining a world", autoRecord);
		if (nextAuto != autoRecord) {
			autoRecord = nextAuto;
			save();
		}
		ImGui.textColored(ImGuiTheme.TEXT_MUTED, "Starts capturing in the background so you never miss a moment.");
		ImGui.spacing();

		boolean nextKeep = ImGuiTheme.toggleSwitch("##keep_across_servers", "Keep recording across server hops", keepAcrossServers);
		if (nextKeep != keepAcrossServers) {
			keepAcrossServers = nextKeep;
			save();
		}
		ImGui.textColored(ImGuiTheme.TEXT_MUTED, "Links consecutive worlds and servers into one project timeline.");
		ImGui.spacing();

		boolean nextShadow = ImGuiTheme.toggleSwitch("##shadow_mode", "Instant Clip / Shadow buffer", shadowMode);
		if (nextShadow != shadowMode) {
			shadowMode = nextShadow;
			save();
		}
		ImGui.textColored(ImGuiTheme.TEXT_MUTED, "Keeps a rolling buffer ready for F9 Instant Clips.");
		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();

		ImGui.textColored(ImGuiTheme.TEXT_DIM, "Instant Clip Length");
		int durIdx = 0;
		for (int i = 0; i < SHADOW_DURATIONS.length; i++) {
			if (SHADOW_DURATIONS[i] == shadowDurationSec) {
				durIdx = i;
				break;
			}
		}
		int newDurIdx = ImGuiTheme.segmentedTabs("##shadow_len", SHADOW_LABELS, durIdx, 28.0f);
		if (newDurIdx != durIdx) {
			shadowDurationSec = SHADOW_DURATIONS[newDurIdx];
			save();
		}

		ImGui.spacing();
		ImGui.textColored(ImGuiTheme.TEXT_DIM, "Recording HUD Pill Position");
		int posIdx = hudPosition.ordinal();
		int newPosIdx = ImGuiTheme.segmentedTabs("##hud_pos", HUD_LABELS, posIdx, 28.0f);
		if (newPosIdx != posIdx) {
			hudPosition = MomentClient.HudPosition.values()[newPosIdx];
			save();
		}
	}

	private void drawControlsTab() {
		ImGuiTheme.sectionTitle("camera", "Quick Controls");
		ImGui.spacing();
		String recKey = MomentClient.recordKeyLabel();
		drawShortcutRow(recKey, "Start or stop & save recording");
		drawShortcutRow("F9", "Save Instant Clip (last " + shadowDurationSec + "s)");
		drawShortcutRow("F8", "Drop highlight bookmark");
		drawShortcutRow("F10", "Open Moment Replay Library");
		ImGui.spacing();
		ImGui.separator();
		ImGui.spacing();
		ImGui.textColored(ImGuiTheme.TEXT_DIM, "Studio Editor");
		drawShortcutRow("Space / J", "Play / Pause replay");
		drawShortcutRow("O", "Cycle playback speed");
		drawShortcutRow("V / Shift+V", "Toggle POV / cycle camera mode");
		drawShortcutRow("S / B / Ctrl+B", "Split clip at playhead");
		drawShortcutRow("Delete", "Delete selected clip or env keyframe");
		drawShortcutRow("Ctrl+Z", "Undo last timeline edit");
		drawShortcutRow("F1", "Clean preview (hide editor chrome)");
	}

	private static void drawShortcutRow(String key, String desc) {
		ImGui.pushFont(ImGuiBackend.fontMono());
		ImGui.textColored(ImGuiTheme.ACCENT_GLOW, key);
		ImGui.popFont();
		ImGui.sameLine(154.0f);
		ImGui.textColored(ImGuiTheme.TEXT_DIM, desc);
	}

	private static void drawCreditsTab() {
		ImGuiTheme.sectionTitle("info", "Open-Source Credits");
		ImGui.spacing();
		drawCredit("Dear ImGui", "MIT License", "Omar Cornut (ocornut/imgui)");
		drawCredit("imgui-java", "MIT License", "SpaiR (SpaiR/imgui-java)");
		drawCredit("Inter", "SIL OFL 1.1", "Rasmus Andersson (rsms/inter)");
		drawCredit("JetBrains Mono", "SIL OFL 1.1", "JetBrains s.r.o.");
		drawCredit("zstd-jni", "BSD 2-Clause", "luben/zstd-jni");
		drawCredit("JCTools", "Apache 2.0", "JCTools/JCTools");
		ImGui.spacing();
		ImGui.textColored(ImGuiTheme.TEXT_MUTED, "See THIRD_PARTY_NOTICES.md and META-INF/licenses/ inside the JAR.");
	}

	private static void drawCredit(String name, String license, String author) {
		ImGui.pushFont(ImGuiBackend.fontSemiBold());
		ImGui.textColored(ImGuiTheme.TEXT, name);
		ImGui.popFont();
		ImGui.sameLine(170.0f);
		ImGui.textColored(ImGuiTheme.ACCENT_GLOW, license);
		ImGui.sameLine(292.0f);
		ImGui.textColored(ImGuiTheme.TEXT_DIM, author);
	}
}
