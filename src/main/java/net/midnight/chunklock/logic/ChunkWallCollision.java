package net.midnight.chunklock.logic;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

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
	 * While in an unlocked chunk, prevent the entity from crossing into a restricted neighbor.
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

		if (isRestricted.test(level, new ChunkPos(here.x() + 1, here.z()))) {
			double plane = here.getMaxBlockX() + 1.0;
			if (box.maxX > plane) {
				dx += plane - box.maxX;
				vx = Math.min(vx, 0.0);
			} else if (vx > 0.0 && box.maxX + vx > plane) {
				vx = plane - box.maxX;
			}
		}
		if (isRestricted.test(level, new ChunkPos(here.x() - 1, here.z()))) {
			double plane = here.getMinBlockX();
			if (box.minX < plane) {
				dx += plane - box.minX;
				vx = Math.max(vx, 0.0);
			} else if (vx < 0.0 && box.minX + vx < plane) {
				vx = plane - box.minX;
			}
		}
		if (isRestricted.test(level, new ChunkPos(here.x(), here.z() + 1))) {
			double plane = here.getMaxBlockZ() + 1.0;
			if (box.maxZ > plane) {
				dz += plane - box.maxZ;
				vz = Math.min(vz, 0.0);
			} else if (vz > 0.0 && box.maxZ + vz > plane) {
				vz = plane - box.maxZ;
			}
		}
		if (isRestricted.test(level, new ChunkPos(here.x(), here.z() - 1))) {
			double plane = here.getMinBlockZ();
			if (box.minZ < plane) {
				dz += plane - box.minZ;
				vz = Math.max(vz, 0.0);
			} else if (vz < 0.0 && box.minZ + vz < plane) {
				vz = plane - box.minZ;
			}
		}

		if (dx == 0.0 && dz == 0.0 && vx == velocity.x && vz == velocity.z) {
			return;
		}

		if (dx != 0.0 || dz != 0.0) {
			entity.setPos(entity.getX() + dx, entity.getY(), entity.getZ() + dz);
		}
		entity.setDeltaMovement(vx, velocity.y, vz);
	}

	/**
	 * Push an entity that just entered a restricted chunk back to the nearest unlocked
	 * neighbor face. No depth cap — used for walk-in, ride-in, and fast creative fly-in.
	 * Returns false if there is no unlocked neighbor (fully enclosed / deep spawn).
	 */
	public static boolean ejectToNearestUnlocked(Entity entity, BiPredicate<Level, ChunkPos> isRestricted) {
		Level level = entity.level();
		ChunkPos here = entity.chunkPosition();
		if (!isRestricted.test(level, here)) {
			return false;
		}

		double x = entity.getX();
		double z = entity.getZ();

		ChunkPos[] neighbors = {
				new ChunkPos(here.x() - 1, here.z()),
				new ChunkPos(here.x() + 1, here.z()),
				new ChunkPos(here.x(), here.z() - 1),
				new ChunkPos(here.x(), here.z() + 1)
		};

		double bestDepth = Double.POSITIVE_INFINITY;
		double outX = x;
		double outZ = z;
		double vx = entity.getDeltaMovement().x;
		double vz = entity.getDeltaMovement().z;

		for (ChunkPos neighbor : neighbors) {
			if (isRestricted.test(level, neighbor)) {
				continue;
			}
			// Unlocked neighbor is EAST of this restricted chunk → exit through the east face.
			if (neighbor.x() == here.x() + 1) {
				double depth = (here.getMaxBlockX() + 1.0) - x;
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = here.getMaxBlockX() + 1.0 + 0.001;
					outZ = z;
					if (vx < 0.0) {
						vx = 0.0;
					}
				}
			} else if (neighbor.x() == here.x() - 1) {
				double depth = x - here.getMinBlockX();
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = here.getMinBlockX() - 0.001;
					outZ = z;
					if (vx > 0.0) {
						vx = 0.0;
					}
				}
			} else if (neighbor.z() == here.z() + 1) {
				double depth = (here.getMaxBlockZ() + 1.0) - z;
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = x;
					outZ = here.getMaxBlockZ() + 1.0 + 0.001;
					if (vz < 0.0) {
						vz = 0.0;
					}
				}
			} else if (neighbor.z() == here.z() - 1) {
				double depth = z - here.getMinBlockZ();
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = x;
					outZ = here.getMinBlockZ() - 0.001;
					if (vz > 0.0) {
						vz = 0.0;
					}
				}
			}
		}

		if (bestDepth == Double.POSITIVE_INFINITY) {
			return false;
		}

		entity.setPos(outX, entity.getY(), outZ);
		entity.setDeltaMovement(vx, entity.getDeltaMovement().y, vz);
		return true;
	}
}
