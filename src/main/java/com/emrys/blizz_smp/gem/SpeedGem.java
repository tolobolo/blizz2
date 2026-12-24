package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.core.particles.ParticleTypes;

/** Yellow gem. Primary: Haste V for 15 s. Passive (off hand): +7 % speed, stacks with Speed potions. */
public class SpeedGem extends Gem {
	public SpeedGem() {
		super("speed_gem", "Speed Gem", ChatFormatting.YELLOW, 0xF5D020, 15, 68); // Haste V axe: +135 damage in 15 s = 67.5 hearts
	}

	@Override
	protected String primaryDescription() {
		return "Haste V for 15s";
	}

	@Override
	protected String passiveDescription() {
		return "+7% speed (stacks with Speed potions)";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		giveEffect(player, MobEffects.HASTE, 15, 4);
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

	/**
	 * +7 % speed as an attribute modifier (same operation as the Speed effect), not the effect: effects don't stack,
	 * so with a Speed II potion the gem did nothing. Was Speed I (+20 %); cut to a third like strength (+6 -> +2).
	 */
	private static final Identifier SPEED_ID = BlizzSmp.id("speed_gem_speed");
	private static final AttributeModifier SPEED = new AttributeModifier(SPEED_ID, 0.07, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

	@Override
	protected void passive(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null && !speed.hasModifier(SPEED_ID)) {
			speed.addTransientModifier(SPEED);
		}
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			speed.removeModifier(SPEED_ID);
		}
	}
}
