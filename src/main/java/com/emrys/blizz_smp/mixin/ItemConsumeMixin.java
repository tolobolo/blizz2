package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.VillageGem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.EggItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ExperienceBottleItem;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.IceBallItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SnowballItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.item.WindChargeItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Village gem passive (thrown items): a 1 in 5 chance that throwing doesn't use the item up.
 * Eating/drinking is in ConsumableMixin. Placing blocks is left out on purpose (user's wish).
 */
@Mixin({EnderpearlItem.class, SnowballItem.class, EggItem.class, ThrowablePotionItem.class, WindChargeItem.class,
	ExperienceBottleItem.class, FireworkRocketItem.class, IceBallItem.class})
public class ItemConsumeMixin {
	@WrapOperation(
		method = "use",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V")
	)
	private void blizz_smp$maybeKeep(ItemStack stack, int amount, LivingEntity user, Operation<Void> original) {
		if (!VillageGem.keepsItem(user)) {
			original.call(stack, amount, user);
		}
	}
}
