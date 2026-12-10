package com.goonercraft.client.renderer;

import com.goonercraft.client.util.SkinFetcher;
import com.goonercraft.compat.PortIds;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.UUID;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/// CLIENT: the player skins drawn on the player stand-in in scenes: downloaded once per player in the background
/// (the vanilla skin or steve until then), the dick's skin colours painted into the unused top left corner, registered
/// as a dynamic texture and cached ([GirlRenderer#GirlRenderer.tintedSkinCache]).
final class TintedSkins {
   private TintedSkins() {
   }

   /// UUIDs whose skin download was started (one request per player per session).
   private static final java.util.Set<UUID> portSkinRequests = java.util.concurrent.ConcurrentHashMap.newKeySet();

   /**
    * Repaints the head-top/face pixels of the fetched skin with the mod's
    * skin-tone colors, registers it as a dynamic texture and caches it. A
    * missing skin falls back to an empty 64x64 image (still cached).
    */
   static Identifier registerTintedSkin(GirlRenderer<?> renderer, UUID uuid, @Nullable BufferedImage skinImage) {
      if (skinImage == null) {
         skinImage = new BufferedImage(64, 64, 2);
      }

      // Skins are often palette PNGs (every vanilla default skin is): painting into one snaps the colours to its palette
      // (the dick came out yellow, white or grey). Paint into a full-colour copy.
      BufferedImage argb = new BufferedImage(skinImage.getWidth(), skinImage.getHeight(), BufferedImage.TYPE_INT_ARGB);
      argb.getGraphics().drawImage(skinImage, 0, 0, null);
      skinImage = argb;

      // the dick's colours sit in the unused top left corner of the skin: shaft and balls, then the head
      Graphics graphics = skinImage.getGraphics();
      graphics.setColor(renderer.BASE_SKIN_COLOR);
      graphics.fillRect(0, 0, 4, 4);
      graphics.setColor(renderer.BLUSH_COLOR);
      graphics.fillRect(4, 0, 4, 4);
      NativeImage image = new NativeImage(skinImage.getWidth(), skinImage.getHeight(), true);
      for (int px = 0; px < skinImage.getWidth(); px++) {
         for (int py = 0; py < skinImage.getHeight(); py++) {
            image.setPixel(px, py, skinImage.getRGB(px, py));
         }
      }

      Identifier location = Identifier.withDefaultNamespace("dynamic/player" + uuid);
      GirlRenderer.mc.getTextureManager().register(location, new DynamicTexture(() -> "player" + uuid, image));
      GirlRenderer.tintedSkinCache.put(uuid, location);
      return location;
   }

   /// The skin image the client shows for `uuid` when it is a resource (the built-in default skins), else null.
   @Nullable
   private static BufferedImage portClientSkin(GirlRenderer<?> renderer, UUID uuid) {
      if (GirlRenderer.mc.level == null || !(GirlRenderer.mc.level.getPlayerByUUID(uuid) instanceof net.minecraft.client.player.AbstractClientPlayer player)) {
         return null;
      }

      Identifier texture = player.getSkin().body().texturePath();
      try (java.io.InputStream stream = GirlRenderer.mc.getResourceManager().getResource(texture).orElseThrow().open()) {
         return javax.imageio.ImageIO.read(stream);
      } catch (Exception e) {
         return null;
      }
   }

   /// The tinted skin of `uuid` (cached); starts a background download the first time and returns the player's
   /// vanilla skin (or steve) until it is ready.
   static Identifier portSkinFor(GirlRenderer<?> renderer, UUID uuid, Level level) {
      Identifier cachedTexture = GirlRenderer.tintedSkinCache.get(uuid);
      if (cachedTexture != null) {
         return cachedTexture;
      }

      // Port: 1.12 downloaded synchronously on the render thread (frame hitch at scene start). Download in the
      // background once and show the player's vanilla skin (already loaded by the game) until it is ready.
      if (portSkinRequests.add(uuid)) {
         net.minecraft.util.Util.backgroundExecutor().execute(() -> {
            BufferedImage downloaded = SkinFetcher.fetchSkinOrNull(uuid);
            GirlRenderer.mc.execute(() -> {
               // no Mojang skin (offline / dev account): the skin the client shows for that player, else steve
               BufferedImage skin = downloaded != null ? downloaded : portClientSkin(renderer, uuid);
               registerTintedSkin(renderer, uuid, skin != null ? skin : SkinFetcher.fallbackSkin());
            });
         });
      }

      Player player = level.getPlayerByUUID(uuid);
      if (player instanceof net.minecraft.client.player.AbstractClientPlayer clientPlayer) {
         return clientPlayer.getSkin().body().texturePath();
      }

      return PortIds.of("goonercraft", "textures/player/steve.png");
   }
}
