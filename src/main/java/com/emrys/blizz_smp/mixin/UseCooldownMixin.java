package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.Gems;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.UseCooldown;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Void gem secondary: ender pearl cooldown is half as long. The server sends the cooldown to the client,
 * so unmodded clients get it too.
 */
@Mixin(UseCooldown.class)
public class UseCooldownMixin {
	@WrapOperation(
		method = "apply",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemCooldowns;addCooldown(Lnet/minecraft/world/item/ItemStack;I)V")
	)
	private void blizz_smp$fastPearls(ItemCooldowns cooldowns, ItemStack stack, int ticks, Operation<Void> original, ItemStack used, LivingEntity user) {
		if (user instanceof ServerPlayer player && stack.is(Items.ENDER_PEARL) && Gems.VOID_GEM.secondaryActive(player)) {
			ticks /= 2;
		}
		original.call(cooldowns, stack, ticks);
	}
}
