package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * White gem.
 * Primary: dash chain (user, 2026-12-29: a Lunge spear lunges every jab, the old one dash per 11 s lost to it).
 *   3 charges, one back every 4 s. Dashes within 3 s of the last one are the next step of a chain:
 *   1st ~5 blocks, full hit; 2nd ~7 blocks, 70 % hit; 3rd ~14 blocks, 40 % hit (was 3-4-12: the user found the first two weak)
 *   ("one for damage, one for damage, one to run away"). Anyone you pass through is hit like by a netherite spear:
 *   1 + speed (blocks/s, relative to the target, counted as if at full dash speed) x 1.2, at least 4.6 blocks/s,
 *   capped at HIT_CAP, times the step's factor. Each target once per dash.
 * Secondary (shift + right-click): a 3 wide, 3 high cobweb wall 2 blocks in front (nearest compass direction),
 *   only in air blocks; removed after 10 s (only blocks that are still cobwebs; all of them when the server stops).
 * Passive (off hand): Weaving, and a double jump: press jump again in the air for a second jump, once every 5 s.
 *   The jump key comes from the client's input packet (getLastClientInput), so unmodded clients can use it.
 *   The key must be let go in the air first (the first jump would count otherwise), see secondJumpPressed.
 *   The 5 s countdown runs wherever the gem is; the jump itself only works with the gem in the off hand.
 */
public class BuffGem extends Gem {
	/** Dash speed in blocks per tick (2.0 = ~12 blocks) and hit factor for each step of a chain. */
	private static final double DASH_SPEED = 2.0;
	private static final double[] STEP_SPEED = {0.83, 1.17, 2.33};
	private static final float[] STEP_HIT = {1.0F, 0.7F, 0.4F};
	private static final int DASH_MAX = 3;
	private static final int DASH_CHARGE_TICKS = 8 * 20; // minimum cycle 8 (2026-12-31 band: every whole cycle 8-50 s); was 4
	private static final int CHAIN_TICKS = 3 * 20;
	/** Player -> dashes left (missing = full); next charge back; last dash (tick) and its step in the chain. */
	private static final Map<UUID, Integer> CHARGES = new HashMap<>();
	private static final Map<UUID, Long> NEXT_CHARGE = new HashMap<>();
	private static final Map<UUID, long[]> LAST_DASH = new HashMap<>();
	/** Player -> step of the current dash (index into STEP_SPEED / STEP_HIT). */
	private static final Map<UUID, Integer> DASH_STEP = new HashMap<>();

	public BuffGem() {
		super("buff_gem", "Buff Gem", ChatFormatting.WHITE, 0xF0F0F0, 0, 4); // no real cooldown: 3 charges, one back every 4 s (the 4 is for the tooltip)
	}

	@Override
	protected String primaryDescription() {
		return "Dash chain, 3 charges (+1 every 8s): short strong hit, short hit, long escape dash";
	}

	private static final int WALL_SECONDS = 10;

	/** A cobweb placed by a wall and when to remove it (server tick). */
	private record Web(ServerLevel level, BlockPos pos, long removeAt) {
	}

	private static final List<Web> WEBS = new ArrayList<>();

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "3x3 cobweb wall 2 blocks in front of you for 10s";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return WALL_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 20; // picked by hand (blocks a path, deals no damage)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		ServerLevel level = player.level();
		Direction facing = player.getDirection();
		BlockPos center = player.blockPosition().relative(facing, 2);
		long removeAt = level.getServer().getTickCount() + WALL_SECONDS * 20L;
		int placed = 0;
		for (int side = -1; side <= 1; side++) {
			for (int up = 0; up < 3; up++) {
				BlockPos pos = center.relative(facing.getClockWise(), side).above(up);
				if (level.getBlockState(pos).isAir()) {
					level.setBlockAndUpdate(pos, Blocks.COBWEB.defaultBlockState());
					WEBS.add(new Web(level, pos, removeAt));
					placed++;
				}
			}
		}
		if (placed == 0) {
			player.sendSystemMessage(Component.literal("No room for a cobweb wall.").withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		level.playSound(null, center, SoundEvents.SPIDER_AMBIENT, SoundSource.PLAYERS, 1.0F, 1.2F);
		return true;
	}

	/** Every server tick: remove wall cobwebs whose time is up (only if they are still cobwebs). */
	public static void tickWebs(MinecraftServer server) {
		long now = server.getTickCount();
		WEBS.removeIf(web -> {
			if (now < web.removeAt()) {
				return false;
			}
			removeWeb(web);
			return true;
		});
	}

	/** Server stopping: remove every wall cobweb so none stay forever. */
	public static void removeAllWebs() {
		WEBS.forEach(BuffGem::removeWeb);
		WEBS.clear();
	}

	private static void removeWeb(Web web) {
		if (web.level().getBlockState(web.pos()).is(Blocks.COBWEB)) {
			web.level().removeBlock(web.pos(), false);
		}
	}

	@Override
	protected String passiveDescription() {
		return "Weaving, double jump (every 5s)";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		UUID uuid = player.getUUID();
		long now = player.level().getServer().getTickCount();
		int charges = CHARGES.getOrDefault(uuid, DASH_MAX);
		if (charges <= 0) {
			return false;
		}
		long[] last = LAST_DASH.get(uuid);
		int step = last != null && now - last[0] <= CHAIN_TICKS && last[1] < STEP_SPEED.length - 1 ? (int) last[1] + 1 : 0;
		LAST_DASH.put(uuid, new long[] {now, step});
		DASH_STEP.put(uuid, step);
		if (charges == DASH_MAX) {
			NEXT_CHARGE.put(uuid, now + scaled(DASH_CHARGE_TICKS));
		}
		CHARGES.put(uuid, charges - 1);
		if (charges - 1 == 0) { // empty: show the wait on the item until the next dash comes back
			player.getCooldowns().addCooldown(cooldownGroup(), (int) Math.max(1, NEXT_CHARGE.get(uuid) - now));
		}
		double speed = STEP_SPEED[step];
		Vec3 look = player.getLookAngle();
		player.setDeltaMovement(look.x * speed, Math.max(look.y * speed, 0.3 * speed / DASH_SPEED + 0.1), look.z * speed);
		player.syncVelocity = true; // send the new speed to the client
		player.resetFallDistance();
		DASHING.put(player.getUUID(), (long) player.level().getServer().getTickCount() + 15);
		HIT.put(player.getUUID(), new HashSet<>());
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 1.0F, 1.4F - step * 0.2F);
		return false; // no cooldown: charges
	}

	/** Every server tick (from GemKeeper): dash charges come back. Relog = full again. */
	public static void tickDashes(net.minecraft.server.MinecraftServer server) {
		long now = server.getTickCount();
		CHARGES.entrySet().removeIf(entry -> {
			if (server.getPlayerList().getPlayer(entry.getKey()) == null) {
				NEXT_CHARGE.remove(entry.getKey());
				LAST_DASH.remove(entry.getKey());
				return true;
			}
			Long next = NEXT_CHARGE.get(entry.getKey());
			if (entry.getValue() < DASH_MAX && next != null && now >= next) {
				entry.setValue(entry.getValue() + 1);
				if (entry.getValue() < DASH_MAX) {
					NEXT_CHARGE.put(entry.getKey(), now + scaled(DASH_CHARGE_TICKS));
				} // full: NEXT_CHARGE stays (in the past) so the action bar says "dash (n/n) ready!"
			}
			return false;
		});
	}

	/** Player -> server tick when the dash (trail and hits) stops. */
	private static final Map<UUID, Long> DASHING = new HashMap<>();
	/** Player -> entities already hit during the current dash. */
	private static final Map<UUID, Set<UUID>> HIT = new HashMap<>();
	private static final float HIT_CAP = 17.0F; // chain 17/11.9/6.8 -> ~6.3 + 3.8 + 1.8 = ~12 on the kit (2026-12-31: max 6.5 hearts per use; was 20)
	private static final double SPEAR_MULTIPLIER = 1.2; // netherite spear
	private static final double MIN_SPEED = 4.6; // blocks per second, like the spear's damage condition

	/** White trail behind the player for a moment after dashing. */
	@Override
	protected void tickActive(ServerPlayer player, long now) {
		Long until = DASHING.get(player.getUUID());
		if (until == null) {
			return;
		}
		if (now >= until) {
			DASHING.remove(player.getUUID());
			HIT.remove(player.getUUID());
			DASH_STEP.remove(player.getUUID());
			return;
		}
		hitPassed(player);
		colorParticles(player.level(), player.position().add(0, 0.9, 0), 4, 0.25, 0.4);
		GemParticles.send(player.level(), ParticleTypes.END_ROD, player.getX(), player.getY() + 0.5, player.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
	}

	/** Spear-like hit on everyone the player moved through since last tick. */
	private static void hitPassed(ServerPlayer player) {
		Set<UUID> hit = HIT.computeIfAbsent(player.getUUID(), k -> new HashSet<>());
		Vec3 moved = player.getKnownSpeed(); // blocks per tick, as reported by the player's client
		Vec3 look = player.getLookAngle();
		int step = DASH_STEP.getOrDefault(player.getUUID(), STEP_SPEED.length - 1);
		double scale = DASH_SPEED / STEP_SPEED[step]; // a short dash hits as hard as a full-speed one (then x STEP_HIT)
		AABB swept = player.getBoundingBox().expandTowards(moved.scale(-1)).inflate(0.3);
		for (LivingEntity target : player.level().getEntitiesOfClass(LivingEntity.class, swept,
			e -> e != player && e.isAlive() && !e.isSpectator() && !hit.contains(e.getUUID()) && !Allies.areAllies(player, e))) {
			double realSpeed = Math.max(0.0, look.dot(moved.scale(20)) - look.dot(target.getKnownSpeed().scale(20)));
			double relativeSpeed = realSpeed * scale;
			if (realSpeed < MIN_SPEED / 2) {
				continue;
			}
			hit.add(target.getUUID());
			float damage = Math.min(HIT_CAP, 1 + (float) Math.floor(relativeSpeed * SPEAR_MULTIPLIER)) * STEP_HIT[step];
			DamageSource source = player.damageSources().source(DamageTypes.SPEAR, player);
			if (GemStrike.run(() -> target.hurtServer(player.level(), source, damage))) { // ignores Protection
				target.knockback(0.5, -look.x, -look.z, source, damage);
				player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
					SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.0F, 1.0F);
			}
		}
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepEffect(player, MobEffects.WEAVING, 0);
		boolean pressed = secondJumpPressed(player);
		long now = player.level().getServer().getTickCount();
		if (pressed && now >= NEXT_DOUBLE_JUMP.getOrDefault(player.getUUID(), 0L)) {
			Vec3 look = player.getLookAngle();
			Vec3 forward = new Vec3(look.x, 0, look.z);
			forward = forward.lengthSqr() < 1.0E-4 ? Vec3.ZERO : forward.normalize().scale(DOUBLE_JUMP_FORWARD);
			player.setDeltaMovement(forward.x, DOUBLE_JUMP_UP, forward.z);
			player.syncVelocity = true;
			player.resetFallDistance();
			// puff under the feet (user's wish, the one passive with particles): white swirls + end-rod sparks
			ServerLevel level = player.level();
			Gems.BUFF_GEM.colorParticles(level, player.position(), 12, 0.4, 0.1);
			GemParticles.send(level, ParticleTypes.END_ROD, player.getX(), player.getY(), player.getZ(), 8, 0.3, 0.05, 0.3, 0.03);
			level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 0.6F, 1.3F);
			NEXT_DOUBLE_JUMP.put(player.getUUID(), now + DOUBLE_JUMP_COOLDOWN_TICKS);
		}
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		secondJumpPressed(player); // keep the state up to date so moving the gem to the off hand mid-air doesn't trigger it
	}

	/**
	 * Double jump strength 0.75 (straight up that would rise ~3.5 blocks; a normal jump is 0.42 = 1.25 blocks),
	 * tilted forward: 40 % of its energy forward (where you look, flat), 60 % up. Rises ~2.2 blocks, ~4 blocks forward.
	 */
	private static final double DOUBLE_JUMP_POWER = 0.75;
	private static final double DOUBLE_JUMP_FORWARD = Math.sqrt(0.4) * DOUBLE_JUMP_POWER; // 0.47 per tick
	private static final double DOUBLE_JUMP_UP = Math.sqrt(0.6) * DOUBLE_JUMP_POWER; // 0.58 per tick
	private static final int DOUBLE_JUMP_COOLDOWN_TICKS = 5 * 20;
	/** Player -> server tick from which the next double jump is allowed. */
	private static final Map<UUID, Long> NEXT_DOUBLE_JUMP = new HashMap<>();
	/** Double jump countdown in the cooldown line above the hotbar. */
	@Override
	protected Map<String, Long> extraTimers(ServerPlayer player) {
		Map<String, Long> timers = new HashMap<>();
		Long next = NEXT_DOUBLE_JUMP.get(player.getUUID());
		if (next != null) {
			timers.put("double jump", next);
		}
		Long dash = NEXT_CHARGE.get(player.getUUID());
		if (dash != null) {
			timers.put("dash", dash);
		}
		return timers;
	}

	@Override
	protected String timerLabel(ServerPlayer player, String key) {
		return key.equals("dash") ? "dash (" + CHARGES.getOrDefault(player.getUUID(), DASH_MAX) + "/" + DASH_MAX + ")" : key;
	}

	/** Player -> jump key was let go while in the air, so the next press is a double jump. */
	private static final Map<UUID, Boolean> ARMED = new HashMap<>();

	/**
	 * True when the jump key is pressed AGAIN in the air. The normal jump can't count: the server sees "key down"
	 * and "left the ground" in the same tick, so the key must first be let go in the air (ARMED).
	 */
	private static boolean secondJumpPressed(ServerPlayer player) {
		boolean down = player.getLastClientInput().jump();
		if (!canDoubleJump(player)) {
			ARMED.put(player.getUUID(), false);
			return false;
		}
		if (!down) {
			ARMED.put(player.getUUID(), true);
			return false;
		}
		return Boolean.TRUE.equals(ARMED.put(player.getUUID(), false));
	}

	/** In the air on its own (not the normal jump from the ground, not flying, swimming, climbing or riding). */
	private static boolean canDoubleJump(ServerPlayer player) {
		return !player.onGround() && !player.getAbilities().flying && !player.isFallFlying() && !player.isInWater()
			&& !player.isInLava() && !player.onClimbable() && !player.isPassenger();
	}
}
