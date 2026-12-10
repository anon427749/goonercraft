package com.goonercraft.save;

import com.goonercraft.Main;
import com.goonercraft.compat.OldModId;
import com.goonercraft.compat.OldSaveFiles;
import com.goonercraft.dialogue.Kinds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/// Where the mod's world-wide data is loaded and reset. Every file in `<world>/data/goonercraft/` is listed in [#TYPES]
/// (except Amalyth's crystals, `AmalythSummons.Data`, read when first asked for through [#get]).
///
/// - Load: when the server's first level loads ([Events#onLevelLoad]), every type is read once, the classes with static
///   state fill it then. An old world's `data/sexmod/` file is copied over first ([OldModId#savedData]), and the story
///   file of before phase 8 is read into [StoryData] ([OldSaveFiles#story]).
/// - Save: the game writes them with the world (they are always dirty, [ModSavedData]).
/// - Reset: [#clearAll] when the server stops (singleplayer opens the next world in the same game).
///
/// A new file: a [ModSavedData] subclass in this package, added to [#TYPES] (and to [#clearAll] if its state is static).
public final class WorldSaves {
   /// Load order matters once: [OriginalsData] before [GalathOwnersData] (whose old file also held the originals).
   static final List<SavedDataType<? extends ModSavedData>> TYPES = List.of(
      OriginalsData.TYPE,
      GalathOwnersData.TYPE,
      CustomModelCodesData.TYPE,
      NpcNamesData.TYPE,
      HivesData.TYPE,
      TribesData.TYPE,
      GeneratedHousesData.TYPE,
      StoryData.TYPE
   );

   private WorldSaves() {
   }

   /// SERVER: the data of `type` in this world (read from its file the first time). Use this rather than the game's
   /// `getDataStorage()`: it also reads an old world's file.
   public static <T extends SavedData> T get(MinecraftServer server, SavedDataType<T> type) {
      OldModId.savedData(server, type.id());   // data/sexmod/sexmod_x.dat of worlds saved before the mod id rename
      if (type == StoryData.TYPE) {
         OldSaveFiles.story(server);   // <world>/goonercraft_story.json of before phase 8
      }

      T data = server.getDataStorage().computeIfAbsent(type);
      if (ModSavedData.UNREADABLE.remove(type.id())) {
         keepUnreadable(server, type.id());
      }

      return data;
   }

   static void loadAll(MinecraftServer server) {
      for (SavedDataType<? extends ModSavedData> type : TYPES) {
         get(server, type);
      }
   }

   /// The static state of the world's data, emptied when the server stops.
   public static void clearAll() {
      Kinds.clear();
      GalathOwnersData.clearAll();
      CustomModelCodesData.clearAll();
      NpcNamesData.clearAll();
      HivesData.clearAll();
      GeneratedHousesData.clearAll();
      // the tribes: KoboldManager.clearAll (they hold kobold entities too)
   }

   /// The file of `id` on disk.
   public static Path file(MinecraftServer server, Identifier id) {
      return server.getWorldPath(LevelResource.DATA).resolve(id.getNamespace()).resolve(id.getPath() + ".dat");
   }

   /// A file whose reading failed part way: a copy (`<file>.dat.unreadable`) before the next save writes over it.
   static void keepUnreadable(MinecraftServer server, Identifier id) {
      Path file = file(server, id);
      Path copy = file.resolveSibling(file.getFileName() + ".unreadable");
      try {
         Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
         Main.LOGGER.error("[save] kept a copy of the unreadable {} as {}", id, copy);
      } catch (IOException exception) {
         Main.LOGGER.error("[save] can't copy the unreadable {}: {}", file, exception.getMessage());
      }
   }

   /// Game-bus listener (registered in `ForgeEventHandler`).
   public static class Events {
      @SubscribeEvent
      public void onLevelLoad(LevelEvent.Load event) {
         if (event.getLevel() instanceof ServerLevel level) {
            loadAll(level.getServer());
         }
      }

      /// After the last save: the old story file can be put aside now that `story.dat` is written.
      @SubscribeEvent
      public void onServerStopped(ServerStoppedEvent event) {
         OldSaveFiles.retireStory(event.getServer());
      }
   }
}
