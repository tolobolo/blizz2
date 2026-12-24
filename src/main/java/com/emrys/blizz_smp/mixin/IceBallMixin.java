package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.IceGem;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.projectile.throwableitemprojectile.IceBall;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Ice gem passive: the owner's ice balls hit like a fully charged bow arrow. */
@Mixin(IceBall.class)
public class IceBallMixin {
	@ModifyReturnValue(method = "getDamage", at = @At("RETURN"))
	private int blizz_smp$iceGemDamage(int damage) {
		return IceGem.iceBallDamage((IceBall) (Object) this, damage);
	}
}
