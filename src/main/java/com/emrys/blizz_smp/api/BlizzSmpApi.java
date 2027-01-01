package com.emrys.blizz_smp.api;

import com.emrys.blizz_smp.gem.Gem;

/**
 * For other mods (blizz_events calls this by reflection, so neither mod needs the other to build or run).
 * Keep these method names and signatures: changing them silently breaks the events.
 */
public final class BlizzSmpApi {
	private BlizzSmpApi() {
	}

	/** Gem cooldowns (primary, secondary, charges) are multiplied by this; 1 = normal, 0.5 = half (blood moon). */
	public static void setGemCooldownMultiplier(double multiplier) {
		Gem.cooldownMultiplier = Math.max(0.05, multiplier);
	}

	/** A gem book: "heart" (Book of Gem Regeneration) or "gem_cycler" (Book of Randomness); EMPTY for other ids.
	 *  Used for the giant boss's rare drop. */
	public static net.minecraft.world.item.ItemStack createItem(String id) {
		return switch (id) {
			case com.emrys.blizz_smp.gem.Heart.ID -> com.emrys.blizz_smp.gem.Heart.create();
			case com.emrys.blizz_smp.gem.GemCycler.ID -> com.emrys.blizz_smp.gem.GemCycler.create();
			default -> net.minecraft.world.item.ItemStack.EMPTY;
		};
	}

	/** The player's /ally team id, "" without a team (blizz_events: allies score together in the hunt). */
	public static String allyTeam(net.minecraft.server.level.ServerPlayer player) {
		return com.emrys.blizz_smp.gem.Allies.team(player);
	}

	public static double gemCooldownMultiplier() {
		return Gem.cooldownMultiplier;
	}
}
