package dev.cascade.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cascade.Cascade;
import dev.cascade.client.config.ClientConfig;
import dev.cascade.client.gui.CascadeSettingsScreen;
import dev.cascade.client.gui.RadialMenuScreen;
import dev.cascade.mining.Shape;
import dev.cascade.config.CascadeConfig;
import dev.cascade.client.preview.PreviewHud;
import dev.cascade.client.preview.PreviewRenderer;
import dev.cascade.client.preview.PreviewState;
import dev.cascade.net.ConfigSyncPayload;
import dev.cascade.net.KeyStatePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.client.player.ClientHotbarScrollEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

public final class CascadeClient implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Cascade.id("cascade"));

	public static KeyMapping activateKey;
	public static KeyMapping settingsKey;

	/** Config sent by the server; null when the server doesn't have Cascade. */
	public static @Nullable CascadeConfig serverConfig;
	/** Whether the server lets us change its config (operator / world owner). */
	public static boolean canEditServerConfig;

	private static boolean lastSentHeld;

	/** A press shorter than this, without breaking anything, counts as a tap and opens the menu. */
	private static final long TAP_NANOS = 250_000_000L;
	/** Don't flash the preview for a quick tap; show it once the key has been held this long. */
	private static final long PREVIEW_DELAY_NANOS = 110_000_000L;

	private static boolean holding;
	private static long pressStart;
	private static boolean actedDuringHold;
	/** When the size was last changed, for the HUD flash. */
	private static long sizeChangedNanos;
	/** Limits to assume before the server has told us its own. */
	private static final CascadeConfig DEFAULT_LIMITS = new CascadeConfig();

	@Override
	public void onInitializeClient() {
		ClientConfig.load();
		activateKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.cascade.activate", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, CATEGORY));
		settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.cascade.settings", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY));

		ClientPlayNetworking.registerGlobalReceiver(ConfigSyncPayload.TYPE,
				(payload, ctx) -> {
					serverConfig = CascadeConfig.fromJson(payload.json());
					canEditServerConfig = payload.canEdit();
				});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			serverConfig = null;
			canEditServerConfig = false;
			lastSentHeld = false;
			holding = false;
			PreviewState.reset();
		});

		// Breaking something while holding the key means it was a hold, not a tap.
		ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
			if (holding) actedDuringHold = true;
		});

		LevelRenderEvents.COLLECT_SUBMITS.register(PreviewRenderer::submit);
		// Hide vanilla's thin outline while our preview is showing.
		LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((ctx, state) -> !PreviewState.isActive());
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Cascade.id("counter"), PreviewHud::extract);

		// Hold the Cascade key and scroll: resize the current shape instead of switching hotbar slots.
		ClientHotbarScrollEvents.ALLOW.register((inventory, from, to, scrollX, scrollY) -> {
			if (!holding) return true;
			double amount = scrollY != 0 ? scrollY : scrollX;
			actedDuringHold = true; // scrolling isn't a tap, so releasing won't open the menu
			if (amount != 0) stepSize(selectedShape(), amount > 0 ? 1 : -1);
			return false;
		});

		ClientTickEvents.END_CLIENT_TICK.register(CascadeClient::tick);
	}

	private static void tick(Minecraft client) {
		if (client.player == null) return;
		while (settingsKey.consumeClick()) {
			if (client.gui.screen() == null) client.gui.setScreen(new CascadeSettingsScreen(null));
		}

		long now = System.nanoTime();
		boolean pressed = false;
		while (activateKey.consumeClick()) pressed = true; // catches taps shorter than a tick
		// Release the key logically when a screen (inventory, chat...) is open.
		boolean down = activateKey.isDown() && client.gui.screen() == null;

		if ((pressed || down) && !holding && client.gui.screen() == null) {
			holding = true;
			pressStart = now;
			actedDuringHold = false;
		}
		if (holding && (client.options.keyAttack.isDown() || client.options.keyUse.isDown())) actedDuringHold = true;
		if (holding && !down) {
			holding = false;
			boolean tap = now - pressStart < TAP_NANOS && !actedDuringHold;
			if (tap && client.gui.screen() == null) client.gui.setScreen(new RadialMenuScreen());
		}

		sendState(down);
		PreviewState.tick(client, down && now - pressStart >= PREVIEW_DELAY_NANOS, serverConfig, selectedShape(), selectedSize());
	}

	private static void sendState(boolean held) {
		if (held != lastSentHeld && ClientPlayNetworking.canSend(KeyStatePayload.TYPE)) {
			ClientPlayNetworking.send(new KeyStatePayload(held, selectedShape().ordinal(), selectedSize()));
			lastSentHeld = held;
		}
	}

	public static Shape selectedShape() {
		return Shape.byId(ClientConfig.get().shape);
	}

	public static void selectShape(Shape shape) {
		ClientConfig.get().shape = shape.ordinal();
		ClientConfig.save();
		if (ClientPlayNetworking.canSend(KeyStatePayload.TYPE)) {
			ClientPlayNetworking.send(new KeyStatePayload(lastSentHeld, shape.ordinal(), sizeOf(shape)));
		}
	}

	// ---------------------------------------------------------------- size

	/** The server's limits, or the defaults before it has sent them. */
	public static CascadeConfig limits() {
		return serverConfig != null ? serverConfig : DEFAULT_LIMITS;
	}

	public static int selectedSize() {
		return sizeOf(selectedShape());
	}

	/** The stored size for a shape; {@link Shape#AUTO} means as big as allowed. */
	public static int sizeOf(Shape shape) {
		return ClientConfig.get().shapeSizes[shape.ordinal()];
	}

	/** The size the server will actually use for this shape. */
	public static int effectiveSize(Shape shape) {
		CascadeConfig l = limits();
		return shape.effectiveSize(sizeOf(shape), l.maxBlocks, l.maxRange);
	}

	/** One notch bigger (+1) or smaller (-1). Returns false if nothing changed. */
	public static boolean stepSize(Shape shape, int direction) {
		CascadeConfig l = limits();
		int current = sizeOf(shape);
		int next = shape.stepSize(current, direction, l.maxBlocks, l.maxRange);
		if (next == current) return false;
		ClientConfig.get().shapeSizes[shape.ordinal()] = next;
		ClientConfig.save();
		sizeChangedNanos = System.nanoTime();
		if (shape == selectedShape() && ClientPlayNetworking.canSend(KeyStatePayload.TYPE)) {
			ClientPlayNetworking.send(new KeyStatePayload(lastSentHeld, shape.ordinal(), next));
		}
		Minecraft mc = Minecraft.getInstance();
		if (ClientConfig.get().uiSounds) {
			float pitch = next == Shape.AUTO ? 1.6f : 0.9f + 0.6f * Math.min(1f, effectiveSize(shape) / (float) shape.autoSize(l.maxBlocks, l.maxRange));
			mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.18f));
		}
		return true;
	}

	/** Seconds since the size was last changed (large if never). */
	public static float secondsSinceSizeChange() {
		return sizeChangedNanos == 0 ? 999f : (System.nanoTime() - sizeChangedNanos) / 1e9f;
	}

	/** "5 deep", "7×7", "32 blocks"... */
	public static Component sizeLabel(Shape shape) {
		int n = effectiveSize(shape);
		Component amount = switch (shape) {
			case SHAPELESS -> Component.translatable("cascade.size.blocks", n);
			case TUNNEL_3X3, TUNNEL_1X2 -> Component.translatable("cascade.size.deep", n);
			case STAIRCASE -> Component.translatable("cascade.size.steps", n);
			case FLAT -> Component.translatable("cascade.size.square", 2 * n + 1, 2 * n + 1);
		};
		return sizeOf(shape) == Shape.AUTO ? Component.translatable("cascade.size.auto", amount) : amount;
	}
}
