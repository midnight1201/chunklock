package net.midnight.chunklock.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.midnight.chunklock.logic.ChunkCostRoller;
import net.midnight.chunklock.network.ChunkLockNetworking;
import net.midnight.chunklock.state.ChunkData;
import net.midnight.chunklock.state.ChunkLockManager;
import net.midnight.chunklock.state.ChunkLockState;
import net.midnight.chunklock.state.ChunklockDifficulty;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.midnight.chunklock.logic.ChunklockWelcome;

public final class ChunklockDebugCommands {
	private ChunklockDebugCommands() {}

	public static void register() {
		CommandRegistrationCallback.EVENT.register(ChunklockDebugCommands::registerCommands);
	}

	private static void registerCommands(
			CommandDispatcher<CommandSourceStack> dispatcher,
			net.minecraft.commands.CommandBuildContext buildContext,
			net.minecraft.commands.Commands.CommandSelection environment
	) {
		dispatcher.register(Commands.literal("chunklock")
				.then(Commands.literal("difficulty")
						.requires(ChunklockDebugCommands::canUseDifficulty)
						.executes(context -> showDifficultyPicker(context.getSource()))
						.then(Commands.argument("mode", StringArgumentType.word())
								.suggests((context, builder) -> {
									builder.suggest("easy");
									builder.suggest("normal");
									builder.suggest("hard");
									builder.suggest("impossible");
									return builder.buildFuture();
								})
								.executes(context -> setDifficulty(
										context.getSource(),
										StringArgumentType.getString(context, "mode")
								))
						)
				)
				.then(Commands.literal("reset")
						.requires(ChunklockDebugCommands::cheatsEnabled)
						.executes(context -> showResetConfirmation(context.getSource()))
						.then(Commands.literal("confirm")
								.requires(ChunklockDebugCommands::cheatsEnabled)
								.executes(context -> confirmReset(context.getSource()))
						)
				)
				.then(Commands.literal("disable")
						.requires(ChunklockDebugCommands::cheatsEnabled)
						.executes(context -> showDisableConfirmation(context.getSource()))
						.then(Commands.literal("confirm")
								.requires(ChunklockDebugCommands::cheatsEnabled)
								.executes(context -> confirmDisable(context.getSource()))
						)
				)
				.then(Commands.literal("enable")
						.requires(ChunklockDebugCommands::cheatsEnabled)
						.executes(context -> showEnableConfirmation(context.getSource()))
						.then(Commands.literal("confirm")
								.requires(ChunklockDebugCommands::cheatsEnabled)
								.executes(context -> confirmEnable(context.getSource()))
						)
				)
				.then(Commands.literal("debug")
						.requires(ChunklockDebugCommands::cheatsEnabled)
						.then(Commands.literal("status")
								.executes(context -> sendStatus(context.getSource()))
						)
						.then(Commands.literal("lock")
								.executes(context -> setLocked(context.getSource(), true))
						)
						.then(Commands.literal("unlock")
								.executes(context -> setLocked(context.getSource(), false))
						)
						.then(Commands.literal("reroll")
								.executes(context -> rerollCost(context.getSource()))
						)
				));
	}

	private static boolean cheatsEnabled(CommandSourceStack source) {
		return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	private static boolean canUseDifficulty(CommandSourceStack source) {
		if (cheatsEnabled(source)) {
			return true;
		}
		var server = source.getServer();
		// Before any paid unlock, any player can pick difficulty (matches welcome clickables).
		return source.isPlayer()
				&& server != null
				&& !ChunkLockManager.hasPlayerPaidUnlocks(server);
	}

	private static int sendStatus(CommandSourceStack source) {
		ServerPlayer player = source.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
		if (player == null) {
			source.sendFailure(Component.translatable("chunklock.command.player_only"));
			return 0;
		}

		ChunkPos chunkPos = player.chunkPosition();
		ChunkLockState state = ChunkLockManager.getState(player.level());
		ChunklockDifficulty difficulty = ChunkLockManager.getDifficulty(player.level());
		if (!ChunkLockManager.isEnabled(player.level())) {
			source.sendSuccess(() -> Component.translatable("chunklock.command.disabled_hint"), false);
			return 1;
		}
		boolean known = state.isKnown(chunkPos);
		boolean locked = known && state.isLocked(chunkPos);

		if (locked) {
			ChunkData data = state.get(chunkPos).orElse(ChunkData.lockedWithoutCost());
			data = ChunkCostRoller.ensureCost(player.level(), chunkPos, data, state);
			ChunkLockNetworking.syncToTrackingPlayers(player.level(), chunkPos);
			ChunkData cost = data;
			source.sendSuccess(
					() -> Component.translatable(
							"chunklock.command.status.locked",
							chunkPos.x(),
							chunkPos.z(),
							cost.remainingCount(),
							new ItemStack(cost.costItemOrAir()).getHoverName(),
							difficulty.displayComponent()
					),
					false
			);
		} else {
			Component status = Component.translatable(
					known ? "chunklock.command.status.unlocked_label" : "chunklock.command.status.unknown_label"
			);
			source.sendSuccess(
					() -> Component.translatable(
							"chunklock.command.status.other",
							chunkPos.x(),
							chunkPos.z(),
							status,
							difficulty.displayComponent()
					),
					false
			);
		}
		return 1;
	}

	private static int setLocked(CommandSourceStack source, boolean locked) {
		ServerPlayer player = source.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
		if (player == null) {
			source.sendFailure(Component.translatable("chunklock.command.player_only"));
			return 0;
		}

		ChunkPos chunkPos = player.chunkPosition();
		ChunkLockManager.setLocked(player.level(), chunkPos, locked);
		source.sendSuccess(
				() -> Component.translatable(
						locked ? "chunklock.command.set_locked" : "chunklock.command.set_unlocked",
						chunkPos.x(),
						chunkPos.z()
				),
				false
		);
		return 1;
	}

	private static int rerollCost(CommandSourceStack source) {
		ServerPlayer player = source.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
		if (player == null) {
			source.sendFailure(Component.translatable("chunklock.command.player_only"));
			return 0;
		}

		ChunkPos chunkPos = player.chunkPosition();
		ChunkLockState state = ChunkLockManager.getState(player.level());
		ChunkData current = state.get(chunkPos).orElse(null);
		if (current == null) {
			source.sendFailure(Component.translatable("chunklock.command.reroll.unknown"));
			return 0;
		}
		if (!current.locked()) {
			source.sendFailure(Component.translatable("chunklock.command.reroll.unlocked"));
			return 0;
		}

		ChunkData rerolled = ChunkCostRoller.rollLocked(player.level(), chunkPos, state.unlockedCount());
		state.set(chunkPos, rerolled);
		ChunkLockNetworking.syncToTrackingPlayers(player.level(), chunkPos);
		source.sendSuccess(
				() -> Component.translatable(
						"chunklock.command.reroll.done",
						chunkPos.x(),
						chunkPos.z(),
						rerolled.remainingCount(),
						new ItemStack(rerolled.costItemOrAir()).getHoverName()
				),
				false
		);
		return 1;
	}

	private static int showDifficultyPicker(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		MinecraftServer server = source.getServer();
		if (server == null) {
			return 0;
		}

		ChunklockDifficulty current = ChunkLockManager.getDifficulty(server);
		source.sendSuccess(
				() -> Component.translatable("chunklock.command.difficulty.current", current.displayComponent()),
				false
		);
		if (player != null) {
			ChunklockWelcome.sendDifficultyPicker(player, server);
		} else {
			source.sendSuccess(() -> Component.translatable("chunklock.command.difficulty.console_hint"), false);
		}
		return 1;
	}

	private static int setDifficulty(CommandSourceStack source, String modeName) {
		MinecraftServer server = source.getServer();
		if (server == null) {
			return 0;
		}

		var parsed = ChunklockDifficulty.parse(modeName);
		if (parsed.isEmpty()) {
			source.sendFailure(Component.translatable("chunklock.command.difficulty.unknown"));
			return 0;
		}

		ChunklockDifficulty difficulty = parsed.get();
		ChunklockDifficulty previous = ChunkLockManager.getDifficulty(server);
		if (previous == difficulty) {
			source.sendSuccess(
					() -> Component.translatable("chunklock.command.difficulty.already", difficulty.displayComponent()),
					false
			);
			return 1;
		}

		boolean earlyGame = !ChunkLockManager.hasPlayerPaidUnlocks(server);
		ChunkLockManager.setDifficulty(server, difficulty);
		Component announcement = Component.translatable(
						"chunklock.command.difficulty.announcement",
						Component.translatable("chunklock.name").withStyle(Style.EMPTY.withColor(ChatFormatting.GOLD).withBold(true)),
						difficulty.displayComponent().copy().withStyle(style -> style.withBold(true))
				)
				.withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withBold(true));
		for (ServerPlayer online : server.getPlayerList().getPlayers()) {
			online.sendSystemMessage(announcement);
		}

		if (earlyGame) {
			source.sendSuccess(
					() -> Component.translatable("chunklock.command.difficulty.rerolled", difficulty.displayComponent()),
					false
			);
		} else {
			source.sendSuccess(
					() -> Component.translatable(
							"chunklock.command.difficulty.kept",
							clickable(
									"chunklock.command.difficulty.reset_link",
									"/chunklock reset",
									"chunklock.command.difficulty.reset_hover"
							)
					),
					false
			);
		}
		return 1;
	}

	private static int showResetConfirmation(CommandSourceStack source) {
		boolean disabled = source.getServer() != null && !ChunkLockManager.isEnabled(source.getServer());
		source.sendFailure(Component.translatable("chunklock.command.reset.title")
				.withStyle(style -> style.withColor(ChatFormatting.RED).withBold(true)));
		source.sendFailure(Component.translatable("chunklock.command.reset.line1").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.translatable("chunklock.command.reset.line2").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.translatable("chunklock.command.reset.line3").withStyle(ChatFormatting.GRAY));
		if (disabled) {
			source.sendFailure(Component.translatable("chunklock.command.reset.was_disabled").withStyle(ChatFormatting.YELLOW));
		}
		source.sendFailure(Component.empty()
				.append(clickable(
						"chunklock.command.reset.confirm_button",
						"/chunklock reset confirm",
						"chunklock.command.reset.confirm_hover"
				))
				.append(Component.literal("  "))
				.append(Component.translatable("chunklock.command.reset.cannot_undo").withStyle(ChatFormatting.DARK_GRAY)));
		return 0;
	}

	private static int confirmReset(CommandSourceStack source) {
		MinecraftServer server = source.getServer();
		if (server == null) {
			return 0;
		}

		boolean wasDisabled = !ChunkLockManager.isEnabled(server);
		ChunkLockManager.resetWorld(server);

		ServerLevel overworld = server.getLevel(Level.OVERWORLD);
		ChunkPos spawnChunk = overworld != null
				? ChunkPos.containing(overworld.getRespawnData().pos())
				: new ChunkPos(0, 0);

		source.sendSuccess(
				() -> Component.translatable(
						wasDisabled ? "chunklock.command.reset.done_reenabled" : "chunklock.command.reset.done",
						Component.literal(String.valueOf(spawnChunk.x())).withStyle(ChatFormatting.GOLD),
						Component.literal(String.valueOf(spawnChunk.z())).withStyle(ChatFormatting.GOLD)
				),
				true
		);
		return 1;
	}

	private static int showDisableConfirmation(CommandSourceStack source) {
		if (source.getServer() != null && !ChunkLockManager.isEnabled(source.getServer())) {
			source.sendFailure(Component.translatable("chunklock.command.disable.already").withStyle(ChatFormatting.GRAY));
			source.sendFailure(Component.translatable(
					"chunklock.command.disable.hint",
					clickable("chunklock.command.link.enable", "/chunklock enable", "chunklock.command.link.enable_hover"),
					clickable("chunklock.command.link.reset", "/chunklock reset", "chunklock.command.link.reset_hover")
			));
			return 0;
		}

		source.sendFailure(Component.translatable("chunklock.command.disable.title")
				.withStyle(style -> style.withColor(ChatFormatting.RED).withBold(true)));
		source.sendFailure(Component.translatable("chunklock.command.disable.line1").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.translatable("chunklock.command.disable.line2").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.translatable(
				"chunklock.command.disable.line3",
				Component.literal("/chunklock enable").withStyle(ChatFormatting.YELLOW),
				Component.literal("/chunklock reset").withStyle(ChatFormatting.YELLOW)
		).withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.empty()
				.append(clickable(
						"chunklock.command.disable.confirm_button",
						"/chunklock disable confirm",
						"chunklock.command.disable.confirm_hover"
				))
				.append(Component.literal("  "))
				.append(Component.translatable("chunklock.command.disable.can_reenable").withStyle(ChatFormatting.DARK_GRAY)));
		return 0;
	}

	private static int confirmDisable(CommandSourceStack source) {
		var server = source.getServer();
		if (server == null) {
			return 0;
		}
		if (!ChunkLockManager.isEnabled(server)) {
			source.sendFailure(Component.translatable("chunklock.command.disable.already_short"));
			return 0;
		}

		ChunkLockManager.setEnabled(server, false);
		Component announcement = Component.translatable(
				"chunklock.command.disable.announcement",
				Component.translatable("chunklock.name").withStyle(style -> style.withColor(ChatFormatting.GOLD).withBold(true))
		).withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withBold(true));
		for (ServerPlayer online : server.getPlayerList().getPlayers()) {
			online.sendSystemMessage(announcement);
		}
		source.sendSuccess(() -> Component.translatable("chunklock.command.disable.done"), true);
		return 1;
	}

	private static int showEnableConfirmation(CommandSourceStack source) {
		if (source.getServer() != null && ChunkLockManager.isEnabled(source.getServer())) {
			source.sendFailure(Component.translatable("chunklock.command.enable.already").withStyle(ChatFormatting.GRAY));
			return 0;
		}

		source.sendFailure(Component.translatable("chunklock.command.enable.title")
				.withStyle(style -> style.withColor(ChatFormatting.GOLD).withBold(true)));
		source.sendFailure(Component.translatable("chunklock.command.enable.line1").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.translatable("chunklock.command.enable.line2").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.translatable("chunklock.command.enable.line3").withStyle(ChatFormatting.GRAY));
		source.sendFailure(Component.empty()
				.append(clickable(
						"chunklock.command.enable.confirm_button",
						"/chunklock enable confirm",
						"chunklock.command.enable.confirm_hover"
				))
				.append(Component.literal("  "))
				.append(Component.translatable("chunklock.command.enable.requires_cheats").withStyle(ChatFormatting.DARK_GRAY)));
		return 0;
	}

	private static int confirmEnable(CommandSourceStack source) {
		var server = source.getServer();
		ServerPlayer player = source.getPlayer();
		if (server == null) {
			return 0;
		}
		if (ChunkLockManager.isEnabled(server)) {
			source.sendFailure(Component.translatable("chunklock.command.enable.already_short"));
			return 0;
		}

		ChunkLockManager.setEnabled(server, true);
		Component announcement = Component.translatable(
				"chunklock.command.enable.announcement",
				Component.translatable("chunklock.name").withStyle(style -> style.withColor(ChatFormatting.GOLD).withBold(true))
		).withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withBold(true));
		for (ServerPlayer online : server.getPlayerList().getPlayers()) {
			online.sendSystemMessage(announcement);
			if (online == player) {
				ChunklockWelcome.sendWelcome(online, server);
			}
		}
		source.sendSuccess(() -> Component.translatable("chunklock.command.enable.done"), true);
		return 1;
	}

	private static Component clickable(String labelKey, String command, String hoverKey) {
		return Component.translatable(labelKey)
				.withStyle(style -> style.withColor(ChatFormatting.RED).withBold(true)
						.withClickEvent(new ClickEvent.RunCommand(command))
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable(hoverKey))));
	}
}
