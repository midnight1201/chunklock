package net.midnight.chunklock.logic;

import net.midnight.chunklock.state.ChunkLockManager;
import net.midnight.chunklock.state.ChunklockDifficulty;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.util.Locale;

/**
 * First-join / difficulty picker chat.
 */
public final class ChunklockWelcome {
	private static final String SEEN_OBJECTIVE = "ChunklockSeenWelcome";

	private ChunklockWelcome() {}

	public static void onPlayerJoin(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		if (server == null) {
			return;
		}
		if (!ChunkLockManager.isEnabled(server)) {
			return;
		}
		if (ChunkLockManager.hasPlayerPaidUnlocks(server)) {
			return;
		}
		if (hasSeenWelcome(server, player)) {
			return;
		}
		markSeenWelcome(server, player);
		sendWelcome(player, server);
	}

	public static void sendWelcome(ServerPlayer player, MinecraftServer server) {
		ChunklockDifficulty current = ChunkLockManager.getDifficulty(player.level());
		player.sendSystemMessage(Component.translatable(
				"chunklock.welcome.line1",
				Component.translatable("chunklock.name").withStyle(style -> style.withColor(ChatFormatting.GOLD).withBold(true))
		).withStyle(ChatFormatting.WHITE));
		player.sendSystemMessage(Component.translatable("chunklock.welcome.line2").withStyle(ChatFormatting.GRAY));
		player.sendSystemMessage(Component.translatable("chunklock.welcome.current_difficulty", current.displayComponent()));
		sendDifficultyPicker(player, server);
	}

	public static void sendDifficultyPicker(ServerPlayer player, MinecraftServer server) {
		boolean lockedIn = ChunkLockManager.hasPlayerPaidUnlocks(server);
		player.sendSystemMessage(Component.translatable("chunklock.welcome.picker_title")
				.withStyle(style -> style.withColor(ChatFormatting.GOLD).withBold(true))
				.append(Component.translatable(
						lockedIn ? "chunklock.welcome.picker_hint_locked" : "chunklock.welcome.picker_hint_early"
				).withStyle(style -> style.withColor(ChatFormatting.WHITE).withItalic(true))));
		player.sendSystemMessage(difficultyOption(ChunklockDifficulty.EASY));
		player.sendSystemMessage(difficultyOption(
				ChunklockDifficulty.NORMAL,
				Component.translatable("chunklock.difficulty.normal.recommended")
		));
		player.sendSystemMessage(difficultyOption(ChunklockDifficulty.HARD));
		player.sendSystemMessage(difficultyOption(ChunklockDifficulty.IMPOSSIBLE));
	}

	public static void clearSeenFlags(MinecraftServer server) {
		Scoreboard scoreboard = server.getScoreboard();
		Objective objective = scoreboard.getObjective(SEEN_OBJECTIVE);
		if (objective != null) {
			scoreboard.removeObjective(objective);
		}
	}

	private static Component difficultyOption(ChunklockDifficulty difficulty) {
		return difficultyOption(difficulty, difficulty.displayComponent());
	}

	private static Component difficultyOption(ChunklockDifficulty difficulty, Component label) {
		String mode = difficulty.name().toLowerCase(Locale.ROOT);
		return Component.translatable("chunklock.welcome.option", label)
				.withStyle(style -> style.withColor(difficulty.color())
						.withClickEvent(new ClickEvent.RunCommand("/chunklock difficulty " + mode))
						.withHoverEvent(new HoverEvent.ShowText(difficulty.descriptionComponent())));
	}

	private static boolean hasSeenWelcome(MinecraftServer server, ServerPlayer player) {
		Objective objective = getOrCreateSeenObjective(server.getScoreboard());
		return server.getScoreboard().getOrCreatePlayerScore(player, objective).get() > 0;
	}

	private static void markSeenWelcome(MinecraftServer server, ServerPlayer player) {
		Objective objective = getOrCreateSeenObjective(server.getScoreboard());
		server.getScoreboard().getOrCreatePlayerScore(player, objective).set(1);
	}

	private static Objective getOrCreateSeenObjective(Scoreboard scoreboard) {
		Objective objective = scoreboard.getObjective(SEEN_OBJECTIVE);
		if (objective != null) {
			return objective;
		}
		return scoreboard.addObjective(
				SEEN_OBJECTIVE,
				ObjectiveCriteria.DUMMY,
				Component.translatable("chunklock.welcome.objective"),
				ObjectiveCriteria.RenderType.INTEGER,
				true,
				null
		);
	}
}
