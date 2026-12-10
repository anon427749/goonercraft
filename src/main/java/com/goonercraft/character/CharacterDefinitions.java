package com.goonercraft.character;

import com.google.gson.JsonParser;
import com.goonercraft.Main;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;

/// All character definitions ([CharacterDefinition]), loaded from data packs (`data/<namespace>/characters/*.json`)
/// with the scenes (same reload listener class, `SceneDefinitions.Loader`) and sent to clients with them
/// (`SyncDataPacket`). A broken file is logged and skipped.
public final class CharacterDefinitions {
   public static final FileToIdConverter FILES = FileToIdConverter.json("characters");
   private static volatile Map<Identifier, CharacterDefinition> characters = Map.of();

   private CharacterDefinitions() {
   }

   /// The character of a girl by her entity id path (`snow_girl`), any namespace; null if she has no file.
   public static CharacterDefinition forGirl(String girl) {
      for (CharacterDefinition character : characters.values()) {
         if (character.id.getPath().equals(girl)) {
            return character;
         }
      }

      return null;
   }

   public static java.util.Collection<CharacterDefinition> all() {
      return characters.values();
   }

   public static void replace(Map<Identifier, String> sources) {
      Map<Identifier, CharacterDefinition> loaded = new LinkedHashMap<>();
      for (Map.Entry<Identifier, String> entry : sources.entrySet()) {
         try {
            loaded.put(entry.getKey(), new CharacterDefinition(entry.getKey(), JsonParser.parseString(entry.getValue()).getAsJsonObject(), entry.getValue()));
         } catch (RuntimeException exception) {
            Main.LOGGER.error("Character {} skipped: {}", entry.getKey(), exception.getMessage());
         }
      }

      characters = Map.copyOf(loaded);
      Main.LOGGER.info("Loaded {} character definitions", loaded.size());
   }

   public static Map<Identifier, String> sources() {
      Map<Identifier, String> sources = new LinkedHashMap<>();
      for (CharacterDefinition character : characters.values()) {
         sources.put(character.id, character.json);
      }

      return sources;
   }
}
