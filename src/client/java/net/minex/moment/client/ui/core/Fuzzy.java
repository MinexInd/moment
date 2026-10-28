package net.minex.moment.client.ui.core;

/** Subsequence fuzzy match scorer for replay search boxes. */
public final class Fuzzy {
	private Fuzzy() {}

	public static int score(String query, String text) {
		if (query == null || query.isEmpty()) return 0;
		if (text == null || text.isEmpty()) return -1;
		String q = query.toLowerCase(), t = text.toLowerCase();
		int score = 0, ti = 0, streak = 0;
		for (int qi = 0; qi < q.length(); qi++) {
			char qc = q.charAt(qi);
			int found = -1;
			for (int i = ti; i < t.length(); i++) if (t.charAt(i) == qc) { found = i; break; }
			if (found < 0) return -1;
			boolean wordStart = found == 0 || !Character.isLetterOrDigit(t.charAt(found - 1));
			if (found == ti && qi > 0) {
				streak++;
				score += 5 + streak;
			} else {
				streak = 0;
				score -= Math.min(3, found - ti);
			}
			if (wordStart) score += 8;
			if (found == 0) score += 6;
			ti = found + 1;
		}
		return score - Math.min(10, (t.length() - q.length()) / 4);
	}
}
