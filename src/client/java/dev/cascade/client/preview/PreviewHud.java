package dev.cascade.client.preview;

import dev.cascade.client.CascadeClient;
import dev.cascade.client.config.ClientConfig;
import dev.cascade.mining.Shape;
import net.minecraft.network.chat.Component;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/** Small block counter next to the crosshair, with a smooth count-up and a pop when it changes. */
public final class PreviewHud {
	private PreviewHud() {}

	private static float shown;
	private static int lastTarget;
	private static long popStartNanos;
	private static long lastFrameNanos = System.nanoTime();

	public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		long now = System.nanoTime();
		float dt = Math.min((now - lastFrameNanos) / 1e9f, 0.1f);
		lastFrameNanos = now;

		float visibility = PreviewState.visibility();
		int target = PreviewState.count();
		if (!ClientConfig.get().showCounter) return;
		renderSizeFlash(graphics, visibility);
		if (visibility <= 0.02f || target <= 0) {
			shown = 0;
			lastTarget = 0;
			return;
		}

		if (target != lastTarget) {
			lastTarget = target;
			popStartNanos = now;
		}
		// Ease the number towards the real count (frame-rate independent).
		shown += (target - shown) * (1 - (float) Math.exp(-dt * 14));
		if (Math.abs(target - shown) < 0.5f) shown = target;

		float popT = Mth.clamp((now - popStartNanos) / 1e9f / 0.22f, 0f, 1f);
		float scale = 1f + 0.25f * (1 - popT) * (1 - popT);

		Minecraft mc = Minecraft.getInstance();
		Font font = mc.font;
		String count = Integer.toString(Math.round(shown));
		Shape shape = CascadeClient.selectedShape();
		boolean capped = shape == Shape.SHAPELESS && CascadeClient.serverConfig != null
				&& target >= CascadeClient.effectiveSize(shape);
		String suffix = capped ? " max" : "";

		int cx = graphics.guiWidth() / 2 + 9;
		int cy = graphics.guiHeight() / 2 + 5;
		int alpha = Mth.clamp((int) (visibility * 255), 0, 255);

		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.scale(scale, scale);
		graphics.text(font, count, 0, 0, (alpha << 24) | 0xF2F2F2, true);
		int dim = (Math.round(alpha * 0.55f) << 24) | 0xBDBDBD;
		int textEnd = font.width(count);
		if (capped) {
			graphics.text(font, suffix, textEnd, 0, dim, true);
			textEnd += font.width(suffix);
		}
		if (shape != Shape.SHAPELESS) {
			Component label = Component.literal("  ").append(Component.translatable("cascade.shape." + shape.key()))
					.append(" · ").append(CascadeClient.sizeLabel(shape));
			graphics.text(font, label, textEnd, 0, dim, true);
		} else if (CascadeClient.sizeOf(shape) != Shape.AUTO && !capped) {
			graphics.text(font, Component.literal("  / " + CascadeClient.effectiveSize(shape)), textEnd, 0, dim, true);
		}
		pose.popMatrix();
	}

	/** After resizing with scroll: a short-lived "‹ 5 deep ›" under the crosshair. */
	private static void renderSizeFlash(GuiGraphicsExtractor graphics, float previewVisibility) {
		float t = CascadeClient.secondsSinceSizeChange();
		if (t > 1.4f) return;
		float fade = t < 1.0f ? 1f : 1f - (t - 1.0f) / 0.4f;
		float pop = Mth.clamp(1f - t / 0.18f, 0f, 1f);
		int alpha = Mth.clamp((int) (fade * 255), 0, 255);
		if (alpha < 8) return;

		Minecraft mc = Minecraft.getInstance();
		Font font = mc.font;
		Shape shape = CascadeClient.selectedShape();
		Component text = Component.literal("‹ ").append(CascadeClient.sizeLabel(shape)).append(" ›");
		Component name = Component.translatable("cascade.shape." + shape.key());

		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() / 2 + 18;
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(cx, cy);
		float s = 1f + 0.15f * pop * pop;
		pose.scale(s, s);
		int w = Math.max(font.width(text), font.width(name)) + 12;
		graphics.fill(-w / 2, -3, w / 2, 21, (Math.round(alpha * 0.55f) << 24) | 0x0A0B0E);
		graphics.centeredText(font, name, 0, 0, (Math.round(alpha * 0.6f) << 24) | 0xBDBDBD);
		graphics.centeredText(font, text, 0, 10, (alpha << 24) | 0xE8B04B);
		pose.popMatrix();
	}
}
