package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.FireGem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fire gem fireballs: big explosion like a fully charged TNT minecart (breaks blocks, no fire). */
@Mixin(LargeFireball.class)
public class LargeFireballMixin {

	@Inject(method = "explode", at = @At("HEAD"), cancellable = true)
	private void blizz_smp$fireGemExplosion(ServerLevel level, CallbackInfo ci) {
		LargeFireball self = (LargeFireball) (Object) this;
		if (!self.entityTags().contains(FireGem.FIREBALL_TAG)) {
			return;
		}
		level.explode(self, self.damageSources().fireball(self, self.getOwner()), FireGem.FIREBALL_DAMAGE,
			self.getX(), self.getY(), self.getZ(), FireGem.EXPLOSION_POWER, false, Level.ExplosionInteraction.TNT);
		ci.cancel();
	}
}
