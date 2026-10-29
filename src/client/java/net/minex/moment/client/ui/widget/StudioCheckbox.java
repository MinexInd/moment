package net.minex.moment.client.ui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Anim;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Easing;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;

/**
 * Clean flat Inspector checkbox with 12x12 rounded checkbox,
 * white check mark on cobalt-blue accent, rounded row hover highlight,
 * smooth 150ms toggle transition, and shadowless Minecraft typography.
 */
public class StudioCheckbox extends ClickableWidget {
	private static final int BOX_SIZE = 12;

	private boolean checked;
	private final Consumer<Boolean> onToggle;
	private final Anim hoverAnim = new Anim(0f, Theme.HOVER_MS, Easing::outCubic);
	private final Anim checkAnim;
	private String tooltipText;

	public StudioCheckbox(int x, int y, int w, int h, Text label, boolean checked, Consumer<Boolean> onToggle) {
		super(x, y, w, h, label == null ? Text.empty() : label);
		this.checked = checked;
		this.onToggle = onToggle;
		this.checkAnim = new Anim(checked ? 1f : 0f, Theme.TOGGLE_MS, Easing::outCubic);
	}

	public boolean checked() {
		return checked;
	}

	public void setChecked(boolean checked) {
		this.checked = checked;
		this.checkAnim.setTarget(checked ? 1f : 0f);
	}

	public StudioCheckbox withTooltipText(String tip) {
		this.tooltipText = tip;
		return this;
	}

	public String tooltipText() {
		return tooltipText;
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		long now = System.nanoTime();
		hoverAnim.setTarget(this.active && this.hovered ? 1f : 0f, now);
		checkAnim.setTarget(this.checked ? 1f : 0f, now);
		float hv = hoverAnim.get(now);
		float ck = checkAnim.get(now);

		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();

		if (hv > 0.01f) {
			StudioDraw.drawControl(context, x, y, w, h, Colors.mulAlpha(p.surface2(), hv * 0.85f), 0);
		}
		if (this.isFocused() && this.active) {
			StudioDraw.drawControl(context, x, y, w, h, 0, p.accent());
		}

		int boxX = x + Theme.S2;
		int boxY = y + (h - BOX_SIZE) / 2;
		int boxFill = this.active
				? Colors.lerp(p.surface2(), p.accent(), ck)
				: p.surface1();
		int boxBorder = this.active
				? Colors.lerp(p.borderStrong(), p.accent(), ck)
				: p.border();
		StudioDraw.drawControl(context, boxX, boxY, BOX_SIZE, BOX_SIZE, boxFill, boxBorder);

		if (ck > 0.25f) {
			int fg = Colors.mulAlpha(this.active ? 0xFFFFFFFF : p.textDisabled(), ck);
			StudioDraw.drawVectorIcon(context, "check", boxX + 2, boxY + 2, BOX_SIZE - 4, fg);
		}

		TextRenderer font = MinecraftClient.getInstance().textRenderer;
		int textX = boxX + BOX_SIZE + Theme.S2 + 2;
		int textAvail = Math.max(4, x + w - textX - Theme.S2);
		String shown = TextFit.ellipsize(getMessage().getString(), textAvail, font::getWidth);
		int fg = !this.active ? p.textDisabled() : Colors.lerp(p.textDim(), p.text(), Math.max(hv, ck * 0.85f));
		int textY = y + (h - 7) / 2;
		StudioDraw.drawText(context, font, shown, textX, textY, fg);
	}

	@Override
	public void onClick(Click click, boolean doubled) {
		if (!this.active) return;
		this.checked = !this.checked;
		this.checkAnim.setTarget(this.checked ? 1f : 0f);
		if (onToggle != null) {
			onToggle.accept(this.checked);
		}
	}

	@Override
	public boolean keyPressed(KeyInput input) {
		if (!this.active || !this.visible) return false;
		int k = input.key();
		if (k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER || k == GLFW.GLFW_KEY_SPACE) {
			playClickSound(MinecraftClient.getInstance().getSoundManager());
			onClick(null, false);
			return true;
		}
		return false;
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		appendDefaultNarrations(builder);
	}
}
