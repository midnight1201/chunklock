package net.midnight.client;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Suppresses vanilla block outline on restricted chunks (locked or unknown),
 * except when looking at a face that opens into unlocked space (build-off).
 */
public final class ClientBlockProtection {
	private ClientBlockProtection() {}

	public static void register() {
		LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
			if (outline == null) {
				return true;
			}
			if (!ClientChunkLockState.isRestricted(ChunkPos.containing(outline.pos()))) {
				return true;
			}

			HitResult hit = Minecraft.getInstance().hitResult;
			if (hit instanceof BlockHitResult blockHit
					&& blockHit.getType() == HitResult.Type.BLOCK
					&& blockHit.getBlockPos().equals(outline.pos())) {
				ChunkPos adjacent = ChunkPos.containing(outline.pos().relative(blockHit.getDirection()));
				if (!ClientChunkLockState.isRestricted(adjacent)) {
					return true;
				}
			}
			return false;
		});
	}
}
