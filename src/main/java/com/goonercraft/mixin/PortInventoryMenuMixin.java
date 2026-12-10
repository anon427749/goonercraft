package com.goonercraft.mixin;

import com.goonercraft.item.DickSlot;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/// Adds the [DickSlot] to the player's inventory (as the last slot, after the offhand) and shift-clicks condoms into it (with the equip sound).
@Mixin(InventoryMenu.class)
public abstract class PortInventoryMenuMixin extends AbstractCraftingMenu {
   private PortInventoryMenuMixin(MenuType<?> menuType, int containerId, int width, int height) {
      super(menuType, containerId, width, height);
   }

   @Inject(method = "<init>", at = @At("TAIL"))
   private void portAddDickSlot(Inventory inventory, boolean active, Player owner, CallbackInfo ci) {
      this.addSlot(new DickSlot(owner));
      com.goonercraft.genderfluid.GarterSlots.slots(owner).forEach(this::addSlot);   // a girl player's garter (Gender Fluid)
   }

   /// Shift-click: a condom from the inventory, hotbar or offhand goes on (one, the slot holds one); the worn one goes
   /// back to the inventory. Everything else is left to vanilla. Returns EMPTY after a move so the click doesn't repeat.
   @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
   private void portQuickMoveCondom(Player player, int slotIndex, CallbackInfoReturnable<ItemStack> cir) {
      Slot dick = null;
      for (Slot slot : this.slots) {
         if (slot instanceof DickSlot) {
            dick = slot;
         }
      }

      Slot clicked = this.slots.get(slotIndex);
      if (dick == null || !clicked.hasItem()) {
         return;
      }

      ItemStack stack = clicked.getItem();
      ItemStack before = stack.copy();
      if (clicked == dick) {
         if (!this.moveItemStackTo(stack, InventoryMenu.INV_SLOT_START, InventoryMenu.USE_ROW_SLOT_END, false)) {
            cir.setReturnValue(ItemStack.EMPTY);
            return;
         }
      } else if (slotIndex >= InventoryMenu.INV_SLOT_START && slotIndex <= InventoryMenu.SHIELD_SLOT && DickSlot.fits(stack) && !dick.hasItem()) {
         if (!this.moveItemStackTo(stack, dick.index, dick.index + 1, false)) {
            return;
         }

         // the same equip sound as putting one on with a right-click (CondomItem#use)
         if (!player.level().isClientSide()) {
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1.0F, 1.2F);
         }
      } else {
         return;
      }

      if (stack.isEmpty()) {
         clicked.setByPlayer(ItemStack.EMPTY, before);
      } else {
         clicked.setChanged();
      }

      cir.setReturnValue(ItemStack.EMPTY);
   }
}
