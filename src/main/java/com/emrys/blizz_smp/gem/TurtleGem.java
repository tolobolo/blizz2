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
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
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
 * Secondary (shift + right-click): shield wall for 15 s (user, 2026-12-27; was 3 shields + Resistance I + thorns:
 *   thorns did nothing when nobody chose to hit you): 5 shields circle you and block every hit (melee or projectile,
 *   anything a real shield could block); only an axe hit breaks one, like a real shield (user), so the attacker must
 *   land 5 axe hits while you hit back.
 * Passive (off hand or main hand): +3 hearts of max health (transient MAX_HEALTH modifier).
 */
public class TurtleGem extends Gem {
	private static final int CURSE_SECONDS = 5;
	private static final int SHELL_SECONDS = 15;
	private static final int SHIELDS = 5;
	private static final Identifier HEALTH_ID = BlizzSmp.id("turtle_gem_health");
	private static final AttributeModifier HEALTH = new AttributeModifier(HEALTH_ID, 6.0, AttributeModifier.Operation.ADD_VALUE); // +3 hearts = the speed passive in fights to the death (exchange_duel.py: 81 % vs 82 % against no passive; +5 was 90 %)

	private record Shell(long until, List<Display.ItemDisplay> shields) {
	}

	/** Players with the shell up. In memory; the shields are removed when it ends, on logout and on server stop. */
	private static final Map<UUID, Shell> SHELLS = new HashMap<>();

	public TurtleGem() {
		// target loses 17 blocks (8.5 s) + Resistance III saves 72 damage (36 s); tools/balance/cooldowns.py
		super("turtle_gem", "Turtle Gem", ChatFormatting.DARK_AQUA, 0x2FB59A, CURSE_SECONDS, 7); // 17 blocks lost (8.5) + Resistance III saves ~3 = 12 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	public static void init() {
		// shield wall: a hit from someone else (melee or projectile) that a shield could block breaks one shield instead
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayer player) || source.getEntity() == null || source.getEntity() == player
				|| source.getDirectEntity() == null || source.is(DamageTypeTags.BYPASSES_SHIELD)) {
				return true;
			}
			Shell shell = SHELLS.get(player.getUUID());
			if (shell == null || shell.shields().isEmpty()) {
				return true;
			}
			ServerLevel level = player.level();
			boolean axe = source.getDirectEntity() == source.getEntity() && source.getEntity() instanceof LivingEntity attacker
				&& attacker.getMainHandItem().is(ItemTags.AXES);
			if (!axe) {
				level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
				return false; // blocked; only an axe breaks a shield
			}
			Display.ItemDisplay broken = shell.shields().remove(shell.shields().size() - 1);
			Vec3 at = broken.position();
			broken.discard();
			level.playSound(null, at.x, at.y, at.z, SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 1.0F, 1.0F);
			GemParticles.send(level, new ItemParticleOption(ParticleTypes.ITEM, Items.SHIELD), at.x, at.y, at.z, 12, 0.2, 0.2, 0.2, 0.1);
			if (shell.shields().isEmpty()) {
				SHELLS.remove(player.getUUID());
				player.sendSystemMessage(Component.literal("Your shield wall is broken!").withStyle(ChatFormatting.DARK_AQUA), true);
			} else {
				player.sendSystemMessage(Component.literal(shell.shields().size() + " shields left").withStyle(ChatFormatting.DARK_AQUA), true);
			}
			return false;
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
		return "Shield wall for 15s: blocks every hit, 5 axe hits break it";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return SHELL_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 35; // 15 s wall + 35 = 50, the max cycle (2026-12-31 band: every whole cycle 8-50 s); was 40: blocks 5 hits of up to ~17 (netherite sword crit, Strength II) = 85 damage = 42 hearts: ~42 s by the rule
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		endShell(player);
		List<Display.ItemDisplay> shields = new ArrayList<>();
		for (int i = 0; i < SHIELDS; i++) {
			Display.ItemDisplay shield = Displays.spawn(player.level(), shieldPosition(player, i, SHIELDS), new ItemStack(Items.SHIELD), 0.9F);
			shield.setBillboardConstraints(Display.BillboardConstraints.FIXED);
			shields.add(shield);
		}
		SHELLS.put(player.getUUID(), new Shell((long) player.level().getServer().getTickCount() + SHELL_SECONDS * 20L, shields));
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.ARMOR_EQUIP_TURTLE.value(), SoundSource.PLAYERS, 1.0F, 0.8F);
		player.sendSystemMessage(Component.literal("Shield wall up: 5 shields, 15s").withStyle(ChatFormatting.DARK_AQUA), true);
		return true;
	}

	/** Spot i of n shields in the circle: around the chest, turning quickly. */
	private static Vec3 shieldPosition(ServerPlayer player, int i, int n) {
		double angle = 2 * Math.PI * i / n + player.tickCount * 0.15;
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
				Vec3 pos = shieldPosition(player, i, shell.shields().size());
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
		return "+3 hearts (also in the main hand)";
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
