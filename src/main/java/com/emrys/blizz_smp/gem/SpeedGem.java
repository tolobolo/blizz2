package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;

/** Yellow gem. Primary: Haste V for 10 s. Secondary (off hand): Speed I. */
public class SpeedGem extends Gem {
	public SpeedGem() {
		super("speed_gem", "Speed Gem", ChatFormatting.YELLOW, 10, 68); // Haste V axe: +90 damage in 10 s = 45 hearts
	}

	@Override
	protected String primaryDescription() {
		return "Haste V for 10s";
	}

	@Override
	protected String secondaryDescription() {
		return "Speed I";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		giveEffect(player, MobEffects.HASTE, 10, 4);
		return true;
	}

	@Override
	protected void secondary(ServerPlayer player) {
		keepEffect(player, MobEffects.SPEED, 0);
	}
}
