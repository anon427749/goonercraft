package com.goonercraft.save;

import com.goonercraft.dialogue.Kinds;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;

/// SERVER: the original of each girl type with her own story ([Kinds]: girl type -> her uuid),
/// `data/goonercraft/originals.dat`.
///
/// Before phase 8 they were saved inside [GalathOwnersData]'s file (`goonercraft:originals`): that file reads them
/// with [#readOld] (loaded after this one: an original already known here stays).
public final class OriginalsData extends ModSavedData {
   public static final SavedDataType<OriginalsData> TYPE = ModSavedData.type("originals", OriginalsData::new);
   static final String OLD_KEY = "goonercraft:originals";

   @Override
   public void read(CompoundTag tag) {
      Kinds.putOriginals(readMap(tag, "originals", UUIDUtil.CODEC), false);
   }

   @Override
   public void write(CompoundTag tag) {
      writeMap(tag, "originals", UUIDUtil.CODEC, Kinds.originals());
   }

   /// The originals in a file saved before phase 8 (the Galath owners' file).
   static void readOld(CompoundTag tag) {
      if (tag.contains(OLD_KEY)) {
         Kinds.putOriginals(readMap(tag, OLD_KEY, UUIDUtil.CODEC), true);
      }
   }
}
