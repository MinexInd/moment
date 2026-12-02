package net.minex.moment.client.export;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import net.minex.moment.client.ui.widget.StudioButton;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public final class ExportCompleteScreen extends Screen {
	private static final int MODAL_W = 320;
	private static final int MODAL_H = 148;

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
		super(Text.translatableWithFallback("moment.export.complete.title", "Export Complete"));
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
	protected void init() {
		int modalW = Math.min(MODAL_W, this.width - Theme.S6);
		int left = (this.width - modalW) / 2;
		int top = (this.height - MODAL_H) / 2;
		int btnY = top + MODAL_H - Theme.S4 - Theme.CONTROL_H;
		int gap = Theme.S3;
		int btnW = (modalW - Theme.S5 * 2 - gap) / 2;

		addDrawableChild(new StudioButton(
				left + Theme.S5, btnY, btnW, Theme.CONTROL_H,
				Text.translatableWithFallback("moment.export.complete.open_folder", "Open Renders Folder"),
				StudioButton.Style.DEFAULT,
				() -> {
					if (outputFile != null && outputFile.getParent() != null) {
						Util.getOperatingSystem().open(outputFile.getParent().toFile());
					}
				}
		));
		addDrawableChild(new StudioButton(
				left + Theme.S5 + btnW + gap, btnY, btnW, Theme.CONTROL_H,
				Text.translatableWithFallback("moment.export.complete.done", "Done"),
				StudioButton.Style.PRIMARY,
				this::close
		));
	}

	@Override
	public void close() {
		if (this.client != null) {
			this.client.setScreen(parent);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		int modalW = Math.min(MODAL_W, this.width - Theme.S6);
		int left = (this.width - modalW) / 2;
		int top = (this.height - MODAL_H) / 2;

		context.fill(0, 0, this.width, this.height, p.scrim());
		StudioDraw.drawCardWithShadow(context, left, top, modalW, MODAL_H, p.surface0(), p.borderStrong());

		super.render(context, mouseX, mouseY, deltaTicks);

		int contentX = left + Theme.S5;
		int contentW = modalW - Theme.S5 * 2;
		StudioDraw.drawVectorIcon(context, "check", contentX, top + Theme.S4 + 1, 10, p.success());
		StudioDraw.drawText(context, this.textRenderer, this.title, contentX + 16, top + Theme.S4 + 2, p.text());

		int cardY = top + 36;
		int cardH = 64;
		StudioDraw.drawCard(context, contentX, cardY, contentW, cardH, p.surface1(), p.border());

		String fileName = outputFile == null ? "" : outputFile.getFileName().toString();
		String fittedName = TextFit.ellipsize(fileName, contentW - Theme.S4 * 2, this.textRenderer::getWidth);
		StudioDraw.drawText(context, this.textRenderer, fittedName, contentX + Theme.S4, cardY + Theme.S3, p.accentHover());

		String stats = String.format(Locale.ROOT, "%.1fs video (%d frames)  \u00B7  %s",
				videoSeconds, totalFrames, formatSize(fileSizeBytes));
		StudioDraw.drawText(context, this.textRenderer, stats, contentX + Theme.S4, cardY + Theme.S3 + 16, p.text());

		String details = String.format(Locale.ROOT, "Encoder: %s  \u00B7  Render time: %s",
				encoderId, ExportProgressOverlay.formatDuration(elapsedMs));
		StudioDraw.drawText(context, this.textRenderer, details, contentX + Theme.S4, cardY + Theme.S3 + 32, p.textDim());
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
