package net.minex.moment.client.ui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Anim;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Easing;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.Function;

/**
 * Neutral dark slider with 1px-bordered subtle control fill, shadowless label & right-aligned
 * tabular value, rounded 4px track with cobalt accent bar, rounded handle, Shift/Ctrl
 * precision, wheel & double-click reset.
 */
public class StudioSlider extends ClickableWidget {
	private final String label;
	private final double min;
	private final double max;
	private final Function<Double, String> formatter;
	private final DoubleConsumer onChange;

	private double value;
	private Double defaultValue;
	private double step;
	private boolean dragging;
	private long lastClickMs;
	private String tooltipText;

	private final Anim hoverAnim = new Anim(0f, Theme.HOVER_MS, Easing::outCubic);

	public StudioSlider(
			int x, int y, int w, int h,
			String label, double min, double max, double value,
			Function<Double, String> formatter, DoubleConsumer onChange) {
		super(x, y, w, h, Text.literal(label == null ? "" : label));
		this.label = label == null ? "" : label;
		this.min = min;
		this.max = Math.max(min + 1e-6, max);
		this.value = clamp(value);
		this.formatter = formatter;
		this.onChange = onChange;
	}

	public StudioSlider withDefaultValue(double def) {
		this.defaultValue = clamp(def);
		return this;
	}

	public StudioSlider withStep(double step) {
		this.step = Math.max(0.0, step);
		return this;
	}

	public StudioSlider withTooltipText(String tip) {
		this.tooltipText = tip;
		return this;
	}

	public String tooltipText() {
		return tooltipText;
	}

	public double value() {
		return value;
	}

	public void setValue(double v) {
		double clamped = snapAndClamp(v);
		if (Math.abs(clamped - this.value) > 1e-7) {
			this.value = clamped;
			if (onChange != null) onChange.accept(this.value);
		}
	}

	public void setValueSilent(double v) {
		this.value = clamp(v);
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		long now = System.nanoTime();
		hoverAnim.setTarget(this.active && (this.hovered || this.dragging) ? 1f : 0f, now);
		float hv = hoverAnim.get(now);

		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();

		int boxFill = this.active ? Colors.lerp(p.surface1(), p.surface2(), hv * 0.55f) : p.surface1();
		int boxRing = (this.isFocused() && this.active)
				? p.accent()
				: (this.active ? Colors.lerp(p.border(), p.borderStrong(), hv) : p.border());
		StudioDraw.drawControl(context, x, y, w, h, boxFill, boxRing);

		TextRenderer font = MinecraftClient.getInstance().textRenderer;
		String valStr = formatter != null ? formatter.apply(value) : String.format(Locale.ROOT, "%.2f", value);
		int valW = font.getWidth(valStr);
		int padX = Theme.S2;
		int valX = x + w - padX - valW;
		int labelAvail = Math.max(8, valX - (x + padX) - Theme.S2);
		String shownLabel = TextFit.ellipsize(label, labelAvail, font::getWidth);

		int textY = y + (h <= 20 ? 2 : 3);
		int labelCol = !this.active ? p.textDisabled() : Colors.lerp(p.textDim(), p.text(), hv);
		int valCol = !this.active ? p.textDisabled() : p.text();
		StudioDraw.drawText(context, font, shownLabel, x + padX, textY, labelCol);
		StudioDraw.drawText(context, font, valStr, valX, textY, valCol);

		// Rounded 4px slider track
		int trackX = x + padX;
		int trackW = Math.max(12, w - padX * 2);
		int trackH = Theme.SLIDER_TRACK_H;
		int trackY = y + h - (h <= 20 ? 6 : 7);
		double ratio = Math.max(0.0, Math.min(1.0, (value - min) / (max - min)));
		int fillW = (int) Math.round(ratio * trackW);

		StudioDraw.drawRoundedRect(context, trackX, trackY, trackW, trackH, 2, p.surface3());
		if (fillW > 0) {
			int fillCol = !this.active ? p.textDisabled() : Colors.lerp(p.accent(), p.accentHover(), hv);
			if (fillW >= 4) {
				StudioDraw.drawRoundedRect(context, trackX, trackY, fillW, trackH, 2, fillCol);
			} else {
				context.fill(trackX + 1, trackY + 1, trackX + Math.max(2, fillW), trackY + trackH - 1, fillCol);
			}
		}

		// Crisp rounded handle
		int knobW = 8;
		int knobH = h <= 20 ? 8 : 10;
		int knobX = Math.max(trackX, Math.min(trackX + trackW - knobW, trackX + fillW - knobW / 2));
		int knobY = trackY + trackH / 2 - knobH / 2;
		int knobFill = !this.active ? p.textDisabled() : Colors.lerp(p.text(), p.onAccent(), hv);
		int knobRing = !this.active ? p.border() : Colors.lerp(p.borderStrong(), p.accent(), hv);
		StudioDraw.drawControl(context, knobX, knobY, knobW, knobH, knobFill, knobRing);
	}

	@Override
	public void onClick(Click click, boolean doubled) {
		if (!this.active || click == null) return;
		long now = System.currentTimeMillis();
		if ((doubled || now - lastClickMs < 300L) && defaultValue != null) {
			lastClickMs = 0L;
			dragging = false;
			setValue(defaultValue);
			return;
		}
		lastClickMs = now;
		dragging = true;
		updateFromMouse(click.x());
	}

	@Override
	protected void onDrag(Click click, double offsetX, double offsetY) {
		if (!this.active || !dragging || click == null) return;
		updateFromMouse(click.x());
	}

	@Override
	public void onRelease(Click click) {
		dragging = false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!this.active || !this.visible || !isMouseOver(mouseX, mouseY) || verticalAmount == 0.0) {
			return false;
		}
		setValue(this.value + verticalAmount * precisionDelta());
		return true;
	}

	@Override
	public boolean keyPressed(KeyInput input) {
		if (!this.active || !this.visible) return false;
		int k = input.key();
		if (k == GLFW.GLFW_KEY_LEFT) {
			setValue(this.value - precisionDelta());
			return true;
		}
		if (k == GLFW.GLFW_KEY_RIGHT) {
			setValue(this.value + precisionDelta());
			return true;
		}
		return false;
	}

	private double precisionDelta() {
		double base = step > 0.0 ? step : (max - min) / 40.0;
		var win = MinecraftClient.getInstance().getWindow();
		boolean shift = InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_LEFT_SHIFT)
				|| InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_RIGHT_SHIFT);
		boolean ctrl = InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_LEFT_CONTROL)
				|| InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_RIGHT_CONTROL);
		if (shift) return base * 0.2;
		if (ctrl) return base * 2.5;
		return base;
	}

	private void updateFromMouse(double mouseX) {
		int trackX = getX() + Theme.S2;
		int trackW = Math.max(12, getWidth() - Theme.S3);
		double ratio = Math.max(0.0, Math.min(1.0, (mouseX - trackX) / (double) trackW));
		double raw = min + ratio * (max - min);
		setValue(raw);
	}

	private double snapAndClamp(double v) {
		if (step > 0.0) {
			v = min + Math.round((v - min) / step) * step;
		}
		return clamp(v);
	}

	private double clamp(double v) {
		return Math.max(min, Math.min(max, v));
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		appendDefaultNarrations(builder);
	}
}
