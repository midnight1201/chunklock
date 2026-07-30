package net.midnight.chunklock.logic;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.midnight.chunklock.state.ChunkLockManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Unlocks destination chunks when arriving via dimension change (nether/end portals)
 * or end gateways (same-dimension long-range teleport from a gateway block).
 */
public final class PortalArrival {
	/** Gateway exits are far; chorus fruit / walk steps stay well below this. */
	private static final double GATEWAY_TELEPORT_DISTANCE_SQR = 64.0 * 64.0;
	private static final Map<UUID, Vec3> LAST_END_POS = new HashMap<>();

	private PortalArrival() {}

	public static void register() {
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(
				(player, origin, destination) -> onArrived(player)
		);
	}

	public static void onArrived(ServerPlayer player) {
		ChunkLockManager.ensureWorldInitialized(player.level());
		ChunkLockManager.unlockArrivalChunk(player.level(), player.chunkPosition());
		MovementGuard.onJoin(player);
		LAST_END_POS.remove(player.getUUID());
	}

	public static void onDisconnect(ServerPlayer player) {
		LAST_END_POS.remove(player.getUUID());
	}

	/**
	 * Detects End gateway teleports without a mixin. A same-dimension jump &gt;= 64
	 * blocks that started next to an end gateway unlocks the landing chunk.
	 */
	public static void tick(ServerPlayer player) {
		ServerLevel level = player.level();
		if (level.dimension() != Level.END) {
			LAST_END_POS.remove(player.getUUID());
			return;
		}

		Vec3 now = player.position();
		UUID id = player.getUUID();
		Vec3 prev = LAST_END_POS.put(id, now);
		if (prev == null) {
			return;
		}

		double dx = now.x - prev.x;
		double dz = now.z - prev.z;
		if (dx * dx + dz * dz < GATEWAY_TELEPORT_DISTANCE_SQR) {
			return;
		}
		if (!nearEndGateway(level, prev)) {
			return;
		}

		ChunkLockManager.unlockArrivalChunk(level, player.chunkPosition());
		MovementGuard.onJoin(player);
	}

	private static boolean nearEndGateway(ServerLevel level, Vec3 pos) {
		BlockPos center = BlockPos.containing(pos);
		for (BlockPos check : BlockPos.betweenClosed(
				center.offset(-2, -1, -2),
				center.offset(2, 3, 2)
		)) {
			if (level.getBlockState(check).getBlock() instanceof EndGatewayBlock) {
				return true;
			}
		}
		return false;
	}
}
