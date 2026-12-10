package com.goonercraft.entity;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * <b>Role.</b> Base class for the bee girls ({@link BeeEntity} NPC and its
 * variants): a girl that doubles as a 27-slot chest inventory ({@link IInventory}
 * delegating to {@link #inventory}) and carries the synced "has a chest" flag
 * ({@link #HAS_CHEST}). {@link BeeEntity} adds its own {@code TAMED} flag.
 */
/// 1.12 `IInventory` → 26.3 [Container]. The old method names stay (and are what the Container methods call), so
/// subclasses overriding e.g. `setInventorySlotContents` still take effect.
public abstract class BeeEntityBase extends BaseGirlEntity implements Container {
   /// Carries a chest (1.12 `cc.H`, NBT `hasChest`): shows the chest idle and enables the chest button.
   public static final EntityDataAccessor<Boolean> HAS_CHEST = SynchedEntityData.defineId(BeeEntityBase.class, EntityDataSerializers.BOOLEAN);
   /// Old Forge `ItemStackHandler(27)`; exposed as `Capabilities.Item.ENTITY` (see [PortEntitySetup]).
   public PortItemStackHandler inventory = new PortItemStackHandler(27);

   protected BeeEntityBase(EntityType<? extends BeeEntityBase> type, Level world) {
      super(type, world);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(HAS_CHEST, false);
   }

   public int getSizeInventory() {
      return 27;
   }

   @Override
   public boolean isEmpty() {
      return false;
   }

   public ItemStack getStackInSlot(int slot) {
      return slot >= this.inventory.getSlots() ? ItemStack.EMPTY : this.inventory.getStackInSlot(slot);
   }

   public ItemStack decrStackSize(int slot, int amount) {
      return this.inventory.extractItem(slot, amount, false);
   }

   public ItemStack removeStackFromSlot(int slot) {
      return this.inventory.extractItem(slot, this.inventory.getStackInSlot(slot).getCount(), false);
   }

   public void setInventorySlotContents(int slot, ItemStack stack) {
      this.inventory.setStackInSlot(slot, stack);
   }

   public int getInventoryStackLimit() {
      return 64;
   }

   public void markDirty() {
   }

   public boolean isUsableByPlayer(Player player) {
      return true;
   }

   public void openInventory(Player player) {
   }

   public void closeInventory(Player player) {
   }

   public boolean isItemValidForSlot(int slot, ItemStack stack) {
      return true;
   }

   public int getField(int id) {
      return id;
   }

   public void setField(int id, int value) {
   }

   public int getFieldCount() {
      return 0;
   }

   public void clear() {
   }

   // ---- 26.3 Container, delegating to the 1.12 names ----

   @Override
   public int getContainerSize() {
      return this.getSizeInventory();
   }

   @Override
   public ItemStack getItem(int slot) {
      return this.getStackInSlot(slot);
   }

   @Override
   public ItemStack removeItem(int slot, int count) {
      return this.decrStackSize(slot, count);
   }

   @Override
   public ItemStack removeItemNoUpdate(int slot) {
      return this.removeStackFromSlot(slot);
   }

   @Override
   public void setItem(int slot, ItemStack itemStack) {
      this.setInventorySlotContents(slot, itemStack);
   }

   @Override
   public int getMaxStackSize() {
      return this.getInventoryStackLimit();
   }

   @Override
   public void setChanged() {
      this.markDirty();
   }

   @Override
   public boolean stillValid(Player player) {
      return this.isUsableByPlayer(player);
   }

   @Override
   public void startOpen(ContainerUser containerUser) {
      if (containerUser instanceof Player player) {
         this.openInventory(player);
      }
   }

   @Override
   public void stopOpen(ContainerUser containerUser) {
      if (containerUser instanceof Player player) {
         this.closeInventory(player);
      }
   }

   @Override
   public boolean canPlaceItem(int slot, ItemStack itemStack) {
      return this.isItemValidForSlot(slot, itemStack);
   }

   @Override
   public void clearContent() {
      this.clear();
   }

}
