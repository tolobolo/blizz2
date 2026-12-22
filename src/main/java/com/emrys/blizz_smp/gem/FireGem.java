package com.emrys.blizz_smp.gem;

import java.util.HashMap;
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
 * Primary: right-click starts charging a fireball (15 s). When charged, right-click again fires it;
 *   then the 60 s cooldown starts. While charging (and until fired) a fire charge hovers over the player's head
 *   and grows; it is only a display entity (no collisions), the real fireball is made when firing.
 *   The fireball explodes like a fully charged TNT minecart (power 11.5, breaks blocks, no fire;
 *   mixin/LargeFireballMixin). Charge state is in memory only.
 * Secondary (off hand): Fire Resistance.
 */
public class FireGem extends Gem {
	/** Marks our fireballs (entity tags are saved with the entity). */
	public static final String FIREBALL_TAG = "blizz_smp_fire_gem";
	/** Marks the hovering fire charge; any found when entities load (after a restart) is a leftover and removed. */
	public static final String ORB_TAG = "blizz_smp_fire_orb";
	/** Fully charged TNT minecart: 4 + 1.5 * max speed 5. */
	public static final float EXPLOSION_POWER = 11.5F;
	private static final int CHARGE_TICKS = 15 * 20;

	/** Player -> server tick when the fireball is charged. */
	private static final Map<UUID, Long> CHARGING = new HashMap<>();
	/** Player -> the fire charge hovering over their head. */
	private static final Map<UUID, Display.ItemDisplay> ORBS = new HashMap<>();

	public FireGem() {
		super("fire_gem", "Fire Gem", ChatFormatting.GOLD, 0xFF8C00, 0, 122); // fireball up to 162 damage = 81 hearts
	}

	@Override
	protected String primaryDescription() {
		return "Charge 15s, right-click again to shoot a huge fireball";
	}

	@Override
	protected String secondaryDescription() {
		return "Fire Resistance";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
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
				player.sendSystemMessage(Component.literal("Fireball charged! Right-click the gem to fire.")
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
	protected void secondary(ServerPlayer player) {
		keepEffect(player, MobEffects.FIRE_RESISTANCE, 0);
	}
}
