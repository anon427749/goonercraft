package com.goonercraft.reskin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/// The GoonerCraft skin pack (`assets/goonercraft/skin_catalog.json`): the skins villager women sell,
/// each with its name and the credit of the person who made it (`"sold": false`: installed, never sold). Every skin pack
/// in `assets/goonercraft/skins/` ships and is sold ([#installBundled], [SkinShop#stock]), listed here or not: an entry
/// only adds the name and credit.
public final class SkinCatalog {
   public record Entry(String name, String author, boolean sold) {
   }

   private static Map<String, Entry> entries;
   private static java.util.Set<String> bundled;
   private static final java.util.Set<String> retired = new java.util.HashSet<>();

   private SkinCatalog() {
   }

   /// The catalog entry for a pack archive's file name, or null when the pack is not one of ours.
   @Nullable
   public static Entry get(String file) {
      return entries().get(file);
   }

   /// A skin an older version shipped and this one doesn't: a copy still in the player's skin folder is left out.
   public static boolean isRetired(String file) {
      Map<String, Entry> known = entries();
      return retired.contains(file) && !known.containsKey(file) && !bundled().contains(file);
   }

   /// The file names of every skin pack inside the mod (`assets/goonercraft/skins/`).
   private static synchronized java.util.Set<String> bundled() {
      if (bundled == null) {
         java.util.Set<String> files = new java.util.TreeSet<>();
         try {
            net.neoforged.fml.ModList.get().getModFileById(com.goonercraft.Main.MODID).getFile().getContents().visitContent("assets/goonercraft/skins", (path, resource) -> {
               String name = path.substring(path.lastIndexOf('/') + 1);
               if (name.toLowerCase(java.util.Locale.ROOT).matches(".*[.](zip|rar)")) {
                  files.add(name);
               }
            });
         } catch (Exception e) {
            com.goonercraft.Main.LOGGER.warn("Could not list the bundled skins", e);
         }

         bundled = files;
      }

      return bundled;
   }

   /// Copies every skin that ships inside the mod (`assets/goonercraft/skins/<file>`) into the reskin folder `root`
   /// when it is not there yet, so the villager women can sell it.
   public static void installBundled(File root) {
      root.mkdirs();
      for (String file : bundled()) {
         Path target = root.toPath().resolve(file);
         if (Files.exists(target)) {
            continue;
         }

         try (InputStream in = SkinCatalog.class.getResourceAsStream("/assets/goonercraft/skins/" + file)) {
            if (in != null) {
               Files.copy(in, target);
            }
         } catch (Exception e) {
            com.goonercraft.Main.LOGGER.warn("Could not install the bundled skin " + file, e);
         }
      }
   }

   private static synchronized Map<String, Entry> entries() {
      if (entries == null) {
         entries = new HashMap<>();
         try (InputStream in = SkinCatalog.class.getResourceAsStream("/assets/goonercraft/skin_catalog.json")) {
            if (in != null) {
               JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
               for (JsonElement element : root.getAsJsonArray("skins")) {
                  JsonObject skin = element.getAsJsonObject();
                  entries.put(skin.get("file").getAsString(),
                     new Entry(skin.get("name").getAsString(), skin.get("author").getAsString(), !skin.has("sold") || skin.get("sold").getAsBoolean()));
               }

               if (root.has("retired")) {
                  root.getAsJsonArray("retired").forEach(file -> retired.add(file.getAsString()));
               }
            }
         } catch (Exception e) {
            com.goonercraft.Main.LOGGER.warn("Could not read the skin catalog", e);
         }
      }

      return entries;
   }
}
