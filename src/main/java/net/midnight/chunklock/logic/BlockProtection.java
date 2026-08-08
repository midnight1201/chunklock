package net.midnight.chunklock.logic;

import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.midnight.chunklock.state.ChunkLockManager;
import net.midnight.chunklock.state.ChunkLockView;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block protection for restricted chunks, plus right-click unlock payments on locked chunks.
 */
public final class BlockProtection {
	private BlockProtection() {}

	public static void register() {
		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
			if (player.isSpectator()) {
				return InteractionResult.PASS;
			}
			if (!isRestricted(level, pos)) {
				return InteractionResult.PASS;
			}
			return InteractionResult.FAIL;
		});

		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			if (player.isSpectator()) {
				return true;
			}
			if (!isRestricted(level, pos)) {
				return true;
			}
			if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
				resyncBlock(serverPlayer, serverLevel, pos);
			}
			return false;
		});

		// Boats/pigs/etc. in restricted chunks: no mount or other right-click use from unlocked.
		UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (player.isSpectator()) {
				return InteractionResult.PASS;
			}
			if (!isRestrictedEntity(level, entity)) {
				return InteractionResult.PASS;
			}
			return InteractionResult.FAIL;
		});

		UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
			if (player.isSpectator()) {
				return InteractionResult.PASS;
			}

			BlockPos clicked = hitResult.getBlockPos();
			BlockPos adjacent = clicked.relative(hitResult.getDirection());
			// Pay when looking into a locked chunk, or at a locked block face (border).
			ChunkPos payChunk = resolvePayChunkFromBlockHit(level, clicked, adjacent);

			if (payChunk != null) {
				if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
					ChunkLockManager.tryPayToUnlock(serverPlayer, serverLevel, payChunk, hand);
					resyncBlock(serverPlayer, serverLevel, clicked);
					resyncBlock(serverPlayer, serverLevel, adjacent);
				}
				// SUCCESS on both sides so the client use packet reaches the server.
				return InteractionResult.SUCCESS;
			}

			if (!isRestricted(level, clicked) && !isRestricted(level, adjacent)) {
				return InteractionResult.PASS;
			}

			if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
				resyncBlock(serverPlayer, serverLevel, clicked);
				resyncBlock(serverPlayer, serverLevel, adjacent);
				serverPlayer.containerMenu.broadcastChanges();
			}

			return InteractionResult.FAIL;
		});
	}

	private static boolean isRestrictedEntity(Level level, Entity entity) {
		Entity root = entity.getRootVehicle();
		return isRestricted(level, root.blockPosition()) || isRestricted(level, entity.blockPosition());
	}

	/**
	 * Unlock pay when the click enters a locked chunk, or when looking at a locked
	 * border block face (same as air-looking at the wall).
	 */
	private static ChunkPos resolvePayChunkFromBlockHit(Level level, BlockPos clicked, BlockPos adjacent) {
		ChunkPos adjacentChunk = ChunkPos.containing(adjacent);
		if (isLocked(level, adjacentChunk)) {
			return adjacentChunk;
		}
		ChunkPos clickedChunk = ChunkPos.containing(clicked);
		if (isLocked(level, clickedChunk)) {
			return clickedChunk;
		}
		return null;
	}

	private static void resyncBlock(ServerPlayer player, ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		player.connection.send(new ClientboundBlockUpdatePacket(pos, state));
	}

	private static boolean isLocked(Level level, ChunkPos chunkPos) {
		if (level.isClientSide()) {
			return ChunkLockView.isLockedOnClient(chunkPos);
		}
		if (level instanceof ServerLevel serverLevel) {
			return ChunkLockManager.isLocked(serverLevel, chunkPos);
		}
		return false;
	}

	private static boolean isRestricted(Level level, BlockPos pos) {
		ChunkPos chunkPos = ChunkPos.containing(pos);
		if (level.isClientSide()) {
			return ChunkLockView.isRestrictedOnClient(chunkPos);
		}
		if (level instanceof ServerLevel serverLevel) {
			return ChunkLockManager.isRestricted(serverLevel, chunkPos);
		}
		return false;
	}
}
