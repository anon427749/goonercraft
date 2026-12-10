package com.goonercraft.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Vanilla 3x9 girl chest container: 27 girl inventory slots on top, the
 * player's 27+9 inventory below. Used by {@link GirlInventoryContainerGui} for
 * Luna's chest. Instances self-register in the static {@link #containers} list
 * so the GUI can locate the right container when saving on close.
 * <p>
 * Runs on both sides (vanilla container sync); shift-click moves items between
 * the girl's 27 slots and the player inventory.
 */
public class GirlInventoryContainer extends AbstractContainerMenu {
   private final Container inventory;
   private final int slotIndex;
   public static List<GirlInventoryContainer> containers = new ArrayList<>();
   public UUID girlUUID;

   public GirlInventoryContainer(int containerId, Container playerInventory, Container girlInventory, Player player, UUID uuid) {
      super(GuiHandler.PORT_INVENTORY_MENU.get(), containerId);
      this.girlUUID = uuid;
      containers.add(this);
      // the client may not find the entity; keep the slot layout identical to the server's
      if (girlInventory == null) {
         girlInventory = new SimpleContainer(27);
      }

      this.inventory = girlInventory;
      girlInventory.startOpen(player);
      this.slotIndex = 3;
      byte yOffset = -18;

      for (int row = 0; row < 3; row++) {
         for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(girlInventory, col + row * 9, 8 + col * 18, 18 + row * 18));
         }
      }

      for (int row2 = 0; row2 < 3; row2++) {
         for (int col2 = 0; col2 < 9; col2++) {
            this.addSlot(new Slot(playerInventory, col2 + row2 * 9 + 9, 8 + col2 * 18, 103 + row2 * 18 + yOffset));
         }
      }

      for (int i = 0; i < 9; i++) {
         this.addSlot(new Slot(playerInventory, i, 8 + i * 18, 143));
      }
   }

   @Override
   public boolean stillValid(Player player) {
      return this.inventory.stillValid(player);
   }

   /**
    * Standard shift-click between the girl's 27 slots (indices 0..26) and the
    * player's inventory; backwards-merge into the player side, forward-merge
    * into the girl side.
    */
   @Override
   public ItemStack quickMoveStack(Player player, int index) {
      ItemStack copy = ItemStack.EMPTY;
      Slot slot = this.slots.get(index);
      if (slot != null && slot.hasItem()) {
         ItemStack stack = slot.getItem();
         copy = stack.copy();
         if (index < this.slotIndex * 9) {
            if (!this.moveItemStackTo(stack, this.slotIndex * 9, this.slots.size(), true)) {
               return ItemStack.EMPTY;
            }
         } else if (!this.moveItemStackTo(stack, 0, this.slotIndex * 9, false)) {
            return ItemStack.EMPTY;
         }

         if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
         } else {
            slot.setChanged();
         }
      }

      return copy;
   }

   @Override
   public void removed(Player player) {
      super.removed(player);
      this.inventory.stopOpen(player);
   }

   public Container getInventoryRef() {
      return this.inventory;
   }

}
