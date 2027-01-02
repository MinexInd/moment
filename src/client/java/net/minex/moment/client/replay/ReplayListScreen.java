package net.minex.moment.client.replay;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ExportSettingsScreen;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.imgui.ImGuiBackend;
import net.minex.moment.client.imgui.ImGuiScreen;
import net.minex.moment.client.imgui.ImGuiTheme;
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public final class ReplayListScreen extends ImGuiScreen {
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ROOT)
			.withZone(ZoneId.systemDefault());
	private static final String MOD_VERSION_LABEL = "Moment v" + net.fabricmc.loader.api.FabricLoader.getInstance()
			.getModContainer("moment")
			.map(c -> c.getMetadata().getVersion().getFriendlyString())
			.orElse("1.0.0");

	private enum LibrarySection { RECORDINGS, PROJECTS }

	private enum FilterTab { ALL, SESSIONS, SHADOW }

	record LibraryItem(ReplayEntry recording, ReplayProject project) {
		boolean isProject() {
			return project != null;
		}
	}

	private final Screen parent;
	private final ImString searchBuf = new ImString(128);
	private final ImString modalInputBuf = new ImString(80);

	List<ReplayEntry> allRecordings;
	List<ReplayProject> allProjects;
	LibrarySection section = LibrarySection.RECORDINGS;
	FilterTab filterTab = FilterTab.ALL;
	int selectedIndex = -1;
	boolean loading;
	boolean loadedOnce;
	String error;
	private int generation;

	boolean deleteModalOpen;
	private boolean deleteNeedsOpen;
	private LibraryItem pendingDelete;
	boolean renameModalOpen;
	private boolean renameNeedsOpen;
	private LibraryItem pendingRename;
	float railWidth = 186.0f;

	public ReplayListScreen(Screen parent) {
		super(Component.translatable("moment.replays"));
		this.parent = parent;
	}

	private void reload() {
		int gen = ++generation;
		loading = true;
		error = null;
		selectedIndex = -1;
		CompletableFuture.supplyAsync(() -> {
			try {
				List<ReplayEntry> recs = ReplayFiles.scan();
				List<ReplayProject> projs = ReplayProject.listNamedProjects();
				return new Object[]{recs, projs};
			} catch (IOException e) {
				throw new CompletionException(e);
			}
		}, Util.ioPool()).whenComplete((result, err) -> {
			if (this.minecraft == null) {
				return;
			}
			this.minecraft.execute(() -> {
				if (gen != generation) {
					return;
				}
				loading = false;
				if (err != null) {
					Throwable cause = err.getCause() == null ? err : err.getCause();
					error = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
					allRecordings = List.of();
					allProjects = List.of();
				} else {
					@SuppressWarnings("unchecked")
					List<ReplayEntry> recs = (List<ReplayEntry>) result[0];
					@SuppressWarnings("unchecked")
					List<ReplayProject> projs = (List<ReplayProject>) result[1];
					allRecordings = recs;
					allProjects = projs;
				}
			});
		});
	}

	List<LibraryItem> visibleItems() {
		String q = searchBuf.get().trim().toLowerCase(Locale.ROOT);
		List<LibraryItem> out = new ArrayList<>();
		if (section == LibrarySection.PROJECTS) {
			if (allProjects == null) return out;
			for (ReplayProject p : allProjects) {
				if (!q.isEmpty() && !p.displayName().toLowerCase(Locale.ROOT).contains(q)
						&& !p.primaryRecording.toLowerCase(Locale.ROOT).contains(q)) {
					continue;
				}
				out.add(new LibraryItem(null, p));
			}
		} else {
			if (allRecordings == null) return out;
			for (ReplayEntry r : allRecordings) {
				if (filterTab == FilterTab.SESSIONS && r.isShadow()) continue;
				if (filterTab == FilterTab.SHADOW && !r.isShadow()) continue;
				if (!q.isEmpty()
						&& !r.effectiveTitle().toLowerCase(Locale.ROOT).contains(q)
						&& !r.fileName().toLowerCase(Locale.ROOT).contains(q)
						&& !r.worldName().toLowerCase(Locale.ROOT).contains(q)) {
					continue;
				}
				out.add(new LibraryItem(r, null));
			}
		}
		return out;
	}

	private static Path resolveProjectFile(ReplayProject project) {
		if (project == null) return null;
		if (project.clipSegments != null && !project.clipSegments.isEmpty()) {
			Path p = ReplayFiles.resolveRecording(project.recordingForSegment(project.clipSegments.getFirst()));
			if (p != null) return p;
		}
		return ReplayFiles.resolveRecording(project.primaryRecording);
	}

	private void watchRecording(ReplayEntry rec) {
		if (rec == null || !rec.playable() || this.minecraft == null) return;
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> ReplayManager.play(mc, rec.file()));
	}

	private void createProjectFrom(ReplayEntry rec) {
		if (rec == null || !rec.playable() || this.minecraft == null) return;
		VersionCompat.setScreen(this.minecraft, new CreateProjectScreen(this, rec.file(), rec.id(), rec.effectiveTitle() + " Edit",
				rec.durationMs(), rec.clipStartMs(), rec.clipEndMs(), rec.worldName()));
	}

	private void openProject(ReplayProject proj) {
		if (proj == null || this.minecraft == null) return;
		Minecraft mc = this.minecraft;
		ImGuiBackend.runAfterFrame(() -> ReplayManager.playProject(mc, proj));
	}

	private void exportItem(LibraryItem item) {
		if (item == null || ReplayExporter.isRunning() || this.minecraft == null) return;
		if (item.isProject()) {
			ReplayProject project = item.project();
			Path file = resolveProjectFile(project);
			if (file == null) return;
			VersionCompat.setScreen(this.minecraft, new ExportSettingsScreen(this, file, project.totalExportDurationMs(0L), project));
		} else if (item.recording() != null && item.recording().playable()) {
			ReplayEntry selected = item.recording();
			ReplayProject existing = ReplayProject.loadIfExists(selected.id());
			ReplayProject rawProj = existing != null ? existing : new ReplayProject();
			rawProj.replayId = selected.id();
			if (rawProj.primaryRecording == null || rawProj.primaryRecording.isBlank()) {
				rawProj.primaryRecording = selected.fileName();
			}
			if (existing == null && selected.clipEndMs() > 0L) {
				rawProj.setTrimIn(selected.clipStartMs());
				rawProj.setTrimOut(selected.clipEndMs());
			}
			VersionCompat.setScreen(this.minecraft, new ExportSettingsScreen(this, selected.file(), selected.durationMs(), rawProj));
		}
	}

	private void openShaders(LibraryItem item) {
		if (item == null || this.minecraft == null) return;
		if (item.isProject()) {
			ReplayProject project = item.project();
			Path file = resolveProjectFile(project);
			if (file == null) return;
			VersionCompat.setScreen(this.minecraft, new RenderSettingsScreen(this, file, project.storageKey(), -1L, project));
		} else if (item.recording() != null && item.recording().playable()) {
			VersionCompat.setScreen(this.minecraft, new RenderSettingsScreen(this, item.recording()));
		}
	}

	void startRename(LibraryItem item) {
		if (item == null) return;
		pendingRename = item;
		modalInputBuf.set(item.isProject() ? item.project().displayName() : item.recording().effectiveTitle());
		renameModalOpen = true;
		renameNeedsOpen = true;
	}

	private void startDelete(LibraryItem item) {
		if (item == null) return;
		pendingDelete = item;
		deleteModalOpen = true;
		deleteNeedsOpen = true;
	}

	@Override
	public void onClose() {
		if (deleteModalOpen) {
			deleteModalOpen = false;
			return;
		}
		if (renameModalOpen) {
			renameModalOpen = false;
			return;
		}
		if (this.minecraft != null) {
			VersionCompat.setScreen(this.minecraft, parent);
		}
	}

	@Override
	public void buildImGui(Minecraft client) {
		if (!loadedOnce) {
			loadedOnce = true;
			reload();
		}

		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();
		ImDrawList bg = ImGui.getBackgroundDrawList();
		bg.addRectFilled(0, 0, dw, dh, ImGuiTheme.SCRIM);

		float winW = Math.min(1000.0f, Math.max(660.0f, dw - 64.0f));
		float winH = Math.min(560.0f, Math.max(400.0f, dh - 64.0f));
		ImGui.setNextWindowPos((dw - winW) * 0.5f, (dh - winH) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(winW, winH, ImGuiCond.Always);

		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.NoSavedSettings
				| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;

		ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		boolean closeClicked = false;
		if (ImGui.begin("##moment_library", flags)) {
			ImGuiTheme.drawWindowShadow();
			float headerH = 38.0f;
			closeClicked = ImGuiTheme.windowHeader("##lib_hdr", "library", "Moment Library", headerH);

			float minRail = 152.0f;
			float maxRail = Math.min(300.0f, winW * 0.38f);
			float railW = Math.max(minRail, Math.min(maxRail, railWidth));
			float fullH = Math.max(140.0f, winH - headerH - 1.0f);
			float wx = ImGui.getWindowPosX();
			float wy = ImGui.getWindowPosY();

			ImDrawList wdl = ImGui.getWindowDrawList();
			wdl.addRectFilled(wx, wy + headerH, wx + railW, wy + winH, ImGuiTheme.BG_SIDEBAR);
			wdl.addRectFilled(wx + railW, wy + headerH, wx + winW, wy + winH, ImGuiTheme.BG_PANEL_SOLID);

			ImGui.setCursorPos(0.0f, headerH);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
			if (ImGui.beginChild("##lib_rail", Math.max(40.0f, railW - 3.0f), fullH, false, ImGuiWindowFlags.NoScrollbar)) {
				ImGui.setCursorPos(14.0f, 12.0f);
				ImGui.pushFont(ImGuiBackend.fontSmall());
				ImGui.textColored(ImGuiTheme.TEXT_MUTED, MOD_VERSION_LABEL);
				ImGui.popFont();
				ImGui.setCursorPos(10.0f, 38.0f);

				int recCount = allRecordings == null ? 0 : allRecordings.size();
				int projCount = allProjects == null ? 0 : allProjects.size();
				float navW = Math.max(40.0f, railW - 20.0f);
				if (ImGuiTheme.navButton("##nav_recs", "recordings", "Recordings (" + recCount + ")",
						section == LibrarySection.RECORDINGS, navW, 30.0f)) {
					section = LibrarySection.RECORDINGS;
					selectedIndex = -1;
				}
				ImGui.setCursorPosX(10.0f);
				if (ImGuiTheme.navButton("##nav_projs", "projects", "Projects (" + projCount + ")",
						section == LibrarySection.PROJECTS, navW, 30.0f)) {
					section = LibrarySection.PROJECTS;
					selectedIndex = -1;
				}

				ImGui.spacing();
				ImGui.separator();
				ImGui.spacing();
				ImGui.setCursorPosX(10.0f);
				if (ImGuiTheme.navButton("##nav_folder", "folder", "Open Folder", false, navW, 30.0f)) {
					try {
						Files.createDirectories(ReplayFiles.recordingsDir());
					} catch (IOException e) {
						org.slf4j.LoggerFactory.getLogger("moment").warn("could not create recordings dir: {}", e.toString());
					}
					VersionCompat.openPath(ReplayFiles.recordingsDir());
				}
				ImGui.setCursorPosX(10.0f);
				if (ImGuiTheme.navButton("##nav_settings", "settings", "Settings", false, navW, 30.0f)) {
					VersionCompat.setScreen(client, new MomentSettingsScreen(this));
				}
			}
			ImGui.endChild();
			ImGui.popStyleColor();

			float splitDx = ImGuiTheme.verticalSplitter("##lib_split", wx + railW, wy + headerH, fullH);
			if (splitDx != 0.0f) {
				railWidth = Math.max(minRail, Math.min(maxRail, railW + splitDx));
			}

			ImGui.setCursorPos(railW + 3.0f, headerH);
			ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
			if (ImGui.beginChild("##lib_main", Math.max(200.0f, winW - railW - 3.0f), fullH, false, ImGuiWindowFlags.NoScrollbar)) {
				ImGui.setCursorPos(14.0f, 12.0f);
				ImGui.beginGroup();
				drawMainPane(client);
				ImGui.endGroup();
			}
			ImGui.endChild();
			ImGui.popStyleColor();
		}
		ImGui.end();
		ImGui.popStyleColor();
		ImGui.popStyleVar();
		if (closeClicked) {
			onClose();
		}

		if (renameNeedsOpen) {
			renameNeedsOpen = false;
			ImGui.openPopup("##rename_modal");
		}
		if (deleteNeedsOpen) {
			deleteNeedsOpen = false;
			ImGui.openPopup("##delete_modal");
		}
		drawRenameModal();
		drawDeleteModal();
	}

	private void drawMainPane(Minecraft client) {
		float paneW = Math.max(200.0f, ImGui.getWindowWidth() - 28.0f);
		ReplayPlayback playback = ReplayManager.active();
		if (playback != null) {
			ImGui.pushFont(ImGuiBackend.fontSmallMedium());
			ImGui.textColored(ImGuiTheme.ACCENT_GLOW, "Active: " + playback.fileName());
			ImGui.popFont();
			ImGui.sameLine(14.0f + paneW - 64.0f);
			if (ImGuiTheme.chromeButton("##lib_stop", null, "Stop", 64.0f, 24.0f, ImGuiTheme.ButtonKind.DANGER)) {
				ImGuiBackend.runAfterFrame(() -> {
					ReplayManager.stop(client, true);
					reload();
				});
			}
			ImGui.spacing();
		}

		float rowY = ImGui.getCursorPosY();
		float rowH = 28.0f;
		float refreshW = 90.0f;
		float wAll = 42.0f;
		float wSess = 82.0f;
		float wClip = 98.0f;
		float filterW = section == LibrarySection.RECORDINGS ? (wAll + wSess + wClip + 8.0f) : 0.0f;
		float searchW = Math.max(120.0f, paneW - refreshW - 6.0f - (filterW > 0.0f ? filterW + 6.0f : 0.0f));
		ImGuiTheme.searchBox("##lib_search",
				section == LibrarySection.PROJECTS ? "Search projects..." : "Search recordings...",
				searchBuf, searchW);
		float nextX = 14.0f + searchW + 6.0f;
		if (filterW > 0.0f) {
			ImGui.setCursorPos(nextX, rowY);
			if (ImGuiTheme.chromeButton("##flt_all", null, "All", wAll, rowH,
					filterTab == FilterTab.ALL ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				filterTab = FilterTab.ALL;
				selectedIndex = -1;
			}
			ImGui.setCursorPos(nextX + wAll + 4.0f, rowY);
			if (ImGuiTheme.chromeButton("##flt_sess", null, "Sessions", wSess, rowH,
					filterTab == FilterTab.SESSIONS ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				filterTab = FilterTab.SESSIONS;
				selectedIndex = -1;
			}
			ImGui.setCursorPos(nextX + wAll + wSess + 8.0f, rowY);
			if (ImGuiTheme.chromeButton("##flt_clip", null, "Instant Clips", wClip, rowH,
					filterTab == FilterTab.SHADOW ? ImGuiTheme.ButtonKind.PRIMARY : ImGuiTheme.ButtonKind.SUBTLE)) {
				filterTab = FilterTab.SHADOW;
				selectedIndex = -1;
			}
			nextX += filterW + 6.0f;
		}
		ImGui.setCursorPos(nextX, rowY);
		if (ImGuiTheme.chromeButton("##lib_refresh", "refresh", "Refresh", refreshW, rowH, ImGuiTheme.ButtonKind.SUBTLE)) {
			reload();
		}
		ImGui.setCursorPos(14.0f, rowY + rowH + 12.0f);

		if (error != null && !error.isEmpty()) {
			ImGui.textColored(ImGuiTheme.DANGER, "Error: " + error);
		}

		List<LibraryItem> items = visibleItems();
		if (selectedIndex >= items.size()) {
			selectedIndex = items.isEmpty() ? -1 : items.size() - 1;
		}
		LibraryItem selected = selectedIndex >= 0 && selectedIndex < items.size() ? items.get(selectedIndex) : null;

		float tableH = Math.max(120.0f, ImGui.getWindowHeight() - ImGui.getCursorPosY() - 56.0f);
		ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
		if (ImGui.beginChild("##lib_table_wrap", paneW, tableH, false, ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse)) {
			if (loading && items.isEmpty()) {
				ImGui.textColored(ImGuiTheme.TEXT_DIM, "Scanning recordings...");
			} else if (items.isEmpty()) {
				ImGui.textColored(ImGuiTheme.TEXT_MUTED,
						section == LibrarySection.PROJECTS
								? "No projects yet. Select a recording and click New Project."
								: "No recordings found. Join a world or press F7 to record.");
			} else {
				drawItemsTable(items, paneW, tableH);
			}
		}
		ImGui.endChild();
		ImGui.popStyleColor();

		ImGui.setCursorPos(14.0f, ImGui.getWindowHeight() - 44.0f);
		drawActionBar(selected, paneW);
	}

	private void drawItemsTable(List<LibraryItem> items, float width, float totalH) {
		float dateW = 158.0f;
		float durW = 80.0f;
		float typeW = 94.0f;
		float hdrH = 26.0f;
		float rowH = 36.0f;
		float rowsH = Math.max(60.0f, totalH - hdrH - 4.0f);
		boolean needsScroll = items.size() * rowH > rowsH;
		float layoutW = Math.max(200.0f, width - (needsScroll ? ImGui.getStyle().getScrollbarSize() : 0.0f));

		float hx = ImGui.getCursorScreenPosX();
		float hy = ImGui.getCursorScreenPosY();
		float nameW = Math.max(110.0f, layoutW - typeW - durW - dateW - 14.0f);
		float colNameX = hx + 10.0f;
		float colTypeX = colNameX + nameW;
		float colDurX = colTypeX + typeW;
		float colDateX = colDurX + durW;

		ImDrawList hdl = ImGui.getWindowDrawList();
		ImGui.pushFont(ImGuiBackend.fontSmallMedium());
		float hdrTextY = hy + (hdrH - ImGui.getTextLineHeight()) * 0.5f;
		hdl.addText(colNameX, hdrTextY, ImGuiTheme.TEXT_DIM, "Name");
		hdl.addText(colTypeX, hdrTextY, ImGuiTheme.TEXT_DIM, "Type");
		hdl.addText(colDurX, hdrTextY, ImGuiTheme.TEXT_DIM, "Duration");
		hdl.addText(colDateX, hdrTextY, ImGuiTheme.TEXT_DIM, "Date");
		ImGui.popFont();
		hdl.addLine(hx, hy + hdrH, hx + width, hy + hdrH, ImGuiTheme.BORDER, 1.0f);

		ImGui.setCursorPosY(ImGui.getCursorPosY() + hdrH + 4.0f);
		ImGui.pushStyleColor(ImGuiCol.ChildBg, 0x00000000);
		if (ImGui.beginChild("##lib_rows", width, rowsH, false)) {
			float availW = Math.max(200.0f, ImGui.getContentRegionAvailX());
			float rowNameW = Math.max(110.0f, availW - typeW - durW - dateW - 14.0f);
			ImDrawList dl = ImGui.getWindowDrawList();
			ImGui.pushStyleVar(ImGuiStyleVar.ItemSpacing, 0.0f, 0.0f);
			try {
			for (int i = 0; i < items.size(); i++) {
				LibraryItem item = items.get(i);
				boolean sel = (i == selectedIndex);
				float rx = ImGui.getCursorScreenPosX();
				float ry = ImGui.getCursorScreenPosY();
				float rNameX = rx + 10.0f;
				float rTypeX = rNameX + rowNameW;
				float rDurX = rTypeX + typeW;
				float rDateX = rDurX + durW;

				boolean clicked = ImGui.invisibleButton("##row_" + i, availW, rowH);
				boolean hovered = ImGui.isItemHovered();
				if (clicked) {
					selectedIndex = i;
				}
				if (hovered && ImGui.isMouseDoubleClicked(0)) {
					selectedIndex = i;
					if (item.isProject()) {
						openProject(item.project());
					} else {
						watchRecording(item.recording());
					}
				}
				if (ImGui.beginPopupContextItem("##ctx_" + i)) {
					selectedIndex = i;
					if (item.isProject()) {
						if (ImGui.menuItem("Open in Studio")) openProject(item.project());
					} else if (item.recording().playable()) {
						if (ImGui.menuItem("Watch Replay")) watchRecording(item.recording());
						if (ImGui.menuItem("New Project...")) createProjectFrom(item.recording());
					}
					if (ImGui.menuItem("Shaders & Packs...")) openShaders(item);
					if (ImGui.menuItem("Export Video...")) exportItem(item);
					ImGui.separator();
					if (ImGui.menuItem("Rename...")) startRename(item);
					if (ImGui.menuItem("Delete...")) startDelete(item);
					ImGui.endPopup();
				}

				float padY = 1.5f;
				if (sel) {
					dl.addRectFilled(rx, ry + padY, rx + availW, ry + rowH - padY, ImGuiTheme.ACCENT_ROW, 5.0f);
					dl.addRect(rx, ry + padY, rx + availW, ry + rowH - padY, ImGuiTheme.withAlpha(ImGuiTheme.ACCENT_GLOW, 0.35f), 5.0f, 0, 1.0f);
				} else if (hovered) {
					dl.addRectFilled(rx, ry + padY, rx + availW, ry + rowH - padY, ImGuiTheme.abgr(0x12FFFFFF), 5.0f);
				} else if (i < items.size() - 1) {
					dl.addLine(rx + 6.0f, ry + rowH, rx + availW - 6.0f, ry + rowH, ImGuiTheme.abgr(0x0BFFFFFF), 1.0f);
				}

				String name = item.isProject() ? item.project().displayName() : item.recording().effectiveTitle();
				dl.pushClipRect(rNameX, ry, rTypeX - 8.0f, ry + rowH, true);
				dl.addText(rNameX, ry + (rowH - ImGui.getTextLineHeight()) * 0.5f,
						sel ? ImGuiTheme.TEXT : (hovered ? ImGuiTheme.TEXT : ImGuiTheme.TEXT_DIM), name);
				dl.popClipRect();

				ImGui.pushFont(ImGuiBackend.fontSmallMedium());
				float badgeH = ImGui.getTextLineHeight() + 4.0f;
				ImGui.popFont();
				float by = ry + (rowH - badgeH) * 0.5f;
				if (item.isProject()) {
					ImGuiTheme.drawBadge(dl, rTypeX, by, "Project", ImGuiTheme.ACCENT_GLOW, ImGuiTheme.ACCENT_SOFT);
				} else if (item.recording().isShadow()) {
					ImGuiTheme.drawBadge(dl, rTypeX, by, "Clip", ImGuiTheme.CYAN, ImGuiTheme.abgr(0x2806B6D4));
				} else if (item.recording().playable()) {
					ImGuiTheme.drawBadge(dl, rTypeX, by, "Session", ImGuiTheme.SUCCESS, ImGuiTheme.SUCCESS_BG, ImGuiTheme.SUCCESS_BORDER);
				} else {
					ImGuiTheme.drawBadge(dl, rTypeX, by, "Corrupt", ImGuiTheme.DANGER, ImGuiTheme.DANGER_DARK, ImGuiTheme.DANGER_BORDER);
				}

				ImGui.pushFont(ImGuiBackend.fontMonoSmall());
				float monoY = ry + (rowH - ImGui.getTextLineHeight()) * 0.5f;
				long dur = item.isProject() ? item.project().totalExportDurationMs(0L) : item.recording().durationMs();
				dl.addText(rDurX, monoY, sel ? ImGuiTheme.TEXT : ImGuiTheme.TEXT_DIM, ImGuiTheme.formatClock(dur));
				long ts = item.isProject()
						? Math.max(item.project().updatedUtc, item.project().createdUtc)
						: item.recording().createdUtc();
				String dateStr = ts > 0L ? DATE.format(Instant.ofEpochMilli(ts)) : "--";
				dl.addText(rDateX, monoY, sel ? ImGuiTheme.TEXT : ImGuiTheme.TEXT_DIM, dateStr);
				ImGui.popFont();
			}
			} finally {
				ImGui.popStyleVar();
			}
		}
		ImGui.endChild();
		ImGui.popStyleColor();
	}

	private void drawActionBar(LibraryItem selected, float paneW) {
		float gap = 6.0f;
		float bh = 30.0f;
		boolean has = selected != null;
		boolean playable = has && (selected.isProject() || selected.recording().playable());
		boolean showNewProj = selected == null || !selected.isProject();

		float wWatch = selected != null && selected.isProject() ? 116.0f : 96.0f;
		float wNewProj = showNewProj ? 104.0f : 0.0f;
		float wShaders = 80.0f;
		float wExport = 74.0f;
		float wRename = 78.0f;
		float delW = 88.0f;
		int gapCount = showNewProj ? 5 : 4;
		float needed = wWatch + wNewProj + wShaders + wExport + wRename + delW + gap * gapCount;
		if (needed > paneW && needed > 0.0f) {
			float scale = Math.max(0.62f, (paneW - gap * gapCount) / (needed - gap * gapCount));
			wWatch = Math.floor(wWatch * scale) == 0 ? wWatch : (float) Math.floor(wWatch * scale);
			wNewProj = showNewProj ? (float) Math.floor(wNewProj * scale) : 0.0f;
			wShaders = (float) Math.floor(wShaders * scale);
			wExport = (float) Math.floor(wExport * scale);
			wRename = (float) Math.floor(wRename * scale);
			delW = (float) Math.floor(delW * scale);
		}

		ImGui.beginDisabled(!playable);
		if (ImGuiTheme.chromeButton("##act_watch", "play",
				selected != null && selected.isProject() ? "Open Studio" : "Watch",
				wWatch, bh, ImGuiTheme.ButtonKind.PRIMARY)) {
			if (selected.isProject()) {
				openProject(selected.project());
			} else {
				watchRecording(selected.recording());
			}
		}
		ImGui.sameLine(0.0f, gap);
		if (showNewProj) {
			if (ImGuiTheme.chromeButton("##act_newproj", null, "New Project", wNewProj, bh, ImGuiTheme.ButtonKind.SUBTLE)
					&& selected != null) {
				createProjectFrom(selected.recording());
			}
			ImGui.sameLine(0.0f, gap);
		}
		if (ImGuiTheme.chromeButton("##act_shaders", null, "Shaders", wShaders, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			openShaders(selected);
		}
		ImGui.sameLine(0.0f, gap);
		if (ImGuiTheme.chromeButton("##act_export", null, "Export", wExport, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			exportItem(selected);
		}
		ImGui.endDisabled();

		ImGui.beginDisabled(!has);
		ImGui.sameLine(0.0f, gap);
		if (ImGuiTheme.chromeButton("##act_rename", null, "Rename", wRename, bh, ImGuiTheme.ButtonKind.SUBTLE)) {
			startRename(selected);
		}
		float afterPrevX = ImGui.getItemRectMaxX() - ImGui.getWindowPosX() + gap;
		float rightAlignX = 14.0f + paneW - delW;
		ImGui.sameLine(Math.max(afterPrevX, rightAlignX));
		if (ImGuiTheme.chromeButton("##act_del", "trash", "Delete", delW, bh, ImGuiTheme.ButtonKind.DANGER)) {
			startDelete(selected);
		}
		ImGui.endDisabled();
	}

	private void drawRenameModal() {
		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();
		float mw = 420.0f;
		float mh = 166.0f;
		ImGui.setNextWindowPos((dw - mw) * 0.5f, (dh - mh) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(mw, mh, ImGuiCond.Always);
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoScrollbar;
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.PopupBg, ImGuiTheme.BG_PANEL_SOLID);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
		if (ImGui.beginPopupModal("##rename_modal", flags)) {
			if (!renameModalOpen) {
				ImGui.closeCurrentPopup();
			}
			ImGuiTheme.drawWindowShadow();
			String title = pendingRename != null && pendingRename.isProject() ? "Rename Project" : "Rename Recording";
			boolean closeModal = ImGuiTheme.windowHeader("##ren_m_hdr", "library", title, 36.0f);
			ImGui.setCursorPos(16.0f, 52.0f);
			ImGui.setNextItemWidth(mw - 32.0f);
			if (ImGui.isWindowAppearing()) {
				ImGui.setKeyboardFocusHere();
			}
			boolean enter = ImGui.inputText("##rename_input", modalInputBuf, imgui.flag.ImGuiInputTextFlags.EnterReturnsTrue);
			float bw = (mw - 40.0f) * 0.5f;
			ImGui.setCursorPos(16.0f, mh - 44.0f);
			if (closeModal || ImGuiTheme.chromeButton("##ren_cancel", null, "Cancel", bw, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				renameModalOpen = false;
				ImGui.closeCurrentPopup();
			}
			ImGui.sameLine(0.0f, 8.0f);
			if (ImGuiTheme.chromeButton("##ren_save", null, "Save", bw, 30.0f, ImGuiTheme.ButtonKind.PRIMARY) || enter) {
				String next = modalInputBuf.get().trim();
				if (!next.isEmpty() && pendingRename != null) {
					if (pendingRename.isProject()) {
						pendingRename.project().setDisplayName(next);
						pendingRename.project().save();
					} else {
						ReplayEntry entry = pendingRename.recording();
						ReplayProject p = ReplayProject.loadOrCreate(entry.id(), null, entry.durationMs());
						p.setDisplayName(next);
						p.save();
					}
					reload();
				}
				renameModalOpen = false;
				ImGui.closeCurrentPopup();
			}
			ImGui.endPopup();
		} else {
			renameModalOpen = false;
		}
		ImGui.popStyleColor(2);
		ImGui.popStyleVar();
	}

	private void drawDeleteModal() {
		float dw = ImGui.getIO().getDisplaySizeX();
		float dh = ImGui.getIO().getDisplaySizeY();
		float mw = 440.0f;
		float mh = 176.0f;
		ImGui.setNextWindowPos((dw - mw) * 0.5f, (dh - mh) * 0.5f, ImGuiCond.Always);
		ImGui.setNextWindowSize(mw, mh, ImGuiCond.Always);
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
				| ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoScrollbar;
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
		ImGui.pushStyleColor(ImGuiCol.PopupBg, ImGuiTheme.BG_PANEL_SOLID);
		ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.DANGER_BORDER);
		if (ImGui.beginPopupModal("##delete_modal", flags)) {
			if (!deleteModalOpen) {
				ImGui.closeCurrentPopup();
			}
			ImGuiTheme.drawWindowShadow();
			String title = pendingDelete != null && pendingDelete.isProject() ? "Delete Project?" : "Delete Recording?";
			boolean closeModal = ImGuiTheme.windowHeader("##del_m_hdr", "trash", title, 36.0f);
			ImGui.setCursorPos(16.0f, 52.0f);
			ImGui.pushTextWrapPos(mw - 16.0f);
			if (pendingDelete != null && pendingDelete.isProject()) {
				ImGui.textColored(ImGuiTheme.TEXT_DIM, "Delete project \"" + pendingDelete.project().displayName()
						+ "\"? Raw recordings will not be deleted.");
			} else if (pendingDelete != null) {
				ImGui.textColored(ImGuiTheme.TEXT_DIM, "Permanently delete \"" + pendingDelete.recording().fileName() + "\"?");
			}
			ImGui.popTextWrapPos();
			float bw = (mw - 40.0f) * 0.5f;
			ImGui.setCursorPos(16.0f, mh - 44.0f);
			if (closeModal || ImGuiTheme.chromeButton("##del_cancel", null, "Cancel", bw, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
				deleteModalOpen = false;
				ImGui.closeCurrentPopup();
			}
			ImGui.sameLine(0.0f, 8.0f);
			if (ImGuiTheme.chromeButton("##del_ok", "trash", "Delete", bw, 30.0f, ImGuiTheme.ButtonKind.DANGER)) {
				if (pendingDelete != null) {
					if (pendingDelete.isProject()) {
						ReplayProject.deleteProjectFile(pendingDelete.project().storageKey());
						reload();
					} else {
						try {
							Files.deleteIfExists(pendingDelete.recording().file());
							reload();
						} catch (IOException e) {
							error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
						}
					}
				}
				deleteModalOpen = false;
				ImGui.closeCurrentPopup();
			}
			ImGui.endPopup();
		} else {
			deleteModalOpen = false;
		}
		ImGui.popStyleColor(2);
		ImGui.popStyleVar();
	}

	public static final class CreateProjectScreen extends ImGuiScreen {
		private final Screen back;
		private final Path recordingFile;
		private final String replayId;
		private final String suggestedName;
		private final long durationMs;
		private final long clipStartMs;
		private final long clipEndMs;
		private final String worldName;
		private final ImString nameBuf = new ImString(80);

		public CreateProjectScreen(
				Screen back,
				Path recordingFile,
				String replayId,
				String suggestedName,
				long durationMs,
				long clipStartMs,
				long clipEndMs,
				String worldName) {
			super(Component.literal("New Editor Project"));
			this.back = back;
			this.recordingFile = recordingFile;
			this.replayId = replayId;
			this.suggestedName = suggestedName == null || suggestedName.isBlank() ? "Untitled Project" : suggestedName;
			this.durationMs = durationMs;
			this.clipStartMs = clipStartMs;
			this.clipEndMs = clipEndMs;
			this.worldName = worldName == null ? "" : worldName;
			this.nameBuf.set(this.suggestedName);
		}

		private void createAndOpen() {
			String name = nameBuf.get().trim();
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
			} catch (IOException e) {
				org.slf4j.LoggerFactory.getLogger("moment").warn("could not read header for new project {}: {}", recordingFile, e.toString());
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
			if (this.minecraft != null) {
				Minecraft mc = this.minecraft;
				ImGuiBackend.runAfterFrame(() -> ReplayManager.playProject(mc, created));
			}
		}

		@Override
		public void onClose() {
			if (this.minecraft != null) {
				VersionCompat.setScreen(this.minecraft, back);
			}
		}

		@Override
		public void buildImGui(Minecraft client) {
			float dw = ImGui.getIO().getDisplaySizeX();
			float dh = ImGui.getIO().getDisplaySizeY();
			ImGui.getBackgroundDrawList().addRectFilled(0, 0, dw, dh, ImGuiTheme.SCRIM);

			float w = 460.0f;
			float h = 192.0f;
			ImGui.setNextWindowPos((dw - w) * 0.5f, (dh - h) * 0.5f, ImGuiCond.Always);
			ImGui.setNextWindowSize(w, h, ImGuiCond.Always);
			int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove
					| ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoScrollbar;
			ImGui.pushStyleVar(imgui.flag.ImGuiStyleVar.WindowPadding, 0.0f, 0.0f);
			ImGui.pushStyleColor(ImGuiCol.WindowBg, ImGuiTheme.BG_PANEL_SOLID);
			ImGui.pushStyleColor(ImGuiCol.Border, ImGuiTheme.BORDER_STRONG);
			boolean closeClicked = false;
			if (ImGui.begin("##create_proj", flags)) {
				ImGuiTheme.drawWindowShadow();
				closeClicked = ImGuiTheme.windowHeader("##cp_hdr", "projects", "New Editor Project", 36.0f);
				ImGui.setCursorPos(16.0f, 50.0f);
				String src = recordingFile == null ? "" : recordingFile.getFileName().toString();
				ImGui.pushFont(ImGuiBackend.fontSmall());
				ImGui.textColored(ImGuiTheme.TEXT_MUTED, "Source: " + src);
				ImGui.popFont();
				ImGui.setCursorPos(16.0f, 76.0f);
				ImGui.setNextItemWidth(w - 32.0f);
				boolean enter = ImGui.inputText("##proj_name", nameBuf, imgui.flag.ImGuiInputTextFlags.EnterReturnsTrue);
				float bw = (w - 40.0f) * 0.5f;
				ImGui.setCursorPos(16.0f, h - 44.0f);
				if (ImGuiTheme.chromeButton("##cp_cancel", null, "Cancel", bw, 30.0f, ImGuiTheme.ButtonKind.SUBTLE)) {
					onClose();
				}
				ImGui.sameLine(0.0f, 8.0f);
				if (ImGuiTheme.chromeButton("##cp_ok", "play", "Create & Open", bw, 30.0f, ImGuiTheme.ButtonKind.PRIMARY) || enter) {
					createAndOpen();
				}
			}
			ImGui.end();
			ImGui.popStyleColor(2);
			ImGui.popStyleVar();
			if (closeClicked) {
				onClose();
			}
		}
	}
}
