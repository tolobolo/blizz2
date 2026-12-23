package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.VillageGem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Village gem passive (eating and drinking, golden apples too): a 1 in 5 chance to keep the item. */
@Mixin(Consumable.class)
public class ConsumableMixin {
	@WrapOperation(
		method = "onConsume",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V")
	)
	private void blizz_smp$maybeKeep(ItemStack stack, int amount, LivingEntity user, Operation<Void> original) {
		if (!VillageGem.keepsItem(user)) {
			original.call(stack, amount, user);
		}
	}
}
