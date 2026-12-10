package com.goonercraft.save;

import com.goonercraft.entity.NpcType;
import com.mojang.serialization.Codec;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/// SERVER: the name a player gave his own girl of a type (today only his Galath), per player.
/// `data/goonercraft/goonercraft_customstaticgirlnames.dat` (the 1.12 name).
///
/// File: one compound per player uuid, `{<NpcType name>: <girl's name>}` (the 1.12 layout, unchanged).
public final class NpcNamesData extends ModSavedData {
   public static final SavedDataType<NpcNamesData> TYPE = ModSavedData.type("goonercraft_customstaticgirlnames", NpcNamesData::new);
   static final Map<UUID, Map<NpcType, String>> NAMES_BY_PLAYER = new HashMap<>();

   public static void addAllie(UUID playerUuid, NpcType type, String modelName) {
      NAMES_BY_PLAYER.computeIfAbsent(playerUuid, uuid -> new EnumMap<>(NpcType.class)).put(type, modelName);
   }

   @Nullable
   public static String getNpcName(UUID playerUuid, NpcType type) {
      Map<NpcType, String> names = NAMES_BY_PLAYER.get(playerUuid);
      return names == null ? null : names.get(type);
   }

   public static void clearAll() {
      NAMES_BY_PLAYER.clear();
   }

   @Override
   public void read(CompoundTag tag) {
      for (String key : tag.keySet()) {
         UUID player;
         try {
            player = UUID.fromString(key);
         } catch (IllegalArgumentException exception) {
            continue;
         }

         Map<NpcType, String> names = new EnumMap<>(NpcType.class);
         readMap(tag, key, Codec.STRING).forEach((type, name) -> {
            for (NpcType known : NpcType.values()) {
               if (known.name().equals(type) && !name.isEmpty()) {
                  names.put(known, name);
               }
            }
         });
         NAMES_BY_PLAYER.put(player, names);
      }
   }

   @Override
   public void write(CompoundTag tag) {
      for (Map.Entry<UUID, Map<NpcType, String>> entry : NAMES_BY_PLAYER.entrySet()) {
         Map<String, String> names = new HashMap<>();
         entry.getValue().forEach((type, name) -> names.put(type.name(), name));
         writeMap(tag, entry.getKey().toString(), Codec.STRING, names);
      }
   }
}
