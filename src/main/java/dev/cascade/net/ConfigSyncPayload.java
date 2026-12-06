package dev.cascade.net;

import dev.cascade.Cascade;
import dev.cascade.config.CascadeConfig;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server -> client: the full server config (as JSON) and whether this player may edit it.
 * Drives the client preview and the settings screen.
 */
public record ConfigSyncPayload(String json, boolean canEdit) implements CustomPacketPayload {
	public static final Type<ConfigSyncPayload> TYPE = new Type<>(Cascade.id("config_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ConfigSyncPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.stringUtf8(1 << 15), ConfigSyncPayload::json,
			ByteBufCodecs.BOOL, ConfigSyncPayload::canEdit,
			ConfigSyncPayload::new);

	public static ConfigSyncPayload of(CascadeConfig config, boolean canEdit) {
		return new ConfigSyncPayload(config.toJson(), canEdit);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
