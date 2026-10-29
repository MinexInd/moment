package net.minex.moment.client.ui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Anim;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Easing;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;

/**
 * Custom anti-aliased ButtonWidget using nine-slice sprites (zero vanilla stone textures)
 * and crisp flat typography (shadow = false) with smooth 110ms hover / 70ms press transitions.
 */
public class StudioButton extends ButtonWidget {
	public enum Style {
		DEFAULT,
		PRIMARY,
		GHOST,
		DANGER,
		SUBTLE
	}

	private Style style;
	private final Anim hoverAnim = new Anim(0f, Theme.HOVER_MS, Easing::outCubic);
	private final Anim pressAnim = new Anim(0f, Theme.PRESS_MS, Easing::outCubic);

	private boolean activeHighlight;
	private boolean pill;
	private String iconId;
	private String tooltipText;
	private boolean pressing;

	public StudioButton(int x, int y, int w, int h, net.minecraft.text.Text label, Style style, Runnable onPress) {
		super(x, y, w, h, label == null ? net.minecraft.text.Text.empty() : label,
				btn -> {
					if (onPress != null) {
						onPress.run();
					}
				},
				DEFAULT_NARRATION_SUPPLIER);
		this.style = style == null ? Style.DEFAULT : style;
	}

	public StudioButton withActive(boolean active) {
		this.activeHighlight = active;
		return this;
	}

	public StudioButton setActiveState(boolean active) {
		this.activeHighlight = active;
		return this;
	}

	public boolean isActiveHighlight() {
		return activeHighlight;
	}

	public StudioButton withPill(boolean pill) {
		this.pill = pill;
		return this;
	}

	public StudioButton withTooltipText(String tip) {
		this.tooltipText = tip;
		return this;
	}

	public String tooltipText() {
		return tooltipText;
	}

	public StudioButton withStyle(Style style) {
		this.style = style == null ? Style.DEFAULT : style;
		return this;
	}

	public void setStyle(Style style) {
		this.style = style == null ? Style.DEFAULT : style;
	}

	public StudioButton withIcon(String iconId) {
		this.iconId = iconId;
		return this;
	}

	@Override
	protected void drawIcon(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		long now = System.nanoTime();
		if (!this.active || !this.hovered) {
			this.pressing = false;
		}
		hoverAnim.setTarget(this.active && this.hovered ? 1f : 0f, now);
		pressAnim.setTarget(this.active && this.pressing ? 1f : 0f, now);
		float hv = hoverAnim.get(now);
		float pr = pressAnim.get(now);

		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();

		int fill;
		int ring;
		int fg;

		if (!this.active) {
			fill = style == Style.GHOST ? 0 : p.surface1();
			ring = style == Style.GHOST ? 0 : p.border();
			fg = p.textDisabled();
		} else {
			switch (style) {
				case PRIMARY -> {
					int base = Colors.lerp(p.accent(), p.accentHover(), hv);
					fill = Colors.lerp(base, p.accentPress(), pr);
					ring = this.isFocused() ? p.onAccent() : Colors.lerp(p.accent(), p.accentHover(), hv);
					fg = p.onAccent();
				}
				case DANGER -> {
					int restFill = p.surface1();
					int hovFill = Colors.over(Colors.withAlpha(p.danger(), 0.22f), p.surface2());
					fill = Colors.lerp(restFill, hovFill, Math.max(hv, pr));
					ring = this.isFocused() ? p.danger() : Colors.lerp(p.border(), p.danger(), Math.max(hv * 0.85f, pr));
					fg = Colors.lerp(0xFFFCA5A5, p.danger(), hv * 0.25f);
				}
				case GHOST -> {
					if (activeHighlight) {
						fill = Colors.over(p.accentSoft(), Colors.lerp(p.surface1(), p.surface2(), hv));
						ring = Colors.lerp(Colors.withAlpha(p.accent(), 0.75f), p.accent(), hv);
						fg = p.text();
					} else {
						fill = Colors.mulAlpha(Colors.lerp(p.surface2(), p.surface3(), pr), hv);
						ring = this.isFocused() ? p.accent() : Colors.mulAlpha(p.border(), hv);
						fg = Colors.lerp(p.textDim(), p.text(), hv);
					}
				}
				case SUBTLE -> {
					if (activeHighlight) {
						fill = Colors.over(p.accentSoft(), Colors.lerp(p.surface1(), p.surface2(), hv));
						ring = p.accent();
						fg = p.text();
					} else {
						int base = Colors.lerp(p.surface1(), p.surface2(), hv);
						fill = Colors.lerp(base, p.surface3(), pr);
						ring = this.isFocused() ? p.accent() : Colors.lerp(p.border(), p.borderStrong(), hv);
						fg = Colors.lerp(p.textDim(), p.text(), hv);
					}
				}
				default -> {
					if (activeHighlight) {
						fill = Colors.over(p.accentSoft(), Colors.lerp(p.surface2(), p.surface3(), hv));
						ring = p.accent();
						fg = p.text();
					} else {
						int base = Colors.lerp(p.surface2(), p.surface3(), hv);
						fill = Colors.lerp(base, p.surface1(), pr * 0.5f);
						ring = this.isFocused() ? p.accent() : Colors.lerp(p.border(), p.borderStrong(), hv);
						fg = p.text();
					}
				}
			}
		}

		if (pill && w >= h && h >= 12) {
			if ((fill >>> 24) != 0) {
				StudioDraw.drawBadgePill(context, x, y, w, h, fill);
			}
			if ((ring >>> 24) != 0 && (activeHighlight || this.isFocused())) {
				StudioDraw.drawControl(context, x, y, w, h, 0, Colors.mulAlpha(ring, 0.55f));
			}
		} else {
			StudioDraw.drawControl(context, x, y, w, h, fill, ring);
		}

		TextRenderer font = MinecraftClient.getInstance().textRenderer;
		String label = getMessage() == null ? "" : getMessage().getString();
		boolean hasIcon = iconId != null && !iconId.isEmpty();
		int iconSize = Math.min(10, Math.max(6, h - 8));
		int textY = y + (h - 7) / 2;

		if (hasIcon && label.isEmpty()) {
			int ix = x + (w - iconSize) / 2;
			int iy = y + (h - iconSize) / 2;
			StudioDraw.drawVectorIcon(context, iconId, ix, iy, iconSize, fg);
		} else if (hasIcon) {
			int padX = Theme.S2 + 2;
			int textAvail = Math.max(4, w - padX * 2 - iconSize - Theme.S2);
			String shown = TextFit.ellipsize(label, textAvail, font::getWidth);
			int totalW = iconSize + Theme.S2 + font.getWidth(shown);
			int sx = x + Math.max(padX, (w - totalW) / 2);
			int iy = y + (h - iconSize) / 2;
			StudioDraw.drawVectorIcon(context, iconId, sx, iy, iconSize, fg);
			StudioDraw.drawText(context, font, shown, sx + iconSize + Theme.S2, textY, fg);
		} else if (!label.isEmpty()) {
			int padX = Theme.S2 + 2;
			String shown = TextFit.ellipsize(label, Math.max(4, w - padX * 2), font::getWidth);
			int tx = x + Math.max(2, (w - font.getWidth(shown)) / 2);
			StudioDraw.drawText(context, font, shown, tx, textY, fg);
		}
	}

	@Override
	public void onClick(Click click, boolean doubled) {
		this.pressing = true;
		super.onClick(click, doubled);
	}

	@Override
	public void onRelease(Click click) {
		this.pressing = false;
		super.onRelease(click);
	}
}
