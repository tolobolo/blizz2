package com.emrys.blizz_smp.gem;

import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import com.emrys.blizz_smp.BlizzSmp;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Purple gem (was called the shadow gem before the black shadow gem was made).
 * Primary: the player or mob you aim at (3 blocks, not through walls) gets Levitation I + Slowness X for 3 s:
 *   it floats up ~2.8 blocks (under the 3 blocks that hurt when it lands) and can't walk away, only fight back.
 *   A miss does nothing.
 * Secondary (shift + right-click; was the primary until 2026-12-23): 5 daggers appear and circle around the player
 *   (display entities, show only). Every left-click then throws one where the player looks (leftClickFirst, so it
 *   works while the primary is on cooldown); the secondary cooldown starts after the 5th.
 *   The daggers stay until thrown (lost if the gem changes, dies, or the player logs out / server restarts).
 *   Each does 2.5 damage (1.25 hearts; was 5) that ignores armor, Protection, shields and the hit-immunity time, so all 5 count
 *   (was 6 through armor only: Protection IV cut it to ~1 heart, the user found it too little) (damage type
 *   blizz_smp:gem_arrow, kept under its old name). Daggers point tip first: the circling ones where the player
 *   looks, thrown ones where they fly (VoidDagger: crossed item displays). A thrown dagger is no entity, only a
 *   picture the server moves (2 blocks/tick, 64 blocks) and checks for hits.
 *   (Until 2026-12-23 the secondary was a free ender pearl.)
 * Passive (off hand): void touch: every melee hit weakens the target, -2 attack damage for 2 s (user, 2026-12-28; was
 *   ender pearl master, weak with pearls limited on the server). Mirror of the strength/speed passive: their hits
 *   back are 2 weaker, and most come within 2 s of yours.
 */
public class VoidGem extends Gem {
	public static final float DAGGER_DAMAGE = 2.5F; // all 5 = 12.5 true (2026-12-31: max 6.5 hearts per use, bursts too; was 5)
	public static final ResourceKey<DamageType> GEM_ARROW = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("gem_arrow"));
	private static final int DAGGERS = 5;
	/** Levitation I lifts ~0.93 blocks/s: 3 s = 2.8 blocks, so landing doesn't hurt. */
	private static final int HOLD_SECONDS = 3;

	public VoidGem() {
		// hold: target can't run (sprint-jumping 7.1 blocks/s x 3 s = 21.4) + lifted 2.8 = ~24 blocks x 0.5 s
		super("void_gem", "Void Gem", ChatFormatting.DARK_PURPLE, 0x9B30FF, HOLD_SECONDS, 9); // ~24 blocks lost = 12 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected String primaryDescription() {
		return "The one you aim at floats and can't walk away for 3s (Levitation + Slowness X)";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			return false; // a miss costs nothing
		}
		target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, HOLD_SECONDS * 20, 0), player);
		target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, HOLD_SECONDS * 20, 9), player);
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(player.level(), at, 20, 0.4, 0.6);
		GemParticles.send(player.level(), ParticleTypes.WITCH, at.x, at.y, at.z, 10, 0.4, 0.6, 0.4, 0.0);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.SHULKER_SHOOT, SoundSource.PLAYERS, 1.0F, 0.8F);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "5 circling daggers, then each left-click throws one (ignores armor and shields)";
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 18; // typically 4 of 5 daggers hit = 20 true damage (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	/** Summons the 5 daggers; the cooldown starts after the 5th is thrown (startSecondaryCooldown). */
	@Override
	protected boolean secondary(ServerPlayer player) {
		List<VoidDagger> loaded = LOADED.get(player.getUUID());
		if (loaded != null && !loaded.isEmpty()) {
			player.sendSystemMessage(Component.literal(loaded.size() + " daggers ready - left-click to throw one").withStyle(ChatFormatting.DARK_PURPLE), true);
			return false;
		}
		loaded = new ArrayList<>();
		for (int i = 0; i < DAGGERS; i++) {
			loaded.add(new VoidDagger(player.level(), ringPosition(player, i, DAGGERS), player.getYRot(), player.getXRot()));
		}
		LOADED.put(player.getUUID(), loaded);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.TRIDENT_RETURN, SoundSource.PLAYERS, 1.0F, 1.2F);
		player.sendSystemMessage(Component.literal("5 daggers ready - left-click to throw one").withStyle(ChatFormatting.DARK_PURPLE), true);
		return false;
	}

	/** Left-click with daggers circling: throw one instead of using the primary. */
	@Override
	protected boolean leftClickFirst(ServerPlayer player) {
		List<VoidDagger> loaded = LOADED.get(player.getUUID());
		if (loaded == null || loaded.isEmpty()) {
			return false;
		}
		VoidDagger next = loaded.removeLast();
		next.discard();
		shoot(player);
		if (loaded.isEmpty()) {
			LOADED.remove(player.getUUID());
			startSecondaryCooldown(player); // last dagger: cooldown starts now
		} else {
			player.sendSystemMessage(Component.literal(loaded.size() + " daggers left").withStyle(ChatFormatting.DARK_PURPLE), true);
		}
		return true;
	}

	@Override
	protected String passiveDescription() {
		return "Your hits weaken: -2 attack damage for 2s";
	}

	/** Player -> daggers circling them, not thrown yet. In memory only. */
	private static final Map<UUID, List<VoidDagger>> LOADED = new HashMap<>();

	/** A thrown dagger: moved by the server every tick (it is only a picture, not a projectile entity). */
	private static final class Flying {
		final VoidDagger look;
		final UUID owner;
		Vec3 pos;
		Vec3 velocity;
		int age;

		Flying(VoidDagger look, UUID owner, Vec3 pos, Vec3 velocity) {
			this.look = look;
			this.owner = owner;
			this.pos = pos;
			this.velocity = velocity;
		}
	}

	private static final List<Flying> FLYING = new ArrayList<>();
	/** Blocks per tick (an arrow from a full bow: 3). */
	private static final double SPEED = 2.0;
	/** Blocks per tick per tick, a little drop (an arrow's is 0.05). */
	private static final double GRAVITY = 0.01;
	/** 64 blocks at 2 blocks per tick. */
	private static final int MAX_AGE = 32;


	/**
	 * Throws a dagger straight along the crosshair, tip first, starting just in front of the eyes (like a bow shot).
	 * (Starting from its circle spot, 1.3 blocks to the side, made it miss.)
	 */
	private static void shoot(ServerPlayer player) {
		Vec3 look = player.getLookAngle();
		Vec3 from = player.getEyePosition().add(look.scale(0.5)).subtract(0, 0.1, 0);
		VoidDagger dagger = new VoidDagger(player.level(), from, player.getYRot(), player.getXRot());
		FLYING.add(new Flying(dagger, player.getUUID(), from, look.scale(SPEED)));
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.TRIDENT_THROW.value(), SoundSource.PLAYERS, 1.0F, 1.2F);
	}

	/** Spot i of n on a slowly turning circle around the player, at shoulder height. */
	private static Vec3 ringPosition(ServerPlayer player, int i, int n) {
		double angle = 2 * Math.PI * i / n + player.tickCount * 0.08;
		return player.position().add(Math.cos(angle) * 1.3, 1.4, Math.sin(angle) * 1.3);
	}

	/** Every server tick: circling daggers follow their player and point where they look; thrown ones fly. */
	public static void tickDaggers(MinecraftServer server) {
		Iterator<Map.Entry<UUID, List<VoidDagger>>> it = LOADED.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, List<VoidDagger>> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			List<VoidDagger> daggers = entry.getValue();
			boolean keep = player != null && Gems.gemOf(player) == Gems.VOID_GEM && !GemData.get(player).isDead();
			if (!keep) {
				daggers.forEach(VoidDagger::discard);
				it.remove();
				continue;
			}
			for (int i = 0; i < daggers.size(); i++) {
				VoidDagger dagger = daggers.get(i);
				Vec3 pos = ringPosition(player, i, daggers.size());
				if (dagger.isBroken(player.level())) {
					dagger.discard();
					dagger = new VoidDagger(player.level(), pos, player.getYRot(), player.getXRot());
					daggers.set(i, dagger);
				}
				dagger.moveTo(pos, player.getYRot(), player.getXRot());
				if (player.tickCount % 4 == 0) {
					Gems.VOID_GEM.colorParticles(player.level(), pos, 1, 0.05, 0.05);
					GemParticles.send(player.level(), ParticleTypes.WITCH, pos.x, pos.y, pos.z, 1, 0.1, 0.1, 0.1, 0.0);
				}
			}
		}
		FLYING.removeIf(flying -> !fly(server, flying));
	}

	/** One tick of a thrown dagger. Returns false when it is done (hit something, too old, or its level is gone). */
	private static boolean fly(MinecraftServer server, Flying flying) {
		ServerPlayer owner = server.getPlayerList().getPlayer(flying.owner);
		if (owner == null || flying.age++ >= MAX_AGE || flying.look.isBroken(owner.level())) {
			flying.look.discard();
			return false;
		}
		ServerLevel level = owner.level();
		Vec3 from = flying.pos;
		Vec3 to = from.add(flying.velocity);
		HitResult block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
		if (block.getType() != HitResult.Type.MISS) {
			to = block.getLocation();
		}
		LivingEntity hit = null;
		double best = Double.MAX_VALUE;
		for (Entity entity : level.getEntities(owner, new AABB(from, to).inflate(1.0),
			e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e.isPickable() && !Allies.areAllies(owner, e))) {
			var point = entity.getBoundingBox().inflate(0.3).clip(from, to);
			if (point.isPresent() && from.distanceToSqr(point.get()) < best) {
				best = from.distanceToSqr(point.get());
				hit = (LivingEntity) entity;
			}
		}
		if (hit != null) {
			hit.hurtServer(level, daggerDamage(owner), DAGGER_DAMAGE);
			level.playSound(null, hit.getX(), hit.getY(), hit.getZ(), SoundEvents.TRIDENT_HIT, SoundSource.PLAYERS, 1.0F, 1.2F);
			Vec3 at = hit.position().add(0, hit.getBbHeight() / 2, 0);
			Gems.VOID_GEM.colorParticles(level, at, 8, 0.3, 0.3);
			GemParticles.send(level, ParticleTypes.WITCH, at.x, at.y, at.z, 6, 0.3, 0.3, 0.3, 0.0);
			flying.look.discard();
			return false;
		}
		if (block.getType() != HitResult.Type.MISS) {
			level.playSound(null, to.x, to.y, to.z, SoundEvents.TRIDENT_HIT_GROUND, SoundSource.PLAYERS, 1.0F, 1.2F);
			GemParticles.send(level, ParticleTypes.WITCH, to.x, to.y, to.z, 4, 0.1, 0.1, 0.1, 0.0);
			flying.look.discard();
			return false;
		}
		flying.pos = to;
		flying.velocity = flying.velocity.subtract(0, GRAVITY, 0);
		flying.look.moveTo(to, VoidDagger.yawOf(flying.velocity), VoidDagger.pitchOf(flying.velocity));
		if (flying.age % 2 == 0) {
			Gems.VOID_GEM.colorParticles(level, to, 1, 0.02, 0.02);
		}
		return true;
	}

	/** Removes every circling and flying dagger (server stop). */
	public static void removeAll() {
		LOADED.values().forEach(list -> list.forEach(VoidDagger::discard));
		LOADED.clear();
		FLYING.forEach(flying -> flying.look.discard());
		FLYING.clear();
	}

	/** Damage source for a dagger: ignores armor and hit-immunity, death message "was impaled by <owner>". */
	public static DamageSource daggerDamage(ServerPlayer owner) {
		return new DamageSource(owner.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(GEM_ARROW), owner, owner);
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}

	private static final Identifier WEAKEN_ID = BlizzSmp.id("void_gem_weaken");
	private static final AttributeModifier WEAKEN = new AttributeModifier(WEAKEN_ID, -2.0, AttributeModifier.Operation.ADD_VALUE);
	private static final int WEAKEN_TICKS = 40;
	/** Weakened entities -> server tick when it ends. In memory; the modifier is transient. */
	private static final Map<UUID, Weakened> WEAKENED = new HashMap<>();
	private record Weakened(LivingEntity entity, long until) {
	}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (Allies.allyHit(source, entity)) {
				return; // gems don't work on allies
			}
			if (blocked || !(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player
				|| entity == player || !entity.isAlive() || !Gems.VOID_GEM.passiveActive(player)) {
				return;
			}
			AttributeInstance attack = entity.getAttribute(Attributes.ATTACK_DAMAGE);
			if (attack == null) {
				return;
			}
			if (!attack.hasModifier(WEAKEN_ID)) {
				attack.addTransientModifier(WEAKEN);
			}
			WEAKENED.put(entity.getUUID(), new Weakened(entity, player.level().getServer().getTickCount() + WEAKEN_TICKS));
			// a Weakness icon for 2 s on the target's screen (shows only; not if they have real Weakness)
			if (entity instanceof ServerPlayer hit && !hit.hasEffect(MobEffects.WEAKNESS)) {
				hit.connection.send(new ClientboundUpdateMobEffectPacket(hit.getId(),
					new MobEffectInstance(MobEffects.WEAKNESS, WEAKEN_TICKS, 0, true, false, true), false));
			}
		});
	}

	/** Every server tick: void touch wears off. */
	public static void tickWeaken(MinecraftServer server) {
		long now = server.getTickCount();
		WEAKENED.values().removeIf(weakened -> {
			if (now < weakened.until() && weakened.entity().isAlive() && !weakened.entity().isRemoved()) {
				return false;
			}
			AttributeInstance attack = weakened.entity().getAttribute(Attributes.ATTACK_DAMAGE);
			if (attack != null) {
				attack.removeModifier(WEAKEN_ID);
			}
			return true;
		});
	}
}
