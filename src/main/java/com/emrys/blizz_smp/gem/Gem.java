package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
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
 * - Primary: right-click with the gem in the MAIN hand (off hand does nothing). Then the gem goes on cooldown
 *   (right away, or later if the ability says so, like the strength gem's super attack).
 * - Secondary: active all the time, but ONLY while the gem is in the off hand (GemKeeper ticks it).
 * - A dead gem (0 lives) does nothing.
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
	 * Runs when the player right-clicks the gem and it is not on cooldown.
	 *
	 * @return true to start the cooldown now; false if the ability starts it itself later (with startCooldown)
	 */
	protected abstract boolean primary(ServerPlayer player);

	/** Short text for the tooltip: what the primary does. */
	protected abstract String primaryDescription();

	/** Short text for the tooltip: what the secondary does. */
	protected abstract String secondaryDescription();

	/** Runs every tick while the gem is in the player's off hand (and alive). */
	protected abstract void secondary(ServerPlayer player);

	/**
	 * Runs every tick while this gem's secondary is NOT active (not in the off hand, dead, or another gem type).
	 * Only needed for secondaries that don't wear off by themselves, like attribute modifiers.
	 */
	protected void secondaryEnd(ServerPlayer player) {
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
	private Identifier cooldownGroup() {
		return BlizzSmp.id(id);
	}

	public boolean is(ItemStack stack) {
		return CustomItems.is(stack, id);
	}

	/** True if this gem's secondary should be on for the player right now. */
	public boolean secondaryActive(ServerPlayer player) {
		return is(player.getOffhandItem()) && !GemData.get(player).isDead();
	}

	/** Called (server side) when the player right-clicks with this gem. */
	public InteractionResult use(ServerPlayer player, ItemStack stack, boolean mainHand) {
		if (!mainHand) {
			return InteractionResult.PASS; // primary only from the main hand; the off hand is for the secondary
		}
		if (player.getCooldowns().isOnCooldown(stack)) {
			return InteractionResult.PASS;
		}
		if (GemData.get(player).isDead()) {
			player.sendSystemMessage(Component.literal("Your gem is dead.").withStyle(ChatFormatting.GRAY), true);
			return InteractionResult.FAIL;
		}
		if (primary(player)) {
			startCooldown(player);
		}
		return InteractionResult.SUCCESS;
	}

	/** Server tick when each player's cooldown for this gem ends (for the "ready" puff). */
	private final Map<UUID, Long> readyAt = new HashMap<>();

	/** Puts this gem's primary on cooldown for the player. */
	public void startCooldown(ServerPlayer player) {
		int ticks = (effectSeconds + cooldownSeconds) * 20;
		player.getCooldowns().addCooldown(cooldownGroup(), ticks);
		readyAt.put(player.getUUID(), (long) player.level().getServer().getTickCount() + ticks);
	}

	/** Called by GemKeeper every tick: a small puff in the gem's colour when the primary is ready again. */
	public void tickReady(ServerPlayer player, long now) {
		Long at = readyAt.get(player.getUUID());
		if (at == null || now < at) {
			return;
		}
		readyAt.remove(player.getUUID());
		if (Gems.gemOf(player) == this) {
			colorParticles(player.level(), player.position().add(0, 1.0, 0), 25, 0.5, 0.6);
		}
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
	public void tickSecondary(ServerPlayer player) {
		if (secondaryActive(player)) {
			secondary(player);
		} else {
			secondaryEnd(player);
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
			Component.literal("Primary (right-click, main hand): ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(primaryDescription()).withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Secondary (off hand): ").withStyle(ChatFormatting.AQUA)
				.append(Component.literal(secondaryDescription()).withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Cooldown: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(cooldownSeconds + "s" + (effectSeconds > 0 ? " (after the " + effectSeconds + "s effect)" : ""))
					.withStyle(ChatFormatting.WHITE))
				.withStyle(style -> style.withItalic(false)),
			Component.literal("Lives: " + lives + "/" + GemData.MAX_LIVES).withStyle(ChatFormatting.GRAY)
				.withStyle(style -> style.withItalic(false))
		));
	}

	/** Effect that only lasts while it keeps being refreshed (for secondaries). Ends ~1 s after the gem leaves the off hand. */
	protected static void keepEffect(ServerPlayer player, Holder<MobEffect> effect, int amplifier) {
		MobEffectInstance current = player.getEffect(effect);
		if (current == null || current.getAmplifier() < amplifier
			|| (current.getAmplifier() == amplifier && current.getDuration() < 20)) {
			player.addEffect(new MobEffectInstance(effect, 40, amplifier, true, false, true));
		}
	}

	/** Normal timed effect (for primaries). */
	protected static void giveEffect(ServerPlayer player, Holder<MobEffect> effect, int seconds, int amplifier) {
		player.addEffect(new MobEffectInstance(effect, seconds * 20, amplifier));
	}
}
