package dev.cascade.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.cascade.Cascade;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Mth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Personal, client-only visual settings, stored at config/cascade-client.json. */
public final class ClientConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("cascade-client.json");

	private static ClientConfig instance = new ClientConfig();

	/** Show the block counter next to the crosshair. */
	public boolean showCounter = true;
	/** Length of each outline dash, in blocks. */
	public float dashLength = 0.25f;
	/** How fast the dashes crawl, in blocks per second. 0 = still. */
	public float crawlSpeed = 0.6f;
	/** Outline opacity, 0.2 - 1. */
	public float outlineOpacity = 0.95f;
	/** Outline thickness, as a multiple of the vanilla block outline. */
	public float outlineWidth = 1.35f;
	/** Selected mining shape (index into Shape). */
	public int shape = 0;
	/** Chosen size for each shape, by shape index. 0 = auto (as big as the server allows). */
	public int[] shapeSizes = new int[5];
	/** Click sounds in the settings screen. */
	public boolean uiSounds = true;

	public static ClientConfig get() {
		return instance;
	}

	public static void load() {
		ClientConfig loaded = null;
		if (Files.exists(PATH)) {
			try {
				loaded = GSON.fromJson(Files.readString(PATH), ClientConfig.class);
			} catch (IOException | JsonParseException e) {
				Cascade.LOGGER.error("Failed to read {}, using defaults", PATH, e);
			}
		}
		instance = loaded != null ? loaded.sanitize() : new ClientConfig();
		save();
	}

	public static void apply(ClientConfig updated) {
		instance = updated.sanitize();
		save();
	}

	public static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			Files.writeString(PATH, GSON.toJson(instance));
		} catch (IOException e) {
			Cascade.LOGGER.error("Failed to write {}", PATH, e);
		}
	}

	public ClientConfig copy() {
		return GSON.fromJson(GSON.toJson(this), ClientConfig.class);
	}

	public ClientConfig sanitize() {
		dashLength = Mth.clamp(dashLength, 0.1f, 1f);
		crawlSpeed = Mth.clamp(crawlSpeed, 0f, 3f);
		outlineOpacity = Mth.clamp(outlineOpacity, 0.2f, 1f);
		outlineWidth = Mth.clamp(outlineWidth, 0.5f, 3f);
		int shapes = dev.cascade.mining.Shape.values().length;
		if (shapeSizes == null || shapeSizes.length != shapes) {
			int[] fixed = new int[shapes];
			if (shapeSizes != null) System.arraycopy(shapeSizes, 0, fixed, 0, Math.min(shapes, shapeSizes.length));
			shapeSizes = fixed;
		}
		for (int i = 0; i < shapes; i++) shapeSizes[i] = Math.max(0, shapeSizes[i]);
		return this;
	}
}
