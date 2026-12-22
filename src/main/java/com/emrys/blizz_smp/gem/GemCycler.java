package com.emrys.blizz_smp.gem;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/**
 * Gem cycler (vanilla item, see CustomItems). Right-click to start a reroll; after 30 s the gem becomes a random
 * different type. Lives stay. The cycler is used up at the start. The finish time is saved on the player
 * (GemData.rerollAt), so a restart or logging out doesn't lose it; GemKeeper's tick calls tickReroll.
 */
public final class GemCycler {
	public static final String ID = "gem_cycler";
	public static final int REROLL_TICKS = 30 * 20;

	private GemCycler() {
	}

	/** Same components as the recipe result in data/blizz_smp/recipe/gem_cycler.json. */
	public static ItemStack create() {
		ItemStack stack = CustomItems.create(ID, Component.literal("Book of Randomness").withStyle(s -> s.withColor(ChatFormatting.LIGHT_PURPLE).withItalic(false)), 64);
		CustomItems.setLore(stack, List.of(
			Component.literal("Right-click: your gem becomes a random other gem after 30s").withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false))));
		return stack;
	}

	public static InteractionResult use(ServerPlayer player, ItemStack stack) {
		GemData data = GemData.get(player);
		if (Gems.gemOf(player) == null) {
			player.sendSystemMessage(Component.literal("You don't have a gem.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.FAIL;
		}
		if (data.isRerolling()) {
			player.sendSystemMessage(Component.literal("Your gem is already rerolling.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.FAIL;
		}
		long now = player.level().getServer().overworld().getGameTime();
		GemData.set(player, data.withRerollAt(now + REROLL_TICKS));
		stack.consume(1, player);
		player.sendSystemMessage(Component.literal("Starting the reroll... your gem changes in 30 seconds.")
			.withStyle(ChatFormatting.LIGHT_PURPLE));
		return InteractionResult.SUCCESS;
	}

	/** Every tick: shows the countdown, and swaps the gem when the time is up. */
	public static void tickReroll(ServerPlayer player, long now) {
		GemData data = GemData.get(player);
		if (!data.isRerolling()) {
			return;
		}
		long left = data.rerollAt() - now;
		if (left > 0) {
			if (left % 20 == 0) {
				player.sendSystemMessage(Component.literal("Reroll in " + (left / 20) + "s").withStyle(ChatFormatting.LIGHT_PURPLE), true);
			}
			return;
		}
		GemData.set(player, data.withRerollAt(0));
		Gem oldGem = Gems.gemOf(player);
		if (oldGem == null) {
			return; // gem was removed meanwhile
		}
		Gem newGem = Gems.randomGemExcept(oldGem, player.getRandom());
		GemKeeper.giveGem(player, newGem);
		player.sendSystemMessage(Component.literal("Your gem is now: ").withStyle(ChatFormatting.LIGHT_PURPLE)
			.append(newGem.displayName()));
	}
}
