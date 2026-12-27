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

/**
 * Yellow gem. Primary: mark and recall (hit someone to mark them and that spot, click again within 8 s to pull them
 * back there). Secondary: afterimage, 5 s of 50 % dodge. Passive (off hand): axes swing as fast as swords.
 */
public class SpeedGem extends Gem {
	public SpeedGem() {
		super("speed_gem", "Speed Gem", ChatFormatting.YELLOW, 0xF5D020, 0, 16); // recall: max 32 blocks x 0.5 s
	}

	public static final int MARK_SECONDS = 8;
	private static final double MAX_RECALL = 32.0;
	private static final int AFTERIMAGE_SECONDS = 5;
	private static final float DODGE_CHANCE = 0.5F;

	/** A marked target: where it was hit, until when (server tick). In memory. */
	private record Mark(LivingEntity target, ServerLevel level, Vec3 pos, float yRot, float xRot, long until) {
	}
	private static final Map<UUID, Mark> MARKS = new HashMap<>();
	/** Players with afterimage -> server tick when it ends. In memory. */
	private static final Map<UUID, Long> AFTERIMAGE = new HashMap<>();

	@Override
	protected String primaryDescription() {
		return "Mark the one you hit; click again within 8s to pull them back there";
	}

	/**
	 * Mark and recall (user's idea): the first left-click marks the player/mob you hit (3 blocks, GravityGem.findTarget)
	 * and the spot where it stood; no cooldown yet. The next left-click within 8 s teleports it back to that spot (max
	 * 32 blocks away, same dimension, if still alive), then the cooldown starts; an unused mark also starts it.
	 */
	@Override
	protected boolean primary(ServerPlayer player) {
		Mark mark = MARKS.remove(player.getUUID());
		if (mark != null) {
			return recall(player, mark);
		}
		LivingEntity target = GravityGem.findTarget(player);
		if (target == null) {
			return false; // a miss costs nothing
		}
		long until = player.level().getServer().getTickCount() + MARK_SECONDS * 20L;
		MARKS.put(player.getUUID(), new Mark(target, player.level(), target.position(), target.getYRot(), target.getXRot(), until));
		Vec3 at = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(player.level(), at, 15, 0.4, 0.6);
		GemParticles.send(player.level(), ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 10, 0.4, 0.6, 0.4, 0.05);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME,
			SoundSource.PLAYERS, 1.5F, 1.5F);
		player.sendSystemMessage(Component.literal("Marked! Left-click again within " + MARK_SECONDS + "s to pull them back")
			.withStyle(ChatFormatting.YELLOW), true);
		return false;
	}

	private boolean recall(ServerPlayer player, Mark mark) {
		LivingEntity target = mark.target();
		if (!target.isAlive() || target.isRemoved() || target.level() != mark.level()
			|| target.position().distanceTo(mark.pos()) > MAX_RECALL) {
			player.sendSystemMessage(Component.literal("Recall failed: too far, gone or dead").withStyle(ChatFormatting.GRAY), true);
			return true; // the mark is used up
		}
		Vec3 from = target.position().add(0, target.getBbHeight() / 2, 0);
		colorParticles(mark.level(), from, 15, 0.4, 0.6);
		target.teleportTo(mark.level(), mark.pos().x, mark.pos().y, mark.pos().z, Set.of(), target.getYRot(), target.getXRot(), false);
		target.resetFallDistance();
		Vec3 to = mark.pos().add(0, target.getBbHeight() / 2, 0);
		colorParticles(mark.level(), to, 20, 0.4, 0.6);
		GemParticles.send(mark.level(), ParticleTypes.ELECTRIC_SPARK, to.x, to.y, to.z, 15, 0.4, 0.6, 0.4, 0.05);
		mark.level().playSound(null, from.x, from.y, from.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.2F);
		mark.level().playSound(null, to.x, to.y, to.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.2F);
		if (target instanceof ServerPlayer hit) {
			hit.sendSystemMessage(Component.literal("You were pulled back!").withStyle(ChatFormatting.YELLOW), true);
		}
		return true;
	}

	/** Yellow sparks on the marked target while the mark lasts. */
	@Override
	protected void tickActive(ServerPlayer player, long now) {
		Mark mark = MARKS.get(player.getUUID());
		if (mark == null || now % 4 != 0) {
			return;
		}
		LivingEntity target = mark.target();
		if (target.isAlive() && target.level() == mark.level()) {
			colorParticles(mark.level(), target.position().add(0, target.getBbHeight() + 0.3, 0), 2, 0.2, 0.1);
		}
		colorParticles(mark.level(), mark.pos().add(0, 0.1, 0), 2, 0.3, 0.0); // the spot they'll come back to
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

	/** Every server tick: unused marks run out (then the cooldown starts), afterimages end. */
	public static void tickSpeed(MinecraftServer server) {
		long now = server.getTickCount();
		MARKS.entrySet().removeIf(entry -> {
			if (now < entry.getValue().until()) {
				return false;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null) {
				Gems.SPEED_GEM.startCooldown(player);
				player.sendSystemMessage(Component.literal("Mark ran out").withStyle(ChatFormatting.GRAY), true);
			}
			return true;
		});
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
