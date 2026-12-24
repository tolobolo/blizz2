package com.emrys.blizz_smp.gem;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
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
 * Light blue gem. Primary: ice prison: the player/mob you touch (2 blocks, crosshair) and you are boxed in together
 *   for 5 s: packed ice walls, roof and floor around a 3 x 3 x 3 room (only into air blocks). Breakable (no drops);
 *   the rest is removed after 5 s / on server stop. A cage fight: nobody runs away.
 * Secondary (shift + right-click): ice storm for 15 s around you (5 blocks, moves with you, snow falls in it): everyone else in it
 *   freezes like in powder snow (frost on the screen, slower, then 1 damage every 2 s once fully frozen; leather
 *   armor protects, like vanilla), and ice balls rain down in it (4 a second, from 8 blocks up). The storm's ice
 *   balls never hurt you and do normal ice ball damage (the passive's bow damage is only for thrown ones).
 * Passive (off hand):
 * - your ice balls hit like a fully charged bow arrow (no enchantments): 6 damage + the crit bonus 0-4, so 6-10
 *   (vanilla AbstractArrow: speed 3 x base 2 = 6, crit adds random(6 / 2 + 2)); a normal ice ball does 2.
 *   mixin/IceBallMixin.
 * - every kill (any player or mob) drops 0-5 ice balls where it died, like loot.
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
	private static final double PRISON_RANGE = 2.0;
	/** Ice blocks of a prison, removed at removeAt (server tick) if still packed ice. In memory. */
	private record Prison(ServerLevel level, List<BlockPos> blocks, long removeAt) {
	}
	private static final List<Prison> PRISONS = new ArrayList<>();

	public IceGem() {
		super("ice_gem", "Ice Gem", ChatFormatting.AQUA, 0x9EE6FF, PRISON_SECONDS, 14);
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
				e -> e != player && e.isAlive() && !e.isSpectator() && e.canFreeze()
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
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (source.getEntity() instanceof ServerPlayer killer && killer != entity && Gems.ICE_GEM.passiveActive(killer)) {
				int count = killer.getRandom().nextInt(6); // 0-5
				if (count == 0) {
					return;
				}
				ItemStack balls = new ItemStack(Items.ICE_BALL, count);
				entity.spawnAtLocation(killer.level(), balls); // dropped like loot where it died (user's wish)
			}
		});
	}

	/** IceBallMixin: the damage of an ice ball hit. */
	public static int iceBallDamage(IceBall ball, int damage) {
		if (ball.getOwner() instanceof ServerPlayer owner && Gems.ICE_GEM.passiveActive(owner)
			&& !ball.entityTags().contains(STORM_TAG)) {
			int arrow = 6; // full bow: ceil(3.0 x 2.0)
			return arrow + owner.getRandom().nextInt(arrow / 2 + 2);
		}
		return damage;
	}

	@Override
	protected String primaryDescription() {
		return "Lock the one you touch and you in an ice prison, 5s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, PRISON_RANGE);
		if (target == null || target.position().subtract(player.position()).horizontalDistance() > 2.0) {
			return false; // a miss costs nothing
		}
		ServerLevel level = player.level();
		// room: 3 x 3 x 3 around the midpoint (both are within 1 block of it), shell one block outside it
		Vec3 mid = player.position().add(target.position()).scale(0.5);
		BlockPos center = BlockPos.containing(mid.x, Math.min(player.getY(), target.getY()), mid.z);
		List<BlockPos> blocks = new ArrayList<>();
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				for (int dy = -1; dy <= 3; dy++) {
					boolean shell = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == -1 || dy == 3;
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
			mid.x, center.getY() + 1.5, mid.z, 60, 1.5, 1.2, 1.5, 0.0);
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
		return "Ice balls hit like a full bow shot, kills drop 0-5 ice balls";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: IceBallMixin and the AFTER_DEATH listener check passiveActive
	}
}
