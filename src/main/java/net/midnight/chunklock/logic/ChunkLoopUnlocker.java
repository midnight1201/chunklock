package net.midnight.chunklock.logic;

import net.midnight.Chunklock;
import net.midnight.chunklock.state.ChunkLockState;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds restricted chunks enclosed by the unlocked component containing a newly paid chunk.
 */
public final class ChunkLoopUnlocker {
	/**
	 * Prevent a pathological unlocked shape from monopolizing a server tick.
	 * A square scan of this size is roughly 1000 x 1000 chunks.
	 */
	private static final int MAX_SCAN_CELLS = 1_000_000;

	private static final int[][] CARDINAL_DIRECTIONS = {
			{ 0, -1 },
			{ 1, 0 },
			{ 0, 1 },
			{ -1, 0 }
	};

	private static final int[][] OUTSIDE_DIRECTIONS = {
			{ -1, -1 }, { 0, -1 }, { 1, -1 },
			{ -1, 0 },               { 1, 0 },
			{ -1, 1 },  { 0, 1 },  { 1, 1 }
	};

	private ChunkLoopUnlocker() {}

	/**
	 * Uses 4-way connectivity for the unlocked loop and 8-way connectivity for outside
	 * space, so chunks touching only at a corner do not form a closed loop.
	 */
	public static List<ChunkPos> findEnclosed(ChunkLockState state, ChunkPos trigger) {
		if (!state.isUnlocked(trigger)) {
			return List.of();
		}

		Component component = collectUnlockedComponent(state, trigger);
		if (component == null) {
			Chunklock.LOGGER.warn(
					"Skipping loop unlock scan: unlocked component at {}, {} exceeds {} chunks",
					trigger.x(),
					trigger.z(),
					MAX_SCAN_CELLS
			);
			return List.of();
		}

		int scanMinX = component.minX - 1;
		int scanMaxX = component.maxX + 1;
		int scanMinZ = component.minZ - 1;
		int scanMaxZ = component.maxZ + 1;
		long width = (long) scanMaxX - scanMinX + 1L;
		long height = (long) scanMaxZ - scanMinZ + 1L;
		long area = width * height;
		if (area > MAX_SCAN_CELLS) {
			Chunklock.LOGGER.warn(
					"Skipping loop unlock scan at {}, {}: bounding area is {} chunks (limit {})",
					trigger.x(),
					trigger.z(),
					area,
					MAX_SCAN_CELLS
			);
			return List.of();
		}

		Set<Long> outside = new HashSet<>((int) Math.min(area, 65_536L));
		ArrayDeque<ChunkPos> queue = new ArrayDeque<>();

		for (int x = scanMinX; x <= scanMaxX; x++) {
			visitOutside(state, new ChunkPos(x, scanMinZ), outside, queue);
			visitOutside(state, new ChunkPos(x, scanMaxZ), outside, queue);
		}
		for (int z = scanMinZ + 1; z < scanMaxZ; z++) {
			visitOutside(state, new ChunkPos(scanMinX, z), outside, queue);
			visitOutside(state, new ChunkPos(scanMaxX, z), outside, queue);
		}

		while (!queue.isEmpty()) {
			ChunkPos current = queue.removeFirst();
			for (int[] direction : OUTSIDE_DIRECTIONS) {
				int x = current.x() + direction[0];
				int z = current.z() + direction[1];
				if (x < scanMinX || x > scanMaxX || z < scanMinZ || z > scanMaxZ) {
					continue;
				}
				visitOutside(state, new ChunkPos(x, z), outside, queue);
			}
		}

		List<ChunkPos> enclosed = new ArrayList<>();
		for (int x = component.minX; x <= component.maxX; x++) {
			for (int z = component.minZ; z <= component.maxZ; z++) {
				ChunkPos pos = new ChunkPos(x, z);
				if (!state.isUnlocked(pos) && !outside.contains(pos.pack())) {
					enclosed.add(pos);
				}
			}
		}
		return enclosed;
	}

	private static Component collectUnlockedComponent(ChunkLockState state, ChunkPos trigger) {
		Set<Long> visited = new HashSet<>();
		ArrayDeque<ChunkPos> queue = new ArrayDeque<>();
		visited.add(trigger.pack());
		queue.add(trigger);

		int minX = trigger.x();
		int maxX = trigger.x();
		int minZ = trigger.z();
		int maxZ = trigger.z();

		while (!queue.isEmpty()) {
			ChunkPos current = queue.removeFirst();
			minX = Math.min(minX, current.x());
			maxX = Math.max(maxX, current.x());
			minZ = Math.min(minZ, current.z());
			maxZ = Math.max(maxZ, current.z());

			for (int[] direction : CARDINAL_DIRECTIONS) {
				ChunkPos neighbor = new ChunkPos(
						current.x() + direction[0],
						current.z() + direction[1]
				);
				if (!state.isUnlocked(neighbor) || !visited.add(neighbor.pack())) {
					continue;
				}
				if (visited.size() > MAX_SCAN_CELLS) {
					return null;
				}
				queue.add(neighbor);
			}
		}

		return new Component(minX, maxX, minZ, maxZ);
	}

	private static void visitOutside(
			ChunkLockState state,
			ChunkPos pos,
			Set<Long> outside,
			ArrayDeque<ChunkPos> queue
	) {
		if (state.isUnlocked(pos) || !outside.add(pos.pack())) {
			return;
		}
		queue.add(pos);
	}

	private record Component(int minX, int maxX, int minZ, int maxZ) {}
}
