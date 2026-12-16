package net.minex.moment.client.imgui;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImGuiStyle;
import imgui.ImVec2;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiMouseCursor;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiTableColumnFlags;
import imgui.flag.ImGuiTableFlags;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;
import imgui.type.ImString;

public final class ImGuiTheme {
	// ImGui packs colors as ABGR (0xAABBGGRR).
	public static final int BG_SHELL = abgr(0xFA16171C);
	public static final int BG_PANEL = abgr(0xF815161B);
	public static final int BG_PANEL_SOLID = abgr(0xFF16171C);
	public static final int BG_HEADER = abgr(0xFF1A1B22);
	public static final int BG_SIDEBAR = abgr(0xFF121318);
	public static final int BG_CARD = abgr(0xFF1B1D24);
	public static final int BG_INPUT = abgr(0xFF20222B);
	public static final int BG_HOVER = abgr(0xFF2A2D38);
	public static final int BG_ELEVATED = abgr(0xFF343846);
	public static final int BORDER = abgr(0x16FFFFFF);
	public static final int BORDER_STRONG = abgr(0x28FFFFFF);

	public static final int ACCENT = abgr(0xFF3370DC);
	public static final int ACCENT_HOVER = abgr(0xFF4582ED);
	public static final int ACCENT_ACTIVE = abgr(0xFF275EC2);
	public static final int ACCENT_GLOW = abgr(0xFF60A5FA);
	public static final int ACCENT_SOFT = abgr(0x333370DC);
	public static final int ACCENT_ROW = abgr(0x3B3370DC);

	public static final int TEXT = abgr(0xFFF0F2F7);
	public static final int TEXT_DIM = abgr(0xFF9EA5B4);
	public static final int TEXT_MUTED = abgr(0xFF6B7280);

	public static final int SUCCESS = abgr(0xFF4ADE80);
	public static final int SUCCESS_BG = abgr(0x2E16A34A);
	public static final int SUCCESS_BORDER = abgr(0x5222C55E);
	public static final int CYAN = abgr(0xFF38BDF8);
	public static final int VIOLET = abgr(0xFF9B8CFF);
	public static final int WARNING = abgr(0xFFE09F3E);
	public static final int DANGER = abgr(0xFFF87171);
	public static final int DANGER_DARK = abgr(0xFF3B1A20);
	public static final int DANGER_HOVER = abgr(0xFF562129);
	public static final int DANGER_BORDER = abgr(0x70EF4444);
	public static final int SCRIM = abgr(0x55000000);

	public static final int TRACK_V1 = abgr(0xFF2F66C8);
	public static final int TRACK_V2 = abgr(0xFF264D92);
	public static final int TRACK_AUDIO = abgr(0xFF207A6E);
	public static final int TRACK_KEYFRAME = abgr(0xFFE09F3E);
	public static final int PLAYHEAD = abgr(0xFFEF4444);

	public enum ButtonKind {
		GHOST,
		SUBTLE,
		PRIMARY,
		DANGER
	}

	private ImGuiTheme() {
	}

	/** Converts standard ARGB (0xAARRGGBB) to ImGui's packed ABGR integer (0xAABBGGRR). */
	public static int abgr(int argb) {
		int a = (argb >>> 24) & 0xFF;
		int r = (argb >>> 16) & 0xFF;
		int g = (argb >>> 8) & 0xFF;
		int b = argb & 0xFF;
		return (a << 24) | (b << 16) | (g << 8) | r;
	}

	public static int withAlpha(int abgrColor, float alpha) {
		int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0f)));
		return (abgrColor & 0x00FFFFFF) | (a << 24);
	}

	public static void apply() {
		ImGuiStyle style = ImGui.getStyle();

		style.setWindowPadding(10.0f, 10.0f);
		style.setFramePadding(7.0f, 4.0f);
		style.setItemSpacing(6.0f, 4.0f);
		style.setItemInnerSpacing(5.0f, 4.0f);
		style.setCellPadding(8.0f, 5.0f);
		style.setIndentSpacing(14.0f);
		style.setScrollbarSize(8.0f);
		style.setGrabMinSize(10.0f);

		style.setWindowRounding(7.0f);
		style.setChildRounding(5.0f);
		style.setFrameRounding(4.0f);
		style.setPopupRounding(6.0f);
		style.setScrollbarRounding(6.0f);
		style.setGrabRounding(6.0f);
		style.setTabRounding(4.0f);

		style.setWindowBorderSize(1.0f);
		style.setChildBorderSize(0.0f);
		style.setFrameBorderSize(1.0f);
		style.setPopupBorderSize(1.0f);
		style.setTabBorderSize(0.0f);
		style.setWindowTitleAlign(0.0f, 0.5f);
		style.setAntiAliasedLines(true);
		style.setAntiAliasedFill(true);

		style.setColor(ImGuiCol.Text, TEXT);
		style.setColor(ImGuiCol.TextDisabled, TEXT_MUTED);

		style.setColor(ImGuiCol.WindowBg, BG_SHELL);
		style.setColor(ImGuiCol.ChildBg, BG_SIDEBAR);
		style.setColor(ImGuiCol.PopupBg, abgr(0xFC1A1C23));
		style.setColor(ImGuiCol.Border, BORDER);
		style.setColor(ImGuiCol.BorderShadow, 0x00000000);

		style.setColor(ImGuiCol.FrameBg, BG_INPUT);
		style.setColor(ImGuiCol.FrameBgHovered, BG_HOVER);
		style.setColor(ImGuiCol.FrameBgActive, BG_ELEVATED);

		style.setColor(ImGuiCol.TitleBg, BG_HEADER);
		style.setColor(ImGuiCol.TitleBgActive, BG_HEADER);
		style.setColor(ImGuiCol.TitleBgCollapsed, BG_SIDEBAR);
		style.setColor(ImGuiCol.MenuBarBg, BG_SIDEBAR);

		style.setColor(ImGuiCol.Header, BG_INPUT);
		style.setColor(ImGuiCol.HeaderHovered, BG_HOVER);
		style.setColor(ImGuiCol.HeaderActive, ACCENT_SOFT);

		style.setColor(ImGuiCol.Button, BG_INPUT);
		style.setColor(ImGuiCol.ButtonHovered, BG_HOVER);
		style.setColor(ImGuiCol.ButtonActive, BG_ELEVATED);

		style.setColor(ImGuiCol.Tab, BG_SIDEBAR);
		style.setColor(ImGuiCol.TabHovered, BG_HOVER);
		style.setColor(ImGuiCol.TabSelected, ACCENT);
		style.setColor(ImGuiCol.TabSelectedOverline, ACCENT_GLOW);
		style.setColor(ImGuiCol.TabDimmed, BG_SIDEBAR);
		style.setColor(ImGuiCol.TabDimmedSelected, BG_INPUT);

		style.setColor(ImGuiCol.CheckMark, abgr(0xFFFFFFFF));
		style.setColor(ImGuiCol.SliderGrab, ACCENT);
		style.setColor(ImGuiCol.SliderGrabActive, ACCENT_GLOW);

		style.setColor(ImGuiCol.TableHeaderBg, abgr(0xFF1C1E26));
		style.setColor(ImGuiCol.TableBorderStrong, BORDER);
		style.setColor(ImGuiCol.TableBorderLight, abgr(0x0EFFFFFF));
		style.setColor(ImGuiCol.TableRowBg, 0x00000000);
		style.setColor(ImGuiCol.TableRowBgAlt, abgr(0x06FFFFFF));

		style.setColor(ImGuiCol.Separator, BORDER);
		style.setColor(ImGuiCol.SeparatorHovered, ACCENT);
		style.setColor(ImGuiCol.SeparatorActive, ACCENT_GLOW);
		style.setColor(ImGuiCol.ScrollbarBg, 0x00000000);
		style.setColor(ImGuiCol.ScrollbarGrab, abgr(0x2EFFFFFF));
		style.setColor(ImGuiCol.ScrollbarGrabHovered, abgr(0x4AFFFFFF));
		style.setColor(ImGuiCol.ScrollbarGrabActive, abgr(0x66FFFFFF));
		style.setColor(ImGuiCol.TextSelectedBg, abgr(0x553370DC));
		style.setColor(ImGuiCol.ModalWindowDimBg, SCRIM);
		style.setColor(ImGuiCol.NavHighlight, abgr(0x00000000));
	}

	public static boolean windowHeader(String id, String icon, String title, float height) {
		float x = ImGui.getWindowPosX();
		float y = ImGui.getWindowPosY();
		float w = ImGui.getWindowWidth();
		ImDrawList dl = ImGui.getWindowDrawList();
		dl.addRectFilled(x, y, x + w, y + height, BG_HEADER, ImGui.getStyle().getWindowRounding(), imgui.flag.ImDrawFlags.RoundCornersTop);
		dl.addLine(x, y + height, x + w, y + height, BORDER, 1.0f);

		float tx = x + 12.0f;
		if (icon != null && !icon.isEmpty()) {
			ImGuiIcons.draw(dl, icon, tx, y + (height - 13.0f) * 0.5f, 13.0f, TEXT_DIM);
			tx += 19.0f;
		}
		ImGui.pushFont(ImGuiBackend.fontMedium());
		dl.addText(tx, y + (height - ImGui.getTextLineHeight()) * 0.5f, TEXT, title);
		ImGui.popFont();

		float closeS = 22.0f;
		ImGui.setCursorScreenPos(x + w - closeS - 7.0f, y + (height - closeS) * 0.5f);
		boolean closed = ImGui.invisibleButton(id + "_close", closeS, closeS);
		boolean hov = ImGui.isItemHovered();
		if (hov) {
			dl.addRectFilled(x + w - closeS - 7.0f, y + (height - closeS) * 0.5f,
					x + w - 7.0f, y + (height + closeS) * 0.5f, abgr(0x22FFFFFF), 4.0f);
		}
		ImGuiIcons.draw(dl, "x", x + w - closeS - 7.0f + 5.5f, y + (height - 11.0f) * 0.5f, 11.0f, hov ? TEXT : TEXT_DIM);
		ImGui.setCursorScreenPos(x, y + height + 1.0f);
		return closed;
	}

	public static void drawWindowShadow() {
		float x = ImGui.getWindowPosX();
		float y = ImGui.getWindowPosY();
		float w = ImGui.getWindowWidth();
		float h = ImGui.getWindowHeight();
		float r = ImGui.getStyle().getWindowRounding();
		ImDrawList bg = ImGui.getBackgroundDrawList();
		bg.addRectFilled(x - 6.0f, y - 4.0f, x + w + 6.0f, y + h + 10.0f, abgr(0x28000000), r + 6.0f);
		bg.addRectFilled(x - 2.0f, y - 1.0f, x + w + 2.0f, y + h + 4.0f, abgr(0x45000000), r + 2.0f);
	}

	public static boolean chromeButton(
			String id, String icon, String label, float width, float height, ButtonKind kind) {
		return chromeButton(id, icon, label, null, width, height, kind);
	}

	public static boolean chromeButton(
			String id, String icon, String label, String trailingIcon, float width, float height, ButtonKind kind) {
		boolean hasIcon = icon != null && !icon.isEmpty();
		boolean hasText = label != null && !label.isEmpty();
		boolean hasTrail = trailingIcon != null && !trailingIcon.isEmpty();
		ImVec2 ts = hasText ? ImGui.calcTextSize(label) : new ImVec2(0.0f, 0.0f);
		float iconS = 12.0f;
		float trailS = 10.0f;
		float padX = hasText ? 9.0f : 6.0f;
		float contentW = (hasIcon ? iconS : 0.0f)
				+ (hasIcon && hasText ? 6.0f : 0.0f)
				+ ts.x
				+ (hasTrail ? 5.0f + trailS : 0.0f);
		float actualW = width > 0.0f ? width : (contentW + padX * 2.0f);
		float actualH = height > 0.0f ? height : 24.0f;

		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		boolean clicked = ImGui.invisibleButton(id, actualW, actualH);
		boolean hovered = ImGui.isItemHovered();
		boolean active = ImGui.isItemActive();

		int bg = 0;
		int border = 0;
		int fg = TEXT;
		switch (kind) {
			case PRIMARY -> {
				bg = active ? ACCENT_ACTIVE : (hovered ? ACCENT_HOVER : ACCENT);
				border = withAlpha(ACCENT_GLOW, 0.45f);
				fg = abgr(0xFFFFFFFF);
			}
			case DANGER -> {
				bg = active ? abgr(0xFF7F1D1D) : (hovered ? DANGER_HOVER : DANGER_DARK);
				border = DANGER_BORDER;
				fg = DANGER;
			}
			case SUBTLE -> {
				bg = active ? BG_ELEVATED : (hovered ? BG_HOVER : BG_INPUT);
				border = hovered ? BORDER_STRONG : BORDER;
				fg = hovered ? TEXT : abgr(0xFFD6DAE3);
			}
			case GHOST -> {
				bg = active ? abgr(0x28FFFFFF) : (hovered ? abgr(0x18FFFFFF) : 0x00000000);
				border = 0;
				fg = hovered ? TEXT : TEXT_DIM;
			}
		}

		ImDrawList dl = ImGui.getWindowDrawList();
		if (bg != 0) {
			dl.addRectFilled(x, y, x + actualW, y + actualH, bg, 4.0f);
		}
		if (border != 0) {
			dl.addRect(x, y, x + actualW, y + actualH, border, 4.0f, 0, 1.0f);
		}
		float cx = x + (actualW - contentW) * 0.5f;
		if (hasIcon) {
			ImGuiIcons.draw(dl, icon, cx, y + (actualH - iconS) * 0.5f, iconS, fg);
			cx += iconS + (hasText ? 6.0f : 0.0f);
		}
		if (hasText) {
			dl.addText(cx, y + (actualH - ts.y) * 0.5f, fg, label);
			cx += ts.x;
		}
		if (hasTrail) {
			ImGuiIcons.draw(dl, trailingIcon, cx + 5.0f, y + (actualH - trailS) * 0.5f, trailS, withAlpha(fg, 0.75f));
		}
		return clicked;
	}

	public static boolean primaryButton(String label, float width, float height) {
		return chromeButton("##pb_" + label, null, cleanLabel(label), width, height, ButtonKind.PRIMARY);
	}

	public static boolean dangerButton(String label, float width, float height) {
		return chromeButton("##db_" + label, null, cleanLabel(label), width, height, ButtonKind.DANGER);
	}

	public static boolean subtleButton(String label, float width, float height) {
		return chromeButton("##sb_" + label, null, cleanLabel(label), width, height, ButtonKind.GHOST);
	}

	public static boolean ghostIconButton(String id, String icon, String label, float height, boolean active) {
		return chromeButton(id, icon, label, 0.0f, height, active ? ButtonKind.PRIMARY : ButtonKind.GHOST);
	}

	public static boolean customCheckbox(String id, String label, boolean value) {
		float boxS = 15.0f;
		float rowH = 24.0f;
		float availW = Math.max(boxS + 20.0f, ImGui.getContentRegionAvailX());
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		boolean clicked = ImGui.invisibleButton(id, availW, rowH);
		boolean hov = ImGui.isItemHovered();
		boolean out = clicked ? !value : value;

		ImDrawList dl = ImGui.getWindowDrawList();
		float by = y + (rowH - boxS) * 0.5f;
		int fill = out ? (hov ? ACCENT_HOVER : ACCENT) : (hov ? BG_HOVER : BG_INPUT);
		int ring = out ? ACCENT : (hov ? BORDER_STRONG : BORDER);
		dl.addRectFilled(x, by, x + boxS, by + boxS, fill, 3.5f);
		dl.addRect(x, by, x + boxS, by + boxS, ring, 3.5f, 0, 1.0f);
		if (out) {
			ImGuiIcons.draw(dl, "check", x + 2.0f, by + 2.0f, 11.0f, abgr(0xFFFFFFFF));
		}
		if (label != null && !label.isEmpty()) {
			dl.addText(x + boxS + 9.0f, y + (rowH - ImGui.getTextLineHeight()) * 0.5f,
					hov ? TEXT : abgr(0xFFD8DCE6), label);
		}
		return out;
	}

	public static boolean toggleSwitch(String id, String label, ImBoolean value) {
		boolean cur = value.get();
		boolean next = customCheckbox(id, label, cur);
		if (next != cur) {
			value.set(next);
			return true;
		}
		return false;
	}

	public static boolean toggleSwitch(String id, String label, boolean value) {
		return customCheckbox(id, label, value);
	}

	public static boolean miniSwitch(String id, String label, boolean value) {
		float rowH = 25.0f;
		float pillW = 30.0f;
		float pillH = 16.0f;
		float startX = ImGui.getCursorScreenPosX();
		float startY = ImGui.getCursorScreenPosY();
		float availW = Math.max(pillW, ImGui.getContentRegionAvailX());

		boolean clicked = ImGui.invisibleButton(id, availW, rowH);
		boolean hovered = ImGui.isItemHovered();
		boolean out = clicked ? !value : value;

		ImDrawList dl = ImGui.getWindowDrawList();
		if (label != null && !label.isEmpty()) {
			float textY = startY + (rowH - ImGui.getTextLineHeight()) * 0.5f;
			dl.addText(startX, textY, hovered ? TEXT : abgr(0xFFD8DCE6), label);
		}
		float px = startX + availW - pillW;
		float py = startY + (rowH - pillH) * 0.5f;
		float r = pillH * 0.5f;
		int track = out ? (hovered ? ACCENT_HOVER : ACCENT) : (hovered ? BG_ELEVATED : abgr(0xFF2B2E3A));
		dl.addRectFilled(px, py, px + pillW, py + pillH, track, r);
		float knobX = out ? (px + pillW - r) : (px + r);
		dl.addCircleFilled(knobX, py + r, r - 2.0f, abgr(0xFFF3F5FA), 14);
		return out;
	}

	public static boolean thinSliderInt(String id, int[] value, int min, int max, float width) {
		float[] f = {value[0]};
		boolean changed = thinSliderFloat(id, f, min, max, width);
		if (changed) {
			value[0] = Math.max(min, Math.min(max, Math.round(f[0])));
		}
		return changed;
	}

	public static boolean thinSliderFloat(String id, float[] value, float min, float max, float width) {
		float h = 23.0f;
		float w = width > 0.0f ? width : Math.max(52.0f, ImGui.getContentRegionAvailX());
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		ImGui.invisibleButton(id, w, h);
		boolean hovered = ImGui.isItemHovered();
		boolean active = ImGui.isItemActive();

		float pad = 6.0f;
		float trackX1 = x + pad;
		float trackX2 = x + w - pad;
		float trackW = Math.max(1.0f, trackX2 - trackX1);

		boolean changed = false;
		if (active && ImGui.isMouseDown(0)) {
			float mx = ImGui.getIO().getMousePosX();
			float t = Math.max(0.0f, Math.min(1.0f, (mx - trackX1) / trackW));
			float next = min + t * (max - min);
			if (Math.abs(next - value[0]) > 1e-4f) {
				value[0] = next;
				changed = true;
			}
		}

		float frac = (max <= min) ? 0.0f : Math.max(0.0f, Math.min(1.0f, (value[0] - min) / (max - min)));
		float cy = y + h * 0.5f;
		float kx = trackX1 + frac * trackW;

		ImDrawList dl = ImGui.getWindowDrawList();
		dl.addRectFilled(trackX1, cy - 2.0f, trackX2, cy + 2.0f, abgr(0xFF2D303C), 2.0f);
		if (frac > 0.002f) {
			dl.addRectFilled(trackX1, cy - 2.0f, kx, cy + 2.0f, active ? ACCENT_GLOW : ACCENT, 2.0f);
		}
		float r = active ? 6.0f : (hovered ? 5.5f : 5.0f);
		dl.addCircleFilled(kx, cy, r, active ? abgr(0xFFFFFFFF) : abgr(0xFFE5E7EB), 16);
		dl.addCircle(kx, cy, r, abgr(0x66000000), 16, 1.0f);
		return changed;
	}

	public static boolean beginModernCombo(String id, String preview, float width) {
		float w = width > 0.0f ? width : Math.max(60.0f, ImGui.getContentRegionAvailX());
		float h = 27.0f;
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		String popupId = id + "_popup";
		boolean clicked = ImGui.invisibleButton(id, w, h);
		boolean hovered = ImGui.isItemHovered();
		boolean open = ImGui.isPopupOpen(popupId);

		if (clicked) {
			ImGui.openPopup(popupId);
			open = true;
		}

		ImDrawList dl = ImGui.getWindowDrawList();
		int bg = open ? BG_ELEVATED : (hovered ? BG_HOVER : BG_INPUT);
		int ring = open ? ACCENT : (hovered ? BORDER_STRONG : BORDER);
		dl.addRectFilled(x, y, x + w, y + h, bg, 4.0f);
		dl.addRect(x, y, x + w, y + h, ring, 4.0f, 0, 1.0f);
		dl.pushClipRect(x + 8.0f, y, x + w - 22.0f, y + h, true);
		dl.addText(x + 8.0f, y + (h - ImGui.getTextLineHeight()) * 0.5f, TEXT, preview == null ? "" : preview);
		dl.popClipRect();
		ImGuiIcons.draw(dl, "chevron_down", x + w - 18.0f, y + (h - 10.0f) * 0.5f, 10.0f, TEXT_DIM);

		ImGui.setNextWindowPos(x, y + h + 2.0f, ImGuiCond.Always);
		ImGui.setNextWindowSizeConstraints(w, 0.0f, Math.max(w, 220.0f), 220.0f);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 6.0f, 6.0f);
		boolean began = ImGui.beginPopup(popupId, ImGuiWindowFlags.NoMove);
		if (!began) {
			ImGui.popStyleVar();
		}
		return began;
	}

	public static void endModernCombo() {
		ImGui.endPopup();
		ImGui.popStyleVar();
	}

	public static boolean collapsibleSection(String id, String label, ImBoolean openState) {
		float h = 22.0f;
		float w = Math.max(60.0f, ImGui.getContentRegionAvailX());
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		boolean clicked = ImGui.invisibleButton(id, w, h);
		boolean hovered = ImGui.isItemHovered();
		if (clicked) {
			openState.set(!openState.get());
		}
		boolean isOpen = openState.get();
		ImDrawList dl = ImGui.getWindowDrawList();
		if (hovered) {
			dl.addRectFilled(x - 2.0f, y, x + w + 2.0f, y + h, abgr(0x10FFFFFF), 4.0f);
		}
		ImGuiIcons.draw(dl, isOpen ? "chevron_down" : "chevron_right", x + 1.0f, y + (h - 10.0f) * 0.5f, 10.0f, TEXT_DIM);
		ImGui.pushFont(ImGuiBackend.fontMedium());
		dl.addText(x + 16.0f, y + (h - ImGui.getTextLineHeight()) * 0.5f, hovered ? TEXT : abgr(0xFFE5E7EB), label);
		ImGui.popFont();
		return isOpen;
	}

	public static boolean navButton(String id, String icon, String label, boolean active, float width, float height) {
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		boolean clicked = ImGui.invisibleButton(id, width, height);
		boolean hovered = ImGui.isItemHovered();
		ImDrawList dl = ImGui.getWindowDrawList();

		if (active) {
			dl.addRectFilled(x, y, x + width, y + height, ACCENT_SOFT, 5.0f);
			dl.addRect(x, y, x + width, y + height, withAlpha(ACCENT, 0.35f), 5.0f, 0, 1.0f);
		} else if (hovered) {
			dl.addRectFilled(x, y, x + width, y + height, abgr(0x12FFFFFF), 5.0f);
		}

		float iconSize = 13.0f;
		float ix = x + 10.0f;
		float iy = y + (height - iconSize) * 0.5f;
		int iconCol = active ? ACCENT_GLOW : (hovered ? TEXT : TEXT_DIM);
		int txtCol = active ? abgr(0xFF93C5FD) : (hovered ? TEXT : TEXT_DIM);
		ImGuiIcons.draw(dl, icon, ix, iy, iconSize, iconCol);
		dl.addText(ix + iconSize + 8.0f, y + (height - ImGui.getTextLineHeight()) * 0.5f, txtCol, label);
		return clicked;
	}

	public static int segmentedTabs(String id, String[] labels, int activeIndex, float height) {
		int n = labels.length;
		if (n == 0) {
			return 0;
		}
		float availW = Math.max(60.0f, ImGui.getContentRegionAvailX());
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		float gap = 4.0f;
		float segW = (availW - gap * (n - 1)) / n;
		int selected = activeIndex;
		for (int i = 0; i < n; i++) {
			float sx = x + i * (segW + gap);
			ImGui.setCursorScreenPos(sx, y);
			boolean active = (i == selected);
			if (chromeButton(id + "_" + i, null, labels[i], segW, height, active ? ButtonKind.PRIMARY : ButtonKind.SUBTLE)) {
				selected = i;
			}
		}
		ImGui.setCursorScreenPos(x, y + height + ImGui.getStyle().getItemSpacingY());
		return selected;
	}

	public static int underlineTabs(String id, String[] labels, int activeIndex, float height) {
		int n = labels.length;
		if (n == 0) {
			return 0;
		}
		float availW = Math.max(60.0f, ImGui.getContentRegionAvailX());
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		float segW = availW / n;
		ImDrawList dl = ImGui.getWindowDrawList();
		int selected = activeIndex;
		for (int i = 0; i < n; i++) {
			float sx = x + i * segW;
			ImGui.setCursorScreenPos(sx, y);
			if (ImGui.invisibleButton(id + "_" + i, segW, height)) {
				selected = i;
			}
			boolean hovered = ImGui.isItemHovered();
			boolean active = (i == selected);
			ImVec2 ts = ImGui.calcTextSize(labels[i]);
			dl.addText(sx + (segW - ts.x) * 0.5f, y + (height - ts.y) * 0.5f - 1.0f,
					active ? TEXT : (hovered ? TEXT : TEXT_MUTED), labels[i]);
			if (active) {
				dl.addRectFilled(sx + 8.0f, y + height - 2.0f, sx + segW - 8.0f, y + height, ACCENT_GLOW);
			}
		}
		dl.addLine(x, y + height, x + availW, y + height, BORDER, 1.0f);
		ImGui.setCursorScreenPos(x, y + height + 6.0f);
		return selected;
	}

	public static boolean beginPropertyTable(String id) {
		int flags = ImGuiTableFlags.SizingStretchProp;
		if (!ImGui.beginTable(id, 2, flags)) {
			return false;
		}
		ImGui.tableSetupColumn("##lbl", ImGuiTableColumnFlags.WidthStretch, 0.44f);
		ImGui.tableSetupColumn("##val", ImGuiTableColumnFlags.WidthStretch, 0.56f);
		return true;
	}

	public static void propertyRowLabel(String label) {
		ImGui.tableNextRow();
		ImGui.tableSetColumnIndex(0);
		ImGui.alignTextToFramePadding();
		ImGui.textColored(TEXT_DIM, label);
		ImGui.tableSetColumnIndex(1);
		ImGui.setNextItemWidth(-1.0f);
	}

	public static boolean searchBox(String id, String hint, ImString buffer, float width) {
		float x = ImGui.getCursorScreenPosX();
		float y = ImGui.getCursorScreenPosY();
		float h = 28.0f;
		ImDrawList dl = ImGui.getWindowDrawList();
		dl.addRectFilled(x, y, x + width, y + h, BG_INPUT, 5.0f);
		dl.addRect(x, y, x + width, y + h, BORDER, 5.0f, 0, 1.0f);
		ImGuiIcons.draw(dl, "search", x + 9.0f, y + (h - 12.0f) * 0.5f, 12.0f, TEXT_MUTED);

		ImGui.setCursorScreenPos(x + 24.0f, y + 2.0f);
		ImGui.pushStyleColor(ImGuiCol.FrameBg, 0x00000000);
		ImGui.pushStyleColor(ImGuiCol.FrameBgHovered, 0x00000000);
		ImGui.pushStyleColor(ImGuiCol.FrameBgActive, 0x00000000);
		ImGui.pushStyleColor(ImGuiCol.Border, 0x00000000);
		ImGui.setNextItemWidth(Math.max(20.0f, width - 27.0f));
		try {
			return ImGui.inputTextWithHint(id, hint, buffer);
		} finally {
			ImGui.popStyleColor(4);
			ImGui.setCursorScreenPos(x, y + h + ImGui.getStyle().getItemSpacingY());
		}
	}

	public static float verticalSplitter(String id, float x, float y, float h) {
		return verticalSplitter(id, x, y, h, x - 3.0f);
	}

	public static float verticalSplitter(String id, float lineX, float y, float h, float hitX) {
		float hitW = 6.0f;
		ImGui.setCursorScreenPos(hitX, y);
		ImGui.invisibleButton(id, hitW, Math.max(12.0f, h));
		boolean hov = ImGui.isItemHovered();
		boolean act = ImGui.isItemActive();
		if (hov || act) {
			ImGui.setMouseCursor(ImGuiMouseCursor.ResizeEW);
		}
		ImDrawList dl = ImGui.getWindowDrawList();
		if (act || hov) {
			dl.addRectFilled(lineX, y, lineX + 2.0f, y + h, act ? ACCENT_GLOW : withAlpha(ACCENT, 0.85f));
		} else {
			dl.addLine(lineX, y, lineX, y + h, BORDER, 1.0f);
		}
		return act ? ImGui.getIO().getMouseDeltaX() : 0.0f;
	}

	public static float horizontalSplitter(String id, float x, float y, float w) {
		return horizontalSplitter(id, x, y, w, y - 3.0f);
	}

	public static float horizontalSplitter(String id, float x, float lineY, float w, float hitY) {
		float hitH = 6.0f;
		ImGui.setCursorScreenPos(x, hitY);
		ImGui.invisibleButton(id, Math.max(12.0f, w), hitH);
		boolean hov = ImGui.isItemHovered();
		boolean act = ImGui.isItemActive();
		if (hov || act) {
			ImGui.setMouseCursor(ImGuiMouseCursor.ResizeNS);
		}
		ImDrawList dl = ImGui.getWindowDrawList();
		if (act || hov) {
			dl.addRectFilled(x, lineY, x + w, lineY + 2.0f, act ? ACCENT_GLOW : withAlpha(ACCENT, 0.85f));
		} else {
			dl.addLine(x, lineY, x + w, lineY, BORDER, 1.0f);
		}
		return act ? ImGui.getIO().getMouseDeltaY() : 0.0f;
	}

	public static void drawBadge(ImDrawList dl, float x, float y, String text, int fgAbgr, int bgAbgr) {
		drawBadge(dl, x, y, text, fgAbgr, bgAbgr, withAlpha(fgAbgr, 0.30f));
	}

	public static void drawBadge(ImDrawList dl, float x, float y, String text, int fgAbgr, int bgAbgr, int borderAbgr) {
		ImGui.pushFont(ImGuiBackend.fontSmallMedium());
		ImVec2 ts = ImGui.calcTextSize(text);
		float pw = ts.x + 12.0f;
		float ph = ts.y + 4.0f;
		dl.addRectFilled(x, y, x + pw, y + ph, bgAbgr, 4.0f);
		if (borderAbgr != 0) {
			dl.addRect(x, y, x + pw, y + ph, borderAbgr, 4.0f, 0, 1.0f);
		}
		dl.addText(x + 6.0f, y + 2.0f, fgAbgr, text);
		ImGui.popFont();
	}

	public static void sectionTitle(String icon, String label) {
		ImGui.pushFont(ImGuiBackend.fontMedium());
		ImGui.textColored(TEXT_DIM, label);
		ImGui.popFont();
		ImGui.separator();
	}

	public static void tooltip(String text) {
		if (text != null && !text.isEmpty() && ImGui.isItemHovered()) {
			ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 7.0f, 4.0f);
			ImGui.setTooltip(text);
			ImGui.popStyleVar();
		}
	}

	private static String cleanLabel(String raw) {
		if (raw == null) return "";
		int idx = raw.indexOf("##");
		return idx >= 0 ? raw.substring(0, idx) : raw;
	}

	public static String formatClock(long millis) {
		long totalSeconds = Math.max(0L, millis) / 1000L;
		long hours = totalSeconds / 3600L;
		long minutes = (totalSeconds % 3600L) / 60L;
		long seconds = totalSeconds % 60L;
		if (hours > 0) {
			return String.format("%d:%02d:%02d", hours, minutes, seconds);
		}
		return String.format("%02d:%02d", minutes, seconds);
	}

	public static String formatClockPrecise(long millis) {
		long safe = Math.max(0L, millis);
		long minutes = safe / 60_000L;
		long seconds = (safe % 60_000L) / 1000L;
		long tenths = (safe % 1000L) / 100L;
		return String.format("%02d:%02d.%d", minutes, seconds, tenths);
	}
}
