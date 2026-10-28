package net.minex.moment.client.ui.core;

import java.util.function.ToIntFunction;

/** Binary-search string truncation with ellipsis so labels never overflow bounds. */
public final class TextFit {
	private TextFit() {}

	public static String ellipsize(String s, int maxWidth, ToIntFunction<String> widthFn) {
		if (s == null || s.isEmpty() || maxWidth <= 0) return "";
		if (widthFn.applyAsInt(s) <= maxWidth) return s;
		String ell = "...";
		if (widthFn.applyAsInt(ell) > maxWidth) return "";
		int lo = 0, hi = s.length();
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (widthFn.applyAsInt(s.substring(0, mid) + ell) <= maxWidth) lo = mid;
			else hi = mid - 1;
		}
		return s.substring(0, lo).stripTrailing() + ell;
	}
}
