package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.damagesource.DamageSource;

/**
 * Yellow gem. Primary: shadow step (blink behind the one you aim at and hit them with your best sword). Secondary: afterimage, 5 s of 50 % dodge. Passive (off hand): axes swing as fast as swords.
 */
public class SpeedGem extends Gem {
	public SpeedGem() {
		super("speed_gem", "Speed Gem", ChatFormatting.YELLOW, 0xF5D020, 0, 8); // minimum cycle 8 (2026-12-31 band: every whole cycle 8-50 s); was 6: ~5 blocks (2.5) + a sword hit ignoring Protection (3) (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	private static final double STRIKE_RANGE = 8.0;
	private static final double BEHIND = 1.2;
	private static final int AFTERIMAGE_SECONDS = 5;
	private static final float DODGE_CHANCE = 0.5F;

	/** Players with afterimage -> server tick when it ends. In memory. */
	private static final Map<UUID, Long> AFTERIMAGE = new HashMap<>();

	@Override
	protected String primaryDescription() {
		return "Blink behind the one you aim at (8 blocks) and hit them with your best sword";
	}

	/**
	 * Shadow step (user, 2026-12-27; was mark and recall): the player/mob aimed at within 8 blocks (findTarget, not
	 * through walls). You teleport 1.2 blocks behind it (opposite where it looks), facing the same way, and hit it with
	 * the best sword in your hotbar: its damage + your attack damage (Strength, strength passive) + its enchantments
	 * (Sharpness, Smite...), as a normal player attack (armor counts). No sword: a fist hit. Fails (no cooldown) if
	 * there's no room behind the target.
	 */
	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, STRIKE_RANGE);
		if (target == null) {
			return false; // a miss costs nothing
		}
		ServerLevel level = player.level();
		Vec3 back = Vec3.directionFromRotation(0, target.getYRot()).scale(-BEHIND);
		Vec3 to = target.position().add(back);
		if (!level.noCollision(player, player.getBoundingBox().move(to.subtract(player.position())))) {
			player.sendSystemMessage(Component.literal("No room behind them").withStyle(ChatFormatting.GRAY), true);
			return false;
		}
		Vec3 from = player.position().add(0, 1, 0);
		colorParticles(level, from, 15, 0.3, 0.6);
		level.playSound(null, from.x, from.y, from.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.4F);
		player.teleportTo(level, to.x, to.y, to.z, Set.of(), target.getYRot(), 0, false);
		player.resetFallDistance();
		strike(player, target);
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(level, at, 20, 0.4, 0.6);
		GemParticles.send(level, ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 15, 0.4, 0.6, 0.4, 0.05);
		return true;
	}

	/** A hit with the best sword in the hotbar (or the fist), as a normal player attack. */
	private static void strike(ServerPlayer player, LivingEntity target) {
		ServerLevel level = player.level();
		AttributeInstance attack = player.getAttribute(Attributes.ATTACK_DAMAGE);
		double base = attack == null ? 1.0 : attack.getValue(); // the gem in hand adds nothing
		ItemStack best = ItemStack.EMPTY;
		double bestDamage = base;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (!stack.is(ItemTags.SWORDS)) {
				continue;
			}
			double damage = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
				.compute(Attributes.ATTACK_DAMAGE, base, EquipmentSlot.MAINHAND);
			if (damage > bestDamage) {
				best = stack;
				bestDamage = damage;
			}
		}
		DamageSource source = player.damageSources().playerAttack(player);
		float damage = (float) bestDamage;
		if (!best.isEmpty()) {
			damage = EnchantmentHelper.modifyDamage(level, best, target, source, damage);
		}
		final float hit = damage;
		if (GemStrike.run(() -> target.hurtServer(level, source, hit))) { // ignores Protection
			level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.PLAYER_ATTACK_STRONG,
				SoundSource.PLAYERS, 1.0F, 1.0F);
			if (!best.isEmpty()) {
				EnchantmentHelper.doPostAttackEffectsWithItemSource(level, target, source, best); // fire aspect etc.
			}
		}
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Afterimage for 5s: every hit on you has a 50% chance to miss";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return AFTERIMAGE_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 30; // picked by hand: half the hits for 5 s (~4 sword hits saved)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		AFTERIMAGE.put(player.getUUID(), (long) player.level().getServer().getTickCount() + AFTERIMAGE_SECONDS * 20L);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 1.0F, 1.5F);
		player.sendSystemMessage(Component.literal("Afterimage for " + AFTERIMAGE_SECONDS + "s").withStyle(ChatFormatting.YELLOW), true);
		return true;
	}

	/** Every server tick: afterimages end. */
	public static void tickSpeed(MinecraftServer server) {
		long now = server.getTickCount();
		AFTERIMAGE.entrySet().removeIf(entry -> {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			return player == null || now >= entry.getValue() || !player.isAlive() || Gems.gemOf(player) != Gems.SPEED_GEM
				|| GemData.get(player).isDead() || GemData.get(player).isCracked();
		});
	}

	public static void init() {
		// afterimage: every hit from a player/mob/projectile has a 50 % chance to miss
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (entity instanceof ServerPlayer player && AFTERIMAGE.containsKey(player.getUUID()) && source.getEntity() != null
				&& source.getEntity() != player && player.getRandom().nextFloat() < DODGE_CHANCE) {
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_JUMP,
					SoundSource.PLAYERS, 0.8F, 1.8F);
				return false;
			}
			return true;
		});
	}

	@Override
	protected String passiveDescription() {
		return "Axes swing as fast as swords";
	}

	/** Every sword swings 1.6 times a second (attack speed 4 - 2.4). */
	private static final double SWORD_SPEED = 1.6;
	private static final Identifier AXE_SPEED_ID = BlizzSmp.id("speed_gem_axe_speed");

	/**
	 * Axes swing as fast as swords (user's idea, replaced +7 % speed): an ADD_VALUE attack speed modifier of
	 * 1.6 - the axe's own speed (netherite/diamond 1.0, iron 0.9, wood/stone 0.8), only while an axe is in the main
	 * hand; updated when the axe changes. Netherite axe at 1.6/s = a netherite sword with +2 damage (10 vs 8; diamond
	 * 9 vs 7) = the strength passive, about a shield (tools/balance/shield_duel.py), plus every hit disables a raised
	 * shield; axes don't sweep and break cobwebs slowly. The client gets the attribute: its cooldown bar fits.
	 */
	@Override
	protected void passive(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.ATTACK_SPEED);
		if (speed == null) {
			return;
		}
		ItemStack main = player.getMainHandItem();
		double wanted = 0;
		if (main.is(ItemTags.AXES)) {
			double axeSpeed = main.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
				.compute(Attributes.ATTACK_SPEED, speed.getBaseValue(), EquipmentSlot.MAINHAND);
			wanted = Math.max(0, SWORD_SPEED - axeSpeed);
		}
		AttributeModifier current = speed.getModifier(AXE_SPEED_ID);
		if (current != null && current.amount() == wanted) {
			return;
		}
		speed.removeModifier(AXE_SPEED_ID);
		if (wanted > 0) {
			speed.addTransientModifier(new AttributeModifier(AXE_SPEED_ID, wanted, AttributeModifier.Operation.ADD_VALUE));
		}
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.ATTACK_SPEED);
		if (speed != null && speed.getModifier(AXE_SPEED_ID) != null) {
			speed.removeModifier(AXE_SPEED_ID);
		}
	}
}
