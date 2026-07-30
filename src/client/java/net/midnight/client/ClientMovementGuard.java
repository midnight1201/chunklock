package net.midnight.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.midnight.chunklock.logic.ChunkWallCollision;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

/**
 * Client-side wall prediction using synced chunk state.
 * Mirrors server MovementGuard soft-wall / fresh-entry eject (no damage).
 */
public final class ClientMovementGuard {
	private static boolean wasInRestricted;

	private ClientMovementGuard() {}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			LocalPlayer player = client.player;
			if (player == null || client.level == null) {
				wasInRestricted = false;
				return;
			}

			Entity moving = player.getRootVehicle();
			boolean inRestricted = ClientChunkLockState.isRestricted(moving.chunkPosition());

			if (client.gameMode == null || client.gameMode.getPlayerMode() == GameType.SPECTATOR) {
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
		});
	}

	public static void clear() {
		wasInRestricted = false;
	}
}
