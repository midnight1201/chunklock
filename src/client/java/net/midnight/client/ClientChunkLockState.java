package net.midnight.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.midnight.chunklock.network.LockedChunksPayload;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Client-side cache of known locked/unlocked chunks and unlock costs.
 */
public final class ClientChunkLockState {
	public record Cost(Optional<Identifier> item, int remaining) {
		public boolean matches(ItemStack stack) {
			if (item.isEmpty() || stack.isEmpty()) {
				return false;
			}
			return item.get().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
		}

		public Item itemOrAir() {
			return item.flatMap(BuiltInRegistries.ITEM::getOptional).orElse(Items.AIR);
		}
	}

	private static final Map<Long, Cost> LOCKED = new HashMap<>();
	private static final Set<Long> UNLOCKED = new HashSet<>();
	private static boolean receivedSync;
	private static boolean disabled;
	private static boolean creativeBypassCollision;

	private ClientChunkLockState() {}

	public static void replaceAll(
			boolean worldDisabled,
			boolean worldCreativeBypassCollision,
			List<LockedChunksPayload.LockedEntry> lockedChunks,
			List<ChunkPos> unlockedChunks
	) {
		disabled = worldDisabled;
		creativeBypassCollision = worldCreativeBypassCollision;
		LOCKED.clear();
		UNLOCKED.clear();
		if (!disabled) {
			for (LockedChunksPayload.LockedEntry entry : lockedChunks) {
				LOCKED.put(entry.pos().pack(), new Cost(entry.costItem(), entry.remainingCount()));
			}
			for (ChunkPos pos : unlockedChunks) {
				UNLOCKED.add(pos.pack());
			}
		}
		receivedSync = true;
	}

	public static void clear() {
		LOCKED.clear();
		UNLOCKED.clear();
		receivedSync = false;
		disabled = false;
		creativeBypassCollision = false;
	}

	public static boolean isDisabled() {
		return disabled;
	}

	public static boolean creativeBypassCollision() {
		return creativeBypassCollision;
	}

	public static boolean isLocked(ChunkPos pos) {
		if (disabled) {
			return false;
		}
		return LOCKED.containsKey(pos.pack());
	}

	public static boolean isUnlocked(ChunkPos pos) {
		if (disabled) {
			return true;
		}
		return UNLOCKED.contains(pos.pack());
	}

	public static Cost getCost(ChunkPos pos) {
		if (disabled) {
			return null;
		}
		return LOCKED.get(pos.pack());
	}

	/**
	 * Locked or unknown. Until the first server sync arrives, returns false so
	 * join frames don't treat the whole world as restricted.
	 */
	public static boolean isRestricted(ChunkPos pos) {
		if (disabled || !receivedSync) {
			return false;
		}
		return !isUnlocked(pos);
	}
}
