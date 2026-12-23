package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ArcherGem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Archer gem: a short bow pull shoots at full power (the server works out the power from how long it was held). */
@Mixin(BowItem.class)
public class BowItemMixin {
	@WrapOperation(
		method = "releaseUsing",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/BowItem;getPowerForTime(I)F")
	)
	private float blizz_smp$archerPower(int timeHeld, Operation<Float> original, @Local(argsOnly = true) LivingEntity entity) {
		return original.call(ArcherGem.bowTicks(entity, timeHeld));
	}
}
