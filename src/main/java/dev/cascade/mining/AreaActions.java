package dev.cascade.mining;

import dev.cascade.config.CascadeConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Right-click while holding the Cascade key:
 * <ul>
 *   <li>on a grown crop: harvest every connected grown crop of that kind and replant it;</li>
 *   <li>with a hoe / axe / shovel: till / strip / flatten every block in the current shape.</li>
 * </ul>
 * Tool actions reuse the item's own vanilla right-click logic, so they behave exactly like doing it by hand.
 */
public final class AreaActions {
	private AreaActions() {}

	public static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		if (level.isClientSide() || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
		if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel serverLevel)) return InteractionResult.PASS;
		if (!VeinMiner.isHeld(sp) || sp.isSpectator()) return InteractionResult.PASS;

		BlockPos origin = hit.getBlockPos();
		BlockState state = serverLevel.getBlockState(origin);
		if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
			return harvest(sp, serverLevel, origin, state, crop);
		}
		Item item = sp.getMainHandItem().getItem();
		if (item instanceof HoeItem || item instanceof AxeItem || item instanceof ShovelItem) {
			return useTool(sp, serverLevel, origin, state, hit.getDirection());
		}
		return InteractionResult.PASS;
	}

	// ---------------------------------------------------------------- crops

	private static InteractionResult harvest(ServerPlayer player, ServerLevel level, BlockPos origin, BlockState originState, CropBlock crop) {
		CascadeConfig cfg = CascadeConfig.get();
		List<BlockPos> field = new ArrayList<>();
		field.add(origin);
		field.addAll(VeinSearch.find(level, origin, originState, VeinMiner.rules(cfg)));

		boolean payCosts = !(cfg.creativeIgnoresCosts && player.isCreative());
		List<ItemStack> drops = new ArrayList<>();
		int harvested = 0;
		Component stop = null;
		for (BlockPos pos : field) {
			BlockState state = level.getBlockState(pos);
			if (state.getBlock() != crop || !crop.isMaxAge(state)) continue;
			if (harvested > 0 && payCosts && (stop = VeinMiner.checkCanAfford(player, cfg)) != null) break;

			List<ItemStack> loot = Block.getDrops(state, level, pos, null, player, player.getMainHandItem());
			ItemStack seed = state.getCloneItemStack(level, pos, false);
			boolean replant = takeOne(loot, seed);
			level.levelEvent(2001, pos, Block.getId(state)); // break particles + sound for everyone
			level.setBlock(pos, replant ? crop.getStateForAge(0) : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			if (cfg.mergeDrops) drops.addAll(loot);
			else for (ItemStack stack : loot) if (!stack.isEmpty()) Block.popResource(level, pos, stack);
			if (harvested > 0 && payCosts) VeinMiner.pay(player, cfg);
			harvested++;
		}
		if (harvested == 0) return InteractionResult.PASS;

		// Merged drops all pop from the first crop; popResource scatters them like normal drops.
		for (ItemStack stack : drops) {
			if (!stack.isEmpty()) Block.popResource(level, origin, stack);
		}
		feedback(player, cfg, stop, harvested);
		player.swing(InteractionHand.MAIN_HAND, true);
		return InteractionResult.SUCCESS;
	}

	/** Removes one item matching {@code seed} from the drops; true if one was found. */
	private static boolean takeOne(List<ItemStack> drops, ItemStack seed) {
		if (seed.isEmpty()) return false;
		for (ItemStack stack : drops) {
			if (ItemStack.isSameItemSameComponents(stack, seed)) {
				stack.shrink(1);
				return true;
			}
		}
		return false;
	}

	// ---------------------------------------------------------------- tools

	private static InteractionResult useTool(ServerPlayer player, ServerLevel level, BlockPos origin, BlockState originState, Direction face) {
		CascadeConfig cfg = CascadeConfig.get();
		Shape shape = VeinMiner.shapeOf(player);
		List<BlockPos> targets = new ArrayList<>();
		targets.add(origin);
		targets.addAll(VeinSearch.find(level, origin, originState, VeinMiner.rules(cfg), shape, VeinMiner.sizeOf(player),
				Shape.Context.of(player, origin), s -> true));

		boolean payCosts = !(cfg.creativeIgnoresCosts && player.isCreative());
		ItemStack tool = player.getMainHandItem();
		Item toolItem = tool.getItem();
		int changed = 0;
		Component stop = null;
		for (BlockPos pos : targets) {
			if (player.getMainHandItem().getItem() != toolItem) break; // tool broke or was swapped
			if (cfg.protectTool && VeinMiner.toolAboutToBreak(player.getMainHandItem())) {
				stop = Component.translatable("cascade.msg.tool");
				break;
			}
			if (changed > 0 && payCosts && (stop = VeinMiner.checkCanAfford(player, cfg)) != null) break;

			Vec3 at = Vec3.atCenterOf(pos).relative(face, 0.5);
			UseOnContext context = new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(at, face, pos, false));
			if (!player.getMainHandItem().useOn(context).consumesAction()) continue;
			if (changed > 0 && payCosts) VeinMiner.pay(player, cfg);
			changed++;
		}
		if (changed == 0) return InteractionResult.PASS;
		feedback(player, cfg, stop, changed);
		return InteractionResult.SUCCESS;
	}

	private static void feedback(ServerPlayer player, CascadeConfig cfg, @Nullable Component stop, int count) {
		if (stop != null) {
			player.sendSystemMessage(stop, true);
		} else if (cfg.showSummary && count > 1) {
			player.sendSystemMessage(Component.translatable("cascade.msg.area", count), true);
		}
	}
}
