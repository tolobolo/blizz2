package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ShadowGem;
import com.emrys.blizz_smp.gem.SuperAttack;
import com.emrys.blizz_smp.gem.UndeadGem;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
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
 * Undead gem: less food exhaustion.
 */
@Mixin(Player.class)
public class PlayerMixin {
	@WrapOperation(
		method = {"attack", "stabAttack"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z")
	)
	private boolean blizz_smp$superAttack(Entity target, DamageSource source, float damage, Operation<Boolean> original) {
		if ((Object) this instanceof ServerPlayer player && target instanceof LivingEntity && damage > 0) {
			damage *= SuperAttack.useCharge(player);
		}
		return original.call(target, source, damage);
	}

	/** Undead gem passive: less hunger from actions. */
	@ModifyVariable(method = "causeFoodExhaustion", at = @At("HEAD"), argsOnly = true)
	private float blizz_smp$lessHunger(float amount) {
		return (Object) this instanceof ServerPlayer player ? UndeadGem.exhaustion(player, amount) : amount;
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
