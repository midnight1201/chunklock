package net.midnight.chunklock.logic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * Shared look-ray targeting for locked chunk interactions (server + client).
 */
public final class LockedChunkTargeting {
	private LockedChunkTargeting() {}

	/**
	 * Prefer an explicit locked block-face target (including locked border faces that
	 * open into unlocked space). Only ray-march when looking through air
	 * (no solid block hit), so ground/wall clicks near borders keep vanilla block use (bonemeal, etc.).
	 * <p>
	 * Note: {@link Player#pick} returns a {@link BlockHitResult} even on air misses
	 * ({@link HitResult.Type#MISS}); those must use ray targeting, not face logic.
	 */
	public static ChunkPos resolveLookTarget(Player player, Predicate<ChunkPos> isLocked) {
		double range = player.blockInteractionRange();
		HitResult hit = player.pick(range, 0.0F, false);
		if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult blockHit) {
			BlockPos clicked = blockHit.getBlockPos();
			BlockPos adjacent = clicked.relative(blockHit.getDirection());
			ChunkPos adjacentChunk = ChunkPos.containing(adjacent);
			if (isLocked.test(adjacentChunk)) {
				return adjacentChunk;
			}
			ChunkPos clickedChunk = ChunkPos.containing(clicked);
			if (isLocked.test(clickedChunk)) {
				return clickedChunk;
			}
			return null;
		}

		Vec3 start = player.getEyePosition();
		Vec3 end = start.add(player.getViewVector(0.0F).scale(range));
		return firstLockedChunkAlongRay(start, end, isLocked);
	}

	/** True when the crosshair is not on a solid block face within reach. */
	public static boolean isBlockMiss(Player player) {
		return player.pick(player.blockInteractionRange(), 0.0F, false).getType() != HitResult.Type.BLOCK;
	}

	public static boolean isWithinInteractionRange(Player player, ChunkPos pos) {
		Vec3 eye = player.getEyePosition();
		double clampedX = Math.max(pos.getMinBlockX(), Math.min(eye.x, pos.getMaxBlockX() + 1.0));
		double clampedY = Math.max(player.level().getMinY(), Math.min(eye.y, player.level().getMaxY()));
		double clampedZ = Math.max(pos.getMinBlockZ(), Math.min(eye.z, pos.getMaxBlockZ() + 1.0));
		Vec3 closest = new Vec3(clampedX, clampedY, clampedZ);
		double range = player.blockInteractionRange() + 1.0D;
		return eye.distanceToSqr(closest) <= range * range;
	}

	private static ChunkPos firstLockedChunkAlongRay(Vec3 start, Vec3 end, Predicate<ChunkPos> isLocked) {
		double dx = end.x - start.x;
		double dz = end.z - start.z;
		if (Math.abs(dx) < 1.0e-7 && Math.abs(dz) < 1.0e-7) {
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
		int maxSteps = 64;
		while (t <= 1.0 && maxSteps-- > 0) {
			if (tMaxX < tMaxZ) {
				chunkX += stepX;
				t = tMaxX;
				tMaxX += tDeltaX;
			} else {
				chunkZ += stepZ;
				t = tMaxZ;
				tMaxZ += tDeltaZ;
			}

			if (t > 1.0) {
				break;
			}

			ChunkPos crossed = new ChunkPos(chunkX, chunkZ);
			if (isLocked.test(crossed)) {
				return crossed;
			}
		}
		return null;
	}
}
