package net.midnight.chunklock.logic;

import net.midnight.Chunklock;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Map;

/**
 * Grants item-specific advancements that use the impossible trigger in datapack JSON.
 */
public final class ChunklockAdvancements {
	private static final Map<Item, Identifier> ITEM_ADVANCEMENTS = Map.ofEntries(
			Map.entry(Items.STONE, Chunklock.id("main/chunk_item_stone")),
			Map.entry(Items.COAL, Chunklock.id("main/chunk_item_coal")),
			Map.entry(Items.IRON_INGOT, Chunklock.id("main/chunk_item_iron_ingot")),
			Map.entry(Items.GOLD_INGOT, Chunklock.id("main/chunk_item_gold_ingot")),
			Map.entry(Items.EMERALD, Chunklock.id("main/chunk_item_emerald")),
			Map.entry(Items.DIAMOND, Chunklock.id("main/chunk_item_diamond")),
			Map.entry(Items.PUFFERFISH, Chunklock.id("main/chunk_item_pufferfish")),
			Map.entry(Items.NETHER_BRICK, Chunklock.id("main/chunk_item_nether_brick")),
			Map.entry(Items.ANCIENT_DEBRIS, Chunklock.id("main/chunk_item_ancient_debris"))
	);

	private ChunklockAdvancements() {}

	public static void onPlayerUnlockChunk(ServerPlayer player, Item costItem) {
		Identifier advancementId = ITEM_ADVANCEMENTS.get(costItem);
		if (advancementId == null) {
			return;
		}

		var server = player.level().getServer();
		if (server == null) {
			return;
		}

		var holder = server.getAdvancements().get(advancementId);
		if (holder != null) {
			player.getAdvancements().award(holder, "chunksUnlocked");
		}
	}
}
