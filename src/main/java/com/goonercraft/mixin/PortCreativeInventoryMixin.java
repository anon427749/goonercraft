package com.goonercraft.mixin;

import com.goonercraft.item.DickSlot;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/// The creative inventory tab lays the inventory slots out by index; the [DickSlot] (after the offhand) would land on the
/// hotbar - it goes left of the offhand instead. A girl's garter slots go on their panel left of the tab (GenderFluidClient).
@Mixin(CreativeModeInventoryScreen.class)
public abstract class PortCreativeInventoryMixin {
   private static final String SLOT_WRAPPER = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$SlotWrapper;<init>(Lnet/minecraft/world/inventory/Slot;III)V";

   @ModifyArg(method = "selectTab", at = @At(value = "INVOKE", target = SLOT_WRAPPER), index = 2)
   private int portDickSlotX(Slot target, int index, int x, int y) {
      return target instanceof DickSlot ? DickSlot.CREATIVE_X : com.goonercraft.genderfluid.GarterSlots.isGarter(target) ? com.goonercraft.genderfluid.GarterSlots.X : x;
   }

   @ModifyArg(method = "selectTab", at = @At(value = "INVOKE", target = SLOT_WRAPPER), index = 3)
   private int portDickSlotY(Slot target, int index, int x, int y) {
      int garter = com.goonercraft.genderfluid.GarterSlots.garterIndex(target);
      return target instanceof DickSlot ? DickSlot.CREATIVE_Y : garter >= 0 ? com.goonercraft.genderfluid.GarterSlots.CREATIVE_Y + garter * 18 : y;
   }
}
