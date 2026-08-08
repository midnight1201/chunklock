package net.midnight;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.midnight.chunklock.ChunklockGameRules;
import net.midnight.chunklock.command.ChunklockDebugCommands;
import net.midnight.chunklock.logic.BlockProtection;
import net.midnight.chunklock.logic.ChunklockScoreboard;
import net.midnight.chunklock.logic.ChunklockWelcome;
import net.midnight.chunklock.logic.MovementGuard;
import net.midnight.chunklock.logic.PortalArrival;
import net.midnight.chunklock.logic.ProjectileBorderGuard;
import net.midnight.chunklock.logic.SpawnGuard;
import net.midnight.chunklock.network.ChunkLockNetworking;
import net.midnight.chunklock.state.ChunkLockManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class Chunklock implements ModInitializer {
	public static final String MOD_ID = "chunklock";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final Map<UUID, Long> LAST_SYNC_CHUNK = new HashMap<>();

	@Override
	public void onInitialize() {
		ChunklockGameRules.register();
		ChunkLockNetworking.register();
		ChunklockDebugCommands.register();
		BlockProtection.register();
		PortalArrival.register();
		ProjectileBorderGuard.register();

		GameRuleEvents.changeCallback(ChunklockGameRules.ENABLED).register((value, server) -> {
			if (ChunkLockManager.isEnabled(server) == value) {
				return;
			}
			ChunkLockManager.setEnabled(server, value);
		});
		GameRuleEvents.changeCallback(ChunklockGameRules.CREATIVE_BYPASS_COLLISION).register((value, server) -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				ChunkLockNetworking.syncToPlayer(player);
			}
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			ChunkLockManager.applyWorldCreationEnablement(server);
			if (!ChunkLockManager.isEnabled(server)) {
				return;
			}
			ChunklockScoreboard.register(server);
			ServerLevel overworld = server.getLevel(Level.OVERWORLD);
			if (overworld != null) {
				ChunkLockManager.ensureWorldInitialized(overworld);
			}
			ServerLevel end = server.getLevel(Level.END);
			if (end != null) {
				ChunkLockManager.ensureWorldInitialized(end);
			}
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.getPlayer();
			ChunkLockManager.onPlayerJoin(player);
			// Sync early so client block protection matches before first interactions.
			ChunkLockNetworking.syncToPlayer(player);
			if (ChunkLockManager.isEnabled(server)) {
				SpawnGuard.ensureInUnlockedChunk(player);
				MovementGuard.onJoin(player);
				ChunkLockNetworking.syncToPlayer(player);
				ChunklockWelcome.onPlayerJoin(player);
			}
			LAST_SYNC_CHUNK.put(player.getUUID(), player.chunkPosition().pack());
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ServerPlayer player = handler.getPlayer();
			MovementGuard.onDisconnect(player);
			PortalArrival.onDisconnect(player);
			LAST_SYNC_CHUNK.remove(player.getUUID());
		});

		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			if (ChunkLockManager.isEnabled(newPlayer.level())) {
				SpawnGuard.ensureInUnlockedChunk(newPlayer);
				MovementGuard.onRespawn(newPlayer);
			}
			ChunkLockNetworking.syncToPlayer(newPlayer);
			LAST_SYNC_CHUNK.put(newPlayer.getUUID(), newPlayer.chunkPosition().pack());
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (!ChunkLockManager.isEnabled(server)) {
				return;
			}
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				PortalArrival.tick(player);
				MovementGuard.tick(player);

				long packed = player.chunkPosition().pack();
				Long last = LAST_SYNC_CHUNK.get(player.getUUID());
				if (last == null || last != packed) {
					LAST_SYNC_CHUNK.put(player.getUUID(), packed);
					ChunkLockNetworking.syncToPlayer(player);
				}
			}
		});

		LOGGER.info("Chunklock initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
