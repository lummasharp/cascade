package dev.cascade.client.gui;

import dev.cascade.mining.Shape;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Tiny 5x5 pixel diagrams of each mining shape. */
public final class ShapeIcon {
	private ShapeIcon() {}

	private static String[] pattern(Shape shape) {
		return switch (shape) {
			case SHAPELESS -> new String[]{
					".##..",
					"####.",
					".###.",
					"..###",
					"...#."};
			case TUNNEL_3X3 -> new String[]{
					".....",
					".###.",
					".###.",
					".###.",
					"....."};
			case TUNNEL_1X2 -> new String[]{
					".....",
					"..#..",
					"..#..",
					".....",
					"....."};
			case STAIRCASE -> new String[]{
					"#....",
					"##...",
					".##..",
					"..##.",
					"...##"};
			case FLAT -> new String[]{
					".....",
					".....",
					"#####",
					".....",
					"....."};
		};
	}

	/** Draws the icon with its top-left at (x, y); each cell is {@code cell} pixels with a 1px gap. */
	public static void draw(GuiGraphicsExtractor g, Shape shape, int x, int y, int cell, int on, int off) {
		String[] rows = pattern(shape);
		for (int r = 0; r < 5; r++) {
			for (int c = 0; c < 5; c++) {
				int px = x + c * cell, py = y + r * cell;
				g.fill(px, py, px + cell - 1, py + cell - 1, rows[r].charAt(c) == '#' ? on : off);
			}
		}
	}
}
