package net.minex.moment.client.ui.core;

import java.util.List;

/** Edge/center snapping helper for HUD and timeline overlays. */
public final class Snap {
	private Snap() {}

	public record Rect(int x, int y, int w, int h) {
		int cx() { return x + w / 2; }
		int cy() { return y + h / 2; }
	}

	public record Result(int x, int y, Integer guideX, Integer guideY) {}

	public static Result snap(Rect m, List<Rect> others, int screenW, int screenH, int threshold) {
		int bestDx = Integer.MAX_VALUE, bestDy = Integer.MAX_VALUE;
		Integer gx = null, gy = null;

		int[] mx = {m.x(), m.cx(), m.x() + m.w()};
		int[] my = {m.y(), m.cy(), m.y() + m.h()};

		int[] tx = new int[3 + others.size() * 3];
		int[] ty = new int[3 + others.size() * 3];
		int n = 0;
		tx[n] = 0; ty[n++] = 0;
		tx[n] = screenW / 2; ty[n++] = screenH / 2;
		tx[n] = screenW; ty[n++] = screenH;
		for (Rect o : others) {
			tx[n] = o.x(); ty[n++] = o.y();
			tx[n] = o.cx(); ty[n++] = o.cy();
			tx[n] = o.x() + o.w(); ty[n++] = o.y() + o.h();
		}
		for (int i = 0; i < n; i++) {
			for (int v : mx) {
				int d = tx[i] - v;
				if (Math.abs(d) <= threshold && Math.abs(d) < Math.abs(bestDx)) { bestDx = d; gx = tx[i]; }
			}
			for (int v : my) {
				int d = ty[i] - v;
				if (Math.abs(d) <= threshold && Math.abs(d) < Math.abs(bestDy)) { bestDy = d; gy = ty[i]; }
			}
		}
		int dx = bestDx == Integer.MAX_VALUE ? 0 : bestDx;
		int dy = bestDy == Integer.MAX_VALUE ? 0 : bestDy;
		return new Result(m.x() + dx, m.y() + dy, gx, gy);
	}
}
