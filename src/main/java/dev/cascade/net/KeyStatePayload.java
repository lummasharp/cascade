package dev.cascade.net;

import dev.cascade.Cascade;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client -> server: the vein-mine key was pressed/released, which shape is selected and its size (0 = auto). */
public record KeyStatePayload(boolean held, int shape, int size) implements CustomPacketPayload {
	public static final Type<KeyStatePayload> TYPE = new Type<>(Cascade.id("key_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, KeyStatePayload> CODEC =
			StreamCodec.composite(
					ByteBufCodecs.BOOL, KeyStatePayload::held,
					ByteBufCodecs.VAR_INT, KeyStatePayload::shape,
					ByteBufCodecs.VAR_INT, KeyStatePayload::size,
					KeyStatePayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
