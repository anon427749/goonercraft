package com.goonercraft.save;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/// SERVER: the world's story state (the per-player story flags are in his `PlayerProgress`): Galath's arena
/// ([com.goonercraft.story.GalathArena]), one per world. `data/goonercraft/story.dat`.
///
/// File: `galath_arena` = `{centre: [x, y, z], open: "<side>"}`, absent before the arena is built. Before phase 8 this was
/// `<world>/goonercraft_story.json` (`sexmod_story.json` before the mod id rename): read once by
/// [com.goonercraft.compat.OldSaveFiles#story] and kept as `.migrated`.
///
/// The way new world data is kept: state in the instance, reached with [#get], changed through methods.
public final class StoryData extends ModSavedData {
   public static final SavedDataType<StoryData> TYPE = ModSavedData.type("story", StoryData::new);
   private @Nullable Arena arena;

   /// Galath's arena: its centre on the floor and the side it opens to (towards the fortress); the throne is opposite.
   public record Arena(BlockPos centre, Direction open) {
      static final Codec<Arena> CODEC = RecordCodecBuilder.create(i -> i.group(
         BlockPos.CODEC.fieldOf("centre").forGetter(Arena::centre),
         Direction.CODEC.optionalFieldOf("open", Direction.WEST).forGetter(Arena::open)
      ).apply(i, Arena::new));
   }

   public static StoryData get(MinecraftServer server) {
      return WorldSaves.get(server, TYPE);
   }

   public @Nullable Arena arena() {
      return this.arena;
   }

   public void setArena(@Nullable Arena arena) {
      this.arena = arena;
      this.setDirty();
   }

   @Override
   public void read(CompoundTag tag) {
      this.arena = tag.read("galath_arena", Arena.CODEC).orElse(null);
   }

   @Override
   public void write(CompoundTag tag) {
      if (this.arena != null) {
         tag.store("galath_arena", Arena.CODEC, this.arena);
      }
   }
}
