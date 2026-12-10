package com.goonercraft.menu;

import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.item.DickSlot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.equipment.Equippable;
import net.neoforged.neoforge.transfer.IndexModifier;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.StacksResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ResourceHandlerSlot;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/**
 * A girl-equipment slot bound to the girl's forge item handler, enforcing
 * per-slot item types: swords/tools, bows, armor by body part, or the fishing
 * rod (Luna only), and the condom garter's trophies (filled condoms, one each).
 * {@link TrophyFrames} draws the garter column's frames on the screens.
 * <p>
 * Runs on both sides; {@link #isItemValid} is what keeps e.g. food out of the
 * weapon slot. The enum {@link b} maps slot ids 0..9 to their types.
 */
public class GirlInventorySlot extends ResourceHandlerSlot {
   public GirlInventorySlot.SlotType slotType;

   public GirlInventorySlot(GirlInventorySlot.SlotType slotType, ResourceHandler<ItemResource> itemHandler, int index, int xPosition, int yPosition) {
      super(itemHandler, portIndexModifier(itemHandler), index, xPosition, yPosition);
      this.slotType = slotType;
   }

   /// Old `SlotItemHandler` wrote straight into the handler; use the handler's own setter when it has one.
   @SuppressWarnings("unchecked")
   static IndexModifier<ItemResource> portIndexModifier(ResourceHandler<ItemResource> handler) {
      if (handler instanceof StacksResourceHandler<?, ?> stacks) {
         StacksResourceHandler<?, ItemResource> typed = (StacksResourceHandler<?, ItemResource>)stacks;
         return typed::set;
      }

      return (index, resource, amount) -> {
         try (Transaction tx = Transaction.openRoot()) {
            ItemResource current = handler.getResource(index);
            int currentAmount = handler.getAmountAsInt(index);
            if (!current.isEmpty() && currentAmount > 0) {
               handler.extract(index, current, currentAmount, tx);
            }

            if (!resource.isEmpty() && amount > 0) {
               handler.insert(index, resource, amount, tx);
            }

            tx.commit();
         }
      };
   }

   /**
    * Whether the stack fits the slot type for the given slot id.
    *
    * @param stack the stack to test
    * @param slotId the girl slot id (0=weapon, 1=bow, 2=helmet, 3=chestplate,
    *              4=pants, 5=shoes, 6=rod, 7..9=garter, 10=arrows)
    */
   public static boolean isSlotCompatible(ItemStack stack, int slotId) {
      return isSlotTypeCompatible(stack, GirlInventorySlot.SlotType.getSlotType(slotId));
   }

   /// The girl wearing what goes in here (set by the menus): gear put on her plays its equip sound, as on a player.
   public net.minecraft.world.entity.LivingEntity owner;

   @Override
   public void setByPlayer(ItemStack stack, ItemStack previous) {
      super.setByPlayer(stack, previous);
      if (this.owner == null || this.owner.level().isClientSide() || stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, previous)) {
         return;
      }

      if (this.slotType == GirlInventorySlot.SlotType.TROPHY) {   // hung on her garter: a strap and a squish
         this.owner.level().playSound(null, this.owner.getX(), this.owner.getY(), this.owner.getZ(), net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER, this.owner.getSoundSource(), 1.0F, 1.2F);
         this.owner.level().playSound(null, this.owner.getX(), this.owner.getY(), this.owner.getZ(), net.minecraft.sounds.SoundEvents.SLIME_SQUISH_SMALL, this.owner.getSoundSource(), 0.8F, 1.3F);
         return;
      }

      Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
      net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> sound = equippable != null ? equippable.equipSound()
         : this.slotType == GirlInventorySlot.SlotType.WEAPON || this.slotType == GirlInventorySlot.SlotType.BOW ? net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_GENERIC
         : net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER;
      this.owner.level().playSound(null, this.owner.getX(), this.owner.getY(), this.owner.getZ(), sound, this.owner.getSoundSource(), 1.0F, 1.0F);
   }

   /// A garter slot she hasn't offered him yet: takes nothing and isn't shown (the screens draw padlocks there).
   public boolean locked;

   @Override
   public boolean mayPlace(ItemStack stack) {
      return !this.locked && isSlotTypeCompatible(stack, this.slotType);
   }

   @Override
   public boolean isActive() {
      return !this.locked && super.isActive();
   }

   @Override
   public int getMaxStackSize() {
      return this.slotType == GirlInventorySlot.SlotType.TROPHY ? 1 : super.getMaxStackSize();
   }

   @Override
   public int getMaxStackSize(ItemStack stack) {
      return this.slotType == GirlInventorySlot.SlotType.TROPHY ? 1 : super.getMaxStackSize(stack);
   }

   @Override
   public Identifier getNoItemIcon() {
      // what goes in it, as Minecraft's own empty slots show it (the bow and the rod have no vanilla icon: ours)
      return switch (this.slotType) {
         case TROPHY -> DickSlot.EMPTY_ICON;
         case WEAPON -> Identifier.withDefaultNamespace("container/slot/sword");
         case HELMET -> Identifier.withDefaultNamespace("container/slot/helmet");
         case CHEST_PLATE -> Identifier.withDefaultNamespace("container/slot/chestplate");
         case PANTS -> Identifier.withDefaultNamespace("container/slot/leggings");
         case SHOES -> Identifier.withDefaultNamespace("container/slot/boots");
         case BOW -> Identifier.fromNamespaceAndPath("goonercraft", "container/slot/bow");
         case ROD -> Identifier.fromNamespaceAndPath("goonercraft", "container/slot/fishing_rod");
         case ARROW -> Identifier.fromNamespaceAndPath("goonercraft", "container/slot/arrow");
         default -> super.getNoItemIcon();
      };
   }

   /// The garter's slots (girl slots [AbstractGirlNpcEntity#TROPHY_FIRST]..), in a column at x, y, 18 apart.
   public static GirlInventorySlot[] trophySlots(ResourceHandler<ItemResource> itemHandler, int x, int y) {
      GirlInventorySlot[] slots = new GirlInventorySlot[AbstractGirlNpcEntity.TROPHY_COUNT];
      for (int i = 0; i < slots.length; i++) {
         slots[i] = new GirlInventorySlot(GirlInventorySlot.SlotType.TROPHY, itemHandler, AbstractGirlNpcEntity.TROPHY_FIRST + i, x, y + i * 18);
      }

      return slots;
   }

   /**
    * The canonical slot-type test: the item class must match the slot type
    * (weapon = sword/axe/tool/spear/trident/mace, bow, armor matching the body part, rod, arrows).
    */
   static boolean isSlotTypeCompatible(ItemStack stack, GirlInventorySlot.SlotType slotType) {
      Item item = stack.getItem();
      switch (slotType) {
         case WEAPON:
            return stack.is(ItemTags.SWORDS)
               || stack.is(ItemTags.AXES)
               || stack.is(ItemTags.PICKAXES)
               || stack.is(ItemTags.SHOVELS)
               || stack.is(ItemTags.SPEARS)
               || item instanceof net.minecraft.world.item.TridentItem
               || item instanceof net.minecraft.world.item.MaceItem
               || stack.has(DataComponents.WEAPON);
         case BOW:
            return item instanceof BowItem || item instanceof net.minecraft.world.item.CrossbowItem;
         case HELMET:
            return portIsArmor(stack, EquipmentSlot.HEAD, ItemTags.HEAD_ARMOR);
         case CHEST_PLATE:
            return portIsArmor(stack, EquipmentSlot.CHEST, ItemTags.CHEST_ARMOR);
         case PANTS:
            return portIsArmor(stack, EquipmentSlot.LEGS, ItemTags.LEG_ARMOR);
         case SHOES:
            return portIsArmor(stack, EquipmentSlot.FEET, ItemTags.FOOT_ARMOR);
         case ROD:
            return item instanceof FishingRodItem;
         case TROPHY:
            return AbstractGirlNpcEntity.isTrophy(stack);
         case ARROW:
            return stack.is(ItemTags.ARROWS);
         default:
            return false;
      }
   }

   /// Old `item instanceof ItemArmor && armorType == slot`: armor tag, or an equippable item for that slot that gives armor.
   static boolean portIsArmor(ItemStack stack, EquipmentSlot slot, TagKey<Item> tag) {
      if (stack.is(tag)) {
         return true;
      }

      Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
      if (equippable == null || equippable.slot() != slot) {
         return false;
      }

      ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
      if (modifiers == null) {
         return false;
      }

      for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
         if (entry.attribute().equals(Attributes.ARMOR)) {
            return true;
         }
      }

      return false;
   }

   public enum SlotType {
      WEAPON(0),
      BOW(1),
      HELMET(2),
      CHEST_PLATE(3),
      PANTS(4),
      SHOES(5),
      ROD(6),
      TROPHY(AbstractGirlNpcEntity.TROPHY_FIRST),
      ARROW(AbstractGirlNpcEntity.ARROW_SLOT);

      public int id;

      public static GirlInventorySlot.SlotType getSlotType(int slotId) {
         switch (slotId) {
            case 0:
               return WEAPON;
            case 1:
               return BOW;
            case 2:
               return HELMET;
            case 3:
               return CHEST_PLATE;
            case 4:
               return PANTS;
            case 5:
               return SHOES;
            case 6:
               return ROD;
            case 7:
            case 8:
            case 9:
               return TROPHY;
            case 10:
               return ARROW;
            default:
               throw new NullPointerException("Girls don't have a slot nr. " + slotId);
         }
      }

      SlotType(int id) {
         this.id = id;
      }

   }
}
