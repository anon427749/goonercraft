package com.goonercraft.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.ClientConfig;
import com.goonercraft.LocalConfig;
import com.goonercraft.Main;
import com.goonercraft.save.StoryData;
import com.goonercraft.save.WorldSaves;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.config.ModConfig;

/// The hand-written files of before phase 8 (RESTRUCTURE.md), read once into their new place and then kept beside it
/// renamed `<name>.migrated` (or `<name>.unreadable` when they couldn't be read), never deleted.
///
/// - `<world>/goonercraft_story.json` (`sexmod_story.json` in worlds of before the mod id rename): Galath's arena ->
///   [StoryData] ([#story]).
/// - `config/goonercraft.json` (`config/sexmod.json`, moved by [OldModId#moveGameFiles]): `shouldGenBuildings` ->
///   [LocalConfig#GENERATE_BUILDINGS]; its `shouldLoadOtherSkins` and `allowFlying` were never read by anything and
///   are dropped ([#config]).
/// - `goonercraft/futa` (`true` / `false`, written by `/futa`) -> [ClientConfig#FUTA] ([#config]).
public final class OldSaveFiles {
   static final String STORY = Main.MODID + "_story.json";
   static final Path CONFIG_JSON = Path.of("config", Main.MODID + ".json");
   static final Path FUTA = Path.of(Main.MODID, "futa");
   static final Pattern GEN_BUILDINGS = Pattern.compile("shouldGenBuildings\"?\\s*:\\s*(true|false)");
   private static final Set<Path> CHECKED = ConcurrentHashMap.newKeySet();

   private OldSaveFiles() {
   }

   // ---- the story file ----

   /// Before [StoryData] is first read: a world without `story.dat` but with an old story file gets the file's content.
   /// The old file is renamed only once `story.dat` is on disk ([#retireStory], at the next start or when the server
   /// stops), so a crash before the first save loses nothing. Once per world and game.
   public static void story(MinecraftServer server) {
      Path root = server.getWorldPath(LevelResource.ROOT);
      if (!CHECKED.add(root.toAbsolutePath().normalize())) {
         return;
      }

      List<Path> old = storyFiles(root);
      if (old.isEmpty()) {
         return;
      }

      if (Files.exists(storyDat(server))) {   // read before: the copy on disk is the new one
         retireStory(server);
         return;
      }

      Path source = old.get(0);   // goonercraft_story.json before sexmod_story.json
      try {
         JsonObject json = JsonParser.parseString(Files.readString(source)).getAsJsonObject();
         StoryData data = new StoryData();
         if (json.has("galath_arena")) {
            JsonArray centre = json.getAsJsonArray("galath_arena");
            Direction open = json.has("galath_arena_open") ? Direction.byName(json.get("galath_arena_open").getAsString()) : null;
            data.setArena(new StoryData.Arena(new BlockPos(centre.get(0).getAsInt(), centre.get(1).getAsInt(), centre.get(2).getAsInt()),
               open == null ? Direction.WEST : open));
         }

         server.getDataStorage().set(StoryData.TYPE, data);
         Main.LOGGER.info("[save] read the old story file {}: arena {}", source, data.arena());
      } catch (Exception exception) {   // the old code couldn't read it either (it built a new arena): kept aside
         Main.LOGGER.error("[save] can't read the old story file {}: {}", source, exception.toString());
         rename(source, ".unreadable");
      }
   }

   /// Renames the old story files `.migrated` when `story.dat` is on disk.
   public static void retireStory(MinecraftServer server) {
      if (Files.exists(storyDat(server))) {
         for (Path file : storyFiles(server.getWorldPath(LevelResource.ROOT))) {
            rename(file, ".migrated");
         }
      }
   }

   static Path storyDat(MinecraftServer server) {
      return WorldSaves.file(server, StoryData.TYPE.id());
   }

   static List<Path> storyFiles(Path root) {
      List<Path> files = new ArrayList<>();
      for (String name : new String[]{STORY, OldModId.oldKey(STORY)}) {
         Path file = root.resolve(name);
         if (Files.isRegularFile(file)) {
            files.add(file);
         }
      }

      return files;
   }

   // ---- the settings files ----

   /// When NeoForge has loaded one of our configs (mod bus `ModConfigEvent.Loading`): the old settings file that belongs
   /// to it is read into it and saved, then renamed `.migrated`. An unreadable file stays where it is (logged; the
   /// setting keeps its default and the next start tries again).
   public static void config(ModConfig config) {
      try {
         if (config.getSpec() == LocalConfig.SPEC && Files.isRegularFile(CONFIG_JSON)) {
            String json = Files.readString(CONFIG_JSON);
            int key = json.indexOf("shouldGenBuildings");
            if (key >= 0) {   // without it the old code wrote its defaults (on) over the file
               Matcher gen = GEN_BUILDINGS.matcher(json);
               // the old code's own reading: the character right after `shouldGenBuildings":` is a `t`
               boolean on = gen.find() ? Boolean.parseBoolean(gen.group(1)) : key + 20 < json.length() && json.charAt(key + 20) == 't';
               LocalConfig.GENERATE_BUILDINGS.set(on);
               LocalConfig.SPEC.save();
            }

            Main.LOGGER.info("[save] read {} into {}: generateBuildings={}", CONFIG_JSON, config.getFileName(), LocalConfig.GENERATE_BUILDINGS.get());
            rename(CONFIG_JSON, ".migrated");
         } else if (config.getSpec() == ClientConfig.SPEC && Files.isRegularFile(FUTA)) {
            String value = Files.readString(FUTA).trim().toLowerCase(java.util.Locale.ROOT);
            if (value.startsWith("true") || value.startsWith("false")) {   // anything else: the old code kept the default
               ClientConfig.FUTA.set(value.startsWith("true"));
               ClientConfig.SPEC.save();
            }

            Main.LOGGER.info("[save] read {} into {}: futa={}", FUTA, config.getFileName(), ClientConfig.FUTA.get());
            rename(FUTA, ".migrated");
         }
      } catch (IOException | RuntimeException exception) {
         Main.LOGGER.error("[save] can't move the old settings into {}: {}", config.getFileName(), exception.toString());
      }
   }

   // ---- helpers ----

   /// `file` -> `file<suffix>` (replacing an older one of that name).
   static void rename(Path file, String suffix) {
      Path target = file.resolveSibling(file.getFileName() + suffix);
      try {
         Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
         Main.LOGGER.info("[save] kept the old {} as {}", file, target.getFileName());
      } catch (IOException exception) {
         Main.LOGGER.error("[save] can't rename {}: {}", file, exception.getMessage());
      }
   }
}
