package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.HashMap;
import java.util.Iterator;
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
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Gray gem.
 * Primary: aim at another player or mob (up to 20 blocks, not through walls): it gets 4x gravity for 15 s.
 *   Missing does nothing and starts no cooldown.
 * Secondary (off hand): +0.2 knockback resistance = half of a full netherite set (4 x 0.1),
 *   so diamond armor + this gem is halfway between diamond and netherite.
 */
public class GravityGem extends Gem {
	private static final double RANGE = 20.0;
	private static final int HEAVY_TICKS = 15 * 20;
	private static final Identifier HEAVY_ID = BlizzSmp.id("gravity_gem_heavy");
	/** +300% of total = 4x gravity. */
	private static final AttributeModifier HEAVY = new AttributeModifier(HEAVY_ID, 3.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
	private static final Identifier KNOCKBACK_ID = BlizzSmp.id("gravity_gem_knockback");
	private static final AttributeModifier KNOCKBACK = new AttributeModifier(KNOCKBACK_ID, 0.2, AttributeModifier.Operation.ADD_VALUE);

	/** Entities with heavy gravity -> server tick when it ends. In memory; the modifier isn't saved either. */
	private static final Map<UUID, Long> HEAVY_UNTIL = new HashMap<>();

	public GravityGem() {
		super("gravity_gem", "Gravity Gem", ChatFormatting.GRAY, 0x707070, 15, 21); // target loses 27.5 blocks of movement in 15 s
	}

	@Override
	protected String primaryDescription() {
		return "4x gravity on the player or mob you aim at, for 15s";
	}

	@Override
	protected String secondaryDescription() {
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
		HEAVY_UNTIL.put(target.getUUID(), (long) player.level().getServer().getTickCount() + HEAVY_TICKS);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
			SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.6F, 0.6F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("You feel very heavy...").withStyle(ChatFormatting.DARK_GRAY), true);
		}
		return true;
	}

	/** The living entity the player is looking at, or null. Blocks stop the aim. Never the player himself. */
	private static @Nullable LivingEntity findTarget(ServerPlayer player) {
		Vec3 from = player.getEyePosition();
		Vec3 to = from.add(player.getLookAngle().scale(RANGE));
		Vec3 blockHit = player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
		EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, from, blockHit,
			player.getBoundingBox().expandTowards(blockHit.subtract(from)).inflate(1.0),
			e -> e instanceof LivingEntity && e != player && !e.isSpectator() && e.isPickable(),
			from.distanceToSqr(blockHit));
		return hit != null && hit.getEntity() instanceof LivingEntity living ? living : null;
	}

	@Override
	protected void secondary(ServerPlayer player) {
		AttributeInstance knockback = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (knockback != null && !knockback.hasModifier(KNOCKBACK_ID)) {
			knockback.addTransientModifier(KNOCKBACK);
		}
	}

	@Override
	protected void secondaryEnd(ServerPlayer player) {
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
		if (HEAVY_UNTIL.isEmpty()) {
			return;
		}
		long now = server.getTickCount();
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
				if (entity instanceof LivingEntity living && living.getAttribute(Attributes.GRAVITY) != null) {
					living.getAttribute(Attributes.GRAVITY).removeModifier(HEAVY_ID);
				}
			}
		}
	}
}
