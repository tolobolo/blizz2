package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.GemKeeper;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On death the gem is taken out before the inventory drops, and put back after respawn (GemKeeper). */
@Mixin(Inventory.class)
public class InventoryMixin {
	@Inject(method = "dropAll", at = @At("HEAD"))
	private void blizz_smp$keepGem(CallbackInfo ci) {
		GemKeeper.keepOnDeath((Inventory) (Object) this);
	}
}
