package net.midnight.chunklock.state;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Lets common code query client-side lock/cost state without depending on client classes.
 */
public final class ChunkLockView {
	private static volatile Predicate<ChunkPos> clientRestrictedCheck = pos -> false;
	private static volatile Predicate<ChunkPos> clientLockedCheck = pos -> false;
	private static volatile BiPredicate<ChunkPos, ItemStack> clientUnlockCheck = (pos, stack) -> false;

	private ChunkLockView() {}

	public static void setClientRestrictedCheck(Predicate<ChunkPos> check) {
		clientRestrictedCheck = check != null ? check : pos -> false;
	}

	public static void setClientLockedCheck(Predicate<ChunkPos> check) {
		clientLockedCheck = check != null ? check : pos -> false;
	}

	public static void setClientUnlockCheck(BiPredicate<ChunkPos, ItemStack> check) {
		clientUnlockCheck = check != null ? check : (pos, stack) -> false;
	}

	public static boolean isRestrictedOnClient(ChunkPos pos) {
		return clientRestrictedCheck.test(pos);
	}

	public static boolean isLockedOnClient(ChunkPos pos) {
		return clientLockedCheck.test(pos);
	}

	public static boolean canClientAttemptUnlock(ChunkPos pos, ItemStack stack) {
		return clientUnlockCheck.test(pos, stack);
	}
}
