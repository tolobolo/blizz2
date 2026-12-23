package com.emrys.blizz_smp.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Archer gem: loads a crossbow from the shooter's arrows like a finished charge does (multishot included). */
@Mixin(CrossbowItem.class)
public interface CrossbowItemInvoker {
	@Invoker("tryLoadProjectiles")
	static boolean blizz_smp$tryLoadProjectiles(LivingEntity shooter, ItemStack crossbow) {
		throw new AssertionError();
	}
}
