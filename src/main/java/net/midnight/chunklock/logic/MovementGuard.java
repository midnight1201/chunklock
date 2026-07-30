package net.midnight.chunklock.logic;

import net.midnight.chunklock.state.ChunkLockManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * World-border style restrictions (server authority).
 *
 * Soft wall while in unlocked chunks. Fresh entry into restricted (locked/unknown)
 * is ejected. Once committed inside restricted, free movement + out-of-border damage.
 */
public final class MovementGuard {
	private static final double DAMAGE_PER_BLOCK = 0.2;
	private static final Map<UUID, Boolean> WAS_IN_RESTRICTED = new HashMap<>();

	private MovementGuard() {}

	public static void onJoin(ServerPlayer player) {
		WAS_IN_RESTRICTED.put(player.getUUID(), ChunkLockManager.isRestricted(player.level(), player.chunkPosition()));
	}

	public static void onDisconnect(ServerPlayer player) {
		WAS_IN_RESTRICTED.remove(player.getUUID());
	}

	public static void onRespawn(ServerPlayer player) {
		WAS_IN_RESTRICTED.put(player.getUUID(), ChunkLockManager.isRestricted(player.level(), player.chunkPosition()));
	}

	public static void tick(ServerPlayer player) {
		ServerLevel level = player.level();
		// When riding, motion/collision live on the vehicle — constrain that entity.
		Entity moving = player.getRootVehicle();
		ChunkPos chunk = moving.chunkPosition();
		boolean inRestricted = ChunkLockManager.isRestricted(level, chunk);
		UUID id = player.getUUID();

		// Keep presence tracking updated in spectator so survival/creative drop-in
		// is treated as already-inside (damage, no eject), not as a fresh entry.
		if (player.gameMode() == GameType.SPECTATOR) {
			WAS_IN_RESTRICTED.put(id, inRestricted);
			return;
		}

		boolean wasInRestricted = WAS_IN_RESTRICTED.getOrDefault(id, false);

		if (inRestricted) {
			if (!wasInRestricted) {
				// Just crossed in from unlocked (walk / fly / ride) → push back out.
				if (ChunkWallCollision.ejectToNearestUnlocked(
						moving,
						(lvl, pos) -> ChunkLockManager.isRestricted((ServerLevel) lvl, pos)
				)) {
					WAS_IN_RESTRICTED.put(id, false);
					return;
				}
			} else {
				damageOutside(player);
			}
			WAS_IN_RESTRICTED.put(id, true);
			return;
		}

		WAS_IN_RESTRICTED.put(id, false);
		ChunkWallCollision.blockEntryIntoLockedNeighbors(
				moving,
				(lvl, pos) -> ChunkLockManager.isRestricted((ServerLevel) lvl, pos)
		);
	}

	private static void damageOutside(ServerPlayer player) {
		GameType mode = player.gameMode();
		if (mode != GameType.SURVIVAL && mode != GameType.ADVENTURE) {
			return;
		}

		double distance = distancePastSafeEdge(player);
		float damage = (float) Math.max(1, Mth.floor(distance * DAMAGE_PER_BLOCK));
		player.hurtServer(player.level(), player.damageSources().outOfBorder(), damage);
	}

	private static double distancePastSafeEdge(ServerPlayer player) {
		ServerLevel level = player.level();
		ChunkPos here = player.chunkPosition();
		double x = player.getX();
		double z = player.getZ();
		double best = Double.POSITIVE_INFINITY;

		ChunkPos[] neighbors = {
				new ChunkPos(here.x() - 1, here.z()),
				new ChunkPos(here.x() + 1, here.z()),
				new ChunkPos(here.x(), here.z() - 1),
				new ChunkPos(here.x(), here.z() + 1)
		};

		for (ChunkPos neighbor : neighbors) {
			if (!ChunkLockManager.isUnlocked(level, neighbor)) {
				continue;
			}
			// Distance inward from the shared face with an unlocked neighbor.
			if (neighbor.x() == here.x() + 1) {
				best = Math.min(best, (here.getMaxBlockX() + 1.0) - x);
			} else if (neighbor.x() == here.x() - 1) {
				best = Math.min(best, x - here.getMinBlockX());
			} else if (neighbor.z() == here.z() + 1) {
				best = Math.min(best, (here.getMaxBlockZ() + 1.0) - z);
			} else if (neighbor.z() == here.z() - 1) {
				best = Math.min(best, z - here.getMinBlockZ());
			}
		}

		if (best == Double.POSITIVE_INFINITY) {
			return 1.0;
		}
		return Math.max(1.0, best);
	}
}
