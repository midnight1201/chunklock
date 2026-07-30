package net.midnight.chunklock.logic;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Pay / unlock feedback sounds from the original datapack.
 */
public final class ChunklockSounds {
	private ChunklockSounds() {}

	public static void playPartialPay(ServerLevel level, ServerPlayer player) {
		play(level, player, SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.BLOCKS, 1.0F, 1.5F);
	}

	public static void playUnlock(ServerLevel level, ServerPlayer player, int totalUnlocked) {
		playPartialPay(level, player);

		if (totalUnlocked == 1) {
			playForAll(level, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.8F);
			return;
		}
		if (totalUnlocked % 128 == 0) {
			playForAll(level, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.9F);
		} else if (totalUnlocked % 64 == 0) {
			playForAll(level, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F);
		} else if (totalUnlocked % 32 == 0) {
			playForAll(level, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.2F);
		} else if (totalUnlocked % 16 == 0) {
			play(level, player, SoundEvents.PLAYER_LEVELUP, SoundSource.AMBIENT, 1.0F, 0.8F);
		} else if (totalUnlocked % 8 == 0) {
			play(level, player, SoundEvents.PLAYER_LEVELUP, SoundSource.AMBIENT, 1.0F, 1.2F);
		}
	}

	private static void playForAll(ServerLevel level, SoundEvent sound, float pitch) {
		for (ServerPlayer listener : level.players()) {
			play(level, listener, sound, SoundSource.AMBIENT, 1.0F, pitch);
		}
	}

	private static void play(
			ServerLevel level,
			ServerPlayer player,
			SoundEvent sound,
			SoundSource source,
			float volume,
			float pitch
	) {
		// First arg is "except" — null so the paying player also hears it.
		level.playSound(null, player.getX(), player.getY(), player.getZ(), sound, source, volume, pitch);
	}
}
