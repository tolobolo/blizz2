package com.emrys.blizz_smp.gem;

import com.emrys.blizz_smp.BlizzSmp;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/**
 * Gem teams (user, 2026-12-30): /ally invite <player>, /ally accept <player>, /ally leave, /ally list.
 * The ONLY thing a team does: gem abilities don't work on teammates (aimed primaries skip them, area abilities and
 * summons leave them alone, on-hit passives don't trigger, gem damage types are cancelled). Normal fighting (swords,
 * bows...) still works. No size limit. Invite + accept, so nobody joins a team without its OK.
 * The team id is saved on each player (persistent attachment, kept on death); invites are in memory (60 s).
 */
public final class Allies {
	/** Every damage type of ours that comes from a gem ability or passive (data/blizz_smp/tags/damage_type/gem_ability.json). */
	public static final TagKey<DamageType> GEM_ABILITY = TagKey.create(Registries.DAMAGE_TYPE, BlizzSmp.id("gem_ability"));
	private static final AttachmentType<String> TEAM = AttachmentRegistry.create(
		BlizzSmp.id("ally_team"), builder -> builder.persistent(Codec.STRING).copyOnDeath().initializer(() -> ""));
	private static final long INVITE_TICKS = 60 * 20;
	/** Invited player -> (inviter -> server tick the invite runs out). */
	private static final Map<UUID, Map<UUID, Long>> INVITES = new HashMap<>();

	private Allies() {
	}

	public static String team(ServerPlayer player) {
		return player.getAttachedOrCreate(TEAM);
	}

	/** The player behind an entity: itself, or the owner of a summon (undead minion, village golem). */
	private static @Nullable ServerPlayer playerOf(@Nullable Entity entity) {
		if (entity == null || !(entity.level().getServer() instanceof MinecraftServer server)) {
			return null;
		}
		if (entity instanceof ServerPlayer player) {
			return player;
		}
		UUID owner = Minions.ownerOf(entity);
		if (owner == null) {
			owner = VillageGem.ownerOf(entity);
		}
		return owner == null ? null : server.getPlayerList().getPlayer(owner);
	}

	/** True if a and b (or the players owning them) are two different players on the same gem team. */
	public static boolean areAllies(@Nullable Entity a, @Nullable Entity b) {
		ServerPlayer pa = playerOf(a);
		ServerPlayer pb = playerOf(b);
		if (pa == null || pb == null || pa == pb) {
			return false;
		}
		String team = team(pa);
		return !team.isEmpty() && team.equals(team(pb));
	}

	/** For on-hit passives: the hit came from an ally of the one hit. */
	public static boolean allyHit(DamageSource source, Entity hit) {
		return areAllies(source.getEntity(), hit);
	}

	/** Damage from a gem: our damage types, gem ability hits (GemStrike), summons and their arrows, gem projectiles. */
	private static boolean fromGem(DamageSource source) {
		return source.is(GEM_ABILITY) || GemStrike.ignoresProtection(source) || tagged(source.getDirectEntity());
	}

	private static boolean tagged(@Nullable Entity entity) {
		return entity != null && (entity.entityTags().contains(FireGem.FIREBALL_TAG) || entity.entityTags().contains(IceGem.STORM_TAG));
	}

	public static void init() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !(fromGem(source) && allyHit(source, entity)));
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
			Commands.literal("ally")
				.then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player()).executes(Allies::invite)))
				.then(Commands.literal("accept").then(Commands.argument("player", EntityArgument.player()).executes(Allies::accept)))
				.then(Commands.literal("leave").executes(Allies::leave))
				.then(Commands.literal("list").executes(Allies::list))));
	}

	private static List<ServerPlayer> onlineTeam(MinecraftServer server, String team) {
		return team.isEmpty() ? List.of() : server.getPlayerList().getPlayers().stream().filter(p -> team.equals(team(p))).toList();
	}

	private static void tell(ServerPlayer player, String text) {
		player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.AQUA));
	}

	private static int invite(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer me = c.getSource().getPlayerOrException();
		ServerPlayer other = EntityArgument.getPlayer(c, "player");
		if (other == me) {
			c.getSource().sendFailure(Component.literal("You can't invite yourself."));
			return 0;
		}
		if (areAllies(me, other)) {
			c.getSource().sendFailure(Component.literal(other.getScoreboardName() + " is already your ally."));
			return 0;
		}
		if (team(me).isEmpty()) {
			me.setAttached(TEAM, UUID.randomUUID().toString()); // a new team with just you
		}
		INVITES.computeIfAbsent(other.getUUID(), k -> new HashMap<>())
			.put(me.getUUID(), (long) me.level().getServer().getTickCount() + INVITE_TICKS);
		tell(me, "Invited " + other.getScoreboardName() + " to your team (60s to accept).");
		tell(other, me.getScoreboardName() + " invites you to their team: /ally accept " + me.getScoreboardName()
			+ " (gems won't work between allies)");
		return 1;
	}

	private static int accept(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer me = c.getSource().getPlayerOrException();
		ServerPlayer inviter = EntityArgument.getPlayer(c, "player");
		Map<UUID, Long> mine = INVITES.getOrDefault(me.getUUID(), Map.of());
		Long until = mine.get(inviter.getUUID());
		if (until == null || me.level().getServer().getTickCount() > until || team(inviter).isEmpty()) {
			c.getSource().sendFailure(Component.literal("No invite from " + inviter.getScoreboardName() + "."));
			return 0;
		}
		INVITES.get(me.getUUID()).remove(inviter.getUUID());
		leaveQuietly(me);
		String team = team(inviter);
		me.setAttached(TEAM, team);
		for (ServerPlayer p : onlineTeam(me.level().getServer(), team)) {
			tell(p, me.getScoreboardName() + " joined the team.");
		}
		return 1;
	}

	private static void leaveQuietly(ServerPlayer me) {
		String old = team(me);
		if (old.isEmpty()) {
			return;
		}
		me.setAttached(TEAM, "");
		for (ServerPlayer p : onlineTeam(me.level().getServer(), old)) {
			tell(p, me.getScoreboardName() + " left the team.");
		}
	}

	private static int leave(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer me = c.getSource().getPlayerOrException();
		if (team(me).isEmpty()) {
			c.getSource().sendFailure(Component.literal("You're not on a team."));
			return 0;
		}
		leaveQuietly(me);
		tell(me, "You left your team.");
		return 1;
	}

	private static int list(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer me = c.getSource().getPlayerOrException();
		List<String> names = onlineTeam(me.level().getServer(), team(me)).stream()
			.filter(p -> p != me).map(ServerPlayer::getScoreboardName).toList();
		tell(me, names.isEmpty() ? "No allies online." : "Allies online: " + String.join(", ", names));
		return 1;
	}
}
