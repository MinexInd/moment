package net.minex.moment.client.replay;

import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * Smooth camera path evaluator using Fritsch-Carlson monotone cubic Hermite
 * interpolation for position/FOV and shortest-arc quaternion slerp for orientation.
 */
public final class CameraPath {
	private CameraPath() {
	}

	public record Pose(double x, double y, double z, float yaw, float pitch, float roll, float fov) {
		public Quaternionf rotationQuaternion() {
			return toQuaternion(yaw, pitch, roll);
		}
	}

	public static Quaternionf toQuaternion(float yawDeg, float pitchDeg, float rollDeg) {
		float rad = (float) (Math.PI / 180.0);
		return new Quaternionf().rotationYXZ((float) Math.PI - yawDeg * rad, -pitchDeg * rad, rollDeg * rad);
	}

	public static Pose evaluate(List<ReplayProject.CameraKeyframe> keyframes, double tMs) {
		if (keyframes == null || keyframes.isEmpty()) {
			return null;
		}
		int n = keyframes.size();
		if (n == 1 || tMs <= keyframes.getFirst().tMs) {
			ReplayProject.CameraKeyframe k = keyframes.getFirst();
			return new Pose(k.x, k.y, k.z, k.yaw, k.pitch, k.roll, k.fov);
		}
		if (tMs >= keyframes.getLast().tMs) {
			ReplayProject.CameraKeyframe k = keyframes.getLast();
			return new Pose(k.x, k.y, k.z, k.yaw, k.pitch, k.roll, k.fov);
		}

		int idx = findSegment(keyframes, tMs);
		ReplayProject.CameraKeyframe k0 = keyframes.get(idx);
		ReplayProject.CameraKeyframe k1 = keyframes.get(idx + 1);
		double dt = Math.max(1e-6, k1.tMs - k0.tMs);
		double u = Math.max(0.0, Math.min(1.0, (tMs - k0.tMs) / dt));

		String easing = k0.easing == null ? "spline" : k0.easing;
		if ("step".equalsIgnoreCase(easing)) {
			return new Pose(k0.x, k0.y, k0.z, k0.yaw, k0.pitch, k0.roll, k0.fov);
		}

		double x;
		double y;
		double z;
		float fov;
		if ("linear".equalsIgnoreCase(easing) || n == 2) {
			double s = "ease_in_out".equalsIgnoreCase(easing) ? smoothstep(u) : u;
			x = lerp(k0.x, k1.x, s);
			y = lerp(k0.y, k1.y, s);
			z = lerp(k0.z, k1.z, s);
			fov = (float) lerp(k0.fov, k1.fov, s);
		} else {
			double s = "ease_in_out".equalsIgnoreCase(easing) ? smoothstep(u) : u;
			x = evalFritschCarlson(keyframes, idx, s, k -> k.x);
			y = evalFritschCarlson(keyframes, idx, s, k -> k.y);
			z = evalFritschCarlson(keyframes, idx, s, k -> k.z);
			fov = (float) Math.max(15.0, Math.min(130.0, evalFritschCarlson(keyframes, idx, s, k -> k.fov)));
		}

		double rotT = "linear".equalsIgnoreCase(easing) ? u : smoothstep(u);
		float yaw = lerpAngleDeg(k0.yaw, k1.yaw, rotT);
		float pitch = (float) lerp(k0.pitch, k1.pitch, rotT);
		float roll = lerpAngleDeg(k0.roll, k1.roll, rotT);
		return new Pose(x, y, z, yaw, pitch, roll, fov);
	}

	public static List<Vec3d> samplePoints(List<ReplayProject.CameraKeyframe> keyframes, int samplesPerSegment) {
		if (keyframes == null || keyframes.size() < 2) {
			return List.of();
		}
		int steps = Math.max(4, samplesPerSegment);
		List<Vec3d> pts = new ArrayList<>((keyframes.size() - 1) * steps + 1);
		for (int i = 0; i < keyframes.size() - 1; i++) {
			long t0 = keyframes.get(i).tMs;
			long t1 = keyframes.get(i + 1).tMs;
			for (int s = 0; s < steps; s++) {
				double t = t0 + (t1 - t0) * (s / (double) steps);
				Pose pose = evaluate(keyframes, t);
				if (pose != null) {
					pts.add(new Vec3d(pose.x, pose.y, pose.z));
				}
			}
		}
		ReplayProject.CameraKeyframe last = keyframes.getLast();
		pts.add(new Vec3d(last.x, last.y, last.z));
		return pts;
	}

	private static int findSegment(List<ReplayProject.CameraKeyframe> keyframes, double tMs) {
		int lo = 0;
		int hi = keyframes.size() - 2;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			long start = keyframes.get(mid).tMs;
			long end = keyframes.get(mid + 1).tMs;
			if (tMs < start) {
				hi = mid - 1;
			} else if (tMs > end) {
				lo = mid + 1;
			} else {
				return mid;
			}
		}
		return Math.max(0, Math.min(keyframes.size() - 2, lo));
	}

	@FunctionalInterface
	private interface ValueAccessor {
		double get(ReplayProject.CameraKeyframe kf);
	}

	/** Fritsch-Carlson monotone piecewise cubic Hermite interpolation on segment [idx, idx+1]. */
	private static double evalFritschCarlson(List<ReplayProject.CameraKeyframe> ks, int idx, double u,
			ValueAccessor accessor) {
		int n = ks.size();
		double[] m = new double[n];
		double[] d = new double[n - 1];
		double[] h = new double[n - 1];
		for (int i = 0; i < n - 1; i++) {
			h[i] = Math.max(1e-6, (double) (ks.get(i + 1).tMs - ks.get(i).tMs));
			d[i] = (accessor.get(ks.get(i + 1)) - accessor.get(ks.get(i))) / h[i];
		}
		m[0] = d[0];
		m[n - 1] = d[n - 2];
		for (int i = 1; i < n - 1; i++) {
			if (d[i - 1] * d[i] <= 0.0) {
				m[i] = 0.0;
			} else {
				double w1 = 2.0 * h[i] + h[i - 1];
				double w2 = h[i] + 2.0 * h[i - 1];
				m[i] = (w1 + w2) / (w1 / d[i - 1] + w2 / d[i]);
			}
		}
		for (int i = 0; i < n - 1; i++) {
			if (Math.abs(d[i]) < 1e-12) {
				m[i] = 0.0;
				m[i + 1] = 0.0;
			} else {
				double a = m[i] / d[i];
				double b = m[i + 1] / d[i];
				double sq = a * a + b * b;
				if (sq > 9.0) {
					double tau = 3.0 / Math.sqrt(sq);
					m[i] = tau * a * d[i];
					m[i + 1] = tau * b * d[i];
				}
			}
		}

		double y0 = accessor.get(ks.get(idx));
		double y1 = accessor.get(ks.get(idx + 1));
		double hk = h[idx];
		double u2 = u * u;
		double u3 = u2 * u;
		double h00 = 2.0 * u3 - 3.0 * u2 + 1.0;
		double h10 = u3 - 2.0 * u2 + u;
		double h01 = -2.0 * u3 + 3.0 * u2;
		double h11 = u3 - u2;
		return h00 * y0 + h10 * hk * m[idx] + h01 * y1 + h11 * hk * m[idx + 1];
	}

	private static double smoothstep(double u) {
		return u * u * (3.0 - 2.0 * u);
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	private static float lerpAngleDeg(float a, float b, double t) {
		float delta = ((b - a) % 360.0f + 540.0f) % 360.0f - 180.0f;
		return a + (float) (delta * t);
	}
}
