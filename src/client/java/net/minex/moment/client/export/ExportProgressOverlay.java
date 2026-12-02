package net.minex.moment.client.export;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.text.Text;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.Theme;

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
			if (screen instanceof GameMenuScreen) {
				ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, tickDelta) -> {
					if (ReplayExporter.isExporting()) {
						drawCard(context, MinecraftClient.getInstance().textRenderer,
								Theme.S4, Theme.S4, ReplayExporter.progress(), false);
					}
				});
			}
		});
	}

	/** Called after framebuffer capture in ExportGameRendererMixin so the overlay is never baked into the video. */
	public static void renderOverlay(DrawContext context) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (!ReplayExporter.isExporting()) {
			return;
		}
		drawCard(context, client.textRenderer, Theme.S4, Theme.S4, ReplayExporter.progress(), true);
	}

	private static void drawCard(
			DrawContext context,
			TextRenderer font,
			int x,
			int y,
			ExportProgress progress,
			boolean showEscHint
	) {
		Palette p = Theme.p();
		int cardW = 248;
		int cardH = showEscHint ? 74 : 62;

		StudioDraw.drawCardWithShadow(context, x, y, cardW, cardH, p.surface0(), p.borderStrong());

		String title = progress.finishing()
				? Text.translatableWithFallback("moment.export.overlay.finalizing", "Finalizing video...").getString()
				: Text.translatableWithFallback("moment.export.overlay.rendering", "Rendering Replay").getString();
		String pctText = String.format(Locale.ROOT, "%.1f%%", progress.percent());

		int pad = Theme.S4;
		StudioDraw.drawVectorIcon(context, "export", x + pad, y + pad - 1, 10, p.accent());
		StudioDraw.drawText(context, font, title, x + pad + 14, y + pad, p.text());
		StudioDraw.drawRightText(context, font, pctText, x + cardW - pad, y + pad, p.accentHover());

		int barX = x + pad;
		int barY = y + pad + 14;
		int barW = cardW - pad * 2;
		int barH = 4;
		StudioDraw.drawRoundedRect(context, barX, barY, barW, barH, 2, p.surface3());
		int fillW = (int) Math.round(barW * Math.max(0.0, Math.min(1.0, progress.percent() / 100.0)));
		if (fillW >= 4) {
			StudioDraw.drawRoundedRect(context, barX, barY, fillW, barH, 2, p.accent());
		} else if (fillW > 0) {
			context.fill(barX, barY, barX + fillW, barY + barH, p.accent());
		}

		String framesLine = progress.estimatedTotalFrames() > 0
				? String.format(Locale.ROOT, "Frame %d / %d  \u00B7  %s",
				progress.framesRendered(), progress.estimatedTotalFrames(), progress.encoderId())
				: String.format(Locale.ROOT, "Frame %d  \u00B7  %s",
				progress.framesRendered(), progress.encoderId());
		StudioDraw.drawText(context, font, framesLine, x + pad, barY + 9, p.text());

		String eta = progress.etaMs() >= 0 ? formatDuration(progress.etaMs()) : "--:--";
		String timingLine = String.format(Locale.ROOT, "Elapsed %s  \u00B7  ETA %s  \u00B7  %.1f fps",
				formatDuration(progress.elapsedMs()), eta, progress.effectiveFps());
		StudioDraw.drawText(context, font, timingLine, x + pad, barY + 21, p.textDim());

		if (showEscHint) {
			String hint = Text.translatableWithFallback(
					"moment.export.overlay.cancel_hint", "Press ESC to pause or cancel render").getString();
			StudioDraw.drawText(context, font, hint, x + pad, barY + 34, p.textMuted());
		}
	}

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
