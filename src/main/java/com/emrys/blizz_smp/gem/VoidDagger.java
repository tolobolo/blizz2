package com.emrys.blizz_smp.gem;

import com.mojang.math.Transformation;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The look of one void gem dagger, pointing tip first in a direction: two item display entities with the dagger
 * sprite, crossed like the two planes of a vanilla arrow (one upright, one flat), so it shows from every side.
 * Billboard FIXED: the display renders turned by its own yaw/pitch, and the transformation turns the sprite's tip
 * (up in the texture) to the display's forward (+Z), so yaw/pitch = the direction the tip points.
 * (A thrown snowball carrying the item can't do that: vanilla always turns thrown items to face the camera.)
 * Tagged Displays.TAG, so leftovers are removed on load.
 */
public final class VoidDagger {
	private static final float SCALE = 0.8F;
	/** +Y (tip) -> +Z (forward), sprite stays flat (horizontal plane). */
	private static final Quaternionf FLAT = new Quaternionf().rotationX((float) Math.PI / 2);
	/** Same, but first turned on its side, so the sprite stands upright (vertical plane). */
	private static final Quaternionf UPRIGHT = new Quaternionf().rotationX((float) Math.PI / 2).rotateY((float) Math.PI / 2);

	private final Display.ItemDisplay flat;
	private final Display.ItemDisplay upright;

	public VoidDagger(ServerLevel level, Vec3 pos, float yaw, float pitch) {
		flat = spawn(level, pos, FLAT, yaw, pitch);
		upright = spawn(level, pos, UPRIGHT, yaw, pitch);
	}

	/** Echo shard with the dagger texture (assets/minecraft/items/echo_shard.json). Show only, never given out. */
	public static ItemStack dagger() {
		ItemStack stack = new ItemStack(Items.ECHO_SHARD);
		CustomItems.setModel(stack, List.of("void_dagger"));
		return stack;
	}

	private static Display.ItemDisplay spawn(ServerLevel level, Vec3 pos, Quaternionf turn, float yaw, float pitch) {
		Display.ItemDisplay display = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		display.setItemStack(dagger());
		display.setItemTransform(ItemDisplayContext.FIXED);
		display.setBillboardConstraints(Display.BillboardConstraints.FIXED);
		display.setBrightnessOverride(Brightness.FULL_BRIGHT);
		display.setPosRotInterpolationDuration(1);
		display.setTransformation(new Transformation(null, new Quaternionf(turn), new Vector3f(SCALE, SCALE, SCALE), null));
		display.snapTo(pos.x, pos.y, pos.z, yaw, pitch);
		level.addFreshEntity(display);
		display.addTag(Displays.TAG); // after adding, so the leftover check on load doesn't remove it right away
		return display;
	}

	/** Yaw of a direction, as Minecraft counts it (0 = +Z, 90 = -X). */
	public static float yawOf(Vec3 dir) {
		return (float) (Mth.atan2(-dir.x, dir.z) * Mth.RAD_TO_DEG);
	}

	/** Pitch of a direction, as Minecraft counts it (positive = down). */
	public static float pitchOf(Vec3 dir) {
		return (float) (-Mth.atan2(dir.y, dir.horizontalDistance()) * Mth.RAD_TO_DEG);
	}

	public void moveTo(Vec3 pos, float yaw, float pitch) {
		for (Display.ItemDisplay display : List.of(flat, upright)) {
			display.snapTo(pos.x, pos.y, pos.z, yaw, pitch);
		}
	}

	public Vec3 position() {
		return flat.position();
	}

	/** True if a display is gone (unloaded, killed) or in another dimension than the level. */
	public boolean isBroken(ServerLevel level) {
		return flat.isRemoved() || upright.isRemoved() || flat.level() != level || upright.level() != level;
	}

	public void discard() {
		flat.discard();
		upright.discard();
	}
}
