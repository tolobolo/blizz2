package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.InteractionResult;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.MaceItem;
import org.jspecify.annotations.Nullable;

/**
 * Gray gem.
 * Primary: aim at another player or mob (up to 3 blocks, not through walls): it gets 4x gravity for 15 s and
 *   can't jump. Missing does nothing and starts no cooldown. (No jumping because 4x gravity alone made players
 *   FASTER: they land after ~3 ticks, and tapping jump gives the sprint-jump boost on every landing: 8.5 blocks/s
 *   instead of 7.1. Slowness doesn't help, the boost isn't affected by it. See tools/balance/cooldowns.py.)
 * Secondary (shift + right-click): no knockback at all (also from explosions) for 10 s.
 * Passive (off hand): no fall damage, and +0.2 knockback resistance = half of a full netherite set (4 x 0.1),
 *   so diamond armor + this gem is halfway between diamond and netherite.
 */
public class GravityGem extends Gem {
	/** Aimed primaries (gravity, fire, strength, void) reach 3 blocks (user: 20 was too much). */
	private static final double RANGE = 3.0;
	private static final int HEAVY_TICKS = 15 * 20;
	private static final Identifier HEAVY_ID = BlizzSmp.id("gravity_gem_heavy");
	/** +300% of total = 4x gravity. */
	private static final AttributeModifier HEAVY = new AttributeModifier(HEAVY_ID, 3.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
	private static final Identifier KNOCKBACK_ID = BlizzSmp.id("gravity_gem_knockback");
	private static final AttributeModifier KNOCKBACK = new AttributeModifier(KNOCKBACK_ID, 0.2, AttributeModifier.Operation.ADD_VALUE);

	private static final Identifier NO_JUMP_ID = BlizzSmp.id("gravity_gem_no_jump");
	/** -100% of total = jump strength 0 (vanilla then doesn't jump at all, so no sprint-jump boost either). */
	private static final AttributeModifier NO_JUMP = new AttributeModifier(NO_JUMP_ID, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
	private static final int STEADY_TICKS = 10 * 20;
	private static final Identifier STEADY_ID = BlizzSmp.id("gravity_gem_steady");
	private static final AttributeModifier STEADY = new AttributeModifier(STEADY_ID, 1.0, AttributeModifier.Operation.ADD_VALUE);
	/** Players with the secondary (no knockback) -> server tick when it ends. In memory. */
	private static final Map<UUID, Long> STEADY_UNTIL = new HashMap<>();

	/** Entities with heavy gravity -> server tick when it ends. In memory; the modifier isn't saved either. */
	private static final Map<UUID, Long> HEAVY_UNTIL = new HashMap<>();

	public GravityGem() {
		super("gravity_gem", "Gravity Gem", ChatFormatting.GRAY, 0x707070, 15, 35); // max cycle 50 (2026-12-31 band: every whole cycle 8-50 s); was 37: ~104 blocks lost in 15 s = 52 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected String primaryDescription() {
		return "4x gravity, no jumping and Slowness IV on the player or mob you aim at, for 15s";
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "No knockback for 10s";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return STEADY_TICKS / 20;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 20; // picked by hand
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		for (var attribute : List.of(Attributes.KNOCKBACK_RESISTANCE, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)) {
			AttributeInstance instance = player.getAttribute(attribute);
			if (instance != null) {
				instance.removeModifier(STEADY_ID);
				instance.addTransientModifier(STEADY);
			}
		}
		STEADY_UNTIL.put(player.getUUID(), (long) player.level().getServer().getTickCount() + STEADY_TICKS);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.4F, 1.4F);
		player.sendSystemMessage(Component.literal("Nothing can push you for 10s").withStyle(ChatFormatting.GRAY), true);
		return true;
	}

	@Override
	protected String passiveDescription() {
		return "No fall damage, less knockback, a falling hit is a mace smash (every 30s)";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = findTarget(player);
		if (target == null) {
			player.sendSystemMessage(Component.literal("No one to hit.").withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		AttributeInstance gravity = target.getAttribute(Attributes.GRAVITY);
		if (gravity == null) {
			return false;
		}
		gravity.removeModifier(HEAVY_ID);
		gravity.addTransientModifier(HEAVY);
		AttributeInstance jump = target.getAttribute(Attributes.JUMP_STRENGTH);
		if (jump != null) {
			jump.removeModifier(NO_JUMP_ID);
			jump.addTransientModifier(NO_JUMP);
		}
		target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, HEAVY_TICKS, 3), player); // Slowness IV (user's wish)
		HEAVY_UNTIL.put(target.getUUID(), (long) player.level().getServer().getTickCount() + HEAVY_TICKS);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
			SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.6F, 0.6F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("You feel very heavy...").withStyle(ChatFormatting.DARK_GRAY), true);
		}
		return true;
	}

	/** The living entity the player is looking at, or null. Blocks stop the aim. Never the player himself. */
	static @Nullable LivingEntity findTarget(ServerPlayer player) {
		return findTarget(player, RANGE);
	}

	/** Player -> the living entity they just hit with a melee attack, and the server tick. In memory. */
	private record LastHit(LivingEntity target, long tick) {
	}
	private static final Map<UUID, LastHit> LAST_HIT = new HashMap<>();

	/**
	 * Remember melee hits: the client sends the attack packet just before the punch packet (= the primary), and it
	 * decided the hit with what IT saw. The server's own raycast below often missed moving targets (the server sees
	 * them a little elsewhere: ping + interpolation), so "I hit him and nothing happened". A real hit now always counts.
	 */
	public static void init() {
		// passive: no fall damage (user's choice; only real falls: ender pearl landings still hurt, pearls get limited)
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
			!(entity instanceof ServerPlayer player && source.is(DamageTypes.FALL) && Gems.GRAVITY_GEM.passiveActive(player)));
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (player instanceof ServerPlayer serverPlayer && entity instanceof LivingEntity living) {
				LAST_HIT.put(serverPlayer.getUUID(), new LastHit(living, serverPlayer.level().getServer().getTickCount()));
			}
			return InteractionResult.PASS;
		});
	}

	/**
	 * The living entity the player aims at within range blocks (not through walls), or null: the one they hit in the
	 * last 2 ticks if it is within range (+1 for lag), else the one under the crosshair on the server.
	 */
	static @Nullable LivingEntity findTarget(ServerPlayer player, double range) {
		LastHit hit = LAST_HIT.remove(player.getUUID());
		if (hit != null) {
			long age = player.level().getServer().getTickCount() - hit.tick();
			double dist = Math.sqrt(hit.target().getBoundingBox().distanceToSqr(player.getEyePosition()));
			if (age <= 2 && hit.target().isAlive() && hit.target().level() == player.level() && dist <= range + 1
				&& !Allies.areAllies(player, hit.target())) {
				return hit.target();
			}
		}
		return raycastTarget(player, range);
	}

	/** Gem primaries see every target's hitbox this much bigger on each side (a player: 1.6 wide instead of 0.6). */
	private static final double AIM_MARGIN = 0.5;

	/**
	 * Server aim check with bigger hitboxes (+AIM_MARGIN on every side, user's wish: exact 0.6-wide hitboxes made
	 * primaries miss moving players at 3 blocks). Range is to the real body (+ the margin), never through walls
	 * (blocks in the way of the crosshair and line of sight eye to eye). Nearest along the crosshair wins.
	 */
	private static @Nullable LivingEntity raycastTarget(ServerPlayer player, double range) {
		Vec3 from = player.getEyePosition();
		Vec3 look = player.getLookAngle();
		double reach = range + AIM_MARGIN;
		Vec3 to = from.add(look.scale(reach));
		double blockDist = player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
			.getLocation().distanceTo(from);
		LivingEntity best = null;
		double bestDist = Double.MAX_VALUE;
		for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class,
			player.getBoundingBox().expandTowards(look.scale(reach)).inflate(AIM_MARGIN + 1.0),
			e -> e != player && e.isAlive() && !e.isSpectator() && e.isPickable() && !Allies.areAllies(player, e))) {
			AABB box = e.getBoundingBox().inflate(AIM_MARGIN);
			double dist;
			if (box.contains(from)) {
				dist = 0;
			} else {
				var hit = box.clip(from, to);
				if (hit.isEmpty()) {
					continue;
				}
				dist = hit.get().distanceTo(from);
			}
			if (dist <= blockDist && dist < bestDist && Math.sqrt(e.getBoundingBox().distanceToSqr(from)) <= reach
				&& player.hasLineOfSight(e)) {
				best = e;
				bestDist = dist;
			}
		}
		return best;
	}

	private static final int SMASH_COOLDOWN_TICKS = 30 * 20;
	/** Player -> server tick when the next mace smash is ready. In memory. */
	private static final Map<UUID, Long> NEXT_SMASH = new HashMap<>();

	/**
	 * Gravity passive: every item is a mace, once every 30 s (user, 2026-12-28; was half a mace on every falling hit).
	 * A melee hit while falling more than 1.5 blocks (MaceItem.canSmashAttack) gets the mace's fall bonus: +4 per block
	 * for the first 3 blocks, +2 per block for the next 5, +1 per block after that; then 30 s until the next one.
	 * Not with a real mace in hand (it has its own bonus). With the passive's no fall damage you can drop from anywhere.
	 */
	public static float maceBonus(ServerPlayer player) {
		if (!Gems.GRAVITY_GEM.passiveActive(player) || !MaceItem.canSmashAttack(player)
			|| player.getMainHandItem().getItem() instanceof MaceItem) {
			return 0;
		}
		long now = player.level().getServer().getTickCount();
		Long next = NEXT_SMASH.get(player.getUUID());
		if (next != null && now < next) {
			return 0;
		}
		NEXT_SMASH.put(player.getUUID(), now + SMASH_COOLDOWN_TICKS);
		double fall = player.fallDistance;
		double bonus = fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + (fall - 8);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.MACE_SMASH_GROUND,
			SoundSource.PLAYERS, 1.0F, 1.0F);
		return (float) bonus;
	}

	@Override
	protected Map<String, Long> extraTimers(ServerPlayer player) {
		Long next = NEXT_SMASH.get(player.getUUID());
		return next == null ? Map.of() : Map.of("mace smash", next);
	}

	@Override
	protected void passive(ServerPlayer player) {
		AttributeInstance knockback = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (knockback != null && !knockback.hasModifier(KNOCKBACK_ID)) {
			knockback.addTransientModifier(KNOCKBACK);
		}
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		AttributeInstance knockback = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (knockback != null && knockback.hasModifier(KNOCKBACK_ID)) {
			knockback.removeModifier(KNOCKBACK_ID);
		}
	}

	/** Gray dust raining down around an entity that has heavy gravity. */
	private static void showHeavy(MinecraftServer server, UUID id) {
		for (ServerLevel level : server.getAllLevels()) {
			Entity entity = level.getEntity(id);
			if (entity != null) {
				Gems.GRAVITY_GEM.colorParticles(level, entity.position().add(0, entity.getBbHeight() + 0.3, 0), 4, 0.4, 0.2);
				return;
			}
		}
	}

	/** Every server tick: take the heavy gravity off when its time is up. */
	public static void tickHeavy(MinecraftServer server) {
		long now = server.getTickCount();
		STEADY_UNTIL.entrySet().removeIf(entry -> {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null && now < entry.getValue()) {
				return false;
			}
			if (player != null) {
				for (var attribute : List.of(Attributes.KNOCKBACK_RESISTANCE, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)) {
					AttributeInstance instance = player.getAttribute(attribute);
					if (instance != null) {
						instance.removeModifier(STEADY_ID);
					}
				}
			}
			return true;
		});
		if (HEAVY_UNTIL.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, Long>> it = HEAVY_UNTIL.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Long> entry = it.next();
			if (entry.getValue() > now) {
				if (now % 3 == 0) {
					showHeavy(server, entry.getKey());
				}
				continue;
			}
			it.remove();
			for (ServerLevel level : server.getAllLevels()) {
				Entity entity = level.getEntity(entry.getKey());
				if (entity instanceof LivingEntity living) {
					if (living.getAttribute(Attributes.GRAVITY) != null) {
						living.getAttribute(Attributes.GRAVITY).removeModifier(HEAVY_ID);
					}
					if (living.getAttribute(Attributes.JUMP_STRENGTH) != null) {
						living.getAttribute(Attributes.JUMP_STRENGTH).removeModifier(NO_JUMP_ID);
					}
				}
			}
		}
	}
}
