package net.minex.moment.client.export;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImVec2;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImDrawFlags;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiIcons;
import net.minex.moment.client.imgui.ImGuiTheme;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ExportProgressOverlay {
	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

	private ExportProgressOverlay() {
	}

	public static void ensureRegistered() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof PauseScreen) {
				//? if >=26.4 {
				/*ScreenEvents.afterExtract(screen).register((s, context) -> {
					if (ReplayExporter.isExporting()) {
						drawPauseFallbackCard(context, Minecraft.getInstance().font,
								12, 12, ReplayExporter.progress());
					}
				});*/
				//? } else if >=26.1 {
				/*ScreenEvents.afterExtract(screen).register((s, context, mouseX, mouseY, tickDelta) -> {
					if (ReplayExporter.isExporting()) {
						drawPauseFallbackCard(context, Minecraft.getInstance().font,
								12, 12, ReplayExporter.progress());
					}
				});*/
				//? } else {
				ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, tickDelta) -> {
					if (ReplayExporter.isExporting()) {
						drawPauseFallbackCard(context, Minecraft.getInstance().font,
								12, 12, ReplayExporter.progress());
					}
				});
				//? }
			}
		});
	}

	/** No-op in ImGui path: ImGuiBackend renders the progress card after PBO readback so it never enters the video. */
	//? if >=26.1 {
	/*public static void renderOverlay(GuiGraphicsExtractor context) {*/
	//? } else {
	public static void renderOverlay(GuiGraphics context) {
	//? }
		if (ReplayExporter.isExporting() && !ReplayExporter.isPreviewRender()) {
			int sw = context.guiWidth();
			int sh = context.guiHeight();
			context.fill(0, 0, sw, sh, 0xFF0C111E);
		}
	}

	public static void renderImGui() {
		if (!ReplayExporter.isExporting()) {
			return;
		}
		ExportProgress p = ReplayExporter.progress();
		boolean preview = ReplayExporter.isPreviewRender();
		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();

		if (!preview) {
			ImDrawList bg = ImGui.getBackgroundDrawList();
			bg.addRectFilled(0, 0, dw, dh, ImGuiTheme.BG_SHELL);
		}

		float cardW = 376.0f;
		float cardH = 148.0f;
		float x = preview ? 14.0f : (dw - cardW) * 0.5f;
		float y = preview ? 14.0f : (dh - cardH) * 0.5f;

		ImGui.setNextWindowPos(x, y, ImGuiCond.Always);
		ImGui.setNextWindowSize(cardW, cardH, ImGuiCond.Always);
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse
				| ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoFocusOnAppearing | ImGuiWindowFlags.NoNav;

		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.WindowBg, ImGuiTheme.BG_PANEL_SOLID);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		if (ImGui.begin("##moment_export_progress", flags)) {
			ImGuiTheme.drawWindowShadow();
			ImDrawList dl = ImGui.getWindowDrawList();
			float wx = ImGui.getWindowPosX();
			float wy = ImGui.getWindowPosY();
			float pad = 14.0f;

			float hdrH = 36.0f;
			dl.addRectFilled(wx, wy, wx + cardW, wy + hdrH, ImGuiTheme.BG_HEADER, 6.0f, ImDrawFlags.RoundCornersTop);
			dl.addLine(wx, wy + hdrH, wx + cardW, wy + hdrH, ImGuiTheme.BORDER, 1.0f);

			ImGuiIcons.draw(dl, p.finishing() ? "check" : "export", wx + pad, wy + (hdrH - 14.0f) * 0.5f, 14.0f,
					p.finishing() ? ImGuiTheme.SUCCESS : ImGuiTheme.ACCENT_GLOW);
			String winTitle = p.finishing()
					? Component.translatableWithFallback("moment.export.overlay.finalizing", "Finalizing video...").getString()
					: Component.translatableWithFallback("moment.export.overlay.rendering", "Rendering Replay").getString();
			ImGui.pushFont(ImGuiBackend.fontMedium());
			dl.addText(wx + pad + 22.0f, wy + (hdrH - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT, winTitle);
			ImGui.popFont();

			String pctText = String.format(Locale.ROOT, "%.1f%%", Math.max(0.0, Math.min(100.0, p.percent())));
			ImGui.pushFont(ImGuiBackend.fontMono());
			ImVec2 pctSize = ImGui.calcTextSize(pctText);
			dl.addText(wx + cardW - pad - pctSize.x, wy + (hdrH - pctSize.y) * 0.5f,
					p.finishing() ? ImGuiTheme.SUCCESS : ImGuiTheme.ACCENT_GLOW, pctText);
			ImGui.popFont();

			float barX = wx + pad;
			float barY = wy + hdrH + 12.0f;
			float barW = cardW - pad * 2.0f;
			float barH = 8.0f;
			float frac = (float) Math.max(0.0, Math.min(1.0, p.percent() / 100.0));
			dl.addRectFilled(barX, barY, barX + barW, barY + barH, ImGuiTheme.BG_INPUT, 4.0f);
			if (frac > 0.002f) {
				float fillW = Math.max(6.0f, barW * frac);
				dl.addRectFilled(barX, barY, barX + Math.min(barW, fillW), barY + barH,
						p.finishing() ? ImGuiTheme.SUCCESS : ImGuiTheme.ACCENT, 4.0f);
			}
			dl.addRect(barX, barY, barX + barW, barY + barH, ImGuiTheme.BORDER, 4.0f, 0, 1.0f);

			float row1Y = barY + barH + 12.0f;
			String framesLine = p.estimatedTotalFrames() > 0
					? String.format(Locale.ROOT, "Frame %d / %d", p.framesRendered(), p.estimatedTotalFrames())
					: String.format(Locale.ROOT, "Frame %d", p.framesRendered());
			ImGui.pushFont(ImGuiBackend.fontMonoSmall());
			float monoH = ImGui.getTextLineHeight();
			dl.addText(barX, row1Y, ImGuiTheme.TEXT, framesLine);
			String enc = p.encoderId() == null ? "" : p.encoderId();
			if (!enc.isEmpty()) {
				float encW = ImGui.calcTextSize(enc).x;
				dl.addText(wx + cardW - pad - encW, row1Y, ImGuiTheme.TEXT_MUTED, enc);
			}

			float row2Y = row1Y + monoH + 8.0f;
			String eta = p.etaMs() >= 0 ? formatDuration(p.etaMs()) : "--:--";
			String timeLine = String.format(Locale.ROOT, "Elapsed %s   ETA %s", formatDuration(p.elapsedMs()), eta);
			dl.addText(barX, row2Y, ImGuiTheme.TEXT_DIM, timeLine);
			String fpsText = String.format(Locale.ROOT, "%.1f fps", p.effectiveFps());
			float fpsW = ImGui.calcTextSize(fpsText).x;
			dl.addText(wx + cardW - pad - fpsW, row2Y, ImGuiTheme.TEXT_DIM, fpsText);
			ImGui.popFont();

			float footLineY = wy + cardH - 30.0f;
			dl.addLine(wx + pad, footLineY, wx + cardW - pad, footLineY, ImGuiTheme.abgr(0x0EFFFFFF), 1.0f);
			ImGui.pushFont(ImGuiBackend.fontSmall());
			String hint = preview ? "Press Esc to pause or cancel" : "Preview off  |  Press Esc to pause or cancel";
			dl.addText(barX, footLineY + (30.0f - ImGui.getTextLineHeight()) * 0.5f, ImGuiTheme.TEXT_MUTED, hint);
			ImGui.popFont();
		}
		ImGui.end();
		ImGui.popStyleColor(2);
		ImGui.popStyleVar();
	}

	//? if >=26.1 {
	/*private static void drawPauseFallbackCard(GuiGraphicsExtractor context, Font font, int x, int y, ExportProgress p) {
		int cardW = 296;
		int cardH = 68;
		context.fill(x, y, x + cardW, y + cardH, 0xF215171F);
		context.fill(x, y, x + cardW, y + 1, 0xFF2B2F3D);
		context.fill(x, y + cardH - 1, x + cardW, y + cardH, 0xFF2B2F3D);
		context.fill(x, y, x + 1, y + cardH, 0xFF2B2F3D);
		context.fill(x + cardW - 1, y, x + cardW, y + cardH, 0xFF2B2F3D);

		String title = p.finishing() ? "Finalizing video..." : "Rendering Replay";
		String pctText = String.format(Locale.ROOT, "%.1f%%", p.percent());
		context.text(font, title, x + 12, y + 9, 0xFFF2F4F8, false);
		context.text(font, pctText, x + cardW - 12 - font.width(pctText), y + 9, 0xFF60A5FA, false);

		int barX = x + 12;
		int barY = y + 25;
		int barW = cardW - 24;
		context.fill(barX, barY, barX + barW, barY + 5, 0xFF101218);
		int fillW = (int) Math.round(barW * Math.max(0.0, Math.min(1.0, p.percent() / 100.0)));
		if (fillW > 0) {
			context.fill(barX, barY, barX + fillW, barY + 5, 0xFF3B82F6);
		}
		String framesLine = p.estimatedTotalFrames() > 0
				? String.format(Locale.ROOT, "Frame %d / %d  (%s)",
				p.framesRendered(), p.estimatedTotalFrames(), p.encoderId())
				: String.format(Locale.ROOT, "Frame %d  (%s)",
				p.framesRendered(), p.encoderId());
		context.text(font, framesLine, x + 12, y + 37, 0xFFCBD5E1, false);
		String eta = p.etaMs() >= 0 ? formatDuration(p.etaMs()) : "--:--";
		context.text(font, String.format(Locale.ROOT, "ETA %s  |  %.1f fps", eta, p.effectiveFps()),
				x + 12, y + 51, 0xFF8B93A7, false);
	}*/
	//? } else {
	private static void drawPauseFallbackCard(GuiGraphics context, Font font, int x, int y, ExportProgress p) {
		int cardW = 296;
		int cardH = 68;
		context.fill(x, y, x + cardW, y + cardH, 0xF215171F);
		context.fill(x, y, x + cardW, y + 1, 0xFF2B2F3D);
		context.fill(x, y + cardH - 1, x + cardW, y + cardH, 0xFF2B2F3D);
		context.fill(x, y, x + 1, y + cardH, 0xFF2B2F3D);
		context.fill(x + cardW - 1, y, x + cardW, y + cardH, 0xFF2B2F3D);

		String title = p.finishing() ? "Finalizing video..." : "Rendering Replay";
		String pctText = String.format(Locale.ROOT, "%.1f%%", p.percent());
		context.drawString(font, title, x + 12, y + 9, 0xFFF2F4F8, false);
		context.drawString(font, pctText, x + cardW - 12 - font.width(pctText), y + 9, 0xFF60A5FA, false);

		int barX = x + 12;
		int barY = y + 25;
		int barW = cardW - 24;
		context.fill(barX, barY, barX + barW, barY + 5, 0xFF101218);
		int fillW = (int) Math.round(barW * Math.max(0.0, Math.min(1.0, p.percent() / 100.0)));
		if (fillW > 0) {
			context.fill(barX, barY, barX + fillW, barY + 5, 0xFF3B82F6);
		}
		String framesLine = p.estimatedTotalFrames() > 0
				? String.format(Locale.ROOT, "Frame %d / %d  (%s)",
				p.framesRendered(), p.estimatedTotalFrames(), p.encoderId())
				: String.format(Locale.ROOT, "Frame %d  (%s)",
				p.framesRendered(), p.encoderId());
		context.drawString(font, framesLine, x + 12, y + 37, 0xFFCBD5E1, false);
		String eta = p.etaMs() >= 0 ? formatDuration(p.etaMs()) : "--:--";
		context.drawString(font, String.format(Locale.ROOT, "ETA %s  |  %.1f fps", eta, p.effectiveFps()),
				x + 12, y + 51, 0xFF8B93A7, false);
	}
	//? }

	static String formatDuration(long millis) {
		long totalSec = Math.max(0L, millis) / 1000L;
		long hours = totalSec / 3600L;
		long mins = (totalSec % 3600L) / 60L;
		long secs = totalSec % 60L;
		if (hours > 0) {
			return String.format(Locale.ROOT, "%d:%02d:%02d", hours, mins, secs);
		}
		return String.format(Locale.ROOT, "%02d:%02d", mins, secs);
	}
}
