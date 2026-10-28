package net.minex.moment.client.ui.core;

/** Nested integer scissor rectangle stack for scrollable panels. */
public final class ClipStack {
	private final int[] s = new int[4 * 32];
	private int n;

	public boolean push(int x1, int y1, int x2, int y2) {
		if (n == 32) throw new IllegalStateException("clip stack overflow");
		if (n > 0) {
			int i = (n - 1) * 4;
			x1 = Math.max(x1, s[i]);
			y1 = Math.max(y1, s[i + 1]);
			x2 = Math.min(x2, s[i + 2]);
			y2 = Math.min(y2, s[i + 3]);
		}
		int o = n * 4;
		s[o] = x1;
		s[o + 1] = y1;
		s[o + 2] = Math.max(x1, x2);
		s[o + 3] = Math.max(y1, y2);
		n++;
		return x2 > x1 && y2 > y1;
	}

	public void pop() {
		if (n == 0) throw new IllegalStateException("clip stack underflow");
		n--;
	}

	public boolean active() { return n > 0; }

	public int[] top() {
		int i = (n - 1) * 4;
		return new int[]{s[i], s[i + 1], s[i + 2], s[i + 3]};
	}

	public boolean contains(int x, int y) {
		if (n == 0) return true;
		int i = (n - 1) * 4;
		return x >= s[i] && x < s[i + 2] && y >= s[i + 1] && y < s[i + 3];
	}
}
