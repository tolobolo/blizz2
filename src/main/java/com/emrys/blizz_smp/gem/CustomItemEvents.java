package com.emrys.blizz_smp.gem;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/** Right-click (use) of our vanilla-based items. Runs on the server; clients don't need the mod. */
public final class CustomItemEvents {
	private CustomItemEvents() {
	}

	public static void init() {
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}
			ItemStack stack = player.getItemInHand(hand);
			String id = CustomItems.idOf(stack);
			if (id == null) {
				return InteractionResult.PASS;
			}
			if (id.equals(Heart.ID)) {
				return Heart.use(serverPlayer, stack);
			}
			if (id.equals(GemCycler.ID)) {
				return GemCycler.use(serverPlayer, stack);
			}
			Gem gem = Gems.of(stack);
			if (gem != null) {
				return gem.use(serverPlayer, stack, hand == InteractionHand.MAIN_HAND);
			}
			return InteractionResult.PASS;
		});
	}
}
