package com.emrys.blizz_smp.gem;

import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** All gem types. To add a gem: make a Gem subclass, add a field here and put it in ALL. */
public final class Gems {
	public static final Gem STRENGTH_GEM = new StrengthGem();
	public static final Gem SPEED_GEM = new SpeedGem();
	public static final Gem BUFF_GEM = new BuffGem();
	public static final Gem GRAVITY_GEM = new GravityGem();
	public static final Gem FIRE_GEM = new FireGem();
	public static final Gem VOID_GEM = new VoidGem();
	public static final Gem SHADOW_GEM = new ShadowGem();
	public static final Gem VILLAGE_GEM = new VillageGem();
	public static final Gem VAMPIRE_GEM = new VampireGem();
	public static final Gem TURTLE_GEM = new TurtleGem();
	public static final Gem HEART_GEM = new HeartGem();
	public static final Gem ARCHER_GEM = new ArcherGem();
	public static final Gem ICE_GEM = new IceGem();
	public static final Gem VITALITY_GEM = new VitalityGem();
	public static final Gem UNDEAD_GEM = new UndeadGem();
	public static final Gem STORM_GEM = new StormGem();
	public static final Gem EXPLOSION_GEM = new ExplosionGem();

	/** Every gem type a player can have. */
	public static final List<Gem> ALL = List.of(STRENGTH_GEM, SPEED_GEM, BUFF_GEM, GRAVITY_GEM, FIRE_GEM, VOID_GEM, SHADOW_GEM, VILLAGE_GEM, VAMPIRE_GEM, TURTLE_GEM, HEART_GEM, ARCHER_GEM, ICE_GEM, VITALITY_GEM, UNDEAD_GEM, STORM_GEM, EXPLOSION_GEM);

	private Gems() {
	}

	/** Short name used in commands, e.g. "strength" for strength_gem. */
	public static String nameOf(Gem gem) {
		return gem.id().replace("_gem", "");
	}

	/** The gem type of this item, or null if it isn't a gem. */
	public static @Nullable Gem of(ItemStack stack) {
		String id = CustomItems.idOf(stack);
		if (id == null) {
			return null;
		}
		for (Gem gem : ALL) {
			if (gem.id().equals(id)) {
				return gem;
			}
		}
		return null;
	}

	public static boolean isGem(ItemStack stack) {
		return of(stack) != null;
	}

	/** The player's gem type, or null if they have none yet. */
	public static @Nullable Gem gemOf(ServerPlayer player) {
		String id = GemData.get(player).gem();
		for (Gem gem : ALL) {
			if (gem.dataId().equals(id)) {
				return gem;
			}
		}
		return null;
	}

	public static Gem randomGemExcept(@Nullable Gem except, RandomSource random) {
		List<Gem> choices = ALL.stream().filter(g -> g != except).toList();
		if (choices.isEmpty()) {
			choices = ALL;
		}
		return choices.get(random.nextInt(choices.size()));
	}
}
