package com.goonercraft.save;

import com.goonercraft.Main;
import com.goonercraft.compat.OldModId;
import com.mojang.serialization.Codec;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/// Base of the mod's world-wide saved data: one file per concern, `<world>/data/goonercraft/<file>.dat`, all listed in
/// [WorldSaves] (which loads them when the server's levels load and copies an old world's `data/sexmod/` file first).
///
/// - **Read lenient.** The file is decoded as a whole [CompoundTag] and each class reads its own fields from it
///   (`tag.read(key, codec)`: a field that doesn't parse is skipped). A codec over the whole file would be stricter but
///   worse: when it fails the game drops the file's data, and the next save writes an empty file over it.
/// - **Always written.** [#isDirty] is always true: these files are small and most classes keep their state in static
///   maps changed from many places, so they carry no "changed" flag of their own.
/// - **Old keys.** Top-level keys saved as `sexmod...` before the mod id rename are read as `goonercraft...`.
/// - **File names stay.** A file name is in every world: renaming one needs a read-old fallback (see [WorldSaves#get]).
public abstract class ModSavedData extends SavedData {
   /// Files whose [#read] threw: [WorldSaves#get] copies them aside before they are written again.
   static final Set<Identifier> UNREADABLE = ConcurrentHashMap.newKeySet();

   /// Reads this data's fields from the file's tag (a copy: free to change).
   public abstract void read(CompoundTag tag);

   /// Writes this data's fields into an empty tag.
   public abstract void write(CompoundTag tag);

   @Override
   public boolean isDirty() {
      return true;
   }

   /// A map saved as a compound (`key: {name: value, ...}`), read entry by entry: an entry that doesn't parse is skipped.
   public static <V> Map<String, V> readMap(CompoundTag tag, String key, Codec<V> codec) {
      Map<String, V> map = new LinkedHashMap<>();
      CompoundTag compound = tag.getCompoundOrEmpty(key);
      for (String name : compound.keySet()) {
         compound.read(name, codec).ifPresent(value -> map.put(name, value));
      }

      return map;
   }

   /// Writes a map as [#readMap] reads it.
   public static <V> void writeMap(CompoundTag tag, String key, Codec<V> codec, Map<String, V> map) {
      CompoundTag compound = new CompoundTag();
      for (Map.Entry<String, V> entry : map.entrySet()) {
         if (entry.getKey() != null && entry.getValue() != null) {
            compound.store(entry.getKey(), codec, entry.getValue());
         }
      }

      tag.put(key, compound);
   }

   /// The data type of the file `data/goonercraft/<file>.dat`: made with `constructor`, filled by [#read].
   public static <T extends ModSavedData> SavedDataType<T> type(String file, Supplier<T> constructor) {
      Identifier id = Identifier.fromNamespaceAndPath(Main.MODID, file);
      Codec<T> codec = CompoundTag.CODEC.xmap(tag -> {
         T data = constructor.get();
         try {
            data.read(OldModId.upgradeKeys(tag.copy()));
         } catch (RuntimeException exception) {   // keep what was read; WorldSaves keeps a copy of the file
            Main.LOGGER.error("[save] {} is partly unreadable: {}", id, exception.toString());
            UNREADABLE.add(id);
         }

         return data;
      }, data -> {
         CompoundTag tag = new CompoundTag();
         data.write(tag);
         return tag;
      });
      return new SavedDataType<>(id, constructor, codec);
   }
}
