package dev.cascade;

import com.mojang.brigadier.Command;
import dev.cascade.config.CascadeConfig;
import dev.cascade.mining.AreaActions;
import dev.cascade.mining.Shape;
import dev.cascade.mining.VeinMiner;
import dev.cascade.net.ConfigSyncPayload;
import dev.cascade.net.ConfigUpdatePayload;
import dev.cascade.net.KeyStatePayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Cascade implements ModInitializer {
	public static final String MOD_ID = "cascade";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		CascadeConfig.load();
		VeinMiner.init();

		PayloadTypeRegistry.serverboundPlay().register(KeyStatePayload.TYPE, KeyStatePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ConfigUpdatePayload.TYPE, ConfigUpdatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ConfigSyncPayload.TYPE, ConfigSyncPayload.CODEC);

		ServerPlayNetworking.registerGlobalReceiver(KeyStatePayload.TYPE,
				(payload, ctx) -> VeinMiner.setState(ctx.player(), payload.held(), Shape.byId(payload.shape()), payload.size()));
		ServerPlayNetworking.registerGlobalReceiver(ConfigUpdatePayload.TYPE, (payload, ctx) -> {
			ServerPlayer player = ctx.player();
			if (!canEditConfig(player)) {
				LOGGER.warn("{} tried to change the Cascade config without permission", player.getPlainTextName());
				return;
			}
			CascadeConfig updated = CascadeConfig.fromJson(payload.json());
			if (updated == null) return;
			CascadeConfig.apply(updated);
			LOGGER.info("{} updated the Cascade config", player.getPlainTextName());
			syncAll(ctx.server());
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> syncConfig(handler.player));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> VeinMiner.onDisconnect(handler.player));

		PlayerBlockBreakEvents.AFTER.register(VeinMiner::onBlockBroken);
		UseBlockCallback.EVENT.register(AreaActions::onUseBlock);

		ServerLifecycleEvents.SERVER_STARTING.register(server -> CascadeConfig.load());

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(Commands.literal("cascade")
						.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
						.then(Commands.literal("reload").executes(ctx -> {
							CascadeConfig.load();
							syncAll(ctx.getSource().getServer());
							ctx.getSource().sendSuccess(() -> Component.translatable("cascade.msg.reloaded"), true);
							return Command.SINGLE_SUCCESS;
						}))));

		LOGGER.info("Cascade loaded");
	}

	private static void syncConfig(ServerPlayer player) {
		if (ServerPlayNetworking.canSend(player, ConfigSyncPayload.TYPE)) {
			ServerPlayNetworking.send(player, ConfigSyncPayload.of(CascadeConfig.get(), canEditConfig(player)));
		}
	}

	/** Operators, and the owner of a singleplayer/LAN world, may edit the server config. */
	public static boolean canEditConfig(ServerPlayer player) {
		return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
				|| player.level().getServer().isSingleplayerOwner(player.nameAndId());
	}

	private static void syncAll(MinecraftServer server) {
		for (ServerPlayer player : PlayerLookup.all(server)) syncConfig(player);
	}
}
