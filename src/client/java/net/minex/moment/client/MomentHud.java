package net.minex.moment.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minex.moment.capture.CaptureHealth;
import net.minex.moment.capture.CaptureSession;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.CameraMode;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayEditorScreen;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayback;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** Compact HUD pills and animated toasts. */
public final class MomentHud {
	private static final int RECORD_COLOR = 0xFFFF5555;
	private static final int SHADOW_COLOR = 0xFFA78BFA;
	private static final int PAUSED_COLOR = 0xFFFFB454;
	private static final int REPLAY_COLOR = 0xFF38BDF8;
	private static final int BG_PILL = 0xCC0D1117;
	private static final int BORDER_PILL = 0xFF2B3548;
	private static final long TOAST_DURATION_MS = 3200L;

	private record Toast(String title, String detail, int accent, long createdMs) {
	}

	private static final List<Toast> TOASTS = new CopyOnWriteArrayList<>();

	private MomentHud() {
	}

	public static void pushToast(String title, String detail, int accentColor) {
		if (ReplayExporter.isRunning()) {
			return;
		}
		synchronized (TOASTS) {
			TOASTS.add(new Toast(title == null ? "" : title, detail == null ? "" : detail, accentColor, System.currentTimeMillis()));
			while (TOASTS.size() > 4) {
				TOASTS.removeFirst();
			}
		}
	}

	//? if >=26.4 {
	/*public static void render(GuiGraphicsExtractor context) {*/
	//? } else if >=26.1 {
	/*public static void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {*/
	//? } else {
	public static void render(GuiGraphics context, DeltaTracker tickCounter) {
	//? }
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.font == null || ReplayExporter.isExporting()) {
			return;
		}

		Font font = client.font;
		renderToasts(context, font);

		if (VersionCompat.screen(client) != null || VersionCompat.isHudHidden(client)) {
			return;
		}

		ReplayPlayback replay = ReplayManager.active();
		if (replay != null) {
			renderReplayPill(context, font, replay);
			return;
		}

		CaptureSession session = ClientboundCapture.active();
		CaptureHealth health = ClientboundCapture.health();
		if (session != null && !session.isClosed() && health != null) {
			renderCapturePill(context, font, health);
		}
	}

	//? if >=26.1 {
	/*private static void renderReplayPill(GuiGraphicsExtractor context, Font font, ReplayPlayback replay) {
		if (VersionCompat.screen(Minecraft.getInstance()) instanceof ReplayEditorScreen) {
			return;
		}
		StringBuilder status = new StringBuilder();
		long clipPosMs = replay.clipRelativeMs(replay.clockMs());
		long clipDurMs = replay.clipDurationMs();
		status.append(replay.ended() ? "REPLAY END" : "REPLAY " + clock(clipPosMs) + " / " + clock(clipDurMs));
		if (replay.isPaused()) {
			status.append("  \u2022  PAUSED");
		} else if (replay.speed() != 1.0f) {
			status.append("  \u2022  ").append(speed(replay.speed()));
		}

		String camBadge;
		String line2;
		if (ReplayCameraController.isFreecam()) {
			camBadge = String.format(Locale.ROOT, "%.1f b/s", ReplayCameraController.flySpeed());
			line2 = "Free Cam  \u2022  V Spectate POV  \u2022  Shift+V 1P/3P  \u2022  M Studio";
		} else {
			String povTag = ReplayCameraController.mode() == CameraMode.FIRST_PERSON ? "1P" : "3P";
			camBadge = povTag;
			line2 = "Spectating POV (" + povTag + ")  \u2022  V Free Cam  \u2022  M Studio";
		}

		String line1 = status + "   [" + camBadge + "]";
		int w = Math.max(font.width(line1), font.width(line2)) + 16;
		int x = 8;
		int y = 8;
		int h = 32;
		int accent = replay.isPaused() ? PAUSED_COLOR : REPLAY_COLOR;

		context.fill(x, y, x + w, y + h, BG_PILL);
		context.fill(x, y, x + w, y + 1, BORDER_PILL);
		context.fill(x, y + h - 1, x + w, y + h, BORDER_PILL);
		context.fill(x + w - 1, y, x + w, y + h, BORDER_PILL);
		context.fill(x, y, x + 2, y + h, accent);
		context.text(font, line1, x + 7, y + 4, accent);
		context.text(font, line2, x + 7, y + 15, 0xFFCBD5E1);

		int barW = w - 12;
		int filled = clipDurMs <= 0 ? 0 : (int) Math.min(barW, clipPosMs * barW / clipDurMs);
		context.fill(x + 6, y + 26, x + 6 + barW, y + 28, 0xFF1E293B);
		if (filled > 0) {
			context.fill(x + 6, y + 26, x + 6 + filled, y + 28, REPLAY_COLOR);
		}
	}

	private static void renderCapturePill(GuiGraphicsExtractor context, Font font, CaptureHealth health) {
		MomentClient.HudPosition pos = MomentClient.settings().hudPosition();
		if (pos == MomentClient.HudPosition.HIDDEN) {
			return;
		}
		boolean standby = !health.active();
		boolean paused = health.paused();
		String text;
		int accent;
		int textColor;
		if (standby) {
			text = "READY  " + MomentClient.recordKeyLabel();
			accent = health.shadowOnly() ? SHADOW_COLOR : 0xFF64748B;
			textColor = 0xFF94A3B8;
		} else {
			String prefix = paused ? "PAUSED" : "REC";
			text = prefix + " " + clock(health.elapsedMs());
			if (health.bookmarkCount() > 0) {
				text += "  |  " + health.bookmarkCount();
			}
			if (health.queueFillPercent() >= 75 || health.droppedFrames() > 0) {
				text += "  !";
			}
			accent = paused ? PAUSED_COLOR : RECORD_COLOR;
			textColor = 0xFFF8FAFC;
		}

		int w = font.width(text) + 20;
		int screenW = context.guiWidth();
		int x = pos == MomentClient.HudPosition.TOP_RIGHT ? (screenW - w - 8) : 8;
		int y = 8;

		context.fill(x, y, x + w, y + 16, standby ? 0x880D1117 : BG_PILL);
		context.fill(x, y, x + 2, y + 16, accent);
		if (standby) {
			context.fill(x + 6, y + 5, x + 11, y + 10, accent);
		} else if (!paused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
			context.fill(x + 6, y + 5, x + 11, y + 10, accent);
		}
		context.text(font, text, x + 14, y + 4, textColor);
	}

	private static void renderToasts(GuiGraphicsExtractor context, Font font) {
		long now = System.currentTimeMillis();
		TOASTS.removeIf(toast -> now - toast.createdMs > TOAST_DURATION_MS);
		if (TOASTS.isEmpty()) {
			return;
		}
		int screenW = context.guiWidth();
		CaptureSession session = ClientboundCapture.active();
		boolean hasTopRightPill = !ReplayManager.isActive()
				&& MomentClient.settings().hudPosition() == MomentClient.HudPosition.TOP_RIGHT
				&& session != null && !session.isClosed();
		int y = hasTopRightPill ? 30 : 8;
		for (Toast toast : TOASTS) {
			long age = now - toast.createdMs;
			if (age > TOAST_DURATION_MS) {
				continue;
			}
			double slide = age < 180 ? age / 180.0 : (age > TOAST_DURATION_MS - 250 ? (TOAST_DURATION_MS - age) / 250.0 : 1.0);
			slide = Math.max(0.0, Math.min(1.0, slide));

			int w = Math.max(120, Math.max(font.width(toast.title), font.width(toast.detail)) + 18);
			int h = toast.detail.isEmpty() ? 18 : 28;
			int x = (int) Math.round(screenW - (w + 8) * slide);
			context.fill(x, y, x + w, y + h, BG_PILL);
			context.fill(x, y, x + w, y + 1, BORDER_PILL);
			context.fill(x, y, x + 3, y + h, toast.accent);
			context.text(font, toast.title, x + 8, y + 4, 0xFFF8FAFC);
			if (!toast.detail.isEmpty()) {
				context.text(font, toast.detail, x + 8, y + 15, 0xFF94A3B8);
			}
			y += h + 4;
		}
	}*/
	//? } else {
	private static void renderReplayPill(GuiGraphics context, Font font, ReplayPlayback replay) {
		if (VersionCompat.screen(Minecraft.getInstance()) instanceof ReplayEditorScreen) {
			return;
		}
		StringBuilder status = new StringBuilder();
		long clipPosMs = replay.clipRelativeMs(replay.clockMs());
		long clipDurMs = replay.clipDurationMs();
		status.append(replay.ended() ? "REPLAY END" : "REPLAY " + clock(clipPosMs) + " / " + clock(clipDurMs));
		if (replay.isPaused()) {
			status.append("  \u2022  PAUSED");
		} else if (replay.speed() != 1.0f) {
			status.append("  \u2022  ").append(speed(replay.speed()));
		}

		String camBadge;
		String line2;
		if (ReplayCameraController.isFreecam()) {
			camBadge = String.format(Locale.ROOT, "%.1f b/s", ReplayCameraController.flySpeed());
			line2 = "Free Cam  \u2022  V Spectate POV  \u2022  Shift+V 1P/3P  \u2022  M Studio";
		} else {
			String povTag = ReplayCameraController.mode() == CameraMode.FIRST_PERSON ? "1P" : "3P";
			camBadge = povTag;
			line2 = "Spectating POV (" + povTag + ")  \u2022  V Free Cam  \u2022  M Studio";
		}

		String line1 = status + "   [" + camBadge + "]";
		int w = Math.max(font.width(line1), font.width(line2)) + 16;
		int x = 8;
		int y = 8;
		int h = 32;
		int accent = replay.isPaused() ? PAUSED_COLOR : REPLAY_COLOR;

		context.fill(x, y, x + w, y + h, BG_PILL);
		context.fill(x, y, x + w, y + 1, BORDER_PILL);
		context.fill(x, y + h - 1, x + w, y + h, BORDER_PILL);
		context.fill(x + w - 1, y, x + w, y + h, BORDER_PILL);
		context.fill(x, y, x + 2, y + h, accent);
		context.drawString(font, line1, x + 7, y + 4, accent);
		context.drawString(font, line2, x + 7, y + 15, 0xFFCBD5E1);

		int barW = w - 12;
		int filled = clipDurMs <= 0 ? 0 : (int) Math.min(barW, clipPosMs * barW / clipDurMs);
		context.fill(x + 6, y + 26, x + 6 + barW, y + 28, 0xFF1E293B);
		if (filled > 0) {
			context.fill(x + 6, y + 26, x + 6 + filled, y + 28, REPLAY_COLOR);
		}
	}

	private static void renderCapturePill(GuiGraphics context, Font font, CaptureHealth health) {
		MomentClient.HudPosition pos = MomentClient.settings().hudPosition();
		if (pos == MomentClient.HudPosition.HIDDEN) {
			return;
		}
		boolean standby = !health.active();
		boolean paused = health.paused();
		String text;
		int accent;
		int textColor;
		if (standby) {
			text = "READY  " + MomentClient.recordKeyLabel();
			accent = health.shadowOnly() ? SHADOW_COLOR : 0xFF64748B;
			textColor = 0xFF94A3B8;
		} else {
			String prefix = paused ? "PAUSED" : "REC";
			text = prefix + " " + clock(health.elapsedMs());
			if (health.bookmarkCount() > 0) {
				text += "  |  " + health.bookmarkCount();
			}
			if (health.queueFillPercent() >= 75 || health.droppedFrames() > 0) {
				text += "  !";
			}
			accent = paused ? PAUSED_COLOR : RECORD_COLOR;
			textColor = 0xFFF8FAFC;
		}

		int w = font.width(text) + 20;
		int screenW = context.guiWidth();
		int x = pos == MomentClient.HudPosition.TOP_RIGHT ? (screenW - w - 8) : 8;
		int y = 8;

		context.fill(x, y, x + w, y + 16, standby ? 0x880D1117 : BG_PILL);
		context.fill(x, y, x + 2, y + 16, accent);
		if (standby) {
			context.fill(x + 6, y + 5, x + 11, y + 10, accent);
		} else if (!paused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
			context.fill(x + 6, y + 5, x + 11, y + 10, accent);
		}
		context.drawString(font, text, x + 14, y + 4, textColor);
	}

	private static void renderToasts(GuiGraphics context, Font font) {
		long now = System.currentTimeMillis();
		TOASTS.removeIf(toast -> now - toast.createdMs > TOAST_DURATION_MS);
		if (TOASTS.isEmpty()) {
			return;
		}
		int screenW = context.guiWidth();
		CaptureSession session = ClientboundCapture.active();
		boolean hasTopRightPill = !ReplayManager.isActive()
				&& MomentClient.settings().hudPosition() == MomentClient.HudPosition.TOP_RIGHT
				&& session != null && !session.isClosed();
		int y = hasTopRightPill ? 30 : 8;
		for (Toast toast : TOASTS) {
			long age = now - toast.createdMs;
			if (age > TOAST_DURATION_MS) {
				continue;
			}
			double slide = age < 180 ? age / 180.0 : (age > TOAST_DURATION_MS - 250 ? (TOAST_DURATION_MS - age) / 250.0 : 1.0);
			slide = Math.max(0.0, Math.min(1.0, slide));

			int w = Math.max(120, Math.max(font.width(toast.title), font.width(toast.detail)) + 18);
			int h = toast.detail.isEmpty() ? 18 : 28;
			int x = (int) Math.round(screenW - (w + 8) * slide);
			context.fill(x, y, x + w, y + h, BG_PILL);
			context.fill(x, y, x + w, y + 1, BORDER_PILL);
			context.fill(x, y, x + 3, y + h, toast.accent);
			context.drawString(font, toast.title, x + 8, y + 4, 0xFFF8FAFC);
			if (!toast.detail.isEmpty()) {
				context.drawString(font, toast.detail, x + 8, y + 15, 0xFF94A3B8);
			}
			y += h + 4;
		}
	}
	//? }

	private static String speed(float speed) {
		return speed == Math.round(speed) ? (int) speed + "x" : speed + "x";
	}

	private static long cachedClockSec = -1L;
	private static String cachedClockStr = "00:00";

	private static String clock(long millis) {
		long totalSeconds = Math.max(0L, millis) / 1000L;
		if (totalSeconds == cachedClockSec) {
			return cachedClockStr;
		}
		long hours = totalSeconds / 3600L;
		long minutes = totalSeconds % 3600L / 60L;
		long seconds = totalSeconds % 60L;
		String formatted = hours > 0
				? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
				: String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
		cachedClockSec = totalSeconds;
		cachedClockStr = formatted;
		return formatted;
	}
}
