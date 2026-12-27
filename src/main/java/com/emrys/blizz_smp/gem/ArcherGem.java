package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.mixin.CrossbowItemInvoker;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Brown gem.
 * Primary: arrow rain: where you look (up to 20 blocks: the player/mob or block under the crosshair) 15 arrows
 *   fall over 2 s in a 3-block circle from 12 blocks up. They can't be picked up, never hurt you, and vanish
 *   3 s after they were made. Looking at the sky (nothing within 20 blocks) does nothing.
 * Secondary (shift + right-click): rapid fire for 5 s: any bow tap is a full-power shot and a crossbow in your
 *   hand is reloaded the very next tick after a shot (from your arrows, like a finished charge: multishot works,
 *   uses arrows unless you are in creative).
 * Passive (off hand): like Quick Charge I on everything: crossbows charge 0.25 s faster (mixin/CrossbowItemMixin,
 *   adds to a real Quick Charge), and bows the same 25 % faster: full power after 0.8 s instead of 1 s
 *   (mixin/BowItemMixin). (Until 2026-12-23 the passive reloaded crossbows by itself: too much, the user said.)
 */
public class ArcherGem extends Gem {
	public static final String RAIN_TAG = "blizz_smp_rain";
	private static final double RAIN_RANGE = 20.0;
	private static final double RAIN_RADIUS = 3.0;
	private static final double RAIN_HEIGHT = 12.0;
	private static final int RAIN_ARROWS = 15;
	private static final int RAIN_TICKS = 40;
	private static final int ARROW_LIFE = 60;
	/** Passive: Quick Charge I takes 5 ticks off the crossbow's 25; the bow gets the same 25 % (20 -> 16 ticks). */
	private static final int QUICK_CHARGE_TICKS = 5;
	private static final int RAPID_SECONDS = 5;

	private record Rain(ServerLevel level, Vec3 center, UUID owner, long start) {
	}

	private record RainArrow(Arrow arrow, long removeAt) {
	}

	private static final List<Rain> RAINS = new ArrayList<>();
	private static final List<RainArrow> ARROWS = new ArrayList<>();
	/** Players with rapid fire -> server tick when it ends. In memory. */
	private static final Map<UUID, Long> RAPID_UNTIL = new HashMap<>();
	/** Player + hand -> server tick since when the crossbow in that hand is empty. */
	private static final Map<String, Long> EMPTY_SINCE = new HashMap<>();

	public ArcherGem() {
		// at most 4 hits on one target in 2 s (hit immunity) x 4 damage = 16 = 8 hearts (tools/balance/cooldowns.py)
		super("archer_gem", "Archer Gem", ChatFormatting.GOLD, 0x8B5A2B, RAIN_TICKS / 20, 3); // ~3 arrow hits ignoring Protection (~3) -> minimum cycle 5 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	/** Rain arrows never hurt the one who called them. */
	public static void init() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
			!(source.getDirectEntity() != null && source.getDirectEntity().entityTags().contains(RAIN_TAG)
				&& source.getEntity() == entity));
	}

	@Override
	protected String primaryDescription() {
		return "Arrow rain where you look (20 blocks): 15 arrows in 2s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		Vec3 center;
		LivingEntity target = GravityGem.findTarget(player, RAIN_RANGE);
		if (target != null) {
			center = target.position();
		} else {
			Vec3 from = player.getEyePosition();
			Vec3 to = from.add(player.getLookAngle().scale(RAIN_RANGE));
			HitResult hit = player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
			if (hit.getType() == HitResult.Type.MISS) {
				return false; // the sky: nothing to rain on, no cooldown
			}
			center = hit.getLocation();
		}
		RAINS.add(new Rain(player.level(), center, player.getUUID(), player.level().getServer().getTickCount()));
		colorParticles(player.level(), center.add(0, 0.5, 0), 25, RAIN_RADIUS / 2, 0.3);
		GemParticles.send(player.level(), ParticleTypes.END_ROD, center.x, center.y + RAIN_HEIGHT, center.z, 15, RAIN_RADIUS / 2, 0.3, RAIN_RADIUS / 2, 0.0);
		player.level().playSound(null, center.x, center.y, center.z, SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1.0F, 0.6F);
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
		return "Quick Charge I on crossbows, bows 25% faster";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing to give: BowItemMixin and CrossbowItemMixin check passiveActive
	}

	private static boolean rapid(ServerPlayer player) {
		Long until = RAPID_UNTIL.get(player.getUUID());
		return until != null && player.level().getServer().getTickCount() < until && Gems.gemOf(player) == Gems.ARCHER_GEM
			&& !GemData.get(player).isDead();
	}

	/** BowItemMixin: the bow pull time the power is worked out from. */
	public static int bowTicks(LivingEntity entity, int timeHeld) {
		if (entity instanceof ServerPlayer player) {
			if (rapid(player)) {
				return 20; // full power
			}
			if (Gems.ARCHER_GEM.passiveActive(player)) {
				return timeHeld * 5 / 4;
			}
		}
		return timeHeld;
	}

	/** CrossbowItemMixin: crossbow charge time in ticks (vanilla 25, Quick Charge -5 per level). */
	public static int crossbowChargeTicks(LivingEntity user, int ticks) {
		if (user instanceof ServerPlayer player && Gems.ARCHER_GEM.passiveActive(player)) {
			return Math.max(0, ticks - QUICK_CHARGE_TICKS);
		}
		return ticks;
	}

	/** Every server tick: crossbow reloads during rapid fire, arrow rain, old rain arrows removed, rapid fire ending. */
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

		Iterator<Rain> rains = RAINS.iterator();
		while (rains.hasNext()) {
			Rain rain = rains.next();
			long age = now - rain.start();
			ServerPlayer owner = server.getPlayerList().getPlayer(rain.owner());
			if (age >= RAIN_TICKS || owner == null) {
				rains.remove();
				continue;
			}
			// spread the 15 arrows evenly over the 40 ticks
			int due = (int) ((age + 1) * RAIN_ARROWS / RAIN_TICKS) - (int) (age * RAIN_ARROWS / RAIN_TICKS);
			for (int i = 0; i < due; i++) {
				double angle = rain.level().getRandom().nextDouble() * 2 * Math.PI;
				double r = Math.sqrt(rain.level().getRandom().nextDouble()) * RAIN_RADIUS;
				Vec3 at = rain.center().add(Math.cos(angle) * r, RAIN_HEIGHT, Math.sin(angle) * r);
				Arrow arrow = new Arrow(rain.level(), at.x, at.y, at.z, new ItemStack(Items.ARROW), null);
				arrow.setOwner(owner);
				arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
				arrow.shoot(0, -1, 0, 1.5F, 1.0F);
				rain.level().addFreshEntity(arrow);
				arrow.addTag(RAIN_TAG); // after adding, so the leftover check on load doesn't remove it right away
				ARROWS.add(new RainArrow(arrow, now + ARROW_LIFE));
			}
		}
		ARROWS.removeIf(rainArrow -> {
			if (now < rainArrow.removeAt() && !rainArrow.arrow().isRemoved()) {
				return false;
			}
			rainArrow.arrow().discard();
			return true;
		});
	}

	/** Removes every rain arrow (server stop). */
	public static void removeAll() {
		ARROWS.forEach(rainArrow -> rainArrow.arrow().discard());
		ARROWS.clear();
		RAINS.clear();
	}
}
