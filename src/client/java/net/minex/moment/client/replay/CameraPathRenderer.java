package net.minex.moment.client.replay;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import net.minex.moment.client.export.ReplayExporter;

import java.util.List;

/** Draws the active project's 3D camera spline and keyframe markers in Free Cam. */
public final class CameraPathRenderer {
	private static int selectedIndex = -1;

	private CameraPathRenderer() {
	}

	public static void setSelectedIndex(int idx) {
		selectedIndex = idx;
	}

	public static void register() {
		WorldRenderEvents.END_MAIN.register(CameraPathRenderer::render);
	}

	private static void render(WorldRenderContext ctx) {
		if (!ReplayManager.isActive() || ReplayExporter.isExporting() || !ReplayCameraController.isFreecam()) {
			return;
		}
		ReplayProject project = ReplayManager.activeProject();
		if (project == null || !project.showCameraPath()) {
			return;
		}
		List<CameraPath.CameraKeyframe> kfs = project.sortedCameraKeyframes();
		if (kfs.size() < 2) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.gameRenderer == null || ctx.matrices() == null || ctx.consumers() == null) {
			return;
		}
		Camera cam = client.gameRenderer.getCamera();
		if (cam == null || !cam.isReady()) {
			return;
		}
		Vec3d camPos = cam.getCameraPos();
		MatrixStack matrices = ctx.matrices();
		VertexConsumerProvider consumers = ctx.consumers();
		VertexConsumer vc = consumers.getBuffer(RenderLayers.lines());
		MatrixStack.Entry entry = matrices.peek();

		List<CameraPath.PathSample> samples = CameraPath.samplePath(kfs, 12);
		for (int i = 0; i < samples.size() - 1; i++) {
			CameraPath.PathSample a = samples.get(i);
			CameraPath.PathSample b = samples.get(i + 1);
			double speedRatio = Math.max(0.0, Math.min(1.0, b.speedBlocksPerSec() / 24.0));
			// Cyan for slow glide, amber-red for fast sweep.
			int r = (int) Math.round(76 + speedRatio * (245 - 76));
			int g = (int) Math.round(201 + speedRatio * (140 - 201));
			int bl = (int) Math.round(240 + speedRatio * (56 - 240));
			drawSegment(vc, entry,
					(float) (a.x() - camPos.x), (float) (a.y() - camPos.y), (float) (a.z() - camPos.z),
					(float) (b.x() - camPos.x), (float) (b.y() - camPos.y), (float) (b.z() - camPos.z),
					r, g, bl, 220, 2.5f);
		}

		for (int i = 0; i < kfs.size(); i++) {
			CameraPath.CameraKeyframe kf = kfs.get(i);
			float mx = (float) (kf.x() - camPos.x);
			float my = (float) (kf.y() - camPos.y);
			float mz = (float) (kf.z() - camPos.z);
			boolean sel = i == selectedIndex;
			float s = sel ? 0.24f : 0.16f;
			int r = sel ? 255 : 76;
			int g = sel ? 255 : 201;
			int bl = sel ? 255 : 240;
			drawSegment(vc, entry, mx - s, my, mz, mx + s, my, mz, r, g, bl, 255, 2.5f);
			drawSegment(vc, entry, mx, my - s, mz, mx, my + s, mz, r, g, bl, 255, 2.5f);
			drawSegment(vc, entry, mx, my, mz - s, mx, my, mz + s, r, g, bl, 255, 2.5f);
		}
	}

	private static void drawSegment(
			VertexConsumer vc,
			MatrixStack.Entry entry,
			float x1, float y1, float z1,
			float x2, float y2, float z2,
			int r, int g, int b, int a,
			float lineWidth) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float dz = z2 - z1;
		float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1e-5f) {
			return;
		}
		float nx = dx / len;
		float ny = dy / len;
		float nz = dz / len;
		vc.vertex(entry, x1, y1, z1).color(r, g, b, a).normal(entry, nx, ny, nz).lineWidth(lineWidth);
		vc.vertex(entry, x2, y2, z2).color(r, g, b, a).normal(entry, nx, ny, nz).lineWidth(lineWidth);
	}
}
