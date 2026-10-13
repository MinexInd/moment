package net.minex.moment.client.replay;

/** Camera control modes available during replay playback. */
public enum CameraMode {
	FIRST_PERSON("moment.camera.first_person", "First-Person"),
	FREECAM("moment.camera.freecam", "Freecam"),
	SPECTATOR_FOLLOW("moment.camera.spectator", "Spectator");

	private final String translationKey;
	private final String fallback;

	CameraMode(String translationKey, String fallback) {
		this.translationKey = translationKey;
		this.fallback = fallback;
	}

	public String translationKey() {
		return translationKey;
	}

	public String fallback() {
		return fallback;
	}

	public CameraMode next() {
		CameraMode[] values = values();
		return values[(ordinal() + 1) % values.length];
	}
}
