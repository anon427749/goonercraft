package com.goonercraft.entity;

import javax.annotation.Nullable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;

/// 1.12 `ItemArmor` / `ItemElytra` checks on 26.3 data components (armor is "equippable in an armor slot and not a
/// glider"; the elytra is the glider).
public final class PortArmor {
   private PortArmor() {
   }

   /// Old `stack.getItem() instanceof ItemArmor`.
   public static boolean isArmor(ItemStack stack) {
      Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
      return equippable != null && equippable.slot().isArmor() && !stack.has(DataComponents.GLIDER);
   }

   /// Old `stack.getItem() instanceof ItemElytra`.
   public static boolean isElytra(ItemStack stack) {
      return stack.has(DataComponents.GLIDER);
   }

   /// Old `((ItemArmor)item).getEquipmentSlot()` (null if not armor).
   @Nullable
   public static EquipmentSlot slot(ItemStack stack) {
      return isArmor(stack) ? stack.get(DataComponents.EQUIPPABLE).slot() : null;
   }

   /// The equipment asset (old `ArmorMaterial`), e.g. `EquipmentAssets.GOLD`; null if none.
   @Nullable
   public static ResourceKey<EquipmentAsset> material(ItemStack stack) {
      Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
      return equippable == null ? null : equippable.assetId().orElse(null);
   }

   /// Armor added after 1.12 has no own variant in the girls' textures (their armor bones only have diamond, gold,
   /// iron/chainmail and leather columns). These materials use the grey iron column tinted with this RGB multiplier,
   /// the way leather is tinted with its dye. Null for the 1.12 materials.
   @Nullable
   public static float[] newerArmorTint(@Nullable ResourceKey<EquipmentAsset> material) {
      if (material == EquipmentAssets.NETHERITE) {
         return new float[]{0.42F, 0.37F, 0.39F};
      } else if (material == EquipmentAssets.COPPER) {
         return new float[]{0.98F, 0.62F, 0.45F};
      } else if (material == EquipmentAssets.TURTLE_SCUTE) {
         return new float[]{0.50F, 0.82F, 0.45F};
      }

      return null;
   }
}
