package com.goonercraft.save;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;

/// SERVER: where the bee hives are that Galath's bees come from, and the flowers wild Manglelies claimed (a new one keeps
/// away from both). `data/goonercraft/goonercraft_galath_spawn_list.dat` (the 1.12 name).
///
/// File: `hives` and `flowers`, block position lists. Worlds saved before phase 8 have the 1.12 indexed keys inside
/// `goonercraft:galath_spawn_list` (`goonercraft:pos_amount`, `goonercraft:x<i>` ..., the flowers with a `mang` suffix):
/// still read.
public final class HivesData extends ModSavedData {
   public static final SavedDataType<HivesData> TYPE = ModSavedData.type("goonercraft_galath_spawn_list", HivesData::new);
   static final String OLD_KEY = "goonercraft:galath_spawn_list";
   public static final List<BlockPos> hivePositions = new CopyOnWriteArrayList<>();
   public static final List<BlockPos> flowerPositions = new CopyOnWriteArrayList<>();

   public static void addHivePosition(BlockPos hivePos, List<BlockPos> positions) {
      positions.add(hivePos);
   }

   public static void clearAll() {
      hivePositions.clear();
      flowerPositions.clear();
   }

   @Override
   public void read(CompoundTag tag) {
      clearAll();
      if (tag.contains("hives") || tag.contains("flowers")) {
         hivePositions.addAll(tag.read("hives", BlockPos.CODEC.listOf()).orElse(List.of()));
         flowerPositions.addAll(tag.read("flowers", BlockPos.CODEC.listOf()).orElse(List.of()));
         return;
      }

      CompoundTag old = com.goonercraft.compat.OldModId.upgradeKeys(tag.getCompoundOrEmpty(OLD_KEY));
      readOld(old, "", hivePositions);
      readOld(old, "mang", flowerPositions);
   }

   @Override
   public void write(CompoundTag tag) {
      tag.store("hives", BlockPos.CODEC.listOf(), List.copyOf(hivePositions));
      tag.store("flowers", BlockPos.CODEC.listOf(), List.copyOf(flowerPositions));
   }

   static void readOld(CompoundTag tag, String key, List<BlockPos> positions) {
      int count = tag.getIntOr("goonercraft:pos_amount" + key, 0);
      for (int i = 0; i < count; i++) {
         positions.add(new BlockPos(tag.getIntOr("goonercraft:x" + key + i, 0), tag.getIntOr("goonercraft:y" + key + i, 0), tag.getIntOr("goonercraft:z" + key + i, 0)));
      }
   }
}
