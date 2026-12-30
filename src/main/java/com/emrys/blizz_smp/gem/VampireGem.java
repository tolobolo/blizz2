package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.phys.Vec3;

/**
 * Dark red gem.
 * Primary: vampire feast: the player or mob you hit (left-click within reach) loses 3 hearts, through armor AND
 *   Protection (damage type blizz_smp:vampire_feast), and you heal 3 hearts at once (was Regeneration III 4 s).
 *   A miss does nothing.
 * Secondary (shift + right-click): bat form for 5 s: you can fly (like creative flight, so vanilla clients can do
 *   it), you are invisible with a bat flying with you, Speed II, and your max health is 3 hearts while it lasts.
 *   Afterwards you just fall (user, 2026-12-29: no Slow Falling any more); fall damage counts from where the flight ended.
 * Passive (off hand): lifesteal: your melee hits heal you for 10 % of the damage they really did (after armor), and
 * a combo (2 hits in a row on the same target, at most 2 s apart, without it hitting you in between) heals 1 more.
 */
public class VampireGem extends Gem {
	public static final ResourceKey<DamageType> FEAST = ResourceKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("vampire_feast"));
	public static final String BAT_TAG = "blizz_smp_bat";
	/** User: 25 % was too good (a Strength II crit attacker must still win), so 10 %; then 15 % = exactly a shield (tools/balance/shield_duel.py: ties in all 4 fights). */
	/**
	 * 10 % + combo heal 1: tools/balance/exchange_duel.py, measured against the speed passive (user, 2026-12-27):
	 * +0.47 / +1.34 health per exchange of 3-5 / 6-8 hits, speed +0.76 / +1.29. Lifesteal alone is tiny in short
	 * exchanges (30 % felt insane to the user; 8 % felt good in a real fight).
	 */
	private static final float LIFESTEAL = 0.10F;
	private static final float COMBO_HEAL = 1.0F;
	private static final int COMBO_GAP_TICKS = 40;
	private record Combo(UUID target, int hits, long last) {
	}
	private static final Map<UUID, Combo> COMBOS = new HashMap<>();
	private static final float FEAST_DAMAGE = 6.0F;
	private static final int BAT_SECONDS = 5;
	private static final double BAT_MAX_HEALTH = 6.0;
	private static final Identifier BAT_HEALTH_ID = BlizzSmp.id("vampire_bat_health");

	private record BatForm(long until, Bat bat) {
	}

	/** Players in bat form. In memory; ended on logout and server stop so nobody keeps the flight. */
	private static final Map<UUID, BatForm> BATS = new HashMap<>();

	public VampireGem() {
		// feast: 6 damage + 6 healing = 6 hearts x 1 s by the rule; 10 s kept (the old 4 s regeneration + 6 s), since
		// the heal is now instant and the damage ignores Protection
		super("vampire_gem", "Vampire Gem", ChatFormatting.DARK_RED, 0x8B0A1A, 0, 12); // 6 true damage + 6 healing = 12 (evened out 2026-12-27: ~1 damage/healing per second of the whole cycle vs a diamond Prot IV kit)
	}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (Allies.allyHit(source, entity)) {
				return; // gems don't work on allies
			}
			if (damageTaken > 0 && source.getEntity() instanceof ServerPlayer player && source.getDirectEntity() == player
				&& entity != player && Gems.VAMPIRE_GEM.passiveActive(player)) {
				player.heal(damageTaken * LIFESTEAL);
				long now = player.level().getServer().getTickCount();
				Combo combo = COMBOS.get(player.getUUID());
				boolean second = combo != null && combo.hits() == 1 && combo.target().equals(entity.getUUID())
					&& now - combo.last() <= COMBO_GAP_TICKS;
				if (second) {
					player.heal(COMBO_HEAL);
				}
				COMBOS.put(player.getUUID(), new Combo(entity.getUUID(), second ? 0 : 1, now));
			}
			// the combo target hit back: the combo is broken
			if (entity instanceof ServerPlayer hurt && source.getEntity() != null) {
				Combo combo = COMBOS.get(hurt.getUUID());
				if (combo != null && combo.target().equals(source.getEntity().getUUID())) {
					COMBOS.remove(hurt.getUUID());
				}
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> endBatForm(handler.player));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (UUID uuid : Map.copyOf(BATS).keySet()) {
				ServerPlayer player = server.getPlayerList().getPlayer(uuid);
				if (player != null) {
					endBatForm(player);
				}
			}
		});
	}

	@Override
	protected String primaryDescription() {
		return "Vampire feast: the one you hit loses 3 hearts (through armor), you heal 3 hearts";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, player.entityInteractionRange());
		if (target == null) {
			return false; // a miss costs nothing
		}
		ServerLevel level = player.level();
		DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(FEAST), player, player);
		if (!target.hurtServer(level, source, FEAST_DAMAGE)) {
			return false; // couldn't be hurt (creative, invulnerable...)
		}
		player.heal(FEAST_DAMAGE);
		Vec3 at = target.position().add(0, target.getBbHeight() * 0.7, 0);
		colorParticles(level, at, 15, 0.3, 0.3);
		GemParticles.send(level, ParticleTypes.DAMAGE_INDICATOR, at.x, at.y, at.z, 6, 0.3, 0.3, 0.3, 0.1);
		level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.GENERIC_DRINK.value(), SoundSource.PLAYERS, 1.0F, 0.6F);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "Bat form: fly for 5s, but only 3 hearts of health while it lasts";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return BAT_SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 20; // ~50 blocks flown typically = 25 (formula 2026-12-27: whole cycle (effect + cooldown) = typical value vs diamond + Prot IV, 1 point = 1 s)
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		if (BATS.containsKey(player.getUUID())) {
			return false;
		}
		ServerLevel level = player.level();
		Bat bat = EntityTypes.BAT.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (bat == null) {
			return false;
		}
		bat.setNoAi(true);
		bat.setSilent(true);
		bat.setPermanentlyInvulnerable(true);
		bat.setResting(false);
		bat.setPos(player.getX(), player.getY() + 1.0, player.getZ());
		level.addFreshEntity(bat);
		bat.addTag(BAT_TAG); // after adding, so the leftover check on load doesn't remove it right away
		BATS.put(player.getUUID(), new BatForm(level.getServer().getTickCount() + BAT_SECONDS * 20L, bat));

		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth != null) {
			maxHealth.removeModifier(BAT_HEALTH_ID);
			double cut = Math.min(0.0, BAT_MAX_HEALTH - maxHealth.getValue());
			maxHealth.addTransientModifier(new AttributeModifier(BAT_HEALTH_ID, cut, AttributeModifier.Operation.ADD_VALUE));
			player.setHealth(Math.min(player.getHealth(), player.getMaxHealth()));
		}
		player.getAbilities().mayfly = true;
		player.getAbilities().flying = true;
		player.onUpdateAbilities();
		player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, BAT_SECONDS * 20, 0, false, false, true));
		player.addEffect(new MobEffectInstance(MobEffects.SPEED, BAT_SECONDS * 20, 1, false, false, true));
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BAT_TAKEOFF, SoundSource.PLAYERS, 1.0F, 1.0F);
		colorParticles(level, player.position().add(0, 1.0, 0), 25, 0.5, 0.8);
		player.sendSystemMessage(Component.literal("Bat form! Fly for 5s - only 3 hearts").withStyle(ChatFormatting.DARK_RED), true);
		return true;
	}

	/** Every server tick: the bat follows its player; bat form ends after 5 s, on death or when the gem changes. */
	public static void tickBats(MinecraftServer server) {
		long now = server.getTickCount();
		Iterator<Map.Entry<UUID, BatForm>> it = BATS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, BatForm> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			BatForm form = entry.getValue();
			if (player == null) {
				form.bat().discard();
				it.remove();
				continue;
			}
			boolean keep = now < form.until() && player.isAlive() && Gems.gemOf(player) == Gems.VAMPIRE_GEM
				&& !GemData.get(player).isDead() && player.level() == form.bat().level() && !form.bat().isRemoved();
			if (!keep) {
				it.remove();
				finish(player, form);
				continue;
			}
			form.bat().snapTo(player.getX(), player.getY() + 1.0, player.getZ(), player.getYRot(), 0.0F);
			if ((form.until() - now) % 20 == 0) {
				player.sendSystemMessage(Component.literal("Bat form: " + (form.until() - now) / 20 + "s")
					.withStyle(ChatFormatting.DARK_RED), true);
			}
		}
	}

	/** Ends bat form right away (logout, server stop). */
	private static void endBatForm(ServerPlayer player) {
		BatForm form = BATS.remove(player.getUUID());
		if (form != null) {
			finish(player, form);
		}
	}

	private static void finish(ServerPlayer player, BatForm form) {
		form.bat().discard();
		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
		if (maxHealth != null) {
			maxHealth.removeModifier(BAT_HEALTH_ID);
		}
		if (!player.isCreative() && !player.isSpectator()) {
			player.getAbilities().mayfly = false;
			player.getAbilities().flying = false;
			player.onUpdateAbilities();
		}
		player.removeEffect(MobEffects.INVISIBILITY);
		player.removeEffect(MobEffects.SPEED);
		player.resetFallDistance();
		if (player.isAlive()) {
			player.sendSystemMessage(Component.literal("Bat form over").withStyle(ChatFormatting.GRAY), true);
		}
	}

	@Override
	protected String passiveDescription() {
		return "Lifesteal 10%, 2 hits in a row heal half a heart more";
	}

	@Override
	protected void passive(ServerPlayer player) {
		// nothing every tick: the AFTER_DAMAGE listener in init() checks passiveActive
	}
}
