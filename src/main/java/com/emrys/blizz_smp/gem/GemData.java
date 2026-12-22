package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerPlayer;

/**
 * What each player's gem is, saved on the player (Fabric attachment, kept on death).
 *
 * @param gem   item id of the player's gem type, e.g. "blizz_smp:strength_gem"; "" = none chosen yet
 * @param lives    0 = dead, 1-2 = cracked, 3-4 = alive
 * @param rerollAt overworld game time when a running gem cycler reroll finishes; 0 = no reroll running
 */
public record GemData(String gem, int lives, long rerollAt) {
	public static final int MAX_LIVES = 4;
	public static final int START_LIVES = 4;

	private static final Codec<GemData> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.fieldOf("gem").forGetter(GemData::gem),
		Codec.INT.fieldOf("lives").forGetter(GemData::lives),
		Codec.LONG.optionalFieldOf("reroll_at", 0L).forGetter(GemData::rerollAt)
	).apply(i, GemData::new));

	private static final AttachmentType<GemData> TYPE = AttachmentRegistry.create(
		BlizzSmp.id("gem"),
		builder -> builder.persistent(CODEC).copyOnDeath().initializer(() -> new GemData("", START_LIVES, 0L))
	);

	/** Called from the entrypoint so the attachment is registered at startup. */
	public static void init() {
	}

	public static GemData get(ServerPlayer player) {
		return player.getAttachedOrCreate(TYPE);
	}

	public static void set(ServerPlayer player, GemData data) {
		player.setAttached(TYPE, data);
	}

	public boolean isDead() {
		return lives <= 0;
	}

	/** 1-2 lives: primary and passive work, the secondary doesn't. */
	public boolean isCracked() {
		return lives > 0 && lives <= 2;
	}

	public GemData withGem(String newGem) {
		return new GemData(newGem, lives, rerollAt);
	}

	public GemData withLives(int newLives) {
		return new GemData(gem, Math.clamp(newLives, 0, MAX_LIVES), rerollAt);
	}

	public GemData withRerollAt(long time) {
		return new GemData(gem, lives, time);
	}

	public boolean isRerolling() {
		return rerollAt > 0;
	}

	/** Texture stage name for this many lives; matches the cases in assets/blizz_smp/items/*_gem.json. */
	public static String stage(int lives) {
		if (lives <= 0) {
			return "dead";
		}
		return lives <= 2 ? "cracked" : "alive";
	}
}
