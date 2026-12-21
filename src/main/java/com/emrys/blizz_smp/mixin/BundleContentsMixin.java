package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.Gems;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gems can't go into bundles. */
@Mixin(BundleContents.class)
public class BundleContentsMixin {
	@Inject(method = "canItemBeInBundle", at = @At("HEAD"), cancellable = true)
	private static void blizz_smp$noGems(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
		if (Gems.isGem(stack)) {
			cir.setReturnValue(false);
		}
	}
}
