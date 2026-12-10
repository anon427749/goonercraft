package com.goonercraft.entity;

import com.goonercraft.Main;
import java.util.UUID;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/// A girl's saved data (the keys every girl has: home, id, custom name and model, pregnancy, loads, genes, skin).
/// Girls add their own keys in their `writeEntityToNBT` / `readEntityFromNBT` overrides. The key strings are in
/// worlds: never rename them (old `sexmod:` keys are read through [com.goonercraft.compat.OldModId]).
final class GirlSaveData {
   private GirlSaveData() {
   }

   /// Her own keys, written before the vanilla mob data (as 1.12 did).
   static void write(BaseGirlEntity girl, ValueOutput nbt) {
      nbt.putDouble("homeX", girl.homePos.x);
      nbt.putDouble("homeY", girl.homePos.y);
      nbt.putDouble("homeZ", girl.homePos.z);
      nbt.putString("girlID", girl.getEntityData().get(BaseGirlEntity.GIRL_ID));
      String customName = girl.getCustomNameMod();
      if (!"".equals(customName)) {
         nbt.putString("goonercraft:customname", customName);
      }

      int[] paint = girl.getPaint();
      if (paint.length > 0) {
         nbt.putIntArray("goonercraft:paint", paint);
      }

      if (girl.supportsCustomModels()) {
         nbt.putString("goonercraft:customModel", girl.getCustomModelCode());
      }

      String pregnancy = girl.getEntityData().get(BaseGirlEntity.PREGNANCY);
      if (!pregnancy.isEmpty()) {
         nbt.putString("goonercraft:pregnancy", pregnancy);
      }

      if (girl.loadsInside > 0) {
         nbt.putInt("goonercraft:loads", girl.loadsInside);
         nbt.putLong("goonercraft:lastLoad", girl.lastLoadTime);
      }

      String genes = girl.getEntityData().get(BaseGirlEntity.GENES);
      if (!genes.isEmpty()) {
         nbt.putString("goonercraft:genes", genes);
      }

      String bonding = girl.getEntityData().get(BaseGirlEntity.BONDING);
      if (!bonding.isEmpty()) {
         nbt.putString("goonercraft:bonding", bonding);
      }

      String skin = girl.skinBeforeScene != null ? girl.skinBeforeScene : girl.getEntityData().get(BaseGirlEntity.SKIN);   // not a scene's pack
      if (!skin.isEmpty()) {
         nbt.putString("goonercraft:skin", skin);
      }
   }

   /// Her own keys, read after the vanilla mob data. A girl whose id is already in the world (a duplicate) is
   /// discarded.
   static void read(BaseGirlEntity girl, ValueInput nbt) {
      girl.homePos = new Vec3(nbt.getDoubleOr("homeX", 0.0), nbt.getDoubleOr("homeY", 0.0), nbt.getDoubleOr("homeZ", 0.0));
      girl.getEntityData().set(BaseGirlEntity.PREGNANCY, nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:pregnancy"), ""));
      girl.loadsInside = nbt.getIntOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:loads"), 0);
      girl.lastLoadTime = nbt.getLongOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:lastLoad"), 0L);
      girl.getEntityData().set(BaseGirlEntity.GENES, nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:genes"), ""));
      girl.getEntityData().set(BaseGirlEntity.SKIN, nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:skin"), ""));
      girl.getEntityData().set(BaseGirlEntity.BONDING, nbt.getStringOr("goonercraft:bonding", ""));
      girl.setPaint(nbt.getIntArray("goonercraft:paint").orElse(new int[0]));
      String customName = nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:customname"), "");
      if (!"".equals(customName)) {
         girl.setCustomNameOverride(customName);
      }

      String girlId = nbt.getStringOr("girlID", "");
      if (!"".equals(girlId)) {
         UUID uuid = UUID.fromString(girlId);
         boolean duped = false;

         for (BaseGirlEntity other : BaseGirlEntity.girlList(uuid)) {
            if (!other.level().isClientSide() && other != girl && !other.isRemoved() && other.isAddedToLevel()) {
               duped = true;
               break;
            }
         }

         if (duped) {
            Main.LOGGER.warn(String.format("got a duped %s with id '%s'. Deleted her", girl.getDisplayNameText(), uuid));
            girl.discard();
         } else {
            girl.getEntityData().set(BaseGirlEntity.GIRL_ID, uuid.toString());
            if (girl.supportsCustomModels()) {
               girl.setCustomModelCode(nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:customModel"), ""));
            }
         }
      }
   }
}
