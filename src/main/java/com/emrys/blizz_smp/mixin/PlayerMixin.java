package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ShadowGem;
import com.emrys.blizz_smp.gem.GemStrike;
import com.emrys.blizz_smp.gem.GravityGem;
import com.emrys.blizz_smp.gem.SuperAttack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.MaceItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Strength gem super attack: the main hit of a melee attack (not the sweep) does double damage.
 * Shadow gem: a critical hit or a mace smash attack ends true invisibility.
 * Gravity gem passive: a falling hit with any item gets the mace's fall bonus, once every 30 s.
 */
@Mixin(Player.class)
public class PlayerMixin {
	@WrapOperation(
		method = {"attack", "stabAttack"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z")
	)
	private boolean blizz_smp$superAttack(Entity target, DamageSource source, float damage, Operation<Boolean> original) {
		if ((Object) this instanceof ServerPlayer player && target instanceof LivingEntity && damage > 0
			&& !com.emrys.blizz_smp.gem.Allies.areAllies(player, target)) { // gems don't work on allies: a plain hit
			damage += GravityGem.maceBonus(player); // gravity passive: a falling hit is a mace smash, every 30 s
			if (com.emrys.blizz_smp.gem.Gems.EXPLOSION_GEM.passiveActive(player)) {
				damage *= com.emrys.blizz_smp.gem.ExplosionGem.ADRENALINE_DAMAGE; // explosion passive: adrenaline junkie
			}
			float factor = SuperAttack.useCharge(player);
			if (factor > 1) {
				float doubled = damage * factor;
				return GemStrike.run(() -> original.call(target, source, doubled)); // the super hit ignores Protection
			}
		}
		return original.call(target, source, damage);
	}

	@Inject(method = "attackVisualEffects", at = @At("HEAD"))
	private void blizz_smp$critReveals(Entity entity, boolean criticalAttack, boolean sweepAttack, boolean fullStrengthAttack,
		boolean stabAttack, float magicBoost, CallbackInfo ci) {
		// a mace smash ends it too: it is no crit while sprinting (canCriticalAttack), the fall distance is still
		// there (MaceItem.postHurtEnemy resets it after this)
		if ((Object) this instanceof ServerPlayer player && (criticalAttack
			|| player.getMainHandItem().getItem() instanceof MaceItem && MaceItem.canSmashAttack(player))) {
			ShadowGem.onCrit(player);
		}
	}
}
