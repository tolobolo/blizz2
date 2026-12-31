package com.emrys.blizz_smp.gem;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Black gem.
 * Primary: blinds the player or mob you hit (left-click within reach) for 10 s. A miss does nothing.
 * Secondary (shift + right-click; was the primary until 2026-12-23): 30 s of true invisibility: Invisibility (no particles) and other players don't see your armor or held
 *   items either (mixin/ClientboundSetEquipmentPacketMixin sends them empty slots); mobs barely notice you
 *   (mixin/LivingEntityMixin). Ends early only when you land a critical hit (mixin/PlayerMixin).
 *   The cooldown starts when it ends. In memory only (lost on logout/restart; the effect then shows armor again).
 * Passive (off hand): Invisibility (armor and held items still show).
 */
public class ShadowGem extends Gem {
	private static final int SECONDS = 30;
	private static final int BLIND_SECONDS = 10;

	/** Player -> server tick when the true invisibility ends. */
	private static final Map<UUID, Long> HIDDEN = new HashMap<>();
	/** Entity ids of hidden players, for the packet mixin (packets only carry the id). */
	private static final Set<Integer> HIDDEN_IDS = new HashSet<>();

	public ShadowGem() {
		super("shadow_gem", "Shadow Gem", ChatFormatting.DARK_GRAY, 0x303030, BLIND_SECONDS, 20); // no damage/movement: cooldown picked by hand
	}

	@Override
	protected String primaryDescription() {
		return "Blind the player or mob you hit for 10s";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		LivingEntity target = GravityGem.findTarget(player, player.entityInteractionRange());
		if (target == null) {
			return false; // a miss costs nothing
		}
		target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLIND_SECONDS * 20, 0), player);
		Vec3 eyes = target.getEyePosition();
		colorParticles(player.level(), eyes, 15, 0.3, 0.2);
		GemParticles.send(player.level(), ParticleTypes.WITCH, eyes.x, eyes.y, eyes.z, 6, 0.3, 0.2, 0.3, 0.0);
		player.level().playSound(null, target.getX(), target.getY(), target.getZ(),
			SoundEvents.ILLUSIONER_PREPARE_BLINDNESS, SoundSource.PLAYERS, 0.8F, 1.2F);
		return true;
	}

	@Override
	protected boolean hasSecondary() {
		return true;
	}

	@Override
	protected String secondaryDescription() {
		return "True invisibility for 30s (armor and items hidden too), ends when you crit";
	}

	@Override
	protected int secondaryEffectSeconds() {
		return SECONDS;
	}

	@Override
	protected int secondaryCooldownSeconds() {
		return 20; // 30 s invisible + 20 = 50, the max cycle (2026-12-31 band: every whole cycle 8-50 s); was 40 by hand
	}

	@Override
	protected String passiveDescription() {
		return "Invisibility";
	}

	/** True while the player's true invisibility is on (used by the mixins). */
	public static boolean isHidden(LivingEntity entity) {
		return entity instanceof ServerPlayer && HIDDEN.containsKey(entity.getUUID());
	}

	@Override
	protected boolean secondary(ServerPlayer player) {
		if (HIDDEN.containsKey(player.getUUID())) {
			return false; // already on
		}
		HIDDEN.put(player.getUUID(), (long) player.level().getServer().getTickCount() + SECONDS * 20L);
		HIDDEN_IDS.add(player.getId());
		player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, SECONDS * 20, 0, false, false, true));
		sendEquipment(player); // the packet mixin blanks it now
		player.sendSystemMessage(Component.literal("You vanish").withStyle(ChatFormatting.DARK_GRAY), true);
		return false; // cooldown starts when it ends
	}

	/** Critical hit: true invisibility ends. Called from mixin/PlayerMixin. */
	public static void onCrit(ServerPlayer player) {
		if (HIDDEN.remove(player.getUUID()) != null) {
			HIDDEN_IDS.remove(player.getId());
			reveal(player);
			player.sendSystemMessage(Component.literal("Your crit revealed you").withStyle(ChatFormatting.GRAY), true);
		}
	}

	/** Every server tick: countdown, and end it when time is up or the gem changes/dies. */
	public static void tickHidden(MinecraftServer server) {
		long now = server.getTickCount();
		Iterator<Map.Entry<UUID, Long>> it = HIDDEN.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Long> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null) {
				it.remove();
				HIDDEN_IDS.clear();
				HIDDEN.keySet().forEach(uuid -> {
					ServerPlayer other = server.getPlayerList().getPlayer(uuid);
					if (other != null) {
						HIDDEN_IDS.add(other.getId());
					}
				});
				continue;
			}
			boolean keep = now < entry.getValue() && player.isAlive()
				&& Gems.gemOf(player) == Gems.SHADOW_GEM && !GemData.get(player).isDead();
			if (!keep) {
				it.remove();
				HIDDEN_IDS.remove(player.getId());
				reveal(player);
				player.sendSystemMessage(Component.literal("You are visible again").withStyle(ChatFormatting.GRAY), true);
			} else {
				if (now % 3 == 0) {
					// a trail of dark swirls + witch sparks (user, 2026-12-31: others must see roughly where you are,
					// fully hidden you could combo people like a voodoo doll)
					Gems.SHADOW_GEM.colorParticles(player.level(), player.position().add(0, 1.0, 0), 4, 0.3, 0.5);
					GemParticles.send(player.level(), ParticleTypes.WITCH, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.3, 0.5, 0.3, 0.0);
				}
			}
			if (keep && (entry.getValue() - now) % 20 == 0) {
				player.sendSystemMessage(Component.literal("Truly invisible: " + (entry.getValue() - now) / 20 + "s")
					.withStyle(ChatFormatting.DARK_GRAY), true);
			}
		}
	}

	/** Ends the invisibility (the passive gives it back next tick if the gem is in the off hand) and starts the cooldown. */
	private static void reveal(ServerPlayer player) {
		player.removeEffect(MobEffects.INVISIBILITY);
		sendEquipment(player);
		Gems.SHADOW_GEM.startSecondaryCooldown(player);
	}

	/** Sends the player's armor and held items to everyone who sees them (blank while hidden, via the packet mixin). */
	private static void sendEquipment(ServerPlayer player) {
		List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
		for (EquipmentSlot slot : EquipmentSlot.VALUES) {
			slots.add(Pair.of(slot, player.getItemBySlot(slot).copy()));
		}
		player.level().getChunkSource().sendToTrackingPlayers(player, new ClientboundSetEquipmentPacket(player.getId(), slots));
	}

	/** True if this entity id belongs to a truly invisible player. */
	public static boolean isHiddenId(int entityId) {
		return HIDDEN_IDS.contains(entityId);
	}

	@Override
	protected void passive(ServerPlayer player) {
		keepEffect(player, MobEffects.INVISIBILITY, 0);
	}
}
