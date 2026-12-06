package dev.cascade.client.gui;

import dev.cascade.client.config.ClientConfig;
import dev.cascade.config.CascadeConfig;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

import java.util.ArrayDeque;
import java.util.Random;

/**
 * A tiny top-down slice of a cave wall with an ore vein, drawn in pixels, that mines itself on a loop
 * using the settings being edited: diagonal links, ore variants, the block cap, range, wave speed and
 * the outline style all show up live.
 */
public final class VeinPreview {
	private static final int CELL = 6;
	private static final int STONE = 0, ORE = 1, DEEP_ORE = 2;

	private static final float SHOW_SECONDS = 1.4f;
	private static final float HOLD_SECONDS = 0.7f;
	private static final float RESTORE_SECONDS = 0.35f;

	private int cols, rows;
	private int[] cells = new int[0];
	private int[] shade = new int[0];
	private int originX, originY;

	// Current selection (recomputed when settings change).
	private boolean[] selected = new boolean[0];
	private float[] distance = new float[0];
	private float maxDistance;
	private int count;
	private long selectionKey = Long.MIN_VALUE;

	private float phaseTime;
	private final long start = System.nanoTime();

	/** Builds the wall for the given size; cheap, only redone when the card size changes. */
	private void ensureLayout(int width, int height) {
		int c = Math.max(8, width / CELL), r = Math.max(5, height / CELL);
		if (c == cols && r == rows) return;
		cols = c;
		rows = r;
		cells = new int[c * r];
		shade = new int[c * r];
		Random random = new Random(1337);
		for (int i = 0; i < shade.length; i++) shade[i] = random.nextInt(3);

		// A random walk carves the vein; some steps are diagonal so "connect diagonals" visibly matters.
		originX = c / 2 - 4;
		originY = r / 2;
		int x = originX, y = originY;
		for (int i = 0; i < 70; i++) {
			if (x >= 1 && y >= 1 && x < c - 1 && y < r - 1) cells[y * c + x] = x > originX + 5 ? DEEP_ORE : ORE;
			int dir = random.nextInt(10);
			if (dir < 3) x++;
			else if (dir < 4) x--;
			else if (dir < 6) y += random.nextBoolean() ? 1 : -1;
			else { x += random.nextBoolean() ? 1 : -1; y += random.nextBoolean() ? 1 : -1; }
			x = Mth.clamp(x, 1, c - 2);
			y = Mth.clamp(y, 1, r - 2);
		}
		cells[originY * c + originX] = ORE;
		selectionKey = Long.MIN_VALUE;
	}

	private void ensureSelection(CascadeConfig cfg) {
		long key = cfg.maxBlocks * 31L + cfg.maxRange;
		key = key * 31 + (cfg.connectDiagonals ? 1 : 0);
		key = key * 31 + (cfg.mergeOreVariants ? 1 : 0);
		key = key * 31 + cols * 1000L + rows;
		if (key == selectionKey) return;
		selectionKey = key;
		phaseTime = 0; // replay from the top so the change is visible

		selected = new boolean[cells.length];
		distance = new float[cells.length];
		maxDistance = 1;
		int origin = originY * cols + originX;
		selected[origin] = true;
		count = 1;
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		queue.add(new int[]{originX, originY});
		while (!queue.isEmpty() && count < cfg.maxBlocks) {
			int[] cur = queue.poll();
			for (int dx = -1; dx <= 1 && count < cfg.maxBlocks; dx++) {
				for (int dy = -1; dy <= 1 && count < cfg.maxBlocks; dy++) {
					if (dx == 0 && dy == 0) continue;
					if (!cfg.connectDiagonals && dx != 0 && dy != 0) continue;
					int nx = cur[0] + dx, ny = cur[1] + dy;
					if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) continue;
					if (Math.abs(nx - originX) > cfg.maxRange || Math.abs(ny - originY) > cfg.maxRange) continue;
					int i = ny * cols + nx;
					if (selected[i] || !matches(cells[origin], cells[i], cfg.mergeOreVariants)) continue;
					selected[i] = true;
					float d = Mth.sqrt((nx - originX) * (nx - originX) + (ny - originY) * (ny - originY));
					distance[i] = d;
					maxDistance = Math.max(maxDistance, d);
					count++;
					queue.add(new int[]{nx, ny});
				}
			}
		}
	}

	private static boolean matches(int origin, int other, boolean merge) {
		if (other == STONE) return false;
		return origin == other || merge;
	}

	public int count() {
		return count;
	}

	/** Seconds the wave takes to cross the selection with these settings. */
	public float waveSeconds(CascadeConfig cfg) {
		return cfg.waveBreaking ? maxDistance / (cfg.waveSpeed * 20f) : 0f;
	}

	public void render(GuiGraphicsExtractor g, Font font, int x, int y, int width, int height,
			CascadeConfig cfg, ClientConfig style, float dt, float alpha, String caption) {
		ensureLayout(width, height);
		ensureSelection(cfg);

		int gridW = cols * CELL, gridH = rows * CELL;
		int gx = x + (width - gridW) / 2, gy = y + (height - gridH) / 2;

		// Phase machine: show outline -> wave breaks it -> hold -> restore.
		float breakSeconds = Math.max(0.05f, waveSeconds(cfg));
		float cycle = SHOW_SECONDS + breakSeconds + HOLD_SECONDS + RESTORE_SECONDS;
		phaseTime = (phaseTime + dt) % cycle;
		float t = phaseTime;
		float waveFront = -1;       // distance broken so far; -1 = nothing broken
		float restore = 0;          // 0..1 fade-back of broken cells
		if (t >= SHOW_SECONDS) {
			float bt = t - SHOW_SECONDS;
			waveFront = cfg.waveBreaking ? bt * cfg.waveSpeed * 20f : Float.MAX_VALUE;
			if (bt >= breakSeconds + HOLD_SECONDS) {
				restore = (bt - breakSeconds - HOLD_SECONDS) / RESTORE_SECONDS;
			}
		}
		float reveal = Math.min(t, SHOW_SECONDS) * 40f; // outline reveal, blocks/s like in-game

		// Cells.
		for (int cy = 0; cy < rows; cy++) {
			for (int cx = 0; cx < cols; cx++) {
				int i = cy * cols + cx;
				int px = gx + cx * CELL, py = gy + cy * CELL;
				boolean broken = selected[i] && waveFront >= 0 && distance[i] <= waveFront;
				drawCell(g, px, py, cells[i], shade[i], alpha);
				if (broken) {
					float hole = 1 - Theme.easeOutCubic(restore);
					g.fill(px, py, px + CELL, py + CELL, Theme.fade(0xFF050506, alpha * hole * 0.92f));
					// A short white flash as the wave front passes.
					float since = (waveFront - distance[i]) / Math.max(0.01f, cfg.waveSpeed * 20f);
					if (cfg.waveBreaking && since < 0.12f && restore == 0) {
						g.fill(px, py, px + CELL, py + CELL, Theme.fade(0xFFFFFFFF, alpha * (1 - since / 0.12f) * 0.55f));
					}
				}
			}
		}

		// Marching-ants outline around the selected cells that are still standing.
		float outlineAlpha = alpha * style.outlineOpacity * (restore > 0 ? 0 : 1);
		if (outlineAlpha > 0.01f) {
			float time = (System.nanoTime() - start) / 1e9f;
			float dashPx = Math.max(1f, style.dashLength * CELL * 2f);
			float offset = time * style.crawlSpeed * CELL * 2f;
			int thick = style.outlineWidth >= 2f ? 2 : 1;
			for (int cy = 0; cy < rows; cy++) {
				for (int cx = 0; cx < cols; cx++) {
					if (!standing(cx, cy, waveFront)) continue;
					float d = distance[cy * cols + cx];
					float fadeIn = Mth.clamp((reveal - d) / 2f, 0f, 1f);
					if (fadeIn <= 0) continue;
					int px = gx + cx * CELL, py = gy + cy * CELL;
					float a = outlineAlpha * fadeIn;
					if (!standing(cx, cy - 1, waveFront)) antsH(g, px, py, a, dashPx, offset, thick);
					if (!standing(cx, cy + 1, waveFront)) antsH(g, px, py + CELL - thick, a, dashPx, offset, thick);
					if (!standing(cx - 1, cy, waveFront)) antsV(g, px, py, a, dashPx, offset, thick);
					if (!standing(cx + 1, cy, waveFront)) antsV(g, px + CELL - thick, py, a, dashPx, offset, thick);
				}
			}
		}

		// Soft vignette on the card edges so the grid sits "inside" it.
		g.fillGradient(x, y, x + width, y + 10, Theme.fade(0xC0000000, alpha), 0);
		g.fillGradient(x, y + height - 10, x + width, y + height, 0, Theme.fade(0xC0000000, alpha));

		// Caption, bottom-left.
		g.text(font, caption, x + 6, y + height - 12, Theme.fade(Theme.TEXT, alpha), true);
	}

	private boolean standing(int cx, int cy, float waveFront) {
		if (cx < 0 || cy < 0 || cx >= cols || cy >= rows) return false;
		int i = cy * cols + cx;
		return selected[i] && !(waveFront >= 0 && distance[i] <= waveFront);
	}

	private static void drawCell(GuiGraphicsExtractor g, int px, int py, int type, int shade, float alpha) {
		int base = switch (type) {
			case DEEP_ORE -> 0xFF2B2C31;
			default -> switch (shade) { case 0 -> 0xFF3B3E43; case 1 -> 0xFF35383C; default -> 0xFF414448; };
		};
		g.fill(px, py, px + CELL, py + CELL, Theme.fade(base, alpha));
		if (type != STONE) {
			int spot = Theme.fade(0xFFD7B08F, alpha);
			int spotDark = Theme.fade(0xFFA8826A, alpha);
			int o = shade; // vary the speckle layout a little per cell
			g.fill(px + 1 + o, py + 1, px + 3 + o, py + 2, spot);
			g.fill(px + 3 - o / 2, py + 3, px + 5 - o / 2, py + 5, spotDark);
			g.fill(px + 1, py + 4 - o, px + 2, py + 5 - o, spot);
		}
	}

	private static void antsH(GuiGraphicsExtractor g, int px, int py, float alpha, float dashPx, float offset, int thick) {
		for (int i = 0; i < CELL; i++) {
			int color = antColor(px + i + py, dashPx, offset, alpha);
			g.fill(px + i, py, px + i + 1, py + thick, color);
		}
	}

	private static void antsV(GuiGraphicsExtractor g, int px, int py, float alpha, float dashPx, float offset, int thick) {
		for (int i = 0; i < CELL; i++) {
			int color = antColor(px + py + i, dashPx, offset, alpha);
			g.fill(px, py + i, px + thick, py + i + 1, color);
		}
	}

	/** Same trick as in-world: the dash phase follows x + y, so dashes flow around corners. */
	private static int antColor(int along, float dashPx, float offset, float alpha) {
		boolean light = (Mth.floor((along - offset) / dashPx) & 1) == 0;
		return light ? Theme.fade(0xFFF2F2F2, alpha) : Theme.fade(0xFF141414, alpha * 0.8f);
	}
}
