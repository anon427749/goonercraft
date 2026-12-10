package com.goonercraft.genderfluid;

import com.goonercraft.Main;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.item.CondomItem;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/// The condom garter of a player who is a girl (Gender Fluid): three slots of his inventory for used condoms, like a
/// girl's garter ([AbstractGirlNpcEntity#TROPHY_FIRST]); they hang on her left thigh ([GenderFluid] writes them into
/// [com.goonercraft.entity.BaseGirlEntity#PLAYER_TROPHIES]). The slots are in every inventory menu
/// (mixin.PortInventoryMenuMixin) left of the inventory, but only there and usable while he is a girl. Kept on death.
public final class GarterSlots {
   public static final int COUNT = 3;
   /// Where the slots sit: a column left of the survival inventory.
   public static final int X = -20;
   public static final int Y = 8;
   /// The same column left of the creative screen's inventory tab.
   public static final int CREATIVE_Y = 22;

   /// One of the garter's slots (for the creative tab, which lays the inventory out again).
   public static boolean isGarter(Slot slot) {
      return slot instanceof GarterSlot;
   }

   /// The `i`th garter slot's index among them (0..), -1 for any other slot.
   public static int garterIndex(Slot slot) {
      return slot instanceof GarterSlot ? slot.getContainerSlot() : -1;
   }
   static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Main.MODID));
   public static final DeferredHolder<AttachmentType<?>, AttachmentType<List<ItemStack>>> GARTER = ATTACHMENTS.register("girl_garter",
      () -> AttachmentType.<List<ItemStack>>builder(() -> empty())
         .serialize(ItemStack.OPTIONAL_CODEC.listOf().fieldOf("items"), list -> list.stream().anyMatch(stack -> !stack.isEmpty()))
         .copyOnDeath()
         .build());

   private GarterSlots() {
   }

   public static void register(IEventBus modBus) {
      ATTACHMENTS.register(modBus);
   }

   static List<ItemStack> empty() {
      List<ItemStack> list = new ArrayList<>();
      for (int i = 0; i < COUNT; i++) {
         list.add(ItemStack.EMPTY);
      }

      return list;
   }

   public static ItemStack get(Player player, int i) {
      List<ItemStack> list = player.getData(GARTER);
      return i < list.size() ? list.get(i) : ItemStack.EMPTY;
   }

   static void set(Player player, int i, ItemStack stack) {
      List<ItemStack> list = new ArrayList<>(player.getData(GARTER));
      while (list.size() < COUNT) {
         list.add(ItemStack.EMPTY);
      }

      list.set(i, stack);
      player.setData(GARTER, list);
   }

   /// `loads/rgb` per slot, like a girl's garter ([AbstractGirlNpcEntity#TROPHIES]).
   static String look(Player player) {
      StringBuilder out = new StringBuilder();
      for (int i = 0; i < COUNT; i++) {
         if (i > 0) {
            out.append(',');
         }

         ItemStack stack = get(player, i);
         out.append(AbstractGirlNpcEntity.isTrophy(stack) ? CondomItem.fills(stack) + "/" + CondomItem.latexRgb(stack) : "0");
      }

      return out.toString();
   }

   /// The slots of the menu (added by the inventory mixin).
   public static List<Slot> slots(Player owner) {
      List<Slot> slots = new ArrayList<>();
      Store store = new Store(owner);
      for (int i = 0; i < COUNT; i++) {
         slots.add(new GarterSlot(store, i, X, Y + i * 18, owner));
      }

      return slots;
   }

   static final class GarterSlot extends Slot {
      final Player owner;

      GarterSlot(Container container, int index, int x, int y, Player owner) {
         super(container, index, x, y);
         this.owner = owner;
      }

      @Override
      public boolean isActive() {
         return GenderFluid.girlOf(this.owner) != null;
      }

      @Override
      public boolean mayPlace(ItemStack stack) {
         return this.isActive() && AbstractGirlNpcEntity.isTrophy(stack);
      }

      @Override
      public boolean mayPickup(Player player) {
         return this.isActive();
      }

      @Override
      public int getMaxStackSize() {
         return 1;
      }

      /// Empty: the condom outline, as on a girl's own garter slots.
      @Override
      public net.minecraft.resources.Identifier getNoItemIcon() {
         return com.goonercraft.item.DickSlot.EMPTY_ICON;
      }
   }

   /// The three stacks as a container, read from and written to his attachment.
   static final class Store implements Container {
      final Player owner;

      Store(Player owner) {
         this.owner = owner;
      }

      @Override
      public int getContainerSize() {
         return COUNT;
      }

      @Override
      public boolean isEmpty() {
         for (int i = 0; i < COUNT; i++) {
            if (!get(this.owner, i).isEmpty()) {
               return false;
            }
         }

         return true;
      }

      @Override
      public ItemStack getItem(int slot) {
         return get(this.owner, slot);
      }

      @Override
      public ItemStack removeItem(int slot, int count) {
         ItemStack stack = get(this.owner, slot);
         if (stack.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
         }

         ItemStack taken = stack.copyWithCount(Math.min(count, stack.getCount()));
         ItemStack rest = stack.copyWithCount(stack.getCount() - taken.getCount());
         set(this.owner, slot, rest.isEmpty() ? ItemStack.EMPTY : rest);
         return taken;
      }

      @Override
      public ItemStack removeItemNoUpdate(int slot) {
         ItemStack stack = get(this.owner, slot);
         set(this.owner, slot, ItemStack.EMPTY);
         return stack;
      }

      @Override
      public void setItem(int slot, ItemStack stack) {
         set(this.owner, slot, stack);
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
         this.owner.setData(GARTER, empty());
      }
   }
}
