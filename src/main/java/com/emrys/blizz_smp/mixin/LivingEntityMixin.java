package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.GemStrike;
import com.emrys.blizz_smp.gem.ShadowGem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Shadow gem true invisibility: mobs notice the player as little as a naked invisible player (armor doesn't count).
 * GemStrike: gem ability hits ignore Protection (armor still counts).
 */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {
	@Inject(method = "getVisibilityPercent", at = @At("RETURN"), cancellable = true)
	private void blizz_smp$trueInvisibility(ServerLevel level, Entity targetingEntity, CallbackInfoReturnable<Double> cir) {
		if (ShadowGem.isHidden((LivingEntity) (Object) this)) {
			cir.setReturnValue(Math.min(cir.getReturnValue(), 0.07));
		}
	}

	@WrapOperation(method = "getDamageAfterMagicAbsorb", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getDamageProtection(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;)F"))
	private float blizz_smp$gemStrikeIgnoresProtection(ServerLevel level, LivingEntity entity, DamageSource source, Operation<Float> original) {
		return GemStrike.ignoresProtection(source) ? 0.0F : original.call(level, entity, source);
	}
}
