package net.minex.moment.client.export;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiWindowFlags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiIcons;
import net.minex.moment.client.imgui.ImGuiScreen;
import net.minex.moment.client.imgui.ImGuiTheme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public final class ExportCompleteScreen extends ImGuiScreen {
	private final Screen parent;
	private final Path outputFile;
	private final long totalFrames;
	private final double videoSeconds;
	private final long elapsedMs;
	private final String encoderId;
	private final long fileSizeBytes;

	public ExportCompleteScreen(
			Screen parent,
			Path outputFile,
			long totalFrames,
			double videoSeconds,
			long elapsedMs,
			String encoderId
	) {
		super(Component.translatableWithFallback("moment.export.complete.title", "Export Complete"));
		this.parent = parent;
		this.outputFile = outputFile;
		this.totalFrames = totalFrames;
		this.videoSeconds = videoSeconds;
		this.elapsedMs = elapsedMs;
		this.encoderId = encoderId == null ? "" : encoderId;
		this.fileSizeBytes = sizeOf(outputFile);
	}

	private static long sizeOf(Path file) {
		if (file == null) {
			return 0L;
		}
		try {
			return Files.size(file);
		} catch (IOException e) {
			return 0L;
		}
	}

	@Override
	public void onClose() {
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

		float winW = Math.min(540.0f, Math.max(400.0f, dw - 48.0f));
		float winH = 266.0f;
		ImGui.setNextWindowPos((dw - winW) * 0.5f, (dh - winH) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(winW, winH, ImGuiCond.Always);

		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		boolean closeClicked = false;
		if (ImGui.begin("##export_complete", flags)) {
			ImGuiTheme.drawWindowShadow();
			float headerH = 38.0f;
			closeClicked = ImGuiTheme.windowHeader("##ec_hdr", "check", "Export Complete", headerH);

			ImDrawList dl = ImGui.getWindowDrawList();
			float wx = ImGui.getWindowPosX();
			float wy = ImGui.getWindowPosY();
			float pad = 16.0f;
			float innerW = winW - pad * 2.0f;

			float fileY = wy + headerH + 12.0f;
			float fileH = 36.0f;
			dl.addRectFilled(wx + pad, fileY, wx + pad + innerW, fileY + fileH, ImGuiTheme.BG_CARD, 5.0f);
			dl.addRect(wx + pad, fileY, wx + pad + innerW, fileY + fileH, ImGuiTheme.SUCCESS_BORDER, 5.0f, 0, 1.0f);
			ImGuiIcons.draw(dl, "check", wx + pad + 11.0f, fileY + (fileH - 13.0f) * 0.5f, 13.0f, ImGuiTheme.SUCCESS);
			String fileName = outputFile == null ? "" : outputFile.getFileName().toString();
			ImGui.pushFont(ImGuiBackend.fontMedium());
			dl.pushClipRect(wx + pad + 31.0f, fileY, wx + pad + innerW - 10.0f, fileY + fileH, true);
			dl.addText(wx + pad + 32.0f, fileY + (fileH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT, fileName);
			dl.popClipRect();
			ImGui.popFont();
			ImGui.setCursorScreenPos(wx + pad, fileY);
			ImGui.invisibleButton("##ec_file_hover", innerW, fileH);
			if (!fileName.isEmpty()) {
				ImGuiTheme.tooltip(outputFile != null ? outputFile.toAbsolutePath().toString() : fileName);
			}

			float statsY = fileY + fileH + 10.0f;
			float rowH = 26.0f;
			float statsH = rowH * 4.0f + 8.0f;
			dl.addRectFilled(wx + pad, statsY, wx + pad + innerW, statsY + statsH, ImGuiTheme.BG_CARD, 5.0f);
			dl.addRect(wx + pad, statsY, wx + pad + innerW, statsY + statsH, ImGuiTheme.BORDER, 5.0f, 0, 1.0f);

			drawStatRow(dl, wx + pad, statsY + 4.0f, innerW, rowH, "Duration",
					String.format(Locale.ROOT, "%.1fs (%d frames)", videoSeconds, totalFrames), true);
			drawStatRow(dl, wx + pad, statsY + 4.0f + rowH, innerW, rowH, "File Size",
					formatSize(fileSizeBytes), true);
			drawStatRow(dl, wx + pad, statsY + 4.0f + rowH * 2.0f, innerW, rowH, "Encoder",
					encoderId.isEmpty() ? "--" : encoderId, true);
			drawStatRow(dl, wx + pad, statsY + 4.0f + rowH * 3.0f, innerW, rowH, "Render Time",
					ExportProgressOverlay.formatDuration(elapsedMs), false);

			dl.addLine(wx, wy + winH - 52.0f, wx + winW, wy + winH - 52.0f, ImGuiTheme.BORDER, 1.0f);

			float gap = 8.0f;
			float bw = (innerW - gap * 2.0f) / 3.0f;
			ImGui.setCursorPos(pad, winH - 42.0f);
			if (ImGuiTheme.chromeButton("##ec_dir", "folder", "Open Folder", bw, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				if (outputFile != null && outputFile.getParent() != null) {
					VersionCompat.openPath(outputFile.getParent());
				}
			}
			ImGui.sameLine(0.0f, gap);
			if (ImGuiTheme.chromeButton("##ec_vid", "play", "Open Video", bw, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				if (outputFile != null && Files.isRegularFile(outputFile)) {
					VersionCompat.openPath(outputFile);
				}
			}
			ImGui.sameLine(0.0f, gap);
			if (ImGuiTheme.chromeButton("##ec_done", null, "Done", bw, 30.0f, ImGuiTheme.ButtonKind.PRIMARY)) {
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

	private static void drawStatRow(
			ImDrawList dl, float x, float y, float w, float h, String label, String value, boolean divider) {
		ImGui.pushFont(ImGuiBackend.fontSmall());
		dl.addText(x + 12.0f, y + (h - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, label);
		ImGui.popFont();
		ImGui.pushFont(ImGuiBackend.fontMonoSmall());
		float vw = ImGui.calcTextSize(value).x;
		dl.addText(x + w - 12.0f - vw, y + (h - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT, value);
		ImGui.popFont();
		if (divider) {
			dl.addLine(x + 10.0f, y + h, x + w - 10.0f, y + h, ImGuiTheme.abgr(0x0BFFFFFF), 1.0f);
		}
	}

	private static String formatSize(long bytes) {
		if (bytes >= 1024L * 1024L * 1024L) {
			return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
		}
		if (bytes >= 1024L * 1024L) {
			return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
		}
		return String.format(Locale.ROOT, "%d KB", Math.max(1L, bytes / 1024L));
	}
}
