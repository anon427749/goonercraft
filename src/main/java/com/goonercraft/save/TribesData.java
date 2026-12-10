package com.goonercraft.save;

import com.goonercraft.util.KoboldManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;

/// SERVER: the kobold tribes (colour, master, members' homes, beds, chests, work orders), `data/goonercraft/tribes.dat`.
/// The tribes live in [KoboldManager]; the file keeps its 1.12 string-indexed layout ([KoboldManager#readSaved] /
/// [KoboldManager#writeSaved]): too tangled to move to codecs without a game to test it in.
public final class TribesData extends ModSavedData {
   public static final SavedDataType<TribesData> TYPE = ModSavedData.type("tribes", TribesData::new);

   @Override
   public void read(CompoundTag tag) {
      KoboldManager.readSaved(tag);
   }

   @Override
   public void write(CompoundTag tag) {
      KoboldManager.writeSaved(tag);
   }
}
