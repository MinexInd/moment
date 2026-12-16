package net.minex.moment.client.imgui;

import imgui.ImDrawList;

public final class ImGuiIcons {
	private ImGuiIcons() {
	}

	public static void draw(ImDrawList dl, String id, float x, float y, float size, int col) {
		if (dl == null || id == null || size <= 2.0f) {
			return;
		}
		float cx = x + size * 0.5f;
		float cy = y + size * 0.5f;
		float p = size * 0.16f;
		float t = Math.max(1.2f, size * 0.10f);
		float x1 = x + p;
		float y1 = y + p;
		float x2 = x + size - p;
		float y2 = y + size - p;

		switch (id) {
			case "play" -> dl.addTriangleFilled(x + size * 0.28f, y + size * 0.18f,
					x + size * 0.28f, y + size * 0.82f,
					x + size * 0.82f, cy, col);
			case "pause" -> {
				float bw = Math.max(2.0f, size * 0.22f);
				dl.addRectFilled(x + size * 0.22f, y1, x + size * 0.22f + bw, y2, col, 1.0f);
				dl.addRectFilled(x + size * 0.78f - bw, y1, x + size * 0.78f, y2, col, 1.0f);
			}
			case "film", "recordings" -> {
				dl.addRect(x1, y + size * 0.22f, x2, y + size * 0.78f, col, 2.0f, 0, t);
				dl.addLine(x + size * 0.34f, y + size * 0.22f, x + size * 0.34f, y + size * 0.78f, col, t);
				dl.addLine(x + size * 0.66f, y + size * 0.22f, x + size * 0.66f, y + size * 0.78f, col, t);
				dl.addLine(x1, cy, x + size * 0.34f, cy, col, t);
				dl.addLine(x + size * 0.66f, cy, x2, cy, col, t);
			}
			case "folder", "projects" -> {
				dl.addRect(x1, y + size * 0.30f, x2, y + size * 0.80f, col, 1.5f, 0, t);
				dl.addLine(x1, y + size * 0.30f, x1, y + size * 0.20f, col, t);
				dl.addLine(x1, y + size * 0.20f, cx - size * 0.04f, y + size * 0.20f, col, t);
				dl.addLine(cx - size * 0.04f, y + size * 0.20f, cx + size * 0.08f, y + size * 0.30f, col, t);
			}
			case "search" -> {
				float r = size * 0.27f;
				dl.addCircle(x + size * 0.42f, y + size * 0.42f, r, col, 14, t);
				dl.addLine(x + size * 0.61f, y + size * 0.61f, x2, y2, col, t);
			}
			case "settings", "sliders" -> {
				float ly1 = y + size * 0.26f;
				float ly2 = cy;
				float ly3 = y + size * 0.74f;
				dl.addLine(x1, ly1, x2, ly1, col, t);
				dl.addLine(x1, ly2, x2, ly2, col, t);
				dl.addLine(x1, ly3, x2, ly3, col, t);
				dl.addCircleFilled(x + size * 0.35f, ly1, t * 1.4f, col, 10);
				dl.addCircleFilled(x + size * 0.68f, ly2, t * 1.4f, col, 10);
				dl.addCircleFilled(x + size * 0.44f, ly3, t * 1.4f, col, 10);
			}
			case "shader", "sparkles" -> {
				dl.addLine(cx, y1, cx, y2, col, t);
				dl.addLine(x1, cy, x2, cy, col, t);
				float d = size * 0.22f;
				dl.addLine(cx - d, cy - d, cx + d, cy + d, col, t * 0.85f);
				dl.addLine(cx + d, cy - d, cx - d, cy + d, col, t * 0.85f);
			}
			case "export", "download" -> {
				dl.addLine(cx, y1, cx, y + size * 0.64f, col, t);
				dl.addLine(cx - size * 0.20f, y + size * 0.45f, cx, y + size * 0.64f, col, t);
				dl.addLine(cx + size * 0.20f, y + size * 0.45f, cx, y + size * 0.64f, col, t);
				dl.addLine(x1, y + size * 0.78f, x2, y + size * 0.78f, col, t);
			}
			case "camera" -> {
				dl.addRect(x1, y + size * 0.28f, x2, y + size * 0.78f, col, 1.5f, 0, t);
				dl.addCircle(cx, y + size * 0.53f, size * 0.16f, col, 12, t);
				dl.addLine(x + size * 0.35f, y + size * 0.22f, x + size * 0.65f, y + size * 0.22f, col, t);
			}
			case "music" -> {
				dl.addLine(x + size * 0.36f, y + size * 0.22f, x + size * 0.36f, y + size * 0.74f, col, t);
				dl.addLine(x + size * 0.76f, y + size * 0.18f, x + size * 0.76f, y + size * 0.68f, col, t);
				dl.addLine(x + size * 0.36f, y + size * 0.22f, x + size * 0.76f, y + size * 0.18f, col, t * 1.2f);
				dl.addCircleFilled(x + size * 0.29f, y + size * 0.74f, size * 0.11f, col, 10);
				dl.addCircleFilled(x + size * 0.69f, y + size * 0.68f, size * 0.11f, col, 10);
			}
			case "check" -> {
				dl.addLine(x1, cy, cx - size * 0.08f, y2 - size * 0.06f, col, t * 1.2f);
				dl.addLine(cx - size * 0.08f, y2 - size * 0.06f, x2, y1 + size * 0.08f, col, t * 1.2f);
			}
			case "trash" -> {
				dl.addLine(x1, y + size * 0.28f, x2, y + size * 0.28f, col, t);
				dl.addLine(x + size * 0.36f, y + size * 0.18f, x + size * 0.64f, y + size * 0.18f, col, t);
				dl.addRect(x + size * 0.24f, y + size * 0.28f, x + size * 0.76f, y2, col, 1.0f, 0, t);
			}
			case "target" -> {
				dl.addCircle(cx, cy, size * 0.28f, col, 14, t);
				dl.addLine(cx, y1, cx, y + size * 0.32f, col, t);
				dl.addLine(cx, y + size * 0.68f, cx, y2, col, t);
				dl.addLine(x1, cy, x + size * 0.32f, cy, col, t);
				dl.addLine(x + size * 0.68f, cy, x2, cy, col, t);
			}
			case "info" -> {
				dl.addCircle(cx, cy, size * 0.36f, col, 14, t);
				dl.addCircleFilled(cx, y + size * 0.32f, t * 0.8f, col, 8);
				dl.addLine(cx, y + size * 0.48f, cx, y + size * 0.72f, col, t);
			}
			case "scissors" -> {
				dl.addCircle(x + size * 0.28f, y + size * 0.30f, size * 0.12f, col, 10, t);
				dl.addCircle(x + size * 0.28f, y + size * 0.70f, size * 0.12f, col, 10, t);
				dl.addLine(x + size * 0.38f, y + size * 0.36f, x2, y + size * 0.72f, col, t);
				dl.addLine(x + size * 0.38f, y + size * 0.64f, x2, y + size * 0.28f, col, t);
			}
			case "prev" -> {
				dl.addRectFilled(x + size * 0.18f, y + size * 0.20f, x + size * 0.30f, y + size * 0.80f, col, 0.5f);
				dl.addTriangleFilled(x + size * 0.82f, y + size * 0.20f,
						x + size * 0.82f, y + size * 0.80f,
						x + size * 0.36f, cy, col);
			}
			case "next" -> {
				dl.addTriangleFilled(x + size * 0.18f, y + size * 0.20f,
						x + size * 0.18f, y + size * 0.80f,
						x + size * 0.64f, cy, col);
				dl.addRectFilled(x + size * 0.70f, y + size * 0.20f, x + size * 0.82f, y + size * 0.80f, col, 0.5f);
			}
			case "step_back" -> {
				dl.addTriangleFilled(x + size * 0.52f, y + size * 0.24f,
						x + size * 0.52f, y + size * 0.76f,
						x + size * 0.16f, cy, col);
				dl.addTriangleFilled(x + size * 0.84f, y + size * 0.24f,
						x + size * 0.84f, y + size * 0.76f,
						x + size * 0.48f, cy, col);
			}
			case "step_fwd" -> {
				dl.addTriangleFilled(x + size * 0.16f, y + size * 0.24f,
						x + size * 0.16f, y + size * 0.76f,
						x + size * 0.52f, cy, col);
				dl.addTriangleFilled(x + size * 0.48f, y + size * 0.24f,
						x + size * 0.48f, y + size * 0.76f,
						x + size * 0.84f, cy, col);
			}
			case "plus" -> {
				dl.addLine(cx, y1, cx, y2, col, t * 1.15f);
				dl.addLine(x1, cy, x2, cy, col, t * 1.15f);
			}
			case "minus" -> dl.addLine(x1, cy, x2, cy, col, t * 1.15f);
			case "undo" -> {
				dl.pathArcTo(cx + size * 0.04f, cy + size * 0.06f, size * 0.26f,
						(float) (-Math.PI * 0.85), (float) (Math.PI * 0.45), 14);
				dl.pathStroke(col, 0, t);
				dl.addLine(x + size * 0.20f, y + size * 0.34f, x + size * 0.44f, y + size * 0.28f, col, t);
				dl.addLine(x + size * 0.20f, y + size * 0.34f, x + size * 0.28f, y + size * 0.56f, col, t);
			}
			case "eye_off" -> {
				dl.addCircle(cx, cy, size * 0.24f, col, 12, t);
				dl.addLine(x1, y2, x2, y1, col, t * 1.1f);
			}
			case "refresh" -> {
				dl.pathArcTo(cx, cy, size * 0.30f, (float) (-Math.PI * 0.75), (float) (Math.PI * 0.75), 14);
				dl.pathStroke(col, 0, t);
				dl.addLine(x + size * 0.72f, y + size * 0.24f, x + size * 0.76f, y + size * 0.44f, col, t);
				dl.addLine(x + size * 0.72f, y + size * 0.24f, x + size * 0.54f, y + size * 0.30f, col, t);
			}
			case "chevron_down" -> {
				dl.addLine(x + size * 0.22f, y + size * 0.38f, cx, y + size * 0.66f, col, t * 1.1f);
				dl.addLine(cx, y + size * 0.66f, x + size * 0.78f, y + size * 0.38f, col, t * 1.1f);
			}
			case "chevron_right" -> {
				dl.addLine(x + size * 0.38f, y + size * 0.22f, x + size * 0.66f, cy, col, t * 1.1f);
				dl.addLine(x + size * 0.66f, cy, x + size * 0.38f, y + size * 0.78f, col, t * 1.1f);
			}
			case "grid", "library" -> {
				float g = size * 0.14f;
				float hw = (x2 - x1 - g) * 0.5f;
				dl.addRect(x1, y1, x1 + hw, y1 + hw, col, 1.0f, 0, t);
				dl.addRect(x1 + hw + g, y1, x2, y1 + hw, col, 1.0f, 0, t);
				dl.addRect(x1, y1 + hw + g, x1 + hw, y2, col, 1.0f, 0, t);
				dl.addRect(x1 + hw + g, y1 + hw + g, x2, y2, col, 1.0f, 0, t);
			}
			case "gear" -> {
				dl.addCircle(cx, cy, size * 0.22f, col, 12, t);
				for (int i = 0; i < 6; i++) {
					double a = i * (Math.PI / 3.0);
					float r1 = size * 0.26f;
					float r2 = size * 0.40f;
					dl.addLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
							cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, col, t);
				}
			}
			case "close", "x" -> {
				dl.addLine(x1, y1, x2, y2, col, t);
				dl.addLine(x2, y1, x1, y2, col, t);
			}
			default -> dl.addRectFilled(x + size * 0.3f, y + size * 0.3f, x + size * 0.7f, y + size * 0.7f, col, 1.5f);
		}
	}
}
