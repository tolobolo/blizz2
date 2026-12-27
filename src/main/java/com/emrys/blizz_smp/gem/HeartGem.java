package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/**
 * Pink gem.
 * Primary: steal hearts: the player or mob you aim at (3 blocks, not through walls) has 3 hearts less max health
 *   for 30 s (user: never more than 3 hearts; longer instead, was 2 for 15 s);
 *   you get those 3 hearts (filled) for the same 30 s (the lost hearts are gone, not just empty: they can't be healed back until it ends). A miss does nothing.
 * Secondary (shift + right-click): +10 hearts of max health for 15 s, filled right away (was +5 for 30 s).
 * Passive (off hand or main hand): regeneration, 1 health every 5 s (was: +3 hearts of max health, like the turtle's: they came empty and
 *   are lost when the gem leaves both hands (user, 2026-12-23: no filled hearts).
 */
public class HeartGem extends Gem {
	private static final double PASSIVE_HEALTH = 6.0; // old passive, only still removed in passiveEnd
	private static final int REGEN_TICKS = 100;
	private static final double BOOST_HEALTH = 20.0;
	private static final double STEAL_HEALTH = 6.0;
	private static final int STEAL_SECONDS = 30;
	private static final int BOOST_SECONDS = 15;
	private static final Identifier PASSIVE_ID = BlizzSmp.id("heart_gem_health");
	private static final Identifier BOOST_ID = BlizzSmp.id("heart_gem_boost");
	private static final Identifier STEAL_ID = BlizzSmp.id("heart_gem_steal");
	private static final AttributeModifier PASSIVE = new AttributeModifier(PASSIVE_ID, PASSIVE_HEALTH, AttributeModifier.Operation.ADD_VALUE);
	private static final AttributeModifier BOOST = new AttributeModifier(BOOST_ID, BOOST_HEALTH, AttributeModifier.Operation.ADD_VALUE);
	private static final AttributeModifier STEAL = new AttributeModifier(STEAL_ID, -STEAL_HEALTH, AttributeModifier.Operation.ADD_VALUE);
	private static final Identifier GAIN_ID = BlizzSmp.id("heart_gem_gain");
	private static final AttributeModifier GAIN = new AttributeModifier(GAIN_ID, STEAL_HEALTH, AttributeModifier.Operation.ADD_VALUE);
	/** Players holding stolen hearts -> server tick when they end. In memory. */
	private static final Map<UUID, Long> GAIN_UNTIL = new HashMap<>();

	/** Players with the +10 hearts -> server tick when they end. In memory. */
	private static final Map<UUID, Long> BOOST_UNTIL = new HashMap<>();
	/** Entities with stolen hearts -> server tick when they come back. In memory; the modifier isn't saved either. */
	private static final Map<UUID, Long> STEAL_UNTIL = new HashMap<>();

	public HeartGem() {
		super("heart_gem", "Heart Gem", ChatFormatting.LIGHT_PURPLE, 0xFF5FA8, STEAL_SECONDS, 3); // 6 max health for 30 s; minimum 3 s after the effect (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected String primaryDescription() {
		return "Steal 3 max hearts from the one you aim at for 30s: you get them";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			return false; // a miss costs nothing
		}
		AttributeInstance maxHealth = target.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth == null) {
			return false;
		}
		maxHealth.removeModifier(STEAL_ID);
		maxHealth.addTransientModifier(STEAL);
		target.setHealth(Math.min(target.getHealth(), target.getMaxHealth()));
		long until = player.level().getServer().getTickCount() + STEAL_SECONDS * 20L;
		STEAL_UNTIL.put(target.getUUID(), until);
		// the stolen hearts go to you, filled, for the same 30 s (user)
		AttributeInstance own = player.getAttribute(Attributes.MAX_HEALTH);
		if (own != null) {
			own.removeModifier(GAIN_ID);
			own.addTransientModifier(GAIN);
			player.setHealth(player.getHealth() + (float) STEAL_HEALTH);
			GAIN_UNTIL.put(player.getUUID(), until);
		}
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(player.level(), at, 20, 0.4, 0.6);
		GemParticles.send(player.level(), ParticleTypes.DAMAGE_INDICATOR, at.x, at.y, at.z, 6, 0.3, 0.4, 0.3, 0.1);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
			SoundEvents.PLAYER_HURT_SWEET_BERRY_BUSH, SoundSource.PLAYERS, 1.0F, 0.8F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("3 of your hearts were stolen for 30s").withStyle(ChatFormatting.LIGHT_PURPLE), true);
		}
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "+10 full hearts for 15s";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return BOOST_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 5; // 20 health over a 15 + 5 s cycle = 60 per minute, like the other abilities (cooldown formula 2026-12-27)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth == null) {
			return false;
		}
		maxHealth.removeModifier(BOOST_ID);
		maxHealth.addTransientModifier(BOOST);
		player.setHealth(player.getHealth() + (float) BOOST_HEALTH);
		BOOST_UNTIL.put(player.getUUID(), (long) player.level().getServer().getTickCount() + BOOST_SECONDS * 20L);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6F, 1.6F);
		player.sendSystemMessage(Component.literal("+10 hearts for 15s").withStyle(ChatFormatting.LIGHT_PURPLE), true);
		return true;
	}

	@Override
	protected String passiveDescription() {
		return "Regeneration: 1 health every 5s (also in the main hand)";
	}

	/** Off hand OR main hand, like the turtle gem (user, 2026-12-23). */
	@Override
	public boolean passiveActive(ServerPlayer player) {
		GemData data = GemData.get(player);
		return (is(player.getOffhandItem()) || is(player.getMainHandItem())) && !data.isDead() && !data.isCracked();
	}

	/**
	 * Regeneration: 1 health every 5 s = 0.2/s (half of Regeneration I's 0.4/s), on top of natural healing. Was +3
	 * hearts like the turtle's (user: give it its own). tools/balance/tune.py: combo model 53/47 (20 hp) and 57/43
	 * (40 hp) vs a shield, the simple model a small loss; 0.25/s was already 73/27, 0.3/s 89/11.
	 */
	@Override
	protected void passive(ServerPlayer player) {
		if (player.tickCount % REGEN_TICKS == 0 && player.isAlive() && player.getHealth() < player.getMaxHealth()) {
			player.heal(1.0F);
		}
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth != null && maxHealth.hasModifier(PASSIVE_ID)) {
			maxHealth.removeModifier(PASSIVE_ID);
			player.setHealth(Math.min(player.getHealth(), player.getMaxHealth()));
		}
	}

	/** Every server tick: the +10 hearts end after 15 s, stolen hearts come back after 30 s. */
	public static void tickHearts(MinecraftServer server) {
		long now = server.getTickCount();
		BOOST_UNTIL.entrySet().removeIf(entry -> {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null && now < entry.getValue()) {
				return false;
			}
			if (player != null) {
				AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
				if (maxHealth != null) {
					maxHealth.removeModifier(BOOST_ID);
					player.setHealth(Math.min(player.getHealth(), player.getMaxHealth()));
				}
			}
			return true;
		});
		GAIN_UNTIL.entrySet().removeIf(entry -> {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null && now < entry.getValue()) {
				return false;
			}
			if (player != null) {
				AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
				if (maxHealth != null) {
					maxHealth.removeModifier(GAIN_ID);
					player.setHealth(Math.min(player.getHealth(), player.getMaxHealth()));
				}
			}
			return true;
		});
		Iterator<Map.Entry<UUID, Long>> it = STEAL_UNTIL.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Long> entry = it.next();
			if (entry.getValue() > now) {
				continue;
			}
			it.remove();
			for (ServerLevel level : server.getAllLevels()) {
				Entity entity = level.getEntity(entry.getKey());
				if (entity instanceof LivingEntity living && living.getAttribute(Attributes.MAX_HEALTH) != null) {
					living.getAttribute(Attributes.MAX_HEALTH).removeModifier(STEAL_ID);
				}
			}
		}
	}
}
