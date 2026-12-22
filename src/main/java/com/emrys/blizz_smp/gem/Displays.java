package com.emrys.blizz_smp.gem;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Transformation;
import org.joml.Vector3f;

/**
 * Floating item pictures (item display entities) for show only: no collisions, can't be hit.
 * Tagged TAG; GemKeeper removes any tagged one found when entities load (leftovers after a restart).
 */
public final class Displays {
	public static final String TAG = "blizz_smp_display";

	private Displays() {
	}

	public static Display.ItemDisplay spawn(ServerLevel level, Vec3 pos, ItemStack item, float scale) {
		Display.ItemDisplay display = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		display.setItemStack(item);
		display.setItemTransform(ItemDisplayContext.FIXED);
		display.setBillboardConstraints(Display.BillboardConstraints.CENTER);
		display.setBrightnessOverride(Brightness.FULL_BRIGHT);
		display.setPosRotInterpolationDuration(2);
		display.setTransformation(new Transformation(null, null, new Vector3f(scale, scale, scale), null));
		display.setPos(pos.x, pos.y, pos.z);
		level.addFreshEntity(display);
		display.addTag(TAG); // after adding, so the leftover check on load doesn't remove it right away
		return display;
	}
}
