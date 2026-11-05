package net.minex.moment.client.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.AlwaysSelectedEntryListWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.particle.ParticlesMode;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.resource.ResourcePackSource;
import net.minecraft.text.Text;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Layout;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.Smooth;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import net.minex.moment.client.ui.widget.StudioButton;
import net.minex.moment.client.ui.widget.StudioCheckbox;
import net.minex.moment.client.ui.widget.StudioSlider;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Split-pane render & shader settings screen using nine-slice cards,
 * shadowless typography, scrollable controls on small viewports, and clean PackList rows.
 */
public final class RenderSettingsScreen extends Screen {
	private static final String[] WEATHER_OPTIONS = {"RECORDED", "CLEAR", "RAIN", "THUNDER"};

	private record RightEntry(ClickableWidget widget, int baseY, int height) {}

	private final Screen parent;
	private final Path file;
	private final String replayId;
	private final String fileName;
	private final long keyframeAtMs;
	private final boolean keyframeMode;
	private final RenderProfile profile;
	private final List<String> shaderNames;
	private final List<RightEntry> rightEntries = new ArrayList<>();
	private final Smooth rightScroll = new Smooth(0f, 18f);

	private int shaderIndex;
	private StudioButton shaderButton;

	private int containerX, containerY, containerW, containerH;
	private int leftCardX, rightCardX, colW, panesTop, panesH;
	private int rightBodyTop, rightBodyBottom, rightContentH;

	public RenderSettingsScreen(Screen parent, ReplayEntry entry) {
		this(parent, entry.file(), entry.id(), -1);
	}

	public RenderSettingsScreen(Screen parent, Path file, String replayId, long keyframeAtMs) {
		super(Text.translatable("moment.render.title"));
		this.parent = parent;
		this.file = file;
		this.replayId = replayId;
		this.fileName = file == null ? "" : file.getFileName().toString();
		this.keyframeAtMs = keyframeAtMs;
		this.keyframeMode = keyframeAtMs >= 0;
		RenderProfile loaded = RenderProfiles.load(replayId);
		this.profile = keyframeMode ? loaded.resolveAt(keyframeAtMs) : loaded;
		this.shaderNames = new ArrayList<>();
		this.shaderNames.add("");
		this.shaderNames.addAll(ShaderPacks.list());
		String current = profile.shaderPack != null ? profile.shaderPack : ShaderPacks.current();
		this.shaderIndex = Math.max(0, shaderNames.indexOf(current));
	}

	@Override
	protected void init() {
		rightEntries.clear();

		containerW = Math.min(540, this.width - Theme.S5 * 2);
		containerX = (this.width - containerW) / 2;
		containerY = Theme.S4;
		containerH = Math.max(190, this.height - containerY * 2);

		int pad = Theme.S4;
		int innerW = containerW - pad * 2;
		int colGap = Theme.S3;
		colW = (innerW - colGap) / 2;
		leftCardX = containerX + pad;
		rightCardX = leftCardX + colW + colGap;

		panesTop = containerY + 40;
		panesH = Math.max(80, containerY + containerH - pad - Theme.CONTROL_H - Theme.S3 - panesTop);

		// Left column: Resource Packs list inside card
		int listTop = panesTop + 26;
		int listH = Math.max(40, panesH - 32);
		PackList packs = new PackList(this.client, colW - Theme.S3 * 2, listH, listTop, 22);
		packs.setX(leftCardX + Theme.S3);
		packs.setY(listTop);
		addDrawableChild(packs);

		// Right column: Visuals & Quality scrollable body inside card
		rightBodyTop = panesTop + 24;
		rightBodyBottom = panesTop + panesH - Theme.S2;
		int rx = rightCardX + Theme.S3;
		int rw = colW - Theme.S3 * 2 - Theme.S1;
		int rowH = 18;
		int sliderH = 20;
		int gap = 2;
		int y = rightBodyTop;

		shaderButton = addRightEntry(new StudioButton(rx, y, rw, rowH, shaderLabel(),
				StudioButton.Style.DEFAULT, this::cycleShader), y, rowH);
		shaderButton.active = ShaderPacks.available();
		y += rowH + gap;

		int initFov = profile.fov == null ? client.options.getFov().getValue() : profile.fov;
		addRightEntry(new StudioSlider(rx, y, rw, sliderH,
				Text.translatable("moment.render.fov").getString(), 30, 120, initFov,
				v -> String.valueOf((int) Math.round(v)),
				v -> {
					profile.fov = (int) Math.round(v);
					livePreview();
				}).withDefaultValue(70).withStep(1), y, sliderH);
		y += sliderH + gap;

		int initRd = profile.renderDistance == null ? client.options.getViewDistance().getValue() : profile.renderDistance;
		addRightEntry(new StudioSlider(rx, y, rw, sliderH,
				Text.translatable("moment.render.render_distance").getString(), 2, 32, initRd,
				v -> String.valueOf((int) Math.round(v)),
				v -> {
					profile.renderDistance = (int) Math.round(v);
					livePreview();
				}).withDefaultValue(12).withStep(1), y, sliderH);
		y += sliderH + gap;

		double initGamma = (profile.gamma == null ? client.options.getGamma().getValue() : profile.gamma) * 100.0;
		addRightEntry(new StudioSlider(rx, y, rw, sliderH,
				Text.translatable("moment.render.brightness").getString(), 0, 100, initGamma,
				v -> Math.round(v) + "%",
				v -> {
					profile.gamma = v / 100.0;
					livePreview();
				}).withDefaultValue(50).withStep(5), y, sliderH);
		y += sliderH + gap;

		long initTime = profile.timeOfDay == null ? -1L : (profile.timeOfDay % 24000L);
		addRightEntry(new StudioSlider(rx, y, rw, sliderH,
				Text.translatableWithFallback("moment.render.time_of_day", "Time").getString(),
				-1.0, 24000.0, initTime < 0 ? -1.0 : initTime,
				v -> v < 0.0 ? "recorded" : String.valueOf(Math.round(v)),
				v -> {
					long t = Math.round(v);
					profile.timeOfDay = t < 0 ? null : t;
					livePreview();
				}).withDefaultValue(-1.0).withStep(250.0), y, sliderH);
		y += sliderH + gap;

		StudioButton[] weatherBtn = new StudioButton[1];
		weatherBtn[0] = addRightEntry(new StudioButton(rx, y, rw, rowH,
				weatherLabel(profile.weather), StudioButton.Style.SUBTLE, () -> {
					profile.weather = nextWeather(profile.weather);
					weatherBtn[0].setMessage(weatherLabel(profile.weather));
					livePreview();
				}), y, rowH);
		y += rowH + gap;

		String initGfx = profile.graphics == null ? client.options.getPreset().getValue().name() : profile.graphics;
		StudioButton[] gfxBtn = new StudioButton[1];
		gfxBtn[0] = addRightEntry(new StudioButton(rx, y, rw, rowH,
				cycleLabel("moment.render.graphics", initGfx), StudioButton.Style.SUBTLE, () -> {
					profile.graphics = next(GraphicsMode.class, profile.graphics, client.options.getPreset().getValue().name());
					gfxBtn[0].setMessage(cycleLabel("moment.render.graphics", profile.graphics));
				}), y, rowH);
		y += rowH + gap;

		String initPart = profile.particles == null ? client.options.getParticles().getValue().name() : profile.particles;
		StudioButton[] partBtn = new StudioButton[1];
		partBtn[0] = addRightEntry(new StudioButton(rx, y, rw, rowH,
				cycleLabel("moment.render.particles", initPart), StudioButton.Style.SUBTLE, () -> {
					profile.particles = next(ParticlesMode.class, profile.particles, client.options.getParticles().getValue().name());
					partBtn[0].setMessage(cycleLabel("moment.render.particles", profile.particles));
				}), y, rowH);
		y += rowH + gap;

		String initClouds = profile.clouds == null ? client.options.getCloudRenderMode().getValue().name() : profile.clouds;
		StudioButton[] cloudBtn = new StudioButton[1];
		cloudBtn[0] = addRightEntry(new StudioButton(rx, y, rw, rowH,
				cycleLabel("moment.render.clouds", initClouds), StudioButton.Style.SUBTLE, () -> {
					profile.clouds = next(CloudRenderMode.class, profile.clouds, client.options.getCloudRenderMode().getValue().name());
					cloudBtn[0].setMessage(cycleLabel("moment.render.clouds", profile.clouds));
				}), y, rowH);
		y += rowH + gap;

		addRightEntry(new StudioCheckbox(rx, y, rw, rowH, Text.translatable("moment.render.smooth_lighting"),
				profile.smoothLighting == null ? client.options.getAo().getValue() : profile.smoothLighting,
				v -> profile.smoothLighting = v), y, rowH);
		y += rowH + gap;

		addRightEntry(new StudioCheckbox(rx, y, rw, rowH, Text.translatable("moment.render.bobbing"),
				profile.bobbing == null ? client.options.getBobView().getValue() : profile.bobbing,
				v -> profile.bobbing = v), y, rowH);
		y += rowH;

		rightContentH = Math.max(0, y - rightBodyTop);
		applyRightScroll();

		// Footer buttons
		int bottomY = containerY + containerH - pad - Theme.CONTROL_H;
		if (keyframeMode) {
			int bw = Math.min(140, (innerW - Theme.S3) / 2);
			int startX = this.width / 2 - bw - Theme.S2;
			addDrawableChild(new StudioButton(startX, bottomY, bw, Theme.CONTROL_H,
					Text.translatable("moment.render.save_keyframe"), StudioButton.Style.PRIMARY, () -> {
						save();
						client.setScreen(parent);
					}));
			addDrawableChild(new StudioButton(startX + bw + Theme.S3, bottomY, bw, Theme.CONTROL_H,
					Text.translatable("moment.render.back"), StudioButton.Style.DEFAULT, () -> client.setScreen(parent)));
			return;
		}
		int[] bw = Layout.split(innerW, Theme.S2, 1.2f, 0.9f, 0.9f, 0.8f);
		int bx = containerX + pad;
		addDrawableChild(new StudioButton(bx, bottomY, bw[0], Theme.CONTROL_H,
				Text.translatable("moment.render.play"), StudioButton.Style.PRIMARY, () -> {
					save();
					client.setScreen(null);
					ReplayManager.play(client, file);
				}));
		bx += bw[0] + Theme.S2;
		addDrawableChild(new StudioButton(bx, bottomY, bw[1], Theme.CONTROL_H,
				Text.translatable("moment.render.save"), StudioButton.Style.DEFAULT, () -> {
					save();
					client.setScreen(parent);
				}));
		bx += bw[1] + Theme.S2;
		addDrawableChild(new StudioButton(bx, bottomY, bw[2], Theme.CONTROL_H,
				Text.translatable("moment.render.reset"), StudioButton.Style.DANGER, () -> {
					reset();
					client.setScreen(new RenderSettingsScreen(parent, file, replayId, keyframeAtMs));
				}));
		bx += bw[2] + Theme.S2;
		addDrawableChild(new StudioButton(bx, bottomY, bw[3], Theme.CONTROL_H,
				Text.translatable("moment.render.back"), StudioButton.Style.GHOST, () -> client.setScreen(parent)));
	}

	private <T extends ClickableWidget> T addRightEntry(T w, int baseY, int height) {
		rightEntries.add(new RightEntry(w, baseY, height));
		return addDrawableChild(w);
	}

	private void applyRightScroll() {
		int avail = Math.max(1, rightBodyBottom - rightBodyTop);
		int maxScroll = Math.max(0, rightContentH - avail + Theme.S2);
		rightScroll.setTarget(Math.max(0f, Math.min(maxScroll, rightScroll.target())));
		int offset = Math.round(Math.max(0f, Math.min(maxScroll, rightScroll.get())));
		for (RightEntry e : rightEntries) {
			e.widget().setY(e.baseY() - offset);
			boolean inBody = e.widget().getY() + e.height() > rightBodyTop && e.widget().getY() < rightBodyBottom;
			e.widget().visible = inBody;
			e.widget().active = inBody && (e.widget() != shaderButton || ShaderPacks.available());
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseX >= rightCardX && mouseX <= rightCardX + colW
				&& mouseY >= rightBodyTop && mouseY <= rightBodyBottom) {
			int avail = Math.max(1, rightBodyBottom - rightBodyTop);
			int maxScroll = Math.max(0, rightContentH - avail + Theme.S2);
			if (maxScroll > 0) {
				rightScroll.setTarget(Math.max(0f, Math.min(maxScroll,
						rightScroll.target() - (float) (verticalAmount * 22.0))));
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	private void livePreview() {
		if (ReplayManager.isActive()) {
			RenderProfiles.applyState(client, profile);
		}
	}

	private void cycleShader() {
		if (shaderNames.isEmpty()) return;
		shaderIndex = (shaderIndex + 1) % shaderNames.size();
		profile.shaderPack = shaderNames.get(shaderIndex);
		shaderButton.setMessage(shaderLabel());
	}

	private Text shaderLabel() {
		if (!ShaderPacks.available()) {
			return Text.translatable("moment.render.shaders_missing");
		}
		if (shaderNames.size() <= 1) {
			return Text.translatable("moment.render.shaders_none");
		}
		String name = shaderNames.get(Math.min(shaderIndex, shaderNames.size() - 1));
		return Text.translatable("moment.render.shaders").append(": ")
				.append(name.isEmpty() ? Text.translatable("moment.render.off") : Text.literal(name));
	}

	private static Text weatherLabel(String weather) {
		String val = weather == null || weather.isBlank() ? "recorded" : weather.toLowerCase(Locale.ROOT);
		return Text.translatableWithFallback("moment.render.weather", "Weather").copy().append(": ").append(val);
	}

	private static String nextWeather(String current) {
		String cur = current == null || current.isBlank() ? WEATHER_OPTIONS[0] : current;
		for (int i = 0; i < WEATHER_OPTIONS.length; i++) {
			if (WEATHER_OPTIONS[i].equalsIgnoreCase(cur)) {
				String next = WEATHER_OPTIONS[(i + 1) % WEATHER_OPTIONS.length];
				return "RECORDED".equals(next) ? null : next;
			}
		}
		return "CLEAR";
	}

	private void save() {
		if (keyframeMode) {
			RenderProfiles.saveKeyframe(replayId, keyframeAtMs, profile);
			ReplayManager.refreshKeyframes(client);
			return;
		}
		RenderProfiles.save(replayId, profile);
		if (ReplayManager.isActive()) {
			ReplayManager.refreshKeyframes(client);
		}
	}

	private void reset() {
		profile.resourcePacks = null;
		profile.shaderPack = null;
		profile.fov = null;
		profile.renderDistance = null;
		profile.simulationDistance = null;
		profile.gamma = null;
		profile.smoothLighting = null;
		profile.bobbing = null;
		profile.entityShadows = null;
		profile.graphics = null;
		profile.particles = null;
		profile.clouds = null;
		profile.timeOfDay = null;
		profile.weather = null;
		profile.hideHudInFreecam = null;
		RenderProfiles.save(replayId, profile);
		livePreview();
	}

	private static String clock(long millis) {
		long totalSeconds = Math.max(0, millis) / 1000L;
		long minutes = totalSeconds / 60L;
		long seconds = totalSeconds % 60L;
		return String.format("%02d:%02d", minutes, seconds);
	}

	private static Text cycleLabel(String key, String value) {
		return Text.translatable(key).append(": ").append(value.toLowerCase(Locale.ROOT));
	}

	private static <T extends Enum<T>> String next(Class<T> type, String current, String fallback) {
		T[] values = type.getEnumConstants();
		String name = current == null ? fallback : current;
		for (int i = 0; i < values.length; i++) {
			if (values[i].name().equals(name)) {
				return values[(i + 1) % values.length].name();
			}
		}
		return values[0].name();
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		applyRightScroll();

		StudioDraw.drawCardWithShadow(context, containerX, containerY, containerW, containerH,
				p.surface0(), p.borderStrong());

		int pad = Theme.S4;
		Text heading = keyframeMode
				? Text.translatable("moment.render.keyframe_title", clock(keyframeAtMs))
				: this.title;
		StudioDraw.drawText(context, this.textRenderer, heading, containerX + pad, containerY + pad, p.text());
		StudioDraw.drawText(context, this.textRenderer,
				TextFit.ellipsize(fileName, containerW - pad * 2, this.textRenderer::getWidth),
				containerX + pad, containerY + pad + 12, p.textDim());

		StudioDraw.drawCard(context, leftCardX, panesTop, colW, panesH, p.surface1(), p.border());
		StudioDraw.drawSectionHeader(context, this.textRenderer, "Resource Packs",
				leftCardX + Theme.S3, panesTop + Theme.S3, colW - Theme.S3 * 2);

		StudioDraw.drawCard(context, rightCardX, panesTop, colW, panesH, p.surface1(), p.border());
		StudioDraw.drawSectionHeader(context, this.textRenderer, "Visuals & Quality",
				rightCardX + Theme.S3, panesTop + Theme.S3, colW - Theme.S3 * 2);

		// Render widgets outside rightEntries first, then clipped rightEntries
		for (var child : this.children()) {
			if (child instanceof net.minecraft.client.gui.Drawable d && !isRightWidget(child)) {
				d.render(context, mouseX, mouseY, deltaTicks);
			}
		}

		context.enableScissor(rightCardX + 1, rightBodyTop, rightCardX + colW - 1, rightBodyBottom);
		for (RightEntry e : rightEntries) {
			if (e.widget().visible) {
				e.widget().render(context, mouseX, mouseY, deltaTicks);
			}
		}
		context.disableScissor();

		int avail = Math.max(1, rightBodyBottom - rightBodyTop);
		if (rightContentH > avail) {
			int offset = Math.round(rightScroll.get());
			int maxScroll = Math.max(1, rightContentH - avail + Theme.S2);
			int thumbH = Math.max(16, Math.round(avail * (avail / (float) rightContentH)));
			int thumbY = rightBodyTop + Math.round((avail - thumbH) * (offset / (float) maxScroll));
			StudioDraw.drawRoundedRect(context, rightCardX + colW - Theme.SCROLLBAR_W - 3, thumbY,
					Theme.SCROLLBAR_W, thumbH, 1, p.borderStrong());
		}
	}

	private boolean isRightWidget(Object child) {
		for (RightEntry e : rightEntries) {
			if (e.widget() == child) return true;
		}
		return false;
	}

	private final class PackList extends AlwaysSelectedEntryListWidget<PackList.PackRow> {
		PackList(MinecraftClient client, int width, int height, int y, int itemHeight) {
			super(client, width, height, y, itemHeight);
			List<ResourcePackProfile> profiles = client.getResourcePackManager().getProfiles().stream()
					.filter(pack -> !pack.isPinned())
					.filter(pack -> pack.getSource() == ResourcePackSource.NONE)
					.sorted(Comparator.comparing(pack -> pack.getDisplayName().getString(), String.CASE_INSENSITIVE_ORDER))
					.toList();
			for (ResourcePackProfile pack : profiles) {
				addEntry(new PackRow(pack));
			}
		}

		@Override
		protected void drawMenuListBackground(DrawContext context) {
		}

		@Override
		protected void drawHeaderAndFooterSeparators(DrawContext context) {
		}

		@Override
		protected void drawSelectionHighlight(DrawContext context, PackRow entry, int color) {
		}

		@Override
		protected int getScrollbarX() {
			return this.getRight() - 4;
		}

		@Override
		public int getRowWidth() {
			return this.getWidth() - 10;
		}

		private final class PackRow extends AlwaysSelectedEntryListWidget.Entry<PackRow> {
			private final ResourcePackProfile pack;

			PackRow(ResourcePackProfile pack) {
				this.pack = pack;
			}

			private boolean enabled() {
				List<String> packs = profile.resourcePacks;
				if (packs == null) {
					return client.options.resourcePacks.contains(pack.getId());
				}
				return packs.contains(pack.getId());
			}

			private void toggle() {
				if (profile.resourcePacks == null) {
					profile.resourcePacks = new ArrayList<>(client.options.resourcePacks);
				}
				if (!profile.resourcePacks.remove(pack.getId())) {
					profile.resourcePacks.add(pack.getId());
				}
			}

			@Override
			public void render(DrawContext context, int mouseX, int mouseY, boolean hovered, float deltaTicks) {
				Palette p = Theme.p();
				boolean selected = PackList.this.getSelectedOrNull() == this;
				boolean on = enabled();
				int left = getContentX();
				int top = getContentY() + 1;
				int w = getContentRightEnd() - left;
				int h = getContentBottomEnd() - getContentY() - 2;

				int bg = selected ? Colors.over(p.accentSoft(), p.surface2()) : (hovered ? p.surface2() : p.surface0());
				int border = selected ? p.accent() : p.border();
				StudioDraw.drawControl(context, left, top, w, h, bg, border);

				int boxX = left + Theme.S2 + 2;
				int boxY = top + (h - 12) / 2;
				StudioDraw.drawControl(context, boxX, boxY, 12, 12,
						on ? p.accent() : p.surface2(), on ? p.accent() : p.borderStrong());
				if (on) {
					StudioDraw.drawVectorIcon(context, "check", boxX + 2, boxY + 2, 8, p.onAccent());
				}

				String name = TextFit.ellipsize(pack.getDisplayName().getString(),
						Math.max(20, w - 26), RenderSettingsScreen.this.textRenderer::getWidth);
				StudioDraw.drawText(context, RenderSettingsScreen.this.textRenderer, name,
						boxX + 16, top + (h - 7) / 2, on ? p.text() : p.textDim());
			}

			@Override
			public Text getNarration() {
				return pack.getDisplayName();
			}

			@Override
			public boolean mouseClicked(Click click, boolean doubled) {
				PackList.this.setSelected(this);
				toggle();
				return true;
			}
		}
	}
}
