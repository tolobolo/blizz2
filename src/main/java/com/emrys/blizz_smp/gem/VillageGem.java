package com.emrys.blizz_smp.gem;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Green gem.
 * Primary: Regeneration III for 5 s (heals ~8 = 4 hearts).
 * Secondary (shift + right-click; was the primary until 2026-12-23): summons an iron golem for 15 s that fights for the player: it attacks whoever hit the player
 *   or whoever the player hit (last 5 s), never the player. Weaker hits than a normal golem (attack damage
 *   5 instead of 15, so 2.5-6.5 instead of 7.5-21.5) but the same knockback (vanilla's fixed 0.4 upward push).
 *   It follows the player, disappears after 15 s, and drops nothing if killed (no iron farming).
 *   Anyone else who hits the golem gets attacked too (vanilla HurtByTargetGoal).
 *   Golems carry tag GOLEM_TAG and are removed on load if left over.
 * Passive (off hand): Hero of the Village II, and a 1 in 5 chance that eating, drinking or throwing doesn't use the
 *   item up (golden apples, pearls, potions...; not placing blocks). See mixin/ConsumableMixin, ItemConsumeMixin.
 */
public class VillageGem extends Gem {
	public static final String GOLEM_TAG = "blizz_smp_golem";
	private static final int GOLEM_SECONDS = 15;
	/** Vanilla 0.25; faster so it keeps up with the player. */
	private static final double GOLEM_SPEED = 0.35;
	/** How long (ticks) a hit by/on the player still makes the golem go after that mob. */
	private static final int REMEMBER_TICKS = 100;

	private record Guard(IronGolem golem, UUID owner, long until) {
	}

	private static final Map<UUID, Guard> GUARDS = new HashMap<>();

	/** The owner of a summoned golem, or null. */
	public static @org.jspecify.annotations.Nullable UUID ownerOf(net.minecraft.world.entity.@org.jspecify.annotations.Nullable Entity entity) {
		Guard guard = entity == null ? null : GUARDS.get(entity.getUUID());
		return guard == null ? null : guard.owner();
	}

	private static final float KEEP_CHANCE = 0.2F;
	private static final int REGEN_SECONDS = 5;
	/** Players whose inventory must be re-sent (server tick): the client already took the item away itself. */
	private static final Map<UUID, Long> RESYNC_AT = new HashMap<>();

	public VillageGem() {
		// Regeneration III heals 1 every 12 ticks: ~8 in 5 s = 4 hearts x 1 s (tools/balance/cooldowns.py)
		super("village_gem", "Village Gem", ChatFormatting.GREEN, 0x40D040, REGEN_SECONDS, 3); // ~8 healing over 5 + 3 s (evened out 2026-12-27: ~1 damage/healing per second of the whole cycle vs a diamond Prot IV kit)
	}

	public static void init() {
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (entity.entityTags().contains(GOLEM_TAG)) {
				poof(entity);
				return false; // no death = no iron/poppy drops
			}
			return true;
		});
	}

	@Override
	protected String primaryDescription() {
		return "Regeneration III for 5s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, REGEN_SECONDS * 20, 2));
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.PLAYERS, 0.6F, 1.2F);
		colorParticles(player.level(), player.position().add(0, 1.0, 0), 12, 0.4, 0.6);
		GemParticles.send(player.level(), ParticleTypes.HEART, player.getX(), player.getY() + 2.1, player.getZ(), 3, 0.4, 0.1, 0.4, 0.0);
		return true;
	}

	@Override
	protected String passiveDescription() {
		return "Hero of the Village II, 1 in 5 chance to keep what you eat, drink or throw";
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Summon an iron golem that fights for you for 15s";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return GOLEM_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 35; // golem ~10 hits x 14.5 ignoring Protection (~5) = 50 over the 15 s (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	/**
	 * Called by the mixins right before an eaten, drunk or thrown item is used up: true = don't use it up.
	 * The client already took the item away (it predicts that), so the inventory is re-sent a few ticks later.
	 */
	public static boolean keepsItem(LivingEntity user) {
		if (!(user instanceof ServerPlayer player) || !Gems.VILLAGE_GEM.passiveActive(player)
			|| player.getRandom().nextFloat() >= KEEP_CHANCE) {
			return false;
		}
		RESYNC_AT.put(player.getUUID(), (long) player.level().getServer().getTickCount() + 5);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 0.5F, 1.0F);
		player.sendSystemMessage(Component.literal("Lucky! You kept the item.").withStyle(ChatFormatting.GREEN), true);
		return true;
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		ServerLevel level = player.level();
		IronGolem golem = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (golem == null) {
			return false;
		}
		Vec3 look = player.getLookAngle();
		Vec3 pos = player.position().add(look.x * 2, 0, look.z * 2);
		golem.setPos(pos.x, player.getY(), pos.z);
		// NOT setPlayerCreated(true): IronGolem.canAttack refuses every player for player-built golems, so it never
		// attacked players (only mobs). It never goes for its owner: tickGolems drops that target at once.
		// vanilla attack damage 15 (hits 7.5-21.5): the user wanted a real golem (it is easy to kill and only lasts 15 s)
		golem.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(GOLEM_SPEED);
		level.addFreshEntity(golem);
		golem.addTag(GOLEM_TAG); // after adding, so the leftover check on load doesn't remove it right away
		GUARDS.put(golem.getUUID(), new Guard(golem, player.getUUID(), level.getServer().getTickCount() + GOLEM_SECONDS * 20L));
		level.playSound(null, golem.getX(), golem.getY(), golem.getZ(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 1.0F, 1.0F);
		GemParticles.send(level, ParticleTypes.HAPPY_VILLAGER, golem.getX(), golem.getY() + 1.4, golem.getZ(), 30, 0.6, 1.0, 0.6, 0.1);
		return true;
	}

	/** Every server tick: aim the golems, keep them near their player, and remove them when time is up. */
	public static void tickGolems(MinecraftServer server) {
		long now = server.getTickCount();
		RESYNC_AT.entrySet().removeIf(entry -> {
			if (now < entry.getValue()) {
				return false;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null) {
				player.containerMenu.sendAllDataToRemote();
			}
			return true;
		});
		Iterator<Guard> it = GUARDS.values().iterator();
		while (it.hasNext()) {
			Guard guard = it.next();
			IronGolem golem = guard.golem();
			ServerPlayer owner = server.getPlayerList().getPlayer(guard.owner());
			if (golem.isRemoved() || owner == null || now >= guard.until() || owner.level() != golem.level()) {
				poof(golem);
				it.remove();
				continue;
			}
			if (now % 10 == 0 && golem.level() instanceof ServerLevel level) {
				GemParticles.send(level, ParticleTypes.HAPPY_VILLAGER, golem.getX(), golem.getY() + 1.4, golem.getZ(), 3, 0.6, 1.0, 0.6, 0.0);
				Gems.VILLAGE_GEM.colorParticles(level, golem.position().add(0, 1.4, 0), 3, 0.6, 1.0);
			}
			LivingEntity target = pickTarget(owner, golem);
			if (target != null && Allies.areAllies(owner, target)) {
				target = null; // never the owner's allies
			}
			if (target != null) {
				golem.setTarget(target);
			} else {
				if (golem.getTarget() == owner || Allies.areAllies(owner, golem.getTarget())) {
					golem.setTarget(null);
				}
				if (golem.getTarget() == null && golem.distanceToSqr(owner) > 36) {
					golem.getNavigation().moveTo(owner, 1.0);
				}
			}
		}
	}

	/** Who hit the owner lately, else who the owner hit lately. Never the owner or the golem itself. */
	private static @Nullable LivingEntity pickTarget(ServerPlayer owner, IronGolem golem) {
		LivingEntity attacker = owner.getLastHurtByMob();
		if (attacker != null && attacker != golem && attacker.isAlive()
			&& owner.tickCount - owner.getLastHurtByMobTimestamp() < REMEMBER_TICKS) {
			return attacker;
		}
		LivingEntity victim = owner.getLastHurtMob();
		if (victim != null && victim != golem && victim.isAlive()
			&& owner.tickCount - owner.getLastHurtMobTimestamp() < REMEMBER_TICKS) {
			return victim;
		}
		return null;
	}

	private static void poof(LivingEntity golem) {
		if (golem.level() instanceof ServerLevel level && !golem.isRemoved()) {
			GemParticles.send(level, ParticleTypes.END_ROD, golem.getX(), golem.getY() + 1.4, golem.getZ(), 20, 0.5, 1.0, 0.5, 0.05);
		}
		golem.discard();
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepEffect(player, MobEffects.HERO_OF_THE_VILLAGE, 1);
	}
}
