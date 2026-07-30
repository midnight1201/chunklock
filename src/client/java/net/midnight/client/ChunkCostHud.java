package net.midnight.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.midnight.Chunklock;

/**
 * Minimal client HUD for showing the current locked chunk unlock payment.
 */
public final class ChunkCostHud {
	private static ChunkPos lastTargetChunk;
	private static ClientChunkLockState.Cost lastCost;

	private ChunkCostHud() {}

	public static void register() {
		HudElementRegistry.attachElementAfter(
				VanillaHudElements.MISC_OVERLAYS,
				Chunklock.id("chunk_cost_hud"),
				(HudElement) ChunkCostHud::extract
		);
	}

	private static void extract(GuiGraphicsExtractor extractor, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		Level level = mc.level;
		if (player == null || level == null || player.isSpectator()) {
			return;
		}

		resolveTarget(player);

		if (lastTargetChunk == null || lastCost == null) {
			return;
		}

		ItemStack iconStack = new ItemStack(lastCost.itemOrAir(), 1);
		if (iconStack.getItem() == Items.AIR) {
			return;
		}

		int remaining = Math.max(0, lastCost.remaining());
		if (remaining <= 0) {
			return;
		}

		int x = 6;
		int y = 6;
		extractor.fill(x - 2, y - 2, x + 54, y + 22, 0x66000000);
		extractor.fakeItem(iconStack, x, y);
		extractor.text(mc.font, "x" + remaining, x + 18, y + 6, 0xFFFFFFFF);
	}

	private static void resolveTarget(LocalPlayer player) {
		lastTargetChunk = null;
		lastCost = null;

		ChunkPos target = ClientLockedChunkTargeting.resolveLookTarget(player);
		if (target == null || !ClientLockedChunkTargeting.isWithinInteractionRange(player, target)) {
			return;
		}

		lastTargetChunk = target;
		lastCost = ClientChunkLockState.getCost(target);
	}
}
