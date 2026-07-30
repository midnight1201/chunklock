package net.midnight.chunklock.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ChunkPos;
import net.midnight.Chunklock;

public record ChunkBorderInteractPayload(ChunkPos pos, Action action, InteractionHand hand)
		implements CustomPacketPayload {
	public enum Action {
		USE,
		PICK
	}

	public static final Type<ChunkBorderInteractPayload> TYPE =
			new Type<>(Chunklock.id("chunk_border_interact"));

	public static final StreamCodec<RegistryFriendlyByteBuf, ChunkBorderInteractPayload> CODEC =
			StreamCodec.of(ChunkBorderInteractPayload::write, ChunkBorderInteractPayload::read);

	private static void write(RegistryFriendlyByteBuf buf, ChunkBorderInteractPayload payload) {
		buf.writeLong(payload.pos().pack());
		buf.writeByte(payload.action().ordinal());
		buf.writeByte(payload.hand().ordinal());
	}

	private static ChunkBorderInteractPayload read(RegistryFriendlyByteBuf buf) {
		ChunkPos pos = ChunkPos.unpack(buf.readLong());
		int actionOrd = Byte.toUnsignedInt(buf.readByte());
		int handOrd = Byte.toUnsignedInt(buf.readByte());
		Action[] actions = Action.values();
		InteractionHand[] hands = InteractionHand.values();
		if (actionOrd >= actions.length || handOrd >= hands.length) {
			throw new IllegalArgumentException(
					"Invalid ChunkBorderInteractPayload ordinals: action=" + actionOrd + " hand=" + handOrd
			);
		}
		return new ChunkBorderInteractPayload(pos, actions[actionOrd], hands[handOrd]);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
