package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Purple gem (was called the shadow gem before the black shadow gem was made).
 * Primary: first right-click: 5 arrows appear and circle around the player (display entities, show only).
 *   Every next right-click shoots one of them to where the player looks; the cooldown starts after the 5th.
 *   The arrows stay until shot (lost if the gem changes, dies, or the player logs out / server restarts).
 *   Each does 6 damage (a full bow shot) that ignores armor and the hit-immunity time, so all 5 count
 *   (damage type blizz_smp:gem_arrow from the mod's data pack; hit handled in mixin/AbstractArrowMixin).
 *   The arrows can't be picked up.
 * Secondary (off hand): ender pearl master: your ender pearls don't hurt you (mixin/ThrownEnderpearlMixin)
 *   and their cooldown is half as long, 0.5 s instead of 1 s (mixin/UseCooldownMixin).
 */
public class VoidGem extends Gem {
	public static final String ARROW_TAG = "blizz_smp_gem_arrow";
	public static final float ARROW_DAMAGE = 6.0F;
	public static final ResourceKey<DamageType> GEM_ARROW = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("gem_arrow"));
	private static final int ARROWS = 5;
	private static final double RANGE = 64.0;

	public VoidGem() {
		super("void_gem", "Void Gem", ChatFormatting.DARK_PURPLE, 0x9B30FF, 0, 23); // 5 arrows x 6 = 30 dmg through armor = 15 hearts
	}

	@Override
	protected String primaryDescription() {
		return "5 circling arrows; each click shoots one (ignores armor)";
	}

	@Override
	protected String secondaryDescription() {
		return "Ender pearls don't hurt you, half pearl cooldown";
	}

	/** Player -> arrows circling them, not shot yet. In memory only. */
	private static final Map<UUID, List<Display.ItemDisplay>> LOADED = new HashMap<>();

	@Override
	protected boolean primary(ServerPlayer player) {
		List<Display.ItemDisplay> loaded = LOADED.get(player.getUUID());
		if (loaded == null || loaded.isEmpty()) {
			loaded = new ArrayList<>();
			for (int i = 0; i < ARROWS; i++) {
				loaded.add(Displays.spawn(player.level(), ringPosition(player, i, ARROWS), new ItemStack(Items.ARROW), 0.8F));
			}
			LOADED.put(player.getUUID(), loaded);
			player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
			player.sendSystemMessage(Component.literal("5 arrows ready - right-click to shoot one").withStyle(ChatFormatting.DARK_PURPLE), true);
			return false;
		}
		Display.ItemDisplay next = loaded.removeLast();
		Vec3 from = next.position();
		next.discard();
		shoot(player, from);
		if (loaded.isEmpty()) {
			LOADED.remove(player.getUUID());
			return true; // last arrow: cooldown starts now
		}
		player.sendSystemMessage(Component.literal(loaded.size() + " arrows left").withStyle(ChatFormatting.DARK_PURPLE), true);
		return false;
	}

	private static void shoot(ServerPlayer player, Vec3 from) {
		Vec3 eye = player.getEyePosition();
		Vec3 aim = player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(RANGE)),
			ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
		Arrow arrow = new Arrow(player.level(), player, new ItemStack(Items.ARROW), null);
		arrow.setPos(from.x, from.y, from.z);
		arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
		Vec3 dir = aim.subtract(from);
		arrow.shoot(dir.x, dir.y, dir.z, 3.0F, 0.0F);
		arrow.addTag(ARROW_TAG);
		player.level().addFreshEntity(arrow);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1.0F, 1.0F);
	}

	/** Spot i of n on a slowly turning circle around the player, at shoulder height. */
	private static Vec3 ringPosition(ServerPlayer player, int i, int n) {
		double angle = 2 * Math.PI * i / n + player.tickCount * 0.08;
		return player.position().add(Math.cos(angle) * 1.3, 1.4, Math.sin(angle) * 1.3);
	}

	/** Every server tick: keep the circling arrows around their player; remove them if the gem is gone or dead. */
	public static void tickArrows(MinecraftServer server) {
		Iterator<Map.Entry<UUID, List<Display.ItemDisplay>>> it = LOADED.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, List<Display.ItemDisplay>> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			List<Display.ItemDisplay> arrows = entry.getValue();
			boolean keep = player != null && Gems.gemOf(player) == Gems.VOID_GEM && !GemData.get(player).isDead();
			if (!keep) {
				arrows.forEach(Display.ItemDisplay::discard);
				it.remove();
				continue;
			}
			for (int i = 0; i < arrows.size(); i++) {
				Display.ItemDisplay arrow = arrows.get(i);
				Vec3 pos = ringPosition(player, i, arrows.size());
				if (arrow.isRemoved() || arrow.level() != player.level()) {
					arrow.discard();
					arrow = Displays.spawn(player.level(), pos, new ItemStack(Items.ARROW), 0.8F);
					arrows.set(i, arrow);
				}
				arrow.setPos(pos.x, pos.y, pos.z);
				if (player.tickCount % 4 == 0) {
					Gems.VOID_GEM.colorParticles(player.level(), pos, 1, 0.05, 0.05);
					GemParticles.send(player.level(), ParticleTypes.WITCH, pos.x, pos.y, pos.z, 1, 0.1, 0.1, 0.1, 0.0);
				}
			}
		}
	}

	/** Damage source for a gem arrow: ignores armor and hit-immunity, death message like a normal arrow. */
	public static DamageSource arrowDamage(Entity arrow, Entity owner) {
		return new DamageSource(arrow.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(GEM_ARROW), arrow, owner);
	}

	@Override
	protected void secondary(ServerPlayer player) {
		// nothing to do every tick: the mixins check secondaryActive when a pearl is thrown / lands
	}
}
