package net.midnight.chunklock.logic;

import net.midnight.chunklock.ChunklockGameRules;
import net.midnight.chunklock.state.ChunkLockManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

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
	/** Last feet position while confirmed inside an unlocked chunk (lag / corner fallback). */
	private static final Map<UUID, Vec3> LAST_SAFE_POS = new HashMap<>();

	private MovementGuard() {}

	public static void onJoin(ServerPlayer player) {
		WAS_IN_RESTRICTED.put(player.getUUID(), ChunkLockManager.isRestricted(player.level(), player.chunkPosition()));
		if (!ChunkLockManager.isRestricted(player.level(), player.chunkPosition())) {
			LAST_SAFE_POS.put(player.getUUID(), player.position());
		} else {
			LAST_SAFE_POS.remove(player.getUUID());
		}
	}

	public static void onDisconnect(ServerPlayer player) {
		WAS_IN_RESTRICTED.remove(player.getUUID());
		LAST_SAFE_POS.remove(player.getUUID());
	}

	public static void onRespawn(ServerPlayer player) {
		WAS_IN_RESTRICTED.put(player.getUUID(), ChunkLockManager.isRestricted(player.level(), player.chunkPosition()));
		if (!ChunkLockManager.isRestricted(player.level(), player.chunkPosition())) {
			LAST_SAFE_POS.put(player.getUUID(), player.position());
		} else {
			LAST_SAFE_POS.remove(player.getUUID());
		}
	}

	public static void tick(ServerPlayer player) {
		ServerLevel level = player.level();
		// When riding, motion/collision live on the vehicle — constrain that entity.
		Entity moving = player.getRootVehicle();
		ChunkPos chunk = moving.chunkPosition();
		boolean inRestricted = ChunkLockManager.isRestricted(level, chunk);
		UUID id = player.getUUID();

		// Keep presence tracking updated while collision is bypassed so changing mode
		// inside a restricted chunk behaves like an intentional drop-in, not fresh entry.
		boolean bypassesCollision = player.gameMode() == GameType.SPECTATOR
				|| player.gameMode() == GameType.CREATIVE
				&& level.getGameRules().get(ChunklockGameRules.CREATIVE_BYPASS_COLLISION);
		if (bypassesCollision) {
			WAS_IN_RESTRICTED.put(id, inRestricted);
			return;
		}

		boolean wasInRestricted = WAS_IN_RESTRICTED.getOrDefault(id, false);

		if (inRestricted) {
			if (!wasInRestricted) {
				// Just crossed in from unlocked (walk / fly / ride / corner clip) → push back out.
				if (ChunkWallCollision.ejectToNearestUnlocked(
						moving,
						(lvl, pos) -> ChunkLockManager.isRestricted((ServerLevel) lvl, pos)
				)) {
					WAS_IN_RESTRICTED.put(id, false);
					rememberSafe(id, moving);
					return;
				}
				Vec3 safe = LAST_SAFE_POS.get(id);
				if (safe != null) {
					ChunkWallCollision.snapTo(moving, safe);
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
		// Record after soft-wall so safe pos stays on the unlocked side of the border.
		rememberSafe(id, moving);
	}

	private static void rememberSafe(UUID id, Entity moving) {
		if (!ChunkLockManager.isRestricted((ServerLevel) moving.level(), moving.chunkPosition())) {
			LAST_SAFE_POS.put(id, moving.position());
		}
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

		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (dx == 0 && dz == 0) {
					continue;
				}
				ChunkPos neighbor = new ChunkPos(here.x() + dx, here.z() + dz);
				if (!ChunkLockManager.isUnlocked(level, neighbor)) {
					continue;
				}
				if (dx != 0 && dz != 0) {
					double depthX = dx > 0 ? (here.getMaxBlockX() + 1.0) - x : x - here.getMinBlockX();
					double depthZ = dz > 0 ? (here.getMaxBlockZ() + 1.0) - z : z - here.getMinBlockZ();
					best = Math.min(best, Math.max(1.0, Math.max(depthX, depthZ)));
					continue;
				}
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
		}

		if (best == Double.POSITIVE_INFINITY) {
			return 1.0;
		}
		return Math.max(1.0, best);
	}
}
