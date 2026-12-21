package com.emrys.blizz_smp.gem;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/** White gem. Primary: dash forward where you look. Secondary (off hand): Weaving. */
public class BuffGem extends Gem {
	/** Dash speed in blocks per tick. */
	private static final double DASH_SPEED = 2.0;

	public BuffGem() {
		super("buff_gem", "Buff Gem", ChatFormatting.WHITE, 0, 13); // dash up to 17.6 blocks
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
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
			SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 1.0F, 1.0F);
		return true;
	}

	@Override
	protected void secondary(ServerPlayer player) {
		keepEffect(player, MobEffects.WEAVING, 0);
	}
}
