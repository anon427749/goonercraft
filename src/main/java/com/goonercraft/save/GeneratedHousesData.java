package com.goonercraft.save;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;

/// SERVER: the chunks the world generator put a girl's house in ([com.goonercraft.worldgen.ConfigWorldGenHandler]
/// keeps new ones away from them). `data/goonercraft/goonercraft_generation.dat` (the 1.12 name).
///
/// File: `houses`, a list of `{girl, x, z}` (chunk coordinates). Worlds saved before phase 8 have the 1.12 indexed keys
/// inside `goonercraft:generation` (`goonercraft:name<i>`, `goonercraft:pos<i>` = `"x|z"`): still read.
///
/// The list is read on world-generation threads while the server thread saves it: a copy-on-write list.
public final class GeneratedHousesData extends ModSavedData {
   public static final SavedDataType<GeneratedHousesData> TYPE = ModSavedData.type("goonercraft_generation", GeneratedHousesData::new);
   static final String OLD_KEY = "goonercraft:generation";
   static final List<House> HOUSES = new CopyOnWriteArrayList<>();

   /// A girl's house in the chunk (`chunkX`, `chunkZ`).
   public record House(String girl, int chunkX, int chunkZ) {
      static final Codec<House> CODEC = RecordCodecBuilder.create(i -> i.group(
         Codec.STRING.fieldOf("girl").forGetter(House::girl),
         Codec.INT.fieldOf("x").forGetter(House::chunkX),
         Codec.INT.fieldOf("z").forGetter(House::chunkZ)
      ).apply(i, House::new));

      /// Distance in chunks.
      public float distanceTo(int x, int z) {
         float dx = x - this.chunkX;
         float dz = z - this.chunkZ;
         return (float)Math.sqrt(dx * dx + dz * dz);
      }
   }

   public static List<House> houses() {
      return HOUSES;
   }

   public static void add(House house) {
      HOUSES.add(house);
   }

   public static void clearAll() {
      HOUSES.clear();
   }

   @Override
   public void read(CompoundTag tag) {
      clearAll();
      if (tag.contains("houses")) {
         HOUSES.addAll(tag.read("houses", House.CODEC.listOf()).orElse(List.of()));
         return;
      }

      CompoundTag old = com.goonercraft.compat.OldModId.upgradeKeys(tag.getCompoundOrEmpty(OLD_KEY));   // `sexmod:name...` keys
      for (int i = 0; ; i++) {
         String name = old.getStringOr("goonercraft:name" + i, "");
         String[] pos = old.getStringOr("goonercraft:pos" + i, "").split("\\|");
         if (name.isEmpty() || pos.length < 2) {
            return;
         }

         try {
            HOUSES.add(new House(name, Integer.parseInt(pos[0]), Integer.parseInt(pos[1])));
         } catch (NumberFormatException exception) {
            return;
         }
      }
   }

   @Override
   public void write(CompoundTag tag) {
      tag.store("houses", House.CODEC.listOf(), List.copyOf(HOUSES));
   }
}
