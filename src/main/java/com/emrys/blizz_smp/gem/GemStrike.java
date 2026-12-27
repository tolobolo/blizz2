package com.emrys.blizz_smp.gem;

import java.util.function.Supplier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

/**
 * Gem ability hits that ignore Protection (armor still counts; user, 2026-12-27: against a Protection IV kit normal
 * ability hits did almost nothing). mixin/LivingEntityMixin sets the Protection reduction to 0 for:
 * - hits made inside run(...): speed shadow step, buff dash, the strength super hit;
 * - hits by our summons and their arrows (undead minions, village golem) and by archer rain arrows.
 */
public final class GemStrike {
	private static int depth;

	private GemStrike() {
	}

	public static <T> T run(Supplier<T> hit) {
		depth++;
		try {
			return hit.get();
		} finally {
			depth--;
		}
	}

	public static boolean ignoresProtection(DamageSource source) {
		return depth > 0 || ours(source.getDirectEntity()) || ours(source.getEntity());
	}

	private static boolean ours(Entity entity) {
		return entity != null && (entity.entityTags().contains(Minions.TAG) || entity.entityTags().contains(VillageGem.GOLEM_TAG)
			|| entity.entityTags().contains(ArcherGem.RAIN_TAG));
	}
}
