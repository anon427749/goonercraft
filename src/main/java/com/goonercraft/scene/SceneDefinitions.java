package com.goonercraft.scene;

import com.google.gson.JsonParser;
import com.goonercraft.Main;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.character.CharacterDefinitions;
import com.goonercraft.networking.SyncDataPacket;
import com.goonercraft.util.SoundHandler;
import java.io.Reader;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

/// All scene definitions ([SceneDefinition]), loaded from data packs (`data/<namespace>/scenes/<girl>/<scene>.json`)
/// on server start and `/reload`, and sent to every client that joins or reloads ([SyncDataPacket]) - the client
/// needs them for the markers and the menu. A broken file is logged and skipped; the others still load.
/// Registered on the game bus in `ForgeEventHandler`.
public final class SceneDefinitions {
   private static final FileToIdConverter FILES = FileToIdConverter.json("scenes");
   private static volatile Map<Identifier, SceneDefinition> scenes = Map.of();

   public static SceneDefinition get(String id) {
      Identifier key = id == null || id.isEmpty() ? null : Identifier.tryParse(id);
      return key == null ? null : scenes.get(key);
   }

   public static java.util.Collection<SceneDefinition> all() {
      return scenes.values();
   }

   /// The scenes of a girl (her entity id path, e.g. `snow_girl`), in menu order.
   public static List<SceneDefinition> forGirl(String girl) {
      List<SceneDefinition> list = new ArrayList<>();
      for (SceneDefinition scene : scenes.values()) {
         if (scene.girl.equals(girl)) {
            list.add(scene);
         }
      }

      list.sort(Comparator.comparingInt((SceneDefinition scene) -> scene.order).thenComparing(scene -> scene.id.toString()));
      return list;
   }

   /// Parses id -> json text and replaces the loaded set (server after a reload, client from the sync packet).
   public static void replace(Map<Identifier, String> sources) {
      Map<Identifier, SceneDefinition> loaded = new LinkedHashMap<>();
      for (Map.Entry<Identifier, String> entry : sources.entrySet()) {
         try {
            loaded.put(entry.getKey(), new SceneDefinition(entry.getKey(), JsonParser.parseString(entry.getValue()).getAsJsonObject(), entry.getValue()));
         } catch (RuntimeException exception) {
            Main.LOGGER.error("Scene {} skipped: {}", entry.getKey(), exception.getMessage());
         }
      }

      scenes = Map.copyOf(loaded);
      Main.LOGGER.info("Loaded {} scene definitions", loaded.size());
   }

   /// The sources of the loaded scenes, for the sync packet.
   public static Map<Identifier, String> sources() {
      Map<Identifier, String> sources = new LinkedHashMap<>();
      for (SceneDefinition scene : scenes.values()) {
         sources.put(scene.id, scene.json);
      }

      return sources;
   }

   /// A marker's sound: `goonercraft:<group>` = random sound of a [SoundHandler] group (`misc.pounding` -> `MISC_POUNDING`),
   /// `goonercraft:<group>#<n>` = its n-th sound, anything else = a registered sound event. Null if unknown.
   public static SoundEvent sound(String id) {
      Identifier key = Identifier.tryParse(id.contains("#") ? id.substring(0, id.indexOf('#')) : id);
      if (key == null) {
         return null;
      }

      if (key.getNamespace().equals("goonercraft")) {
         try {
            Field field = SoundHandler.class.getField(key.getPath().toUpperCase(Locale.ROOT).replace('.', '_'));
            SoundEvent[] group = (SoundEvent[])field.get(null);
            if (id.contains("#")) {
               int index = Integer.parseInt(id.substring(id.indexOf('#') + 1));
               return index >= 0 && index < group.length ? group[index] : null;
            }

            return SoundHandler.randomSound(group);
         } catch (ReflectiveOperationException | ClassCastException | NumberFormatException notAGroup) {
            // not a group: fall through to the registry
         }
      }

      return BuiltInRegistries.SOUND_EVENT.getValue(key);
   }

   @SubscribeEvent
   public void onAddReloadListeners(AddServerReloadListenersEvent event) {
      event.addListener(Identifier.fromNamespaceAndPath("goonercraft", "scenes"), new Loader(FILES, SceneDefinitions::replace));
      event.addListener(Identifier.fromNamespaceAndPath("goonercraft", "characters"), new Loader(CharacterDefinitions.FILES, CharacterDefinitions::replace));
      event.addListener(Identifier.fromNamespaceAndPath("goonercraft", "dialogue"), new Loader(com.goonercraft.dialogue.Dialogue.FILES, com.goonercraft.dialogue.Dialogue::replace));
   }

   @SubscribeEvent
   public void onDatapackSync(OnDatapackSyncEvent event) {
      // scenes first, characters last (the client checks both once the characters arrive)
      SyncDataPacket scenes = new SyncDataPacket(SyncDataPacket.SCENES, sources());
      SyncDataPacket characters = new SyncDataPacket(SyncDataPacket.CHARACTERS, CharacterDefinitions.sources());
      // who advances scene steps on this server (ServerScenes): its clients follow its setting, not their own
      com.goonercraft.networking.SceneControlPacket mode = new com.goonercraft.networking.SceneControlPacket(ServerScenes.MODE, null, "", ServerScenes.ENABLED);
      event.getRelevantPlayers().forEach(player -> {
         PacketHandler.networkWrapper.sendTo(scenes, player);
         PacketHandler.networkWrapper.sendTo(characters, player);
         PacketHandler.networkWrapper.sendTo(mode, player);
      });
   }

   /// Reads every json file of a data folder (id -> text) and hands them to `apply` - scenes and characters.
   public static final class Loader extends SimplePreparableReloadListener<Map<Identifier, String>> {
      private final FileToIdConverter files;
      private final java.util.function.Consumer<Map<Identifier, String>> apply;

      public Loader(FileToIdConverter files, java.util.function.Consumer<Map<Identifier, String>> apply) {
         this.files = files;
         this.apply = apply;
      }

      @Override
      protected Map<Identifier, String> prepare(ResourceManager manager, ProfilerFiller profiler) {
         Map<Identifier, String> sources = new LinkedHashMap<>();
         for (Map.Entry<Identifier, Resource> entry : this.files.listMatchingResources(manager).entrySet()) {
            Identifier id = this.files.fileToId(entry.getKey());
            try (Reader reader = entry.getValue().openAsReader()) {
               StringBuilder text = new StringBuilder();
               char[] buffer = new char[4096];
               for (int read; (read = reader.read(buffer)) > 0; ) {
                  text.append(buffer, 0, read);
               }

               sources.put(id, text.toString());
            } catch (java.io.IOException exception) {
               Main.LOGGER.error("Data file {} unreadable: {}", entry.getKey(), exception.getMessage());
            }
         }

         return sources;
      }

      @Override
      protected void apply(Map<Identifier, String> sources, ResourceManager manager, ProfilerFiller profiler) {
         this.apply.accept(sources);
      }
   }
}
