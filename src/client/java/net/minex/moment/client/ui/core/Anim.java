package net.minex.moment.client.ui.core;

/** Retargetable, nanosecond-driven tween so animations are identical across frame rates. */
public final class Anim {
	@FunctionalInterface
	public interface Curve { float apply(float t); }

	private final long durationNs;
	private final Curve curve;
	private float from, to, value;
	private long startNs;
	private boolean running;

	public Anim(float initial, int durationMs, Curve curve) {
		this.from = this.to = this.value = initial;
		this.durationNs = Math.max(1L, durationMs * 1_000_000L);
		this.curve = curve;
	}

	public void setTarget(float target) { setTarget(target, System.nanoTime()); }

	public void setTarget(float target, long nowNs) {
		if (target == to) return;
		from = valueAt(nowNs);
		to = target;
		startNs = nowNs;
		running = true;
	}

	public float get() { return get(System.nanoTime()); }

	public float get(long nowNs) {
		value = valueAt(nowNs);
		return value;
	}

	public boolean isRunning() { return running; }
	public float target() { return to; }

	public void snap(float v) {
		from = to = value = v;
		running = false;
	}

	private float valueAt(long nowNs) {
		if (!running) return value;
		float t = (nowNs - startNs) / (float) durationNs;
		if (t >= 1f) {
			running = false;
			value = to;
			return to;
		}
		return from + (to - from) * curve.apply(t);
	}
}
