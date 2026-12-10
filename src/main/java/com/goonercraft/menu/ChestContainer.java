package com.goonercraft.menu;

import com.goonercraft.client.gui.TrophyFrames;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * Container wiring the girl's equipment inventory (weapon, bow, helmet,
 * chestplate, pants, shoes — {@link GirlInventorySlot}s bound to the girl's
 * forge {@code ITEM_HANDLER_CAPABILITY} at slot ids 0..5) together with the
 * player's own inventory. Every open instance registers itself in the static
 * {@link #containers} list, which {@link ChestContainerGui#onGuiClosed} uses to
 * snapshot the contents back to the server on close.
 * <p>
 * Rendered on the CLIENT side; the slot transfer logic in
 * {@link #transferStackInSlot} runs on both sides (vanilla container sync).
 */
public class ChestContainer extends AbstractContainerMenu {
   public BaseGirlEntity girl;
   public Slot[] girlInventorySlots;
   public UUID girlUUID;
   public static List<ChestContainer> containers = new ArrayList<>();

   public ChestContainer(int containerId, BaseGirlEntity girl, Inventory playerInventory, UUID uuid) {
      super(GuiHandler.PORT_EQUIPMENT_MENU.get(), containerId);
      this.girlUUID = uuid;
      containers.add(this);
      ResourceHandler<ItemResource> itemHandler = portItemHandler(girl);
      if (itemHandler != null) {
         this.girl = girl;
         this.girlInventorySlots = new Slot[]{
            new GirlInventorySlot(GirlInventorySlot.SlotType.WEAPON, itemHandler, GirlInventorySlot.SlotType.WEAPON.id, 31, 60),
            new GirlInventorySlot(GirlInventorySlot.SlotType.BOW, itemHandler, GirlInventorySlot.SlotType.BOW.id, 50, 60),
            new GirlInventorySlot(GirlInventorySlot.SlotType.HELMET, itemHandler, GirlInventorySlot.SlotType.HELMET.id, 72, 60),
            new GirlInventorySlot(GirlInventorySlot.SlotType.CHEST_PLATE, itemHandler, GirlInventorySlot.SlotType.CHEST_PLATE.id, 91, 60),
            new GirlInventorySlot(GirlInventorySlot.SlotType.PANTS, itemHandler, GirlInventorySlot.SlotType.PANTS.id, 110, 60),
            new GirlInventorySlot(GirlInventorySlot.SlotType.SHOES, itemHandler, GirlInventorySlot.SlotType.SHOES.id, 129, 60)
         };
         // the condom garter, in a pocket at the panel's right edge (see TrophyFrames)
         // (her bond with him must have offered it - Bond.open)
         // (always there, so both sides number the slots alike; locked and hidden until she offered it)
         if (itemHandler.size() >= AbstractGirlNpcEntity.TROPHY_FIRST + AbstractGirlNpcEntity.TROPHY_COUNT) {
            boolean locked = !com.goonercraft.progress.Bond.isOpen(playerInventory.player, girl, "garter");
            GirlInventorySlot[] garter = GirlInventorySlot.trophySlots(itemHandler, TrophyFrames.X, TrophyFrames.Y);
            for (GirlInventorySlot slot : garter) {
               slot.locked = locked;
            }

            this.girlInventorySlots = Stream.concat(Arrays.stream(this.girlInventorySlots), Arrays.stream(garter)).toArray(Slot[]::new);
         }

         // her quiver, in a pocket left of the panel (see TrophyFrames)
         if (itemHandler.size() > AbstractGirlNpcEntity.ARROW_SLOT) {
            this.girlInventorySlots = Stream.concat(Arrays.stream(this.girlInventorySlots), Stream.of(new GirlInventorySlot(GirlInventorySlot.SlotType.ARROW, itemHandler,
               AbstractGirlNpcEntity.ARROW_SLOT, TrophyFrames.QUIVER_X, TrophyFrames.QUIVER_Y))).toArray(Slot[]::new);
         }

         for (Slot slot : this.girlInventorySlots) {   // putting gear on her sounds like putting it on
            ((GirlInventorySlot)slot).owner = girl;
         }

         ArrayList<Slot> slots = new ArrayList<>();

         for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
               slots.add(new Slot(playerInventory, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
            }
         }

         for (int i = 0; i < 9; i++) {
            slots.add(new Slot(playerInventory, i, 8 + i * 18, 142));
         }

         for (Slot slot : this.girlInventorySlots) {
            this.addSlot(slot);
         }

         for (Slot slot2 : slots) {
            this.addSlot(slot2);
         }
      }
   }

   /// Old `hasCapability(ITEM_HANDLER_CAPABILITY, NORTH)` / `getCapability(...)`: the entity's item handler.
   static ResourceHandler<ItemResource> portItemHandler(BaseGirlEntity entity) {
      return entity == null ? null : entity.getCapability(Capabilities.Item.ENTITY_AUTOMATION, Direction.NORTH);
   }

   /**
    * Standard shift-click transfer between the girl's equipment slots (first
    * {@code girlInventorySlots.length} slots) and the player's inventory. Merges girl->player
    * backwards and player->girl forwards; returns the copied stack or
    * {@code EMPTY} when nothing moved.
    */
   @Override
   public ItemStack quickMoveStack(Player player, int index) {
      ItemStack copy = ItemStack.EMPTY;
      Slot slot = this.slots.get(index);
      if (slot != null && slot.hasItem()) {
         ItemStack stack = slot.getItem();
         copy = stack.copy();
         int girlSlots = this.slots.size() - player.getInventory().getNonEquipmentItems().size();
         if (index < girlSlots) {
            if (!this.moveItemStackTo(stack, girlSlots, this.slots.size(), true)) {
               return ItemStack.EMPTY;
            }
         } else if (!this.moveItemStackTo(stack, 0, girlSlots, false)) {
            return ItemStack.EMPTY;
         }

         if (stack.getCount() == 0) {
            slot.setByPlayer(ItemStack.EMPTY);
         } else {
            slot.setChanged();
         }

         slot.onTake(player, stack);
      }

      return copy;
   }

   @Override
   public void setItem(int slot, int stateId, ItemStack stack) {
      super.setItem(slot, stateId, stack);
   }

   @Override
   public boolean stillValid(Player player) {
      return this.girl == null || this.girl.isAlive() && !this.girl.isRemoved();   // she died: her equipment menu closes
   }

   @Override
   public void removed(Player player) {
      super.removed(player);
   }

}
