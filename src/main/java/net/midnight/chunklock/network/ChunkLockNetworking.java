package net.midnight.chunklock.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.midnight.chunklock.ChunklockGameRules;
import net.midnight.chunklock.state.ChunkData;
import net.midnight.chunklock.state.ChunkLockManager;
import net.midnight.chunklock.state.ChunkLockState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;

public final class ChunkLockNetworking {
	public static final int SYNC_RADIUS = 8;

	private ChunkLockNetworking() {}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(LockedChunksPayload.TYPE, LockedChunksPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ChunkBorderInteractPayload.TYPE, ChunkBorderInteractPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ChunkBorderInteractPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			context.server().execute(() -> {
				ServerLevel level = player.level();
				ChunkPos pos = payload.pos();
				if (!ChunkLockManager.isLocked(level, pos)) {
					return;
				}
				if (!ChunkLockManager.isWithinInteractionRange(player, pos)) {
					return;
				}

				if (payload.action() == ChunkBorderInteractPayload.Action.PICK) {
					ChunkLockManager.tryPickLockedChunkCost(player, level, pos);
				} else {
					ChunkLockManager.tryPayToUnlock(player, level, pos, payload.hand());
				}
			});
		});
	}

	public static void syncToPlayer(ServerPlayer player) {
		ServerLevel level = player.level();
		MinecraftServer server = level.getServer();
		boolean disabled = server != null && !ChunkLockManager.isEnabled(server);
		boolean creativeBypassCollision =
				level.getGameRules().get(ChunklockGameRules.CREATIVE_BYPASS_COLLISION);
		if (disabled) {
			ServerPlayNetworking.send(
					player,
					new LockedChunksPayload(true, creativeBypassCollision, List.of(), List.of())
			);
			return;
		}

		ChunkLockState state = ChunkLockManager.getState(level);
		ChunkPos center = player.chunkPosition();

		List<LockedChunksPayload.LockedEntry> locked = new ArrayList<>();
		List<ChunkPos> unlocked = new ArrayList<>();
		for (int dx = -SYNC_RADIUS; dx <= SYNC_RADIUS; dx++) {
			for (int dz = -SYNC_RADIUS; dz <= SYNC_RADIUS; dz++) {
				ChunkPos pos = new ChunkPos(center.x() + dx, center.z() + dz);
				ChunkData data = state.get(pos).orElse(null);
				if (data == null) {
					continue;
				}
				if (data.locked()) {
					locked.add(new LockedChunksPayload.LockedEntry(pos, data.costItem(), data.remainingCount()));
				} else {
					unlocked.add(pos);
				}
			}
		}

		ServerPlayNetworking.send(
				player,
				new LockedChunksPayload(false, creativeBypassCollision, locked, unlocked)
		);
	}

	public static void syncToTrackingPlayers(ServerLevel level, ChunkPos changed) {
		for (ServerPlayer player : level.players()) {
			ChunkPos playerChunk = player.chunkPosition();
			if (Math.abs(playerChunk.x() - changed.x()) <= SYNC_RADIUS
					&& Math.abs(playerChunk.z() - changed.z()) <= SYNC_RADIUS) {
				syncToPlayer(player);
			}
		}
	}

	public static void syncToPlayers(ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			syncToPlayer(player);
		}
	}
}
