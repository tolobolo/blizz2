package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.FireGem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fire gem passive: remembers where water buckets were emptied (only that water evaporates near a fire gem). */
@Mixin(BucketItem.class)
public class BucketItemMixin {
	@Shadow
	@Final
	protected Fluid content;

	@Inject(method = "emptyContents", at = @At("RETURN"))
	private void blizz_smp$rememberPlacedWater(LivingEntity user, Level level, BlockPos pos, BlockHitResult hit,
		CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && content == Fluids.WATER && level instanceof ServerLevel serverLevel) {
			FireGem.waterPlaced(serverLevel, pos);
		}
	}
}
