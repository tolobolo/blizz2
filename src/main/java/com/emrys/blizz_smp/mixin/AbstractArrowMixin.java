package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ShadowGem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shadow gem arrows: fixed damage that ignores armor and hit-immunity, then the arrow is gone. */
@Mixin(AbstractArrow.class)
public class AbstractArrowMixin {
	@Inject(method = "onHitEntity", at = @At("HEAD"), cancellable = true)
	private void blizz_smp$gemArrowHit(EntityHitResult hit, CallbackInfo ci) {
		AbstractArrow self = (AbstractArrow) (Object) this;
		if (!self.entityTags().contains(ShadowGem.ARROW_TAG) || !(self.level() instanceof ServerLevel level)) {
			return;
		}
		Entity target = hit.getEntity();
		Entity owner = self.getOwner();
		target.hurtServer(level, ShadowGem.arrowDamage(self, owner != null ? owner : self), ShadowGem.ARROW_DAMAGE);
		self.discard();
		ci.cancel();
	}
}
