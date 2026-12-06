package dev.cascade.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** A row of options with a highlight that slides to the selected one. */
public final class Segmented extends Control {
	private final Component[] options;
	private final IntSupplier getter;
	private final IntConsumer setter;
	private final int segmentWidth;
	private float highlight;

	public Segmented(Font font, Component[] options, IntSupplier getter, IntConsumer setter) {
		this.options = options;
		this.getter = getter;
		this.setter = setter;
		int widest = 0;
		for (Component c : options) widest = Math.max(widest, font.width(c));
		this.segmentWidth = widest + 10;
		this.highlight = getter.getAsInt();
	}

	@Override public int width() { return segmentWidth * options.length; }
	@Override public int height() { return 14; }

	@Override
	public void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY, float dt, float alpha) {
		int selected = getter.getAsInt();
		highlight = Theme.approach(highlight, selected, dt, 16);

		g.fill(x, y, x + width(), y + height(), Theme.fade(Theme.TRACK, alpha));
		int hx = x + Math.round(highlight * segmentWidth);
		g.fill(hx + 1, y + 1, hx + segmentWidth - 1, y + height() - 1, Theme.fade(Theme.ACCENT, alpha));

		for (int i = 0; i < options.length; i++) {
			int sx = x + i * segmentWidth;
			boolean hover = enabled && mouseX >= sx && mouseX < sx + segmentWidth && isMouseOver(mouseX, mouseY);
			float closeness = 1 - Math.min(1, Math.abs(highlight - i));
			int color = Theme.mix(hover ? Theme.TEXT : Theme.TEXT_DIM, 0xFF16130C, closeness);
			int tw = font.width(options[i]);
			g.text(font, options[i], sx + (segmentWidth - tw) / 2, y + 3, Theme.fade(color, alpha), false);
		}
	}

	@Override
	public boolean mouseClicked(double mx, double my) {
		if (!enabled) return false;
		int index = (int) ((mx - x) / segmentWidth);
		if (index < 0 || index >= options.length || index == getter.getAsInt()) return false;
		setter.accept(index);
		return true;
	}

	@Override
	public boolean mouseScrolled(double amount, boolean fine) {
		if (!enabled) return false;
		int next = Math.floorMod(getter.getAsInt() + (amount > 0 ? -1 : 1), options.length);
		setter.accept(next);
		return true;
	}
}
