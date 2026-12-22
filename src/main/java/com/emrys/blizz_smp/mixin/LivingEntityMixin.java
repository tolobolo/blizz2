package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ShadowGem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shadow gem true invisibility: mobs notice the player as little as a naked invisible player (armor doesn't count). */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {
	@Inject(method = "getVisibilityPercent", at = @At("RETURN"), cancellable = true)
	private void blizz_smp$trueInvisibility(ServerLevel level, Entity targetingEntity, CallbackInfoReturnable<Double> cir) {
		if (ShadowGem.isHidden((LivingEntity) (Object) this)) {
			cir.setReturnValue(Math.min(cir.getReturnValue(), 0.07));
		}
	}
}
