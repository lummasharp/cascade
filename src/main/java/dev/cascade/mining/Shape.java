package dev.cascade.mining;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mining shapes. {@link #SHAPELESS} follows the vein; the others carve a fixed pattern out of
 * whatever is in the way.
 */
public enum Shape {
	SHAPELESS,
	TUNNEL_3X3,
	TUNNEL_1X2,
	STAIRCASE,
	FLAT;

	private static final Shape[] VALUES = values();

	public static Shape byId(int id) {
		return id >= 0 && id < VALUES.length ? VALUES[id] : SHAPELESS;
	}

	public String key() {
		return name().toLowerCase(Locale.ROOT);
	}

	public boolean followsVein() {
		return this == SHAPELESS;
	}

	/**
	 * Which way the shape points. Derived purely from where the player stands relative to the block,
	 * so the client preview and the server always agree without sending anything extra.
	 *
	 * @param face       the face of the origin block pointing back at the player
	 * @param facing     the player's horizontal facing
	 * @param descending for staircases: whether the target is at or below the player's feet
	 */
	public record Context(Direction face, Direction facing, boolean descending) {
		public static Context of(Player player, BlockPos origin) {
			Vec3 eye = player.getEyePosition();
			Vec3 d = eye.subtract(Vec3.atCenterOf(origin));
			double ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
			Direction face;
			if (ay >= ax && ay >= az) face = d.y > 0 ? Direction.UP : Direction.DOWN;
			else if (ax >= az) face = d.x > 0 ? Direction.EAST : Direction.WEST;
			else face = d.z > 0 ? Direction.SOUTH : Direction.NORTH;
			boolean descending = origin.getY() <= player.blockPosition().getY();
			return new Context(face, player.getDirection(), descending);
		}
	}

	// ---------------------------------------------------------------- size

	/** Size value meaning "as big as the server's limits allow". */
	public static final int AUTO = 0;

	private static final int[] BLOCK_COUNTS = {2, 3, 4, 6, 8, 12, 16, 24, 32, 48, 64, 96, 128, 192, 256, 384, 512, 768, 1024};

	/**
	 * The biggest size the server's limits allow. Units depend on the shape: blocks (shapeless),
	 * depth (tunnels), steps (staircase) or radius (flat).
	 */
	public int autoSize(int maxBlocks, int maxRange) {
		return switch (this) {
			case SHAPELESS -> maxBlocks;
			case TUNNEL_3X3 -> Math.min(maxRange, Math.max(1, maxBlocks / 9));
			case TUNNEL_1X2 -> Math.min(maxRange, Math.max(1, maxBlocks / 2));
			case STAIRCASE -> Math.min(maxRange, Math.max(1, maxBlocks / 3));
			case FLAT -> {
				int side = (int) Math.floor(Math.sqrt(maxBlocks));
				if (side % 2 == 0) side--;
				yield Math.max(1, Math.min(maxRange, side / 2));
			}
		};
	}

	/** The size actually used: the player's pick, never above what the server allows. */
	public int effectiveSize(int size, int maxBlocks, int maxRange) {
		int auto = autoSize(maxBlocks, maxRange);
		return size <= AUTO ? auto : Math.min(size, auto);
	}

	/**
	 * Steps the size one notch up or down. Sizes run small to large and end in {@link #AUTO},
	 * so scrolling all the way up always means "max".
	 */
	public int stepSize(int size, int direction, int maxBlocks, int maxRange) {
		int auto = autoSize(maxBlocks, maxRange);
		List<Integer> options = new ArrayList<>();
		if (this == SHAPELESS) {
			for (int n : BLOCK_COUNTS) if (n < auto) options.add(n);
		} else {
			for (int n = 1; n < auto; n++) options.add(n);
		}
		options.add(AUTO);

		int index = options.size() - 1; // AUTO
		if (size > AUTO) {
			for (int i = 0; i < options.size() - 1; i++) {
				if (options.get(i) <= size) index = i;
			}
			if (size < options.get(0)) index = 0;
		}
		index = Math.clamp(index + Integer.signum(direction), 0, options.size() - 1);
		return options.get(index);
	}

	/**
	 * Candidate positions for a fixed shape, nearest-first, NOT including the origin.
	 * Callers still filter out blocks that can't be mined.
	 *
	 * @param size the player's chosen size ({@link #AUTO} for the max)
	 */
	public List<BlockPos> positions(BlockPos origin, Context ctx, int maxBlocks, int maxRange, int size) {
		int n = effectiveSize(size, maxBlocks, maxRange);
		List<BlockPos> out = new ArrayList<>();
		switch (this) {
			case TUNNEL_3X3 -> tunnel(out, origin, ctx, 1, 1, n);
			case TUNNEL_1X2 -> tunnel(out, origin, ctx, 0, 0, n);
			case STAIRCASE -> staircase(out, origin, ctx, n);
			case FLAT -> flat(out, origin, ctx, n);
			default -> {}
		}
		return out;
	}

	/**
	 * Digs into the clicked face: a cross-section (3x3, or 1x2 for {@code halfWidth == 0}) repeated
	 * {@code layers} deep.
	 */
	private static void tunnel(List<BlockPos> out, BlockPos origin, Context ctx, int halfWidth, int halfHeight, int layers) {
		Direction into = ctx.face().getOpposite();
		Direction u, v;
		List<int[]> section = new ArrayList<>();
		if (into.getAxis().isVertical()) {
			// A shaft: cross-section lies flat, oriented to the player's facing.
			u = ctx.facing().getClockWise();
			v = ctx.facing();
			for (int a = -halfWidth; a <= halfWidth; a++)
				for (int b = -halfWidth; b <= halfWidth; b++) section.add(new int[]{a, b});
		} else {
			u = into.getClockWise();
			v = Direction.UP;
			if (halfWidth == 0) {
				// 1x2: the target plus the block that makes it player-height (below if at head level).
				section.add(new int[]{0, 0});
				section.add(new int[]{0, ctx.descending() ? 1 : -1});
			} else {
				for (int a = -halfWidth; a <= halfWidth; a++)
					for (int b = -halfHeight; b <= halfHeight; b++) section.add(new int[]{a, b});
			}
		}
		section.sort((p, q) -> Integer.compare(p[0] * p[0] + p[1] * p[1], q[0] * q[0] + q[1] * q[1]));

		for (int depth = 0; depth < layers; depth++) {
			for (int[] s : section) {
				BlockPos p = origin.relative(into, depth).relative(u, s[0]).relative(v, s[1]);
				if (!p.equals(origin)) out.add(p);
			}
		}
	}

	/**
	 * Walkable stairs in the player's facing: each step clears a 3-tall column and moves one forward
	 * and one down (or up, when aiming at head height or above).
	 */
	private static void staircase(List<BlockPos> out, BlockPos origin, Context ctx, int steps) {
		Direction forward = ctx.facing();
		int dy = ctx.descending() ? -1 : 1;
		for (int i = 0; i < steps; i++) {
			BlockPos step = origin.relative(forward, i).offset(0, dy * i, 0);
			for (int h = 0; h < 3; h++) {
				BlockPos p = step.above(h);
				if (!p.equals(origin)) out.add(p);
			}
		}
	}

	/** A single flat square on the clicked face's plane, {@code radius} blocks out from the target. */
	private static void flat(List<BlockPos> out, BlockPos origin, Context ctx, int radius) {
		Direction.Axis normal = ctx.face().getAxis();
		List<BlockPos> square = new ArrayList<>();
		for (int a = -radius; a <= radius; a++) {
			for (int b = -radius; b <= radius; b++) {
				BlockPos p = switch (normal) {
					case X -> origin.offset(0, a, b);
					case Y -> origin.offset(a, 0, b);
					case Z -> origin.offset(a, b, 0);
				};
				if (!p.equals(origin)) square.add(p);
			}
		}
		square.sort((p, q) -> Double.compare(p.distSqr(origin), q.distSqr(origin)));
		out.addAll(square);
	}
}
