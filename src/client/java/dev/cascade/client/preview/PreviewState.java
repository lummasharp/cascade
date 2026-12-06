package dev.cascade.client.preview;

import dev.cascade.mining.Shape;
import dev.cascade.mining.VeinSearch;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import dev.cascade.config.CascadeConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side selection for the preview. Updated on the client tick (20/s), never per frame,
 * and the mesh is only rebuilt when the selected set actually changes.
 */
public final class PreviewState {
	private PreviewState() {}

	/** How often to re-scan an unchanged target, to pick up blocks placed/broken nearby. */
	private static final int RESCAN_TICKS = 10;
	private static final float FADE_OUT_SECONDS = 0.18f;

	private static @Nullable BlockPos origin;
	private static @Nullable BlockState originState;
	private static @Nullable OutlineMesh mesh;
	private static long selectionHash;
	private static final LongOpenHashSet selected = new LongOpenHashSet();
	private static int ticksSinceScan;
	private static @Nullable Shape lastShape;
	private static int lastSize = -1;
	private static Shape.@Nullable Context lastContext;

	/** When the current origin was first selected; drives the reveal animation. */
	private static long revealStartNanos;
	/** When the key was released (or the target lost); drives the fade out. 0 = not fading. */
	private static long fadeStartNanos;
	private static boolean active;

	public static void tick(Minecraft client, boolean held, @Nullable CascadeConfig rules, Shape shape, int size) {
		if (!held || rules == null || client.player == null || client.level == null || client.player.isSpectator()) {
			deactivate();
			return;
		}

		HitResult hit = client.hitResult;
		if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
			deactivate();
			return;
		}

		BlockPos pos = blockHit.getBlockPos();
		BlockState state = client.level.getBlockState(pos);
		if (state.isAir() || (rules.requireCorrectTool && !canHarvest(client, state))) {
			deactivate();
			return;
		}

		Shape.Context ctx = Shape.Context.of(client.player, pos);
		boolean newTarget = !pos.equals(origin) || state != originState || shape != lastShape || size != lastSize || !ctx.equals(lastContext);
		if (!newTarget && active && ++ticksSinceScan < RESCAN_TICKS) return;
		ticksSinceScan = 0;

		VeinSearch.Rules searchRules = new VeinSearch.Rules(
				rules.maxBlocks, rules.maxRange, rules.connectDiagonals, rules.mergeOreVariants);
		List<BlockPos> blocks = new ArrayList<>();
		blocks.add(pos);
		blocks.addAll(VeinSearch.find(client.level, pos, state, searchRules, shape, size, ctx,
				s -> !rules.requireCorrectTool || canHarvest(client, s)));

		long hash = hashOf(blocks);
		if (newTarget || !active) {
			// Restart the reveal wave only when the player looks at a different vein.
			// Sliding the crosshair along the same vein shouldn't replay the animation.
			boolean sameVein = active && mesh != null && selected.contains(pos.asLong()) && selected.size() == blocks.size();
			if (!sameVein) revealStartNanos = System.nanoTime();
		}
		if (mesh == null || hash != selectionHash || !pos.equals(origin)) {
			mesh = OutlineMesh.build(pos, blocks);
			selectionHash = hash;
			selected.clear();
			for (BlockPos b : blocks) selected.add(b.asLong());
		}
		origin = pos.immutable();
		originState = state;
		lastShape = shape;
		lastSize = size;
		lastContext = ctx;
		active = true;
		fadeStartNanos = 0;
	}

	private static void deactivate() {
		if (active) {
			active = false;
			fadeStartNanos = System.nanoTime();
		}
		originState = null;
		ticksSinceScan = 0;
	}

	public static void reset() {
		active = false;
		mesh = null;
		selected.clear();
		origin = null;
		originState = null;
		fadeStartNanos = 0;
	}

	private static boolean canHarvest(Minecraft client, BlockState state) {
		return !state.requiresCorrectToolForDrops() || client.player.getMainHandItem().isCorrectToolForDrops(state);
	}

	private static long hashOf(List<BlockPos> blocks) {
		long h = blocks.size();
		for (BlockPos p : blocks) h = h * 31 + p.asLong(); // order is stable (BFS), so this is fine
		return h;
	}

	// ---- read by the renderer / HUD ----

	public static @Nullable OutlineMesh mesh() {
		return visibility() > 0 ? mesh : null;
	}

	public static @Nullable BlockPos origin() {
		return origin;
	}

	/** 1 while active, fading to 0 after release. */
	public static float visibility() {
		if (mesh == null) return 0;
		if (active) return 1;
		if (fadeStartNanos == 0) return 0;
		float t = (System.nanoTime() - fadeStartNanos) / 1e9f / FADE_OUT_SECONDS;
		if (t >= 1) {
			mesh = null;
			return 0;
		}
		return 1 - t;
	}

	public static boolean isActive() {
		return active && mesh != null;
	}

	/** Seconds since the current vein was first selected. */
	public static float revealSeconds() {
		return (System.nanoTime() - revealStartNanos) / 1e9f;
	}

	public static int count() {
		return mesh == null ? 0 : mesh.blockCount;
	}
}
