package net.minex.moment.client.ui.core;

/**
 * Colour palette tokens for Moment Studio UI.
 * Default GRAPHITE palette uses neutral dark charcoal surfaces and a single cobalt-blue accent.
 */
public record Palette(
		String name, boolean dark,
		int surface0, int surface1, int surface2, int surface3,
		int text, int textDim, int textDisabled,
		int accent, int accentHover, int accentPress, int onAccent,
		int success, int warning, int danger,
		int border, int borderStrong, int scrim, int shadow) {

	public static final Palette GRAPHITE = new Palette("graphite", true,
			0xF014161B, 0xFF1A1D24, 0xFF232730, 0xFF2C313C,
			0xFFF1F5F9, 0xFF94A3B8, 0xFF475569,
			0xFF3B82F6, 0xFF60A5FA, 0xFF2563EB, 0xFFF8FAFC,
			0xFF22C55E, 0xFFF59E0B, 0xFFEF4444,
			0xFF2E333F, 0xFF475569, 0x99000000, 0x66000000);

	public static final Palette INK_MINT = new Palette("ink-mint", true,
			0xEE111514, 0xFF171D1B, 0xFF202825, 0xFF2A3430,
			0xFFEEF4F2, 0xFF9AABA6, 0xFF5A6A66,
			0xFF35D6A0, 0xFF5AE3B5, 0xFF28B987, 0xFF0E1412,
			0xFF3DDC97, 0xFFFFB020, 0xFFFF5C5C,
			0xFF283A35, 0xFF3B524C, 0x99000000, 0x66000000);

	public static final Palette SLATE_AMBER = new Palette("slate-amber", true,
			0xEE141418, 0xFF1B1B20, 0xFF24242B, 0xFF2E2E37,
			0xFFF4F2EE, 0xFFA6A39B, 0xFF6A675F,
			0xFFF59E0B, 0xFFFBBF24, 0xFFD97706, 0xFF16130E,
			0xFF22C55E, 0xFFF59E0B, 0xFFEF4444,
			0xFF34343E, 0xFF474754, 0x99000000, 0x66000000);

	public static final Palette DAYLIGHT = new Palette("daylight", false,
			0xEEF2F2F5, 0xFFFFFFFF, 0xFFE9E9EE, 0xFFDCDCE4,
			0xFF16161A, 0xFF575763, 0xFF9A9AA6,
			0xFF2F6BEB, 0xFF2860DB, 0xFF1F4FB8, 0xFFFFFFFF,
			0xFF10784A, 0xFF945500, 0xFFC62F2F,
			0x1A000000, 0x2E000000, 0x66000000, 0x40000000);

	public static final Palette[] ALL = { GRAPHITE, INK_MINT, SLATE_AMBER, DAYLIGHT };

	/** Deep translucent backdrop for floating bars and viewport overlays. */
	public int backdrop() {
		return dark ? 0xEB13151A : surface0;
	}

	/** Dock surface fill for toolbars and timeline tracks. */
	public int dock() {
		return surface0;
	}

	/** Hover fill alias matching surface3 on dark neutral cards. */
	public int hover() {
		return surface3;
	}

	/** Soft 16% translucent tint of the single brand accent. */
	public int accentSoft() {
		return (0x29 << 24) | (accent & 0x00FFFFFF);
	}

	/** Dim secondary label color (#64748B on GRAPHITE). */
	public int textMuted() {
		return dark ? 0xFF64748B : textDim;
	}
}
