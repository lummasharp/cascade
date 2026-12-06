package dev.cascade.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.cascade.Cascade;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server-side config, stored at config/cascade.json.
 * The server's values are authoritative and are synced to clients on join.
 */
public final class CascadeConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("cascade.json");

	private static CascadeConfig instance = new CascadeConfig();

	// ---- Limits ----
	/** Max blocks broken per activation, including the one you broke by hand. */
	public int maxBlocks = 64;
	/** Max distance (in blocks, per axis) from the first block. */
	public int maxRange = 16;
	/** Connect blocks that only touch at edges/corners, not just faces. */
	public boolean connectDiagonals = true;
	/** Treat ore variants (e.g. iron ore + deepslate iron ore) as the same vein. */
	public boolean mergeOreVariants = true;

	// ---- Tools ----
	/** Only chain into blocks your held tool can harvest properly. */
	public boolean requireCorrectTool = true;
	/** Stop before the held tool would break. */
	public boolean protectTool = true;

	// ---- Costs ----
	public CostMode costMode = CostMode.HUNGER;
	/** Exhaustion added per extra block (vanilla: 4.0 exhaustion = 1 hunger point). */
	public float hungerPerBlock = 0.25f;
	/** Stop chaining when food level drops to this or below (0-20). */
	public int minFoodLevel = 1;
	/** Experience points removed per extra block. */
	public int xpPerBlock = 1;
	/** Creative-mode players never pay costs. */
	public boolean creativeIgnoresCosts = true;

	// ---- Wave breaking ----
	/** Break the vein outward over a few ticks instead of all at once. */
	public boolean waveBreaking = true;
	/** How far the wave travels per tick, in blocks (20 ticks = 1 second). */
	public float waveSpeed = 1.0f;

	// ---- Quality of life ----
	/** Gather all drops and XP orbs at the first block's position. */
	public boolean mergeDrops = true;
	/** Show "Mined N blocks" on the action bar. */
	public boolean showSummary = true;

	public enum CostMode { NONE, HUNGER, XP, BOTH }

	public static CascadeConfig get() {
		return instance;
	}

	public static void load() {
		CascadeConfig loaded = null;
		if (Files.exists(PATH)) {
			try {
				loaded = GSON.fromJson(Files.readString(PATH), CascadeConfig.class);
			} catch (IOException | JsonParseException e) {
				Cascade.LOGGER.error("Failed to read {}, using defaults", PATH, e);
			}
		}
		instance = loaded != null ? loaded.sanitize() : new CascadeConfig();
		save(); // writes defaults / fills in new keys
	}

	/** Replaces the live config (e.g. from the settings screen), clamps it, and saves to disk. */
	public static void apply(CascadeConfig updated) {
		instance = updated.sanitize();
		save();
	}

	public String toJson() {
		return GSON.toJson(this);
	}

	/** Parses and clamps; returns null for malformed input. */
	public static @Nullable CascadeConfig fromJson(String json) {
		try {
			CascadeConfig parsed = GSON.fromJson(json, CascadeConfig.class);
			return parsed == null ? null : parsed.sanitize();
		} catch (JsonParseException e) {
			return null;
		}
	}

	public CascadeConfig copy() {
		return GSON.fromJson(GSON.toJson(this), CascadeConfig.class);
	}

	public static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			Files.writeString(PATH, GSON.toJson(instance));
		} catch (IOException e) {
			Cascade.LOGGER.error("Failed to write {}", PATH, e);
		}
	}

	public CascadeConfig sanitize() {
		maxBlocks = Math.clamp(maxBlocks, 1, 4096);
		maxRange = Math.clamp(maxRange, 1, 128);
		hungerPerBlock = Math.max(0f, hungerPerBlock);
		minFoodLevel = Math.clamp(minFoodLevel, 0, 20);
		xpPerBlock = Math.max(0, xpPerBlock);
		waveSpeed = Math.clamp(waveSpeed, 0.1f, 64f);
		if (costMode == null) costMode = CostMode.HUNGER;
		return this;
	}

	public boolean usesHunger() {
		return costMode == CostMode.HUNGER || costMode == CostMode.BOTH;
	}

	public boolean usesXp() {
		return costMode == CostMode.XP || costMode == CostMode.BOTH;
	}
}
