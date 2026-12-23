package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ArcherGem;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Archer gem passive: crossbows charge like with one more level of Quick Charge (0.25 s faster). */
@Mixin(CrossbowItem.class)
public class CrossbowItemMixin {
	@ModifyReturnValue(method = "getChargeDuration", at = @At("RETURN"))
	private static int blizz_smp$archerCharge(int ticks, ItemStack crossbow, LivingEntity user) {
		return ArcherGem.crossbowChargeTicks(user, ticks);
	}
}
