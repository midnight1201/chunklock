package net.midnight.chunklock.logic;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/**
 * Per-player chunk unlock counters (mirrors the original datapack objectives).
 */
public final class ChunklockScoreboard {
	public static final String TOTAL = "ChunklockTotalUnlockedChunks";
	public static final String OVERWORLD = "ChunklockOverworldUnlockedChunks";
	public static final String NETHER = "ChunklockNetherUnlockedChunks";
	public static final String END = "ChunklockEndUnlockedChunks";

	private ChunklockScoreboard() {}

	public static void register(MinecraftServer server) {
		Scoreboard scoreboard = server.getScoreboard();
		Objective total = getOrCreate(scoreboard, TOTAL, Component.translatable("chunklock.scoreboard.total"));
		scoreboard.setDisplayObjective(DisplaySlot.LIST, total);
		getOrCreate(scoreboard, OVERWORLD, Component.translatable("chunklock.scoreboard.overworld"));
		getOrCreate(scoreboard, NETHER, Component.translatable("chunklock.scoreboard.nether"));
		getOrCreate(scoreboard, END, Component.translatable("chunklock.scoreboard.end"));
	}

	public static int incrementPlayerUnlock(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		if (server == null) {
			return 0;
		}
		Scoreboard scoreboard = server.getScoreboard();
		Objective total = scoreboard.getObjective(TOTAL);
		if (total == null) {
			register(server);
			total = scoreboard.getObjective(TOTAL);
		}

		scoreboard.getOrCreatePlayerScore(player, total).add(1);
		Objective dimension = dimensionObjective(server.getScoreboard(), player.level());
		if (dimension != null) {
			scoreboard.getOrCreatePlayerScore(player, dimension).add(1);
		}
		return scoreboard.getOrCreatePlayerScore(player, total).get();
	}

	private static Objective dimensionObjective(Scoreboard scoreboard, ServerLevel level) {
		String name;
		if (level.dimension() == Level.OVERWORLD) {
			name = OVERWORLD;
		} else if (level.dimension() == Level.NETHER) {
			name = NETHER;
		} else if (level.dimension() == Level.END) {
			name = END;
		} else {
			return null;
		}
		return scoreboard.getObjective(name);
	}

	public static void resetAll(MinecraftServer server) {
		Scoreboard scoreboard = server.getScoreboard();
		for (Objective objective : new Objective[]{
				scoreboard.getObjective(TOTAL),
				scoreboard.getObjective(OVERWORLD),
				scoreboard.getObjective(NETHER),
				scoreboard.getObjective(END)
		}) {
			if (objective == null) {
				continue;
			}
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				scoreboard.getOrCreatePlayerScore(player, objective).set(0);
			}
		}
	}

	private static Objective getOrCreate(Scoreboard scoreboard, String name, Component displayName) {
		Objective objective = scoreboard.getObjective(name);
		if (objective != null) {
			return objective;
		}
		return scoreboard.addObjective(
				name,
				ObjectiveCriteria.DUMMY,
				displayName,
				ObjectiveCriteria.RenderType.INTEGER,
				true,
				null
		);
	}
}
