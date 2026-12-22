package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/** White gem. Primary: dash forward where you look. Secondary (off hand): Weaving. */
public class BuffGem extends Gem {
	/** Dash speed in blocks per tick. */
	private static final double DASH_SPEED = 2.0;

	public BuffGem() {
		super("buff_gem", "Buff Gem", ChatFormatting.WHITE, 0xF0F0F0, 0, 13); // dash up to 17.6 blocks
	}

	@Override
	protected String primaryDescription() {
		return "Dash forward where you look";
	}

	@Override
	protected String secondaryDescription() {
		return "Weaving";
	}

	@Override
	protected boolean primary(ServerPlayer player) {
		Vec3 look = player.getLookAngle();
		player.setDeltaMovement(look.x * DASH_SPEED, Math.max(look.y * DASH_SPEED, 0.3), look.z * DASH_SPEED);
		player.syncVelocity = true; // send the new speed to the client
		player.resetFallDistance();
		DASHING.put(player.getUUID(), (long) player.level().getServer().getTickCount() + 15);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 1.0F, 1.0F);
		return true;
	}

	/** Player -> server tick when the dash trail stops. */
	private static final Map<UUID, Long> DASHING = new HashMap<>();

	/** White trail behind the player for a moment after dashing. */
	@Override
	protected void tickActive(ServerPlayer player, long now) {
		Long until = DASHING.get(player.getUUID());
		if (until == null) {
			return;
		}
		if (now >= until) {
			DASHING.remove(player.getUUID());
			return;
		}
		colorParticles(player.level(), player.position().add(0, 0.9, 0), 4, 0.25, 0.4);
		GemParticles.send(player.level(), ParticleTypes.END_ROD, player.getX(), player.getY() + 0.5, player.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
	}

	@Override
	protected void secondary(ServerPlayer player) {
		keepEffect(player, MobEffects.WEAVING, 0);
	}
}
