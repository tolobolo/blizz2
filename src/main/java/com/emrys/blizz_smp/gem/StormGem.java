package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Blue gem (user, 2026-12-30).
 * Primary: lightning strike: the player/mob aimed at within 8 blocks is hit by a lightning bolt (show only: no fire,
 *   no vanilla lightning damage) and takes 40 NORMAL damage (blizz_smp:storm_lightning; user, 2026-12-30: armor and
 *   Protection count, so it one-shots a naked player but lands ~4.3 hearts on diamond + Protection IV).
 * Secondary: tornado: everyone else within 5 blocks is thrown ~10 blocks up and ~6 blocks away from you (not with
 *   full knockback resistance, e.g. the gravity gem's secondary); when they land they also take 3 hearts of true
 *   damage (blizz_smp:tornado, on top of vanilla fall damage; not when landing in water). A swirling column 1.5 s.
 * Passive (off hand): Speed II.
 */
public class StormGem extends Gem {
	public static final ResourceKey<DamageType> STORM_LIGHTNING = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("storm_lightning"));
	private static final double RANGE = 8.0;
	private static final float LIGHTNING_DAMAGE = 40.0F;
	public static final ResourceKey<DamageType> TORNADO = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("tornado"));
	private static final float SLAM_DAMAGE = 6.0F;
	private static final double TORNADO_PUSH = 0.55; // blocks per tick sideways: ~6 blocks away
	private static final double TORNADO_RADIUS = 5.0;
	private static final double TORNADO_LIFT = 1.4; // blocks per tick upwards: ~10.7 blocks high
	private static final int TORNADO_TICKS = 30;

	private record Tornado(ServerLevel level, Vec3 pos, long until) {
	}
	private static final List<Tornado> TORNADOES = new ArrayList<>();
	/** Thrown by a tornado: hurt when they land. */
	private record Thrown(LivingEntity entity, ServerPlayer owner, long since) {
	}
	private static final List<Thrown> THROWN = new ArrayList<>();

	public StormGem() {
		super("storm_gem", "Storm Gem", ChatFormatting.BLUE, 0x4A6CFF, 0, 9); // 40 raw -> ~8.6 on diamond + Prot IV = 9 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected String primaryDescription() {
		return "Lightning strike: the one you aim at (8 blocks) takes 20 hearts (armor counts)";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, RANGE);
		if (target == null) {
			return false; // a miss costs nothing
		}
		ServerLevel level = player.level();
		LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
		if (bolt != null) {
			bolt.setVisualOnly(true); // the look and the thunder, no fire, no vanilla damage
			bolt.snapTo(target.getX(), target.getY(), target.getZ());
			level.addFreshEntity(bolt);
		}
		DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(STORM_LIGHTNING), player, player);
		target.hurtServer(level, source, LIGHTNING_DAMAGE);
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 20, 0.4, 0.6);
		GemParticles.send(level, ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 25, 0.4, 0.8, 0.4, 0.2);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Tornado: throws everyone within 5 blocks up and away; 3 hearts when they land";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return 0;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 20; // picked by hand: ~20 blocks of air time per target (10) + some fall damage, several targets
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		ServerLevel level = player.level();
		Vec3 c = player.position();
		int thrown = 0;
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(TORNADO_RADIUS, 3, TORNADO_RADIUS),
			e -> e != player && e.isAlive() && !e.isSpectator() && !Allies.areAllies(player, e)
				&& e.position().distanceToSqr(c) <= TORNADO_RADIUS * TORNADO_RADIUS)) {
			if (entity instanceof ServerPlayer p && (p.isCreative() || p.getAbilities().flying)
				|| entity.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= 1.0) {
				continue;
			}
			Vec3 away = new Vec3(entity.getX() - c.x, 0, entity.getZ() - c.z);
			away = away.lengthSqr() < 1.0E-4 ? player.getLookAngle().multiply(1, 0, 1).normalize() : away.normalize();
			entity.setDeltaMovement(away.x * TORNADO_PUSH, TORNADO_LIFT, away.z * TORNADO_PUSH);
			THROWN.removeIf(t -> t.entity() == entity);
			THROWN.add(new Thrown(entity, player, level.getServer().getTickCount()));
			entity.resetFallDistance();
			entity.syncVelocity = true;
			if (entity instanceof ServerPlayer p) {
				p.sendSystemMessage(Component.literal("Caught in a tornado!").withStyle(ChatFormatting.BLUE), true);
			}
			thrown++;
		}
		TORNADOES.add(new Tornado(level, c, level.getServer().getTickCount() + TORNADO_TICKS));
		level.playSound(null, c.x, c.y, c.z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.5F, 0.6F);
		level.playSound(null, c.x, c.y, c.z, SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 0.8F, 1.6F);
		player.sendSystemMessage(Component.literal("Tornado! (" + thrown + " thrown)").withStyle(ChatFormatting.BLUE), true);
		return true;
	}

	/** Every server tick: the tornado's swirling column (show only; an exception to "primaries only", user's ability). */
	public static void tickStorm(MinecraftServer server) {
		long now = server.getTickCount();
		THROWN.removeIf(t -> {
			LivingEntity e = t.entity();
			if (!e.isAlive() || e.isRemoved() || now - t.since() > 200) {
				return true;
			}
			if (now - t.since() < 5 || !e.onGround() && !e.isInWater()) {
				return false; // still going up / in the air
			}
			if (!e.isInWater() && e.level() instanceof ServerLevel level) {
				DamageSource slam = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(TORNADO), t.owner(), t.owner());
				e.hurtServer(level, slam, SLAM_DAMAGE);
				level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.MACE_SMASH_GROUND, SoundSource.PLAYERS, 1.0F, 0.8F);
				Gems.STORM_GEM.colorParticles(level, e.position().add(0, 0.2, 0), 15, 0.6, 0.1);
			}
			return true;
		});
		TORNADOES.removeIf(t -> {
			if (now >= t.until()) {
				return true;
			}
			long age = t.until() - now;
			for (int i = 0; i < 6; i++) {
				double h = (i + (age % 6) / 6.0) * 1.2;
				double r = 0.6 + h * 0.35;
				double a = (now * 0.6) + i * 1.9;
				Vec3 p = t.pos().add(Math.cos(a) * r, h, Math.sin(a) * r);
				Gems.STORM_GEM.colorParticles(t.level(), p, 2, 0.1, 0.1);
				GemParticles.send(t.level(), ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0.0);
			}
			return false;
		});
	}

	/** Server stop. */
	public static void removeAll() {
		TORNADOES.clear();
		THROWN.clear();
	}

	@Override
	protected String passiveDescription() {
		return "Speed II";
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepEffect(player, MobEffects.SPEED, 1);
	}
}
