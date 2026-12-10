package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.compat.PortSide;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler;

/// Drop-in replacement for the removed Forge `ItemStackHandler` (1.12 API kept: `getSlots`, `getStackInSlot`,
/// `setStackInSlot`, `insertItem`, `extractItem`, `getSlotLimit`, `isItemValid`), built on NeoForge's
/// `ItemStacksResourceHandler` so it can be exposed as the `Capabilities.Item.ENTITY` capability.
///
/// Saving: old `nbt.setTag("inventory", inv.serializeNBT())` → `inv.serialize(output.child("inventory"))`,
/// old `inv.deserializeNBT(nbt.getCompoundTag("inventory"))` → `inv.deserialize(input.childOrEmpty("inventory"))`.
public class PortItemStackHandler extends ItemStacksResourceHandler {
   /// The size it was made with: loading a shorter list (saved before slots were added) pads it back up, see [#padToSize].
   private final int minSize;

   public PortItemStackHandler(int size) {
      super(size);
      this.minSize = size;
   }

   /// Loaded lists replace the stacks wholesale (and with them the size); a list saved with fewer slots gets empty ones.
   private void padToSize() {
      if (this.stacks.size() < this.minSize) {
         NonNullList<ItemStack> padded = NonNullList.withSize(this.minSize, ItemStack.EMPTY);
         for (int i = 0; i < this.stacks.size(); i++) {
            padded.set(i, this.stacks.get(i));
         }

         this.setStacks(padded);
      }
   }

   @Override
   public void deserialize(ValueInput input) {
      super.deserialize(input);
      this.padToSize();
   }

   @Override
   protected void setStacks(NonNullList<ItemStack> stacks) {
      super.setStacks(stacks);
      if (this.minSize > 0) {
         this.padToSize();
      }
   }

   public int getSlots() {
      return this.size();
   }

   /// The live stack in the slot (like the old handler, callers must not mutate it unless they mean to).
   public ItemStack getStackInSlot(int slot) {
      return this.stacks.get(slot);
   }

   public void setStackInSlot(int slot, ItemStack stack) {
      ItemStack previous = this.stacks.set(slot, stack);
      this.onContentsChanged(slot, previous);
   }

   public int getSlotLimit(int slot) {
      return 64;
   }

   public boolean isItemValid(int slot, ItemStack stack) {
      return true;
   }

   protected int getStackLimit(int slot, ItemStack stack) {
      return Math.min(this.getSlotLimit(slot), stack.getMaxStackSize());
   }

   /// Old `ItemStackHandler.insertItem`: returns the remainder that did not fit.
   public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
      if (stack.isEmpty()) {
         return ItemStack.EMPTY;
      }

      if (!this.isItemValid(slot, stack)) {
         return stack;
      }

      ItemStack existing = this.stacks.get(slot);
      int limit = this.getStackLimit(slot, stack);
      if (!existing.isEmpty()) {
         if (!ItemStack.isSameItemSameComponents(stack, existing)) {
            return stack;
         }

         limit -= existing.getCount();
      }

      if (limit <= 0) {
         return stack;
      }

      boolean reachedLimit = stack.getCount() > limit;
      if (!simulate) {
         if (existing.isEmpty()) {
            this.setStackInSlot(slot, reachedLimit ? stack.copyWithCount(limit) : stack);
         } else {
            ItemStack previous = existing.copy();
            existing.grow(reachedLimit ? limit : stack.getCount());
            this.onContentsChanged(slot, previous);
         }
      }

      return reachedLimit ? stack.copyWithCount(stack.getCount() - limit) : ItemStack.EMPTY;
   }

   /// Old `ItemStackHandler.extractItem`: returns what was (or would be) removed.
   public ItemStack extractItem(int slot, int amount, boolean simulate) {
      if (amount == 0) {
         return ItemStack.EMPTY;
      }

      ItemStack existing = this.stacks.get(slot);
      if (existing.isEmpty()) {
         return ItemStack.EMPTY;
      }

      int toExtract = Math.min(amount, existing.getMaxStackSize());
      if (existing.getCount() <= toExtract) {
         if (!simulate) {
            this.setStackInSlot(slot, ItemStack.EMPTY);
            return existing;
         }

         return existing.copy();
      }

      if (!simulate) {
         this.setStackInSlot(slot, existing.copyWithCount(existing.getCount() - toExtract));
      }

      return existing.copyWithCount(toExtract);
   }

   /// Old `serializeNBT()`: the contents as a tag (`{"stacks": [...]}`, same layout as [#serialize]).
   public CompoundTag serializeNBT(HolderLookup.Provider registries) {
      CompoundTag tag = new CompoundTag();
      this.codec.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), this.stacks).result()
         .ifPresent(list -> tag.put(VALUE_IO_KEY, list));
      return tag;
   }

   /// Old `serializeNBT()` using the running server's (or the client level's) registries.
   public CompoundTag serializeNBT() {
      return this.serializeNBT(portRegistries());
   }

   /// Old `deserializeNBT(tag)`; a tag without contents leaves the handler unchanged.
   public void deserializeNBT(HolderLookup.Provider registries, CompoundTag tag) {
      Tag list = tag == null ? null : tag.get(VALUE_IO_KEY);
      if (list != null) {
         this.codec.parse(registries.createSerializationContext(NbtOps.INSTANCE), list).result().ifPresent(this::setStacks);
      }
   }

   /// Old `deserializeNBT(tag)` using the running server's (or the client level's) registries.
   public void deserializeNBT(CompoundTag tag) {
      this.deserializeNBT(portRegistries(), tag);
   }

   private static HolderLookup.Provider portRegistries() {
      MinecraftServer server = PortSide.server();
      if (server != null) {
         return server.registryAccess();
      }

      if (PortSide.isClientDist()) {
         HolderLookup.Provider client = PortEntityClient.registries();
         if (client != null) {
            return client;
         }
      }

      throw new IllegalStateException("No registries available to (de)serialize items");
   }

   /// Old `serializeNBT()` written into a child of the given output.
   public void portSave(ValueOutput output, String key) {
      this.serialize(output.child(key));
   }

   /// Old `deserializeNBT(nbt.getCompoundTag(key))`.
   public void portLoad(ValueInput input, String key) {
      this.deserialize(input.childOrEmpty(key));
   }
}
