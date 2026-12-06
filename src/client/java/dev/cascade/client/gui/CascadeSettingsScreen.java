package dev.cascade.client.gui;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.cascade.client.CascadeClient;
import dev.cascade.client.config.ClientConfig;
import dev.cascade.config.CascadeConfig;
import dev.cascade.net.ConfigUpdatePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Cascade's settings: a sidebar of categories, animated controls, and a live preview card that
 * re-runs the vein with whatever you're editing.
 */
public final class CascadeSettingsScreen extends Screen {
	private static final int SIDEBAR_W = 116;
	private static final int ROW_H = 30;
	private static final int CATEGORY_H = 22;
	private static final int PREVIEW_H = 70;

	/** Where the server half of the settings comes from and goes to. */
	private enum Mode { REMOTE_EDIT, REMOTE_READONLY, NO_SERVER_MOD, LOCAL }

	private enum Scope { SERVER, CLIENT }

	private record Category(String key, ItemStack icon) {}

	private final class Row {
		final Category category;
		final String key;
		final Scope scope;
		final Control control;
		final Supplier<Object> value;
		final Object initial;
		final Runnable reset;
		final BooleanSupplier relevant;
		float hover;

		Row(Category category, String key, Scope scope, Control control, Supplier<Object> value, Runnable reset, BooleanSupplier relevant) {
			this.category = category;
			this.key = key;
			this.scope = scope;
			this.control = control;
			this.value = value;
			this.initial = value.get();
			this.reset = reset;
			this.relevant = relevant;
		}

		boolean editable() {
			return scope == Scope.CLIENT || mode == Mode.REMOTE_EDIT || mode == Mode.LOCAL;
		}

		boolean dirty() {
			return !Objects.equals(initial, value.get());
		}
	}

	private final @Nullable Screen parent;
	private final Mode mode;
	private final CascadeConfig server;
	private final ClientConfig client;
	private final CascadeConfig serverDefaults = new CascadeConfig();
	private final ClientConfig clientDefaults = new ClientConfig();

	private final List<Category> categories = new ArrayList<>();
	private final List<Row> rows = new ArrayList<>();
	private final VeinPreview preview = new VeinPreview();

	private int selected;
	private float sidebarHighlight;
	private float categorySwitch = 1;
	private float openProgress;
	private float scroll, scrollTarget;
	private long lastFrame = System.nanoTime();
	private @Nullable Row dragging;

	// Layout, recomputed each frame from the window size.
	private int px, py, pw, ph, contentX, contentW, rowsTop, rowsBottom;

	public CascadeSettingsScreen(@Nullable Screen parent) {
		super(Component.translatable("cascade.settings.title"));
		this.parent = parent;

		CascadeConfig synced = CascadeClient.serverConfig;
		boolean inWorld = net.minecraft.client.Minecraft.getInstance().level != null;
		if (!inWorld) {
			mode = Mode.LOCAL; // main menu: edit the config file singleplayer worlds use
			server = CascadeConfig.get().copy();
		} else if (synced == null) {
			mode = Mode.NO_SERVER_MOD;
			server = new CascadeConfig();
		} else {
			mode = CascadeClient.canEditServerConfig ? Mode.REMOTE_EDIT : Mode.REMOTE_READONLY;
			server = synced.copy();
		}
		client = ClientConfig.get().copy();
	}

	@Override
	protected void init() {
		if (!rows.isEmpty()) return; // keep state across window resizes
		buildRows();
	}

	// ---------------------------------------------------------------- rows

	private void buildRows() {
		Category mining = category("mining", Items.IRON_PICKAXE);
		Category tools = category("tools", Items.ANVIL);
		Category costs = category("costs", Items.COOKED_BEEF);
		Category wave = category("wave", Items.ECHO_SHARD);
		Category drops = category("drops", Items.HOPPER);
		Category visuals = category("visuals", Items.SPYGLASS);

		slider(mining, "max_blocks", Scope.SERVER, 1, 1024, 1, true,
				() -> server.maxBlocks, v -> server.maxBlocks = (int) v, () -> server.maxBlocks = serverDefaults.maxBlocks,
				v -> Integer.toString((int) v), () -> true);
		slider(mining, "max_range", Scope.SERVER, 1, 64, 1, false,
				() -> server.maxRange, v -> server.maxRange = (int) v, () -> server.maxRange = serverDefaults.maxRange,
				v -> (int) v + "m", () -> true);
		toggle(mining, "diagonals", Scope.SERVER, () -> server.connectDiagonals, v -> server.connectDiagonals = v,
				() -> server.connectDiagonals = serverDefaults.connectDiagonals, () -> true);
		toggle(mining, "ore_variants", Scope.SERVER, () -> server.mergeOreVariants, v -> server.mergeOreVariants = v,
				() -> server.mergeOreVariants = serverDefaults.mergeOreVariants, () -> true);

		toggle(tools, "correct_tool", Scope.SERVER, () -> server.requireCorrectTool, v -> server.requireCorrectTool = v,
				() -> server.requireCorrectTool = serverDefaults.requireCorrectTool, () -> true);
		toggle(tools, "protect_tool", Scope.SERVER, () -> server.protectTool, v -> server.protectTool = v,
				() -> server.protectTool = serverDefaults.protectTool, () -> true);

		Component[] costNames = new Component[CascadeConfig.CostMode.values().length];
		for (CascadeConfig.CostMode m : CascadeConfig.CostMode.values()) {
			costNames[m.ordinal()] = Component.translatable("cascade.settings.cost." + m.name().toLowerCase(Locale.ROOT));
		}
		Segmented costMode = new Segmented(font, costNames, () -> server.costMode.ordinal(),
				i -> server.costMode = CascadeConfig.CostMode.values()[i]);
		add(costs, "cost_mode", Scope.SERVER, costMode, () -> server.costMode,
				() -> server.costMode = serverDefaults.costMode, () -> true);
		slider(costs, "hunger_per_block", Scope.SERVER, 0, 4, 0.05, false,
				() -> server.hungerPerBlock, v -> server.hungerPerBlock = (float) v, () -> server.hungerPerBlock = serverDefaults.hungerPerBlock,
				v -> String.format(Locale.ROOT, "%.2f", v), server::usesHunger);
		slider(costs, "min_food", Scope.SERVER, 0, 20, 1, false,
				() -> server.minFoodLevel, v -> server.minFoodLevel = (int) v, () -> server.minFoodLevel = serverDefaults.minFoodLevel,
				v -> (int) v + "/20", server::usesHunger);
		slider(costs, "xp_per_block", Scope.SERVER, 0, 10, 1, false,
				() -> server.xpPerBlock, v -> server.xpPerBlock = (int) v, () -> server.xpPerBlock = serverDefaults.xpPerBlock,
				v -> (int) v + " xp", server::usesXp);
		toggle(costs, "creative_free", Scope.SERVER, () -> server.creativeIgnoresCosts, v -> server.creativeIgnoresCosts = v,
				() -> server.creativeIgnoresCosts = serverDefaults.creativeIgnoresCosts, () -> server.costMode != CascadeConfig.CostMode.NONE);

		toggle(wave, "wave_breaking", Scope.SERVER, () -> server.waveBreaking, v -> server.waveBreaking = v,
				() -> server.waveBreaking = serverDefaults.waveBreaking, () -> true);
		slider(wave, "wave_speed", Scope.SERVER, 0.25, 8, 0.25, false,
				() -> server.waveSpeed, v -> server.waveSpeed = (float) v, () -> server.waveSpeed = serverDefaults.waveSpeed,
				v -> String.format(Locale.ROOT, "%.2f", v), () -> server.waveBreaking);

		toggle(drops, "merge_drops", Scope.SERVER, () -> server.mergeDrops, v -> server.mergeDrops = v,
				() -> server.mergeDrops = serverDefaults.mergeDrops, () -> true);
		toggle(drops, "summary", Scope.SERVER, () -> server.showSummary, v -> server.showSummary = v,
				() -> server.showSummary = serverDefaults.showSummary, () -> true);

		toggle(visuals, "counter", Scope.CLIENT, () -> client.showCounter, v -> client.showCounter = v,
				() -> client.showCounter = clientDefaults.showCounter, () -> true);
		slider(visuals, "dash_length", Scope.CLIENT, 0.1, 1, 0.05, false,
				() -> client.dashLength, v -> client.dashLength = (float) v, () -> client.dashLength = clientDefaults.dashLength,
				v -> String.format(Locale.ROOT, "%.2f", v), () -> true);
		slider(visuals, "crawl_speed", Scope.CLIENT, 0, 3, 0.1, false,
				() -> client.crawlSpeed, v -> client.crawlSpeed = (float) v, () -> client.crawlSpeed = clientDefaults.crawlSpeed,
				v -> v == 0 ? "still" : String.format(Locale.ROOT, "%.1f", v), () -> true);
		slider(visuals, "opacity", Scope.CLIENT, 0.2, 1, 0.05, false,
				() -> client.outlineOpacity, v -> client.outlineOpacity = (float) v, () -> client.outlineOpacity = clientDefaults.outlineOpacity,
				v -> Math.round(v * 100) + "%", () -> true);
		slider(visuals, "thickness", Scope.CLIENT, 0.5, 3, 0.05, false,
				() -> client.outlineWidth, v -> client.outlineWidth = (float) v, () -> client.outlineWidth = clientDefaults.outlineWidth,
				v -> String.format(Locale.ROOT, "%.2fx", v), () -> true);
		toggle(visuals, "ui_sounds", Scope.CLIENT, () -> client.uiSounds, v -> client.uiSounds = v,
				() -> client.uiSounds = clientDefaults.uiSounds, () -> true);

		for (Row row : rows) row.control.enabled = row.editable();
	}

	private Category category(String key, net.minecraft.world.item.Item icon) {
		Category c = new Category(key, new ItemStack(icon));
		categories.add(c);
		return c;
	}

	private void add(Category c, String key, Scope scope, Control control, Supplier<Object> value, Runnable reset, BooleanSupplier relevant) {
		rows.add(new Row(c, key, scope, control, value, reset, relevant));
	}

	private void toggle(Category c, String key, Scope scope, BooleanSupplier get, java.util.function.Consumer<Boolean> set,
			Runnable reset, BooleanSupplier relevant) {
		add(c, key, scope, new Toggle(get, set), get::getAsBoolean, reset, relevant);
	}

	private void slider(Category c, String key, Scope scope, double min, double max, double step, boolean log,
			java.util.function.DoubleSupplier get, java.util.function.DoubleConsumer set, Runnable reset,
			java.util.function.DoubleFunction<String> format, BooleanSupplier relevant) {
		add(c, key, scope, new Slider(min, max, step, log, get, set, format), get::getAsDouble, reset, relevant);
	}

	private List<Row> visibleRows() {
		Category c = categories.get(selected);
		List<Row> out = new ArrayList<>();
		for (Row r : rows) if (r.category == c) out.add(r);
		return out;
	}

	private boolean categoryDirty(Category c) {
		for (Row r : rows) if (r.category == c && r.dirty()) return true;
		return false;
	}

	private boolean anyDirty() {
		for (Row r : rows) if (r.dirty() && r.editable()) return true;
		return false;
	}

	// ---------------------------------------------------------------- rendering

	private void layout() {
		pw = Math.min(width - 16, 480);
		ph = Math.min(height - 16, 300);
		px = (width - pw) / 2;
		py = (height - ph) / 2;
		contentX = px + SIDEBAR_W + 14;
		contentW = pw - SIDEBAR_W - 28;
		rowsTop = py + 46 + PREVIEW_H + 8;
		rowsBottom = py + ph - 32;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		long now = System.nanoTime();
		float dt = Math.min((now - lastFrame) / 1e9f, 0.1f);
		lastFrame = now;
		layout();

		openProgress = Math.min(1, openProgress + dt / 0.22f);
		categorySwitch = Math.min(1, categorySwitch + dt / 0.2f);
		sidebarHighlight = Theme.approach(sidebarHighlight, selected, dt, 18);
		scroll = Theme.approach(scroll, scrollTarget, dt, 16);

		float open = Theme.easeOutCubic(openProgress);
		float alpha = open;

		var pose = g.pose();
		pose.pushMatrix();
		float scale = 0.97f + 0.03f * open;
		pose.translate(width / 2f, height / 2f);
		pose.scale(scale, scale);
		pose.translate(-width / 2f, -height / 2f + (1 - open) * 6);

		// Panel with a hairline border and a slightly brighter top edge.
		g.fill(px, py, px + pw, py + ph, Theme.fade(Theme.PANEL, alpha));
		g.outline(px, py, pw, ph, Theme.fade(Theme.BORDER, alpha));
		g.horizontalLine(px + 1, px + pw - 2, py, Theme.fade(Theme.BORDER_STRONG, alpha));

		renderSidebar(g, mouseX, mouseY, alpha);
		renderContent(g, mouseX, mouseY, dt, alpha);
		renderFooter(g, mouseX, mouseY, alpha);

		pose.popMatrix();
	}

	private void renderSidebar(GuiGraphicsExtractor g, int mouseX, int mouseY, float alpha) {
		g.fill(px + 1, py + 1, px + SIDEBAR_W, py + ph - 1, Theme.fade(Theme.SIDEBAR, alpha));
		g.verticalLine(px + SIDEBAR_W, py + 1, py + ph - 1, Theme.fade(Theme.BORDER, alpha));

		// Wordmark.
		g.text(font, Component.literal("Cascade").withStyle(ChatFormatting.BOLD), px + 12, py + 12, Theme.fade(Theme.TEXT, alpha), false);
		g.fill(px + 12, py + 23, px + 24, py + 24, Theme.fade(Theme.ACCENT, alpha));

		int top = py + 36;
		// Sliding selection highlight.
		int hy = top + Math.round(sidebarHighlight * CATEGORY_H);
		g.fill(px + 6, hy, px + SIDEBAR_W - 6, hy + CATEGORY_H - 2, Theme.fade(0x14FFFFFF, alpha));
		g.fill(px + 6, hy + 4, px + 8, hy + CATEGORY_H - 6, Theme.fade(Theme.ACCENT, alpha));

		for (int i = 0; i < categories.size(); i++) {
			Category c = categories.get(i);
			int y = top + i * CATEGORY_H;
			boolean hover = mouseX >= px + 6 && mouseX < px + SIDEBAR_W - 6 && mouseY >= y && mouseY < y + CATEGORY_H - 2;
			if (hover && i != selected) {
				g.fill(px + 6, y, px + SIDEBAR_W - 6, y + CATEGORY_H - 2, Theme.fade(Theme.HOVER, alpha));
				g.requestCursor(CursorTypes.POINTING_HAND);
			}
			g.item(c.icon(), px + 14, y + 2);
			float closeness = 1 - Math.min(1, Math.abs(sidebarHighlight - i));
			int color = Theme.mix(hover ? Theme.TEXT : Theme.TEXT_DIM, Theme.TEXT, closeness);
			g.text(font, Component.translatable("cascade.settings.category." + c.key()), px + 36, y + 6, Theme.fade(color, alpha), false);
			if (categoryDirty(c)) {
				g.fill(px + SIDEBAR_W - 14, y + 9, px + SIDEBAR_W - 11, y + 12, Theme.fade(Theme.ACCENT, alpha));
			}
		}
	}

	private void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt, float alpha) {
		float sw = Theme.easeOutCubic(categorySwitch);
		float a = alpha * sw;
		int slide = Math.round((1 - sw) * 8);
		Category c = categories.get(selected);

		// Header.
		g.text(font, Component.translatable("cascade.settings.category." + c.key()).withStyle(ChatFormatting.BOLD),
				contentX + slide, py + 12, Theme.fade(Theme.TEXT, a), false);
		g.text(font, Component.translatable("cascade.settings.category." + c.key() + ".subtitle"),
				contentX + slide, py + 24, Theme.fade(Theme.TEXT_DIM, a), false);

		// Live preview card.
		int cardY = py + 42;
		g.fill(contentX, cardY, contentX + contentW, cardY + PREVIEW_H, Theme.fade(Theme.CARD, alpha));
		g.enableScissor(contentX + 1, cardY + 1, contentX + contentW - 1, cardY + PREVIEW_H - 1);
		preview.render(g, font, contentX + 1, cardY + 1, contentW - 2, PREVIEW_H - 2, server, client, dt, alpha, previewCaption(c));
		g.disableScissor();
		g.outline(contentX, cardY, contentW, PREVIEW_H, Theme.fade(Theme.BORDER, alpha));

		// Rows.
		List<Row> visible = visibleRows();
		int maxScroll = Math.max(0, visible.size() * ROW_H - (rowsBottom - rowsTop));
		scrollTarget = Mth.clamp(scrollTarget, 0, maxScroll);

		g.enableScissor(contentX - 4, rowsTop, contentX + contentW + 4, rowsBottom);
		for (int i = 0; i < visible.size(); i++) {
			Row row = visible.get(i);
			int y = rowsTop + i * ROW_H - Math.round(scroll);
			if (y + ROW_H < rowsTop || y > rowsBottom) continue;
			renderRow(g, row, y + slide / 2, mouseX, mouseY, dt, a);
		}
		g.disableScissor();

		// Scroll hint fades at the edges.
		if (maxScroll > 0) {
			if (scroll > 1) g.fillGradient(contentX, rowsTop, contentX + contentW, rowsTop + 8, Theme.fade(0xFF0E0F12, alpha), 0);
			if (scroll < maxScroll - 1) g.fillGradient(contentX, rowsBottom - 8, contentX + contentW, rowsBottom, 0, Theme.fade(0xFF0E0F12, alpha));
		}
	}

	private void renderRow(GuiGraphicsExtractor g, Row row, int y, int mouseX, int mouseY, float dt, float alpha) {
		boolean inRows = mouseY >= rowsTop && mouseY < rowsBottom;
		boolean hover = inRows && mouseX >= contentX - 4 && mouseX < contentX + contentW + 4 && mouseY >= y && mouseY < y + ROW_H - 2;
		row.hover = Theme.approach(row.hover, hover ? 1 : 0, dt, 20);
		if (row.hover > 0.01f) {
			g.fill(contentX - 4, y, contentX + contentW + 4, y + ROW_H - 2, Theme.fade(Theme.HOVER, alpha * row.hover));
		}

		float rowAlpha = alpha * (row.editable() ? (row.relevant.getAsBoolean() ? 1f : 0.45f) : 0.4f);
		Control control = row.control;
		int cx = contentX + contentW - control.width();
		control.setPosition(cx, y + (ROW_H - 2 - control.height()) / 2);

		int textWidth = cx - contentX - 10;
		Component label = Component.translatable("cascade.settings." + row.key);
		g.text(font, label, contentX, y + 5, Theme.fade(Theme.TEXT, rowAlpha), false);
		if (row.dirty()) {
			g.fill(contentX + font.width(label) + 4, y + 8, contentX + font.width(label) + 7, y + 11, Theme.fade(Theme.ACCENT, rowAlpha));
		}
		String desc = Component.translatable("cascade.settings." + row.key + ".desc").getString();
		if (font.width(desc) > textWidth) desc = font.plainSubstrByWidth(desc, textWidth - font.width("…")) + "…";
		g.text(font, desc, contentX, y + 16, Theme.fade(Theme.TEXT_MUTED, rowAlpha), false);

		control.render(g, font, mouseX, mouseY, dt, rowAlpha);
		if (control.enabled && (control.isMouseOver(mouseX, mouseY) || dragging == row)) g.requestCursor(CursorTypes.POINTING_HAND);
		if (!control.enabled && control.isMouseOver(mouseX, mouseY)) g.requestCursor(CursorTypes.NOT_ALLOWED);
	}

	private String previewCaption(Category c) {
		int n = preview.count();
		String blocks = n + (n == 1 ? " block" : " blocks");
		int extra = Math.max(0, n - 1);
		return switch (c.key()) {
			case "costs" -> {
				List<String> parts = new ArrayList<>();
				if (server.usesHunger() && server.hungerPerBlock > 0) {
					parts.add(String.format(Locale.ROOT, "-%.1f food", extra * server.hungerPerBlock / 4f));
				}
				if (server.usesXp() && server.xpPerBlock > 0) parts.add("-" + extra * server.xpPerBlock + " xp");
				yield blocks + "  ·  " + (parts.isEmpty() ? "free" : String.join(", ", parts));
			}
			case "wave" -> server.waveBreaking
					? blocks + String.format(Locale.ROOT, "  ·  %.2fs wave", preview.waveSeconds(server))
					: blocks + "  ·  instant";
			default -> blocks;
		};
	}

	private void renderFooter(GuiGraphicsExtractor g, int mouseX, int mouseY, float alpha) {
		int fy = py + ph - 26;
		g.horizontalLine(px + SIDEBAR_W + 1, px + pw - 2, fy - 6, Theme.fade(Theme.BORDER, alpha));

		Component status = Component.translatable("cascade.settings.status." + mode.name().toLowerCase(Locale.ROOT));
		int statusColor = mode == Mode.REMOTE_EDIT || mode == Mode.LOCAL ? Theme.TEXT_MUTED : Theme.DANGER;
		g.text(font, status, contentX, fy + 5, Theme.fade(statusColor, alpha), false);

		boolean dirty = anyDirty();
		int right = px + pw - 12;
		right = button(g, right, fy, Component.translatable("cascade.settings.save"), mouseX, mouseY, alpha, dirty, true);
		right = button(g, right - 6, fy, Component.translatable("cascade.settings.cancel"), mouseX, mouseY, alpha, true, false);
		button(g, right - 6, fy, Component.translatable("cascade.settings.reset"), mouseX, mouseY, alpha, true, false);
	}

	/** Draws a footer button ending at {@code right}; returns its left edge. */
	private int button(GuiGraphicsExtractor g, int right, int y, Component label, int mouseX, int mouseY, float alpha,
			boolean active, boolean primary) {
		int w = font.width(label) + 16;
		int x = right - w;
		boolean hover = active && mouseX >= x && mouseX < right && mouseY >= y && mouseY < y + 18;
		int bg = primary && active ? (hover ? Theme.mix(Theme.ACCENT, 0xFFFFFFFF, 0.15f) : Theme.ACCENT)
				: (hover ? 0x22FFFFFF : 0x10FFFFFF);
		g.fill(x, y, right, y + 18, Theme.fade(bg, alpha));
		if (!primary || !active) g.outline(x, y, w, 18, Theme.fade(Theme.BORDER, alpha));
		int text = primary && active ? 0xFF1A1408 : (active ? (hover ? Theme.TEXT : Theme.TEXT_DIM) : Theme.TEXT_MUTED);
		g.text(font, label, x + 8, y + 5, Theme.fade(text, alpha), false);
		if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
		return x;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractBackground(g, mouseX, mouseY, partialTick);
		g.fill(0, 0, width, height, Theme.fade(0x66000000, Theme.easeOutCubic(openProgress)));
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() != 0) return super.mouseClicked(event, doubleClick);
		double mx = event.x(), my = event.y();
		layout();

		// Sidebar categories.
		int top = py + 36;
		for (int i = 0; i < categories.size(); i++) {
			int y = top + i * CATEGORY_H;
			if (mx >= px + 6 && mx < px + SIDEBAR_W - 6 && my >= y && my < y + CATEGORY_H - 2) {
				if (i != selected) {
					selected = i;
					categorySwitch = 0;
					scroll = scrollTarget = 0;
					click(1.1f);
				}
				return true;
			}
		}

		// Footer buttons (same geometry as renderFooter).
		int fy = py + ph - 26;
		if (my >= fy && my < fy + 18) {
			int right = px + pw - 12;
			int saveX = right - (font.width(Component.translatable("cascade.settings.save")) + 16);
			int cancelR = saveX - 6, cancelX = cancelR - (font.width(Component.translatable("cascade.settings.cancel")) + 16);
			int resetR = cancelX - 6, resetX = resetR - (font.width(Component.translatable("cascade.settings.reset")) + 16);
			if (mx >= saveX && mx < right && anyDirty()) { click(1.2f); save(); return true; }
			if (mx >= cancelX && mx < cancelR) { click(0.9f); onClose(); return true; }
			if (mx >= resetX && mx < resetR) { click(0.8f); resetCategory(); return true; }
		}

		// Row controls.
		if (my >= rowsTop && my < rowsBottom) {
			for (Row row : visibleRows()) {
				if (row.control.isMouseOver(mx, my)) {
					if (!row.control.enabled) return true;
					if (row.control.mouseClicked(mx, my)) click(1f);
					dragging = row;
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (dragging != null) {
			dragging.control.mouseDragged(event.x(), event.y());
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging != null) {
			dragging.control.mouseReleased();
			dragging = null;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
		layout();
		if (my >= rowsTop && my < rowsBottom) {
			boolean fine = minecraft.hasShiftDown();
			for (Row row : visibleRows()) {
				if (row.control.isMouseOver(mx, my) && row.control.mouseScrolled(scrollY, fine)) return true;
			}
			scrollTarget -= (float) scrollY * ROW_H;
			return true;
		}
		// Scrolling over the sidebar flips categories.
		if (mx >= px && mx < px + SIDEBAR_W && my >= py && my < py + ph) {
			int next = Mth.clamp(selected - (int) Math.signum(scrollY), 0, categories.size() - 1);
			if (next != selected) {
				selected = next;
				categorySwitch = 0;
				scroll = scrollTarget = 0;
			}
			return true;
		}
		return super.mouseScrolled(mx, my, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// Up/down (or W/S) walk the categories.
		int key = event.key();
		if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP || key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
			int next = Mth.clamp(selected + (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN ? 1 : -1), 0, categories.size() - 1);
			if (next != selected) {
				selected = next;
				categorySwitch = 0;
				scroll = scrollTarget = 0;
				click(1.1f);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	// ---------------------------------------------------------------- actions

	private void resetCategory() {
		Category c = categories.get(selected);
		for (Row r : rows) if (r.category == c && r.editable()) r.reset.run();
	}

	private void save() {
		ClientConfig.apply(client);
		if (mode == Mode.LOCAL) {
			CascadeConfig.apply(server);
		} else if (mode == Mode.REMOTE_EDIT && ClientPlayNetworking.canSend(ConfigUpdatePayload.TYPE)) {
			ClientPlayNetworking.send(new ConfigUpdatePayload(server.sanitize().toJson()));
		}
		onClose();
	}

	private void click(float pitch) {
		if (client.uiSounds) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.35f));
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
