package net.minex.moment.client.replay;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minex.moment.client.MomentClient;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import net.minex.moment.client.ui.widget.StudioButton;
import net.minex.moment.client.ui.widget.StudioCheckbox;

/**
 * Clean centered modal card for recording, Instant Clip buffer length, and HUD placement.
 */
public final class MomentSettingsScreen extends Screen {
	private static final int[] SHADOW_DURATIONS = {15, 30, 60, 120, 300};

	private final Screen parent;
	private boolean autoRecord;
	private boolean shadowMode;
	private int shadowDurationSec;
	private MomentClient.HudPosition hudPosition;

	private StudioButton lengthBtn;
	private StudioButton hudPosBtn;

	private int modalX, modalY, modalW, modalH;
	private int shortcutsY, shortcutsH;

	public MomentSettingsScreen(Screen parent) {
		super(Text.translatableWithFallback("moment.settings.title", "Moment Settings"));
		this.parent = parent;
		MomentClient.MomentSettings current = MomentClient.settings();
		this.autoRecord = current.autoRecord();
		this.shadowMode = current.shadowMode();
		this.shadowDurationSec = current.shadowDurationSec();
		this.hudPosition = current.hudPosition();
	}

	@Override
	protected void init() {
		int center = this.width / 2;
		modalW = Math.min(380, this.width - Theme.S5 * 2);
		boolean compact = this.height < 295;
		shortcutsH = compact ? 0 : 108;
		modalH = 44 + 16 + Theme.CONTROL_H * 4 + Theme.S2 * 3
				+ (compact ? 0 : Theme.S3 + shortcutsH)
				+ Theme.S4 + Theme.CONTROL_H + Theme.S4;
		modalX = center - modalW / 2;
		modalY = Math.max(Theme.S2, (this.height - modalH) / 2);

		int pad = Theme.S5;
		int x = modalX + pad;
		int w = modalW - pad * 2;
		int y = modalY + 60;

		addDrawableChild(new StudioCheckbox(x, y, w, Theme.CONTROL_H,
				Text.literal("Auto-record when joining a world"), autoRecord, on -> {
					autoRecord = on;
					save();
				}));
		y += Theme.CONTROL_H + Theme.S2;

		addDrawableChild(new StudioCheckbox(x, y, w, Theme.CONTROL_H,
				Text.literal("Instant Clip / Shadow buffer"), shadowMode, on -> {
					shadowMode = on;
					save();
				}));
		y += Theme.CONTROL_H + Theme.S2;

		lengthBtn = addDrawableChild(new StudioButton(x, y, w, Theme.CONTROL_H, shadowLengthLabel(),
				StudioButton.Style.DEFAULT, () -> {
					shadowDurationSec = nextDuration(shadowDurationSec);
					lengthBtn.setMessage(shadowLengthLabel());
					save();
				}));
		y += Theme.CONTROL_H + Theme.S2;

		hudPosBtn = addDrawableChild(new StudioButton(x, y, w, Theme.CONTROL_H, hudPosLabel(),
				StudioButton.Style.DEFAULT, () -> {
					hudPosition = hudPosition.next();
					hudPosBtn.setMessage(hudPosLabel());
					save();
				}));
		y += Theme.CONTROL_H + Theme.S3;

		shortcutsY = y;

		int doneW = 120;
		addDrawableChild(new StudioButton(center - doneW / 2, modalY + modalH - Theme.S4 - Theme.CONTROL_H,
				doneW, Theme.CONTROL_H,
				Text.translatableWithFallback("moment.settings.done", "Done"),
				StudioButton.Style.PRIMARY, this::close));
	}

	private void save() {
		MomentClient.updateSettings(new MomentClient.MomentSettings(
				autoRecord, shadowMode, shadowDurationSec, hudPosition));
	}

	@Override
	public void close() {
		save();
		this.client.setScreen(parent);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		int pad = Theme.S5;
		int contentX = modalX + pad;
		int contentW = modalW - pad * 2;

		StudioDraw.drawCardWithShadow(context, modalX, modalY, modalW, modalH, p.surface0(), p.borderStrong());
		StudioDraw.drawText(context, this.textRenderer, this.title.getString(), contentX, modalY + Theme.S4, p.text());
		StudioDraw.drawText(context, this.textRenderer,
				TextFit.ellipsize("Recording, Instant Clip buffer, and HUD placement", contentW, this.textRenderer::getWidth),
				contentX, modalY + Theme.S4 + 12, p.textDim());

		StudioDraw.drawSectionHeader(context, this.textRenderer, "Capture", contentX, modalY + 44, contentW);

		if (shortcutsH > 0) {
			StudioDraw.drawCard(context, contentX, shortcutsY, contentW, shortcutsH, p.surface1(), p.border());
			StudioDraw.drawSectionHeader(context, this.textRenderer, "Quick Controls",
					contentX + Theme.S3, shortcutsY + Theme.S3, contentW - Theme.S3 * 2);
			String recKey = MomentClient.recordKeyLabel();
			String[] lines = {
					recKey + "   Start / Stop Recording (or Shift+R)",
					"F9   Save Instant Clip (last " + shadowDurationSec + "s)",
					"F8   Drop Highlight Bookmark",
					"F10  Open Moment Library",
					"Studio:  V Toggle POV  |  K Keyframe  |  Ctrl+B Split"
			};
			int ly = shortcutsY + 26;
			int avail = contentW - Theme.S3 * 2;
			for (String line : lines) {
				if (ly + 11 < shortcutsY + shortcutsH) {
					StudioDraw.drawText(context, this.textRenderer,
							TextFit.ellipsize(line, avail, this.textRenderer::getWidth),
							contentX + Theme.S3, ly, p.textDim());
					ly += 15;
				}
			}
		}

		super.render(context, mouseX, mouseY, deltaTicks);
	}

	private Text shadowLengthLabel() {
		return Text.literal("Instant Clip Length: " + shadowDurationSec + "s");
	}

	private Text hudPosLabel() {
		return Text.literal("Recording HUD Pill: " + hudPosition.label());
	}

	private static int nextDuration(int current) {
		for (int val : SHADOW_DURATIONS) {
			if (current < val) {
				return val;
			}
		}
		return SHADOW_DURATIONS[0];
	}
}
