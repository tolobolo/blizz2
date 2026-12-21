package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.CustomItems;
import com.emrys.blizz_smp.gem.Gems;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gems may only be placed in the player's own inventory, never in chests or other containers.
 * None of our items may go into a crafting grid (they are echo shards underneath, see CustomItems).
 */
@Mixin(Slot.class)
public class SlotMixin {
	@Shadow
	@Final
	public net.minecraft.world.Container container;

	@Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
	private void blizz_smp$keepGemsInInventory(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
		if (Gems.isGem(stack) && !(container instanceof Inventory)) {
			cir.setReturnValue(false);
		} else if (container instanceof CraftingContainer && CustomItems.isCustom(stack)) {
			cir.setReturnValue(false);
		}
	}
}
