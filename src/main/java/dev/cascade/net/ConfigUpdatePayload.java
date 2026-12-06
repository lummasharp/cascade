package dev.cascade.net;

import dev.cascade.Cascade;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client -> server: a new config from the settings screen. Only accepted from operators. */
public record ConfigUpdatePayload(String json) implements CustomPacketPayload {
	public static final Type<ConfigUpdatePayload> TYPE = new Type<>(Cascade.id("config_update"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ConfigUpdatePayload> CODEC =
			StreamCodec.composite(ByteBufCodecs.stringUtf8(1 << 15), ConfigUpdatePayload::json, ConfigUpdatePayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
