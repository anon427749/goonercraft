package com.goonercraft.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/// Creative inventory clicks set slots by index and the server only takes 1..45 (up to the offhand); the
/// [com.goonercraft.item.DickSlot] comes after the offhand, so the last valid index is the menu's last slot.
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PortCreativeSlotPacketMixin {
   @Shadow
   public ServerPlayer player;

   @ModifyConstant(method = "handleSetCreativeModeSlot", constant = @Constant(intValue = 45))
   private int portLastCreativeSlot(int last) {
      return Math.max(last, this.player.inventoryMenu.slots.size() - 1);
   }
}
