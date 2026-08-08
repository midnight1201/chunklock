package net.midnight.chunklock.logic;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Shared soft-wall math used by server and client.
 */
public final class ChunkWallCollision {
	private ChunkWallCollision() {}

	/**
	 * While standing in an unlocked chunk, prevent the hitbox (and this tick's
	 * horizontal motion) from crossing into a restricted (locked/unknown) neighbor.
	 */
	public static void blockEntryIntoLockedNeighbors(Player player, BiPredicate<Level, ChunkPos> isRestricted) {
		blockEntryIntoLockedNeighbors((Entity) player, isRestricted);
	}

	/**
	 * While in an unlocked chunk, prevent the entity from crossing into a restricted neighbor
	 * (cardinal and diagonal — corners otherwise clip through under high speed / ping).
	 */
	public static void blockEntryIntoLockedNeighbors(Entity entity, BiPredicate<Level, ChunkPos> isRestricted) {
		Level level = entity.level();
		ChunkPos here = entity.chunkPosition();
		if (isRestricted.test(level, here)) {
			return;
		}

		AABB box = entity.getBoundingBox();
		Vec3 velocity = entity.getDeltaMovement();
		double vx = velocity.x;
		double vz = velocity.z;

		double dx = 0.0;
		double dz = 0.0;

		double east = here.getMaxBlockX() + 1.0;
		double west = here.getMinBlockX();
		double south = here.getMaxBlockZ() + 1.0;
		double north = here.getMinBlockZ();

		boolean eastLocked = isRestricted.test(level, new ChunkPos(here.x() + 1, here.z()));
		boolean westLocked = isRestricted.test(level, new ChunkPos(here.x() - 1, here.z()));
		boolean southLocked = isRestricted.test(level, new ChunkPos(here.x(), here.z() + 1));
		boolean northLocked = isRestricted.test(level, new ChunkPos(here.x(), here.z() - 1));
		boolean southEastLocked = isRestricted.test(level, new ChunkPos(here.x() + 1, here.z() + 1));
		boolean southWestLocked = isRestricted.test(level, new ChunkPos(here.x() - 1, here.z() + 1));
		boolean northEastLocked = isRestricted.test(level, new ChunkPos(here.x() + 1, here.z() - 1));
		boolean northWestLocked = isRestricted.test(level, new ChunkPos(here.x() - 1, here.z() - 1));

		if (eastLocked) {
			Clamp x = clampAxis(box.maxX, vx, east, true);
			dx += x.delta;
			vx = x.velocity;
		}
		if (westLocked) {
			Clamp x = clampAxis(box.minX, vx, west, false);
			dx += x.delta;
			vx = x.velocity;
		}
		if (southLocked) {
			Clamp z = clampAxis(box.maxZ, vz, south, true);
			dz += z.delta;
			vz = z.velocity;
		}
		if (northLocked) {
			Clamp z = clampAxis(box.minZ, vz, north, false);
			dz += z.delta;
			vz = z.velocity;
		}

		// Diagonal: hitbox can overlap a locked corner while feet stay in unlocked.
		// Skip when both adjacent cardinals are already locked — those clamps fully contain the box.
		if (southEastLocked && !eastLocked && !southLocked) {
			CornerClamp c = clampDiagonalCorner(box.maxX, box.maxZ, vx, vz, east, south, true, true);
			dx += c.dx;
			dz += c.dz;
			vx = c.vx;
			vz = c.vz;
		}
		if (southWestLocked && !westLocked && !southLocked) {
			CornerClamp c = clampDiagonalCorner(box.minX, box.maxZ, vx, vz, west, south, false, true);
			dx += c.dx;
			dz += c.dz;
			vx = c.vx;
			vz = c.vz;
		}
		if (northEastLocked && !eastLocked && !northLocked) {
			CornerClamp c = clampDiagonalCorner(box.maxX, box.minZ, vx, vz, east, north, true, false);
			dx += c.dx;
			dz += c.dz;
			vx = c.vx;
			vz = c.vz;
		}
		if (northWestLocked && !westLocked && !northLocked) {
			CornerClamp c = clampDiagonalCorner(box.minX, box.minZ, vx, vz, west, north, false, false);
			dx += c.dx;
			dz += c.dz;
			vx = c.vx;
			vz = c.vz;
		}

		if (dx == 0.0 && dz == 0.0 && vx == velocity.x && vz == velocity.z) {
			return;
		}

		if (dx != 0.0 || dz != 0.0) {
			// Soft nudge only — teleportTo every tick cancels falling while held against the wall.
			entity.setPos(entity.getX() + dx, entity.getY(), entity.getZ() + dz);
		}
		entity.setDeltaMovement(vx, velocity.y, vz);
	}

	/**
	 * Push an entity that just entered a restricted chunk back to the nearest unlocked
	 * neighbor face (cardinal or diagonal). Falls back to a short ring search.
	 * Returns false if there is no unlocked neighbor nearby.
	 */
	public static boolean ejectToNearestUnlocked(Entity entity, BiPredicate<Level, ChunkPos> isRestricted) {
		Level level = entity.level();
		ChunkPos here = entity.chunkPosition();
		if (!isRestricted.test(level, here)) {
			return false;
		}

		double x = entity.getX();
		double z = entity.getZ();
		double y = entity.getY();
		double vx = entity.getDeltaMovement().x;
		double vz = entity.getDeltaMovement().z;
		double vy = entity.getDeltaMovement().y;

		double bestDepth = Double.POSITIVE_INFINITY;
		double outX = x;
		double outZ = z;
		double outVx = vx;
		double outVz = vz;

		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (dx == 0 && dz == 0) {
					continue;
				}
				ChunkPos neighbor = new ChunkPos(here.x() + dx, here.z() + dz);
				if (isRestricted.test(level, neighbor)) {
					continue;
				}

				double candidateX = x;
				double candidateZ = z;
				double candidateVx = vx;
				double candidateVz = vz;
				double depth;

				if (dx == 0 || dz == 0) {
					// Cardinal face
					if (dx == 1) {
						depth = (here.getMaxBlockX() + 1.0) - x;
						candidateX = here.getMaxBlockX() + 1.0 + 0.001;
						if (candidateVx < 0.0) {
							candidateVx = 0.0;
						}
					} else if (dx == -1) {
						depth = x - here.getMinBlockX();
						candidateX = here.getMinBlockX() - 0.001;
						if (candidateVx > 0.0) {
							candidateVx = 0.0;
						}
					} else if (dz == 1) {
						depth = (here.getMaxBlockZ() + 1.0) - z;
						candidateZ = here.getMaxBlockZ() + 1.0 + 0.001;
						if (candidateVz < 0.0) {
							candidateVz = 0.0;
						}
					} else {
						depth = z - here.getMinBlockZ();
						candidateZ = here.getMinBlockZ() - 0.001;
						if (candidateVz > 0.0) {
							candidateVz = 0.0;
						}
					}
				} else {
					// Diagonal corner
					double depthX = dx > 0 ? (here.getMaxBlockX() + 1.0) - x : x - here.getMinBlockX();
					double depthZ = dz > 0 ? (here.getMaxBlockZ() + 1.0) - z : z - here.getMinBlockZ();
					depth = Math.max(depthX, depthZ);
					candidateX = dx > 0 ? here.getMaxBlockX() + 1.0 + 0.001 : here.getMinBlockX() - 0.001;
					candidateZ = dz > 0 ? here.getMaxBlockZ() + 1.0 + 0.001 : here.getMinBlockZ() - 0.001;
					if (dx > 0 && candidateVx < 0.0) {
						candidateVx = 0.0;
					} else if (dx < 0 && candidateVx > 0.0) {
						candidateVx = 0.0;
					}
					if (dz > 0 && candidateVz < 0.0) {
						candidateVz = 0.0;
					} else if (dz < 0 && candidateVz > 0.0) {
						candidateVz = 0.0;
					}
				}

				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = candidateX;
					outZ = candidateZ;
					outVx = candidateVx;
					outVz = candidateVz;
				}
			}
		}

		if (bestDepth == Double.POSITIVE_INFINITY) {
			Exit exit = findNearbyUnlockedExit(level, here, x, z, isRestricted);
			if (exit == null) {
				return false;
			}
			outX = exit.x;
			outZ = exit.z;
			outVx = 0.0;
			outVz = 0.0;
		}

		teleportOrSetPos(entity, outX, y, outZ);
		entity.setDeltaMovement(outVx, vy, outVz);
		return true;
	}

	/** Snap a player/entity to an explicit safe position (server uses teleport for client sync). */
	public static void snapTo(Entity entity, Vec3 pos) {
		teleportOrSetPos(entity, pos.x, pos.y, pos.z);
		Vec3 motion = entity.getDeltaMovement();
		entity.setDeltaMovement(0.0, motion.y, 0.0);
	}

	/** Hard correction — force a teleport packet so high-ping clients don't keep walking past. */
	private static void teleportOrSetPos(Entity entity, double x, double y, double z) {
		if (entity instanceof ServerPlayer player) {
			player.teleportTo(player.level(), x, y, z, Set.of(), player.getYRot(), player.getXRot(), true);
			return;
		}
		entity.setPos(x, y, z);
	}

	private static Clamp clampAxis(double edge, double velocity, double plane, boolean positiveSide) {
		if (positiveSide) {
			if (edge > plane) {
				return new Clamp(plane - edge, Math.min(velocity, 0.0));
			}
			if (velocity > 0.0 && edge + velocity > plane) {
				return new Clamp(0.0, plane - edge);
			}
		} else {
			if (edge < plane) {
				return new Clamp(plane - edge, Math.max(velocity, 0.0));
			}
			if (velocity < 0.0 && edge + velocity < plane) {
				return new Clamp(0.0, plane - edge);
			}
		}
		return new Clamp(0.0, velocity);
	}

	/**
	 * Prevent the hitbox from occupying the diagonal locked quadrant. Only clamps when
	 * both axes would cross their planes (otherwise a cardinal unlocked neighbor is fine).
	 */
	private static CornerClamp clampDiagonalCorner(
			double edgeX,
			double edgeZ,
			double vx,
			double vz,
			double planeX,
			double planeZ,
			boolean positiveX,
			boolean positiveZ
	) {
		boolean pastX = positiveX ? edgeX > planeX : edgeX < planeX;
		boolean pastZ = positiveZ ? edgeZ > planeZ : edgeZ < planeZ;
		boolean willX = positiveX ? vx > 0.0 && edgeX + vx > planeX : vx < 0.0 && edgeX + vx < planeX;
		boolean willZ = positiveZ ? vz > 0.0 && edgeZ + vz > planeZ : vz < 0.0 && edgeZ + vz < planeZ;

		boolean overlaps = (pastX || willX) && (pastZ || willZ);
		if (!overlaps) {
			return new CornerClamp(0.0, 0.0, vx, vz);
		}

		double dx = 0.0;
		double dz = 0.0;
		double outVx = vx;
		double outVz = vz;

		if (pastX) {
			dx = planeX - edgeX;
			outVx = positiveX ? Math.min(outVx, 0.0) : Math.max(outVx, 0.0);
		} else if (willX) {
			outVx = planeX - edgeX;
		}
		if (pastZ) {
			dz = planeZ - edgeZ;
			outVz = positiveZ ? Math.min(outVz, 0.0) : Math.max(outVz, 0.0);
		} else if (willZ) {
			outVz = planeZ - edgeZ;
		}
		return new CornerClamp(dx, dz, outVx, outVz);
	}

	private static Exit findNearbyUnlockedExit(
			Level level,
			ChunkPos here,
			double x,
			double z,
			BiPredicate<Level, ChunkPos> isRestricted
	) {
		Exit best = null;
		double bestDist = Double.POSITIVE_INFINITY;
		for (int radius = 2; radius <= 8; radius++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
						continue;
					}
					ChunkPos neighbor = new ChunkPos(here.x() + dx, here.z() + dz);
					if (isRestricted.test(level, neighbor)) {
						continue;
					}
					double cx = neighbor.getMiddleBlockX() + 0.5;
					double cz = neighbor.getMiddleBlockZ() + 0.5;
					double dist = (cx - x) * (cx - x) + (cz - z) * (cz - z);
					if (dist < bestDist) {
						bestDist = dist;
						best = new Exit(cx, cz);
					}
				}
			}
			if (best != null) {
				return best;
			}
		}
		return null;
	}

	private record Clamp(double delta, double velocity) {}

	private record CornerClamp(double dx, double dz, double vx, double vz) {}

	private record Exit(double x, double z) {}
}
