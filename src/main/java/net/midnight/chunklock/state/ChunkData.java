package net.midnight.chunklock.state;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Optional;

/**
 * Per-chunk lock state. Locked chunks carry a remaining unlock cost (item + count).
 */
public record ChunkData(boolean locked, Optional<Identifier> costItem, int remainingCount) {
	public static final ChunkData UNLOCKED = new ChunkData(false, Optional.empty(), 0);

	public static final Codec<ChunkData> CODEC = RecordCodecBuilder.create(instance ->
			instance.group(
					Codec.BOOL.fieldOf("locked").forGetter(ChunkData::locked),
					Identifier.CODEC.optionalFieldOf("costItem").forGetter(ChunkData::costItem),
					Codec.INT.optionalFieldOf("remainingCount", 0).forGetter(ChunkData::remainingCount)
			).apply(instance, ChunkData::new)
	);

	public static ChunkData locked(Identifier costItem, int remainingCount) {
		return new ChunkData(true, Optional.of(costItem), Math.max(0, remainingCount));
	}

	public static ChunkData lockedWithoutCost() {
		return new ChunkData(true, Optional.empty(), 0);
	}

	public boolean needsCostRoll() {
		return locked && costItem.isEmpty();
	}

	public boolean matchesCost(ItemStack stack) {
		if (!locked || costItem.isEmpty() || stack.isEmpty()) {
			return false;
		}
		Identifier held = BuiltInRegistries.ITEM.getKey(stack.getItem());
		return costItem.get().equals(held);
	}

	public Item costItemOrAir() {
		return costItem
				.flatMap(BuiltInRegistries.ITEM::getOptional)
				.orElse(Items.AIR);
	}

	public ChunkData withRemaining(int remaining) {
		return new ChunkData(locked, costItem, Math.max(0, remaining));
	}
}
