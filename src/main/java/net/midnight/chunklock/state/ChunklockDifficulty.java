package net.midnight.chunklock.state;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * Global cost-scaling difficulty (mirrors the original datapack's four modes).
 */
public enum ChunklockDifficulty {
	EASY(1, ChatFormatting.WHITE, false, 1),
	NORMAL(2, ChatFormatting.AQUA, true, 1),
	HARD(3, ChatFormatting.YELLOW, true, 4),
	IMPOSSIBLE(4, ChatFormatting.RED, true, 16);

	private final int id;
	private final ChatFormatting color;
	private final boolean scalesWithProgress;
	private final int costMultiplier;

	ChunklockDifficulty(int id, ChatFormatting color, boolean scalesWithProgress, int costMultiplier) {
		this.id = id;
		this.color = color;
		this.scalesWithProgress = scalesWithProgress;
		this.costMultiplier = costMultiplier;
	}

	public int id() {
		return id;
	}

	public String translationKey() {
		return "chunklock.difficulty." + name().toLowerCase(Locale.ROOT);
	}

	public Component displayComponent() {
		return Component.translatable(translationKey()).withStyle(color);
	}

	public Component descriptionComponent() {
		return Component.translatable(translationKey() + ".description");
	}

	public ChatFormatting color() {
		return color;
	}

	public boolean scalesWithProgress() {
		return scalesWithProgress;
	}

	public int costMultiplier() {
		return costMultiplier;
	}

	public boolean allowsDiamondUnlock() {
		return this == EASY;
	}

	public static ChunklockDifficulty fromId(int id) {
		for (ChunklockDifficulty value : values()) {
			if (value.id == id) {
				return value;
			}
		}
		return NORMAL;
	}

	public static Optional<ChunklockDifficulty> parse(String name) {
		if (name == null || name.isBlank()) {
			return Optional.empty();
		}
		return switch (name.toLowerCase(Locale.ROOT)) {
			case "easy", "e" -> Optional.of(EASY);
			case "normal", "n" -> Optional.of(NORMAL);
			case "hard", "h" -> Optional.of(HARD);
			case "impossible", "i" -> Optional.of(IMPOSSIBLE);
			default -> Optional.empty();
		};
	}
}
