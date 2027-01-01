package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Red-orange gem (user, 2026-12-30).
 * Primary: sticky bomb, thrown like a snowball; sticks to the first player/mob or block it hits and blows up 1.5 s
 *   later: 38 explosion damage at the middle (armor + Protection count: ~4 hearts on diamond + Protection IV, a naked
 *   player dies), less further out (40 % at 3.5 blocks). 3 bombs, one back every 15 s. Ticks 2 s after sticking.
 * Secondary: big explosion around you, 8 s after using it (a countdown floats over your head, ticking): 53 damage
 *   at the middle (~7 hearts on the kit: the fireball's exception to the 6.5-heart cap, user 2026-12-31), 50 % at
 *   5 blocks. Cancelled (no blast) on death, gem change or logout.
 * Your own explosions hurt you too, but only 20 % (user: 80 % resistance to your own abilities). Bombs break blocks
 *   like a power-2 explosion (TNT 4, creeper 3), the big explosion like a power-3 one (a creeper).
 * Passive (off hand): adrenaline junkie: your armor -10 %, your melee hits +50 % (mixin/PlayerMixin).
 *   tools/balance/exchange_duel.py: +0.71 / +1.15 per exchange (speed +0.78 / +1.29).
 */
public class ExplosionGem extends Gem {
	public static final ResourceKey<DamageType> GEM_EXPLOSION = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("gem_explosion"));
	public static final float ADRENALINE_DAMAGE = 1.5F;
	private static final Identifier ARMOR_ID = BlizzSmp.id("explosion_gem_adrenaline");
	private static final AttributeModifier ARMOR = new AttributeModifier(ARMOR_ID, -0.10, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

	private static final float BOMB_DAMAGE = 26.0F; // ~4.3 on the kit, all 3 = ~13 (2026-12-31: max 6.5 hearts per use, bursts too; was 38)
	private static final double BOMB_FULL = 1.5, BOMB_RADIUS = 3.5;
	private static final float BOMB_EDGE = 0.4F;
	private static final int BOMB_FUSE = 40; // 2 s after sticking (user: stick, then take some time)
	private static final float SELF_SCALE = 0.2F; // user: you are hurt by your own explosions too, 80 % less
	private static final int BOMB_MAX_FLIGHT = 80;
	private static final double BOMB_SPEED = 1.5, BOMB_GRAVITY = 0.03, BOMB_DRAG = 0.99; // like a snowball
	private static final int BOMB_MAX = 3;
	private static final int BOMB_CHARGE_TICKS = 15 * 20;

	/** Block breaking power of a bomb (user, 2026-12-30: break blocks, but less than normal explosions; TNT = 4, creeper = 3). */
	private static final float BOMB_BLOCK_POWER = 2.0F;
	/** The big explosion's block breaking power (user: break blocks like the bombs; a creeper's 3, still under TNT's 4). */
	private static final float BLAST_BLOCK_POWER = 3.0F;
	/** Vanilla explosion only for the blocks: it hurts and pushes nobody (our own damage does that). */
	private static final ExplosionDamageCalculator BLOCKS_ONLY = new ExplosionDamageCalculator() {
		@Override
		public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
			return false;
		}

		@Override
		public float getKnockbackMultiplier(Entity entity) {
			return 0.0F;
		}
	};

	private static final float BLAST_DAMAGE = 53.0F; // ~13.9 = 7 hearts on the kit (fireball's exception, 2026-12-31; was 57, then 50)
	private static final int FUSE_TICKS = 8 * 20;
	/** Players whose big explosion is counting down: blows up at tick at; label = the countdown over their head. */
	private record Fuse(ServerPlayer player, long at, net.minecraft.world.entity.Display.TextDisplay label) {
	}
	private static final Map<UUID, Fuse> FUSES = new HashMap<>();
	private static final double BLAST_FULL = 2.0, BLAST_RADIUS = 5.0;
	private static final float BLAST_EDGE = 0.5F;

	private static final class Bomb {
		final UUID owner;
		final ServerLevel level;
		final Display.ItemDisplay look;
		Vec3 pos, velocity;
		int age;
		@Nullable Entity stuckTo;
		Vec3 offset = Vec3.ZERO;
		boolean stuck;
		int fuse;

		Bomb(UUID owner, ServerLevel level, Vec3 pos, Vec3 velocity) {
			this.owner = owner;
			this.level = level;
			this.pos = pos;
			this.velocity = velocity;
			this.look = Displays.spawn(level, pos, new ItemStack(Items.TNT), 0.35F);
		}
	}
	private static final List<Bomb> BOMBS = new ArrayList<>();
	private static final Map<UUID, Integer> CHARGES = new HashMap<>();
	private static final Map<UUID, Long> NEXT_CHARGE = new HashMap<>();

	public ExplosionGem() {
		super("explosion_gem", "Explosion Gem", ChatFormatting.RED, 0xD9480F, 0, 15); // no real cooldown: 3 bombs, one back every 15 s (the 15 is for the tooltip)
	}

	@Override
	protected String primaryDescription() {
		return "Sticky bomb (throw): sticks, blows up after 2s, ~2 hearts on armor; 3 bombs, +1 every 15s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		UUID uuid = player.getUUID();
		long now = player.level().getServer().getTickCount();
		int charges = CHARGES.getOrDefault(uuid, BOMB_MAX);
		if (charges <= 0) {
			return false;
		}
		if (charges == BOMB_MAX) {
			NEXT_CHARGE.put(uuid, now + scaled(BOMB_CHARGE_TICKS));
		}
		CHARGES.put(uuid, charges - 1);
		if (charges - 1 == 0) {
			player.getCooldowns().addCooldown(cooldownGroup(), (int) Math.max(1, NEXT_CHARGE.get(uuid) - now));
		}
		Vec3 look = player.getLookAngle();
		BOMBS.add(new Bomb(uuid, player.level(), player.getEyePosition().add(look.scale(0.5)),
			look.scale(BOMB_SPEED).add(player.getKnownSpeed())));
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SNOWBALL_THROW,
			SoundSource.PLAYERS, 0.8F, 0.6F);
		return false; // no cooldown: charges
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Big explosion around you 8s later: ~7 hearts on armor in the middle, less at 5 blocks (you take 20%)";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return FUSE_TICKS / 20; // the countdown; the 30 s cooldown starts when it blows up
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 30; // ~16 landed per target (the formula would say 16) and it hits everyone around: by hand
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		if (FUSES.containsKey(player.getUUID())) {
			return false;
		}
		ServerLevel level = player.level();
		var label = new net.minecraft.world.entity.Display.TextDisplay(net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY, level);
		label.setBillboardConstraints(net.minecraft.world.entity.Display.BillboardConstraints.CENTER);
		label.setPosRotInterpolationDuration(1);
		label.setTransformation(new com.mojang.math.Transformation(null, null, new org.joml.Vector3f(1.6F, 1.6F, 1.6F), null));
		label.setPos(player.getX(), player.getY() + player.getBbHeight() + 0.5, player.getZ());
		level.addFreshEntity(label);
		label.addTag(Displays.TAG); // leftovers removed on load
		FUSES.put(player.getUUID(), new Fuse(player, level.getServer().getTickCount() + FUSE_TICKS, label));
		setCountdown(label, FUSE_TICKS / 20);
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.TNT_PRIMED, SoundSource.PLAYERS, 1.0F, 1.0F);
		return true;
	}

	private static void setCountdown(net.minecraft.world.entity.Display.TextDisplay label, int seconds) {
		((com.emrys.blizz_smp.mixin.TextDisplayAccessor) label).blizz_smp$setText(
			net.minecraft.network.chat.Component.literal("BOOM in " + seconds)
				.withStyle(seconds <= 3 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD));
	}

	/** Every server tick: countdowns follow their player, tick, and blow up. */
	private static void tickFuses(MinecraftServer server) {
		long now = server.getTickCount();
		FUSES.values().removeIf(fuse -> {
			ServerPlayer player = fuse.player();
			boolean valid = !player.isRemoved() && player.isAlive() && server.getPlayerList().getPlayer(player.getUUID()) == player
				&& Gems.gemOf(player) == Gems.EXPLOSION_GEM && !GemData.get(player).isDead();
			if (!valid || now >= fuse.at()) {
				fuse.label().discard();
				if (valid) {
					ServerLevel level = player.level();
					Vec3 at = player.position().add(0, 1.0, 0);
					explode(level, player, at, BLAST_DAMAGE, BLAST_FULL, BLAST_RADIUS, BLAST_EDGE, true);
					level.explode(null, null, BLOCKS_ONLY, at.x, at.y, at.z, BLAST_BLOCK_POWER, false, Level.ExplosionInteraction.TNT);
				}
				return true;
			}
			long left = fuse.at() - now;
			if (fuse.label().level() != player.level()) {
				fuse.label().discard();
				return true; // changed dimension: no blast
			}
			fuse.label().snapTo(player.getX(), player.getY() + player.getBbHeight() + 0.5, player.getZ(), 0, 0);
			if (left % 20 == 0) {
				setCountdown(fuse.label(), (int) (left / 20));
			}
			if (left % (left <= 60 ? 5 : 20) == 0) { // ticking, faster in the last 3 s
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.NOTE_BLOCK_HAT.value(),
					SoundSource.PLAYERS, 1.0F, left <= 60 ? 2.0F : 1.4F);
			}
			return false;
		});
	}

	/** Explosion damage (armor and Protection count, Blast Protection too) around pos; the owner only 20 %. No blocks broken. */
	private static void explode(ServerLevel level, @Nullable ServerPlayer owner, Vec3 pos, float damage, double full,
		double radius, float edge, boolean big) {
		DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(GEM_EXPLOSION), owner, owner);
		for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(pos, pos).inflate(radius),
			e -> e.isAlive() && !e.isSpectator() && !Allies.areAllies(owner, e))) {
			double dist = e.getBoundingBox().distanceToSqr(pos);
			dist = Math.sqrt(dist);
			if (dist > radius) {
				continue;
			}
			float scale = dist <= full ? 1.0F : (float) (1.0 - (1.0 - edge) * (dist - full) / (radius - full));
			if (e == owner) {
				scale *= SELF_SCALE;
			}
			e.hurtServer(level, source, damage * scale);
			Vec3 away = e.position().subtract(pos).multiply(1, 0, 1);
			away = away.lengthSqr() < 1.0E-4 ? Vec3.ZERO : away.normalize();
			double push = (big ? 1.2 : 0.7) * scale * (1.0 - e.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE));
			e.setDeltaMovement(e.getDeltaMovement().add(away.x * push, 0.4 * push, away.z * push));
			e.syncVelocity = true;
		}
		level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, big ? 4.0F : 2.0F, big ? 0.7F : 1.1F);
		// explosion particles for normal packs, own-texture ones for PvP packs that blank them
		GemParticles.send(level, big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, pos.x, pos.y, pos.z, 1, 0, 0, 0, 0.0);
		Gems.EXPLOSION_GEM.colorParticles(level, pos, big ? 80 : 30, radius * 0.5, 1.0);
		GemParticles.send(level, ParticleTypes.END_ROD, pos.x, pos.y, pos.z, big ? 40 : 15, radius * 0.3, 0.5, radius * 0.3, 0.15);
	}

	/** Every server tick: bombs fly, stick, tick down and blow up; bombs come back. */
	public static void tickExplosion(MinecraftServer server) {
		long now = server.getTickCount();
		tickFuses(server);
		BOMBS.removeIf(bomb -> !tickBomb(server, bomb));
		CHARGES.entrySet().removeIf(entry -> {
			if (server.getPlayerList().getPlayer(entry.getKey()) == null) {
				NEXT_CHARGE.remove(entry.getKey());
				return true; // full again after a relog
			}
			Long next = NEXT_CHARGE.get(entry.getKey());
			if (entry.getValue() < BOMB_MAX && next != null && now >= next) {
				entry.setValue(entry.getValue() + 1);
				if (entry.getValue() < BOMB_MAX) {
					NEXT_CHARGE.put(entry.getKey(), now + scaled(BOMB_CHARGE_TICKS));
				} // full: NEXT_CHARGE stays (in the past) so the action bar says "bomb (3/3) ready!"
			}
			return false;
		});
	}

	private static boolean tickBomb(MinecraftServer server, Bomb bomb) {
		ServerPlayer owner = server.getPlayerList().getPlayer(bomb.owner);
		if (owner == null || bomb.look.isRemoved()) {
			bomb.look.discard();
			return false;
		}
		ServerLevel level = bomb.level;
		if (bomb.stuck) {
			if (bomb.stuckTo != null && bomb.stuckTo.isAlive() && !bomb.stuckTo.isRemoved() && bomb.stuckTo.level() == level) {
				bomb.pos = bomb.stuckTo.position().add(bomb.offset);
			}
			bomb.look.snapTo(bomb.pos.x, bomb.pos.y, bomb.pos.z, 0, 0);
			if (bomb.fuse % 6 == 0) {
				level.playSound(null, bomb.pos.x, bomb.pos.y, bomb.pos.z, SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 1.0F, 1.6F + bomb.fuse / 60.0F);
				Gems.EXPLOSION_GEM.colorParticles(level, bomb.pos, 3, 0.1, 0.1);
			}
			if (++bomb.fuse >= BOMB_FUSE) {
				explode(level, owner, bomb.pos, BOMB_DAMAGE, BOMB_FULL, BOMB_RADIUS, BOMB_EDGE, false);
				// blocks: a small vanilla TNT-style explosion (drops, tntExplodes game rule), damage and push are ours
				level.explode(null, null, BLOCKS_ONLY, bomb.pos.x, bomb.pos.y, bomb.pos.z, BOMB_BLOCK_POWER, false, Level.ExplosionInteraction.TNT);
				bomb.look.discard();
				return false;
			}
			return true;
		}
		if (bomb.age++ >= BOMB_MAX_FLIGHT) {
			bomb.stuck = true; // flew too long: ticks down where it is
			return true;
		}
		Vec3 from = bomb.pos;
		Vec3 to = from.add(bomb.velocity);
		HitResult block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
		if (block.getType() != HitResult.Type.MISS) {
			to = block.getLocation();
		}
		LivingEntity hit = null;
		Vec3 hitAt = null;
		double best = Double.MAX_VALUE;
		for (Entity entity : level.getEntities(owner, new AABB(from, to).inflate(1.0),
			e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e.isPickable() && !Allies.areAllies(owner, e))) {
			var point = entity.getBoundingBox().inflate(0.3).clip(from, to);
			if (point.isPresent() && from.distanceToSqr(point.get()) < best) {
				best = from.distanceToSqr(point.get());
				hit = (LivingEntity) entity;
				hitAt = point.get();
			}
		}
		if (hit != null) {
			bomb.stuck = true;
			bomb.stuckTo = hit;
			bomb.pos = hitAt;
			bomb.offset = hitAt.subtract(hit.position());
			level.playSound(null, hitAt.x, hitAt.y, hitAt.z, SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 1.0F, 1.0F);
			level.playSound(null, hitAt.x, hitAt.y, hitAt.z, SoundEvents.TNT_PRIMED, SoundSource.PLAYERS, 1.0F, 1.4F);
			if (hit instanceof ServerPlayer p) {
				p.sendSystemMessage(Component.literal("A sticky bomb is stuck on you!").withStyle(ChatFormatting.RED), true);
			}
		} else if (block.getType() != HitResult.Type.MISS) {
			bomb.stuck = true;
			bomb.pos = to;
			level.playSound(null, to.x, to.y, to.z, SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 1.0F, 1.0F);
			level.playSound(null, to.x, to.y, to.z, SoundEvents.TNT_PRIMED, SoundSource.PLAYERS, 1.0F, 1.4F);
		} else {
			bomb.pos = to;
			bomb.velocity = bomb.velocity.scale(BOMB_DRAG).subtract(0, BOMB_GRAVITY, 0);
		}
		bomb.look.snapTo(bomb.pos.x, bomb.pos.y, bomb.pos.z, 0, 0);
		return true;
	}

	/** Server stop: bombs gone (their displays are tagged and also removed on the next load). */
	public static void removeAll() {
		BOMBS.forEach(bomb -> bomb.look.discard());
		BOMBS.clear();
		FUSES.values().forEach(fuse -> fuse.label().discard());
		FUSES.clear();
	}

	@Override
	protected Map<String, Long> extraTimers(ServerPlayer player) {
		Long next = NEXT_CHARGE.get(player.getUUID());
		return next == null ? Map.of() : Map.of("bomb", next);
	}

	@Override
	protected String timerLabel(ServerPlayer player, String key) {
		return key.equals("bomb") ? "bomb (" + CHARGES.getOrDefault(player.getUUID(), BOMB_MAX) + "/" + BOMB_MAX + ")" : key;
	}

	@Override
	protected String passiveDescription() {
		return "Adrenaline junkie: your armor -10%, your melee hits +50%";
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepStat(player, Attributes.ARMOR, ARMOR, MobEffects.STRENGTH); // Strength icon (show only): you hit harder
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		endStat(player, Attributes.ARMOR, ARMOR_ID, MobEffects.STRENGTH);
	}
}
