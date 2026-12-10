package com.goonercraft.client.reskin;

import com.goonercraft.reskin.SkinShop;
import com.goonercraft.reskin.ReskinReader;
import com.goonercraft.reskin.ReskinEntry;
import com.goonercraft.reskin.ReskinApplier;
import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.loading.loader.GeckoLibGsonLoader;
import com.geckolib.loading.math.MathParser;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.goonercraft.compat.PortGeo;
import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/// CLIENT: draws a girl in the skin she wears ([BaseGirlEntity#SKIN]) - hers alone, unlike the global reskin override
/// of [ReskinManager]. The pack is read from the player's own reskin folder on first use and its models, textures and
/// animations are registered under ids of their own (`<folder>/skins/<key>/<path>`); her model then asks [#remap] for
/// each of her resources ([com.goonercraft.client.model.GirlModelBase]). A pack the player does not have (a
/// friend's skin) draws her default look. A resource reload empties GeckoLib's caches, so a pack whose model is gone
/// is loaded again.
public final class GirlSkinCache {
   private static final Map<String, Loaded> LOADED = new HashMap<>();

   /// One loaded pack: the `assets/goonercraft/` paths it replaces and the folder key of its own copies.
   private record Loaded(String key, Set<String> paths, Identifier probe) {
   }

   private GirlSkinCache() {
   }

   private static final Map<String, BaseGirlEntity> PREVIEWS = new HashMap<>();

   /// A display-only girl of this type (`ellie`) wearing `pack` ("" = her own look), for the skin menus' live previews
   /// ([com.goonercraft.client.gui.ui.UiDraw#entityBox]); null for a type no girl class has. Kept per type and
   /// pack.
   public static BaseGirlEntity preview(String type, String pack) {
      String key = type + ":" + pack;
      BaseGirlEntity cached = PREVIEWS.get(key);
      if (PREVIEWS.containsKey(key) && (cached == null || cached.level() == Minecraft.getInstance().level)) {
         return cached;
      }

      BaseGirlEntity girl = null;
      try {
         com.goonercraft.entity.NpcType npc = com.goonercraft.entity.NpcType.valueOf(type.toUpperCase(Locale.ROOT));
         girl = npc.npcClass.getConstructor(net.minecraft.world.level.Level.class).newInstance(Minecraft.getInstance().level);
         girl.setLocallyRegistered(true);
         girl.getEntityData().set(BaseGirlEntity.SKIN, pack);
      } catch (ReflectiveOperationException | IllegalArgumentException | NullPointerException exception) {
         girl = null;
      }

      PREVIEWS.put(key, girl);
      return girl;
   }

   /// Whether this pack's model can be drawn (it is in the reskin folder and has a usable model); the menus fall back to
   /// its picture otherwise.
   public static boolean loads(String pack) {
      Loaded loaded = load(pack);
      return loaded != null && loaded.probe != null;
   }

   /// The picture of a skin in a box (`x`, `y`, `w`, `h`), kept square and centred: the menus' fallback when its model
   /// can't be drawn ([#loads]).
   public static void drawThumbnail(net.minecraft.client.gui.GuiGraphicsExtractor g, String pack, int x, int y, int w, int h) {
      com.goonercraft.client.gui.ui.UiDraw.plateWell(g, x, y, w, h);
      Identifier thumb = thumbnail(pack);
      int side = Math.min(w, h) - 8;
      if (thumb != null) {
         PortGuiDraw.blitSized(g, thumb, x + (w - side) / 2, y + (h - side) / 2, 0, 0, side, side, side, side);
      }
   }

   /// The player's pack with this file name, or null (not in their reskin folder).
   public static ReskinEntry entry(String pack) {
      for (ReskinEntry candidate : ReskinManager.INSTANCE.scan()) {
         if (SkinShop.packId(candidate).equals(pack)) {
            return candidate;
         }
      }

      return null;
   }

   /// The pack's picture (its pack.png, else its first image) as a GL texture, shared with the reskin browser; null if
   /// it has none or the pack is missing.
   public static Identifier thumbnail(String pack) {
      ReskinEntry entry = entry(pack);
      if (entry == null) {
         return null;
      }

      String path = entry.source.getAbsolutePath();
      Identifier cached = ReskinManager.INSTANCE.getGlThumbnail(path);
      if (cached != null) {
         return cached;
      }

      BufferedImage image = ReskinManager.INSTANCE.preview(entry);
      return image == null ? null : ReskinManager.INSTANCE.uploadThumbnail(path, image);
   }

   /// Her resource `location` (a 1.12-style path: `goonercraft:geo/ellie/nude.geo.json`) in the skin she wears, or
   /// `location` itself (no skin, or the pack does not replace it).
   public static Identifier remap(BaseGirlEntity girl, Identifier location) {
      if (girl == null || location == null) {
         return location;
      }

      String pack = girl.getEntityData().get(BaseGirlEntity.SKIN);
      if (pack.isEmpty()) {
         return location;
      }

      Loaded loaded = load(pack);
      String path = location.getPath();
      if (loaded == null || !location.getNamespace().equals("goonercraft") || !loaded.paths.contains(path)) {
         return location;
      }

      return PortIds.of("goonercraft", own(loaded.key, path));
   }

   /// `geo/ellie/nude.geo.json` -> `geo/skins/<key>/ellie/nude.geo.json` (the folder stays first: GeckoLib's id).
   static String own(String key, String path) {
      int slash = path.indexOf('/');
      return path.substring(0, slash) + "/skins/" + key + path.substring(slash);
   }

   private static Loaded load(String pack) {
      Loaded loaded = LOADED.get(pack);
      if (loaded != null && (loaded.probe == null || GeckoLibResources.getBakedModels().cache().containsKey(loaded.probe))) {
         return loaded.paths.isEmpty() ? null : loaded;
      }

      ReskinEntry entry = entry(pack);

      String key = Integer.toHexString(pack.toLowerCase(Locale.ROOT).hashCode());
      Set<String> paths = new HashSet<>();
      Identifier probe = null;
      if (entry != null) {
         for (ReskinApplier.Op op : ReskinApplier.plan(entry)) {
            try {
               byte[] bytes = ReskinReader.read(entry, op.relName);
               if (bytes == null) {
                  continue;
               }

               String path = op.rlPath.toLowerCase(Locale.ROOT);
               String own = "goonercraft:" + own(key, path);
               switch (op.kind) {
                  case GEO -> {
                     String json = ReskinApplier.prepareGeoJson(new String(bytes, StandardCharsets.UTF_8));
                     if (json == null) {
                        continue;
                     }

                     Identifier id = PortGeo.model(own);
                     BakedGeoModel model = new GeckoLibGsonLoader().bakeGeckoLibModelFile(id, new Gson().fromJson(json, JsonObject.class));
                     ReskinManager.portPutModel(id, model);
                     probe = id;
                  }
                  case TEXTURE -> {
                     BufferedImage image = ReskinReader.decodeImage(bytes);
                     if (image == null) {
                        continue;
                     }

                     Identifier id = PortGeo.texture(own);
                     DynamicTexture texture = PortGuiDraw.dynamicTexture(id.toString(), image);
                     Minecraft.getInstance().getTextureManager().register(id, texture);
                  }
                  case ANIMATION -> {
                     String json = new String(bytes, StandardCharsets.UTF_8);
                     if (!ReskinApplier.isAnimationJson(json)) {
                        continue;
                     }

                     JsonObject root = new Gson().fromJson(json, JsonObject.class);
                     Identifier id = PortGeo.animation(own);
                     com.goonercraft.client.model.PortMolangVariables.portRegister(root);
                     ReskinManager.portPutAnimations(id, new GeckoLibGsonLoader().bakeGeckoLibAnimationsFile(id, root, MathParser.create()));
                  }
               }

               paths.add(path);
            } catch (Throwable t) {
               System.out.println("[skins] " + pack + ": " + op.relName + " failed: " + t);
            }
         }
      }

      loaded = new Loaded(key, paths, probe);
      LOADED.put(pack, loaded);
      System.out.println("[skins] loaded " + pack + ": " + paths.size() + " files" + (entry == null ? " (not in the reskin folder)" : ""));
      return paths.isEmpty() ? null : loaded;
   }
}
