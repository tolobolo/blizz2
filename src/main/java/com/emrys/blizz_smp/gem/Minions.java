package com.emrys.blizz_smp.gem;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/**
 * Summoned helper mobs (undead gem's skeletons and zombies), like the village golem: they go for whoever hit their
 * owner or whom the owner hit (last 5 s), follow the owner otherwise, never hurt the owner or each other, drop
 * nothing, and vanish when time is up, the owner leaves or changes dimension. Tag TAG: removed on load if left over.
 */
public final class Minions {
	public static final String TAG = "blizz_smp_minion";
	private static final int REMEMBER_TICKS = 100;

	private record Minion(Mob mob, UUID owner, long until) {
	}
	private static final Map<UUID, Minion> MINIONS = new HashMap<>();

	private Minions() {
	}

	/** Adds a ready mob (position, equipment set) to the world as the owner's minion for the given seconds. */
	public static void spawn(Mob mob, ServerPlayer owner, int seconds) {
		ServerLevel level = owner.level();
		mob.setCanPickUpLoot(false);
		level.addFreshEntity(mob);
		mob.addTag(TAG); // after adding, so the leftover check on load doesn't remove it right away
		MINIONS.put(mob.getUUID(), new Minion(mob, owner.getUUID(), level.getServer().getTickCount() + seconds * 20L));
	}

	/** The owner of a minion (also of the arrows it shoots), or null. */
	public static @Nullable UUID ownerOf(@Nullable Entity entity) {
		Minion minion = entity == null ? null : MINIONS.get(entity.getUUID());
		return minion == null ? null : minion.owner();
	}

	public static void init() {
		// never hurt the owner, nor another minion of the same owner
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			UUID owner = ownerOf(source.getEntity());
			return owner == null || !(owner.equals(entity.getUUID()) || owner.equals(ownerOf(entity)));
		});
		// killing one drops nothing
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (entity.entityTags().contains(TAG)) {
				poof(entity);
				MINIONS.remove(entity.getUUID());
				return false;
			}
			return true;
		});
	}

	/** Every server tick: aim the minions, keep them near their owner, remove them when time is up. */
	public static void tick(MinecraftServer server) {
		long now = server.getTickCount();
		Iterator<Minion> it = MINIONS.values().iterator();
		while (it.hasNext()) {
			Minion minion = it.next();
			Mob mob = minion.mob();
			ServerPlayer owner = server.getPlayerList().getPlayer(minion.owner());
			if (mob.isRemoved() || owner == null || now >= minion.until() || owner.level() != mob.level()) {
				poof(mob);
				it.remove();
				continue;
			}
			LivingEntity target = pickTarget(owner, mob);
			if (target != null && Allies.areAllies(owner, target)) {
				target = null; // never the owner's allies
			}
			if (target != null) {
				mob.setTarget(target);
			} else {
				LivingEntity current = mob.getTarget();
				if (current == owner || (current != null && (minion.owner().equals(ownerOf(current)) || Allies.areAllies(owner, current)))) {
					mob.setTarget(null);
				}
				if (mob.getTarget() == null && mob.distanceToSqr(owner) > 36) {
					mob.getNavigation().moveTo(owner, 1.2);
				}
			}
		}
	}

	/** Who hit the owner lately, else who the owner hit lately. Never the owner or one of its minions. */
	private static @Nullable LivingEntity pickTarget(ServerPlayer owner, Mob mob) {
		LivingEntity attacker = owner.getLastHurtByMob();
		if (attacker != null && attacker.isAlive() && ownerOf(attacker) == null
			&& owner.tickCount - owner.getLastHurtByMobTimestamp() < REMEMBER_TICKS) {
			return attacker;
		}
		LivingEntity victim = owner.getLastHurtMob();
		if (victim != null && victim.isAlive() && ownerOf(victim) == null
			&& owner.tickCount - owner.getLastHurtMobTimestamp() < REMEMBER_TICKS) {
			return victim;
		}
		return null;
	}

	private static void poof(LivingEntity mob) {
		if (mob.level() instanceof ServerLevel level && !mob.isRemoved()) {
			GemParticles.send(level, ParticleTypes.SOUL, mob.getX(), mob.getY() + 1.0, mob.getZ(), 12, 0.4, 0.8, 0.4, 0.02);
		}
		mob.discard();
	}

	/** Server stopping: remove every minion. */
	public static void removeAll() {
		MINIONS.values().forEach(minion -> minion.mob().discard());
		MINIONS.clear();
	}
}
