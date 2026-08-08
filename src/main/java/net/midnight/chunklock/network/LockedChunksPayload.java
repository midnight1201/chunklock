package net.midnight.chunklock.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.midnight.Chunklock;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Snapshot of known locked (with costs) and unlocked chunks near the player.
 */
public record LockedChunksPayload(
		boolean disabled,
		boolean creativeBypassCollision,
		List<LockedEntry> lockedChunks,
		List<ChunkPos> unlockedChunks
)
		implements CustomPacketPayload {

	public record LockedEntry(ChunkPos pos, Optional<Identifier> costItem, int remainingCount) {}

	public static final CustomPacketPayload.Type<LockedChunksPayload> TYPE =
			new CustomPacketPayload.Type<>(Chunklock.id("locked_chunks"));

	public static final StreamCodec<RegistryFriendlyByteBuf, LockedChunksPayload> CODEC =
			StreamCodec.of(LockedChunksPayload::write, LockedChunksPayload::read);

	private static void write(RegistryFriendlyByteBuf buf, LockedChunksPayload payload) {
		buf.writeBoolean(payload.disabled());
		buf.writeBoolean(payload.creativeBypassCollision());
		buf.writeVarInt(payload.lockedChunks().size());
		for (LockedEntry entry : payload.lockedChunks()) {
			buf.writeLong(entry.pos().pack());
			buf.writeBoolean(entry.costItem().isPresent());
			entry.costItem().ifPresent(buf::writeIdentifier);
			buf.writeVarInt(entry.remainingCount());
		}
		buf.writeVarInt(payload.unlockedChunks().size());
		for (ChunkPos pos : payload.unlockedChunks()) {
			buf.writeLong(pos.pack());
		}
	}

	private static LockedChunksPayload read(RegistryFriendlyByteBuf buf) {
		boolean disabled = buf.readBoolean();
		boolean creativeBypassCollision = buf.readBoolean();
		int lockedSize = buf.readVarInt();
		List<LockedEntry> locked = new ArrayList<>(lockedSize);
		for (int i = 0; i < lockedSize; i++) {
			ChunkPos pos = ChunkPos.unpack(buf.readLong());
			Optional<Identifier> cost = buf.readBoolean()
					? Optional.of(buf.readIdentifier())
					: Optional.empty();
			int remaining = buf.readVarInt();
			locked.add(new LockedEntry(pos, cost, remaining));
		}
		int unlockedSize = buf.readVarInt();
		List<ChunkPos> unlocked = new ArrayList<>(unlockedSize);
		for (int i = 0; i < unlockedSize; i++) {
			unlocked.add(ChunkPos.unpack(buf.readLong()));
		}
		return new LockedChunksPayload(disabled, creativeBypassCollision, locked, unlocked);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
