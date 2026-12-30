package com.emrys.blizz_smp.gem;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.emrys.blizz_smp.BlizzSmp;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.IceBall;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * Light blue gem. Primary: ice prison: the player/mob you hit (3 blocks) and you are boxed in together
 *   for 5 s: packed ice walls, roof and floor around a 5 x 5 x 3 room (only into air blocks). Breakable (no drops);
 *   the rest is removed after 5 s / on server stop. A cage fight: nobody runs away.
 * Secondary (shift + right-click): ice storm for 15 s around you (5 blocks, moves with you, snow falls in it): everyone else in it
 *   freezes like in powder snow (frost on the screen, slower, then 1 damage every 2 s once fully frozen; leather
 *   armor protects, like vanilla), and ice balls rain down in it (4 a second, from 8 blocks up). The storm's ice
 *   balls never hurt you and do normal ice ball damage.
 * Passive (off hand): frost hits (replaced "ice balls hit like a bow + kills drop ice balls"): every melee hit adds a
 *   frost stack to the target (max 6; a stack melts every 3 s without a new hit). The vanilla frost follows the stacks
 *   (ticksFrozen = stacks / 6 of fully frozen: frost on the screen, up to -50 % speed); at 6 stacks it is fully frozen:
 *   vanilla's 1 freeze damage every 2 s, and your hits also do 10 % of their attack damage as frost damage
 *   (blizz_smp:frost, through armor, Protection still counts). Leather armor protects (vanilla canFreeze).
 *   Balanced in tools/balance/combo_duel.py (the user's combo model with hit chances: 10 % = a shield).
 */
public class IceGem extends Gem {
	public static final String STORM_TAG = "blizz_smp_ice_storm";
	private static final int STORM_SECONDS = 15;
	private static final double STORM_RADIUS = 5.0;
	private static final double STORM_HEIGHT = 8.0;
	/** Freeze ticks added per tick; vanilla takes 2 away every tick outside powder snow, so +6 net: fully frozen
	 *  (140 ticks) in ~1.2 s, 3x faster than powder snow (user's wish). */
	private static final int FREEZE_PER_TICK = 8;
	/** Players with the storm -> server tick when it ends. In memory. */
	private static final Map<UUID, Long> STORMS = new HashMap<>();
	private static final int PRISON_SECONDS = 5;
	private static final double PRISON_RANGE = 3.0; // normal hit range (was 2 + feet max 2 apart: most real hits failed)
	/** Ice blocks of a prison, removed at removeAt (server tick) if still packed ice. In memory. */
	private record Prison(ServerLevel level, List<BlockPos> blocks, long removeAt) {
	}
	private static final List<Prison> PRISONS = new ArrayList<>();

	public IceGem() {
		super("ice_gem", "Ice Gem", ChatFormatting.AQUA, 0x9EE6FF, PRISON_SECONDS, 9); // 28 blocks kept from running = 14 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Ice storm around you for 15s: freezes everyone in it, ice balls rain down";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return STORM_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 30; // picked by hand: freeze damage ~6 + slowdown + a few ice ball hits
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		STORMS.put(player.getUUID(), (long) player.level().getServer().getTickCount() + STORM_SECONDS * 20L);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0F, 0.6F);
		player.sendSystemMessage(Component.literal("Ice storm for 15s").withStyle(ChatFormatting.AQUA), true);
		return true;
	}

	/** Every server tick: storms follow their player, freeze who is inside and drop ice balls. */
	public static void tickStorms(MinecraftServer server) {
		long now = server.getTickCount();
		STORMS.entrySet().removeIf(entry -> {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null || now >= entry.getValue() || !player.isAlive() || Gems.gemOf(player) != Gems.ICE_GEM
				|| GemData.get(player).isDead()) {
				return true;
			}
			ServerLevel level = player.level();
			Vec3 center = player.position();
			for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class,
				new AABB(center, center).inflate(STORM_RADIUS, 3.0, STORM_RADIUS),
				e -> e != player && e.isAlive() && !e.isSpectator() && e.canFreeze() && !Allies.areAllies(player, e)
					&& e.position().subtract(center).horizontalDistance() <= STORM_RADIUS)) {
				entity.setTicksFrozen(Math.min(entity.getTicksFrozen() + FREEZE_PER_TICK, entity.getTicksRequiredToFreeze() + 2));
			}
			for (int i = 0; i < 8; i++) { // snow falling in the storm (user's wish, the one secondary with particles)
				double a = level.getRandom().nextDouble() * 2 * Math.PI;
				double d = Math.sqrt(level.getRandom().nextDouble()) * STORM_RADIUS;
				double x = center.x + Math.cos(a) * d;
				double y = center.y + level.getRandom().nextDouble() * 4.0;
				double z = center.z + Math.sin(a) * d;
				// snowflake for normal packs, snowball bits for PvP packs that blank generic particle textures
				GemParticles.send(level, ParticleTypes.SNOWFLAKE, x, y, z, 1, 0, 0, 0, 0.0);
				GemParticles.send(level, new ItemParticleOption(ParticleTypes.ITEM, Items.SNOWBALL), x, y + 0.5, z, 1, 0, 0, 0, 0.0);
			}
			if (now % 3 == 0) { // bigger circle, more ice balls
				double angle = level.getRandom().nextDouble() * 2 * Math.PI;
				double r = Math.sqrt(level.getRandom().nextDouble()) * STORM_RADIUS;
				Vec3 at = center.add(Math.cos(angle) * r, STORM_HEIGHT, Math.sin(angle) * r);
				IceBall ball = new IceBall(level, at.x, at.y, at.z, new ItemStack(Items.ICE_BALL));
				ball.setOwner(player);
				ball.shoot(0, -1, 0, 1.0F, 2.0F);
				level.addFreshEntity(ball);
				ball.addTag(STORM_TAG);
			}
			if (now % 20 == 0) {
				level.playSound(null, center.x, center.y, center.z, SoundEvents.ICE_BALL_THROW, SoundSource.PLAYERS, 0.6F, 0.6F);
			}
			return false;
		});
	}

	public static void init() {
		// prison ice breaks without drops (silk touch would give free packed ice)
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			for (Prison prison : PRISONS) {
				if (prison.level() == level && state.is(Blocks.PACKED_ICE) && prison.blocks().remove(pos)) {
					level.removeBlock(pos, false);
					return false;
				}
			}
			return true;
		});
		// the storm's ice balls never hurt the one who called it
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
			!(source.getDirectEntity() != null && source.getDirectEntity().entityTags().contains(STORM_TAG)
				&& source.getEntity() == entity));
		// passive: frost hits (melee only: the direct entity is the player; never from our own frost damage)
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (Allies.allyHit(source, entity)) {
				return; // gems don't work on allies
			}
			if (blocked || source.is(FROST) || !(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player
				|| entity == player || !entity.isAlive() || !Gems.ICE_GEM.passiveActive(player) || !entity.canFreeze()) {
				return;
			}
			ServerLevel level = player.level();
			Frost frost = FROST_STACKS.get(entity.getUUID());
			int stacks = frost == null ? 0 : frost.stacks();
			if (stacks >= FROST_MAX && baseDamage > 0) {
				DamageSource bite = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(FROST), null, player);
				entity.hurtServer(level, bite, baseDamage * FROZEN_BONUS);
			}
			FROST_STACKS.put(entity.getUUID(), new Frost(entity, Math.min(FROST_MAX, stacks + 1), level.getServer().getTickCount()));
		});
	}

	public static final ResourceKey<DamageType> FROST = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("frost"));
	private static final int FROST_MAX = 6;
	private static final int FROST_MELT_TICKS = 60;
	private static final float FROZEN_BONUS = 0.10F;

	/** Frost stacks on an entity, and the server tick they last changed. In memory. */
	private record Frost(LivingEntity entity, int stacks, long changed) {
	}
	private static final Map<UUID, Frost> FROST_STACKS = new HashMap<>();

	/** Every server tick: stacks melt one every 3 s; the vanilla frost is held at stacks / 6 of fully frozen. */
	public static void tickFrost(MinecraftServer server) {
		long now = server.getTickCount();
		FROST_STACKS.replaceAll((id, frost) -> now - frost.changed() >= FROST_MELT_TICKS
			? new Frost(frost.entity(), frost.stacks() - 1, now) : frost);
		FROST_STACKS.values().removeIf(frost -> frost.stacks() <= 0 || !frost.entity().isAlive() || frost.entity().isRemoved());
		for (Frost frost : FROST_STACKS.values()) {
			LivingEntity entity = frost.entity();
			if (!entity.canFreeze()) {
				continue; // put on leather: vanilla thaws it
			}
			int required = entity.getTicksRequiredToFreeze();
			// +2: vanilla takes 2 off every tick outside powder snow; at 6 stacks this is over the line = fully frozen
			int wanted = frost.stacks() * required / FROST_MAX + 2;
			if (entity.getTicksFrozen() < wanted) {
				entity.setTicksFrozen(wanted);
			}
		}
	}

	@Override
	protected String primaryDescription() {
		return "Lock the one you hit and you in an ice prison, 5s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, PRISON_RANGE);
		if (target == null || target.position().subtract(player.position()).horizontalDistance() > 4.5) {
			return false; // a miss costs nothing
		}
		ServerLevel level = player.level();
		// room: 5 x 5 wide, 3 high around the midpoint (both are within ~2 blocks of it), shell one block outside it
		Vec3 mid = player.position().add(target.position()).scale(0.5);
		BlockPos center = BlockPos.containing(mid.x, Math.min(player.getY(), target.getY()), mid.z);
		List<BlockPos> blocks = new ArrayList<>();
		for (int dx = -3; dx <= 3; dx++) {
			for (int dz = -3; dz <= 3; dz++) {
				for (int dy = -1; dy <= 3; dy++) {
					boolean shell = Math.abs(dx) == 3 || Math.abs(dz) == 3 || dy == -1 || dy == 3;
					BlockPos pos = center.offset(dx, dy, dz);
					if (shell && level.getBlockState(pos).isAir()) {
						level.setBlockAndUpdate(pos, Blocks.PACKED_ICE.defaultBlockState());
						blocks.add(pos);
					}
				}
			}
		}
		PRISONS.add(new Prison(level, blocks, level.getServer().getTickCount() + PRISON_SECONDS * 20L));
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 20, 0.4, 0.6);
		GemParticles.send(level, new BlockParticleOption(ParticleTypes.BLOCK, Blocks.PACKED_ICE.defaultBlockState()),
			mid.x, center.getY() + 1.5, mid.z, 90, 2.5, 1.2, 2.5, 0.0);
		level.playSound(null, center, SoundEvents.ICE_BALL_THROW, SoundSource.PLAYERS, 1.0F, 0.5F);
		level.playSound(null, center, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0F, 0.8F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("You are locked in an ice prison!").withStyle(ChatFormatting.AQUA), true);
		}
		return true;
	}

	/** Every server tick: melt prisons whose time is up. */
	public static void tickPrisons(MinecraftServer server) {
		long now = server.getTickCount();
		PRISONS.removeIf(prison -> {
			if (now < prison.removeAt()) {
				return false;
			}
			removePrison(prison);
			return true;
		});
	}

	/** Server stopping: remove every prison so no ice stays forever. */
	public static void removeAll() {
		PRISONS.forEach(IceGem::removePrison);
		PRISONS.clear();
	}

	private static void removePrison(Prison prison) {
		for (BlockPos pos : prison.blocks()) {
			if (prison.level().getBlockState(pos).is(Blocks.PACKED_ICE)) {
				prison.level().removeBlock(pos, false);
			}
		}
	}

	@Override
	protected String passiveDescription() {
		return "Hits freeze: 6 hits = frozen (slow, freeze damage, your hits +10% frost)";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}
}
