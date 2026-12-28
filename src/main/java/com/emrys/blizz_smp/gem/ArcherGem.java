package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import com.emrys.blizz_smp.mixin.CrossbowItemInvoker;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Brown gem, ranger/rogue (user, 2026-12-28).
 * Primary: poison dart: the player/mob aimed at within 15 blocks (findTarget, instant, no arrow flying: the arrow rain
 *   was too inconsistent) gets Poison II + Slowness I for 5 s. A miss does nothing.
 * Secondary (shift + right-click): rapid fire for 5 s: any bow tap is a full-power shot and a crossbow in your
 *   hand is reloaded the very next tick after a shot (to be replaced: the user finds it broken or useless).
 * Passive (off hand): hunter's mark: your first hit (melee or arrow) when the mark is ready marks the target for
 *   20 s: it glows (everyone sees it through walls) and your hits on it do +35 % (an extra hit of 35 % of the damage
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
	private static final int RAPID_SECONDS = 5;
	private static final int MARK_TICKS = 20 * 20;
	private static final int MARK_COOLDOWN_TICKS = 30 * 20;
	private static final float MARK_BONUS = 0.35F;

	/** Players with rapid fire -> server tick when it ends. In memory. */
	private static final Map<UUID, Long> RAPID_UNTIL = new HashMap<>();
	/** Player + hand -> server tick since when the crossbow in that hand is empty. */
	private static final Map<String, Long> EMPTY_SINCE = new HashMap<>();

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
			if (blocked || source.is(HUNTER_MARK) || !(source.getEntity() instanceof ServerPlayer player) || entity == player
				|| !(source.getDirectEntity() == player || source.getDirectEntity() instanceof AbstractArrow)
				|| !Gems.ARCHER_GEM.passiveActive(player)) {
				return;
			}
			ServerLevel level = player.level();
			long now = level.getServer().getTickCount();
			Mark mark = MARKS.get(player.getUUID());
			if (mark != null && now < mark.until() && mark.target() == entity) {
				if (damageTaken > 0 && entity.isAlive()) {
					DamageSource bonus = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(HUNTER_MARK), null, player);
					entity.hurtServer(level, bonus, damageTaken * MARK_BONUS);
				}
				return;
			}
			if (mark != null && now < mark.until() || now < NEXT_MARK.getOrDefault(player.getUUID(), 0L) || !entity.isAlive()) {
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
		return "Rapid fire for 5s: bow taps are full shots, crossbows reload at once";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return RAPID_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 20; // picked by hand
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		RAPID_UNTIL.put(player.getUUID(), (long) player.level().getServer().getTickCount() + RAPID_SECONDS * 20L);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.PLAYERS, 1.0F, 1.5F);
		player.sendSystemMessage(Component.literal("Rapid fire for 5s").withStyle(ChatFormatting.GOLD), true);
		return true;
	}

	@Override
	protected String passiveDescription() {
		return "Hunter's mark: your hit marks a target 20s (glows, +35% from you), every 30s";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}

	@Override
	protected Map<String, Long> extraTimers(ServerPlayer player) {
		Long next = NEXT_MARK.get(player.getUUID());
		return next == null ? Map.of() : Map.of("mark", next);
	}

	private static boolean rapid(ServerPlayer player) {
		Long until = RAPID_UNTIL.get(player.getUUID());
		return until != null && player.level().getServer().getTickCount() < until && Gems.gemOf(player) == Gems.ARCHER_GEM
			&& !GemData.get(player).isDead();
	}

	/** BowItemMixin: the bow pull time the power is worked out from (rapid fire: always full power). */
	public static int bowTicks(LivingEntity entity, int timeHeld) {
		return entity instanceof ServerPlayer player && rapid(player) ? 20 : timeHeld;
	}

	/** Every server tick: crossbow reloads during rapid fire, rapid fire and marks ending. */
	public static void tickArcher(MinecraftServer server) {
		long now = server.getTickCount();
		RAPID_UNTIL.values().removeIf(until -> now >= until);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			boolean rapid = rapid(player);
			for (InteractionHand hand : InteractionHand.values()) {
				String key = player.getUUID() + "/" + hand;
				ItemStack stack = player.getItemInHand(hand);
				if (!rapid || !(stack.getItem() instanceof CrossbowItem) || CrossbowItem.isCharged(stack)) {
					EMPTY_SINCE.remove(key);
					continue;
				}
				long since = EMPTY_SINCE.computeIfAbsent(key, k -> now);
				if (now - since >= 1 && !player.getProjectile(stack).isEmpty()
					&& CrossbowItemInvoker.blizz_smp$tryLoadProjectiles(player, stack)) {
					EMPTY_SINCE.remove(key);
					player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
						SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.PLAYERS, 0.6F, 1.3F);
				}
			}
		}
		EMPTY_SINCE.keySet().removeIf(key -> server.getPlayerList().getPlayer(UUID.fromString(key.substring(0, key.indexOf('/')))) == null);
		MARKS.values().removeIf(mark -> now >= mark.until() || !mark.target().isAlive() || mark.target().isRemoved());
	}

	/** Server stop: marks end. */
	public static void removeAll() {
		MARKS.clear();
	}
}
