package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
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
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Gray gem.
 * Primary: aim at another player or mob (up to 3 blocks, not through walls): it gets 4x gravity for 15 s and
 *   can't jump. Missing does nothing and starts no cooldown. (No jumping because 4x gravity alone made players
 *   FASTER: they land after ~3 ticks, and tapping jump gives the sprint-jump boost on every landing: 8.5 blocks/s
 *   instead of 7.1. Slowness doesn't help, the boost isn't affected by it. See tools/balance/cooldowns.py.)
 * Secondary (shift + right-click): no knockback at all (also from explosions) for 10 s.
 * Passive (off hand): +0.2 knockback resistance = half of a full netherite set (4 x 0.1),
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
		super("gravity_gem", "Gravity Gem", ChatFormatting.GRAY, 0x707070, 15, 52); // target loses ~104 blocks of movement in 15 s (no jumping + Slowness IV; tools/balance/cooldowns.py)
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
		return "Less knockback";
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

	/** The living entity under the crosshair within range blocks (not through walls), or null. */
	static @Nullable LivingEntity findTarget(ServerPlayer player, double range) {
		Vec3 from = player.getEyePosition();
		Vec3 to = from.add(player.getLookAngle().scale(range));
		Vec3 blockHit = player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
		EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, from, blockHit,
			player.getBoundingBox().expandTowards(blockHit.subtract(from)).inflate(1.0),
			e -> e instanceof LivingEntity && e != player && !e.isSpectator() && e.isPickable(),
			from.distanceToSqr(blockHit));
		return hit != null && hit.getEntity() instanceof LivingEntity living ? living : null;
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
