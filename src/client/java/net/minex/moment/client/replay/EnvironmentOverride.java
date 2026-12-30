package net.minex.moment.client.replay;

/**
 * Active replay environment & visual effects overrides resolved from RenderProfile
 * and ReplayProject, consumed by world/HUD/camera mixins.
 */
public final class EnvironmentOverride {
	public enum HudElement {
		MAIN,
		CHAT,
		BOSS_BAR,
		SCOREBOARD
	}

	private static volatile Long timeOfDay;
	private static volatile String weather;
	private static volatile boolean hideHudInFreecam = true;
	private static volatile boolean showHud = true;
	private static volatile boolean showChat = true;
	private static volatile boolean showBossBar = true;
	private static volatile boolean showScoreboard = true;
	private static volatile boolean ruleOfThirds = false;
	private static volatile String aspectGuide = "original";
	private static volatile ReplayProject.VisualEffects effects = ReplayProject.VisualEffects.DEFAULT;

	private EnvironmentOverride() {
	}

	public static void apply(RenderProfile profile) {
		if (profile == null) {
			timeOfDay = null;
			weather = null;
			hideHudInFreecam = true;
			return;
		}
		timeOfDay = profile.timeOfDay;
		weather = profile.weather;
		if (profile.hideHudInFreecam != null) {
			hideHudInFreecam = profile.hideHudInFreecam;
		}
	}

	public static void syncFromProject(ReplayProject project) {
		if (project == null) {
			showHud = true;
			showChat = true;
			showBossBar = true;
			showScoreboard = true;
			ruleOfThirds = false;
			effects = ReplayProject.VisualEffects.DEFAULT;
			return;
		}
		showHud = project.showHud();
		showChat = project.showChat();
		showBossBar = project.showBossBar();
		showScoreboard = project.showScoreboard();
		ruleOfThirds = project.ruleOfThirds();
		effects = project.effects();
	}

	public static void clear() {
		timeOfDay = null;
		weather = null;
		hideHudInFreecam = true;
		showHud = true;
		showChat = true;
		showBossBar = true;
		showScoreboard = true;
		ruleOfThirds = false;
		aspectGuide = "original";
		effects = ReplayProject.VisualEffects.DEFAULT;
	}

	public static boolean isElementVisible(HudElement elem) {
		return switch (elem) {
			case MAIN -> showHud;
			case CHAT -> showChat;
			case BOSS_BAR -> showBossBar;
			case SCOREBOARD -> showScoreboard;
		};
	}

	public static boolean showHud() { return showHud; }
	public static void setShowHud(boolean v) { showHud = v; }
	public static boolean showChat() { return showChat; }
	public static void setShowChat(boolean v) { showChat = v; }
	public static boolean showBossBar() { return showBossBar; }
	public static void setShowBossBar(boolean v) { showBossBar = v; }
	public static boolean showScoreboard() { return showScoreboard; }
	public static void setShowScoreboard(boolean v) { showScoreboard = v; }
	public static boolean ruleOfThirds() { return ruleOfThirds; }
	public static void setRuleOfThirds(boolean v) { ruleOfThirds = v; }
	public static String aspectGuide() { return aspectGuide; }
	public static void setAspectGuide(String v) {
		aspectGuide = net.minex.moment.client.export.ExportSettings.normalizeAspectCrop(v);
	}

	public static Long timeOfDay() {
		return timeOfDay;
	}

	public static void setTimeOfDay(Long value) {
		timeOfDay = value;
	}

	public static String weather() {
		return weather;
	}

	public static void setWeather(String value) {
		weather = value;
	}

	public static ReplayProject.VisualEffects effects() {
		return effects;
	}

	public static void setEffects(ReplayProject.VisualEffects fx) {
		effects = fx == null ? ReplayProject.VisualEffects.DEFAULT : fx;
	}

	public static boolean hideHudInFreecam() {
		return hideHudInFreecam;
	}

	public static boolean hasRainOverride() {
		return weather != null && !weather.isBlank() && !"RECORDED".equalsIgnoreCase(weather);
	}

	public static float rainGradient() {
		if ("RAIN".equalsIgnoreCase(weather) || "THUNDER".equalsIgnoreCase(weather)) {
			return 1.0f;
		}
		return 0.0f;
	}

	public static float thunderGradient() {
		if ("THUNDER".equalsIgnoreCase(weather)) {
			return 1.0f;
		}
		return 0.0f;
	}
}
