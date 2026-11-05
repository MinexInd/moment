package net.minex.moment.client.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.AlwaysSelectedEntryListWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.ui.StudioDraw;
import net.minex.moment.client.ui.core.Colors;
import net.minex.moment.client.ui.core.Layout;
import net.minex.moment.client.ui.core.Palette;
import net.minex.moment.client.ui.core.TextFit;
import net.minex.moment.client.ui.core.Theme;
import net.minex.moment.client.ui.widget.StudioButton;
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Moment Library with separated Recordings (direct playback) and named Editor Projects.
 */
public final class ReplayListScreen extends Screen {
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ROOT)
			.withZone(ZoneId.systemDefault());
	private static final int ROW_HEIGHT = 48;

	private enum LibrarySection {
		RECORDINGS,
		PROJECTS
	}

	private enum FilterTab {
		ALL("All"),
		SESSIONS("Sessions"),
		SHADOW("Instant Clips");

		final String label;

		FilterTab(String label) {
			this.label = label;
		}

		FilterTab next() {
			FilterTab[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	private record LibraryItem(ReplayEntry recording, ReplayProject project) {
		boolean isProject() {
			return project != null;
		}
	}

	private final Screen parent;
	private ReplayList list;
	private TextFieldWidget searchField;
	private int containerX, containerY, containerW, containerH;
	private int searchBoxX, searchBoxY, searchBoxW, searchBoxH;

	private StudioButton sectionRecBtn;
	private StudioButton sectionProjBtn;
	private StudioButton filterAllBtn;
	private StudioButton filterSessBtn;
	private StudioButton filterClipBtn;
	private StudioButton filterCycleBtn;
	private StudioButton primaryActionBtn;
	private StudioButton secondaryActionBtn;
	private StudioButton renderButton;
	private StudioButton exportButton;
	private StudioButton renameButton;
	private StudioButton deleteButton;
	private StudioButton stopButton;

	private List<ReplayEntry> allRecordings;
	private List<ReplayProject> allProjects;
	private LibrarySection section = LibrarySection.RECORDINGS;
	private FilterTab filterTab = FilterTab.ALL;
	private String searchQuery = "";
	private boolean loading;
	private boolean showGuide;
	private String error;
	private int generation;

	public ReplayListScreen(Screen parent) {
		super(Text.translatable("moment.replays"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		containerW = Math.min(680, this.width - Theme.S5 * 2);
		containerX = (this.width - containerW) / 2;
		containerY = Math.max(Theme.S3, Theme.S4);
		containerH = Math.max(220, this.height - containerY * 2);

		int pad = Theme.S4;
		int innerX = containerX + pad;
		int innerW = containerW - pad * 2;

		if (ReplayManager.isActive()) {
			stopButton = addDrawableChild(new StudioButton(containerX + containerW - pad - 68, containerY + pad - 2,
					68, 18, Text.translatable("moment.replays.stop"), StudioButton.Style.DANGER, () -> {
						ReplayManager.stop(this.client, true);
						refreshState();
						reload();
					}));
		} else {
			stopButton = null;
		}

		int switcherY = containerY + 32;
		int tabGap = Theme.S2;
		int recCount = allRecordings == null ? 0 : allRecordings.size();
		int projCount = allProjects == null ? 0 : allProjects.size();
		int tabW = Math.min(150, (innerW - tabGap) / 2);
		sectionRecBtn = addDrawableChild(new StudioButton(innerX, switcherY, tabW, Theme.CONTROL_H,
				Text.literal("Recordings (" + recCount + ")"), StudioButton.Style.SUBTLE, () -> {
					if (section != LibrarySection.RECORDINGS) {
						section = LibrarySection.RECORDINGS;
						this.clearAndInit();
					}
				}).withActive(section == LibrarySection.RECORDINGS));
		sectionProjBtn = addDrawableChild(new StudioButton(innerX + tabW + tabGap, switcherY, tabW, Theme.CONTROL_H,
				Text.literal("Projects (" + projCount + ")"), StudioButton.Style.SUBTLE, () -> {
					if (section != LibrarySection.PROJECTS) {
						section = LibrarySection.PROJECTS;
						this.clearAndInit();
					}
				}).withActive(section == LibrarySection.PROJECTS));

		searchBoxY = switcherY + Theme.CONTROL_H + Theme.S2;
		searchBoxH = Theme.CONTROL_H;
		int filterW = section == LibrarySection.RECORDINGS ? (innerW >= 360 ? 156 : 86) : 0;
		searchBoxX = innerX;
		searchBoxW = Math.max(100, innerW - (filterW > 0 ? filterW + Theme.S3 : 0));

		String placeholder = section == LibrarySection.PROJECTS ? "Search projects..." : "Search recordings...";
		searchField = new TextFieldWidget(this.textRenderer, searchBoxX + 18, searchBoxY + 6,
				Math.max(40, searchBoxW - 24), 10, Text.literal(placeholder));
		searchField.setDrawsBackground(false);
		searchField.setTextShadow(false);
		searchField.setEditableColor(Theme.p().text());
		searchField.setPlaceholder(Text.literal(placeholder));
		searchField.setText(searchQuery);
		searchField.setChangedListener(text -> {
			searchQuery = text == null ? "" : text;
			applyFilter();
		});
		addDrawableChild(searchField);

		filterAllBtn = filterSessBtn = filterClipBtn = filterCycleBtn = null;
		if (section == LibrarySection.RECORDINGS) {
			int fx = searchBoxX + searchBoxW + Theme.S3;
			if (innerW >= 360) {
				int[] fw = Layout.split(filterW, Theme.S1, 0.85f, 1.15f, 1.0f);
				filterAllBtn = addFilterPill(fx, searchBoxY, fw[0], FilterTab.ALL, "All");
				filterSessBtn = addFilterPill(fx + fw[0] + Theme.S1, searchBoxY, fw[1], FilterTab.SESSIONS, "Sessions");
				filterClipBtn = addFilterPill(fx + fw[0] + fw[1] + Theme.S1 * 2, searchBoxY, fw[2], FilterTab.SHADOW, "Clips");
			} else {
				filterCycleBtn = addDrawableChild(new StudioButton(fx, searchBoxY, filterW, Theme.CONTROL_H,
						Text.literal(filterTab.label), StudioButton.Style.SUBTLE, () -> {
							filterTab = filterTab.next();
							filterCycleBtn.setMessage(Text.literal(filterTab.label));
							applyFilter();
						}));
			}
		}

		int listTop = searchBoxY + Theme.CONTROL_H + Theme.S3;
		int footerSpace = 62;
		int listHeight = Math.max(ROW_HEIGHT, containerY + containerH - footerSpace - listTop);
		list = new ReplayList(this.client, innerW, listHeight, listTop, ROW_HEIGHT);
		list.setX(innerX);
		list.setY(listTop);
		addDrawableChild(list);

		int row1Y = containerY + containerH - pad - Theme.CONTROL_H * 2 - Theme.S2;
		int gap = Theme.S2;
		int[] w1 = Layout.split(innerW, gap, 1.25f, 1.2f, 1.05f, 0.9f);
		int x = innerX;

		if (section == LibrarySection.RECORDINGS) {
			primaryActionBtn = addDrawableChild(new StudioButton(x, row1Y, w1[0], Theme.CONTROL_H,
					Text.translatable("moment.replays.play"), StudioButton.Style.PRIMARY, this::watchSelectedRecording)
					.withTooltipText("Watch raw recording directly"));
			x += w1[0] + gap;
			secondaryActionBtn = addDrawableChild(new StudioButton(x, row1Y, w1[1], Theme.CONTROL_H,
					Text.literal("New Project"), StudioButton.Style.DEFAULT, this::createProjectFromSelected)
					.withTooltipText("Name a new editor project using this recording"));
		} else {
			primaryActionBtn = addDrawableChild(new StudioButton(x, row1Y, w1[0], Theme.CONTROL_H,
					Text.literal("Open Editor"), StudioButton.Style.PRIMARY, this::openSelectedProject)
					.withTooltipText("Open project in Moment Studio"));
			x += w1[0] + gap;
			secondaryActionBtn = addDrawableChild(new StudioButton(x, row1Y, w1[1], Theme.CONTROL_H,
					Text.literal("+ New Project"), StudioButton.Style.DEFAULT, this::createProjectFromLatest)
					.withTooltipText("Create a new named project from your latest recording"));
		}
		x += w1[1] + gap;
		exportButton = addDrawableChild(new StudioButton(x, row1Y, w1[2], Theme.CONTROL_H,
				Text.translatable("moment.replays.export"), StudioButton.Style.DEFAULT, this::exportSelected)
				.withIcon("export"));
		x += w1[2] + gap;
		renderButton = addDrawableChild(new StudioButton(x, row1Y, w1[3], Theme.CONTROL_H,
				Text.translatable("moment.replays.render"), StudioButton.Style.DEFAULT, this::openRenderSettings));

		int row2Y = containerY + containerH - pad - Theme.CONTROL_H;
		int[] w2 = Layout.split(innerW, gap, 0.95f, 0.9f, 1.45f, 0.8f, 1.05f, 0.95f, 0.7f);
		int bx = innerX;

		renameButton = addDrawableChild(new StudioButton(bx, row2Y, w2[0], Theme.CONTROL_H,
				Text.translatableWithFallback("moment.replays.rename", "Rename"),
				StudioButton.Style.SUBTLE, this::renameSelected));
		bx += w2[0] + gap;
		deleteButton = addDrawableChild(new StudioButton(bx, row2Y, w2[1], Theme.CONTROL_H,
				Text.translatable("moment.replays.delete"), StudioButton.Style.DANGER, this::deleteSelected));
		bx += w2[1] + gap;
		addDrawableChild(new StudioButton(bx, row2Y, w2[2], Theme.CONTROL_H, Text.literal("Settings"),
				StudioButton.Style.SUBTLE, () -> this.client.setScreen(new MomentSettingsScreen(this)))
				.withIcon("settings"));
		bx += w2[2] + gap;
		addDrawableChild(new StudioButton(bx, row2Y, w2[3], Theme.CONTROL_H, Text.literal("Guide"),
				StudioButton.Style.SUBTLE, () -> showGuide = !showGuide));
		bx += w2[3] + gap;
		addDrawableChild(new StudioButton(bx, row2Y, w2[4], Theme.CONTROL_H,
				Text.literal("Renders"),
				StudioButton.Style.SUBTLE, () -> {
					try {
						Files.createDirectories(ReplayFiles.rendersDir());
					} catch (IOException ignored) {
					}
					Util.getOperatingSystem().open(ReplayFiles.rendersDir().toFile());
				}).withTooltipText("Open exported videos folder"));
		bx += w2[4] + gap;
		addDrawableChild(new StudioButton(bx, row2Y, w2[5], Theme.CONTROL_H,
				Text.literal("Folder"), StudioButton.Style.SUBTLE,
				() -> Util.getOperatingSystem().open(ReplayFiles.recordingsDir().toFile()))
				.withTooltipText("Open recordings folder"));
		bx += w2[5] + gap;
		addDrawableChild(new StudioButton(bx, row2Y, w2[6], Theme.CONTROL_H,
				Text.translatable("moment.replays.back"), StudioButton.Style.GHOST, this::close));

		if (allRecordings != null && allProjects != null) {
			applyFilter();
		} else if (!loading) {
			loading = true;
			startLoad();
		}
		refreshState();
	}

	private StudioButton addFilterPill(int x, int y, int w, FilterTab tab, String label) {
		return addDrawableChild(new StudioButton(x, y, w, Theme.CONTROL_H, Text.literal(label),
				StudioButton.Style.SUBTLE, () -> {
					filterTab = tab;
					applyFilter();
				}).withActive(filterTab == tab));
	}

	private record ScanResult(List<ReplayEntry> recordings, List<ReplayProject> projects) {}

	private void startLoad() {
		int request = ++generation;
		CompletableFuture.supplyAsync(() -> {
			try {
				return new ScanResult(ReplayFiles.scan(), ReplayProject.listNamedProjects());
			} catch (IOException e) {
				throw new CompletionException(e);
			}
		}, Util.getIoWorkerExecutor()).whenComplete((result, throwable) -> this.client.execute(() -> {
			if (request != generation || this.client.currentScreen != this) {
				return;
			}
			loading = false;
			if (throwable != null) {
				Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
						? throwable.getCause() : throwable;
				error = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
				allRecordings = List.of();
				allProjects = List.of();
			} else {
				error = null;
				allRecordings = result.recordings();
				allProjects = result.projects();
			}
			updateSectionTabLabels();
			applyFilter();
			refreshState();
		}));
	}

	private void updateSectionTabLabels() {
		if (sectionRecBtn != null) {
			int n = allRecordings == null ? 0 : allRecordings.size();
			sectionRecBtn.setMessage(Text.literal("Recordings (" + n + ")"));
		}
		if (sectionProjBtn != null) {
			int n = allProjects == null ? 0 : allProjects.size();
			sectionProjBtn.setMessage(Text.literal("Projects (" + n + ")"));
		}
	}

	private void applyFilter() {
		if (filterAllBtn != null) filterAllBtn.setActiveState(filterTab == FilterTab.ALL);
		if (filterSessBtn != null) filterSessBtn.setActiveState(filterTab == FilterTab.SESSIONS);
		if (filterClipBtn != null) filterClipBtn.setActiveState(filterTab == FilterTab.SHADOW);
		if (list == null) return;
		String q = searchQuery.trim().toLowerCase(Locale.ROOT);

		if (section == LibrarySection.PROJECTS) {
			if (allProjects == null) return;
			List<LibraryItem> filtered = allProjects.stream()
					.filter(p -> {
						if (q.isEmpty()) return true;
						return p.displayName().toLowerCase(Locale.ROOT).contains(q)
								|| (p.primaryRecording != null && p.primaryRecording.toLowerCase(Locale.ROOT).contains(q));
					})
					.map(p -> new LibraryItem(null, p))
					.toList();
			list.setItems(filtered);
		} else {
			if (allRecordings == null) return;
			List<LibraryItem> filtered = allRecordings.stream()
					.filter(entry -> {
						if (filterTab == FilterTab.SHADOW && !(entry.isShadow() || entry.isClip())) return false;
						if (filterTab == FilterTab.SESSIONS && (entry.isShadow() || entry.isClip())) return false;
						if (q.isEmpty()) return true;
						return entry.effectiveTitle().toLowerCase(Locale.ROOT).contains(q)
								|| entry.fileName().toLowerCase(Locale.ROOT).contains(q)
								|| entry.worldName().toLowerCase(Locale.ROOT).contains(q)
								|| entry.serverName().toLowerCase(Locale.ROOT).contains(q)
								|| entry.playerName().toLowerCase(Locale.ROOT).contains(q);
					})
					.map(e -> new LibraryItem(e, null))
					.toList();
			list.setItems(filtered);
		}
		refreshState();
	}

	private void reload() {
		if (loading) return;
		loading = true;
		error = null;
		allRecordings = null;
		allProjects = null;
		startLoad();
		refreshState();
	}

	private void refreshState() {
		LibraryItem item = selectedItem();
		ReplayPlayback playback = ReplayManager.active();
		if (section == LibrarySection.PROJECTS) {
			ReplayProject proj = item != null ? item.project() : null;
			boolean hasProj = proj != null && resolveProjectFile(proj) != null;
			boolean hasAnyRec = firstPlayableRecording() != null;
			if (primaryActionBtn != null) primaryActionBtn.active = hasProj;
			if (secondaryActionBtn != null) secondaryActionBtn.active = hasAnyRec;
			if (exportButton != null) exportButton.active = hasProj && !ReplayExporter.isRunning();
			if (renderButton != null) renderButton.active = hasProj;
			if (renameButton != null) renameButton.active = proj != null;
			if (deleteButton != null) deleteButton.active = proj != null;
		} else {
			ReplayEntry selected = item != null ? item.recording() : null;
			boolean playable = selected != null && selected.playable();
			if (primaryActionBtn != null) primaryActionBtn.active = playable;
			if (secondaryActionBtn != null) secondaryActionBtn.active = playable;
			if (renderButton != null) renderButton.active = playable;
			if (exportButton != null) exportButton.active = playable && !ReplayExporter.isRunning();
			if (renameButton != null) renameButton.active = selected != null;
			if (deleteButton != null) {
				deleteButton.active = selected != null && (playback == null || !sameFile(playback.file(), selected.file()));
			}
		}
		if (stopButton != null) stopButton.active = playback != null;
	}

	private LibraryItem selectedItem() {
		if (list == null || list.getSelectedOrNull() == null) return null;
		return list.getSelectedOrNull().item();
	}

	private ReplayEntry firstPlayableRecording() {
		if (allRecordings == null) return null;
		for (ReplayEntry e : allRecordings) {
			if (e.playable()) return e;
		}
		return null;
	}

	private Path resolveProjectFile(ReplayProject proj) {
		if (proj == null) return null;
		if (!proj.clipSegments.isEmpty()) {
			Path p = ReplayFiles.resolveRecording(proj.recordingForSegment(proj.clipSegments.getFirst()));
			if (p != null) return p;
		}
		return ReplayFiles.resolveRecording(proj.primaryRecording);
	}

	private void watchSelectedRecording() {
		LibraryItem item = selectedItem();
		if (item == null || item.recording() == null || !item.recording().playable()) return;
		ReplayManager.play(this.client, item.recording().file());
	}

	private void createProjectFromSelected() {
		LibraryItem item = selectedItem();
		if (item == null || item.recording() == null || !item.recording().playable()) return;
		ReplayEntry rec = item.recording();
		this.client.setScreen(new CreateProjectScreen(this, rec.file(), rec.id(), rec.effectiveTitle() + " Edit",
				rec.durationMs(), rec.clipStartMs(), rec.clipEndMs(), rec.worldName()));
	}

	private void createProjectFromLatest() {
		ReplayEntry rec = firstPlayableRecording();
		if (rec == null) return;
		this.client.setScreen(new CreateProjectScreen(this, rec.file(), rec.id(), rec.effectiveTitle() + " Edit",
				rec.durationMs(), rec.clipStartMs(), rec.clipEndMs(), rec.worldName()));
	}

	private void openSelectedProject() {
		LibraryItem item = selectedItem();
		if (item == null || item.project() == null) return;
		ReplayManager.playProject(this.client, item.project());
	}

	private void exportSelected() {
		if (ReplayExporter.isRunning()) return;
		LibraryItem item = selectedItem();
		if (item == null) return;
		if (item.isProject()) {
			ReplayProject project = item.project();
			Path file = resolveProjectFile(project);
			if (file == null) return;
			long dur = project.totalExportDurationMs(0L);
			this.client.setScreen(new ExportSettingsScreen(this, file, dur, project));
		} else {
			ReplayEntry selected = item.recording();
			if (selected == null || !selected.playable()) return;
			ReplayProject rawProj = new ReplayProject();
			rawProj.replayId = selected.id();
			rawProj.primaryRecording = selected.fileName();
			if (selected.clipEndMs() > 0L) {
				rawProj.setTrimIn(selected.clipStartMs());
				rawProj.setTrimOut(selected.clipEndMs());
			}
			this.client.setScreen(new ExportSettingsScreen(this, selected.file(), selected.durationMs(), rawProj));
		}
	}

	private void openRenderSettings() {
		LibraryItem item = selectedItem();
		if (item == null) return;
		if (item.isProject()) {
			ReplayProject project = item.project();
			Path file = resolveProjectFile(project);
			if (file == null) return;
			this.client.setScreen(new RenderSettingsScreen(this, file, project.storageKey(), -1L));
		} else {
			ReplayEntry selected = item.recording();
			if (selected == null || !selected.playable()) return;
			this.client.setScreen(new RenderSettingsScreen(this, selected));
		}
	}

	private void renameSelected() {
		LibraryItem item = selectedItem();
		if (item == null) return;
		if (item.isProject()) {
			this.client.setScreen(new RenameProjectScreen(this, item.project()));
		} else if (item.recording() != null) {
			this.client.setScreen(new RenameRecordingScreen(this, item.recording()));
		}
	}

	private void deleteSelected() {
		LibraryItem item = selectedItem();
		if (item == null) return;
		if (item.isProject()) {
			ReplayProject project = item.project();
			this.client.setScreen(new ConfirmScreen(confirmed -> {
				this.client.setScreen(this);
				if (!confirmed) return;
				ReplayProject.deleteProjectFile(project.storageKey());
				reload();
			}, Text.literal("Delete Project?"),
					Text.literal("Delete project \"" + project.displayName()
							+ "\"? Your raw recordings will not be deleted.")));
		} else if (item.recording() != null) {
			ReplayEntry selected = item.recording();
			this.client.setScreen(new ConfirmScreen(confirmed -> {
				this.client.setScreen(this);
				if (!confirmed) return;
				try {
					Files.deleteIfExists(selected.file());
					reload();
				} catch (IOException e) {
					error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
				}
			}, Text.translatable("moment.replays.delete_title"),
					Text.translatable("moment.replays.delete_message", selected.file().getFileName().toString())));
		}
	}

	@Override
	public void close() {
		if (showGuide) {
			showGuide = false;
			return;
		}
		this.client.setScreen(parent);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		Palette p = Theme.p();
		int pad = Theme.S4;

		StudioDraw.drawCardWithShadow(context, containerX, containerY, containerW, containerH,
				p.surface0(), p.borderStrong());

		int titleX = containerX + pad;
		int titleY = containerY + pad + 2;
		String titleStr = this.title.getString();
		StudioDraw.drawText(context, this.textRenderer, titleStr, titleX, titleY, p.text());

		ReplayPlayback playback = ReplayManager.active();
		String statusStr;
		int pillBg = p.surface2();
		int pillFg = p.textDim();
		if (playback != null) {
			ReplayProject activeProj = ReplayManager.activeProject();
			if (activeProj != null && activeProj.isNamedProject()) {
				statusStr = "Editing: " + activeProj.displayName();
			} else {
				statusStr = Text.translatable("moment.replays.playing", playback.fileName()).getString();
			}
			pillBg = p.accentSoft();
			pillFg = p.accentHover();
		} else if (loading) {
			statusStr = Text.translatable("moment.replays.loading").getString();
		} else {
			statusStr = section == LibrarySection.PROJECTS ? "Editor Projects" : "Raw Recordings";
		}
		if (!statusStr.isEmpty()) {
			int px = titleX + this.textRenderer.getWidth(titleStr) + Theme.S3;
			int maxPillW = Math.max(24, containerX + containerW - pad - px - (stopButton != null ? 74 : 0));
			String fittedPill = TextFit.ellipsize(statusStr, maxPillW - 12, this.textRenderer::getWidth);
			int pw = this.textRenderer.getWidth(fittedPill) + 12;
			StudioDraw.drawBadgePill(context, px, titleY - 3, pw, 14, pillBg);
			StudioDraw.drawText(context, this.textRenderer, fittedPill, px + 6, titleY, pillFg);
		}

		int searchBorder = (searchField != null && searchField.isFocused()) ? p.accent() : p.border();
		StudioDraw.drawControl(context, searchBoxX, searchBoxY, searchBoxW, searchBoxH, p.surface1(), searchBorder);
		StudioDraw.drawVectorIcon(context, "search", searchBoxX + 5, searchBoxY + 5, 10, p.textMuted());

		super.render(context, mouseX, mouseY, deltaTicks);

		if (error != null) {
			StudioDraw.drawCenteredText(context, this.textRenderer,
					Text.translatable("moment.replays.error", error).getString(),
					this.width / 2, containerY + containerH / 2, p.danger());
		} else if (!loading && list != null && list.children().isEmpty()) {
			String emptyMsg = section == LibrarySection.PROJECTS
					? "No projects yet. Pick a recording and click New Project to start editing."
					: Text.translatable("moment.replays.empty").getString();
			StudioDraw.drawCenteredText(context, this.textRenderer, emptyMsg,
					this.width / 2, containerY + containerH / 2, p.textDim());
		}

		if (showGuide) {
			renderQuickGuideModal(context);
		}
	}

	private void renderQuickGuideModal(DrawContext context) {
		Palette p = Theme.p();
		int mw = Math.min(390, this.width - 32);
		int mh = 154;
		int mx = this.width / 2 - mw / 2;
		int my = this.height / 2 - mh / 2;

		context.fill(0, 0, this.width, this.height, p.scrim());
		StudioDraw.drawCardWithShadow(context, mx, my, mw, mh, p.surface0(), p.borderStrong());
		StudioDraw.drawText(context, this.textRenderer, "How Moment Works",
				mx + Theme.S4, my + Theme.S4, p.text());
		StudioDraw.drawHairlineH(context, mx + Theme.S4, my + 26, mw - Theme.S4 * 2, p.border());

		String[] steps = {
				"1. Recordings tab: raw clips. Double-click or press Watch to play directly.",
				"2. New Project: give your edit a name to open it in Moment Studio.",
				"3. Timeline editing: drag clip edges to trim, drag clip body to reorder,",
				"   press Split (B) to cut, or + Add Clip to combine multiple recordings.",
				"4. Export: render your finished project to MP4/MKV with synced audio."
		};
		int sy = my + 34;
		int avail = mw - Theme.S4 * 2;
		for (String s : steps) {
			StudioDraw.drawText(context, this.textRenderer,
					TextFit.ellipsize(s, avail, this.textRenderer::getWidth), mx + Theme.S4, sy, p.textDim());
			sy += 18;
		}
		StudioDraw.drawCenteredText(context, this.textRenderer, "Click anywhere or press Esc to close",
				this.width / 2, my + mh - 18, p.textMuted());
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (showGuide) {
			showGuide = false;
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	private static boolean sameFile(Path a, Path b) {
		return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
	}

	private static String clock(long millis) {
		long seconds = Math.max(0, millis) / 1000L;
		if (seconds >= 3600) {
			return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds % 3600 / 60, seconds % 60);
		}
		return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
	}

	private static String size(long bytes) {
		if (bytes >= 1024L * 1024L) {
			return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
		}
		return String.format(Locale.ROOT, "%d KB", Math.max(1, bytes / 1024L));
	}

	private final class ReplayList extends AlwaysSelectedEntryListWidget<ReplayList.LibraryRow> {
		ReplayList(MinecraftClient client, int width, int height, int y, int itemHeight) {
			super(client, width, height, y, itemHeight);
		}

		@Override
		protected void drawMenuListBackground(DrawContext context) {
		}

		@Override
		protected void drawHeaderAndFooterSeparators(DrawContext context) {
		}

		@Override
		protected void drawSelectionHighlight(DrawContext context, LibraryRow entry, int color) {
		}

		void setItems(List<LibraryItem> items) {
			clearEntries();
			for (LibraryItem item : items) {
				addEntry(new LibraryRow(item));
			}
			if (!children().isEmpty()) {
				setSelected(children().getFirst());
			}
		}

		@Override
		protected int getScrollbarX() {
			return this.getRight() - 4;
		}

		@Override
		public int getRowWidth() {
			return this.getWidth() - 10;
		}

		private final class LibraryRow extends AlwaysSelectedEntryListWidget.Entry<LibraryRow> {
			private final LibraryItem item;

			LibraryRow(LibraryItem item) {
				this.item = item;
			}

			LibraryItem item() {
				return item;
			}

			@Override
			public void render(DrawContext context, int mouseX, int mouseY, boolean hovered, float deltaTicks) {
				Palette p = Theme.p();
				boolean selected = ReplayList.this.getSelectedOrNull() == this;
				int left = getContentX();
				int top = getContentY() + 2;
				int w = getContentRightEnd() - left;
				int h = getContentBottomEnd() - getContentY() - 4;

				int fill = selected ? Colors.over(p.accentSoft(), p.surface2()) : (hovered ? p.surface2() : p.surface1());
				int ring = selected ? p.accent() : (hovered ? p.borderStrong() : p.border());
				StudioDraw.drawCard(context, left, top, w, h, fill, ring);

				int pad = Theme.S4;
				int x = left + pad;
				int y = top + 8;
				int badgeX = left + w - pad;

				if (item.isProject()) {
					ReplayProject proj = item.project();
					int recCount = Math.max(1, proj.distinctRecordingCount());
					int clipCount = Math.max(1, proj.clipSegments.size());
					badgeX = drawBadge(context, badgeX, y - 2, "PROJECT", p.accentSoft(), p.accentHover()) - 4;
					if (recCount > 1) {
						badgeX = drawBadge(context, badgeX, y - 2, recCount + " RECS", p.surface3(), p.textDim()) - 4;
					}
					if (proj.hasCameraPath()) {
						badgeX = drawBadge(context, badgeX, y - 2, proj.cameraKeyframes().size() + " CAM", p.surface3(), p.textDim()) - 4;
					}

					int maxTitleW = Math.max(40, badgeX - x - 8);
					String title = TextFit.ellipsize(proj.displayName().isBlank() ? "Untitled Project" : proj.displayName(),
							maxTitleW, ReplayListScreen.this.textRenderer::getWidth);
					StudioDraw.drawText(context, ReplayListScreen.this.textRenderer, title, x, y, p.text());

					long updated = Math.max(proj.updatedUtc, proj.createdUtc);
					long outDur = proj.totalExportDurationMs(0L);
					StringBuilder meta = new StringBuilder();
					if (updated > 0L) {
						meta.append(DATE.format(Instant.ofEpochMilli(updated))).append("  \u00B7  ");
					}
					meta.append(clipCount).append(clipCount == 1 ? " clip" : " clips");
					if (outDur > 0L) {
						meta.append("  \u00B7  ").append(clock(outDur));
					}
					if (proj.primaryRecording != null && !proj.primaryRecording.isBlank()) {
						meta.append("  \u00B7  ").append(proj.primaryRecording);
					}
					boolean missing = resolveProjectFile(proj) == null;
					int metaColor = missing ? p.warning() : p.textDim();
					String metaStr = missing ? "Source recording missing: " + proj.primaryRecording : meta.toString();
					String metaShown = TextFit.ellipsize(metaStr, Math.max(40, w - pad * 2),
							ReplayListScreen.this.textRenderer::getWidth);
					StudioDraw.drawText(context, ReplayListScreen.this.textRenderer, metaShown, x, y + 15, metaColor);
					return;
				}

				ReplayEntry entry = item.recording();
				if (entry.isShadow()) {
					badgeX = drawBadge(context, badgeX, y - 2, "INSTANT", p.accentSoft(), p.accentHover()) - 4;
				} else if (entry.isClip()) {
					badgeX = drawBadge(context, badgeX, y - 2, "CLIP", p.surface3(), p.textDim()) - 4;
				}
				if (entry.salvaged()) {
					badgeX = drawBadge(context, badgeX, y - 2, "RECOVERED", 0x29F59E0B, p.warning()) - 4;
				}
				if (entry.bookmarkCount() > 0) {
					badgeX = drawBadge(context, badgeX, y - 2, entry.bookmarkCount() + " BMK", p.surface3(), p.textDim()) - 4;
				}

				int maxTitleW = Math.max(40, badgeX - x - 8);
				String title = TextFit.ellipsize(entry.effectiveTitle(), maxTitleW, ReplayListScreen.this.textRenderer::getWidth);
				StudioDraw.drawText(context, ReplayListScreen.this.textRenderer, title, x, y, p.text());

				if (!entry.playable()) {
					StudioDraw.drawText(context, ReplayListScreen.this.textRenderer,
							Text.translatable("moment.replays.partial"), x, y + 15, p.warning());
				} else {
					String dateStr = DATE.format(Instant.ofEpochMilli(entry.createdUtc()));
					StringBuilder meta = new StringBuilder();
					meta.append(dateStr)
							.append("  \u00B7  ").append(clock(entry.clipDurationMs()))
							.append("  \u00B7  ").append(size(entry.sizeBytes()));
					if (!entry.gameVersion().isBlank()) {
						meta.append("  \u00B7  ").append(entry.gameVersion());
					}
					if (!entry.playerName().isBlank()) {
						meta.append("  \u00B7  ").append(entry.playerName());
					}
					String metaShown = TextFit.ellipsize(meta.toString(), Math.max(40, w - pad * 2),
							ReplayListScreen.this.textRenderer::getWidth);
					StudioDraw.drawText(context, ReplayListScreen.this.textRenderer, metaShown, x, y + 15, p.textDim());
				}
			}

			private int drawBadge(DrawContext context, int rightX, int y, String tag, int bg, int fg) {
				int w = ReplayListScreen.this.textRenderer.getWidth(tag) + 10;
				int bx = rightX - w;
				StudioDraw.drawBadgePill(context, bx, y, w, 12, bg);
				StudioDraw.drawText(context, ReplayListScreen.this.textRenderer, tag, bx + 5, y + 2, fg);
				return bx;
			}

			@Override
			public Text getNarration() {
				if (item.isProject()) {
					return Text.literal("Project " + item.project().displayName());
				}
				return Text.literal(item.recording().effectiveTitle() + ", " + clock(item.recording().clipDurationMs()));
			}

			@Override
			public boolean mouseClicked(Click click, boolean doubled) {
				ReplayList.this.setSelected(this);
				ReplayListScreen.this.refreshState();
				if (doubled) {
					if (item.isProject()) {
						openSelectedProject();
						return true;
					} else if (item.recording() != null && item.recording().playable()) {
						watchSelectedRecording();
						return true;
					}
				}
				return super.mouseClicked(click, doubled);
			}
		}
	}

	public static final class CreateProjectScreen extends Screen {
		private final Screen back;
		private final Path recordingFile;
		private final String replayId;
		private final String suggestedName;
		private final long durationMs;
		private final long clipStartMs;
		private final long clipEndMs;
		private final String worldName;
		private TextFieldWidget nameInput;
		private int boxX, boxY, boxW, boxH;

		public CreateProjectScreen(
				Screen back,
				Path recordingFile,
				String replayId,
				String suggestedName,
				long durationMs,
				long clipStartMs,
				long clipEndMs,
				String worldName) {
			super(Text.literal("New Editor Project"));
			this.back = back;
			this.recordingFile = recordingFile;
			this.replayId = replayId;
			this.suggestedName = suggestedName == null || suggestedName.isBlank() ? "Untitled Project" : suggestedName;
			this.durationMs = durationMs;
			this.clipStartMs = clipStartMs;
			this.clipEndMs = clipEndMs;
			this.worldName = worldName == null ? "" : worldName;
		}

		@Override
		protected void init() {
			int w = Math.min(270, this.width - 48);
			int x = this.width / 2 - w / 2;
			int y = this.height / 2 - 8;
			boxX = x;
			boxY = y;
			boxW = w;
			boxH = Theme.CONTROL_H;
			nameInput = new TextFieldWidget(this.textRenderer, x + 6, y + 6, w - 12, 10, this.title);
			nameInput.setDrawsBackground(false);
			nameInput.setTextShadow(false);
			nameInput.setEditableColor(Theme.p().text());
			nameInput.setMaxLength(80);
			nameInput.setText(suggestedName);
			addDrawableChild(nameInput);
			setInitialFocus(nameInput);

			addDrawableChild(new StudioButton(this.width / 2 - 92, y + 32, 92, Theme.CONTROL_H,
					Text.literal("Create & Edit"), StudioButton.Style.PRIMARY, this::createAndOpen));
			addDrawableChild(new StudioButton(this.width / 2 + 6, y + 32, 86, Theme.CONTROL_H,
					Text.translatable("moment.replays.back"), StudioButton.Style.DEFAULT, this::close));
		}

		private void createAndOpen() {
			String name = nameInput == null ? suggestedName : nameInput.getText().trim();
			if (name.isEmpty()) {
				name = suggestedName;
			}
			MomentFormat.HeaderInfo header = null;
			long dur = durationMs;
			try (MomentReader r = new MomentReader(recordingFile)) {
				header = r.header();
				if (dur <= 0L) {
					dur = r.durationMs();
				}
			} catch (IOException ignored) {
			}
			ReplayProject created = ReplayProject.createNamed(name, recordingFile, replayId, header, dur);
			if (created.clipSegments.isEmpty() && dur > 0L) {
				long s = Math.max(0L, clipStartMs);
				long e = clipEndMs > s ? Math.min(dur, clipEndMs) : dur;
				created.clipSegments.add(new ReplayProject.ClipSegment(
						s, e, 1.0, recordingFile.getFileName().toString(), 0,
						worldName.isBlank() ? recordingFile.getFileName().toString() : worldName));
				created.save();
			}
			ReplayManager.playProject(this.client, created);
		}

		@Override
		public boolean keyPressed(KeyInput input) {
			if (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER) {
				createAndOpen();
				return true;
			}
			return super.keyPressed(input);
		}

		@Override
		public void close() {
			this.client.setScreen(back);
		}

		@Override
		public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
			Palette p = Theme.p();
			int mw = Math.min(320, this.width - 24);
			int mh = 128;
			int mx = this.width / 2 - mw / 2;
			int my = this.height / 2 - mh / 2;
			context.fill(0, 0, this.width, this.height, p.scrim());
			StudioDraw.drawCardWithShadow(context, mx, my, mw, mh, p.surface0(), p.borderStrong());
			StudioDraw.drawCenteredText(context, this.textRenderer, this.title.getString(),
					this.width / 2, my + Theme.S4, p.text());
			String sub = "Source: " + (recordingFile == null ? "" : recordingFile.getFileName().toString());
			StudioDraw.drawCenteredText(context, this.textRenderer,
					TextFit.ellipsize(sub, mw - 24, this.textRenderer::getWidth),
					this.width / 2, my + Theme.S4 + 14, p.textMuted());
			int border = nameInput != null && nameInput.isFocused() ? p.accent() : p.border();
			StudioDraw.drawControl(context, boxX, boxY, boxW, boxH, p.surface1(), border);
			super.render(context, mouseX, mouseY, deltaTicks);
		}
	}

	private final class RenameProjectScreen extends Screen {
		private final ReplayListScreen back;
		private final ReplayProject project;
		private TextFieldWidget nameInput;
		private int boxX, boxY, boxW, boxH;

		RenameProjectScreen(ReplayListScreen back, ReplayProject project) {
			super(Text.literal("Rename Project"));
			this.back = back;
			this.project = project;
		}

		@Override
		protected void init() {
			int w = Math.min(260, this.width - 48);
			int x = this.width / 2 - w / 2;
			int y = this.height / 2 - 12;
			boxX = x;
			boxY = y;
			boxW = w;
			boxH = Theme.CONTROL_H;
			nameInput = new TextFieldWidget(this.textRenderer, x + 6, y + 6, w - 12, 10, this.title);
			nameInput.setDrawsBackground(false);
			nameInput.setTextShadow(false);
			nameInput.setEditableColor(Theme.p().text());
			nameInput.setMaxLength(80);
			nameInput.setText(project.displayName());
			addDrawableChild(nameInput);
			setInitialFocus(nameInput);

			addDrawableChild(new StudioButton(this.width / 2 - 84, y + 30, 80, Theme.CONTROL_H,
					Text.translatable("moment.render.save"), StudioButton.Style.PRIMARY, this::saveAndClose));
			addDrawableChild(new StudioButton(this.width / 2 + 4, y + 30, 80, Theme.CONTROL_H,
					Text.translatable("moment.replays.back"), StudioButton.Style.DEFAULT, this::close));
		}

		private void saveAndClose() {
			String next = nameInput.getText().trim();
			if (!next.isEmpty()) {
				project.setDisplayName(next);
				project.save();
			}
			back.reload();
			close();
		}

		@Override
		public boolean keyPressed(KeyInput input) {
			if (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER) {
				saveAndClose();
				return true;
			}
			return super.keyPressed(input);
		}

		@Override
		public void close() {
			this.client.setScreen(back);
		}

		@Override
		public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
			Palette p = Theme.p();
			int mw = Math.min(300, this.width - 24);
			int mh = 112;
			int mx = this.width / 2 - mw / 2;
			int my = this.height / 2 - mh / 2;
			context.fill(0, 0, this.width, this.height, p.scrim());
			StudioDraw.drawCardWithShadow(context, mx, my, mw, mh, p.surface0(), p.borderStrong());
			StudioDraw.drawCenteredText(context, this.textRenderer, this.title.getString(),
					this.width / 2, my + Theme.S4 + 2, p.text());
			int border = nameInput != null && nameInput.isFocused() ? p.accent() : p.border();
			StudioDraw.drawControl(context, boxX, boxY, boxW, boxH, p.surface1(), border);
			super.render(context, mouseX, mouseY, deltaTicks);
		}
	}

	private final class RenameRecordingScreen extends Screen {
		private final ReplayListScreen back;
		private final ReplayEntry entry;
		private TextFieldWidget nameInput;
		private int boxX, boxY, boxW, boxH;

		RenameRecordingScreen(ReplayListScreen back, ReplayEntry entry) {
			super(Text.translatableWithFallback("moment.replays.rename_title", "Rename Recording"));
			this.back = back;
			this.entry = entry;
		}

		@Override
		protected void init() {
			int w = Math.min(260, this.width - 48);
			int x = this.width / 2 - w / 2;
			int y = this.height / 2 - 12;
			boxX = x;
			boxY = y;
			boxW = w;
			boxH = Theme.CONTROL_H;
			nameInput = new TextFieldWidget(this.textRenderer, x + 6, y + 6, w - 12, 10, this.title);
			nameInput.setDrawsBackground(false);
			nameInput.setTextShadow(false);
			nameInput.setEditableColor(Theme.p().text());
			nameInput.setMaxLength(80);
			nameInput.setText(entry.effectiveTitle());
			addDrawableChild(nameInput);
			setInitialFocus(nameInput);

			addDrawableChild(new StudioButton(this.width / 2 - 84, y + 30, 80, Theme.CONTROL_H,
					Text.translatable("moment.render.save"), StudioButton.Style.PRIMARY, this::saveAndClose));
			addDrawableChild(new StudioButton(this.width / 2 + 4, y + 30, 80, Theme.CONTROL_H,
					Text.translatable("moment.replays.back"), StudioButton.Style.DEFAULT, this::close));
		}

		private void saveAndClose() {
			ReplayProject project = ReplayProject.loadOrCreate(entry.id());
			project.setDisplayName(nameInput.getText());
			project.save();
			back.reload();
			close();
		}

		@Override
		public boolean keyPressed(KeyInput input) {
			if (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER) {
				saveAndClose();
				return true;
			}
			return super.keyPressed(input);
		}

		@Override
		public void close() {
			this.client.setScreen(back);
		}

		@Override
		public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
			Palette p = Theme.p();
			int mw = Math.min(300, this.width - 24);
			int mh = 112;
			int mx = this.width / 2 - mw / 2;
			int my = this.height / 2 - mh / 2;
			context.fill(0, 0, this.width, this.height, p.scrim());
			StudioDraw.drawCardWithShadow(context, mx, my, mw, mh, p.surface0(), p.borderStrong());
			StudioDraw.drawCenteredText(context, this.textRenderer, this.title.getString(),
					this.width / 2, my + Theme.S4 + 2, p.text());
			int border = nameInput != null && nameInput.isFocused() ? p.accent() : p.border();
			StudioDraw.drawControl(context, boxX, boxY, boxW, boxH, p.surface1(), border);
			super.render(context, mouseX, mouseY, deltaTicks);
		}
	}
}
