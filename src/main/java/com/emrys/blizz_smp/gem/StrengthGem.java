package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/**
 * Red gem.
 * Primary: super attack. The next hit (with any item) does double damage; the 60 s cooldown starts after that hit
 * (see SuperAttack and mixin/PlayerMixin).
 * Secondary (off hand): Strength II.
 */
public class StrengthGem extends Gem {
	public StrengthGem() {
		super("strength_gem", "Strength Gem", ChatFormatting.RED, 0xE02020, 0, 20); // super attack +27 damage (axe) = 13.5 hearts
	}

	@Override
	protected String primaryDescription() {
		return "Super attack: your next hit does double damage";
	}

	@Override
	protected String secondaryDescription() {
		return "Strength II";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		if (SuperAttack.isCharged(player)) {
			player.sendSystemMessage(Component.literal("Super attack is already ready.").withStyle(ChatFormatting.GRAY), true);
		} else {
			SuperAttack.charge(player);
			player.sendSystemMessage(Component.literal("Super attack ready! Your next hit does double damage.")
				.withStyle(ChatFormatting.RED), true);
		}
		return false;
	}

	/** Red sparks at the hand while the super attack is charged. */
	@Override
	protected void tickActive(ServerPlayer player, long now) {
		if (now % 2 != 0 || !SuperAttack.isCharged(player)) {
			return;
		}
		double yaw = Math.toRadians(player.getYRot());
		Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
		Vec3 hand = player.position().add(0, 1.0, 0).add(right.scale(0.4)).add(player.getLookAngle().scale(0.3));
		colorParticles(player.level(), hand, 3, 0.08, 0.08);
	}

	@Override
	protected void secondary(ServerPlayer player) {
		keepEffect(player, MobEffects.STRENGTH, 1);
	}
}
