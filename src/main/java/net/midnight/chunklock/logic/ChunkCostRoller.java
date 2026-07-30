package net.midnight.chunklock.logic;

import net.midnight.Chunklock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.midnight.chunklock.state.ChunkData;
import net.midnight.chunklock.state.ChunkLockManager;
import net.midnight.chunklock.state.ChunkLockState;
import net.midnight.chunklock.state.ChunklockDifficulty;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Rolls biome loot tables into a locked-chunk unlock cost.
 *
 * <p>Biome pick samples surface and underground at chunk center. When a cave
 * biome is present in the column, it wins 25% of the time (surface 75%) so cave
 * costs appear without drowning out surface variety.
 */
public final class ChunkCostRoller {
	private static final Identifier FALLBACK_TABLE =
			Identifier.fromNamespaceAndPath(Chunklock.MOD_ID, "biome/all_biome");

	/** When a cave biome is found underground, use it this often; otherwise surface (75%). */
	private static final float CAVE_PREFER_CHANCE = 0.25f;

	private static final Set<ResourceKey<Biome>> CAVE_BIOMES = Set.of(
			Biomes.LUSH_CAVES,
			Biomes.DRIPSTONE_CAVES,
			Biomes.DEEP_DARK,
			Biomes.SULFUR_CAVES
	);

	/** Absolute Y samples for underground cave detection (clamped per dimension). */
	private static final int[] CAVE_SAMPLE_YS = { -48, -16, 0, 16, 32, 48 };

	private ChunkCostRoller() {}

	public static ChunkData rollLocked(ServerLevel level, ChunkPos chunkPos, int unlockedInDimension) {
		ItemStack stack = rollStack(level, chunkPos);
		Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
		if (stack.isEmpty() || itemId.equals(BuiltInRegistries.ITEM.getKey(Items.AIR))) {
			itemId = BuiltInRegistries.ITEM.getKey(Items.STONE);
			stack = new ItemStack(Items.STONE, 1);
		}

		return lockedCost(level, stack.getItem(), Math.max(1, stack.getCount()), unlockedInDimension);
	}

	/** Locked cost for a fixed item, with the same difficulty / progression scaling as biome rolls. */
	public static ChunkData lockedCost(ServerLevel level, Item item, int baseCount, int unlockedInDimension) {
		Identifier itemId = BuiltInRegistries.ITEM.getKey(item);
		int count = Math.max(1, baseCount);
		ChunklockDifficulty difficulty = ChunkLockManager.getDifficulty(level);
		if (difficulty.scalesWithProgress()) {
			count = applyProgressionScaling(level, count, unlockedInDimension);
			if (difficulty.costMultiplier() > 1) {
				count = Math.max(1, count * difficulty.costMultiplier());
			}
		}
		return ChunkData.locked(itemId, count);
	}

	private static ItemStack rollStack(ServerLevel level, ChunkPos chunkPos) {
		MinecraftServer server = level.getServer();
		if (server == null) {
			return new ItemStack(Items.STONE);
		}

		BlockPos sample = resolveSamplePos(level, chunkPos);
		Identifier tableId = tableForBiome(level.getBiome(sample));
		LootTable table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, tableId));
		if (table == LootTable.EMPTY) {
			table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, FALLBACK_TABLE));
		}

		LootParams params = new LootParams.Builder(level)
				.withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(sample))
				.create(LootContextParamSets.CHEST);

		var items = table.getRandomItems(params);
		if (items.isEmpty()) {
			return new ItemStack(Items.STONE);
		}
		return items.get(0).copy();
	}

	/**
	 * Surface biome at chunk center, with a 25% chance to use a cave biome from
	 * the same column when one is present.
	 */
	private static BlockPos resolveSamplePos(ServerLevel level, ChunkPos chunkPos) {
		int x = chunkPos.getMiddleBlockX();
		int z = chunkPos.getMiddleBlockZ();
		int minY = level.getMinY();
		int maxY = level.getMaxY();

		int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		surfaceY = Math.max(minY, Math.min(surfaceY, maxY));
		BlockPos surfacePos = new BlockPos(x, surfaceY, z);

		List<BlockPos> caveHits = collectDistinctCaveSamples(level, x, z, minY, maxY, surfaceY);
		if (caveHits.isEmpty()) {
			return surfacePos;
		}

		RandomSource random = level.getRandom();
		if (random.nextFloat() < CAVE_PREFER_CHANCE) {
			return caveHits.get(random.nextInt(caveHits.size()));
		}
		return surfacePos;
	}

	/** One sample position per distinct cave biome found in the column. */
	private static List<BlockPos> collectDistinctCaveSamples(
			ServerLevel level,
			int x,
			int z,
			int minY,
			int maxY,
			int surfaceY
	) {
		List<BlockPos> hits = new ArrayList<>(4);
		List<ResourceKey<Biome>> seen = new ArrayList<>(4);
		for (int rawY : CAVE_SAMPLE_YS) {
			int y = Math.max(minY, Math.min(rawY, maxY));
			// Stay below the surface sample so we don't re-count the surface biome as a "cave".
			if (y >= surfaceY) {
				continue;
			}
			BlockPos pos = new BlockPos(x, y, z);
			Holder<Biome> biome = level.getBiome(pos);
			biome.unwrapKey().ifPresent(key -> {
				if (CAVE_BIOMES.contains(key) && !seen.contains(key)) {
					seen.add(key);
					hits.add(pos);
				}
			});
		}
		return hits;
	}

	private static Identifier tableForBiome(Holder<Biome> biome) {
		return biome.unwrapKey()
				.map(ResourceKey::identifier)
				.map(id -> Identifier.fromNamespaceAndPath(Chunklock.MOD_ID, "biome/" + id.getPath()))
				.orElse(FALLBACK_TABLE);
	}

	/**
	 * Datapack "Normal" scaling: every 16 unlocked (32 in End) raises a multiplier.
	 */
	private static int applyProgressionScaling(ServerLevel level, int baseCount, int unlockedInDimension) {
		int step = level.dimension() == Level.END ? 32 : 16;
		int multiplier = unlockedInDimension / step + 1;
		if (multiplier >= 2) {
			return Math.max(1, baseCount * multiplier);
		}
		return baseCount;
	}

	/** Ensure a locked entry has a rolled cost (legacy saves / debug lock). */
	public static ChunkData ensureCost(ServerLevel level, ChunkPos pos, ChunkData data, ChunkLockState state) {
		if (!data.locked() || !data.needsCostRoll()) {
			return data;
		}
		ChunkData rolled = rollLocked(level, pos, state.unlockedCount());
		state.set(pos, rolled);
		return rolled;
	}
}
