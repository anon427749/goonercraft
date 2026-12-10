package com.goonercraft.item;

import com.goonercraft.Main;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/// The dick slot of the player's inventory (roadmap 7): one condom, worn. A penetration scene takes the condom from here
/// first (else from the offhand) and puts the used one back ([com.goonercraft.entity.Pregnancy]).
///
/// The slot is added to every [net.minecraft.world.inventory.InventoryMenu] (mixin.PortInventoryMenuMixin, which also
/// shift-clicks condoms into it), drawn above the offhand slot (the main inventory is right under it) and next to the
/// offhand in the creative inventory tab (mixin.PortCreativeInventoryMixin). Its item is a player attachment ([#WORN]),
/// saved with the player and kept on death; the menu syncs it to the client like any slot.
public class DickSlot extends Slot {
   /// Where the slot sits in the survival inventory (above the offhand at 77, 62) and in the creative inventory tab
   /// (left of the offhand at 35, 20).
   public static final int X = 77;
   public static final int Y = 44;
   public static final int CREATIVE_X = 16;
   public static final int CREATIVE_Y = 20;
   public static final Identifier EMPTY_ICON = Identifier.fromNamespaceAndPath(Main.MODID, "container/slot/condom");

   static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Main.MODID));
   public static final DeferredHolder<AttachmentType<?>, AttachmentType<ItemStack>> WORN = ATTACHMENTS.register("dick_slot",
      () -> AttachmentType.builder(() -> ItemStack.EMPTY)
         .serialize(ItemStack.OPTIONAL_CODEC.fieldOf("item"), stack -> !stack.isEmpty())
         .copyOnDeath()
         .build());

   private final Player owner;

   public DickSlot(Player owner) {
      super(new Worn(owner), 0, X, Y);
      this.owner = owner;
   }

   /// Not there while he is a girl (Gender Fluid): she has no dick to put a condom on.
   @Override
   public boolean isActive() {
      return this.owner == null || com.goonercraft.genderfluid.GenderFluid.girlOf(this.owner) == null;
   }

   public static void register(IEventBus modBus) {
      ATTACHMENTS.register(modBus);
      com.goonercraft.genderfluid.GarterSlots.register(modBus);   // a girl player's garter slots
   }

   /// The condom the player wears (or EMPTY).
   public static ItemStack worn(Player player) {
      return player.getData(WORN);
   }

   public static void wear(Player player, ItemStack stack) {
      player.setData(WORN, stack);
      if (player instanceof net.minecraft.server.level.ServerPlayer server) {   // his own dick shows it right away
         com.goonercraft.networking.SelfActionPacket.sendState(server);
      }
   }

   /// Right-click with a condom (both sides, like vanilla's armor swap - `Equippable.swapWithEquipmentSlot`): it goes
   /// on and the one worn before ends up in the hand it came from; from a stack, one goes on and the old one into the
   /// inventory (or onto the floor). The hand's new item goes back through the result, so creative mode (which puts
   /// the used stack back as it was) swaps too. The same condom as the worn one: nothing to swap.
   public static net.minecraft.world.InteractionResult putOn(Player player, net.minecraft.world.InteractionHand hand) {
      ItemStack held = player.getItemInHand(hand);
      ItemStack before = worn(player);
      if (ItemStack.isSameItemSameComponents(held, before)) {
         return net.minecraft.world.InteractionResult.FAIL;
      }

      if (held.getCount() <= 1) {
         ItemStack back = before.isEmpty() ? ItemStack.EMPTY : before.copy();
         wear(player, player.isCreative() ? held.copy() : held.copyAndClear());
         return net.minecraft.world.InteractionResult.SUCCESS.heldItemTransformedTo(back);
      }

      ItemStack back = before.copy();
      wear(player, held.consumeAndReturn(1, player));
      if (!back.isEmpty() && player.level() instanceof net.minecraft.server.level.ServerLevel server && !player.getInventory().add(back)) {
         player.spawnAtLocation(server, back);
      }

      return net.minecraft.world.InteractionResult.SUCCESS.heldItemTransformedTo(held);
   }

   public static boolean fits(ItemStack stack) {
      return CondomItem.CONDOM != null && stack.is(CondomItem.CONDOM) || WardenCondomItem.is(stack);
   }

   @Override
   public boolean mayPlace(ItemStack stack) {
      return this.isActive() && fits(stack);
   }

   @Override
   public int getMaxStackSize() {
      return 1;
   }

   @Override
   public Identifier getNoItemIcon() {
      return EMPTY_ICON;
   }

   /// The slot's one item: the player's [#WORN] attachment.
   private record Worn(Player player) implements Container {
      @Override
      public int getContainerSize() {
         return 1;
      }

      @Override
      public boolean isEmpty() {
         return worn(this.player).isEmpty();
      }

      @Override
      public ItemStack getItem(int slot) {
         return worn(this.player);
      }

      @Override
      public ItemStack removeItem(int slot, int count) {
         ItemStack stack = worn(this.player);
         ItemStack taken = stack.split(count);
         wear(this.player, stack.isEmpty() ? ItemStack.EMPTY : stack);
         return taken;
      }

      @Override
      public ItemStack removeItemNoUpdate(int slot) {
         ItemStack stack = worn(this.player);
         wear(this.player, ItemStack.EMPTY);
         return stack;
      }

      @Override
      public void setItem(int slot, ItemStack stack) {
         wear(this.player, stack);
      }

      @Override
      public int getMaxStackSize() {
         return 1;
      }

      @Override
      public void setChanged() {
      }

      @Override
      public boolean stillValid(Player player) {
         return true;
      }

      @Override
      public void clearContent() {
         wear(this.player, ItemStack.EMPTY);
      }
   }
}
