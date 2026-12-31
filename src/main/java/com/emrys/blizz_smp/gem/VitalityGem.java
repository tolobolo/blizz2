package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Pale gold gem.
 * Primary: defeat evil: the player/mob you aim at (3 blocks) takes 5 damage + 1 per heart YOU are missing (up to 5),
 *   so 5-10, through armor and Protection (blizz_smp:defeat_evil). Strongest when you're losing (user, 2026-12-31;
 *   was +1 per player kill of the target, but after a while everyone had 5+ kills).
 * Secondary: blast zone 5 x 5 around where you stand, 8 s: everyone else inside takes 1 heart every second.
 * Passive (off hand): armor shred: every melee hit takes 6 % of the target's armor away (max 4 stacks = 24 %); one
 *   stack melts every 3 s without a hit, like the ice frost. A transient ARMOR modifier on the target: their armor
 *   bar shows it, and anyone hitting them profits. tools/balance/exchange_duel.py vs the speed passive: +0.62 / +2.21 per exchange of 3-5 / 6-8 hits (speed +0.76 / +1.29);
 *   a max of 4 keeps long brawls from getting extreme (8 % x 6 was +4.43 there).
 */
public class VitalityGem extends Gem {
	public static final ResourceKey<DamageType> DEFEAT_EVIL = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("defeat_evil"));
	private static final double RANGE = 3.0;
	private static final float EVIL_BASE = 5.0F;
	private static final int EVIL_KILL_CAP = 5;
	private static final int ZONE_SECONDS = 8;
	private static final double ZONE_HALF = 2.5;
	/** Per second; 8 s = 12 = 6 hearts at most (2026-12-31: max 6.5 hearts per use on the kit; was 2 = 8 hearts). */
	private static final float ZONE_DAMAGE = 1.5F;
	private static final int SHRED_MAX = 4;
	private static final double SHRED_PER_STACK = 0.06;
	private static final int SHRED_MELT_TICKS = 60;
	private static final Identifier SHRED_ID = BlizzSmp.id("vitality_gem_shred");

	private record Zone(ServerPlayer owner, ServerLevel level, Vec3 center, long until) {
	}
	private static final List<Zone> ZONES = new ArrayList<>();

	private record Shred(LivingEntity entity, int stacks, long changed) {
	}
	private static final Map<UUID, Shred> SHREDS = new HashMap<>();

	public VitalityGem() {
		super("vitality_gem", "Vitality Gem", ChatFormatting.GOLD, 0xF2D16B, 0, 8); // minimum cycle 8 (2026-12-31 band: every whole cycle 8-50 s); was 6: typically 5-6 true damage (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	private static DamageSource evil(ServerLevel level, ServerPlayer player) {
		return new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DEFEAT_EVIL), player, player);
	}

	@Override
	protected String primaryDescription() {
		return "Defeat evil: 5 damage + 1 per heart you are missing (max 10), through armor";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, RANGE);
		if (target == null) {
			return false; // a miss costs nothing
		}
		// +1 per heart YOU are missing (user, 2026-12-31; was +1 per player kill of the target: after a while everyone had 5+)
		int missing = (int) Math.floor((player.getMaxHealth() - player.getHealth()) / 2.0F);
		float damage = EVIL_BASE + Math.min(missing, EVIL_KILL_CAP);
		ServerLevel level = player.level();
		target.hurtServer(level, evil(level, player), damage);
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 20, 0.4, 0.6);
		GemParticles.send(level, ParticleTypes.END_ROD, at.x, at.y + 1.5, at.z, 12, 0.1, 1.0, 0.1, 0.0);
		level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.TRIDENT_THUNDER.value(),
			SoundSource.PLAYERS, 0.5F, 1.6F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("Smitten!").withStyle(ChatFormatting.GOLD), true);
		}
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Blast zone 5x5 for 8s: everyone in it takes 0.75 hearts a second";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return ZONE_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 8; // 8 x 1.5 damage = 12 = 6 hearts on one target (formula would say 4 after the 8 s effect: kept 8)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		ZONES.add(new Zone(player, player.level(), player.position(), player.level().getServer().getTickCount() + ZONE_SECONDS * 20L));
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE,
			SoundSource.PLAYERS, 1.0F, 1.4F);
		return true;
	}

	/** Every server tick: zones hurt who is inside once a second and show their edge; shred stacks melt. */
	public static void tickVitality(MinecraftServer server) {
		long now = server.getTickCount();
		ZONES.removeIf(zone -> {
			if (now >= zone.until() || zone.owner().isRemoved()) {
				return true;
			}
			ServerLevel level = zone.level();
			Vec3 c = zone.center();
			if (now % 20 == 0) {
				for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class,
					new AABB(c.x - ZONE_HALF, c.y - 1, c.z - ZONE_HALF, c.x + ZONE_HALF, c.y + 3, c.z + ZONE_HALF),
					e -> e != zone.owner() && e.isAlive() && !e.isSpectator())) {
					entity.hurtServer(level, evil(level, zone.owner()), ZONE_DAMAGE);
				}
			}
			if (now % 5 == 0) {
				// the edge, so people see where it hurts (like the ice storm's snow, an exception to "primaries only")
				for (int i = 0; i < 8; i++) {
					double along = level.getRandom().nextDouble() * 2 * ZONE_HALF - ZONE_HALF;
					int side = level.getRandom().nextInt(4);
					double x = c.x + (side < 2 ? along : (side == 2 ? -ZONE_HALF : ZONE_HALF));
					double z = c.z + (side >= 2 ? along : (side == 0 ? -ZONE_HALF : ZONE_HALF));
					Gems.VITALITY_GEM.colorParticles(level, new Vec3(x, c.y + 0.2, z), 1, 0.0, 0.1);
				}
			}
			return false;
		});
		SHREDS.replaceAll((id, shred) -> now - shred.changed() >= SHRED_MELT_TICKS
			? new Shred(shred.entity(), shred.stacks() - 1, now) : shred);
		SHREDS.values().removeIf(shred -> {
			boolean gone = shred.stacks() <= 0 || !shred.entity().isAlive() || shred.entity().isRemoved();
			applyShred(shred.entity(), gone ? 0 : shred.stacks());
			return gone;
		});
	}

	private static void applyShred(LivingEntity entity, int stacks) {
		AttributeInstance armor = entity.getAttribute(Attributes.ARMOR);
		if (armor == null) {
			return;
		}
		double amount = -SHRED_PER_STACK * stacks;
		AttributeModifier current = armor.getModifier(SHRED_ID);
		if (stacks <= 0) {
			if (current != null) {
				armor.removeModifier(SHRED_ID);
			}
		} else if (current == null || current.amount() != amount) {
			armor.addOrUpdateTransientModifier(new AttributeModifier(SHRED_ID, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}

	public static void init() {
		// passive: armor shred on melee hits (direct entity = the player, not blocked)
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (Allies.allyHit(source, entity)) {
				return; // gems don't work on allies
			}
			if (blocked || !(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player
				|| entity == player || !entity.isAlive() || !Gems.VITALITY_GEM.passiveActive(player)) {
				return;
			}
			Shred shred = SHREDS.get(entity.getUUID());
			int stacks = Math.min(SHRED_MAX, (shred == null ? 0 : shred.stacks()) + 1);
			SHREDS.put(entity.getUUID(), new Shred(entity, stacks, player.level().getServer().getTickCount()));
			applyShred(entity, stacks);
		});
	}

	/** Server stopping: shred is transient anyway; zones end. */
	public static void removeAll() {
		ZONES.clear();
		SHREDS.clear();
	}

	@Override
	protected String passiveDescription() {
		return "Hits shred armor (-6% each, max 4, melts if you stop)";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}
}
