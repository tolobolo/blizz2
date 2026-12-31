package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Red gem.
 * Primary: push the player or mob you aim at (3 blocks, not through walls, like the gravity gem) far away from
 *   you, like a Knockback III hit (power 1.5: ~11.5 blocks; knockback resistance counts). A miss does nothing.
 * Secondary (shift + right-click): super attack. The next hit (with any item) does double damage; the cooldown
 *   starts after that hit (see SuperAttack and mixin/PlayerMixin).
 * Passive (off hand): +2 attack damage (attribute, stacks with Strength potions).
 */
public class StrengthGem extends Gem {
	/** LivingEntity.knockback power; the old Knockback enchant gave 0.5 per level, so III = 1.5. */
	private static final double PUSH_POWER = 1.5;

	public StrengthGem() {
		// push: target flies ~11.5 blocks x 0.5 s = 6 s (tools/balance/cooldowns.py)
		super("strength_gem", "Strength Gem", ChatFormatting.RED, 0xE02020, 0, 8); // push ~6; minimum cycle 8 (2026-12-31 band: every whole cycle 8-50 s)
	}

	@Override
	protected String primaryDescription() {
		return "Push the player or mob you aim at far away (like Knockback III)";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			return false; // a miss costs nothing
		}
		ServerLevel level = player.level();
		Vec3 away = target.position().subtract(player.position());
		// knockback(power, x, z) pushes AGAINST (x, z), so give it the direction toward the player
		target.knockback(PUSH_POWER, -away.x, -away.z, level.damageSources().playerAttack(player), 0.0F);
		target.syncVelocity = true; // a player target gets its new speed sent to its client
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 20, 0.4, 0.6);
		GemParticles.send(level, ParticleTypes.WITCH, at.x, at.y, at.z, 10, 0.4, 0.6, 0.4, 0.0);
		level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.0F, 0.8F);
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
		return 8; // (2026-12-31 band: every whole cycle 8-50 s); was 7: doubled hit ignoring Protection ~8 instead of a normal ~1 = +7 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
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
		return "+2 attack damage (stacks with Strength potions)";
	}

	/**
	 * Extra attack damage as an attribute modifier, not the Strength effect: effects don't stack, so with a Strength II
	 * potion the gem did nothing. Was Strength II (+6), then +2 (about a shield in the simple model) (tools/balance/shield_duel.py:
	 * ties or near-ties with and without potions; a stone-axe crit on an unarmored player can't one-hit).
	 */
	private static final Identifier DAMAGE_ID = BlizzSmp.id("strength_gem_damage");
	private static final AttributeModifier DAMAGE = new AttributeModifier(DAMAGE_ID, 2.0, AttributeModifier.Operation.ADD_VALUE); // +2 = the speed passive (axe 10 vs sword 8), the measure (exchange_duel.py); +4 for a moment

	@Override
	protected void passive(ServerPlayer player) {
		keepStat(player, Attributes.ATTACK_DAMAGE, DAMAGE, MobEffects.STRENGTH); // Strength icon (show only)
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		endStat(player, Attributes.ATTACK_DAMAGE, DAMAGE_ID, MobEffects.STRENGTH);
	}
}
