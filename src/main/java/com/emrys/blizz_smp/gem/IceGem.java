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
 * Secondary (shift + right-click): ice block (user, 2026-12-31; replaced the ice storm, its random ice balls made the
 *   damage inconsistent): you are frozen into a block of ice for 3 s: immune to all damage, but you can't move,
 *   attack or use items. When it breaks, a frost nova fully freezes everyone within 4 blocks (6 frost stacks, so
 *   the passive's frost damage works on them at once; leather armor protects, like vanilla).
 * Passive (off hand): frost hits (replaced "ice balls hit like a bow + kills drop ice balls"): every melee hit adds a
 *   frost stack to the target (max 6; a stack melts every 3 s without a new hit). The vanilla frost follows the stacks
 *   (ticksFrozen = stacks / 6 of fully frozen: frost on the screen, up to -50 % speed); at 6 stacks it is fully frozen:
 *   vanilla's 1 freeze damage every 2 s, and your hits also do 10 % of their attack damage as frost damage
 *   (blizz_smp:frost, through armor, Protection still counts). Leather armor protects (vanilla canFreeze).
 *   Balanced in tools/balance/combo_duel.py (the user's combo model with hit chances: 10 % = a shield).
 */
public class IceGem extends Gem {
	public static final String STORM_TAG = "blizz_smp_ice_storm";
	private static final int BLOCK_SECONDS = 3;
	private static final double NOVA_RADIUS = 4.0;
	/** A player frozen in an ice block: held at pos until the given server tick; look = the ice they're in. */
	private record IceBlock(ServerPlayer player, ServerLevel level, Vec3 pos, long until, net.minecraft.world.entity.Display.ItemDisplay look) {
	}
	private static final Map<UUID, IceBlock> BLOCKS = new HashMap<>();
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
		return "Ice block 3s: immune but frozen in place; then a frost nova freezes everyone within 4 blocks";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return BLOCK_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 22; // picked by hand: 3 s immune + freezing everyone around (whole cycle 25, inside 8-50)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		if (BLOCKS.containsKey(player.getUUID())) {
			return false;
		}
		ServerLevel level = player.level();
		long now = level.getServer().getTickCount();
		var look = Displays.spawn(level, player.position().add(0, 1.0, 0), new ItemStack(Items.PACKED_ICE), 2.2F);
		BLOCKS.put(player.getUUID(), new IceBlock(player, level, player.position(), now + BLOCK_SECONDS * 20L, look));
		player.setDeltaMovement(Vec3.ZERO);
		player.syncVelocity = true;
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ICE_BALL_THROW, SoundSource.PLAYERS, 1.2F, 0.6F);
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0F, 0.8F);
		player.sendSystemMessage(Component.literal("Frozen in ice: immune for 3s").withStyle(ChatFormatting.AQUA), true);
		return true;
	}

	/** True while the player is in an ice block (can't attack, use items or be hurt). */
	public static boolean inIceBlock(net.minecraft.world.entity.Entity entity) {
		return BLOCKS.containsKey(entity.getUUID());
	}

	/** Every server tick: players in ice blocks are held in place; when the time is up, the frost nova. */
	public static void tickBlocks(MinecraftServer server) {
		long now = server.getTickCount();
		BLOCKS.values().removeIf(block -> {
			ServerPlayer player = block.player();
			boolean valid = !player.isRemoved() && player.isAlive() && player.level() == block.level()
				&& Gems.gemOf(player) == Gems.ICE_GEM && !GemData.get(player).isDead()
				&& server.getPlayerList().getPlayer(player.getUUID()) == player;
			if (!valid || now >= block.until()) {
				block.look().discard();
				if (valid) {
					nova(player);
				}
				return true;
			}
			Vec3 pos = block.pos();
			if (player.position().distanceToSqr(pos) > 0.01) {
				player.teleportTo(block.level(), pos.x, pos.y, pos.z, java.util.Set.of(), player.getYRot(), player.getXRot(), false);
			}
			player.setDeltaMovement(Vec3.ZERO);
			player.resetFallDistance();
			if (now % 5 == 0) {
				Gems.ICE_GEM.colorParticles(block.level(), pos.add(0, 1.0, 0), 3, 0.6, 0.8);
			}
			return false;
		});
	}

	/** The ice breaks: everyone (not allies, not leather-clad) within NOVA_RADIUS gets 6 frost stacks = fully frozen. */
	private static void nova(ServerPlayer player) {
		ServerLevel level = player.level();
		Vec3 c = player.position();
		long now = level.getServer().getTickCount();
		for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(NOVA_RADIUS),
			e -> e != player && e.isAlive() && !e.isSpectator() && e.canFreeze() && !Allies.areAllies(player, e)
				&& e.position().distanceToSqr(c) <= NOVA_RADIUS * NOVA_RADIUS)) {
			FROST_STACKS.put(e.getUUID(), new Frost(e, FROST_MAX, now));
			e.setTicksFrozen(e.getTicksRequiredToFreeze() + 2);
			if (e instanceof ServerPlayer hit) {
				hit.sendSystemMessage(Component.literal("Frozen solid!").withStyle(ChatFormatting.AQUA), true);
			}
		}
		level.playSound(null, c.x, c.y, c.z, SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 1.5F, 0.7F);
		level.playSound(null, c.x, c.y, c.z, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0F, 0.6F);
		GemParticles.send(level, new BlockParticleOption(ParticleTypes.BLOCK, Blocks.PACKED_ICE.defaultBlockState()),
			c.x, c.y + 1.0, c.z, 60, 1.5, 0.8, 1.5, 0.1);
		Gems.ICE_GEM.colorParticles(level, c.add(0, 0.5, 0), 40, NOVA_RADIUS * 0.6, 0.4);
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
		// in an ice block: immune to everything but /kill and the void
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
			!(inIceBlock(entity) && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)));
		// ... and can't attack or use items
		net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
			inIceBlock(player) ? net.minecraft.world.InteractionResult.FAIL : net.minecraft.world.InteractionResult.PASS);
		net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) ->
			inIceBlock(player) ? net.minecraft.world.InteractionResult.FAIL : net.minecraft.world.InteractionResult.PASS);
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
		if (inIceBlock(player)) {
			return false; // frozen: no abilities
		}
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
		BLOCKS.values().forEach(block -> block.look().discard());
		BLOCKS.clear();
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
