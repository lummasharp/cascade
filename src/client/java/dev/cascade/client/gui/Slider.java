package dev.cascade.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;

/**
 * A thin track with an accent fill and a square knob that glides to the value.
 * Click or drag to set, scroll to nudge (hold Shift for fine steps).
 * Optionally logarithmic, for ranges like 1..1024 blocks.
 */
public final class Slider extends Control {
	private static final int TRACK_WIDTH = 72;
	private static final int VALUE_WIDTH = 40;

	private final double min, max, step;
	private final boolean logarithmic;
	private final DoubleSupplier getter;
	private final DoubleConsumer setter;
	private final DoubleFunction<String> format;
	private boolean dragging;
	private float shown;

	public Slider(double min, double max, double step, boolean logarithmic,
			DoubleSupplier getter, DoubleConsumer setter, DoubleFunction<String> format) {
		this.min = min;
		this.max = max;
		this.step = step;
		this.logarithmic = logarithmic;
		this.getter = getter;
		this.setter = setter;
		this.format = format;
		this.shown = (float) toFraction(getter.getAsDouble());
	}

	@Override public int width() { return TRACK_WIDTH + 6 + VALUE_WIDTH; }
	@Override public int height() { return 12; }

	@Override
	public void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY, float dt, float alpha) {
		double value = getter.getAsDouble();
		shown = dragging ? (float) toFraction(value) : Theme.approach(shown, (float) toFraction(value), dt, 20);
		boolean hover = enabled && (dragging || isMouseOver(mouseX, mouseY));

		int ty = y + 5;
		int fillTo = x + Math.round(shown * TRACK_WIDTH);
		g.fill(x, ty, x + TRACK_WIDTH, ty + 2, Theme.fade(Theme.TRACK, alpha));
		g.fill(x, ty, fillTo, ty + 2, Theme.fade(hover ? Theme.ACCENT : Theme.mix(Theme.ACCENT, Theme.TRACK, 0.25f), alpha));

		int knobSize = hover ? 8 : 6;
		int kx = fillTo - knobSize / 2;
		int ky = y + 6 - knobSize / 2;
		g.fill(kx, ky, kx + knobSize, ky + knobSize, Theme.fade(Theme.KNOB, alpha));

		String text = format.apply(value);
		int tw = font.width(text);
		g.text(font, text, x + width() - tw, y + 2, Theme.fade(hover ? Theme.TEXT : Theme.TEXT_DIM, alpha), false);
	}

	@Override
	public boolean isMouseOver(double mx, double my) {
		return mx >= x - 4 && mx < x + TRACK_WIDTH + 4 && my >= y - 2 && my < y + height() + 2;
	}

	@Override
	public boolean mouseClicked(double mx, double my) {
		if (!enabled) return false;
		dragging = true;
		mouseDragged(mx, my);
		return false; // no click sound while dragging; we tick instead
	}

	@Override
	public void mouseDragged(double mx, double my) {
		if (!dragging) return;
		double fraction = Mth.clamp((mx - x) / TRACK_WIDTH, 0, 1);
		set(fromFraction(fraction));
	}

	@Override
	public void mouseReleased() {
		dragging = false;
	}

	@Override
	public boolean mouseScrolled(double amount, boolean fine) {
		if (!enabled) return false;
		double delta = Math.signum(amount) * step * (fine ? 1 : (logarithmic ? Math.max(1, Math.round(getter.getAsDouble() * 0.1 / step)) : 5));
		if (fine && logarithmic) delta = Math.signum(amount) * step;
		set(getter.getAsDouble() + delta);
		return true;
	}

	private void set(double raw) {
		double snapped = Math.round(raw / step) * step;
		setter.accept(Mth.clamp(snapped, min, max));
	}

	private double toFraction(double value) {
		value = Mth.clamp(value, min, max);
		if (logarithmic) return Math.log(value / min) / Math.log(max / min);
		return (value - min) / (max - min);
	}

	private double fromFraction(double fraction) {
		if (logarithmic) return min * Math.pow(max / min, fraction);
		return min + fraction * (max - min);
	}
}
