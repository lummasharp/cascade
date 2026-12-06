package dev.cascade.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** A small interactive control drawn at the right edge of a settings row. */
public abstract class Control {
	protected int x, y;
	public boolean enabled = true;

	public abstract int width();

	public abstract int height();

	public void setPosition(int x, int y) {
		this.x = x;
		this.y = y;
	}

	public boolean isMouseOver(double mx, double my) {
		return mx >= x && mx < x + width() && my >= y && my < y + height();
	}

	public abstract void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY, float dt, float alpha);

	/** @return true if the click changed something (plays a click sound). */
	public boolean mouseClicked(double mx, double my) {
		return false;
	}

	public void mouseDragged(double mx, double my) {}

	public void mouseReleased() {}

	/** @return true if consumed. */
	public boolean mouseScrolled(double amount, boolean fine) {
		return false;
	}
}
