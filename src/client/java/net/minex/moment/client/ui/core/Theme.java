package net.minex.moment.client.ui.core;

/** Spacing, corner radii, control metrics, and motion timing tokens. */
public final class Theme {
	private Theme() {}

	private static volatile Palette palette = Palette.GRAPHITE;

	public static Palette p() { return palette; }
	public static void set(Palette p) { if (p != null) palette = p; }

	// spacing scale (logical px)
	public static final int S1 = 2, S2 = 4, S3 = 8, S4 = 12, S5 = 16, S6 = 24, S7 = 32;

	// corner radii
	public static final int R_SM = 3, R_MD = 4, R_LG = 6, R_WINDOW = 8;

	// control metrics
	public static final int CONTROL_H = 20;
	public static final int ROW_H = 24;
	public static final int COMPACT_ROW_H = 20;
	public static final int TOGGLE_W = 26, TOGGLE_H = 14;
	public static final int SLIDER_TRACK_H = 4, SLIDER_KNOB = 10;
	public static final int SCROLLBAR_W = 3;
	public static final int MIN_HIT = 16;

	// motion (ms)
	public static final int HOVER_MS = 110, PRESS_MS = 70, TOGGLE_MS = 150, PANEL_MS = 180, FADE_MS = 120;
	public static final int TOOLTIP_DELAY_MS = 400;

	// type (logical px)
	public static final int TEXT_SM = 8, TEXT_MD = 9, TEXT_LG = 11, TEXT_XL = 14;
}
