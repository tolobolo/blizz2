package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.Gems;
import net.minecraft.world.inventory.ShulkerBoxSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gems can't go into shulker boxes. */
@Mixin(ShulkerBoxSlot.class)
public class ShulkerBoxSlotMixin {
	@Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
	private void blizz_smp$noGems(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
		if (Gems.isGem(stack)) {
			cir.setReturnValue(false);
		}
	}
}
