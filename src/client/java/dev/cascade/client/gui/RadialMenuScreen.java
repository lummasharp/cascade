package dev.cascade.client.gui;

import dev.cascade.client.CascadeClient;
import dev.cascade.client.config.ClientConfig;
import dev.cascade.mining.Shape;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * Shape picker. There is no cursor: the mouse stays captured and its movement acts like a joystick,
 * pointing at a shape. Scroll (or arrow keys) resizes the pointed shape. Click to choose;
 * E, Esc or the Cascade key closes without changing the shape.
 */
public final class RadialMenuScreen extends Screen {
	private static final Shape[] SHAPES = Shape.values();
	private static final int RADIUS = 62;
	private static final int TILE = 30;
	/** How far (in raw mouse pixels) a flick has to travel before it picks a direction. */
	private static final double FULL_DEFLECTION = 90;
	private static final double DEADZONE = 0.3;

	/** Pointer, -1..1 on each axis, built from raw mouse movement. */
	private double px, py;
	private int hovered;
	private final float[] tileHover = new float[SHAPES.length];
	private float shownPx, shownPy;
	private float pointerAngle = Float.NaN;
	private float open;
	private boolean closed;
	private long lastFrame = System.nanoTime();
	/** Bumps the size label when it changes; 0 = settled. */
	private float sizePop;
	private int sizeNudge;

	public RadialMenuScreen() {
		super(Component.translatable("cascade.radial.title"));
		hovered = CascadeClient.selectedShape().ordinal();
		tileHover[hovered] = 1;
	}

	/** Raw mouse movement since last frame, fed by {@code MouseHandlerMixin}. */
	public void onMouseDelta(double dx, double dy) {
		if (closed) return;
		px += dx / FULL_DEFLECTION;
		py += dy / FULL_DEFLECTION;
		double len = Math.sqrt(px * px + py * py);
		if (len > 1) { px /= len; py /= len; len = 1; }
		if (len > DEADZONE) {
			int next = indexForAngle(Math.atan2(py, px));
			if (next != hovered) {
				hovered = next;
				tick(1.4f + next * 0.05f, 0.15f);
			}
		}
	}

	/** Shapes sit clockwise from the top. */
	private static double angleOf(int i) {
		return -Math.PI / 2 + i * (Math.PI * 2 / SHAPES.length);
	}

	private static int indexForAngle(double angle) {
		double step = Math.PI * 2 / SHAPES.length;
		double rel = angle + Math.PI / 2 + step / 2;
		return Math.floorMod((int) Math.floor(rel / step), SHAPES.length);
	}

	// ---------------------------------------------------------------- render

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		extractBlurredBackground(g);
		g.fill(0, 0, width, height, Theme.fade(0x8C05060A, visibility()));
	}

	private float visibility() {
		return Theme.easeOutCubic(open);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		long now = System.nanoTime();
		float dt = Math.min((now - lastFrame) / 1e9f, 0.1f);
		lastFrame = now;
		open = Math.min(1, open + dt / 0.16f);
		sizePop = Math.max(0, sizePop - dt / 0.2f);

		float alpha = visibility();
		float scale = 0.92f + 0.08f * Theme.easeOutCubic(open);
		int cx = width / 2, cy = height / 2;

		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.scale(scale, scale);

		renderRing(g, alpha, dt);
		for (int i = 0; i < SHAPES.length; i++) renderTile(g, i, alpha, dt);
		renderCenter(g, alpha);

		pose.popMatrix();

		Component hint = Component.translatable("cascade.radial.hint");
		g.centeredText(font, hint, cx, cy + RADIUS + TILE / 2 + 22, Theme.fade(Theme.TEXT_MUTED, alpha));
	}

	private void renderRing(GuiGraphicsExtractor g, float alpha, float dt) {
		// Faint guide ring, plotted point by point (GUI fills are axis-aligned only).
		int ringColor = Theme.fade(0x2EFFFFFF, alpha);
		int steps = 360;
		for (int s = 0; s < steps; s++) {
			double a = s * Math.PI * 2 / steps;
			int x = (int) Math.round(Math.cos(a) * RADIUS), y = (int) Math.round(Math.sin(a) * RADIUS);
			g.fill(x, y, x + 1, y + 1, ringColor);
		}

		// Accent arc pointing at the hovered shape, sliding around the ring.
		float target = (float) angleOf(hovered);
		if (Float.isNaN(pointerAngle)) pointerAngle = target;
		float diff = Mth.wrapDegrees((float) Math.toDegrees(target - pointerAngle));
		pointerAngle += (float) Math.toRadians(diff) * (1 - (float) Math.exp(-dt * 20));
		int arcColor = Theme.fade(Theme.ACCENT, alpha);
		for (int s = -18; s <= 18; s++) {
			double a = pointerAngle + Math.toRadians(s);
			int x = (int) Math.round(Math.cos(a) * RADIUS), y = (int) Math.round(Math.sin(a) * RADIUS);
			g.fill(x - 1, y - 1, x + 1, y + 1, arcColor);
		}

		// Little "stick" dot showing where you're pointing.
		shownPx = Theme.approach(shownPx, (float) px, dt, 24);
		shownPy = Theme.approach(shownPy, (float) py, dt, 24);
		int dx = Math.round(shownPx * RADIUS * 0.45f), dy = Math.round(shownPy * RADIUS * 0.45f);
		g.fill(dx - 1, dy - 1, dx + 2, dy + 2, Theme.fade(0xB0FFFFFF, alpha));
	}

	private void renderTile(GuiGraphicsExtractor g, int i, float alpha, float dt) {
		boolean isHovered = i == hovered;
		tileHover[i] = Theme.approach(tileHover[i], isHovered ? 1 : 0, dt, 18);
		float h = tileHover[i];

		// Tiles pop in one after another.
		float stagger = Mth.clamp(open * 1.6f - i * 0.12f, 0f, 1f);
		float a = alpha * Theme.easeOutCubic(stagger);
		if (a <= 0.01f) return;

		double angle = angleOf(i);
		int tx = (int) Math.round(Math.cos(angle) * RADIUS);
		int ty = (int) Math.round(Math.sin(angle) * RADIUS);

		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(tx, ty);
		float s = 1f + 0.14f * h;
		pose.scale(s, s);

		int half = TILE / 2;
		g.fill(-half, -half, half, half, Theme.fade(Theme.mix(0xE00E0F12, 0xF01A1C21, h), a));
		g.outline(-half, -half, TILE, TILE, Theme.fade(Theme.mix(Theme.BORDER, Theme.ACCENT, h), a));

		ShapeIcon.draw(g, SHAPES[i], -10, -10, 4,
				Theme.fade(Theme.mix(Theme.TEXT_DIM, Theme.TEXT, h), a),
				Theme.fade(0x14FFFFFF, a));

		// Marker under the shape you're currently using.
		if (SHAPES[i] == CascadeClient.selectedShape()) {
			g.fill(-3, half + 3, 3, half + 5, Theme.fade(Theme.ACCENT, a));
		}
		pose.popMatrix();
	}

	private void renderCenter(GuiGraphicsExtractor g, float alpha) {
		Shape shape = SHAPES[hovered];
		Component name = Component.translatable("cascade.shape." + shape.key()).withStyle(ChatFormatting.BOLD);
		Component desc = Component.translatable("cascade.shape." + shape.key() + ".desc");
		g.centeredText(font, name, 0, -16, Theme.fade(Theme.TEXT, alpha));

		// Size, with little arrows that kick in the direction you scrolled.
		Component size = CascadeClient.sizeLabel(shape);
		int w = font.width(size);
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(0, 0);
		float s = 1f + 0.18f * sizePop * sizePop;
		pose.scale(s, s);
		g.centeredText(font, size, 0, -3, Theme.fade(Theme.ACCENT, alpha));
		int kickL = sizeNudge < 0 ? Math.round(2 * sizePop) : 0;
		int kickR = sizeNudge > 0 ? Math.round(2 * sizePop) : 0;
		int arrow = Theme.fade(Theme.ACCENT_DIM, alpha);
		g.text(font, "‹", -w / 2 - 8 - kickL, -3, arrow, false);
		g.text(font, "›", w / 2 + 4 + kickR, -3, arrow, false);
		pose.popMatrix();

		g.centeredText(font, desc, 0, 10, Theme.fade(Theme.TEXT_DIM, alpha));
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		select(hovered);
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		double amount = scrollY != 0 ? scrollY : scrollX;
		if (amount != 0) resize(amount > 0 ? 1 : -1);
		return true;
	}

	/** Grows or shrinks the pointed-at shape. Doesn't select it; clicking does. */
	private void resize(int direction) {
		if (CascadeClient.stepSize(SHAPES[hovered], direction)) {
			sizePop = 1;
			sizeNudge = direction;
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		// E (or whatever opens the inventory), Esc, or the Cascade key itself just close the menu.
		if (event.isEscape() || minecraft.options.keyInventory.matches(event) || CascadeClient.activateKey.matches(event)) {
			dismiss();
			return true;
		}
		if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD) {
			resize(1);
			return true;
		}
		if (key == GLFW.GLFW_KEY_DOWN || key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT) {
			resize(-1);
			return true;
		}
		if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + SHAPES.length) {
			select(key - GLFW.GLFW_KEY_1);
			return true;
		}
		return true; // swallow everything else so nothing leaks into the game
	}

	private void select(int index) {
		if (closed) return;
		CascadeClient.selectShape(SHAPES[index]);
		tick(1.0f, 0.35f);
		dismiss();
	}

	private void dismiss() {
		closed = true;
		minecraft.gui.setScreen(null);
	}

	private void tick(float pitch, float volume) {
		if (ClientConfig.get().uiSounds) {
			minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, volume));
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
