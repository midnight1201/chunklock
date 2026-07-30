package net.midnight.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.midnight.chunklock.network.ChunkBorderInteractPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;

/**
 * Client-side locked chunk border interactions when not clicking a concrete block face.
 * Uses the same look target as {@link ChunkCostHud}: if the HUD would show, air use/pick work.
 */
public final class ClientBorderInteractions {
	private ClientBorderInteractions() {}

	public static void register() {
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (client.gui.screen() != null) {
				return;
			}

			LocalPlayer player = client.player;
			if (player == null || client.level == null || player.isSpectator()) {
				return;
			}

			ChunkPos target = resolveTarget(player);
			if (target == null) {
				return;
			}

			handlePick(client, target);
			handleUseOnMiss(client, player, target);
		});
	}

	private static void handlePick(Minecraft client, ChunkPos target) {
		ClientChunkLockState.Cost cost = ClientChunkLockState.getCost(target);
		if (cost == null || cost.itemOrAir() == Items.AIR || cost.remaining() <= 0) {
			return;
		}

		while (client.options.keyPickItem.consumeClick()) {
			ClientPlayNetworking.send(new ChunkBorderInteractPayload(
					target,
					ChunkBorderInteractPayload.Action.PICK,
					InteractionHand.MAIN_HAND
			));
		}
	}

	/**
	 * Air / miss clicks never hit {@code UseBlockCallback}. When the HUD target is active,
	 * right-click pays that chunk (empty hand or held item).
	 */
	private static void handleUseOnMiss(Minecraft client, LocalPlayer player, ChunkPos target) {
		if (!ClientLockedChunkTargeting.isBlockMiss(player)) {
			return;
		}

		while (client.options.keyUse.consumeClick()) {
			InteractionHand hand = !player.getMainHandItem().isEmpty()
					? InteractionHand.MAIN_HAND
					: InteractionHand.OFF_HAND;
			ClientPlayNetworking.send(new ChunkBorderInteractPayload(
					target,
					ChunkBorderInteractPayload.Action.USE,
					hand
			));
		}
	}

	/** Same resolution rules as {@link ChunkCostHud}. */
	private static ChunkPos resolveTarget(LocalPlayer player) {
		ChunkPos target = ClientLockedChunkTargeting.resolveLookTarget(player);
		if (target == null || !ClientLockedChunkTargeting.isWithinInteractionRange(player, target)) {
			return null;
		}
		return target;
	}
}
