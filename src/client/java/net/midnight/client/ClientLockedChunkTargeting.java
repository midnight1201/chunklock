package net.midnight.client;

import net.midnight.chunklock.logic.LockedChunkTargeting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ChunkPos;

public final class ClientLockedChunkTargeting {
	private ClientLockedChunkTargeting() {}

	public static ChunkPos resolveLookTarget(LocalPlayer player) {
		return LockedChunkTargeting.resolveLookTarget(player, ClientChunkLockState::isLocked);
	}

	public static boolean isBlockMiss(LocalPlayer player) {
		return LockedChunkTargeting.isBlockMiss(player);
	}

	public static boolean isWithinInteractionRange(LocalPlayer player, ChunkPos pos) {
		return LockedChunkTargeting.isWithinInteractionRange(player, pos);
	}
}
