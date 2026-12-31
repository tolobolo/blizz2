package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.core.particles.ParticleTypes;
import com.mojang.math.Transformation;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Vector3f;
import net.minecraft.world.phys.Vec3;

/**
 * Orange gem.
 * Primary: true fire: left-click sets the player/mob you aim at (3 blocks, not through walls, like the gravity
 *   gem) on fire for 5 s: 1 damage every 0.5 s with damage type blizz_smp:true_fire, which goes through armor,
 *   shields and hit-immunity and isn't stopped by Fire Resistance or water (tags in data/minecraft/tags/damage_type).
 *   The target also burns normally (vanilla fire, for the look; water puts that part out). A miss does nothing.
 * Secondary (shift + right-click): starts charging a fireball (15 s). When charged, shift + right-click again fires
 *   it; then its cooldown starts. While charging (and until fired) a fire charge hovers over the player's head
 *   and grows; it is only a display entity (no collisions), the real fireball is made when firing.
 *   The fireball explodes like a fully charged TNT minecart (power 11.5, breaks blocks, no fire;
 *   mixin/LargeFireballMixin). Charge state is in memory only.
 * Passive (off hand): Fire Resistance + evaporate: every second the 3 nearest water blocks placed with a bucket in
 *   the last 30 s within 5 blocks of you dry up (user: water is how people get out of cobwebs; farms and lakes stay).
 */
public class FireGem extends Gem {
	/** Marks our fireballs (entity tags are saved with the entity). */
	public static final String FIREBALL_TAG = "blizz_smp_fire_gem";
	/** The fireball's explosion does at most 51 damage (~14 = 7 hearts on diamond + Prot IV; user, 2026-12-31: it may take you to 3 hearts, never kill from full). */
	public static final net.minecraft.world.level.ExplosionDamageCalculator FIREBALL_DAMAGE = new net.minecraft.world.level.ExplosionDamageCalculator() {
		@Override
		public float getEntityDamageAmount(net.minecraft.world.level.Explosion explosion, net.minecraft.world.entity.Entity entity, float exposure) {
			return Math.min(51.0F, super.getEntityDamageAmount(explosion, entity, exposure));
		}
	};
	/** Marks the hovering fire charge; any found when entities load (after a restart) is a leftover and removed. */
	public static final String ORB_TAG = "blizz_smp_fire_orb";
	/** Fully charged TNT minecart: 4 + 1.5 * max speed 5. */
	public static final float EXPLOSION_POWER = 11.5F;
	private static final int CHARGE_TICKS = 15 * 20;

	/** Player -> server tick when the fireball is charged. */
	private static final Map<UUID, Long> CHARGING = new HashMap<>();
	/** Player -> the fire charge hovering over their head. */
	private static final Map<UUID, Display.ItemDisplay> ORBS = new HashMap<>();

	public static final ResourceKey<DamageType> TRUE_FIRE = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("true_fire"));
	private static final int BURN_TICKS = 5 * 20;
	/** Target -> burn state. In memory only. */
	private static final Map<UUID, Burn> BURNING = new HashMap<>();

	private record Burn(LivingEntity target, UUID attacker, long endsAt) {
	}

	public FireGem() {
		// primary: 10 true fire damage + up to 5 normal fire damage = 7.5 hearts
		super("fire_gem", "Fire Gem", ChatFormatting.GOLD, 0xFF8C00, BURN_TICKS / 20, 7); // 10 true damage + ~2 from vanilla fire over 5 + 7 s (evened out 2026-12-27: ~1 damage/healing per second of the whole cycle vs a diamond Prot IV kit)
	}

	@Override
	protected String primaryDescription() {
		return "True fire on whoever you aim at: 5s, through armor";
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Charge 15s, shift + right-click again to shoot a huge fireball";
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 35; // + the 15 s charge = 50, the max cycle (2026-12-31 band: every whole cycle 8-50 s); was 81
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			player.sendSystemMessage(Component.literal("No one to burn.").withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		BURNING.put(target.getUUID(), new Burn(target, player.getUUID(), player.level().getServer().getTickCount() + BURN_TICKS));
		target.igniteForSeconds(BURN_TICKS / 20.0F);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
			SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.0F, 1.0F);
		return true;
	}

	/** Every server tick: true fire damage every 0.5 s, keep the target burning (look), orange glow. */
	public static void tickBurning(MinecraftServer server) {
		long now = server.getTickCount();
		Iterator<Burn> it = BURNING.values().iterator();
		while (it.hasNext()) {
			Burn burn = it.next();
			LivingEntity target = burn.target();
			if (now >= burn.endsAt() || target.isRemoved() || !target.isAlive()) {
				it.remove();
				continue;
			}
			if (!(target.level() instanceof ServerLevel level)) {
				continue;
			}
			if ((burn.endsAt() - now) % 10 == 0) {
				ServerPlayer attacker = server.getPlayerList().getPlayer(burn.attacker());
				DamageSource source = new DamageSource(
					level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(TRUE_FIRE), null, attacker);
				target.hurtServer(level, source, 1.0F);
			}
			if (target.getRemainingFireTicks() < 20 && !target.isInWaterOrRain()) {
				target.setRemainingFireTicks(20);
			}
			if (now % 4 == 0) {
				Vec3 middle = target.position().add(0, target.getBbHeight() / 2, 0);
				Gems.FIRE_GEM.colorParticles(level, middle, 2, 0.3, target.getBbHeight() / 3);
				GemParticles.send(level, ParticleTypes.WAX_ON, middle.x, middle.y, middle.z, 1, 0.3, target.getBbHeight() / 3, 0.3, 0.0);
			}
		}
	}

	@Override
	protected String passiveDescription() {
		return "Fire Resistance; bucket water near you dries up";
	}

	/** Fireball: first call starts charging, a call when charged fires (true = start the secondary cooldown). */
	@Override
	protected boolean secondary(ServerPlayer player) {
		long now = player.level().getServer().getTickCount();
		Long readyAt = CHARGING.get(player.getUUID());
		if (readyAt == null) {
			CHARGING.put(player.getUUID(), now + CHARGE_TICKS);
			updateOrb(player, 0.0F);
			player.sendSystemMessage(Component.literal("Charging fireball... 15s").withStyle(ChatFormatting.GOLD), true);
			return false;
		}
		if (now < readyAt) {
			player.sendSystemMessage(Component.literal("Still charging... " + ((readyAt - now + 19) / 20) + "s")
				.withStyle(ChatFormatting.GOLD), true);
			return false;
		}
		CHARGING.remove(player.getUUID());
		removeOrb(player.getUUID());
		shoot(player);
		return true;
	}

	private static void shoot(ServerPlayer player) {
		Vec3 look = player.getLookAngle();
		LargeFireball fireball = new LargeFireball(player.level(), player, look, 0);
		Vec3 start = orbPosition(player).add(look.scale(1.0));
		fireball.setPos(start.x, start.y, start.z);
		fireball.addTag(FIREBALL_TAG);
		player.level().addFreshEntity(fireball);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 1.0F, 1.0F);
	}

	/** Every server tick: countdown in the action bar, "charged" message, and cancel if the fire gem is gone or dead. */
	public static void tickCharge(MinecraftServer server) {
		if (CHARGING.isEmpty()) {
			return;
		}
		long now = server.getTickCount();
		Iterator<Map.Entry<UUID, Long>> it = CHARGING.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Long> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null || Gems.gemOf(player) != Gems.FIRE_GEM || GemData.get(player).isDead()) {
				it.remove();
				removeOrb(entry.getKey());
				continue;
			}
			long left = entry.getValue() - now;
			updateOrb(player, 1.0F - Math.max(0, left) / (float) CHARGE_TICKS);
			showFlames(player, left <= 0, now);
			if (left == 0) {
				player.sendSystemMessage(Component.literal("Fireball charged! Shift + right-click to fire.")
					.withStyle(ChatFormatting.GOLD), true);
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
					SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.7F, 1.0F);
			} else if (left > 0 && left % 20 == 0) {
				player.sendSystemMessage(Component.literal("Charging fireball... " + (left / 20) + "s")
					.withStyle(ChatFormatting.GOLD), true);
			}
		}
	}

	/** Orange glow around the hovering fireball: a little while charging, a lot when charged. */
	private static void showFlames(ServerPlayer player, boolean charged, long now) {
		Vec3 pos = orbPosition(player);
		if (charged) {
			if (now % 2 == 0) {
				GemParticles.send(player.level(), ParticleTypes.WAX_ON, pos.x, pos.y, pos.z, 3, 0.3, 0.3, 0.3, 0.0);
				Gems.FIRE_GEM.colorParticles(player.level(), pos, 2, 0.4, 0.4);
			}
		} else if (now % 5 == 0) {
			GemParticles.send(player.level(), ParticleTypes.WAX_ON, pos.x, pos.y, pos.z, 1, 0.2, 0.2, 0.2, 0.0);
		}
	}

	/** Where the fire charge hovers: a bit above the player's head. */
	private static Vec3 orbPosition(ServerPlayer player) {
		return player.position().add(0, player.getBbHeight() + 0.9, 0);
	}

	/** Makes the hovering fire charge if needed, keeps it above the player and sizes it by charge progress (0..1). */
	private static void updateOrb(ServerPlayer player, float progress) {
		Display.ItemDisplay orb = ORBS.get(player.getUUID());
		if (orb == null || orb.isRemoved() || orb.level() != player.level()) {
			if (orb != null) {
				orb.discard();
			}
			orb = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, player.level());
			orb.setItemStack(new ItemStack(Items.FIRE_CHARGE));
			orb.setItemTransform(ItemDisplayContext.FIXED);
			orb.setBillboardConstraints(Display.BillboardConstraints.CENTER);
			orb.setBrightnessOverride(Brightness.FULL_BRIGHT);
			orb.setPosRotInterpolationDuration(2);
			orb.setTransformationInterpolationDuration(10);
			Vec3 pos = orbPosition(player);
			orb.setPos(pos.x, pos.y, pos.z);
			player.level().addFreshEntity(orb);
			orb.addTag(ORB_TAG); // after adding, so the leftover check on load doesn't remove it right away
			ORBS.put(player.getUUID(), orb);
		}
		Vec3 pos = orbPosition(player);
		orb.setPos(pos.x, pos.y, pos.z);
		if (player.level().getServer().getTickCount() % 10 == 0 || orb.tickCount < 2) {
			float scale = 0.4F + 1.2F * Math.clamp(progress, 0.0F, 1.0F);
			orb.setTransformationInterpolationDelay(0);
			orb.setTransformation(new Transformation(null, null, new Vector3f(scale, scale, scale), null));
		}
	}

	private static void removeOrb(UUID playerId) {
		Display.ItemDisplay orb = ORBS.remove(playerId);
		if (orb != null) {
			orb.discard();
		}
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepEffect(player, MobEffects.FIRE_RESISTANCE, 0);
		if (player.tickCount % EVAPORATE_TICKS == 0) {
			evaporate(player);
		}
	}

	private static final int EVAPORATE_TICKS = 20;
	private static final int EVAPORATE_RADIUS = 5;
	private static final int EVAPORATE_BLOCKS = 3;

	/** Where water buckets were emptied -> server tick (mixin/BucketItemMixin). Only that water evaporates. In memory. */
	private static final Map<GlobalPos, Long> PLACED_WATER = new HashMap<>();
	private static final int PLACED_WATER_TICKS = 30 * 20;

	public static void waterPlaced(ServerLevel level, BlockPos pos) {
		long now = level.getServer().getTickCount();
		PLACED_WATER.values().removeIf(tick -> now - tick > PLACED_WATER_TICKS);
		PLACED_WATER.put(GlobalPos.of(level.dimension(), pos.immutable()), now);
	}

	/**
	 * Dries up the nearest water placed with a bucket in the last 30 s around the player (user: so farms, lakes and
	 * water sources stay; it's against the "water out of cobwebs" trick). Draining the source drains its flow.
	 */
	private static void evaporate(ServerPlayer player) {
		ServerLevel level = player.level();
		long now = level.getServer().getTickCount();
		PLACED_WATER.values().removeIf(tick -> now - tick > PLACED_WATER_TICKS);
		BlockPos center = player.blockPosition();
		List<GlobalPos> water = new ArrayList<>();
		for (GlobalPos placed : PLACED_WATER.keySet()) {
			if (placed.dimension() == level.dimension() && placed.pos().distSqr(center) <= EVAPORATE_RADIUS * EVAPORATE_RADIUS) {
				water.add(placed);
			}
		}
		water.sort(Comparator.comparingDouble(placed -> placed.pos().distSqr(center)));
		int drained = 0;
		for (GlobalPos placed : water) {
			if (drained >= EVAPORATE_BLOCKS) {
				break;
			}
			PLACED_WATER.remove(placed);
			BlockPos pos = placed.pos();
			BlockState state = level.getBlockState(pos);
			if (!drainable(state)) {
				continue; // already gone (picked up again, replaced)
			}
			if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
				level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), Block.UPDATE_ALL);
			} else {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			}
			level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.4F, 1.6F);
			drained++;
		}
	}

	/** Plain water, bubble columns and waterlogged blocks; not plants that only live in water (kelp, seagrass). */
	private static boolean drainable(BlockState state) {
		if (state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN)) {
			return true;
		}
		return state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED);
	}
}
