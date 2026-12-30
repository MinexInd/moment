package net.minex.moment.client.replay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure camera keyframe data model and spline evaluator shared by live replay playback,
 * offline export, and 3D path preview.
 */
public final class CameraPath {
	public enum Easing {
		LINEAR,
		SMOOTH,
		EASE_IN_OUT,
		HOLD
	}

	public record CameraKeyframe(
			long atMs,
			double x,
			double y,
			double z,
			float yaw,
			float pitch,
			float roll,
			float fov,
			Easing easing) {
		public CameraKeyframe {
			atMs = Math.max(0L, atMs);
			x = finiteOrZero(x);
			y = finiteOrZero(y);
			z = finiteOrZero(z);
			yaw = normalizeAngle(finiteOrZero(yaw));
			pitch = Math.max(-89.9f, Math.min(89.9f, finiteOrZero(pitch)));
			roll = Math.max(-45.0f, Math.min(45.0f, finiteOrZero(roll)));
			float f = finiteOrZero(fov);
			fov = f <= 0.0f ? -1.0f : Math.max(20.0f, Math.min(150.0f, f));
			easing = easing == null ? Easing.SMOOTH : easing;
		}

		public CameraKeyframe withTime(long newAtMs) {
			return new CameraKeyframe(newAtMs, x, y, z, yaw, pitch, roll, fov, easing);
		}

		public CameraKeyframe withEasing(Easing newEasing) {
			return new CameraKeyframe(atMs, x, y, z, yaw, pitch, roll, fov, newEasing);
		}

		public CameraKeyframe withFov(float newFov) {
			return new CameraKeyframe(atMs, x, y, z, yaw, pitch, roll, newFov, easing);
		}

		public Pose toPose() {
			return new Pose(x, y, z, yaw, pitch, roll, fov);
		}
	}

	public record Pose(double x, double y, double z, float yaw, float pitch, float roll, float fov) {
	}

	public record PathSample(double x, double y, double z, double speedBlocksPerSec) {
	}

	private CameraPath() {
	}

	public static List<CameraKeyframe> sort(List<CameraKeyframe> input) {
		if (input == null || input.isEmpty()) {
			return List.of();
		}
		List<CameraKeyframe> out = new ArrayList<>(input.size());
		for (CameraKeyframe kf : input) {
			if (kf != null) {
				out.add(kf);
			}
		}
		out.sort(Comparator.comparingLong(CameraKeyframe::atMs));
		return out;
	}

	public static Pose evaluate(List<CameraKeyframe> raw, double tMs) {
		List<CameraKeyframe> kfs = sort(raw);
		if (kfs.isEmpty()) {
			return null;
		}
		if (kfs.size() == 1 || tMs <= kfs.getFirst().atMs()) {
			return kfs.getFirst().toPose();
		}
		if (tMs >= kfs.getLast().atMs()) {
			return kfs.getLast().toPose();
		}

		int idx = 0;
		for (int i = 0; i < kfs.size() - 1; i++) {
			if (tMs >= kfs.get(i).atMs() && tMs <= kfs.get(i + 1).atMs()) {
				idx = i;
				break;
			}
		}
		CameraKeyframe k1 = kfs.get(idx);
		CameraKeyframe k2 = kfs.get(idx + 1);
		long span = k2.atMs() - k1.atMs();
		if (span <= 0L) {
			return k2.toPose();
		}
		double u = Math.max(0.0, Math.min(1.0, (tMs - k1.atMs()) / span));
		if (k1.easing() == Easing.HOLD) {
			return u >= 1.0 ? k2.toPose() : k1.toPose();
		}

		double yaw1 = k1.yaw();
		double yaw2 = yaw1 + shortestAngleDelta(yaw1, k2.yaw());
		double roll1 = k1.roll();
		double roll2 = roll1 + shortestAngleDelta(roll1, k2.roll());

		if (k1.easing() == Easing.LINEAR || k1.easing() == Easing.EASE_IN_OUT) {
			double t = k1.easing() == Easing.EASE_IN_OUT ? easeInOutCubic(u) : u;
			return new Pose(
					lerp(k1.x(), k2.x(), t),
					lerp(k1.y(), k2.y(), t),
					lerp(k1.z(), k2.z(), t),
					normalizeAngle((float) lerp(yaw1, yaw2, t)),
					clampPitch((float) lerp(k1.pitch(), k2.pitch(), t)),
					clampRoll((float) lerp(roll1, roll2, t)),
					interpolateFov(k1.fov(), k2.fov(), t));
		}

		CameraKeyframe k0 = idx > 0 ? kfs.get(idx - 1) : k1;
		CameraKeyframe k3 = idx + 2 < kfs.size() ? kfs.get(idx + 2) : k2;

		double yaw0 = yaw1 + shortestAngleDelta(yaw1, k0.yaw());
		double yaw3 = yaw2 + shortestAngleDelta(yaw2, k3.yaw());
		double roll0 = roll1 + shortestAngleDelta(roll1, k0.roll());
		double roll3 = roll2 + shortestAngleDelta(roll2, k3.roll());

		double px = catmullRom(k0.x(), k1.x(), k2.x(), k3.x(), u);
		double py = catmullRom(k0.y(), k1.y(), k2.y(), k3.y(), u);
		double pz = catmullRom(k0.z(), k1.z(), k2.z(), k3.z(), u);
		float pyaw = normalizeAngle((float) catmullRom(yaw0, yaw1, yaw2, yaw3, u));
		float ppitch = clampPitch((float) catmullRom(k0.pitch(), k1.pitch(), k2.pitch(), k3.pitch(), u));
		float proll = clampRoll((float) catmullRom(roll0, roll1, roll2, roll3, u));
		float pfov = interpolateFov(k1.fov(), k2.fov(), easeInOutCubic(u));
		return new Pose(px, py, pz, pyaw, ppitch, proll, pfov);
	}

	public static List<PathSample> samplePath(List<CameraKeyframe> raw, int subdivisionsPerSegment) {
		List<CameraKeyframe> kfs = sort(raw);
		if (kfs.size() < 2) {
			return List.of();
		}
		int steps = Math.max(2, Math.min(32, subdivisionsPerSegment));
		List<PathSample> out = new ArrayList<>((kfs.size() - 1) * steps + 1);
		Pose prevPose = null;
		double prevMs = 0.0;
		for (int i = 0; i < kfs.size() - 1; i++) {
			CameraKeyframe a = kfs.get(i);
			CameraKeyframe b = kfs.get(i + 1);
			if (b.atMs() <= a.atMs()) {
				continue;
			}
			int segSteps = a.easing() == Easing.HOLD ? 1 : steps;
			for (int s = 0; s < segSteps; s++) {
				double tMs = a.atMs() + ((b.atMs() - a.atMs()) * (double) s) / segSteps;
				Pose pose = evaluate(kfs, tMs);
				double speed = prevPose == null ? 0.0 : speedBetween(prevPose, prevMs, pose, tMs);
				out.add(new PathSample(pose.x(), pose.y(), pose.z(), speed));
				prevPose = pose;
				prevMs = tMs;
			}
		}
		CameraKeyframe last = kfs.getLast();
		Pose endPose = last.toPose();
		double endSpeed = prevPose == null ? 0.0 : speedBetween(prevPose, prevMs, endPose, last.atMs());
		out.add(new PathSample(endPose.x(), endPose.y(), endPose.z(), endSpeed));
		return out;
	}

	private static double speedBetween(Pose a, double aMs, Pose b, double bMs) {
		double dtSec = (bMs - aMs) / 1000.0;
		if (dtSec <= 1e-4) {
			return 0.0;
		}
		double dx = b.x() - a.x();
		double dy = b.y() - a.y();
		double dz = b.z() - a.z();
		return Math.sqrt(dx * dx + dy * dy + dz * dz) / dtSec;
	}

	private static double catmullRom(double p0, double p1, double p2, double p3, double t) {
		double t2 = t * t;
		double t3 = t2 * t;
		return 0.5 * ((2.0 * p1)
				+ (-p0 + p2) * t
				+ (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
				+ (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3);
	}

	private static double easeInOutCubic(double t) {
		return t < 0.5 ? 4.0 * t * t * t : 1.0 - Math.pow(-2.0 * t + 2.0, 3.0) / 2.0;
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	private static float interpolateFov(float a, float b, double t) {
		if (a <= 0.0f && b <= 0.0f) {
			return -1.0f;
		}
		float fa = a <= 0.0f ? b : a;
		float fb = b <= 0.0f ? a : b;
		return (float) lerp(fa, fb, t);
	}

	static double shortestAngleDelta(double fromDeg, double toDeg) {
		double d = (toDeg - fromDeg) % 360.0;
		if (d > 180.0) d -= 360.0;
		if (d < -180.0) d += 360.0;
		return d;
	}

	static float normalizeAngle(float a) {
		float r = a % 360.0f;
		if (r > 180.0f) r -= 360.0f;
		if (r < -180.0f) r += 360.0f;
		return r;
	}

	private static float clampPitch(float p) {
		return Math.max(-89.9f, Math.min(89.9f, p));
	}

	private static float clampRoll(float r) {
		return Math.max(-45.0f, Math.min(45.0f, r));
	}

	private static double finiteOrZero(double v) {
		return Double.isFinite(v) ? v : 0.0;
	}

	private static float finiteOrZero(float v) {
		return Float.isFinite(v) ? v : 0.0f;
	}
}
