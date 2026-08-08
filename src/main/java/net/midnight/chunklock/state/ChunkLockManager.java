package net.midnight.chunklock.state;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.midnight.chunklock.ChunklockGameRules;
import net.midnight.chunklock.logic.ChunkCostRoller;
import net.midnight.chunklock.logic.ChunkLoopUnlocker;
import net.midnight.chunklock.logic.ChunklockAdvancements;
import net.midnight.chunklock.logic.ChunklockScoreboard;
import net.midnight.chunklock.logic.ChunklockSounds;
import net.midnight.chunklock.logic.ChunklockWelcome;
import net.midnight.chunklock.logic.LockedChunkTargeting;
import net.midnight.chunklock.logic.MovementGuard;
import net.midnight.chunklock.logic.SpawnGuard;
import net.midnight.chunklock.network.ChunkLockNetworking;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Server API for chunk lock state, costs, portal unlock, and neighbor discovery.
 */
public final class ChunkLockManager {
	/** Vanilla overworld→End exit platform sits around (100, 49, 0). */
	public static final ChunkPos END_PLATFORM_CHUNK = new ChunkPos(6, 0);

	/** Costs that softlock the End platform when every initial neighbor rolls one of these. */
	private static final Set<Identifier> END_STONE_FAMILY_COSTS = Set.of(
			BuiltInRegistries.ITEM.getKey(Items.END_STONE),
			BuiltInRegistries.ITEM.getKey(Items.END_STONE_BRICKS),
			BuiltInRegistries.ITEM.getKey(Items.END_STONE_BRICK_SLAB),
			BuiltInRegistries.ITEM.getKey(Items.END_STONE_BRICK_STAIRS),
			BuiltInRegistries.ITEM.getKey(Items.END_STONE_BRICK_WALL)
	);

	private ChunkLockManager() {}

	public static ChunkLockState getState(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(ChunkLockState.TYPE);
	}

	public static boolean isLocked(ServerLevel level, ChunkPos pos) {
		if (!isEnabled(level)) {
			return false;
		}
		return getState(level).isLocked(pos);
	}

	public static boolean isUnlocked(ServerLevel level, ChunkPos pos) {
		if (!isEnabled(level)) {
			return true;
		}
		return getState(level).isUnlocked(pos);
	}

	public static boolean isRestricted(ServerLevel level, ChunkPos pos) {
		if (!isEnabled(level)) {
			return false;
		}
		return getState(level).isRestricted(pos);
	}

	public static boolean isEnabled(ServerLevel level) {
		MinecraftServer server = level.getServer();
		return server != null && isEnabled(server);
	}

	public static boolean isEnabled(MinecraftServer server) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return false;
		}
		return getState(overworld).isEnabled();
	}

	/**
	 * Seeds enablement from the world-creation gamerule on first load of a fresh world.
	 * Existing / already-configured worlds are left alone.
	 */
	public static void applyWorldCreationEnablement(MinecraftServer server) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return;
		}
		ChunkLockState state = getState(overworld);
		if (state.isEnablementConfigured()) {
			return;
		}
		boolean fromGamerule = overworld.getGameRules().get(ChunklockGameRules.ENABLED);
		state.setEnabled(fromGamerule);
		syncGamerule(server, fromGamerule);
	}

	public static void setEnabled(MinecraftServer server, boolean enabled) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return;
		}
		getState(overworld).setEnabled(enabled);
		syncGamerule(server, enabled);
		if (enabled) {
			ChunklockScoreboard.register(server);
			ensureWorldInitialized(overworld);
			ServerLevel end = server.getLevel(Level.END);
			if (end != null) {
				ensureWorldInitialized(end);
			}
		} else {
			SpawnGuard.updateRespawnRadius(overworld);
		}
		for (ServerPlayer online : server.getPlayerList().getPlayers()) {
			ChunkLockNetworking.syncToPlayer(online);
			if (enabled) {
				MovementGuard.onJoin(online);
			}
		}
	}

	private static void syncGamerule(MinecraftServer server, boolean enabled) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return;
		}
		if (overworld.getGameRules().get(ChunklockGameRules.ENABLED) != enabled) {
			overworld.getGameRules().set(ChunklockGameRules.ENABLED, enabled, server);
		}
	}

	public static ChunkData getData(ServerLevel level, ChunkPos pos) {
		ChunkLockState state = getState(level);
		return state.get(pos).orElse(null);
	}

	public static ItemStack getCostPickStack(ServerLevel level, ChunkPos pos) {
		ChunkLockState state = getState(level);
		ChunkData data = state.get(pos).orElse(null);
		if (data == null || !data.locked()) {
			return ItemStack.EMPTY;
		}

		data = ChunkCostRoller.ensureCost(level, pos, data, state);
		var item = data.costItemOrAir();
		if (item == null || item == net.minecraft.world.item.Items.AIR) {
			return ItemStack.EMPTY;
		}
		return new ItemStack(item, 1);
	}

	public static boolean tryPickLockedChunkCost(ServerPlayer player, ServerLevel level, ChunkPos pos) {
		ItemStack stack = getCostPickStack(level, pos);
		if (stack.isEmpty() || !stack.isItemEnabled(level.enabledFeatures())) {
			return false;
		}

		Inventory inventory = player.getInventory();
		int slot = inventory.findSlotMatchingItem(stack);
		if (slot != -1) {
			if (Inventory.isHotbarSlot(slot)) {
				inventory.setSelectedSlot(slot);
			} else {
				inventory.pickSlot(slot);
			}
		} else if (player.hasInfiniteMaterials()) {
			inventory.addAndPickItem(stack);
		}

		player.connection.send(new ClientboundSetHeldSlotPacket(inventory.getSelectedSlot()));
		player.containerMenu.broadcastChanges();
		return true;
	}

	public static boolean isWithinInteractionRange(ServerPlayer player, ChunkPos pos) {
		return LockedChunkTargeting.isWithinInteractionRange(player, pos);
	}

	/**
	 * Sets lock state. Locking rolls an unlock cost; unlocking discovers locked neighbors.
	 */
	public static void setLocked(ServerLevel level, ChunkPos pos, boolean locked) {
		ChunkLockState state = getState(level);
		if (locked) {
			state.set(pos, ChunkCostRoller.rollLocked(level, pos, state.unlockedCount()));
		} else {
			state.set(pos, ChunkData.UNLOCKED);
			discoverNeighborsFrom(level, state, pos);
		}
		if (level.dimension() == Level.OVERWORLD) {
			SpawnGuard.updateRespawnRadius(level);
		}
		ChunkLockNetworking.syncToTrackingPlayers(level, pos);
	}

	/**
	 * Pay toward unlocking a locked chunk with the held stack.
	 * @return true if the interaction was handled (paid and/or unlocked / feedback shown)
	 */
	public static boolean tryPayToUnlock(ServerPlayer player, ServerLevel level, ChunkPos pos, InteractionHand hand) {
		ChunkLockState state = getState(level);
		ChunkData data = state.get(pos).orElse(null);
		if (data == null || !data.locked()) {
			return false;
		}

		data = ChunkCostRoller.ensureCost(level, pos, data, state);
		ItemStack held = player.getItemInHand(hand);

		// Barrier is an all-difficulty debug override; Easy also accepts one diamond.
		boolean barrierOverride = held.is(Items.BARRIER);
		boolean easyDiamondOverride = getDifficulty(level).allowsDiamondUnlock() && held.is(Items.DIAMOND);
		if (barrierOverride || easyDiamondOverride) {
			if (!player.getAbilities().instabuild) {
				held.shrink(1);
			}
			// Special overrides do not spoof item-cost advancements.
			Item advancementItem = !barrierOverride && data.costItemOrAir() == Items.DIAMOND
					? Items.DIAMOND
					: Items.AIR;
			completeUnlock(player, level, pos, advancementItem);
			player.containerMenu.broadcastChanges();
			return true;
		}

		if (!data.matchesCost(held)) {
			sendActionBarMessage(player, costMessage(data));
			return true;
		}

		int pay = Math.min(held.getCount(), data.remainingCount());
		if (!player.getAbilities().instabuild) {
			held.shrink(pay);
		}

		int remaining = data.remainingCount() - pay;
		if (remaining <= 0) {
			completeUnlock(player, level, pos, data.costItemOrAir());
		} else {
			state.set(pos, data.withRemaining(remaining));
			ChunkLockNetworking.syncToTrackingPlayers(level, pos);
			ChunklockSounds.playPartialPay(level, player);
			sendActionBarMessage(
					player,
					Component.translatable("chunklock.message.paid", pay, remaining, itemName(data))
			);
		}
		player.containerMenu.broadcastChanges();
		return true;
	}

	private static void completeUnlock(ServerPlayer player, ServerLevel level, ChunkPos pos, Item costItem) {
		setLocked(level, pos, false);
		int loopUnlocks = unlockEnclosedLoop(level, pos);
		int totalUnlocked = ChunklockScoreboard.incrementPlayerUnlock(player);
		recordPlayerPaidUnlock(player.level().getServer());
		ChunklockSounds.playUnlock(level, player, totalUnlocked);
		ChunklockAdvancements.onPlayerUnlockChunk(player, costItem);
		sendActionBarMessage(
				player,
				loopUnlocks > 0
						? Component.translatable("chunklock.message.loop_unlocked", loopUnlocks)
						: Component.translatable("chunklock.message.unlocked")
		);
	}

	/**
	 * Bonus chunks become normal world-progress unlocks, but receive no player score,
	 * paid-unlock credit, advancement, or per-chunk sound.
	 */
	private static int unlockEnclosedLoop(ServerLevel level, ChunkPos trigger) {
		if (!level.getGameRules().get(ChunklockGameRules.LOOP_UNLOCKING)) {
			return 0;
		}

		ChunkLockState state = getState(level);
		List<ChunkPos> enclosed = ChunkLoopUnlocker.findEnclosed(state, trigger);
		if (enclosed.isEmpty()) {
			return 0;
		}

		// Fill first, then discover: only the new outside frontier receives rolled costs.
		for (ChunkPos pos : enclosed) {
			state.set(pos, ChunkData.UNLOCKED);
		}
		for (ChunkPos pos : enclosed) {
			discoverNeighborsFrom(level, state, pos);
		}

		if (level.dimension() == Level.OVERWORLD) {
			SpawnGuard.updateRespawnRadius(level);
		}
		ChunkLockNetworking.syncToPlayers(level);
		return enclosed.size();
	}

	public static Component costMessage(ChunkData data) {
		if (data.costItem().isEmpty()) {
			return Component.translatable("chunklock.message.locked");
		}
		return Component.translatable("chunklock.message.cost", data.remainingCount(), itemName(data));
	}

	private static Component itemName(ChunkData data) {
		return new ItemStack(data.costItemOrAir()).getHoverName();
	}

	private static void sendActionBarMessage(ServerPlayer player, Component message) {
		player.connection.send(new ClientboundSetActionBarTextPacket(message));
	}

	public static void unlockArrivalChunk(ServerLevel level, ChunkPos pos) {
		if (!isEnabled(level)) {
			return;
		}
		ensureWorldInitialized(level);
		ChunkLockState state = getState(level);
		if (state.isUnlocked(pos)) {
			discoverNeighborsFrom(level, state, pos);
			ChunkLockNetworking.syncToTrackingPlayers(level, pos);
			return;
		}
		setLocked(level, pos, false);
	}

	public static void unlockArrivalAt(ServerLevel level, BlockPos blockPos) {
		unlockArrivalChunk(level, ChunkPos.containing(blockPos));
	}

	public static void ensureWorldInitialized(ServerLevel level) {
		MinecraftServer server = level.getServer();
		if (server == null || !isEnabled(server)) {
			return;
		}
		if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.END) {
			return;
		}

		ChunkLockState state = getState(level);
		if (state.isWorldInitialized()) {
			if (level.dimension() == Level.OVERWORLD) {
				SpawnGuard.updateRespawnRadius(level);
			}
			return;
		}

		if (hasAnyChunk(state)) {
			backfillNeighborsForUnlocked(level, state);
			ensureEndPlatformEscapeCost(level, state);
			state.markWorldInitialized();
			if (level.dimension() == Level.OVERWORLD) {
				SpawnGuard.updateRespawnRadius(level);
			}
			return;
		}

		ChunkPos home = homeChunk(level);
		state.set(home, ChunkData.UNLOCKED);
		discoverNeighborsFrom(level, state, home);
		ensureEndPlatformEscapeCost(level, state);
		state.markWorldInitialized();
		if (level.dimension() == Level.OVERWORLD) {
			SpawnGuard.updateRespawnRadius(level);
		}
	}

	/**
	 * If every locked neighbor of the End platform costs end stone (or bricks), force one
	 * to ender pearls so players stranded far from the island are not softlocked.
	 */
	private static void ensureEndPlatformEscapeCost(ServerLevel level, ChunkLockState state) {
		if (level.dimension() != Level.END) {
			return;
		}

		List<ChunkPos> endStoneNeighbors = new ArrayList<>(4);
		for (ChunkPos neighbor : cardinalNeighbors(END_PLATFORM_CHUNK)) {
			ChunkData data = state.get(neighbor).orElse(null);
			if (data == null || !data.locked()) {
				continue;
			}
			if (!isEndStoneFamilyCost(data)) {
				return;
			}
			endStoneNeighbors.add(neighbor);
		}
		if (endStoneNeighbors.isEmpty()) {
			return;
		}

		ChunkPos pick = endStoneNeighbors.get(level.getRandom().nextInt(endStoneNeighbors.size()));
		int baseCount = 1 + level.getRandom().nextInt(2);
		state.set(pick, ChunkCostRoller.lockedCost(level, Items.ENDER_PEARL, baseCount, state.unlockedCount()));
		ChunkLockNetworking.syncToTrackingPlayers(level, pick);
	}

	private static boolean isEndStoneFamilyCost(ChunkData data) {
		return data.costItem().filter(END_STONE_FAMILY_COSTS::contains).isPresent();
	}

	private static ChunkPos homeChunk(ServerLevel level) {
		if (level.dimension() == Level.END) {
			return END_PLATFORM_CHUNK;
		}
		BlockPos spawn = level.getLevelData().getRespawnData().pos();
		return ChunkPos.containing(spawn);
	}

	public static void onPlayerJoin(ServerPlayer player) {
		var server = player.level().getServer();
		if (server == null || !isEnabled(server)) {
			return;
		}
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld != null) {
			ensureWorldInitialized(overworld);
		}
		if (player.level().dimension() == Level.END) {
			ensureWorldInitialized(player.level());
		}
	}

	public static ChunkPos[] cardinalNeighbors(ChunkPos pos) {
		return new ChunkPos[]{
				new ChunkPos(pos.x(), pos.z() - 1),
				new ChunkPos(pos.x() + 1, pos.z()),
				new ChunkPos(pos.x(), pos.z() + 1),
				new ChunkPos(pos.x() - 1, pos.z())
		};
	}

	private static void discoverNeighborsFrom(ServerLevel level, ChunkLockState state, ChunkPos origin) {
		for (ChunkPos neighbor : cardinalNeighbors(origin)) {
			if (!state.isKnown(neighbor)) {
				state.set(neighbor, ChunkCostRoller.rollLocked(level, neighbor, state.unlockedCount()));
			}
		}
	}

	private static void backfillNeighborsForUnlocked(ServerLevel level, ChunkLockState state) {
		long[] packed = state.knownPackedChunks();
		for (long key : packed) {
			ChunkPos pos = ChunkPos.unpack(key);
			if (state.isUnlocked(pos)) {
				discoverNeighborsFrom(level, state, pos);
			}
		}
		// Legacy locked chunks missing costs get rolled lazily on interact.
	}

	private static boolean hasAnyChunk(ChunkLockState state) {
		return state.knownPackedChunks().length > 0;
	}

	public static ChunkPos getChunkPos(ServerPlayer player) {
		return player.chunkPosition();
	}

	public static ChunklockDifficulty getDifficulty(ServerLevel level) {
		MinecraftServer server = level.getServer();
		if (server == null) {
			return ChunklockDifficulty.NORMAL;
		}
		return getDifficulty(server);
	}

	public static ChunklockDifficulty getDifficulty(MinecraftServer server) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return ChunklockDifficulty.NORMAL;
		}
		return getState(overworld).difficulty();
	}

	public static void setDifficulty(MinecraftServer server, ChunklockDifficulty difficulty) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return;
		}
		ChunkLockState overworldState = getState(overworld);
		overworldState.setDifficulty(difficulty);
		if (!overworldState.hasPlayerPaidUnlocks()) {
			rerollAllLockedCosts(server);
		}
	}

	/**
	 * Re-rolls every known locked chunk's cost under the current difficulty.
	 * Used when difficulty changes before any player-paid unlock.
	 */
	public static int rerollAllLockedCosts(MinecraftServer server) {
		int updated = 0;
		for (ServerLevel level : server.getAllLevels()) {
			if (level.dimension() != Level.OVERWORLD
					&& level.dimension() != Level.NETHER
					&& level.dimension() != Level.END) {
				continue;
			}
			ChunkLockState state = getState(level);
			for (long key : state.knownPackedChunks()) {
				ChunkPos pos = ChunkPos.unpack(key);
				if (!state.isLocked(pos)) {
					continue;
				}
				state.set(pos, ChunkCostRoller.rollLocked(level, pos, state.unlockedCount()));
				ChunkLockNetworking.syncToTrackingPlayers(level, pos);
				updated++;
			}
			ensureEndPlatformEscapeCost(level, state);
		}
		return updated;
	}

	public static boolean hasPlayerPaidUnlocks(MinecraftServer server) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld == null) {
			return false;
		}
		return getState(overworld).hasPlayerPaidUnlocks();
	}

	private static void recordPlayerPaidUnlock(MinecraftServer server) {
		if (server == null) {
			return;
		}
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		if (overworld != null) {
			getState(overworld).recordPlayerPaidUnlock();
		}
	}

	/**
	 * Wipes chunk progress in all dimensions. The overworld world-spawn chunk becomes
	 * the only unlocked chunk there; world spawn position is left unchanged.
	 */
	public static void resetWorld(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		if (server != null) {
			resetWorld(server);
		}
	}

	public static void resetWorld(MinecraftServer server) {
		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		ChunkPos overworldHome = overworld != null
				? ChunkPos.containing(overworld.getRespawnData().pos())
				: new ChunkPos(0, 0);

		for (ServerLevel level : server.getAllLevels()) {
			if (level.dimension() != Level.OVERWORLD
					&& level.dimension() != Level.NETHER
					&& level.dimension() != Level.END) {
				continue;
			}

			ChunkLockState state = getState(level);
			if (level.dimension() == Level.OVERWORLD) {
				state.clearAndInit(overworldHome);
				discoverNeighborsFrom(level, state, overworldHome);
			} else {
				state.clearProgress();
			}
		}

		if (overworld != null) {
			getState(overworld).setDifficulty(ChunklockDifficulty.NORMAL);
			getState(overworld).setEnabled(true);
			syncGamerule(server, true);
			SpawnGuard.updateRespawnRadius(overworld);
		}
		ChunklockScoreboard.resetAll(server);
		ChunklockWelcome.clearSeenFlags(server);

		for (ServerPlayer online : server.getPlayerList().getPlayers()) {
			SpawnGuard.ensureInUnlockedChunk(online);
			MovementGuard.onJoin(online);
			ChunkLockNetworking.syncToPlayer(online);
		}
	}
}
