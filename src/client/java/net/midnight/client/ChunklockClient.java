package net.midnight.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.midnight.chunklock.network.LockedChunksPayload;
import net.midnight.chunklock.state.ChunkLockView;

public class ChunklockClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ChunkLockView.setClientRestrictedCheck(ClientChunkLockState::isRestricted);
		ChunkLockView.setClientLockedCheck(ClientChunkLockState::isLocked);
		ChunkLockView.setClientUnlockCheck((pos, stack) -> {
			ClientChunkLockState.Cost cost = ClientChunkLockState.getCost(pos);
			return cost != null && cost.matches(stack);
		});

		ClientPlayNetworking.registerGlobalReceiver(LockedChunksPayload.TYPE, (payload, context) -> {
			context.client().execute(() ->
					ClientChunkLockState.replaceAll(
							payload.disabled(),
							payload.creativeBypassCollision(),
							payload.lockedChunks(),
							payload.unlockedChunks()
					));
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ClientChunkLockState.clear();
			ClientMovementGuard.clear();
		});

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ChunkBorderRenderer.close());

		ChunkBorderRenderer.register();
		ChunkCostHud.register();
		ClientBlockProtection.register();
		ClientBorderInteractions.register();
		ClientMovementGuard.register();
	}
}
