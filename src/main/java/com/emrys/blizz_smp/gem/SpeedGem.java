package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.core.particles.ParticleTypes;

/** Yellow gem. Primary: Haste V for 10 s. Secondary (off hand): Speed I. */
public class SpeedGem extends Gem {
	public SpeedGem() {
		super("speed_gem", "Speed Gem", ChatFormatting.YELLOW, 0xF5D020, 10, 68); // Haste V axe: +90 damage in 10 s = 45 hearts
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

	/** Yellow dust and sparks around the player during the Haste V. */
	@Override
	protected void tickActive(ServerPlayer player, long now) {
		MobEffectInstance haste = player.getEffect(MobEffects.HASTE);
		if (now % 3 != 0 || haste == null || haste.getAmplifier() < 4) {
			return;
		}
		colorParticles(player.level(), player.position().add(0, 1.0, 0), 3, 0.4, 0.5);
		GemParticles.send(player.level(), ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0.4, 0.5, 0.4, 0.0);
	}

	@Override
	protected void secondary(ServerPlayer player) {
		keepEffect(player, MobEffects.SPEED, 0);
	}
}
