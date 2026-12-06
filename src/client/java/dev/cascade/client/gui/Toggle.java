package dev.cascade.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A pill switch whose knob slides and whose track warms to the accent color. */
public final class Toggle extends Control {
	private final BooleanSupplier getter;
	private final Consumer<Boolean> setter;
	private float knob;

	public Toggle(BooleanSupplier getter, Consumer<Boolean> setter) {
		this.getter = getter;
		this.setter = setter;
		this.knob = getter.getAsBoolean() ? 1 : 0;
	}

	@Override public int width() { return 24; }
	@Override public int height() { return 12; }

	@Override
	public void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY, float dt, float alpha) {
		knob = Theme.approach(knob, getter.getAsBoolean() ? 1 : 0, dt, 18);
		boolean hover = enabled && isMouseOver(mouseX, mouseY);

		int track = Theme.mix(Theme.TRACK, Theme.ACCENT, knob);
		if (hover) track = Theme.mix(track, 0xFFFFFFFF, 0.12f);
		// Rounded pill: body plus trimmed end columns.
		g.fill(x + 1, y, x + 23, y + 12, Theme.fade(track, alpha));
		g.fill(x, y + 1, x + 24, y + 11, Theme.fade(track, alpha));

		int kx = x + 2 + Math.round(knob * 12);
		g.fill(kx + 1, y + 2, kx + 9, y + 10, Theme.fade(Theme.KNOB, alpha));
		g.fill(kx, y + 3, kx + 10, y + 9, Theme.fade(Theme.KNOB, alpha));
	}

	@Override
	public boolean mouseClicked(double mx, double my) {
		if (!enabled) return false;
		setter.accept(!getter.getAsBoolean());
		return true;
	}
}
