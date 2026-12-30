package com.emrys.blizz_smp;

import com.emrys.blizz_smp.gem.GemCommand;
import com.emrys.blizz_smp.gem.GemData;
import com.emrys.blizz_smp.gem.GemKeeper;
import com.emrys.blizz_smp.gem.Lives;
import com.emrys.blizz_smp.gem.CustomItemEvents;
import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BlizzSmp implements ModInitializer {
	public static final String MOD_ID = "blizz_smp";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		GemData.init();
		CustomItemEvents.init();
		GemKeeper.init();
		Lives.init();
		GemCommand.init();
		com.emrys.blizz_smp.gem.Allies.init();
		LOGGER.info("Blizz SMP loaded.");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
