package com.emrys.blizz_smp.gem;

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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
 * Primary: first left-click: 5 daggers appear and circle around the player (display entities, show only).
 *   Every next left-click throws one of them to where the player looks; the cooldown starts after the 5th.
 *   The daggers stay until thrown (lost if the gem changes, dies, or the player logs out / server restarts).
 *   Each does 6 damage (a full bow shot) that ignores armor and the hit-immunity time, so all 5 count
 *   (damage type blizz_smp:gem_arrow from the mod's data pack, kept under its old name). Daggers point tip first:
 *   the circling ones where the player looks, thrown ones where they fly (VoidDagger: crossed item displays).
 *   A thrown dagger is no entity, only a picture the server moves (2 blocks/tick, 64 blocks) and checks for hits.
 * Secondary (shift + right-click): throws a free ender pearl that does no landing damage (PEARL_TAG,
 *   mixin/ThrownEnderpearlMixin). Cooldown 27 s: a pearl goes up to 53.5 blocks, 0.5 s per block.
 * Passive (off hand): ender pearl master: your ender pearls don't hurt you (mixin/ThrownEnderpearlMixin)
 *   and their cooldown is half as long, 0.5 s instead of 1 s (mixin/UseCooldownMixin).
 */
public class VoidGem extends Gem {
	public static final float DAGGER_DAMAGE = 6.0F;
	public static final String PEARL_TAG = "blizz_smp_gem_pearl";
	public static final ResourceKey<DamageType> GEM_ARROW = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("gem_arrow"));
	private static final int DAGGERS = 5;

	public VoidGem() {
		super("void_gem", "Void Gem", ChatFormatting.DARK_PURPLE, 0x9B30FF, 0, 15); // 5 daggers x 6 = 30 dmg through armor = 15 hearts
	}

	@Override
	protected String primaryDescription() {
		return "5 circling daggers; each click throws one (ignores armor)";
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Throw a free ender pearl (no landing damage)";
	}

	/** Shift + right-click: a free ender pearl, thrown like vanilla does it; tagged so it does no landing damage. */
	@Override
	protected boolean secondary(ServerPlayer player) {
		ThrownEnderpearl pearl = Projectile.spawnProjectileFromRotation(ThrownEnderpearl::new, player.level(),
			new ItemStack(Items.ENDER_PEARL), player, 0.0F, 1.5F, 1.0F);
		pearl.addTag(PEARL_TAG);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.ENDER_PEARL_THROW, SoundSource.NEUTRAL, 0.5F, 0.4F);
		return true;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 27; // a pearl goes up to 53.5 blocks (1.5 blocks/tick at 38 degrees) x 0.5 s
	}

	@Override
	protected String passiveDescription() {
		return "Ender pearls don't hurt you, half pearl cooldown";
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

	@Override
	protected boolean primary(ServerPlayer player) {
		List<VoidDagger> loaded = LOADED.get(player.getUUID());
		if (loaded == null || loaded.isEmpty()) {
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
		VoidDagger next = loaded.removeLast();
		next.discard();
		shoot(player);
		if (loaded.isEmpty()) {
			LOADED.remove(player.getUUID());
			return true; // last dagger: cooldown starts now
		}
		player.sendSystemMessage(Component.literal(loaded.size() + " daggers left").withStyle(ChatFormatting.DARK_PURPLE), true);
		return false;
	}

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
			e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e.isPickable())) {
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
		// nothing to do every tick: the mixins check passiveActive when a pearl is thrown / lands
	}
}
