package com.emrys.blizz_smp.gem;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.world.food.FoodData;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

/**
 * Dark green gem.
 * Primary: summon 2 skeletons for 10 s (bows). Secondary: summon 4 zombies for 15 s, each with a netherite sword with
 * Sharpness V (user: "max damage sword"). Both like the village golem (Minions): they go for whoever hit you or whom
 * you hit, never hurt you or each other, drop nothing; they wear their own head so the sun doesn't burn them.
 * Passive (off hand): hunger drain: every melee hit on a player takes 1/6 of a full saturation bar (20 / 6) away, so
 * 6 hits empty it (user's numbers); with no saturation left, a hit takes 1 food point (half a drumstick) instead.
 * Saturation is what makes natural healing fast, and food 6 or less stops sprinting.
 */
public class UndeadGem extends Gem {
	private static final int SKELETON_SECONDS = 10;
	private static final int ZOMBIE_SECONDS = 15;
	private static final float SATURATION_PER_HIT = 20.0F / 6;

	public UndeadGem() {
		// 2 skeletons x ~7 shots in 10 s x ~4 damage = ~52 damage = 26 hearts
		super("undead_gem", "Undead Gem", ChatFormatting.DARK_GREEN, 0x4F6B3A, SKELETON_SECONDS, 3); // ~5 arrow hits ignoring Protection (~5) < the 10 s effect; minimum 3 s after the effect (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected String primaryDescription() {
		return "Summon 2 skeletons that fight for you, 10s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		for (int i = 0; i < 2; i++) {
			summon(player, EntityTypes.SKELETON, i * Math.PI - Math.PI / 2, Items.BOW, Items.SKELETON_SKULL, SKELETON_SECONDS, false);
		}
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SKELETON_AMBIENT,
			SoundSource.PLAYERS, 1.0F, 0.8F);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Summon 4 zombies with netherite swords, 15s";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return ZOMBIE_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 35; // 15 s + 35 = 50, the max cycle (2026-12-31 band: every whole cycle 8-50 s); was 36: 4 zombies, ~12 hits x 13 ignoring Protection (~4.3) = 51 over the 15 s (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		for (int i = 0; i < 4; i++) {
			summon(player, EntityTypes.ZOMBIE, i * Math.PI / 2, Items.NETHERITE_SWORD, Items.ZOMBIE_HEAD, ZOMBIE_SECONDS, true);
		}
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ZOMBIE_AMBIENT,
			SoundSource.PLAYERS, 1.0F, 0.7F);
		player.sendSystemMessage(Component.literal("Rise!").withStyle(ChatFormatting.DARK_GREEN), true);
		return true;
	}

	/** One minion 2 blocks from the player at the given angle (around the look direction), with weapon and head. */
	private void summon(ServerPlayer player, EntityType<? extends Mob> type, double angle, net.minecraft.world.item.Item weapon,
		net.minecraft.world.item.Item head, int seconds, boolean sharpness) {
		ServerLevel level = player.level();
		Mob mob = type.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (mob == null) {
			return;
		}
		double yaw = Math.toRadians(player.getYRot()) + angle;
		Vec3 pos = player.position().add(-Math.sin(yaw) * 2, 0, Math.cos(yaw) * 2);
		mob.snapTo(pos.x, player.getY(), pos.z, player.getYRot(), 0);
		if (mob instanceof Zombie zombie) {
			zombie.setBaby(false);
		}
		ItemStack weaponStack = new ItemStack(weapon);
		if (sharpness) {
			weaponStack.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 5);
		}
		mob.setItemSlot(EquipmentSlot.MAINHAND, weaponStack);
		mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(head)); // a head item: the sun doesn't set it on fire
		Minions.spawn(mob, player, seconds);
		colorParticles(level, pos.add(0, 1.0, 0), 12, 0.3, 0.6);
		GemParticles.send(level, ParticleTypes.SOUL, pos.x, pos.y + 0.5, pos.z, 6, 0.3, 0.3, 0.3, 0.02);
	}

	public static void init() {
		// passive: melee hits (direct entity = the player, not blocked) drain the target's hunger
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (Allies.allyHit(source, entity)) {
				return; // gems don't work on allies
			}
			if (blocked || !(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player
				|| !(entity instanceof ServerPlayer target) || target == player || !Gems.UNDEAD_GEM.passiveActive(player)) {
				return;
			}
			FoodData food = target.getFoodData();
			if (food.getSaturationLevel() > 0) {
				food.setSaturation(Math.max(0, food.getSaturationLevel() - SATURATION_PER_HIT));
			} else {
				food.setFoodLevel(Math.max(0, food.getFoodLevel() - 1));
			}
		});
	}

	@Override
	protected String passiveDescription() {
		return "Hits drain the enemy's hunger (6 hits = no saturation)";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}
}
