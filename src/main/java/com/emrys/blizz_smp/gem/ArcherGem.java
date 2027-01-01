package com.emrys.blizz_smp.gem;

import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import com.emrys.blizz_smp.BlizzSmp;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ColorParticleOption;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

/**
 * Brown gem, ranger/rogue (user, 2026-12-28).
 * Primary: poison dart: the player/mob aimed at within 15 blocks (findTarget, instant, no arrow flying: the arrow rain
 *   was too inconsistent) gets Poison II + Slowness I for 5 s. A miss does nothing.
 * Secondary (shift + right-click): bear trap where you point, only you see it: the first other player stepping on
 *   it is stuck 3 s and takes 3 hearts of true damage. Up to 5, one more every 15 s. (Was rapid fire.)
 * Passive (off hand): hunter's mark: your first hit (melee or arrow) when the mark is ready marks the target for
 *   20 s: it glows (everyone sees it through walls) and EVERY player's hits on it do +35 % (user: team focus) (an extra hit of 35 % of the damage
 *   that landed, blizz_smp:hunter_mark, ignores armor/Protection/hit-immunity, so it is exactly +35 %). Then 30 s
 *   until the next mark (user: a bit tactical, whom do you mark). Exchange model: +35 % for 20 of 30 s ~ speed.
 *   (Was Quick Charge I + bows 25 % faster.)
 */
public class ArcherGem extends Gem {
	/** Old arrow rain arrows: still removed if found when entities load. */
	public static final String RAIN_TAG = "blizz_smp_rain";
	public static final ResourceKey<DamageType> HUNTER_MARK = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("hunter_mark"));
	private static final double DART_RANGE = 15.0;
	private static final int DART_SECONDS = 5;
	public static final ResourceKey<DamageType> BEAR_TRAP = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("bear_trap"));
	private static final int TRAP_MAX = 5;
	private static final int TRAP_CHARGE_TICKS = 15 * 20;
	private static final int TRAP_LIFE_TICKS = 5 * 60 * 20;
	private static final int TRAP_STUN_TICKS = 3 * 20;
	private static final float TRAP_DAMAGE = 6.0F;
	private static final double TRAP_RANGE = 6.0;
	private static final int MARK_TICKS = 20 * 20;
	private static final int MARK_COOLDOWN_TICKS = 30 * 20;
	private static final float MARK_BONUS = 0.35F;

	private record Trap(UUID owner, ServerLevel level, Vec3 pos, long until) {
	}
	private record Stun(ServerPlayer victim, ServerLevel level, Vec3 pos, long until) {
	}
	/** Placed traps, oldest first. In memory: gone after a restart. */
	private static final List<Trap> TRAPS = new ArrayList<>();
	/** Trapped players, held in place. */
	private static final Map<UUID, Stun> STUNS = new HashMap<>();
	/** Player -> traps left to place (missing = full); player -> server tick when the next one comes back. */
	private static final Map<UUID, Integer> CHARGES = new HashMap<>();
	private static final Map<UUID, Long> NEXT_CHARGE = new HashMap<>();

	private record Mark(LivingEntity target, long until) {
	}
	/** Player -> their marked target. In memory. */
	private static final Map<UUID, Mark> MARKS = new HashMap<>();
	/** Player -> server tick when the next mark is ready. */
	private static final Map<UUID, Long> NEXT_MARK = new HashMap<>();

	public ArcherGem() {
		// Poison II 5 s ~8 magic damage (Protection IV: ~3) + Slowness I (~4 blocks = 2) = ~5 -> minimum cycle 5
		super("archer_gem", "Archer Gem", ChatFormatting.GOLD, 0x8B5A2B, DART_SECONDS, 3);
	}

	public static void init() {
		// hunter's mark: marking and the +35 % on the marked target (melee hits and your arrows)
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (Allies.allyHit(source, entity)) {
				return; // gems don't work on allies
			}
			if (blocked || source.is(HUNTER_MARK) || !(source.getEntity() instanceof ServerPlayer player) || entity == player
				|| !(source.getDirectEntity() == player || source.getDirectEntity() instanceof AbstractArrow)) {
				return;
			}
			ServerLevel level = player.level();
			long now = level.getServer().getTickCount();
			// +35 % for EVERY player hitting a marked target (user: the team focuses the glowing one)
			Mark marked = MARKS.values().stream().filter(m -> m.target() == entity && now < m.until()).findFirst().orElse(null);
			if (marked != null) {
				if (damageTaken > 0 && entity.isAlive()) {
					DamageSource bonus = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(HUNTER_MARK), null, player);
					entity.hurtServer(level, bonus, damageTaken * MARK_BONUS);
				}
				return;
			}
			// marking: only the archer's own hits, when the mark is ready
			if (!Gems.ARCHER_GEM.passiveActive(player) || !entity.isAlive()) {
				return;
			}
			Mark mark = MARKS.get(player.getUUID());
			if (mark != null && now < mark.until() || now < NEXT_MARK.getOrDefault(player.getUUID(), 0L)) {
				return; // already marking someone else, or the mark isn't ready
			}
			MARKS.put(player.getUUID(), new Mark(entity, now + MARK_TICKS));
			NEXT_MARK.put(player.getUUID(), now + MARK_COOLDOWN_TICKS);
			entity.addEffect(new MobEffectInstance(MobEffects.GLOWING, MARK_TICKS, 0, false, false, true), player);
			level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.ARROW_HIT_PLAYER, SoundSource.PLAYERS, 0.8F, 0.6F);
			player.sendSystemMessage(Component.literal("Marked " + entity.getPlainTextName() + " for 20s").withStyle(ChatFormatting.GOLD), true);
		});
	}

	@Override
	protected String primaryDescription() {
		return "Poison dart (15 blocks): Poison II + Slowness for 5s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, DART_RANGE);
		if (target == null) {
			return false; // a miss costs nothing
		}
		target.addEffect(new MobEffectInstance(MobEffects.POISON, DART_SECONDS * 20, 1), player);
		target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, DART_SECONDS * 20, 0), player);
		ServerLevel level = player.level();
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 15, 0.3, 0.5);
		GemParticles.send(level, ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF87A363), at.x, at.y, at.z, 15, 0.3, 0.5, 0.3, 0.0);
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 0.8F, 1.8F);
		level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.ARROW_HIT, SoundSource.PLAYERS, 1.0F, 1.2F);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Bear trap where you point (only you see it): 3s stuck + 3 hearts, max 5, +1 every 15s";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return 0;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 0; // no cooldown: charges instead (TRAP_MAX, one more every TRAP_CHARGE_TICKS)
	}

	/**
	 * Bear trap (user, 2026-12-28; replaced rapid fire): placed where the crosshair points (up to 6 blocks, on top of
	 * the block; a wall: at its foot), so others can't easily tell where. Only the owner sees it (particles sent only to
	 * them). The first other player stepping on it (not on the owner's vanilla team) is held in place for 3 s
	 * (teleported back every tick: knockback, wind charges and pearls don't free them) and takes 3 hearts of true
	 * damage (blizz_smp:bear_trap: ignores armor and Protection). Up to 5 traps (a 6th replaces the oldest), they last
	 * 5 min; charges: 5, one back every 15 s (by the formula: 3 s stuck ~17 blocks = 8.5 + 6 true damage = ~15).
	 */
	@Override
	protected boolean secondary(ServerPlayer player) {
		ServerLevel level = player.level();
		long now = level.getServer().getTickCount();
		int charges = CHARGES.getOrDefault(player.getUUID(), TRAP_MAX);
		if (charges <= 0) {
			long next = NEXT_CHARGE.getOrDefault(player.getUUID(), now);
			player.sendSystemMessage(Component.literal("No traps left, next in " + Math.max(1, (next - now + 19) / 20) + "s")
				.withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		Vec3 from = player.getEyePosition();
		BlockHitResult hit = level.clip(new ClipContext(from, from.add(player.getLookAngle().scale(TRAP_RANGE)),
			ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		if (hit.getType() == HitResult.Type.MISS) {
			player.sendSystemMessage(Component.literal("Point at the ground to set a trap").withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		BlockPos at = hit.getDirection() == Direction.UP ? hit.getBlockPos().above() : hit.getBlockPos().relative(hit.getDirection());
		for (int i = 0; i < 4 && level.getBlockState(at.below()).getCollisionShape(level, at.below()).isEmpty(); i++) {
			at = at.below(); // on a wall: drop to its foot
		}
		if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) {
			player.sendSystemMessage(Component.literal("No room for a trap there").withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		List<Trap> mine = TRAPS.stream().filter(trap -> trap.owner().equals(player.getUUID())).toList();
		if (mine.size() >= TRAP_MAX) {
			TRAPS.remove(mine.get(0)); // the oldest goes
		}
		TRAPS.add(new Trap(player.getUUID(), level, Vec3.atBottomCenterOf(at), now + TRAP_LIFE_TICKS));
		if (charges == TRAP_MAX) {
			NEXT_CHARGE.put(player.getUUID(), now + scaled(TRAP_CHARGE_TICKS));
		}
		CHARGES.put(player.getUUID(), charges - 1);
		// only the owner hears and sees the placing
		player.connection.send(new ClientboundSoundPacket(net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.IRON_TRAPDOOR_CLOSE), SoundSource.PLAYERS,
			at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.6F, 1.4F, level.getRandom().nextLong()));
		player.sendSystemMessage(Component.literal("Trap set (" + (charges - 1) + "/" + TRAP_MAX + " left)").withStyle(ChatFormatting.GOLD), true);
		return false; // no cooldown, charges
	}

	private static void spring(Trap trap, ServerPlayer victim, long now) {
		ServerLevel level = trap.level();
		ServerPlayer owner = level.getServer().getPlayerList().getPlayer(trap.owner());
		Vec3 pos = trap.pos();
		DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(BEAR_TRAP), null, owner);
		victim.hurtServer(level, source, TRAP_DAMAGE);
		STUNS.put(victim.getUUID(), new Stun(victim, level, new Vec3(pos.x, victim.getY(), pos.z), now + TRAP_STUN_TICKS));
		level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 1.2F, 0.6F);
		level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0F, 0.8F);
		Gems.ARCHER_GEM.colorParticles(level, pos.add(0, 0.3, 0), 20, 0.4, 0.2);
		victim.sendSystemMessage(Component.literal("You stepped into a bear trap!").withStyle(ChatFormatting.GOLD), true);
		if (owner != null) {
			owner.sendSystemMessage(Component.literal(victim.getPlainTextName() + " stepped into your trap").withStyle(ChatFormatting.GOLD), true);
		}
	}

	@Override
	protected String passiveDescription() {
		return "Hunter's mark: your hit marks a target 20s (glows, everyone hits it +35%), every 30s";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}

	@Override
	protected Map<String, Long> extraTimers(ServerPlayer player) {
		Map<String, Long> timers = new HashMap<>();
		Long next = NEXT_MARK.get(player.getUUID());
		if (next != null) {
			timers.put("mark", next);
		}
		Long trap = NEXT_CHARGE.get(player.getUUID());
		if (trap != null) {
			timers.put("trap", trap);
		}
		return timers;
	}

	@Override
	protected String timerLabel(ServerPlayer player, String key) {
		return key.equals("trap") ? "trap (" + CHARGES.getOrDefault(player.getUUID(), TRAP_MAX) + "/" + TRAP_MAX + ")" : key;
	}

	/** Every server tick: traps (owner's view, springing, expiry), trapped players held, charges back, marks ending. */
	public static void tickArcher(MinecraftServer server) {
		long now = server.getTickCount();
		TRAPS.removeIf(trap -> {
			ServerPlayer owner = server.getPlayerList().getPlayer(trap.owner());
			if (now >= trap.until() || owner == null || Gems.gemOf(owner) != Gems.ARCHER_GEM || GemData.get(owner).isDead()) {
				return true;
			}
			Vec3 pos = trap.pos();
			if (now % 10 == 0 && owner.level() == trap.level() && owner.position().distanceToSqr(pos) < 48 * 48) {
				GemParticles.sendTo(owner, ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF000000 | 0x8B5A2B),
					pos.x, pos.y + 0.15, pos.z, 4, 0.25, 0.02, 0.25, 0.0);
			}
			for (ServerPlayer victim : trap.level().players()) {
				if (victim != owner && victim.isAlive() && !victim.isSpectator() && !victim.isCreative() && !victim.isAlliedTo(owner) && !Allies.areAllies(owner, victim)
					&& !STUNS.containsKey(victim.getUUID()) && Math.abs(victim.getX() - pos.x) < 0.7
					&& Math.abs(victim.getZ() - pos.z) < 0.7 && Math.abs(victim.getY() - pos.y) < 0.6) {
					spring(trap, victim, now);
					return true;
				}
			}
			return false;
		});
		STUNS.values().removeIf(stun -> {
			ServerPlayer victim = stun.victim();
			if (now >= stun.until() || !victim.isAlive() || victim.isRemoved() || victim.level() != stun.level()) {
				return true;
			}
			Vec3 pos = stun.pos();
			if (victim.position().distanceToSqr(pos) > 0.01) {
				victim.teleportTo(stun.level(), pos.x, pos.y, pos.z, Set.of(), victim.getYRot(), victim.getXRot(), false);
			}
			victim.setDeltaMovement(Vec3.ZERO);
			return false;
		});
		CHARGES.entrySet().removeIf(entry -> {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null) {
				NEXT_CHARGE.remove(entry.getKey());
				return true; // back to full after a relog
			}
			Long next = NEXT_CHARGE.get(entry.getKey());
			if (entry.getValue() < TRAP_MAX && next != null && now >= next) {
				entry.setValue(entry.getValue() + 1);
				if (entry.getValue() < TRAP_MAX) {
					NEXT_CHARGE.put(entry.getKey(), now + scaled(TRAP_CHARGE_TICKS));
				} // full: NEXT_CHARGE stays (in the past) so the action bar says "trap (n/n) ready!"
			}
			return false;
		});
		MARKS.values().removeIf(mark -> now >= mark.until() || !mark.target().isAlive() || mark.target().isRemoved());
	}

	/** Server stop: traps, stuns and marks end. */
	public static void removeAll() {
		TRAPS.clear();
		STUNS.clear();
		MARKS.clear();
	}
}
