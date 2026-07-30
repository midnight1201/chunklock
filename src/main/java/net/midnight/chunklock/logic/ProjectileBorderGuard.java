package net.midnight.chunklock.logic;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.midnight.chunklock.state.ChunkLockManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Prevents ender pearls from crossing into locked chunks by activating at the border.
 * Other projectiles (arrows, etc.) are intentionally unrestricted.
 */
public final class ProjectileBorderGuard {
	private static final double SCAN_RADIUS = 96.0;
	private static final Map<UUID, Long> HANDLED = new ConcurrentHashMap<>();
	private static final long HANDLED_TTL_MS = 60_000L;

	private ProjectileBorderGuard() {}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			pruneHandled();
			for (ServerLevel level : server.getAllLevels()) {
				tickLevel(level);
			}
		});
	}

	private static void tickLevel(ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			AABB scan = player.getBoundingBox().inflate(SCAN_RADIUS);
			for (ThrownEnderpearl pearl : level.getEntitiesOfClass(
					ThrownEnderpearl.class,
					scan,
					entity -> entity.getOwner() instanceof ServerPlayer
			)) {
				tickPearl(level, pearl);
			}
		}
	}

	private static void tickPearl(ServerLevel level, ThrownEnderpearl pearl) {
		if (pearl.isRemoved() || HANDLED.containsKey(pearl.getUUID())) {
			return;
		}

		Vec3 end = pearl.position();
		Vec3 start = end.subtract(pearl.getDeltaMovement());
		BorderHit hit = findBorderCrossing(level, start, end);
		if (hit == null) {
			return;
		}

		HANDLED.put(pearl.getUUID(), System.currentTimeMillis());
		pearl.setPos(hit.x(), end.y, hit.z());
		activatePearl(level, pearl);
	}

	private static BorderHit findBorderCrossing(ServerLevel level, Vec3 start, Vec3 end) {
		ChunkPos startChunk = ChunkPos.containing(BlockPos.containing(start));
		ChunkPos endChunk = ChunkPos.containing(BlockPos.containing(end));

		if (ChunkLockManager.isRestricted(level, startChunk)) {
			return ejectPoint(level, startChunk, end.x, end.z);
		}
		if (!ChunkLockManager.isRestricted(level, endChunk) && startChunk.equals(endChunk)) {
			return null;
		}

		double dx = end.x - start.x;
		double dz = end.z - start.z;
		if (Math.abs(dx) < 1.0e-8 && Math.abs(dz) < 1.0e-8) {
			if (ChunkLockManager.isRestricted(level, endChunk)) {
				return ejectPoint(level, endChunk, end.x, end.z);
			}
			return null;
		}

		int chunkX = SectionPos.blockToSectionCoord((int) Math.floor(start.x));
		int chunkZ = SectionPos.blockToSectionCoord((int) Math.floor(start.z));
		int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
		int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

		double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dx);
		double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dz);
		double nextBoundaryX = stepX > 0 ? (chunkX + 1) * 16.0 : chunkX * 16.0;
		double nextBoundaryZ = stepZ > 0 ? (chunkZ + 1) * 16.0 : chunkZ * 16.0;
		double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : (nextBoundaryX - start.x) / dx;
		double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (nextBoundaryZ - start.z) / dz;
		if (tMaxX < 0) tMaxX = 0;
		if (tMaxZ < 0) tMaxZ = 0;

		double t = 0.0;
		int maxSteps = 32;
		while (t <= 1.0 && maxSteps-- > 0) {
			boolean stepXAxis = tMaxX < tMaxZ;
			double tHit = stepXAxis ? tMaxX : tMaxZ;
			if (tHit > 1.0) {
				break;
			}

			int prevX = chunkX;
			int prevZ = chunkZ;
			if (stepXAxis) {
				chunkX += stepX;
				t = tMaxX;
				tMaxX += tDeltaX;
			} else {
				chunkZ += stepZ;
				t = tMaxZ;
				tMaxZ += tDeltaZ;
			}

			ChunkPos crossed = new ChunkPos(chunkX, chunkZ);
			ChunkPos from = new ChunkPos(prevX, prevZ);
			if (ChunkLockManager.isRestricted(level, crossed) && !ChunkLockManager.isRestricted(level, from)) {
				double hitX = start.x + dx * t;
				double hitZ = start.z + dz * t;
				if (stepXAxis) {
					hitX = stepX > 0 ? crossed.getMinBlockX() - 0.001 : crossed.getMaxBlockX() + 1.001;
				} else {
					hitZ = stepZ > 0 ? crossed.getMinBlockZ() - 0.001 : crossed.getMaxBlockZ() + 1.001;
				}
				return new BorderHit(hitX, hitZ);
			}
		}

		if (ChunkLockManager.isRestricted(level, endChunk)) {
			return ejectPoint(level, endChunk, end.x, end.z);
		}
		return null;
	}

	private static BorderHit ejectPoint(ServerLevel level, ChunkPos here, double x, double z) {
		double bestDepth = Double.POSITIVE_INFINITY;
		double outX = x;
		double outZ = z;

		for (ChunkPos neighbor : ChunkLockManager.cardinalNeighbors(here)) {
			if (ChunkLockManager.isRestricted(level, neighbor)) {
				continue;
			}
			// Match ChunkWallCollision.ejectToNearestUnlocked face math.
			if (neighbor.x() == here.x() + 1) {
				double depth = (here.getMaxBlockX() + 1.0) - x;
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = here.getMaxBlockX() + 1.0 + 0.001;
					outZ = z;
				}
			} else if (neighbor.x() == here.x() - 1) {
				double depth = x - here.getMinBlockX();
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = here.getMinBlockX() - 0.001;
					outZ = z;
				}
			} else if (neighbor.z() == here.z() + 1) {
				double depth = (here.getMaxBlockZ() + 1.0) - z;
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = x;
					outZ = here.getMaxBlockZ() + 1.0 + 0.001;
				}
			} else if (neighbor.z() == here.z() - 1) {
				double depth = z - here.getMinBlockZ();
				if (depth >= 0.0 && depth < bestDepth) {
					bestDepth = depth;
					outX = x;
					outZ = here.getMinBlockZ() - 0.001;
				}
			}
		}

		if (bestDepth == Double.POSITIVE_INFINITY) {
			return null;
		}
		return new BorderHit(outX, outZ);
	}

	private static void activatePearl(ServerLevel level, ThrownEnderpearl pearl) {
		Entity owner = pearl.getOwner();
		if (owner instanceof ServerPlayer player) {
			player.teleportTo(
					level,
					pearl.getX(),
					pearl.getY(),
					pearl.getZ(),
					java.util.Set.of(),
					player.getYRot(),
					player.getXRot(),
					true
			);
			player.resetFallDistance();
		}
		level.sendParticles(
				ParticleTypes.PORTAL,
				pearl.getX(),
				pearl.getY(),
				pearl.getZ(),
				32,
				0.5,
				0.5,
				0.5,
				0.0
		);
		level.playSound(
				null,
				pearl.getX(),
				pearl.getY(),
				pearl.getZ(),
				SoundEvents.PLAYER_TELEPORT,
				SoundSource.PLAYERS,
				1.0F,
				1.0F
		);
		pearl.discard();
	}

	private static void pruneHandled() {
		long now = System.currentTimeMillis();
		Iterator<Map.Entry<UUID, Long>> it = HANDLED.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Long> entry = it.next();
			if (now - entry.getValue() > HANDLED_TTL_MS) {
				it.remove();
			}
		}
	}

	private record BorderHit(double x, double z) {}
}
