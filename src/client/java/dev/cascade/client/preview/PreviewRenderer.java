package dev.cascade.client.preview;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cascade.client.config.ClientConfig;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Draws the vein outline as "marching ants": alternating light and dark dashes that crawl slowly
 * along the silhouette, readable on any background.
 *
 * <p>The dash pattern is driven by {@code x + y + z} of each point. Along any axis-aligned edge that
 * value grows exactly with distance travelled, and it's the same value where two edges meet, so the
 * dashes flow continuously around corners without any per-loop bookkeeping.
 */
public final class PreviewRenderer {
	private PreviewRenderer() {}

	private static final long START = System.nanoTime();

	// ---- Look & feel ----
	private static final int LIGHT = 0xF2F2F2;
	private static final int DARK = 0x141414;
	/** Dark dashes are a little more transparent than light ones. */
	private static final float DARK_ALPHA_RATIO = 0.8f;
	/** The outline fades in outward from the target at this many blocks per second. */
	private static final float REVEAL_SPEED = 40f;
	private static final float REVEAL_SOFTNESS = 2f;

	public static void submit(LevelRenderContext ctx) {
		OutlineMesh mesh = PreviewState.mesh();
		BlockPos origin = PreviewState.origin();
		if (mesh == null || origin == null) return;

		ClientConfig style = ClientConfig.get();
		float dash = style.dashLength;
		float visibility = PreviewState.visibility() * style.outlineOpacity;
		float time = (System.nanoTime() - START) / 1e9f;
		float offset = (time * style.crawlSpeed) % (dash * 2);
		float revealFront = PreviewState.revealSeconds() * REVEAL_SPEED + 0.6f;
		float width = ctx.gameRenderer().gameRenderState().windowRenderState.appropriateLineWidth * style.outlineWidth;

		Vec3 cam = ctx.levelState().cameraRenderState.pos;
		PoseStack poseStack = ctx.poseStack();
		poseStack.pushPose();
		poseStack.translate(origin.getX() - cam.x, origin.getY() - cam.y, origin.getZ() - cam.z);
		ctx.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.lines(),
				(pose, buffer) -> emit(mesh, pose, buffer, dash, offset, revealFront, visibility, width));
		poseStack.popPose();
	}

	private static void emit(OutlineMesh mesh, PoseStack.Pose pose, VertexConsumer buffer,
			float dash, float offset, float revealFront, float visibility, float width) {
		float[] e = mesh.edges;
		Vector3f normal = new Vector3f();
		for (int i = 0; i < mesh.edgeCount; i++) {
			int o = i * OutlineMesh.STRIDE;
			float fade = visibility * Mth.clamp((revealFront - e[o + 6]) / REVEAL_SOFTNESS, 0f, 1f);
			if (fade <= 0) continue;

			float x0 = e[o], y0 = e[o + 1], z0 = e[o + 2];
			float dx = e[o + 3] - x0, dy = e[o + 4] - y0, dz = e[o + 5] - z0; // unit, axis-aligned
			normal.set(dx, dy, dz);

			// Walk the edge, splitting it wherever the dash pattern flips.
			float start = x0 + y0 + z0;
			float s = 0;
			while (s < 1f) {
				float p = start + s - offset;
				float next = Math.min(1f, (Mth.floor(p / dash) + 1) * dash - (start - offset));
				if (next <= s + 1e-4f) next = Math.min(1f, s + dash); // guard against float edge cases
				boolean light = (Mth.floor((start + (s + next) * 0.5f - offset) / dash) & 1) == 0;

				int color = light ? argb(fade, LIGHT) : argb(DARK_ALPHA_RATIO * fade, DARK);
				buffer.addVertex(pose, x0 + dx * s, y0 + dy * s, z0 + dz * s).setColor(color).setNormal(pose, normal).setLineWidth(width);
				buffer.addVertex(pose, x0 + dx * next, y0 + dy * next, z0 + dz * next).setColor(color).setNormal(pose, normal).setLineWidth(width);
				s = next;
			}
		}
	}

	private static int argb(float alpha, int rgb) {
		return (Mth.clamp((int) (alpha * 255), 0, 255) << 24) | rgb;
	}
}
