package com.emrys.blizz_smp.gem;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * A player who has been given a gem (with /gem give) keeps exactly one and can't get rid of it.
 * Players without a gem type get nothing automatically.
 *
 * - Every tick: a player with a gem type gets it back if it is missing; extra gems and gems
 *   of the wrong type (e.g. after the gem cycler) are removed or swapped.
 *   A player without a gem type may not hold gems: they are removed.
 * - On death the gem is not dropped; it stays in the same slot after respawn (InventoryMixin + COPY_FROM).
 * - A gem that ends up on the ground anyway (Q, dragging out of the inventory) is deleted at once,
 *   and the tick check gives it back to its owner.
 * - Chests and other containers refuse gems (SlotMixin), shulker boxes and bundles too
 *   (ShulkerBoxSlotMixin, BundleContentsMixin).
 * - Every tick it also runs each gem's off-hand passive and keeps the gem's tooltip/texture up to date.
 */
public final class GemKeeper {
	private record SavedGem(int slot, ItemStack stack) {
	}

	/** Gems taken out of a dying player's inventory, put back into the respawned player. */
	private static final Map<UUID, SavedGem> KEPT_ON_DEATH = new HashMap<>();

	private GemKeeper() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			long now = server.overworld().getGameTime();
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				GemCycler.tickReroll(player, now);
				enforce(player);
				for (Gem gem : Gems.ALL) {
					gem.tickPassive(player);
					gem.tickReady(player, server.getTickCount());
				}
				Gem own = Gems.gemOf(player);
				if (own != null && !player.isSpectator()) {
					own.tickActive(player, server.getTickCount());
				}
			}
			GravityGem.tickHeavy(server);
			FireGem.tickCharge(server);
			FireGem.tickBurning(server);
			VoidGem.tickDaggers(server);
			BuffGem.tickWebs(server);
			ShadowGem.tickHidden(server);
			VillageGem.tickGolems(server);
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			BuffGem.removeAllWebs();
			VoidGem.removeAll();
		});
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof ItemEntity item && Gems.isGem(item.getItem())) {
				entity.discard();
			}
			if (entity.entityTags().contains(FireGem.ORB_TAG) || entity.entityTags().contains(Displays.TAG)
				|| entity.entityTags().contains(VillageGem.GOLEM_TAG)) {
				entity.discard(); // leftover hovering fire charge (e.g. after a restart)
			}
		});
		VillageGem.init();
		ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
			SavedGem saved = KEPT_ON_DEATH.remove(oldPlayer.getUUID());
			if (saved != null) {
				newPlayer.getInventory().setItem(saved.slot(), saved.stack());
			}
		});
	}

	/** Called by InventoryMixin just before a dying player's inventory is dropped. */
	public static void keepOnDeath(Inventory inventory) {
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (Gems.isGem(stack)) {
				KEPT_ON_DEATH.put(inventory.player.getUUID(), new SavedGem(i, stack));
				inventory.setItem(i, ItemStack.EMPTY);
				return;
			}
		}
	}

	/** Gives the player this gem type (replacing any old one). Lives stay as they were. */
	public static void giveGem(ServerPlayer player, Gem gem) {
		GemData.set(player, GemData.get(player).withGem(gem.dataId()));
		enforce(player);
	}

	/** Takes the player's gem away completely. */
	public static void removeGem(ServerPlayer player) {
		GemData.set(player, GemData.get(player).withGem("").withRerollAt(0));
		enforce(player);
	}

	public static void enforce(ServerPlayer player) {
		if (player.isSpectator() || !player.isAlive()) {
			return;
		}
		Gem gem = Gems.gemOf(player); // null = this player has no gem

		Inventory inventory = player.getInventory();
		boolean found = false;
		ItemStack carried = player.containerMenu.getCarried();
		if (Gems.isGem(carried)) {
			if (gem != null && gem.is(carried)) {
				found = true;
			} else {
				player.containerMenu.setCarried(ItemStack.EMPTY);
			}
		}
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (!Gems.isGem(stack)) {
				continue;
			}
			if (gem == null || found) {
				inventory.setItem(i, ItemStack.EMPTY); // not allowed / extra gem
			} else {
				found = true;
				if (!gem.is(stack)) {
					inventory.setItem(i, newGem(player, gem)); // wrong type: swap in the same slot
				} else {
					gem.updateDisplay(stack, GemData.get(player).lives());
				}
			}
		}
		// Creative: the creative inventory screen keeps the item on the cursor on the CLIENT and the server isn't told,
		// so a gem being moved looks missing. Giving a new one there made copies; it comes back outside creative.
		if (gem != null && !found && !player.isCreative()) {
			give(player, newGem(player, gem));
		}
	}

	private static ItemStack newGem(ServerPlayer player, Gem gem) {
		return gem.createStack(GemData.get(player).lives());
	}

	/** Puts the gem in the inventory; if it is full, the item in the selected slot is dropped to make room. */
	private static void give(ServerPlayer player, ItemStack gem) {
		Inventory inventory = player.getInventory();
		if (inventory.add(gem)) {
			return;
		}
		int slot = inventory.getSelectedSlot();
		player.drop(inventory.getItem(slot), false, Prediction.SERVER_ONLY);
		inventory.setItem(slot, gem);
	}
}
