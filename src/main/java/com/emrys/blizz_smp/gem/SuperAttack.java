package com.emrys.blizz_smp.gem;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * Strength gem secondary: one charged hit that does double damage.
 * Charged players are kept in memory only (a restart clears the charge, and no cooldown was started yet).
 */
public final class SuperAttack {
	public static final float MULTIPLIER = 2.0F;

	private static final Set<UUID> CHARGED = new HashSet<>();

	private SuperAttack() {
	}

	public static void charge(ServerPlayer player) {
		CHARGED.add(player.getUUID());
	}

	public static boolean isCharged(ServerPlayer player) {
		return CHARGED.contains(player.getUUID());
	}

	/**
	 * Called by PlayerMixin when the player hits a living entity.
	 * Uses up the charge, starts the strength gem secondary cooldown and returns the multiplier (1 if not charged).
	 * The charge is lost if the player no longer has a strength gem with 3+ lives (secondaries need that).
	 */
	public static float useCharge(ServerPlayer player) {
		if (!CHARGED.remove(player.getUUID())) {
			return 1.0F;
		}
		if (Gems.gemOf(player) != Gems.STRENGTH_GEM || GemData.get(player).isDead() || GemData.get(player).isCracked()) {
			return 1.0F;
		}
		Gems.STRENGTH_GEM.startSecondaryCooldown(player);
		return MULTIPLIER;
	}
}
