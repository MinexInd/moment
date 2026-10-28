package net.minex.moment.client.ui.core;

/** Exponential smoothing toward a target for scroll offsets and continuous values. */
public final class Smooth {
	private float value, target;
	private final float speed;
	private long lastNs;

	public Smooth(float initial, float speedPerSecond) {
		value = target = initial;
		speed = speedPerSecond;
	}

	public void setTarget(float t) { target = t; }
	public float target() { return target; }
	public float get() { return get(System.nanoTime()); }

	public float get(long nowNs) {
		if (lastNs == 0L) lastNs = nowNs;
		float dt = Math.min(0.1f, (nowNs - lastNs) / 1_000_000_000f);
		lastNs = nowNs;
		float k = 1f - (float) Math.exp(-speed * dt);
		value += (target - value) * k;
		if (Math.abs(target - value) < 0.01f) value = target;
		return value;
	}

	public void snap(float v) { value = target = v; }
}
