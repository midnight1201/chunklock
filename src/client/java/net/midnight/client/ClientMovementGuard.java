package net.midnight.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.midnight.chunklock.logic.ChunkWallCollision;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side wall prediction using synced chunk state.
 * Mirrors server MovementGuard soft-wall / fresh-entry eject (no damage).
 */
public final class ClientMovementGuard {
	private static boolean wasInRestricted;
	private static Vec3 lastSafePos;

	private ClientMovementGuard() {}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			LocalPlayer player = client.player;
			if (player == null || client.level == null) {
				wasInRestricted = false;
				lastSafePos = null;
				return;
			}

			Entity moving = player.getRootVehicle();
			boolean inRestricted = ClientChunkLockState.isRestricted(moving.chunkPosition());

			GameType gameMode = client.gameMode == null ? null : client.gameMode.getPlayerMode();
			boolean bypassesCollision = gameMode == GameType.SPECTATOR
					|| gameMode == GameType.CREATIVE && ClientChunkLockState.creativeBypassCollision();
			if (gameMode == null || bypassesCollision) {
				wasInRestricted = inRestricted;
				return;
			}

			if (inRestricted) {
				if (!wasInRestricted) {
					if (ChunkWallCollision.ejectToNearestUnlocked(
							moving,
							(level, pos) -> ClientChunkLockState.isRestricted(pos)
					)) {
						wasInRestricted = false;
						lastSafePos = moving.position();
						return;
					}
					if (lastSafePos != null) {
						ChunkWallCollision.snapTo(moving, lastSafePos);
						wasInRestricted = false;
						return;
					}
				}
				wasInRestricted = true;
				return;
			}

			wasInRestricted = false;
			ChunkWallCollision.blockEntryIntoLockedNeighbors(
					moving,
					(level, pos) -> ClientChunkLockState.isRestricted(pos)
			);
			if (!ClientChunkLockState.isRestricted(moving.chunkPosition())) {
				lastSafePos = moving.position();
			}
		});
	}

	public static void clear() {
		wasInRestricted = false;
		lastSafePos = null;
	}
}
