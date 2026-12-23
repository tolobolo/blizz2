package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Red gem.
 * Primary: Weakness II for 15 s on the player or mob you aim at (20 blocks, not through walls, like the gravity gem).
 *   A miss does nothing and starts no cooldown.
 * Secondary (shift + right-click): super attack. The next hit (with any item) does double damage; the cooldown
 *   starts after that hit (see SuperAttack and mixin/PlayerMixin).
 * Passive (off hand): Strength II.
 */
public class StrengthGem extends Gem {
	private static final int WEAKNESS_SECONDS = 15;

	public StrengthGem() {
		// Weakness II: -12 per crit axe hit x 15 hits = 180 damage prevented = 90 hearts (tools/balance/cooldowns.py)
		super("strength_gem", "Strength Gem", ChatFormatting.RED, 0xE02020, WEAKNESS_SECONDS, 90);
	}

	@Override
	protected String primaryDescription() {
		return "Weakness II on the player or mob you aim at, for 15s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			return false; // a miss costs nothing
		}
		target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, WEAKNESS_SECONDS * 20, 1), player);
		ServerLevel level = player.level();
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 20, 0.4, 0.6);
		GemParticles.send(level, ParticleTypes.WITCH, at.x, at.y, at.z, 10, 0.4, 0.6, 0.4, 0.0);
		level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.4F, 1.6F);
		player.sendSystemMessage(Component.literal("Weakened ").withStyle(ChatFormatting.RED)
			.append(target.getDisplayName()).append(" for 15s"), true);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Super attack: your next hit does double damage";
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 14; // super attack +27 damage (axe) = 13.5 hearts
	}

	/** Charges the super attack; its cooldown starts on the hit (SuperAttack.useCharge), so this returns false. */
	@Override
	protected boolean secondary(ServerPlayer player) {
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
	protected String passiveDescription() {
		return "Strength II";
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepEffect(player, MobEffects.STRENGTH, 1);
	}
}
