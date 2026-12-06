package dev.cascade.mining;

import dev.cascade.config.CascadeConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side vein mining. When a player who is holding the key breaks a block, flood-fill out to
 * every connected matching block ("shapeless" mode) and break those too.
 *
 * <p>With wave breaking on, the vein is broken over several ticks, nearest blocks first, as a
 * {@link Job} advanced every server tick. Every block still goes through the full checks
 * (tool, costs, protection) at the moment it breaks.
 */
public final class VeinMiner {
	private VeinMiner() {}

	/** Players currently holding the vein-mine key. */
	private static final Set<UUID> HELD = ConcurrentHashMap.newKeySet();
	/** Players mid-break, so our own breaks don't trigger another chain. */
	private static final Set<UUID> ACTIVE = new HashSet<>();
	/** Each player's selected shape. */
	private static final Map<UUID, Shape> SHAPES = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> SIZES = new ConcurrentHashMap<>();
	/** Waves in progress, one per player. */
	private static final Map<UUID, Job> JOBS = new HashMap<>();

	/** Drops/XP spawned while we break a block, so they can be gathered. */
	private static @Nullable List<Entity> captured;

	/** Sounds played to the miner per tick, so big waves rattle instead of roar. */
	private static final int MAX_SOUNDS_PER_TICK = 3;
	/** Stop the wave if the player wanders further than this beyond the vein's range. */
	private static final int LEAVE_MARGIN = 16;

	/** Gathered drops land within this much of the block's centre (blocks, total width). */
	private static final double DROP_SPREAD = 0.6;
	/** Sideways and upward kick given to each gathered drop, so the pile settles naturally. */
	private static final double DROP_POP_SIDE = 0.08;
	private static final double DROP_POP_UP = 0.12;

	public static void init() {
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (captured != null && (entity instanceof ItemEntity || entity instanceof ExperienceOrb)) {
				captured.add(entity);
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> tickJobs());
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			JOBS.clear();
			HELD.clear();
			SHAPES.clear();
			SIZES.clear();
		});
	}

	public static void setState(ServerPlayer player, boolean held, Shape shape, int size) {
		if (held) HELD.add(player.getUUID());
		else HELD.remove(player.getUUID());
		SHAPES.put(player.getUUID(), shape);
		SIZES.put(player.getUUID(), Math.max(Shape.AUTO, size));
	}

	public static boolean isHeld(ServerPlayer player) {
		return HELD.contains(player.getUUID());
	}

	public static Shape shapeOf(ServerPlayer player) {
		return SHAPES.getOrDefault(player.getUUID(), Shape.SHAPELESS);
	}

	/** The player's chosen size for their current shape ({@link Shape#AUTO} = as big as allowed). */
	public static int sizeOf(ServerPlayer player) {
		return SIZES.getOrDefault(player.getUUID(), Shape.AUTO);
	}

	public static void onDisconnect(ServerPlayer player) {
		HELD.remove(player.getUUID());
		SHAPES.remove(player.getUUID());
		SIZES.remove(player.getUUID());
		JOBS.remove(player.getUUID());
	}

	public static void onBlockBroken(Level level, Player player, BlockPos origin, BlockState originState,
			@Nullable BlockEntity blockEntity) {
		if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel serverLevel)) return;
		UUID uuid = sp.getUUID();
		if (!HELD.contains(uuid) || ACTIVE.contains(uuid) || sp.isSpectator()) return;

		CascadeConfig cfg = CascadeConfig.get();
		if (cfg.maxBlocks <= 1) return;
		if (cfg.requireCorrectTool && !canHarvest(sp, originState)) return;

		// A new vein while the last wave is still going: finish the old one instantly first.
		Job previous = JOBS.remove(uuid);
		if (previous != null) previous.runAll();

		Shape shape = shapeOf(sp);
		List<BlockPos> targets = VeinSearch.find(serverLevel, origin, originState, rules(cfg), shape, sizeOf(sp),
				Shape.Context.of(sp, origin), state -> !cfg.requireCorrectTool || canHarvest(sp, state));
		if (targets.isEmpty()) return;

		Job job = new Job(sp, serverLevel, origin, originState, shape, targets, cfg);
		if (cfg.waveBreaking) {
			JOBS.put(uuid, job);
		} else {
			job.runAll();
		}
	}

	private static void tickJobs() {
		if (JOBS.isEmpty()) return;
		float speed = CascadeConfig.get().waveSpeed;
		Iterator<Job> it = JOBS.values().iterator();
		while (it.hasNext()) {
			Job job = it.next();
			if (job.advance(speed)) it.remove();
		}
	}

	public static VeinSearch.Rules rules(CascadeConfig cfg) {
		return new VeinSearch.Rules(cfg.maxBlocks, cfg.maxRange, cfg.connectDiagonals, cfg.mergeOreVariants);
	}

	/** One vein being broken outward from its origin. */
	private static final class Job {
		private final ServerPlayer player;
		private final ServerLevel level;
		private final BlockPos origin;
		private final BlockState originState;
		private final Shape shape;
		private final BlockPos[] targets;
		private final float[] distances;
		private final float maxDistance;
		private final Item tool;
		private final boolean payCosts;
		private final List<Entity> drops = new ArrayList<>();

		private int next;
		private float front;
		private int mined = 1; // the block broken by hand
		private @Nullable Component stopReason;

		Job(ServerPlayer player, ServerLevel level, BlockPos origin, BlockState originState, Shape shape, List<BlockPos> found, CascadeConfig cfg) {
			this.player = player;
			this.level = level;
			this.origin = origin.immutable();
			this.originState = originState;
			this.shape = shape;
			this.tool = player.getMainHandItem().getItem();
			this.payCosts = !(cfg.creativeIgnoresCosts && player.isCreative());

			// Sort by straight-line distance so the wave front is a clean expanding sphere.
			List<BlockPos> sorted = new ArrayList<>(found);
			sorted.sort(Comparator.comparingDouble(p -> p.distSqr(origin)));
			this.targets = sorted.toArray(new BlockPos[0]);
			this.distances = new float[targets.length];
			for (int i = 0; i < targets.length; i++) distances[i] = (float) Math.sqrt(targets[i].distSqr(origin));
			this.maxDistance = distances.length == 0 ? 1 : Math.max(1, distances[distances.length - 1]);
		}

		/** Moves the wave front out by {@code speed} blocks. Returns true when the job is finished. */
		boolean advance(float speed) {
			front += speed;
			return step(front);
		}

		void runAll() {
			step(Float.MAX_VALUE);
		}

		/** Breaks every remaining block within {@code reach} of the origin. Returns true when finished. */
		private boolean step(float reach) {
			CascadeConfig cfg = CascadeConfig.get();
			int sounds = 0;
			boolean done = false;

			if (!playerStillValid(cfg)) {
				done = true;
			} else {
				while (next < targets.length && distances[next] <= reach) {
					int i = next++;
					if (!breakOne(targets[i], cfg, sounds < MAX_SOUNDS_PER_TICK, distances[i])) {
						if (stopReason != null) { done = true; break; }
						continue;
					}
					sounds++;
				}
				if (next >= targets.length) done = true;
			}

			if (cfg.mergeDrops) gather();
			if (done) finish(cfg);
			return done;
		}

		private boolean playerStillValid(CascadeConfig cfg) {
			if (player.isRemoved() || player.level() != level || player.isSpectator()) return false;
			if (player.getMainHandItem().getItem() != tool) return false; // swapped tools mid-wave
			double limit = cfg.maxRange + LEAVE_MARGIN;
			return player.blockPosition().distSqr(origin) <= limit * limit;
		}

		/** Returns true if the block was broken. Sets {@link #stopReason} if the whole wave must stop. */
		private boolean breakOne(BlockPos pos, CascadeConfig cfg, boolean playSound, float distance) {
			BlockState state = level.getBlockState(pos);
			if (!VeinSearch.accepts(shape, originState, level, pos, state, cfg.mergeOreVariants) || state.getDestroySpeed(level, pos) < 0) return false;
			if (cfg.requireCorrectTool && !canHarvest(player, state)) return false;

			if (cfg.protectTool && toolAboutToBreak(player.getMainHandItem())) {
				stopReason = Component.translatable("cascade.msg.tool");
				return false;
			}
			if (payCosts) {
				stopReason = checkCanAfford(player, cfg);
				if (stopReason != null) return false;
			}

			UUID uuid = player.getUUID();
			ACTIVE.add(uuid);
			captured = cfg.mergeDrops ? drops : null;
			boolean broken;
			try {
				broken = player.gameMode.destroyBlock(pos);
			} finally {
				ACTIVE.remove(uuid);
				captured = null;
			}
			if (!broken) return false;

			mined++;
			if (payCosts) pay(player, cfg);
			playEffects(pos, state, playSound, distance);
			return true;
		}

		/**
		 * Vanilla sends break particles/sound to everyone except the breaking player (their client
		 * predicts its own break). Our extra blocks aren't predicted, so send them to the miner here,
		 * with the pitch climbing as the wave travels outward.
		 */
		private void playEffects(BlockPos pos, BlockState state, boolean playSound, float distance) {
			Vec3 c = Vec3.atCenterOf(pos);
			level.sendParticles(player, new BlockParticleOption(ParticleTypes.BLOCK, state), false, false,
					c.x, c.y, c.z, 12, 0.25, 0.25, 0.25, 0.05);
			if (!playSound) return;

			SoundType sound = state.getSoundType();
			float rise = 0.85f + 0.35f * (distance / maxDistance);
			player.connection.send(new ClientboundSoundPacket(
					BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound.getBreakSound()), SoundSource.BLOCKS,
					c.x, c.y, c.z, (sound.getVolume() + 1f) / 2f * 0.7f, sound.getPitch() * 0.8f * rise,
					level.getRandom().nextLong()));
		}

		/**
		 * Moves this tick's drops onto the first block, scattered across it with a small pop
		 * (like vanilla block drops) so they don't all sit in one point and clip into each other.
		 * Matching stacks that land close together still merge on their own.
		 */
		private void gather() {
			var random = level.getRandom();
			for (Entity e : drops) {
				if (e.isRemoved()) continue;
				double x = origin.getX() + 0.5 + (random.nextDouble() - 0.5) * DROP_SPREAD;
				double y = origin.getY() + 0.25 + random.nextDouble() * 0.25;
				double z = origin.getZ() + 0.5 + (random.nextDouble() - 0.5) * DROP_SPREAD;
				e.setPos(x, y, z);
				e.setDeltaMovement(
						(random.nextDouble() - 0.5) * DROP_POP_SIDE,
						DROP_POP_UP + random.nextDouble() * 0.05,
						(random.nextDouble() - 0.5) * DROP_POP_SIDE);
			}
			drops.clear();
		}

		private void finish(CascadeConfig cfg) {
			if (player.isRemoved()) return;
			if (stopReason != null) {
				player.sendSystemMessage(stopReason, true);
			} else if (cfg.showSummary && mined > 1) {
				player.sendSystemMessage(Component.translatable("cascade.msg.mined", mined), true);
			}
		}
	}

	static boolean canHarvest(ServerPlayer player, BlockState state) {
		return !state.requiresCorrectToolForDrops() || player.getMainHandItem().isCorrectToolForDrops(state);
	}

	static boolean toolAboutToBreak(ItemStack tool) {
		return tool.isDamageableItem() && tool.getMaxDamage() - tool.getDamageValue() <= 1;
	}

	static @Nullable Component checkCanAfford(ServerPlayer player, CascadeConfig cfg) {
		if (cfg.usesHunger() && cfg.hungerPerBlock > 0 && player.getFoodData().getFoodLevel() <= cfg.minFoodLevel) {
			return Component.translatable("cascade.msg.no_hunger");
		}
		if (cfg.usesXp() && cfg.xpPerBlock > 0 && availableXp(player) < cfg.xpPerBlock) {
			return Component.translatable("cascade.msg.no_xp");
		}
		return null;
	}

	static void pay(ServerPlayer player, CascadeConfig cfg) {
		if (cfg.usesHunger() && cfg.hungerPerBlock > 0) player.causeFoodExhaustion(cfg.hungerPerBlock);
		if (cfg.usesXp() && cfg.xpPerBlock > 0) player.giveExperiencePoints(-cfg.xpPerBlock);
	}

	/** XP points the player can spend: whole levels count as "plenty", otherwise the bar's progress. */
	private static int availableXp(ServerPlayer player) {
		if (player.experienceLevel > 0) return Integer.MAX_VALUE;
		return (int) (player.experienceProgress * player.getXpNeededForNextLevel());
	}
}
