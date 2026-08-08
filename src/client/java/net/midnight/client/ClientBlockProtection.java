package net.midnight.client;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.world.level.ChunkPos;

/**
 * Suppresses vanilla block outline on restricted chunks (locked or unknown).
 * Locked border faces use the cost HUD / payment path instead of build-off.
 */
public final class ClientBlockProtection {
	private ClientBlockProtection() {}

	public static void register() {
		LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
			if (outline == null) {
				return true;
			}
			return !ClientChunkLockState.isRestricted(ChunkPos.containing(outline.pos()));
		});
	}
}
