package com.emrys.blizz_smp.mixin;

import com.emrys.blizz_smp.gem.ShadowGem;
import com.mojang.datafixers.util.Pair;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Shadow gem true invisibility: other players get empty armor/hand slots for a hidden player.
 * The server only sends this packet about a player to OTHER players (never to the player themselves).
 */
@Mixin(ClientboundSetEquipmentPacket.class)
public class ClientboundSetEquipmentPacketMixin {
	@Shadow @Final @Mutable private List<Pair<EquipmentSlot, ItemStack>> slots;

	@Inject(method = "<init>(ILjava/util/List;)V", at = @At("RETURN"))
	private void blizz_smp$hideEquipment(int entity, List<Pair<EquipmentSlot, ItemStack>> slots, CallbackInfo ci) {
		if (ShadowGem.isHiddenId(entity)) {
			this.slots = slots.stream().map(p -> Pair.of(p.getFirst(), ItemStack.EMPTY)).toList();
		}
	}
}
