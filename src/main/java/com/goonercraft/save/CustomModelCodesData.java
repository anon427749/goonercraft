package com.goonercraft.save;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.ManglelieEntity;
import com.mojang.serialization.Codec;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;

/// SERVER: the custom model codes (outfits) of Galaths and Manglelies, so a girl's outfit survives her being despawned
/// and summoned again. Keyed by her owner's uuid ([GalathOwnersData]), or her own when she has none.
/// `data/goonercraft/goonercraft_static_custom_model_manager.dat` (the 1.12 name).
///
/// File: `galath` and `manglelie`, each `{<uuid>: <model code>}`. Worlds saved before phase 8 have the 1.12 indexed
/// keys inside `goonercraft:static_custom_model_manager` (`galath` / `mang`, each `UUID<i>` + `MODEL<i>`): still read.
/// Keep the two maps apart: mixing them garbles outfits on reload.
public final class CustomModelCodesData extends ModSavedData {
   public static final SavedDataType<CustomModelCodesData> TYPE = ModSavedData.type("goonercraft_static_custom_model_manager", CustomModelCodesData::new);
   static final String OLD_KEY = "goonercraft:static_custom_model_manager";
   static final Map<UUID, String> galathModelCodes = new HashMap<>();
   static final Map<UUID, String> manglelieModelCodes = new HashMap<>();

   public static String getCustomModelCode(BaseGirlEntity girl) {
      String code = buildModelCode(girl);
      return code == null ? "" : code;
   }

   private static String buildModelCode(BaseGirlEntity girl) {
      if (girl instanceof GalathEntity) {
         UUID girlId = girl.getGirlId();
         UUID ownerId = GalathOwnersData.getManglelieOwnerId(girlId);
         if (ownerId == null) {
            ownerId = girlId;
         }

         return galathModelCodes.get(ownerId);
      } else if (girl instanceof ManglelieEntity) {
         UUID ownerId2 = GalathOwnersData.getManglelieOwnerId(((ManglelieEntity)girl).getCorruptPlayerUUID());
         return manglelieModelCodes.get(ownerId2 == null ? girl.getGirlId() : ownerId2);
      } else {
         return null;
      }
   }

   public static void setCustomModelCode(BaseGirlEntity girl) {
      if (girl instanceof GalathEntity) {
         UUID girlId = girl.getGirlId();
         UUID ownerId = GalathOwnersData.getManglelieOwnerId(girlId);
         if (ownerId == null) {
            ownerId = girlId;
         }

         galathModelCodes.put(ownerId, girl.getCustomModelCode());
      } else {
         if (girl instanceof ManglelieEntity) {
            UUID ownerId2 = GalathOwnersData.getManglelieOwnerId(((ManglelieEntity)girl).getCorruptPlayerUUID());
            manglelieModelCodes.put(ownerId2 == null ? girl.getGirlId() : ownerId2, girl.getCustomModelCode());
         }
      }
   }

   public static void clearAll() {
      galathModelCodes.clear();
      manglelieModelCodes.clear();
   }

   @Override
   public void read(CompoundTag tag) {
      if (tag.contains("galath") || tag.contains("manglelie")) {
         readCodes(tag, "galath", galathModelCodes);
         readCodes(tag, "manglelie", manglelieModelCodes);
         return;
      }

      CompoundTag old = tag.getCompoundOrEmpty(OLD_KEY);
      readOld(old.getCompoundOrEmpty("galath"), galathModelCodes);
      readOld(old.getCompoundOrEmpty("mang"), manglelieModelCodes);
   }

   @Override
   public void write(CompoundTag tag) {
      writeCodes(tag, "galath", galathModelCodes);
      writeCodes(tag, "manglelie", manglelieModelCodes);
   }

   static void readCodes(CompoundTag tag, String key, Map<UUID, String> codes) {
      readMap(tag, key, Codec.STRING).forEach((uuid, code) -> {
         try {
            codes.put(UUID.fromString(uuid), code);
         } catch (IllegalArgumentException ignored) {
         }
      });
   }

   static void writeCodes(CompoundTag tag, String key, Map<UUID, String> codes) {
      Map<String, String> byName = new HashMap<>();
      codes.forEach((uuid, code) -> byName.put(uuid.toString(), code));
      writeMap(tag, key, Codec.STRING, byName);
   }

   /// The 1.12 layout: `UUID<i>` and `MODEL<i>` until the first missing uuid.
   static void readOld(CompoundTag tag, Map<UUID, String> codes) {
      for (int i = 0; ; i++) {
         String uuid = tag.getStringOr("UUID" + i, "");
         if (uuid.isEmpty()) {
            return;
         }

         try {
            codes.put(UUID.fromString(uuid), tag.getStringOr("MODEL" + i, ""));
         } catch (IllegalArgumentException ignored) {
         }
      }
   }
}
