package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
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
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Teal gem.
 * Primary: turtle master: the player or mob you aim at (3 blocks, not through walls) gets Slowness IV for 5 s,
 *   and you get Resistance III for 5 s (the turtle master potion, split: the slowness for them, the resistance
 *   for you). A miss does nothing.
 * Secondary (shift + right-click): shell for 15 s: 3 shields circle around you, Resistance I, and everyone who
 *   hits you in melee takes 4 damage back (thorns, damage type minecraft:thorns).
 * Passive (off hand or main hand): +5 hearts of max health (transient MAX_HEALTH modifier).
 */
public class TurtleGem extends Gem {
	private static final int CURSE_SECONDS = 5;
	private static final int SHELL_SECONDS = 15;
	private static final float THORNS = 4.0F;
	private static final int SHIELDS = 3;
	private static final Identifier HEALTH_ID = BlizzSmp.id("turtle_gem_health");
	private static final AttributeModifier HEALTH = new AttributeModifier(HEALTH_ID, 10.0, AttributeModifier.Operation.ADD_VALUE); // was +3 hearts; +5 from tools/balance/tune.py (combo model 45/55 vs shield)

	private record Shell(long until, List<Display.ItemDisplay> shields) {
	}

	/** Players with the shell up. In memory; the shields are removed when it ends, on logout and on server stop. */
	private static final Map<UUID, Shell> SHELLS = new HashMap<>();

	public TurtleGem() {
		// target loses 17 blocks (8.5 s) + Resistance III saves 72 damage (36 s); tools/balance/cooldowns.py
		super("turtle_gem", "Turtle Gem", ChatFormatting.DARK_AQUA, 0x2FB59A, CURSE_SECONDS, 44);
	}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (blocked || !(entity instanceof ServerPlayer player) || !SHELLS.containsKey(player.getUUID())
				|| source.is(DamageTypes.THORNS)) {
				return;
			}
			// melee only: the attacker itself hit (not an arrow or other projectile)
			if (source.getEntity() instanceof LivingEntity attacker && source.getDirectEntity() == attacker
				&& attacker != player && attacker.isAlive()) {
				attacker.hurtServer(player.level(), player.damageSources().thorns(player), THORNS);
			}
		});
	}

	@Override
	protected String primaryDescription() {
		return "Slowness IV on the one you aim at, Resistance III for you, 5s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			return false; // a miss costs nothing
		}
		target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, CURSE_SECONDS * 20, 3), player);
		giveEffect(player, MobEffects.RESISTANCE, CURSE_SECONDS, 2);
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(player.level(), at, 20, 0.4, 0.6);
		GemParticles.send(player.level(), ParticleTypes.WAX_ON, at.x, at.y, at.z, 8, 0.4, 0.6, 0.4, 0.0);
		colorParticles(player.level(), player.position().add(0, 1.0, 0), 12, 0.4, 0.6);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.ARMOR_EQUIP_TURTLE.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
			SoundEvents.TURTLE_HURT, SoundSource.PLAYERS, 1.0F, 0.7F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("You feel slow as a turtle...").withStyle(ChatFormatting.DARK_AQUA), true);
		}
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Shell for 15s: circling shields, Resistance I, melee attackers take 2 hearts back";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return SHELL_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 84; // 24 sword hits x 4 thorns + Resistance I saves 72 = 168 damage (tools/balance/cooldowns.py)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		endShell(player);
		giveEffect(player, MobEffects.RESISTANCE, SHELL_SECONDS, 0);
		List<Display.ItemDisplay> shields = new ArrayList<>();
		for (int i = 0; i < SHIELDS; i++) {
			Display.ItemDisplay shield = Displays.spawn(player.level(), shieldPosition(player, i), new ItemStack(Items.SHIELD), 0.9F);
			shield.setBillboardConstraints(Display.BillboardConstraints.FIXED);
			shields.add(shield);
		}
		SHELLS.put(player.getUUID(), new Shell((long) player.level().getServer().getTickCount() + SHELL_SECONDS * 20L, shields));
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.ARMOR_EQUIP_TURTLE.value(), SoundSource.PLAYERS, 1.0F, 0.8F);
		player.sendSystemMessage(Component.literal("Shell up for 15s").withStyle(ChatFormatting.DARK_AQUA), true);
		return true;
	}

	/** Spot i of the shield circle: around the chest, turning quickly. */
	private static Vec3 shieldPosition(ServerPlayer player, int i) {
		double angle = 2 * Math.PI * i / SHIELDS + player.tickCount * 0.15;
		return player.position().add(Math.cos(angle) * 1.1, 0.9, Math.sin(angle) * 1.1);
	}

	/** Every server tick: shields follow their player and face outward; the shell ends after 15 s. */
	public static void tickShells(MinecraftServer server) {
		long now = server.getTickCount();
		Iterator<Map.Entry<UUID, Shell>> it = SHELLS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Shell> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			Shell shell = entry.getValue();
			boolean keep = player != null && now < shell.until() && player.isAlive()
				&& Gems.gemOf(player) == Gems.TURTLE_GEM && !GemData.get(player).isDead();
			if (!keep) {
				shell.shields().forEach(Display.ItemDisplay::discard);
				it.remove();
				if (player != null) {
					player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
						SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 0.6F, 1.2F);
				}
				continue;
			}
			ServerLevel level = player.level();
			for (int i = 0; i < shell.shields().size(); i++) {
				Display.ItemDisplay shield = shell.shields().get(i);
				Vec3 pos = shieldPosition(player, i);
				if (shield.isRemoved() || shield.level() != level) {
					shield.discard();
					shield = Displays.spawn(level, pos, new ItemStack(Items.SHIELD), 0.9F);
					shield.setBillboardConstraints(Display.BillboardConstraints.FIXED);
					shell.shields().set(i, shield);
				}
				Vec3 out = pos.subtract(player.position()).multiply(1, 0, 1);
				shield.snapTo(pos.x, pos.y, pos.z, VoidDagger.yawOf(out), 0.0F);
			}
		}
	}

	private static void endShell(ServerPlayer player) {
		Shell shell = SHELLS.remove(player.getUUID());
		if (shell != null) {
			shell.shields().forEach(Display.ItemDisplay::discard);
		}
	}

	/** Removes every shell's shields (server stop). */
	public static void removeAll() {
		SHELLS.values().forEach(shell -> shell.shields().forEach(Display.ItemDisplay::discard));
		SHELLS.clear();
	}

	@Override
	protected String passiveDescription() {
		return "+5 hearts (also in the main hand)";
	}

	/**
	 * Off hand OR main hand (user, 2026-12-23): swapping the gem to the main hand to use an ability took the
	 * 3 hearts away, and healing them back wasn't worth it.
	 */
	@Override
	public boolean passiveActive(ServerPlayer player) {
		GemData data = GemData.get(player);
		return (is(player.getOffhandItem()) || is(player.getMainHandItem())) && !data.isDead() && !data.isCracked();
	}

	@Override
	protected void passive(ServerPlayer player) {
		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth != null && !maxHealth.hasModifier(HEALTH_ID)) {
			maxHealth.addTransientModifier(HEALTH);
		}
	}

	@Override
	protected void passiveEnd(ServerPlayer player) {
		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth != null && maxHealth.hasModifier(HEALTH_ID)) {
			maxHealth.removeModifier(HEALTH_ID);
			player.setHealth(Math.min(player.getHealth(), player.getMaxHealth()));
		}
	}
}
