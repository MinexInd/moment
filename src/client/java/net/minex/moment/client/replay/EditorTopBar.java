package net.minex.moment.client.replay;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImVec2;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import net.minecraft.client.MinecraftClient;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiTheme;

final class EditorTopBar {
	static final float HEIGHT = 38.0f;

	private EditorTopBar() {
	}

	static void draw(ReplayEditorScreen editor, MinecraftClient client, float displayW) {
		int flags = ImGuiWindowFlags.NoTitleBar
				| ImGuiWindowFlags.NoResize
				| ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse
				| ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar
				| ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.setNextWindowPos(0.0f, 0.0f, ImGuiCond.Always);
		ImGui.setNextWindowSize(displayW, HEIGHT, ImGuiCond.Always);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowRounding, 0.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowBorderSize, 0.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 10.0f, 6.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 6.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.WindowBg, ImGuiTheme.abgr(0xFA14151B));
		try {
			if (!ImGui.begin("##editor_topbar", flags)) {
				return;
			}
			ImDrawList dl = ImGui.getWindowDrawList();
			dl.addLine(0.0f, HEIGHT - 1.0f, displayW, HEIGHT - 1.0f, ImGuiTheme.BORDER, 1.0f);

			float bh = HEIGHT - 12.0f;
			boolean roomy = displayW >= 960.0f;

			if (ImGuiTheme.chromeButton("##tb_replays", "library", roomy ? "Replays" : "Clips",
					roomy ? "chevron_down" : null, 0.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.openLibrary();
			}
			ImGuiTheme.tooltip("Return to Moment Library");
			ImGui.sameLine();

			if (ImGuiTheme.chromeButton("##tb_shaders", "shader", roomy ? "Shaders" : "FX",
					0.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.openVisuals();
			}
			ImGuiTheme.tooltip("Shaders, resource packs and render settings");
			ImGui.sameLine();

			if (ImGuiTheme.chromeButton("##tb_export", "export", "Export",
					0.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.openExport();
			}
			ImGuiTheme.tooltip("Export clip to MP4/MKV");

			float leftEnd = ImGui.getItemRectMaxX();

			CameraMode mode = ReplayCameraController.mode();
			boolean isFreecam = mode == CameraMode.FREECAM;
			boolean isSpectating = ReplayCameraController.isSpectatingPlayer();
			String specLabel = spectateLabel(roomy);
			String freeLbl = roomy ? "Free Cam" : "Free";
			boolean showFov = displayW >= 1020.0f;
			boolean showFind = isFreecam && displayW >= 860.0f;

			float wFly = roomy ? 68.0f : 56.0f;
			float wInsp = roomy ? 106.0f : 78.0f;
			float wHide = roomy ? 104.0f : 68.0f;
			float wHelp = 26.0f;
			float rw = wFly + wInsp + wHide + wHelp + 18.0f;
			float rightReserve = rw + 20.0f;
			float estMidW = (roomy ? 104.0f : 72.0f) + (roomy ? 96.0f : 64.0f)
					+ (showFind ? (roomy ? 82.0f : 36.0f) : 0.0f)
					+ (showFov ? 190.0f : 0.0f);
			float cx = Math.max(leftEnd + 12.0f, (displayW - estMidW) * 0.5f);
			if (cx + estMidW < displayW - rightReserve) {
				ImGui.sameLine();
				ImGui.setCursorPosX(cx);
				if (ImGuiTheme.chromeButton("##tb_free", "camera", freeLbl, 0.0f, bh,
						isFreecam ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
					editor.selectCameraMode(CameraMode.FREECAM);
				}
				ImGui.sameLine();
				if (ImGuiTheme.chromeButton("##tb_spec", "target", specLabel, 0.0f, bh,
						isSpectating ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
					editor.handleSpectateButton();
				}
				ImGuiTheme.tooltip("Switch Free Cam / Player POV (V). Click again for 1P / 3P");
				if (showFind) {
					ImGui.sameLine();
					if (ImGuiTheme.chromeButton("##tb_find", "target", roomy ? "Find" : "", 0.0f, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
						ReplayCameraController.focusOnPlayer(client);
					}
					ImGuiTheme.tooltip("Snap Free Cam behind recorded player");
				}
				if (showFov) {
					ImGui.sameLine(0.0f, 12.0f);
					ImGui.pushFont(ImGuiBackend.fontSmall());
					ImGui.setCursorPosY(6.0f + (bh - ImGui.getTextLineHeight()) * 0.5f);
					ImGui.textColored(ImGuiTheme.TEXT_DIM, "FOV: " + Math.round(editor.fovOverrideValue()) + "\u00B0");
					ImGui.popFont();
					ImGui.sameLine(0.0f, 8.0f);
					ImGui.setCursorPosY(6.0f + (bh - 23.0f) * 0.5f);
					int[] fov = {Math.round(editor.fovOverrideValue())};
					if (ImGuiTheme.thinSliderInt("##tb_fov", fov, 30, 120, 108.0f)) {
						editor.setFovOverrideEnabled(true);
						editor.setFovOverrideValue(fov[0]);
					}
				}
			}

			String inspLbl = roomy ? "Inspector" : "Panel";
			String hideLbl = roomy ? "Hide UI" : "Hide";
			ImGui.sameLine();
			ImGui.setCursorPos(Math.max(leftEnd + 8.0f, displayW - rw - 10.0f), 6.0f);
			if (ImGuiTheme.chromeButton("##tb_fly", "camera", "Fly", wFly, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.enterFlyMode();
			}
			ImGuiTheme.tooltip("Fly freely with movement keys (press M to return)");
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tb_insp", "sliders", inspLbl, wInsp, bh,
					editor.isInspectorOpen() ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.toggleInspector();
			}
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tb_hide", "eye_off", hideLbl, roomy ? "chevron_right" : null,
					wHide, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
				editor.toggleCleanPreview();
			}
			ImGuiTheme.tooltip("Hide UI (F1)");
			ImGui.sameLine();
			if (ImGuiTheme.chromeButton("##tb_help", "info", "", wHelp, bh,
					editor.isHelpOpen() ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.GHOST)) {
				editor.toggleHelp();
			}
			ImGuiTheme.tooltip("Shortcuts (H)");
		} finally {
			ImGui.end();
			ImGui.popStyleColor();
			ImGui.popStyleVar(4);
		}
	}

	static void drawCleanPreviewBadge(float displayW) {
		String text = "Hide UI  |  F1 / Esc / click to restore";
		ImVec2 ts = ImGui.calcTextSize(text);
		float bw = ts.x + 18.0f;
		float bh = ts.y + 10.0f;
		float x = (displayW - bw) * 0.5f;
		float y = 10.0f;
		ImDrawList dl = ImGui.getForegroundDrawList();
		dl.addRectFilled(x, y, x + bw, y + bh, ImGuiTheme.BG_SHELL, 5.0f);
		dl.addRect(x, y, x + bw, y + bh, ImGuiTheme.BORDER_STRONG, 5.0f, 0, 1.0f);
		dl.addText(x + 9.0f, y + 5.0f, ImGuiTheme.TEXT_DIM, text);
	}

	private static String spectateLabel(boolean roomy) {
		if (ReplayCameraController.isFirstPersonPov()) {
			return roomy ? "POV: 1P" : "1P";
		}
		if (ReplayCameraController.isSpectatingPlayer()) {
			return roomy ? "POV: 3P" : "3P";
		}
		return roomy ? "Spectate" : "POV";
	}
}
