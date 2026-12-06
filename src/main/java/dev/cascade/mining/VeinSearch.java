package dev.cascade.mining;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The "shapeless" flood fill, shared by the server (which mines) and the client (which previews),
 * so the preview always matches what actually gets mined.
 */
public final class VeinSearch {
	private VeinSearch() {}

	/** The rules that decide what counts as part of a vein. */
	public record Rules(int maxBlocks, int maxRange, boolean connectDiagonals, boolean mergeOreVariants) {}

	private static final List<TagKey<Block>> ORE_GROUPS = List.of(
			BlockItemTags.COAL_ORES.block(), BlockItemTags.IRON_ORES.block(), BlockItemTags.COPPER_ORES.block(),
			BlockItemTags.GOLD_ORES.block(), BlockItemTags.REDSTONE_ORES.block(), BlockItemTags.LAPIS_ORES.block(),
			BlockItemTags.DIAMOND_ORES.block(), BlockItemTags.EMERALD_ORES.block());

	private static final int[][] FACE_OFFSETS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
	private static final int[][] ALL_OFFSETS;

	static {
		List<int[]> all = new ArrayList<>(26);
		for (int dx = -1; dx <= 1; dx++)
			for (int dy = -1; dy <= 1; dy++)
				for (int dz = -1; dz <= 1; dz++)
					if (dx != 0 || dy != 0 || dz != 0) all.add(new int[]{dx, dy, dz});
		ALL_OFFSETS = all.toArray(new int[0][]);
	}

	/**
	 * Everything the chosen shape would break, nearest first, NOT including the origin.
	 * {@code harvestable} is the tool check (always true when the server doesn't require the right tool).
	 */
	public static List<BlockPos> find(Level level, BlockPos origin, BlockState originState, Rules rules,
			Shape shape, int size, Shape.Context ctx, Predicate<BlockState> harvestable) {
		if (shape.followsVein()) {
			int blocks = shape.effectiveSize(size, rules.maxBlocks(), rules.maxRange());
			return find(level, origin, originState,
					new Rules(blocks, rules.maxRange(), rules.connectDiagonals(), rules.mergeOreVariants()));
		}

		int limit = rules.maxBlocks() - 1;
		List<BlockPos> result = new ArrayList<>();
		if (limit <= 0) return result;
		for (BlockPos p : shape.positions(origin, ctx, rules.maxBlocks(), rules.maxRange(), size)) {
			if (!level.isLoaded(p)) continue;
			BlockState state = level.getBlockState(p);
			if (!diggable(level, p, state) || !harvestable.test(state)) continue;
			result.add(p);
			if (result.size() >= limit) break;
		}
		return result;
	}

	/** Whether a block may still be broken when its turn in the wave comes. */
	public static boolean accepts(Shape shape, BlockState originState, Level level, BlockPos pos, BlockState state,
			boolean mergeOreVariants) {
		return shape.followsVein() ? matches(originState, state, mergeOreVariants) : diggable(level, pos, state);
	}

	/**
	 * Fixed shapes carve through anything solid, but never fluids, unbreakable blocks, or
	 * blocks with contents (chests, furnaces...) that would spill.
	 */
	public static boolean diggable(Level level, BlockPos pos, BlockState state) {
		return !state.isAir()
				&& !(state.getBlock() instanceof LiquidBlock)
				&& !state.hasBlockEntity()
				&& state.getDestroySpeed(level, pos) >= 0;
	}

	/**
	 * Breadth-first flood fill from {@code origin}, nearest blocks first.
	 * The result does NOT include the origin and holds at most {@code maxBlocks - 1} positions.
	 */
	public static List<BlockPos> find(Level level, BlockPos origin, BlockState originState, Rules rules) {
		int limit = rules.maxBlocks() - 1;
		List<BlockPos> result = new ArrayList<>(Math.clamp(limit, 0, 256));
		if (limit <= 0) return result;

		int[][] offsets = rules.connectDiagonals() ? ALL_OFFSETS : FACE_OFFSETS;
		int range = rules.maxRange();
		LongOpenHashSet visited = new LongOpenHashSet();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		visited.add(origin.asLong());
		queue.add(origin);

		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		while (!queue.isEmpty()) {
			BlockPos current = queue.poll();
			for (int[] o : offsets) {
				cursor.set(current.getX() + o[0], current.getY() + o[1], current.getZ() + o[2]);
				if (Math.abs(cursor.getX() - origin.getX()) > range
						|| Math.abs(cursor.getY() - origin.getY()) > range
						|| Math.abs(cursor.getZ() - origin.getZ()) > range) continue;
				if (!visited.add(cursor.asLong())) continue;
				if (!level.isLoaded(cursor)) continue;
				if (!matches(originState, level.getBlockState(cursor), rules.mergeOreVariants())) continue;

				BlockPos found = cursor.immutable();
				result.add(found);
				if (result.size() >= limit) return result;
				queue.add(found);
			}
		}
		return result;
	}

	public static boolean matches(BlockState origin, BlockState other, boolean mergeOreVariants) {
		if (other.isAir()) return false;
		if (origin.getBlock() == other.getBlock()) return true;
		if (mergeOreVariants) {
			for (TagKey<Block> group : ORE_GROUPS) {
				if (origin.is(group) && other.is(group)) return true;
			}
		}
		return false;
	}
}
