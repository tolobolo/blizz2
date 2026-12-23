package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.Gems;
import com.emrys.blizz_smp.gem.VoidGem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Void gem: the thrower's ender pearl doesn't hurt them when it lands (passive, and the secondary's pearls). */
@Mixin(ThrownEnderpearl.class)
public class ThrownEnderpearlMixin {
	@WrapOperation(
		method = "onHit",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z")
	)
	private boolean blizz_smp$noPearlDamage(ServerPlayer player, ServerLevel level, DamageSource source, float damage, Operation<Boolean> original) {
		if (Gems.VOID_GEM.passiveActive(player) || ((ThrownEnderpearl) (Object) this).entityTags().contains(VoidGem.PEARL_TAG)) {
			return false;
		}
		return original.call(player, level, source, damage);
	}
}
