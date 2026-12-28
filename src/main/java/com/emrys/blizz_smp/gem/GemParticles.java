package com.emrys.blizz_smp.gem;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Sends ability particles so they always show: "override limiter" = ignored by the player's particle setting
 * (Minimal / Decreased would otherwise drop all / a third of them). Only sent to players within RANGE blocks.
 * Use this instead of ServerLevel.sendParticles for every gem particle.
 */
public final class GemParticles {
	private static final double RANGE = 48.0;

	private GemParticles() {
	}

	public static void send(ServerLevel level, ParticleOptions particle, double x, double y, double z,
		int count, double spreadX, double spreadY, double spreadZ, double speed) {
		for (ServerPlayer player : level.players()) {
			if (player.distanceToSqr(x, y, z) < RANGE * RANGE) {
				level.sendParticles(player, particle, true, true, x, y, z, count, spreadX, spreadY, spreadZ, speed);
			}
		}
	}

	/** The same, but only to one player (e.g. archer traps only their owner sees). */
	public static void sendTo(ServerPlayer player, ParticleOptions particle, double x, double y, double z,
		int count, double spreadX, double spreadY, double spreadZ, double speed) {
		player.level().sendParticles(player, particle, true, true, x, y, z, count, spreadX, spreadY, spreadZ, speed);
	}
}
