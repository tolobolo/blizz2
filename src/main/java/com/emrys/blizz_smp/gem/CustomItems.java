package com.emrys.blizz_smp.gem;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;
import org.jspecify.annotations.Nullable;

/**
 * All "new" items of this mod are vanilla items with extra data, so players without the mod can join
 * (see CLAUDE.md "Vanilla items"). Nothing is added to Minecraft's item registry.
 *
 * - Base item: echo shard (no right-click action, can't be placed; its only recipe is the recovery compass,
 *   and SlotMixin keeps our items out of crafting grids).
 * - Which item it is: custom_data {"blizz_smp_item": "<id>"}, e.g. "strength_gem", "heart".
 * - Texture: custom_model_data strings [id, (stage)], picked by assets/minecraft/items/echo_shard.json
 *   (made by tools/gen_item_models.py) from the mod jar or the server resource pack.
 *   Without the pack it simply looks like an echo shard.
 * - Name: item_name as plain text (unmodded clients can't read our lang file).
 */
public final class CustomItems {
	public static final Item BASE = Items.ECHO_SHARD;
	private static final String KEY = "blizz_smp_item";

	private CustomItems() {
	}

	/** Our item id of this stack ("strength_gem", "heart", ...), or null if it is not one of ours. */
	public static @Nullable String idOf(ItemStack stack) {
		if (!stack.is(BASE)) {
			return null;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) {
			return null;
		}
		return data.copyTag().getString(KEY).orElse(null);
	}

	public static boolean is(ItemStack stack, String id) {
		return id.equals(idOf(stack));
	}

	/** True for any item of this mod. */
	public static boolean isCustom(ItemStack stack) {
		return idOf(stack) != null;
	}

	/** A new stack of our item with its id, name and texture. */
	public static ItemStack create(String id, Component name, int maxStackSize) {
		ItemStack stack = new ItemStack(BASE);
		CompoundTag tag = new CompoundTag();
		tag.putString(KEY, id);
		stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
		stack.set(DataComponents.ITEM_NAME, name);
		stack.set(DataComponents.MAX_STACK_SIZE, maxStackSize);
		setModel(stack, List.of(id));
		return stack;
	}

	/** Sets custom_model_data strings (picks the texture), only if it changed. */
	public static void setModel(ItemStack stack, List<String> strings) {
		CustomModelData model = new CustomModelData(List.of(), List.of(), strings, List.of());
		if (!model.equals(stack.get(DataComponents.CUSTOM_MODEL_DATA))) {
			stack.set(DataComponents.CUSTOM_MODEL_DATA, model);
		}
	}

	/** Sets the tooltip lines, only if they changed. */
	public static void setLore(ItemStack stack, List<Component> lines) {
		ItemLore lore = new ItemLore(lines);
		if (!lore.equals(stack.get(DataComponents.LORE))) {
			stack.set(DataComponents.LORE, lore);
		}
	}
}
