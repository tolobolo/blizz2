package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.Gem;
import com.emrys.blizz_smp.gem.Gems;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gem primary = left-click. The client sends a punch packet once per left-click press (air, mob or block; after the
 * attack / start-mining packet), never for right-click, so it is the left-click signal. No Fabric event for it.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public class ServerGamePacketListenerImplMixin {
	@Shadow public ServerPlayer player;

	@Inject(method = "handlePunch", at = @At("TAIL"))
	private void blizz_smp$gemPrimary(ServerboundPunchPacket packet, CallbackInfo ci) {
		ItemStack main = player.getMainHandItem();
		Gem gem = Gems.of(main);
		if (gem != null && gem == Gems.gemOf(player) && !player.isSpectator()) {
			gem.attack(player, main);
		}
	}
}
