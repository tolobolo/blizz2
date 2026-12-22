package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ShadowGem;
import com.emrys.blizz_smp.gem.SuperAttack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Strength gem super attack: the main hit of a melee attack (not the sweep) does double damage.
 * Shadow gem: a critical hit ends true invisibility.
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

	@Inject(method = "attackVisualEffects", at = @At("HEAD"))
	private void blizz_smp$critReveals(Entity entity, boolean criticalAttack, boolean sweepAttack, boolean fullStrengthAttack,
		boolean stabAttack, float magicBoost, CallbackInfo ci) {
		if (criticalAttack && (Object) this instanceof ServerPlayer player) {
			ShadowGem.onCrit(player);
		}
	}
}
