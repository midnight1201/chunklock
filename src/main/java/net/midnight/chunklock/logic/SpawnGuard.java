package net.midnight.chunklock.logic;

import net.midnight.chunklock.state.ChunkLockManager;
import net.midnight.chunklock.state.ChunkLockState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.PlayerSpawnFinder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * Spawn safety: clamps {@code respawnRadius} while locked neighbors surround world spawn,
 * and relocates join/respawn if the player still lands outside unlocked land.
 */
public final class SpawnGuard {
	private static final int VANILLA_RESPAWN_RADIUS = 10;

	private SpawnGuard() {}

	/**
	 * Use vanilla scatter radius only when the world-spawn chunk and all four cardinal
	 * neighbors are unlocked; otherwise force radius 0 so respawn stays on spawn chunk.
	 */
	public static void updateRespawnRadius(ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD) {
			return;
		}

		MinecraftServer server = level.getServer();
		if (server == null) {
			return;
		}

		if (!ChunkLockManager.isEnabled(server)) {
			int current = level.getGameRules().get(GameRules.RESPAWN_RADIUS);
			if (current != VANILLA_RESPAWN_RADIUS) {
				level.getGameRules().set(GameRules.RESPAWN_RADIUS, VANILLA_RESPAWN_RADIUS, server);
			}
			return;
		}

		ChunkPos spawnChunk = ChunkPos.containing(level.getRespawnData().pos());
		ChunkLockState state = ChunkLockManager.getState(level);

		int radius = VANILLA_RESPAWN_RADIUS;
		if (!state.isUnlocked(spawnChunk)) {
			radius = 0;
		} else {
			for (ChunkPos neighbor : ChunkLockManager.cardinalNeighbors(spawnChunk)) {
				if (!state.isUnlocked(neighbor)) {
					radius = 0;
					break;
				}
			}
		}

		int current = level.getGameRules().get(GameRules.RESPAWN_RADIUS);
		if (current != radius) {
			level.getGameRules().set(GameRules.RESPAWN_RADIUS, radius, server);
		}
	}

	/**
	 * If the player is not standing in an unlocked chunk, move them to the
	 * unlocked world-spawn chunk (overworld).
	 */
	public static void ensureInUnlockedChunk(ServerPlayer player) {
		ServerLevel level = player.level();
		if (ChunkLockManager.isUnlocked(level, player.chunkPosition())) {
			return;
		}

		MinecraftServer server = level.getServer();
		if (server == null) {
			return;
		}

		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return;
		}

		ChunkPos home = homeUnlockedChunk(overworld);
		if (home == null) {
			return;
		}

		BlockPos spawnBlock = PlayerSpawnFinder.getSpawnPosInChunk(overworld, home);
		Vec3 pos = Vec3.atBottomCenterOf(spawnBlock);
		float yaw = overworld.getRespawnData().yaw();
		float pitch = overworld.getRespawnData().pitch();

		player.teleportTo(overworld, pos.x, pos.y, pos.z, Set.of(), yaw, pitch, true);
	}

	private static ChunkPos homeUnlockedChunk(ServerLevel overworld) {
		BlockPos worldSpawn = overworld.getRespawnData().pos();
		ChunkPos spawnChunk = ChunkPos.containing(worldSpawn);
		if (ChunkLockManager.isUnlocked(overworld, spawnChunk)) {
			return spawnChunk;
		}

		ChunkLockState state = ChunkLockManager.getState(overworld);
		for (long packed : state.knownPackedChunks()) {
			ChunkPos pos = ChunkPos.unpack(packed);
			if (state.isUnlocked(pos)) {
				return pos;
			}
		}
		return null;
	}
}
