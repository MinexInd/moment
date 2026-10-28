package net.minex.moment.client.ui.core;

/** Integer layout math so responsive columns and grids never leave 1px seams. */
public final class Layout {
	private Layout() {}

	public static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

	public static int[] split(int total, int gap, float... weights) {
		int n = weights.length;
		int[] out = new int[n];
		if (n == 0) return out;
		int avail = Math.max(0, total - gap * (n - 1));
		float sum = 0f;
		for (float w : weights) sum += w;
		float[] frac = new float[n];
		int used = 0;
		for (int i = 0; i < n; i++) {
			float exact = avail * (weights[i] / sum);
			out[i] = (int) Math.floor(exact);
			frac[i] = exact - out[i];
			used += out[i];
		}
		for (int left = avail - used; left > 0; left--) {
			int best = 0;
			for (int i = 1; i < n; i++) if (frac[i] > frac[best]) best = i;
			out[best]++;
			frac[best] = -1f;
		}
		return out;
	}

	public static int[] gridColumns(int avail, int minCell, int gap, int maxCols) {
		int cols = clamp((avail + gap) / (minCell + gap), 1, Math.max(1, maxCols));
		float[] w = new float[cols];
		java.util.Arrays.fill(w, 1f);
		return split(avail, gap, w);
	}

	public static int center(int outer, int inner) { return (outer - inner) / 2; }
}
