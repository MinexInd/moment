package net.minex.moment.client.ui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.RoundedRect;
import net.minex.moment.client.ui.core.Theme;

import java.util.Locale;

/**
 * Shared Minecraft 1.21.11 drawing primitives for the Moment Studio UI:
 * anti-aliased nine-slice cards/controls/pills/shadows, crisp flat typography
 * (shadow = false on dark panels), 1px hairlines, and monochrome vector icons.
 */
public final class StudioDraw {
	public static final Identifier SPRITE_PANEL_R4_FILL = Identifier.of("moment", "ui/panel_r4_fill");
	public static final Identifier SPRITE_PANEL_R4_RING = Identifier.of("moment", "ui/panel_r4_ring");
	public static final Identifier SPRITE_PANEL_R6_FILL = Identifier.of("moment", "ui/panel_r6_fill");
	public static final Identifier SPRITE_PANEL_R6_RING = Identifier.of("moment", "ui/panel_r6_ring");
	public static final Identifier SPRITE_PILL_H8 = Identifier.of("moment", "ui/pill_h8");
	public static final Identifier SPRITE_PILL_H12 = Identifier.of("moment", "ui/pill_h12");
	public static final Identifier SPRITE_PILL_H14 = Identifier.of("moment", "ui/pill_h14");
	public static final Identifier SPRITE_PILL_H16 = Identifier.of("moment", "ui/pill_h16");
	public static final Identifier SPRITE_PILL_H20 = Identifier.of("moment", "ui/pill_h20");
	public static final Identifier SPRITE_SHADOW_R6_P8 = Identifier.of("moment", "ui/shadow_r6_p8");

	private StudioDraw() {}

	/** Draws a radius-6 card using anti-aliased nine-slice sprites. */
	public static void drawCard(DrawContext ctx, int x, int y, int w, int h, int fillArgb, int ringArgb) {
		if (w <= 0 || h <= 0) return;
		if (w < 12 || h < 12) {
			drawControl(ctx, x, y, w, h, fillArgb, ringArgb);
			return;
		}
		if ((fillArgb >>> 24) != 0) {
			ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, SPRITE_PANEL_R6_FILL, x, y, w, h, fillArgb);
		}
		if ((ringArgb >>> 24) != 0) {
			ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, SPRITE_PANEL_R6_RING, x, y, w, h, ringArgb);
		}
	}

	/** Draws a radius-6 floating card or modal with an 8px soft drop shadow underneath. */
	public static void drawCardWithShadow(DrawContext ctx, int x, int y, int w, int h, int fillArgb, int ringArgb) {
		if (w <= 0 || h <= 0) return;
		int shadowCol = Theme.p().shadow();
		if ((shadowCol >>> 24) != 0) {
			ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, SPRITE_SHADOW_R6_P8,
					x - 8, y - 8 + 3, w + 16, h + 16, shadowCol);
		}
		drawCard(ctx, x, y, w, h, fillArgb, ringArgb);
	}

	/** Draws a radius-4 control (button, checkbox, input box) using nine-slice sprites. */
	public static void drawControl(DrawContext ctx, int x, int y, int w, int h, int fillArgb, int ringArgb) {
		if (w <= 0 || h <= 0) return;
		if (w < 8 || h < 8) {
			drawPanel(ctx, x, y, w, h, fillArgb, ringArgb);
			return;
		}
		if ((fillArgb >>> 24) != 0) {
			ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, SPRITE_PANEL_R4_FILL, x, y, w, h, fillArgb);
		}
		if ((ringArgb >>> 24) != 0) {
			ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, SPRITE_PANEL_R4_RING, x, y, w, h, ringArgb);
		}
	}

	/** Draws a stadium-rounded badge/tag pill selecting the matching pill sprite for {@code h}. */
	public static void drawBadgePill(DrawContext ctx, int x, int y, int w, int h, int fillArgb) {
		if (w <= 0 || h <= 0 || (fillArgb >>> 24) == 0) return;
		Identifier sprite;
		int minW;
		if (h <= 9) {
			sprite = SPRITE_PILL_H8;
			minW = 8;
		} else if (h <= 13) {
			sprite = SPRITE_PILL_H12;
			minW = 12;
		} else if (h <= 15) {
			sprite = SPRITE_PILL_H14;
			minW = 14;
		} else if (h <= 18) {
			sprite = SPRITE_PILL_H16;
			minW = 16;
		} else {
			sprite = SPRITE_PILL_H20;
			minW = 20;
		}
		if (w < minW) {
			drawControl(ctx, x, y, w, h, fillArgb, 0);
			return;
		}
		ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, sprite, x, y, w, h, fillArgb);
	}

	public static void drawPanel(DrawContext ctx, int x, int y, int w, int h, int bg, int border) {
		drawPanel(ctx, x, y, w, h, bg, border, 0);
	}

	public static void drawPanel(DrawContext ctx, int x, int y, int w, int h, int bg, int border, int radius) {
		if (w <= 0 || h <= 0) return;
		if (radius >= Theme.R_LG && w >= 12 && h >= 12) {
			drawCard(ctx, x, y, w, h, bg, border);
			return;
		}
		if (radius > 0 && w >= 8 && h >= 8) {
			drawControl(ctx, x, y, w, h, bg, border);
			return;
		}
		if ((bg >>> 24) != 0) {
			ctx.fill(x, y, x + w, y + h, bg);
		}
		if ((border >>> 24) != 0 && w >= 2 && h >= 2) {
			ctx.fill(x, y, x + w, y + 1, border);
			ctx.fill(x, y + h - 1, x + w, y + h, border);
			ctx.fill(x, y + 1, x + 1, y + h - 1, border);
			ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, border);
		}
	}

	public static void drawRoundedRect(DrawContext ctx, int x, int y, int w, int h, int radius, int argb) {
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
		if (radius <= 0) {
			ctx.fill(x, y, x + w, y + h, argb);
			return;
		}
		RoundedRect.fill(ctx::fill, x, y, w, h, radius, argb, true);
	}

	public static void drawHairlineH(DrawContext ctx, int x, int y, int w, int color) {
		if (w > 0) ctx.fill(x, y, x + w, y + 1, color);
	}

	public static void drawHairlineV(DrawContext ctx, int x, int y, int h, int color) {
		if (h > 0) ctx.fill(x, y, x + 1, y + h, color);
	}

	/** Flat crisp text (shadow = false) for dark UI panels, cards, buttons, and controls. */
	public static void drawText(DrawContext ctx, TextRenderer font, String text, int x, int y, int argb) {
		if (text != null && !text.isEmpty()) {
			ctx.drawText(font, text, x, y, argb, false);
		}
	}

	/** Flat crisp text (shadow = false) for dark UI panels, cards, buttons, and controls. */
	public static void drawText(DrawContext ctx, TextRenderer font, Text text, int x, int y, int argb) {
		if (text != null) {
			ctx.drawText(font, text, x, y, argb, false);
		}
	}

	/** Flat crisp centered text (shadow = false) for dark UI surfaces. */
	public static void drawCenteredText(DrawContext ctx, TextRenderer font, String text, int cx, int y, int argb) {
		if (text != null && !text.isEmpty()) {
			ctx.drawText(font, text, cx - font.getWidth(text) / 2, y, argb, false);
		}
	}

	/** Flat crisp centered Text component (shadow = false) for dark UI surfaces. */
	public static void drawCenteredText(DrawContext ctx, TextRenderer font, Text text, int cx, int y, int argb) {
		if (text != null) {
			ctx.drawText(font, text, cx - font.getWidth(text) / 2, y, argb, false);
		}
	}

	/** Flat crisp right-aligned text (shadow = false) for tabular numbers and badges. */
	public static void drawRightText(DrawContext ctx, TextRenderer font, String text, int rightX, int y, int argb) {
		if (text != null && !text.isEmpty()) {
			ctx.drawText(font, text, rightX - font.getWidth(text), y, argb, false);
		}
	}

	/** Quiet section header: muted small label + 1px hairline rule underneath, no ASCII fluff. */
	public static void drawSectionHeader(DrawContext ctx, TextRenderer font, String title, int x, int y, int width) {
		if (title == null || title.isEmpty() || width <= 0) return;
		Palette p = Theme.p();
		String upper = title.toUpperCase(Locale.ROOT);
		drawText(ctx, font, upper, x, y, p.textMuted());
		drawHairlineH(ctx, x, y + font.fontHeight + 2, width, p.border());
	}

	/** Compatibility overload matching (ctx, font, x, y, width, title) parameter order. */
	public static void drawSectionHeader(DrawContext ctx, TextRenderer font, int x, int y, int w, String title) {
		drawSectionHeader(ctx, font, title, x, y, w);
	}

	/** Draws crisp monochrome vector icons inside an integer bounding box (x, y, size x size). */
	public static void drawVectorIcon(DrawContext ctx, String iconId, int x, int y, int size, int color) {
		if (iconId == null || iconId.isEmpty() || size < 4) return;
		int cx = x + size / 2;
		int cy = y + size / 2;
		int r = Math.max(2, (size - 2) / 2);

		switch (iconId) {
			case "play" -> {
				int left = cx - r + 1;
				int span = Math.max(3, r * 2 - 1);
				for (int col = 0; col < span; col++) {
					int halfH = Math.max(0, (span - 1 - col) * r / Math.max(1, span - 1));
					ctx.fill(left + col, cy - halfH, left + col + 1, cy + halfH + 1, color);
				}
			}
			case "pause" -> {
				int barW = Math.max(2, r / 2);
				int gap = Math.max(2, barW);
				ctx.fill(cx - gap / 2 - barW, cy - r + 1, cx - gap / 2, cy + r, color);
				ctx.fill(cx + (gap + 1) / 2, cy - r + 1, cx + (gap + 1) / 2 + barW, cy + r, color);
			}
			case "prev" -> {
				ctx.fill(cx - r, cy - r + 1, cx - r + 2, cy + r, color);
				int triRight = cx + r;
				int span = Math.max(3, r + 1);
				for (int col = 0; col < span; col++) {
					int halfH = Math.max(0, (span - 1 - col) * (r - 1) / Math.max(1, span - 1));
					ctx.fill(triRight - col - 1, cy - halfH, triRight - col, cy + halfH + 1, color);
				}
			}
			case "next" -> {
				ctx.fill(cx + r - 1, cy - r + 1, cx + r + 1, cy + r, color);
				int triLeft = cx - r;
				int span = Math.max(3, r + 1);
				for (int col = 0; col < span; col++) {
					int halfH = Math.max(0, (span - 1 - col) * (r - 1) / Math.max(1, span - 1));
					ctx.fill(triLeft + col, cy - halfH, triLeft + col + 1, cy + halfH + 1, color);
				}
			}
			case "step_back" -> {
				for (int t = 0; t < 2; t++) {
					int right = cx + (t == 0 ? 0 : r);
					int span = Math.max(3, r);
					for (int col = 0; col < span; col++) {
						int halfH = Math.max(0, (span - 1 - col) * (r - 1) / Math.max(1, span - 1));
						ctx.fill(right - col - 1, cy - halfH, right - col, cy + halfH + 1, color);
					}
				}
			}
			case "step_fwd" -> {
				for (int t = 0; t < 2; t++) {
					int left = cx - r + t * r;
					int span = Math.max(3, r);
					for (int col = 0; col < span; col++) {
						int halfH = Math.max(0, (span - 1 - col) * (r - 1) / Math.max(1, span - 1));
						ctx.fill(left + col, cy - halfH, left + col + 1, cy + halfH + 1, color);
					}
				}
			}
			case "split" -> {
				ctx.fill(cx, cy - r, cx + 1, cy + r + 1, color);
				ctx.fill(cx - 2, cy - r, cx + 3, cy - r + 1, color);
				ctx.fill(cx - 2, cy + r, cx + 3, cy + r + 1, color);
				ctx.fill(cx - r, cy - 1, cx - 1, cy + 2, Colors.mulAlpha(color, 0.7f));
				ctx.fill(cx + 2, cy - 1, cx + r + 1, cy + 2, Colors.mulAlpha(color, 0.7f));
			}
			case "trash" -> {
				ctx.fill(cx - 2, cy - r, cx + 2, cy - r + 1, color);
				ctx.fill(cx - r, cy - r + 1, cx + r, cy - r + 2, color);
				ctx.fill(cx - r + 1, cy - r + 3, cx + r - 1, cy - r + 4, color);
				ctx.fill(cx - r + 1, cy + r, cx + r - 1, cy + r + 1, color);
				ctx.fill(cx - r + 1, cy - r + 3, cx - r + 2, cy + r + 1, color);
				ctx.fill(cx + r - 2, cy - r + 3, cx + r - 1, cy + r + 1, color);
				ctx.fill(cx, cy - r + 4, cx + 1, cy + r - 1, color);
			}
			case "undo" -> {
				ctx.fill(cx - r + 1, cy - 1, cx + r, cy, color);
				ctx.fill(cx + r - 1, cy - 1, cx + r, cy + r, color);
				ctx.fill(cx - 1, cy + r - 1, cx + r, cy + r, color);
				ctx.fill(cx - r, cy - 1, cx - r + 2, cy, color);
				ctx.fill(cx - r + 1, cy - 2, cx - r + 3, cy - 1, color);
				ctx.fill(cx - r + 1, cy, cx - r + 3, cy + 1, color);
			}
			case "eye" -> {
				ctx.fill(cx - r, cy - 1, cx - r + 2, cy + 2, color);
				ctx.fill(cx + r - 1, cy - 1, cx + r + 1, cy + 2, color);
				ctx.fill(cx - r + 2, cy - 3, cx + r - 1, cy - 2, color);
				ctx.fill(cx - r + 2, cy + 2, cx + r - 1, cy + 3, color);
				ctx.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
			}
			case "camera" -> {
				ctx.fill(cx - r, cy - r + 2, cx + r + 1, cy + r, color);
				ctx.fill(cx - 2, cy - r, cx + 2, cy - r + 2, color);
				ctx.fill(cx - 2, cy - 1, cx + 2, cy + 3, Theme.p().surface1());
				ctx.fill(cx - 1, cy, cx + 1, cy + 2, color);
			}
			case "music" -> {
				ctx.fill(cx, cy - r, cx + 1, cy + r - 1, color);
				ctx.fill(cx, cy - r, cx + r, cy - r + 2, color);
				ctx.fill(cx - 3, cy + r - 2, cx + 1, cy + r + 1, color);
			}
			case "export" -> {
				ctx.fill(cx, cy - r, cx + 1, cy + 2, color);
				ctx.fill(cx - 2, cy - r + 2, cx + 3, cy - r + 3, color);
				ctx.fill(cx - r, cy + r - 2, cx - r + 1, cy + r + 1, color);
				ctx.fill(cx + r, cy + r - 2, cx + r + 1, cy + r + 1, color);
				ctx.fill(cx - r, cy + r, cx + r + 1, cy + r + 1, color);
			}
			case "settings" -> {
				ctx.fill(cx - r, cy - 3, cx + r + 1, cy - 2, color);
				ctx.fill(cx - r, cy + 2, cx + r + 1, cy + 3, color);
				ctx.fill(cx - 2, cy - 4, cx, cy - 1, color);
				ctx.fill(cx + 1, cy + 1, cx + 3, cy + 4, color);
			}
			case "search" -> {
				ctx.fill(cx - 3, cy - 3, cx + 1, cy - 2, color);
				ctx.fill(cx - 3, cy + 1, cx + 1, cy + 2, color);
				ctx.fill(cx - 3, cy - 2, cx - 2, cy + 1, color);
				ctx.fill(cx, cy - 2, cx + 1, cy + 1, color);
				ctx.fill(cx + 1, cy + 1, cx + 3, cy + 2, color);
				ctx.fill(cx + 2, cy + 2, cx + 4, cy + 4, color);
			}
			case "target" -> {
				ctx.fill(cx - 1, cy - r, cx + 1, cy - 1, color);
				ctx.fill(cx - 1, cy + 2, cx + 1, cy + r + 1, color);
				ctx.fill(cx - r, cy - 1, cx - 1, cy + 1, color);
				ctx.fill(cx + 2, cy - 1, cx + r + 1, cy + 1, color);
			}
			case "chevron_down" -> {
				ctx.fill(cx - 3, cy - 1, cx - 1, cy, color);
				ctx.fill(cx + 2, cy - 1, cx + 4, cy, color);
				ctx.fill(cx - 2, cy, cx, cy + 1, color);
				ctx.fill(cx + 1, cy, cx + 3, cy + 1, color);
				ctx.fill(cx - 1, cy + 1, cx + 2, cy + 2, color);
			}
			case "plus" -> {
				ctx.fill(cx - r + 1, cy, cx + r, cy + 1, color);
				ctx.fill(cx, cy - r + 1, cx + 1, cy + r, color);
			}
			case "minus" -> ctx.fill(cx - r + 1, cy, cx + r, cy + 1, color);
			case "check" -> {
				ctx.fill(cx - 3, cy, cx - 1, cy + 2, color);
				ctx.fill(cx - 1, cy + 1, cx + 1, cy + 3, color);
				ctx.fill(cx + 1, cy - 1, cx + 3, cy + 1, color);
				ctx.fill(cx + 2, cy - 3, cx + 4, cy, color);
			}
			default -> ctx.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
		}
	}
}
