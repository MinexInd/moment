package net.minex.moment.client.replay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Render-time overrides for one replay. Null fields mean "keep whatever the client has". */
public final class RenderProfile {
	public List<String> resourcePacks;
	public String shaderPack;
	public Integer fov;
	public Integer renderDistance;
	public Integer simulationDistance;
	public Double gamma;
	public Boolean smoothLighting;
	public Boolean bobbing;
	public Boolean entityShadows;
	public String graphics;
	public String particles;
	public String clouds;
	public Long timeOfDay;
	public String weather;
	public Boolean hideHudInFreecam;
	public List<Keyframe> keyframes;
	private transient boolean keyframesSorted;

	public boolean isEmpty() {
		return resourcePacks == null && shaderPack == null && fov == null && renderDistance == null
				&& simulationDistance == null && gamma == null && smoothLighting == null && bobbing == null
				&& entityShadows == null && graphics == null && particles == null && clouds == null
				&& timeOfDay == null && weather == null && hideHudInFreecam == null;
	}

	public List<String> packsOrEmpty() {
		return resourcePacks == null ? List.of() : new ArrayList<>(resourcePacks);
	}

	/** Options only: keyframes never nest. */
	public RenderProfile copyOptions() {
		RenderProfile copy = new RenderProfile();
		copy.mergeFrom(this);
		return copy;
	}

	/** Copies every field this profile actually sets; null means "no opinion". */
	public void mergeFrom(RenderProfile other) {
		if (other == null) {
			return;
		}
		if (other.resourcePacks != null) {
			resourcePacks = new ArrayList<>(other.resourcePacks);
		}
		if (other.shaderPack != null) {
			shaderPack = other.shaderPack;
		}
		if (other.fov != null) {
			fov = other.fov;
		}
		if (other.renderDistance != null) {
			renderDistance = other.renderDistance;
		}
		if (other.simulationDistance != null) {
			simulationDistance = other.simulationDistance;
		}
		if (other.gamma != null) {
			gamma = other.gamma;
		}
		if (other.smoothLighting != null) {
			smoothLighting = other.smoothLighting;
		}
		if (other.bobbing != null) {
			bobbing = other.bobbing;
		}
		if (other.entityShadows != null) {
			entityShadows = other.entityShadows;
		}
		if (other.graphics != null) {
			graphics = other.graphics;
		}
		if (other.particles != null) {
			particles = other.particles;
		}
		if (other.clouds != null) {
			clouds = other.clouds;
		}
		if (other.timeOfDay != null) {
			timeOfDay = other.timeOfDay;
		}
		if (other.weather != null) {
			weather = other.weather;
		}
		if (other.hideHudInFreecam != null) {
			hideHudInFreecam = other.hideHudInFreecam;
		}
	}

	public List<Keyframe> sortedKeyframes() {
		if (keyframes == null || keyframes.isEmpty()) {
			return List.of();
		}
		if (!keyframesSorted) {
			keyframes.sort(Comparator.comparingLong(keyframe -> keyframe.atMs));
			keyframesSorted = true;
		}
		return keyframes;
	}

	/** Last keyframe at or before {@code timeMs}, or -1 when none has started. */
	public int keyframeIndexAt(long timeMs) {
		List<Keyframe> sorted = sortedKeyframes();
		int n = sorted.size();
		if (n == 0) {
			return -1;
		}
		int index = -1;
		for (int i = 0; i < n; i++) {
			if (sorted.get(i).atMs > timeMs) {
				break;
			}
			index = i;
		}
		return index;
	}

	public RenderProfile resolveAt(long timeMs) {
		RenderProfile resolved = copyOptions();
		List<Keyframe> sorted = sortedKeyframes();
		for (int i = 0, n = sorted.size(); i < n; i++) {
			Keyframe keyframe = sorted.get(i);
			if (keyframe.atMs > timeMs) {
				break;
			}
			resolved.mergeFrom(keyframe.profile);
		}
		return resolved;
	}

	/** Adds or replaces a keyframe close to {@code atMs} and keeps the list ordered. */
	public void putKeyframe(long atMs, RenderProfile settings) {
		if (keyframes == null) {
			keyframes = new ArrayList<>();
		}
		keyframes.removeIf(keyframe -> Math.abs(keyframe.atMs - atMs) < 250);
		keyframes.add(new Keyframe(atMs, settings.copyOptions()));
		keyframes.sort(Comparator.comparingLong(keyframe -> keyframe.atMs));
		keyframesSorted = true;
	}

	public boolean removeKeyframeNear(long atMs, long toleranceMs) {
		if (keyframes == null) {
			return false;
		}
		boolean removed = keyframes.removeIf(keyframe -> Math.abs(keyframe.atMs - atMs) <= toleranceMs);
		if (removed) {
			keyframesSorted = false;
		}
		return removed;
	}

	public static final class Keyframe {
		public long atMs;
		public RenderProfile profile;

		public Keyframe() {
		}

		public Keyframe(long atMs, RenderProfile profile) {
			this.atMs = atMs;
			this.profile = profile;
		}
	}
}
