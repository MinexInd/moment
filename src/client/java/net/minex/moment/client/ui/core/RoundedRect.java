package net.minex.moment.client.ui.core;

/** Span-based rounded rectangles from integer fill() calls with precomputed corner profiles. */
public final class RoundedRect {
	private RoundedRect() {}

	@FunctionalInterface
	public interface Filler { void fill(int x1, int y1, int x2, int y2, int argb); }

	public static final class Corner {
		public final int radius;
		public final int[] inset;
		public final float[] edge;

		Corner(int r) {
			radius = r;
			inset = new int[r];
			edge = new float[r];
			for (int i = 0; i < r; i++) {
				double dy = r - (i + 0.5);
				double dx = Math.sqrt(Math.max(0.0, (double) r * r - dy * dy));
				double xEdge = r - dx;
				int in = (int) Math.floor(xEdge + 1e-9);
				inset[i] = in;
				edge[i] = (float) Math.max(0.0, Math.min(1.0, 1.0 - (xEdge - in)));
			}
		}
	}

	private static final Corner[] CACHE = new Corner[64];

	public static Corner corner(int r) {
		if (r < 0 || r >= CACHE.length) return new Corner(Math.max(0, r));
		Corner c = CACHE[r];
		if (c == null) CACHE[r] = c = new Corner(r);
		return c;
	}

	public static void fill(Filler f, int x, int y, int w, int h, int radius, int argb, boolean aa) {
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
		int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
		if (r == 0) {
			f.fill(x, y, x + w, y + h, argb);
			return;
		}
		Corner c = corner(r);
		for (int i = 0; i < r; i++) {
			int in = c.inset[i];
			float cov = c.edge[i];
			int top = y + i, bot = y + h - 1 - i;
			int x1 = x + in, x2 = x + w - in;
			if (aa && cov < 0.999f) {
				int edgeCol = Colors.mulAlpha(argb, cov);
				f.fill(x1, top, x1 + 1, top + 1, edgeCol);
				f.fill(x2 - 1, top, x2, top + 1, edgeCol);
				f.fill(x1, bot, x1 + 1, bot + 1, edgeCol);
				f.fill(x2 - 1, bot, x2, bot + 1, edgeCol);
				x1++;
				x2--;
			} else if (!aa && cov < 0.5f) {
				x1++;
				x2--;
			}
			if (x2 > x1) {
				f.fill(x1, top, x2, top + 1, argb);
				f.fill(x1, bot, x2, bot + 1, argb);
			}
		}
		if (h - 2 * r > 0) {
			f.fill(x, y + r, x + w, y + h - r, argb);
		}
	}

	/** Fill + 1px border via two stacked fills. Fill must be opaque or border shows through. */
	public static void fillWithBorder(Filler f, int x, int y, int w, int h, int radius, int fill, int border, boolean aa) {
		fill(f, x, y, w, h, radius, border, aa);
		fill(f, x + 1, y + 1, w - 2, h - 2, Math.max(0, radius - 1), fill, aa);
	}

	/** Draws a crisp 1px outer hairline ring around a rounded rectangle. */
	public static void border(Filler f, int x, int y, int w, int h, int radius, int argb) {
		if (w <= 1 || h <= 1 || (argb >>> 24) == 0) return;
		int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
		if (r == 0) {
			f.fill(x, y, x + w, y + 1, argb);
			f.fill(x, y + h - 1, x + w, y + h, argb);
			f.fill(x, y + 1, x + 1, y + h - 1, argb);
			f.fill(x + w - 1, y + 1, x + w, y + h - 1, argb);
			return;
		}
		Corner c = corner(r);
		// Top & bottom straight edges between corners
		int topStart = x + c.inset[0] + (c.edge[0] < 0.5f ? 1 : 0);
		int topEnd = x + w - c.inset[0] - (c.edge[0] < 0.5f ? 1 : 0);
		if (topEnd > topStart) {
			f.fill(topStart, y, topEnd, y + 1, argb);
			f.fill(topStart, y + h - 1, topEnd, y + h, argb);
		}
		// Corner steps
		for (int i = 1; i < r; i++) {
			int in = c.inset[i] + (c.edge[i] < 0.5f ? 1 : 0);
			int prevIn = c.inset[i - 1] + (c.edge[i - 1] < 0.5f ? 1 : 0);
			int span = Math.max(1, prevIn - in);
			int lx = x + in;
			int rx = x + w - in - span;
			int ty = y + i;
			int by = y + h - 1 - i;
			f.fill(lx, ty, lx + span, ty + 1, argb);
			f.fill(rx, ty, rx + span, ty + 1, argb);
			f.fill(lx, by, lx + span, by + 1, argb);
			f.fill(rx, by, rx + span, by + 1, argb);
		}
		// Left & right straight edges
		if (h - 2 * r > 0) {
			f.fill(x, y + r, x + 1, y + h - r, argb);
			f.fill(x + w - 1, y + r, x + w, y + h - r, argb);
		}
	}
}
