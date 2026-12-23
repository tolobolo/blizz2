package com.emrys.blizz_smp.gem;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/**
 * Gem cycler (vanilla item, see CustomItems). Right-click: the gem becomes a random different type right away.
 * Lives stay. The cycler is used up. (There used to be a 30 s wait saved in GemData.rerollAt; tickReroll still
 * finishes a wait saved by an older version.)
 */
public final class GemCycler {
	public static final String ID = "gem_cycler";

	private GemCycler() {
	}

	/** Same components as the recipe result in data/blizz_smp/recipe/gem_cycler.json. */
	public static ItemStack create() {
		ItemStack stack = CustomItems.create(ID, Component.literal("Book of Randomness").withStyle(s -> s.withColor(ChatFormatting.LIGHT_PURPLE).withItalic(false)), 64);
		CustomItems.setLore(stack, List.of(
			Component.literal("Right-click: your gem becomes a random other gem").withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false))));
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
		stack.consume(1, player);
		reroll(player);
		return InteractionResult.SUCCESS;
	}

	private static void reroll(ServerPlayer player) {
		Gem oldGem = Gems.gemOf(player);
		if (oldGem == null) {
			return; // gem was removed meanwhile
		}
		Gem newGem = Gems.randomGemExcept(oldGem, player.getRandom());
		GemKeeper.giveGem(player, newGem);
		player.sendSystemMessage(Component.literal("Your gem is now: ").withStyle(ChatFormatting.LIGHT_PURPLE)
			.append(newGem.displayName()));
	}

	/** Every tick: finishes a reroll wait saved by an older version (shows its countdown, then swaps). */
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
		reroll(player);
	}
}
