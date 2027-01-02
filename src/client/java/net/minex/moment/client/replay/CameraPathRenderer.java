package net.minex.moment.client.replay;

//? if >=26.4 {
/*import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;*/
//? } else if >=26.1 {
/*import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;*/
//? } else {
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.renderer.MultiBufferSource;
//? }
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
//? if >=1.21.11 {
import net.minecraft.client.renderer.rendertype.RenderTypes;
//? } else {
/*import net.minecraft.client.renderer.RenderType;*/
//? }
import net.minecraft.world.phys.Vec3;
import net.minex.moment.client.compat.VersionCompat;
import net.minex.moment.client.export.ReplayExporter;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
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
		//? if >=26.1 {
		/*LevelRenderEvents.COLLECT_SUBMITS.register(CameraPathRenderer::collectSubmits);*/
		//? } else {
		WorldRenderEvents.END_MAIN.register(CameraPathRenderer::render);
		//? }
	}

	//? if >=26.4 {
	/*private static void collectSubmits(LevelSubmitContext ctx) {
		if (!shouldRender()) {
			return;
		}
		ReplayProject project = ReplayManager.activeProject();
		List<CameraPath.CameraKeyframe> kfs = project.sortedCameraKeyframes();
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.gameRenderer == null || ctx.poseStack() == null || ctx.submitNodeCollector() == null) {
			return;
		}
		Camera cam = VersionCompat.mainCamera(client);
		if (cam == null || !cam.isInitialized()) {
			return;
		}
		Vec3 camPos = cam.position();
		ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), RenderTypes.lines(),
				(entry, vc) -> drawPath(vc, entry, kfs, camPos));
	}*/
	//? } else if >=26.1 {
	/*private static void collectSubmits(LevelRenderContext ctx) {
		if (!shouldRender()) {
			return;
		}
		ReplayProject project = ReplayManager.activeProject();
		List<CameraPath.CameraKeyframe> kfs = project.sortedCameraKeyframes();
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.gameRenderer == null || ctx.poseStack() == null || ctx.submitNodeCollector() == null) {
			return;
		}
		Camera cam = VersionCompat.mainCamera(client);
		if (cam == null || !cam.isInitialized()) {
			return;
		}
		Vec3 camPos = cam.position();
		ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), RenderTypes.lines(),
				(entry, vc) -> drawPath(vc, entry, kfs, camPos));
	}*/
	//? } else {
	private static void render(WorldRenderContext ctx) {
		if (!shouldRender()) {
			return;
		}
		ReplayProject project = ReplayManager.activeProject();
		List<CameraPath.CameraKeyframe> kfs = project.sortedCameraKeyframes();
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.gameRenderer == null || ctx.matrices() == null || ctx.consumers() == null) {
			return;
		}
		Camera cam = VersionCompat.mainCamera(client);
		if (cam == null || !cam.isInitialized()) {
			return;
		}
		Vec3 camPos = cam.position();
		MultiBufferSource consumers = ctx.consumers();
		//? if >=1.21.11 {
		VertexConsumer vc = consumers.getBuffer(RenderTypes.lines());
		//? } else {
		/*VertexConsumer vc = consumers.getBuffer(RenderType.lines());*/
		//? }
		drawPath(vc, ctx.matrices().last(), kfs, camPos);
	}
	//? }

	private static boolean shouldRender() {
		if (!ReplayManager.isActive() || ReplayExporter.isExporting() || !ReplayCameraController.isFreecam()) {
			return false;
		}
		ReplayProject project = ReplayManager.activeProject();
		return project != null && project.showCameraPath() && project.sortedCameraKeyframes().size() >= 2;
	}

	private static void drawPath(
			VertexConsumer vc, PoseStack.Pose entry, List<CameraPath.CameraKeyframe> kfs, Vec3 camPos) {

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
			PoseStack.Pose entry,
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
		//? if >=1.21.11 {
		vc.addVertex(entry, x1, y1, z1).setColor(r, g, b, a).setNormal(entry, nx, ny, nz).setLineWidth(lineWidth);
		vc.addVertex(entry, x2, y2, z2).setColor(r, g, b, a).setNormal(entry, nx, ny, nz).setLineWidth(lineWidth);
		//? } else {
		/*vc.addVertex(entry, x1, y1, z1).setColor(r, g, b, a).setNormal(entry, nx, ny, nz);*/
		/*vc.addVertex(entry, x2, y2, z2).setColor(r, g, b, a).setNormal(entry, nx, ny, nz);*/
		//? }
	}
}
