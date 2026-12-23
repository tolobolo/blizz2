package com.emrys.blizz_smp.gem;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Collection;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * For everyone:
 * - /gem get                            get a random gem if you have none yet; gives your own gem back if it went missing
 * Op only:
 * - /gem give <players> <gem|random>   give a gem (replaces their old one, lives stay)
 * - /gem remove <players>              take the gem away
 * - /gem item <players> <heart|gem_cycler> [count]   give hearts or gem cyclers (they are vanilla items with data)
 * - /gem lives <player> <0-4>          set lives (until lives can be gained/lost in game)
 */
public final class GemCommand {
	private GemCommand() {
	}

	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			var give = Commands.argument("players", EntityArgument.players());
			for (Gem gem : Gems.ALL) {
				give.then(Commands.literal(Gems.nameOf(gem)).executes(c -> give(c, gem)));
			}
			give.then(Commands.literal("random").executes(c -> give(c, null)));

			LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("gem")
				.then(Commands.literal("get").executes(GemCommand::get))
				.then(Commands.literal("give").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
					.then(give))
				.then(Commands.literal("item").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
					.then(Commands.argument("players", EntityArgument.players())
						.then(Commands.literal(Heart.ID).executes(c -> item(c, Heart.ID, 1))
							.then(Commands.argument("count", IntegerArgument.integer(1, 64))
								.executes(c -> item(c, Heart.ID, IntegerArgument.getInteger(c, "count")))))
						.then(Commands.literal(GemCycler.ID).executes(c -> item(c, GemCycler.ID, 1))
							.then(Commands.argument("count", IntegerArgument.integer(1, 64))
								.executes(c -> item(c, GemCycler.ID, IntegerArgument.getInteger(c, "count")))))))
				.then(Commands.literal("remove").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
					.then(Commands.argument("players", EntityArgument.players()).executes(GemCommand::remove)))
				.then(Commands.literal("lives").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
					.then(Commands.argument("player", EntityArgument.player())
						.then(Commands.argument("lives", IntegerArgument.integer(0, GemData.MAX_LIVES))
							.executes(GemCommand::lives))));
			dispatcher.register(root);
		});
	}

	private static int get(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		if (Gems.gemOf(player) != null) {
			// Lost it somehow (e.g. the creative delete slot): give their own gem back, never a second one.
			if (GemKeeper.restoreIfMissing(player)) {
				c.getSource().sendSuccess(() -> Component.literal("Your gem was missing - here it is again."), false);
				return 1;
			}
			c.getSource().sendFailure(Component.literal("You already have a gem."));
			return 0;
		}
		Gem gem = Gems.randomGemExcept(null, player.getRandom());
		GemKeeper.giveGem(player, gem);
		c.getSource().sendSuccess(() -> Component.literal("You got the " + Gems.nameOf(gem) + " gem!"), false);
		return 1;
	}

	/** @param gem null = a random gem for each player */
	private static int give(CommandContext<CommandSourceStack> c, @Nullable Gem gem) throws CommandSyntaxException {
		Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
		for (ServerPlayer player : players) {
			Gem chosen = gem != null ? gem : Gems.randomGemExcept(null, player.getRandom());
			GemKeeper.giveGem(player, chosen);
			c.getSource().sendSuccess(() -> Component.literal("Gave " + player.getScoreboardName() + " the "
				+ Gems.nameOf(chosen) + " gem"), true);
		}
		return players.size();
	}

	private static int item(CommandContext<CommandSourceStack> c, String id, int count) throws CommandSyntaxException {
		Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
		for (ServerPlayer player : players) {
			ItemStack stack = id.equals(Heart.ID) ? Heart.create() : GemCycler.create();
			stack.setCount(count);
			if (!player.getInventory().add(stack)) {
				player.drop(stack, false, Prediction.SERVER_ONLY);
			}
		}
		c.getSource().sendSuccess(() -> Component.literal("Gave " + count + " " + id + " to " + players.size() + " player(s)"), true);
		return players.size();
	}

	private static int remove(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
		for (ServerPlayer player : players) {
			GemKeeper.removeGem(player);
		}
		c.getSource().sendSuccess(() -> Component.literal("Removed the gem from " + players.size() + " player(s)"), true);
		return players.size();
	}

	private static int lives(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(c, "player");
		int lives = IntegerArgument.getInteger(c, "lives");
		GemData.set(player, GemData.get(player).withLives(lives));
		c.getSource().sendSuccess(() -> Component.literal(player.getScoreboardName() + "'s gem now has " + lives + " lives"), true);
		return 1;
	}
}
