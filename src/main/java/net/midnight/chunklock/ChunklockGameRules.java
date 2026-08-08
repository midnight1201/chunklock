package net.midnight.chunklock;

import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;
import net.midnight.Chunklock;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;

/**
 * World-creation / {@code /gamerule} toggle. Default off — Chunklock only runs when enabled.
 */
public final class ChunklockGameRules {
	public static final GameRule<Boolean> ENABLED = GameRuleBuilder
			.forBoolean(false)
			.category(GameRuleCategory.MISC)
			.buildAndRegister(Chunklock.id("enabled"));

	public static final GameRule<Boolean> LOOP_UNLOCKING = GameRuleBuilder
			.forBoolean(false)
			.category(GameRuleCategory.MISC)
			.buildAndRegister(Chunklock.id("loop_unlocking"));

	public static final GameRule<Boolean> CREATIVE_BYPASS_COLLISION = GameRuleBuilder
			.forBoolean(false)
			.category(GameRuleCategory.MISC)
			.buildAndRegister(Chunklock.id("creative_bypass_collision"));

	private ChunklockGameRules() {}

	/** Forces class init so the gamerule is registered during mod load. */
	public static void register() {}
}
