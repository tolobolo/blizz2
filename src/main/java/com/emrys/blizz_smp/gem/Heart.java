package com.emrys.blizz_smp.gem;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/** Heart (vanilla item, see CustomItems): right-click for +1 gem life. Used up. Refused at max lives or without a gem. */
public final class Heart {
	public static final String ID = "heart";
	public static final int LIVES_ADDED = 1;

	private Heart() {
	}

	/** Same components as the recipe result in data/blizz_smp/recipe/heart.json. */
	public static ItemStack create() {
		ItemStack stack = CustomItems.create(ID, Component.literal("Book of Gem Regeneration").withStyle(s -> s.withColor(ChatFormatting.RED).withItalic(false)), 64);
		CustomItems.setLore(stack, List.of(
			Component.literal("Right-click: +1 life for your gem").withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false))));
		return stack;
	}

	public static InteractionResult use(ServerPlayer player, ItemStack stack) {
		GemData data = GemData.get(player);
		if (Gems.gemOf(player) == null) {
			player.sendSystemMessage(Component.literal("You don't have a gem.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.FAIL;
		}
		if (data.lives() >= GemData.MAX_LIVES) {
			player.sendSystemMessage(Component.literal("Your gem already has max lives.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.FAIL;
		}
		GemData updated = data.withLives(data.lives() + LIVES_ADDED);
		GemData.set(player, updated);
		stack.consume(1, player);
		player.sendSystemMessage(Component.literal("Your gem now has " + updated.lives() + "/" + GemData.MAX_LIVES + " lives")
			.withStyle(ChatFormatting.RED), true);
		return InteractionResult.SUCCESS;
	}
}
