package net.minex.moment.client.ui.core;

/** Frame-rate independent easing curves in [0, 1]. */
public final class Easing {
	private Easing() {}

	public static float clamp01(float t) { return t < 0f ? 0f : (t > 1f ? 1f : t); }

	public static float linear(float t) { return clamp01(t); }

	public static float outCubic(float t) {
		t = clamp01(t);
		float u = 1f - t;
		return 1f - u * u * u;
	}

	public static float outQuart(float t) {
		t = clamp01(t);
		float u = 1f - t;
		return 1f - u * u * u * u;
	}

	public static float outExpo(float t) {
		t = clamp01(t);
		return t >= 1f ? 1f : 1f - (float) Math.pow(2.0, -10.0 * t);
	}

	public static float inOutCubic(float t) {
		t = clamp01(t);
		return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2.0 * t + 2.0, 3.0) / 2f;
	}

	public static float outBack(float t, float s) {
		t = clamp01(t);
		float u = t - 1f;
		return 1f + (s + 1f) * u * u * u + s * u * u;
	}
}
