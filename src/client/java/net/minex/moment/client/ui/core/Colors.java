package net.minex.moment.client.ui.core;

/** ARGB int helpers for Minecraft 1.21+ GUI rendering. */
public final class Colors {
	private Colors() {}

	public static int argb(int a, int r, int g, int b) {
		return (a & 255) << 24 | (r & 255) << 16 | (g & 255) << 8 | (b & 255);
	}

	public static int rgb(int rgb) { return 0xFF000000 | (rgb & 0xFFFFFF); }

	public static int a(int c) { return c >>> 24; }
	public static int r(int c) { return (c >> 16) & 255; }
	public static int g(int c) { return (c >> 8) & 255; }
	public static int b(int c) { return c & 255; }

	public static int withAlpha(int c, float a01) {
		return (Math.round(clamp(a01) * 255f) << 24) | (c & 0xFFFFFF);
	}

	public static int mulAlpha(int c, float m) {
		return withAlpha(c, (a(c) / 255f) * clamp(m));
	}

	public static int lerp(int c1, int c2, float t) {
		t = clamp(t);
		return argb(mix(a(c1), a(c2), t), mix(r(c1), r(c2), t), mix(g(c1), g(c2), t), mix(b(c1), b(c2), t));
	}

	public static int over(int fg, int bg) {
		float fa = a(fg) / 255f;
		return argb(255, mix(r(bg), r(fg), fa), mix(g(bg), g(fg), fa), mix(b(bg), b(fg), fa));
	}

	private static int mix(int a, int b, float t) { return Math.round(a + (b - a) * t); }
	private static float clamp(float f) { return f < 0f ? 0f : (f > 1f ? 1f : f); }
}
