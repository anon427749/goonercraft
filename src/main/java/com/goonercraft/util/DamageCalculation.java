package com.goonercraft.util;

import com.goonercraft.entity.AbstractGirlNpcEntity;
import java.util.ArrayList;
import java.util.HashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/// 1.12 `ItemArmor` + `ArmorMaterial` no longer exist: an armor piece is an item whose [Equippable] component has a
/// humanoid-armor slot and an equipment asset; that asset stands for the old material.
/**
 * <b>Role.</b> Custom armor damage reduction for NPC girls
 * ({@link AbstractGirlNpcEntity}). The constructor precomputes the vanilla
 * armor/toughness table per slot+material into {@code DamageCalculation.ArmorTable};
 * {@link #onLivingDamage} then applies the full armor formula (reduction,
 * toughness, Protection/Thorns/Fire/Blast/Feather-Falling/Projectile
 * enchantments) to damage dealt to NPC girls, and reflects Thorns damage back
 * to the attacker.
 * <p>
 * <b>Pitfall.</b> The table is keyed by {@code slot+material} strings and
 * defaulted to {@code 3} reduction / {@code 0} toughness on a miss — an
 * unseeded entry silently weakens/strengthens armor instead of failing.
 */
public class DamageCalculation {
   public DamageCalculation() {
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.LEATHER, 1, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.GOLD, 2, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.CHAINMAIL, 2, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.IRON, 2, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.DIAMOND, 3, 3);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.LEATHER, 3, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.GOLD, 5, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.CHAINMAIL, 5, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.IRON, 6, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.DIAMOND, 8, 3);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.LEATHER, 2, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.GOLD, 3, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.CHAINMAIL, 4, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.IRON, 5, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.DIAMOND, 6, 3);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.LEATHER, 1, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.GOLD, 1, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.CHAINMAIL, 1, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.IRON, 2, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.DIAMOND, 3, 3);
      // Port: armor added after 1.12 (unknown materials fell back to 3 armor / 0 toughness). Vanilla defence values;
      // toughness keeps the table's +1 over vanilla that diamond has (vanilla diamond 2 → 3, netherite 3 → 4).
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.NETHERITE, 3, 4);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.NETHERITE, 8, 4);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.NETHERITE, 6, 4);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.NETHERITE, 3, 4);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.COPPER, 2, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.CHEST, EquipmentAssets.COPPER, 4, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.LEGS, EquipmentAssets.COPPER, 3, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.FEET, EquipmentAssets.COPPER, 1, 0);
      DamageCalculation.ArmorTable.calculateDamage(EquipmentSlot.HEAD, EquipmentAssets.TURTLE_SCUTE, 2, 0);
   }

   /// Old `stack.getItem() instanceof ItemArmor`: the armor component of the stack, or null.
   static Equippable portArmor(ItemStack stack) {
      Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
      if (equippable == null || equippable.slot().getType() != EquipmentSlot.Type.HUMANOID_ARMOR || equippable.assetId().isEmpty()) {
         return null;
      }

      return equippable.assetId().get() == EquipmentAssets.ELYTRA ? null : equippable;
   }

   static int portEnchantmentLevel(Level level, ResourceKey<Enchantment> key, ItemStack stack) {
      Holder<Enchantment> enchantment = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
      return EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack);
   }

   // 1.12 LivingDamageEvent (after vanilla armor) → LivingDamageEvent.Pre
   @SubscribeEvent
   public void onLivingDamage(LivingDamageEvent.Pre event) {
      if (event.getEntity() instanceof com.goonercraft.entity.BaseGirlEntity girl && girl instanceof com.goonercraft.entity.Companion companion) {
         Level level = girl.level();
         ItemStack[] armorStacks = new ItemStack[]{companion.inventory().getStackInSlot(2), companion.inventory().getStackInSlot(3), companion.inventory().getStackInSlot(4), companion.inventory().getStackInSlot(5)};
         ArrayList armorItems = new ArrayList();
         ArrayList toughnessItems = new ArrayList();

         for (ItemStack stack : armorStacks) {
            Equippable armorItem = portArmor(stack);
            if (armorItem != null) {
               armorItems.add(armorItem);
               toughnessItems.add(stack);
            }
         }

         if (armorItems.size() != 0) {
            DamageSource source = event.getSource();
            int armorReduction = 0;
            int toughness = 0;
            if (!source.is(DamageTypeTags.BYPASSES_ARMOR)) {
               for (Equippable armorItem : (java.util.Collection<Equippable>) (armorItems) ) {
                  armorReduction += DamageCalculation.ArmorTable.getArmorDamageReduction(armorItem.slot(), armorItem.assetId().get());
                  toughness += DamageCalculation.ArmorTable.getArmorToughness(armorItem.slot(), armorItem.assetId().get());
               }
            }

            float damage = event.getNewDamage();
            damage *= 1.0F - Math.min(20.0F, Math.max(armorReduction / 5.0F, armorReduction - 4.0F * damage / (toughness + 8.0F))) / 25.0F;
            float thornsDamage = 0.0F;

            for (ItemStack protectionStack : (java.util.Collection<ItemStack>) (toughnessItems) ) {
               int protectionLevel = portEnchantmentLevel(level, Enchantments.PROTECTION, protectionStack);
               damage -= protectionLevel * 0.04F * damage;
               int thornsLevel = portEnchantmentLevel(level, Enchantments.THORNS, protectionStack);
               thornsDamage += Reference.RANDOM.nextFloat() < 0.15F * thornsLevel ? Reference.RANDOM.nextFloat() * 4.0F + 1.0F : 0.0F;
               thornsDamage = Math.min(4.0F, thornsDamage);
               if (source.is(DamageTypeTags.IS_FIRE)) {
                  int fireProtLevel = portEnchantmentLevel(level, Enchantments.FIRE_PROTECTION, protectionStack);
                  damage -= fireProtLevel * 0.08F * damage;
               }

               if (source.is(DamageTypeTags.IS_EXPLOSION)) {
                  int blastProtLevel = portEnchantmentLevel(level, Enchantments.BLAST_PROTECTION, protectionStack);
                  damage -= blastProtLevel * 0.08F * damage;
               }

               if (source.is(DamageTypes.FALL)) {
                  int featherFallLevel = portEnchantmentLevel(level, Enchantments.FEATHER_FALLING, protectionStack);
                  damage -= featherFallLevel * 0.12F * damage;
               }

               if (source.is(DamageTypeTags.IS_PROJECTILE)) {
                  int projectileProtLevel = portEnchantmentLevel(level, Enchantments.PROJECTILE_PROTECTION, protectionStack);
                  damage -= projectileProtLevel * 0.08F * damage;
               }
            }

            // 1.12 `source instanceof EntityDamageSource` = a damage source with an attacking entity
            if (thornsDamage > 0.0F && source.getEntity() != null) {
               Entity entitySource = source.getEntity();
               if (level instanceof ServerLevel serverLevel) {
                  entitySource.hurtServer(serverLevel, girl.damageSources().thorns(girl), thornsDamage);
               }
            }

            event.setNewDamage(damage);
         }
      }
   }

   static class ArmorTable {
      public static HashMap<String, Integer[]> TABLE = new HashMap<>();

      public static int getArmorDamageReduction(EquipmentSlot slot, ResourceKey<EquipmentAsset> material) {
         try {
            return TABLE.get(slot.toString() + material.toString())[0];
         } catch (NullPointerException exception) {
            return 3;
         }
      }

      public static int getArmorToughness(EquipmentSlot slot, ResourceKey<EquipmentAsset> material) {
         try {
            return TABLE.get(slot.toString() + material.toString())[1];
         } catch (NullPointerException exception) {
            return 0;
         }
      }

      public static void calculateDamage(EquipmentSlot slot, ResourceKey<EquipmentAsset> material, int damage, int toughness) {
         TABLE.put(slot.toString() + material.toString(), new Integer[]{damage, toughness});
      }
   }
}
