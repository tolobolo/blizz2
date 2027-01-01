package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.UseCooldown;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Base class for every gem type. A gem is a vanilla item (see CustomItems); this class is its behaviour.
 *
 * - Primary (the attack): LEFT-click with the gem in the MAIN hand (mixin/ServerGamePacketListenerImplMixin: the
 *   client sends a "punch" packet for every left-click, on air, mobs or blocks). Then the gem goes on cooldown
 *   (right away, or later if the ability says so, like the strength gem's super attack). Shown on the item.
 * - Secondary (the defence): SHIFT + right-click with the gem in the main hand. Own cooldown (action bar only).
 *   Optional: gems without one say "none yet".
 * - Passive: active all the time, but ONLY while the gem is in the off hand (GemKeeper ticks it).
 * - A dead gem (0 lives) does nothing; a cracked gem (1-2 lives) only has its primary (no secondary, no passive) (see Lives for how lives change).
 *
 * Lives are stored on the player (see GemData), not on the item, so they survive switching gem type.
 */
public abstract class Gem {
	/** Item id inside custom_data, e.g. "strength_gem". Also the texture name. */
	private final String id;
	/** Shown name, e.g. "Strength Gem". */
	private final String name;
	private final ChatFormatting color;
	/** RGB colour for this gem's particles, e.g. 0xFF3030. */
	private final int particleColor;
	/** Seconds the primary's effect lasts (0 = instant). */
	private final int effectSeconds;
	/** Seconds of cooldown AFTER the effect is over. */
	private final int cooldownSeconds;

	/**
	 * Cooldown rule (see CLAUDE.md "Cooldowns"): 1.5 s per heart of the most damage the primary can add,
	 * 0.75 s per block of movement it gives or takes away. The cooldown counts from when the effect is over:
	 * the item cooldown is set to effect + cooldown when the ability is used, so it can't be reused meanwhile.
	 */
	protected Gem(String id, String name, ChatFormatting color, int particleColor, int effectSeconds, int cooldownSeconds) {
		this.id = id;
		this.name = name;
		this.color = color;
		this.particleColor = particleColor;
		this.effectSeconds = effectSeconds;
		this.cooldownSeconds = cooldownSeconds;
	}

	/**
	 * Runs when the player left-clicks with the gem and it is not on cooldown.
	 *
	 * @return true to start the cooldown now; false if the ability starts it itself later (with startCooldown)
	 */
	protected abstract boolean primary(ServerPlayer player);

	/**
	 * Runs on every left-click before the primary, even while the primary is on cooldown. Return true if the click
	 * was used up (then the primary doesn't run). Void gem: throws a dagger its secondary summoned.
	 */
	protected boolean leftClickFirst(ServerPlayer player) {
		return false;
	}

	/** False for a gem whose primary isn't made yet: left-click does nothing, the tooltip says "none yet". */
	protected boolean hasPrimary() {
		return true;
	}

	/** Short text for the tooltip: what the primary does. */
	protected abstract String primaryDescription();

	/** True if this gem has a secondary (shift + right-click). */
	protected boolean hasSecondary() {
		return false;
	}

	/**
	 * Runs on shift + right-click when the secondary is not on cooldown.
	 *
	 * @return true to start the secondary cooldown; false if nothing happened (no cooldown)
	 */
	protected boolean secondary(ServerPlayer player) {
		return false;
	}

	/** Short text for the tooltip: what the secondary does. */
	protected String secondaryDescription() {
		return "none yet";
	}

	/** Seconds the secondary's effect lasts (the cooldown counts from its end, like the primary). */
	protected int secondaryEffectSeconds() {
		return 0;
	}

	/** Seconds of secondary cooldown after its effect is over. */
	protected int secondaryCooldownSeconds() {
		return 0;
	}

	/** Short text for the tooltip: what the passive does. */
	protected abstract String passiveDescription();

	/** Runs every tick while the gem is in the player's off hand (and alive). */
	protected abstract void passive(ServerPlayer player);

	/**
	 * Runs every tick while this gem's passive is NOT active (not in the off hand, dead, or another gem type).
	 * Only needed for secondaries that don't wear off by themselves, like attribute modifiers.
	 */
	protected void passiveEnd(ServerPlayer player) {
	}

	public String id() {
		return id;
	}

	/** Value saved in GemData, e.g. "blizz_smp:strength_gem". */
	public String dataId() {
		return BlizzSmp.id(id).toString();
	}

	public Component displayName() {
		return Component.literal(name).withStyle(style -> style.withColor(color).withItalic(false));
	}

	/** Cooldown group: only this gem type shows the cooldown, not other echo shards. */
	protected Identifier cooldownGroup() {
		return BlizzSmp.id(id);
	}

	public boolean is(ItemStack stack) {
		return CustomItems.is(stack, id);
	}

	/** True if this gem's passive should be on for the player right now. */
	public boolean passiveActive(ServerPlayer player) {
		GemData data = GemData.get(player);
		return is(player.getOffhandItem()) && !data.isDead() && !data.isCracked(); // cracked: primary only
	}

	/** Left-click with this gem in the main hand (from mixin/ServerGamePacketListenerImplMixin): the primary. */
	public void attack(ServerPlayer player, ItemStack stack) {
		if (IceGem.inIceBlock(player)) {
			return; // frozen in an ice cube: no abilities
		}
		if (leftClickFirst(player)) {
			return;
		}
		if (!hasPrimary() || player.getCooldowns().isOnCooldown(stack)) {
			return;
		}
		if (GemData.get(player).isDead()) {
			player.sendSystemMessage(Component.literal("Your gem is dead.").withStyle(ChatFormatting.GRAY), true);
			return;
		}
		if (primary(player)) {
			startCooldown(player);
		}
	}

	/**
	 * Right-click with this gem (UseItemCallback). Only shift + right-click in the main hand does something:
	 * the secondary. CONSUME = no arm swing.
	 */
	public InteractionResult use(ServerPlayer player, ItemStack stack, boolean mainHand) {
		if (!mainHand || !player.isShiftKeyDown()) {
			return InteractionResult.PASS;
		}
		if (IceGem.inIceBlock(player)) {
			return InteractionResult.FAIL; // frozen in an ice cube: no abilities
		}
		if (!hasSecondary()) {
			player.sendSystemMessage(Component.literal(name + " has no secondary yet.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.CONSUME;
		}
		if (GemData.get(player).isCracked()) {
			player.sendSystemMessage(Component.literal("Your gem is cracked: only the primary works until it has 3 lives.")
				.withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.CONSUME;
		}
		Long ready = secondaryReadyAt.get(player.getUUID());
		if (ready != null && player.level().getServer().getTickCount() < ready) {
			return InteractionResult.CONSUME;
		}
		if (GemData.get(player).isDead()) {
			player.sendSystemMessage(Component.literal("Your gem is dead.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.CONSUME;
		}
		if (secondary(player)) {
			int ticks = secondaryEffectSeconds() * 20 + scaled(secondaryCooldownSeconds() * 20);
			secondaryReadyAt.put(player.getUUID(), (long) player.level().getServer().getTickCount() + ticks);
		}
		return InteractionResult.CONSUME;
	}

	/** Cooldowns are multiplied by this (only the cooldown part, not the effect); set by blizz_events' blood moon
	 *  through api/BlizzSmpApi. 1 = normal. In memory. */
	public static double cooldownMultiplier = 1.0;

	/** Cooldown ticks after the multiplier (at least 1). */
	public static int scaled(int ticks) {
		return Math.max(1, (int) Math.round(ticks * cooldownMultiplier));
	}

	/** Server tick when each player's secondary cooldown ends. */
	private final Map<UUID, Long> secondaryReadyAt = new HashMap<>();

	/**
	 * Starts the secondary cooldown now, for a secondary that returned false and ends later (strength's hit, shadow's
	 * invisibility). Its effect is over by then, so only secondaryCooldownSeconds is counted.
	 */
	public void startSecondaryCooldown(ServerPlayer player) {
		int ticks = scaled(secondaryCooldownSeconds() * 20);
		secondaryReadyAt.put(player.getUUID(), (long) player.level().getServer().getTickCount() + ticks);
	}

	/** Server tick when each player's cooldown for this gem ends (for the "ready" puff). */
	private final Map<UUID, Long> readyAt = new HashMap<>();

	/** Puts this gem's primary on cooldown for the player. */
	public void startCooldown(ServerPlayer player) {
		int ticks = effectSeconds * 20 + scaled(cooldownSeconds * 20);
		player.getCooldowns().addCooldown(cooldownGroup(), ticks);
		readyAt.put(player.getUUID(), (long) player.level().getServer().getTickCount() + ticks);
	}

	/**
	 * Called by GemKeeper every tick: while the primary/secondary is on cooldown, the seconds left in the action bar
	 * (the text line above the hotbar), once a second; when one is ready again, "ready!" and a small puff in the
	 * gem's colour. No text while a gem cycler reroll runs (that has its own countdown there).
	 */
	public void tickReady(ServerPlayer player, long now) {
		UUID uuid = player.getUUID();
		boolean mine = Gems.gemOf(player) == this;
		boolean showText = mine && !GemData.get(player).isRerolling();
		java.util.Map<String, Long> running = new java.util.LinkedHashMap<>();
		List<String> nowReady = new java.util.ArrayList<>();
		boolean puff = false;
		Long primaryAt = readyAt.get(uuid);
		if (primaryAt != null) {
			if (now >= primaryAt) {
				readyAt.remove(uuid);
				nowReady.add("primary");
				puff = true;
			} else {
				running.put("primary", primaryAt);
			}
		}
		Long secondaryAt = secondaryReadyAt.get(uuid);
		if (secondaryAt != null) {
			if (now >= secondaryAt) {
				secondaryReadyAt.remove(uuid);
				nowReady.add("secondary");
				puff = true;
			} else {
				running.put("secondary", secondaryAt);
			}
		}
		java.util.Set<String> waiting = extraWaiting.computeIfAbsent(uuid, k -> new java.util.HashSet<>());
		for (java.util.Map.Entry<String, Long> timer : (mine ? extraTimers(player) : java.util.Map.<String, Long>of()).entrySet()) {
			if (now < timer.getValue()) {
				running.put(timerLabel(player, timer.getKey()), timer.getValue());
				waiting.add(timer.getKey());
			} else if (waiting.remove(timer.getKey())) {
				nowReady.add(timerLabel(player, timer.getKey())); // passive timers: text only, no puff (passives stay invisible)
			}
		}
		if (puff && mine) {
			colorParticles(player.level(), player.position().add(0, 1.0, 0), 25, 0.5, 0.6);
		}
		if (!showText) {
			return;
		}
		if (!nowReady.isEmpty()) {
			player.sendSystemMessage(Component.literal(name + ": " + String.join(" and ", nowReady) + " ready!").withStyle(color), true);
		} else if (!running.isEmpty() && now % 20 == 0) {
			List<String> parts = new java.util.ArrayList<>();
			running.forEach((label, at) -> parts.add(label + " " + (at - now + 19) / 20 + "s"));
			player.sendSystemMessage(Component.literal(name + ": " + String.join(", ", parts)).withStyle(color), true);
		}
	}

	/** Player -> extra timers that were running last tick (to say "ready!" once). */
	private final Map<UUID, java.util.Set<String>> extraWaiting = new HashMap<>();

	/**
	 * Extra countdowns to show in the cooldown line, e.g. a passive's own timer: label -> server tick when ready.
	 * Ticks in the past are fine (they just aren't shown).
	 */
	protected Map<String, Long> extraTimers(ServerPlayer player) {
		return Map.of();
	}

	/**
	 * Shown text for an extraTimers key (the key must stay the same while the timer runs, or "ready!" never shows;
	 * e.g. charges: key "dash", label "dash (2/3)").
	 */
	protected String timerLabel(ServerPlayer player, String key) {
		return key;
	}

	/**
	 * Particles in this gem's colour (potion-swirl particles, "entity_effect"), seen by everyone nearby.
	 * Not dust: PvP texture packs often make the generic/flame particle textures invisible (see GemParticles).
	 */
	public void colorParticles(ServerLevel level, Vec3 pos, int count, double spreadXZ, double spreadY) {
		GemParticles.send(level, ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF000000 | particleColor),
			pos.x, pos.y, pos.z, count, spreadXZ, spreadY, spreadXZ, 0.0);
	}

	/**
	 * Runs every tick for the player whose gem this is: particles that show the primary is active.
	 * Only for the primary (secondaries show nothing on purpose).
	 */
	protected void tickActive(ServerPlayer player, long now) {
	}

	/** Called by GemKeeper every tick for every gem type. */
	public void tickPassive(ServerPlayer player) {
		if (passiveActive(player)) {
			passive(player);
		} else {
			passiveEnd(player);
		}
	}

	/** A new gem item of this type. */
	public ItemStack createStack(int lives) {
		ItemStack stack = CustomItems.create(id, displayName(), 1);
		updateDisplay(stack, lives);
		return stack;
	}

	/** Texture stage, tooltip (powers, cooldown, lives), name and cooldown group. Cheap if nothing changed. */
	public void updateDisplay(ItemStack stack, int lives) {
		CustomItems.setModel(stack, List.of(id, GemData.stage(lives)));
		UseCooldown cooldown = new UseCooldown(1.0F, Optional.of(cooldownGroup()));
		if (!cooldown.equals(stack.get(DataComponents.USE_COOLDOWN))) {
			stack.set(DataComponents.USE_COOLDOWN, cooldown);
		}
		CustomItems.setLore(stack, List.of(
			Component.literal("Primary (left-click): ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(hasPrimary() ? primaryDescription() : "none yet").withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Secondary (shift + right-click): ").withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal(secondaryDescription()).withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Passive (off hand): ").withStyle(ChatFormatting.AQUA)
				.append(Component.literal(passiveDescription()).withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Cooldown: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(String.join(", ", java.util.stream.Stream.of(
						hasPrimary() ? "primary " + cooldownText(effectSeconds, cooldownSeconds) : null,
						hasSecondary() ? "secondary " + cooldownText(secondaryEffectSeconds(), secondaryCooldownSeconds()) : null)
					.filter(java.util.Objects::nonNull).toList()))
					.withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Lives: " + lives + "/" + GemData.MAX_LIVES
				+ (lives <= 0 ? " (dead: no powers)" : lives <= 2 ? " (cracked: primary only)" : "")).withStyle(ChatFormatting.GRAY)
				.withStyle(style -> style.withItalic(false))
		));
	}

	private static String cooldownText(int effect, int cooldown) {
		return cooldown + "s" + (effect > 0 ? " (after the " + effect + "s effect)" : "");
	}

	/** Effect that only lasts while it keeps being refreshed (for secondaries). Ends ~1 s after the gem leaves the off hand. */
	protected static void keepEffect(ServerPlayer player, Holder<MobEffect> effect, int amplifier) {
		MobEffectInstance current = player.getEffect(effect);
		if (current == null || current.getAmplifier() < amplifier
			|| (current.getAmplifier() == amplifier && current.getDuration() < 20)) {
			player.addEffect(new MobEffectInstance(effect, 40, amplifier, true, false, true));
		}
	}

	/**
	 * A stat passive (attribute modifier, stacks with potions) with an effect ICON so the player sees it: the icon is
	 * only sent to that player's client (a fake effect: the server doesn't have it, and clients never apply effect
	 * attributes themselves, so it changes nothing). Shown with infinite time; not sent while a real effect of the same
	 * type is on (that one shows); re-sent every 2 s because the client drops it on death, dimension change, relog or
	 * when a real potion of that type ends.
	 */
	protected static void keepStat(ServerPlayer player, Holder<Attribute> attribute, AttributeModifier modifier,
		Holder<MobEffect> icon) {
		AttributeInstance instance = player.getAttribute(attribute);
		if (instance == null) {
			return;
		}
		boolean added = !instance.hasModifier(modifier.id());
		if (added) {
			instance.addTransientModifier(modifier);
		}
		if ((added || player.tickCount % 40 == 0) && !player.hasEffect(icon)) {
			player.connection.send(new ClientboundUpdateMobEffectPacket(player.getId(),
				new MobEffectInstance(icon, MobEffectInstance.INFINITE_DURATION, 0, true, false, true), false));
		}
	}

	/** Ends a keepStat passive: removes the modifier and the icon (once, when the modifier was on). */
	protected static void endStat(ServerPlayer player, Holder<Attribute> attribute, Identifier modifierId,
		Holder<MobEffect> icon) {
		AttributeInstance instance = player.getAttribute(attribute);
		if (instance != null && instance.hasModifier(modifierId)) {
			instance.removeModifier(modifierId);
			MobEffectInstance real = player.getEffect(icon);
			player.connection.send(real != null ? new ClientboundUpdateMobEffectPacket(player.getId(), real, false)
				: new ClientboundRemoveMobEffectPacket(player.getId(), icon));
		}
	}

	/** Normal timed effect (for primaries). */
	protected static void giveEffect(ServerPlayer player, Holder<MobEffect> effect, int seconds, int amplifier) {
		player.addEffect(new MobEffectInstance(effect, seconds * 20, amplifier));
	}
}
