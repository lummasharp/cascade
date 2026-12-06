package dev.cascade.client.gui;

import net.minecraft.util.Mth;

/** Colors and small animation helpers shared by the settings UI. One accent, everything else neutral. */
public final class Theme {
	private Theme() {}

	public static final int PANEL = 0xF00E0F12;
	public static final int SIDEBAR = 0x0CFFFFFF;
	public static final int CARD = 0xFF08090B;
	public static final int BORDER = 0x26FFFFFF;
	public static final int BORDER_STRONG = 0x40FFFFFF;
	public static final int HOVER = 0x0FFFFFFF;

	public static final int TEXT = 0xFFEDEDED;
	public static final int TEXT_DIM = 0xFF8C9199;
	public static final int TEXT_MUTED = 0xFF5C6168;

	public static final int ACCENT = 0xFFE8B04B;
	public static final int ACCENT_DIM = 0xFF6B5428;
	public static final int TRACK = 0xFF2A2D33;
	public static final int KNOB = 0xFFF2F2F2;
	public static final int DANGER = 0xFFE06C5B;

	/** Multiplies a color's alpha by {@code alpha} (0..1). */
	public static int fade(int argb, float alpha) {
		int a = (argb >>> 24) & 0xFF;
		return (Mth.clamp(Math.round(a * alpha), 0, 255) << 24) | (argb & 0xFFFFFF);
	}

	/** Linear blend between two ARGB colors. */
	public static int mix(int from, int to, float t) {
		t = Mth.clamp(t, 0f, 1f);
		int a = (int) Mth.lerp(t, (from >>> 24) & 0xFF, (to >>> 24) & 0xFF);
		int r = (int) Mth.lerp(t, (from >> 16) & 0xFF, (to >> 16) & 0xFF);
		int g = (int) Mth.lerp(t, (from >> 8) & 0xFF, (to >> 8) & 0xFF);
		int b = (int) Mth.lerp(t, from & 0xFF, to & 0xFF);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	/** Frame-rate independent exponential approach: moves {@code current} toward {@code target}. */
	public static float approach(float current, float target, float dt, float speed) {
		float next = current + (target - current) * (1 - (float) Math.exp(-dt * speed));
		return Math.abs(target - next) < 0.001f ? target : next;
	}

	public static float easeOutCubic(float t) {
		t = Mth.clamp(t, 0f, 1f);
		float u = 1 - t;
		return 1 - u * u * u;
	}
}
