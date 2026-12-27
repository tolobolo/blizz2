package com.emrys.blizz_smp.gem;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Lives change on PvP deaths: a player with a gem who is killed by another player loses 1 life (not below 0),
 * and the killer gains 1 (max 4) if they have a gem AND the victim had one (no farming lives on bots or gemless players). Indirect kills count too (arrows, gem arrows, true fire, ...):
 * the killer is the damage source's causing entity. Other deaths (lava, mobs, fall) don't change lives.
 * GemData is copied to the respawned player (copyOnDeath), so the lost life stays.
 */
public final class Lives {
	private Lives() {
	}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (!(entity instanceof ServerPlayer victim) || !(source.getEntity() instanceof ServerPlayer killer) || killer == victim) {
				return;
			}
			if (Gems.gemOf(victim) == null) {
				return; // a player without a gem (bot, new player): no life to take, none to win
			}
			{
				GemData data = GemData.get(victim);
				GemData.set(victim, data.withLives(data.lives() - 1));
				victim.sendSystemMessage(Component.literal("You lost a life: " + GemData.get(victim).lives() + "/" + GemData.MAX_LIVES
					+ " lives left").withStyle(ChatFormatting.RED));
			}
			if (Gems.gemOf(killer) != null) {
				GemData data = GemData.get(killer);
				if (data.lives() < GemData.MAX_LIVES) {
					GemData.set(killer, data.withLives(data.lives() + 1));
					killer.sendSystemMessage(Component.literal("You took a life: " + GemData.get(killer).lives() + "/" + GemData.MAX_LIVES
						+ " lives").withStyle(ChatFormatting.GREEN));
				}
			}
		});
	}
}
