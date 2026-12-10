package com.goonercraft.client.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.compat.PortIds;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;

/**
 * Downloads a player's Minecraft skin texture from the Mojang session server
 * and returns it as a {@link BufferedImage} for custom NPC
 * textures.
 * <p>
 * CLIENT-side only (network + {@link Minecraft} resource access). Fails safe:
 * any exception (network error, offline/dev profile, missing texture) falls
 * back to the bundled {@code steve.png} texture; if even that cannot be loaded
 * it returns {@code null} — callers must null-check the result.
 * <p>
 * <b>Pitfall:</b> this performs a synchronous HTTP request on the calling
 * thread; call it from a background executor (see {@code GirlRenderer#portSkinFor}).
 */
public class SkinFetcher {

   /**
    * Fetches the skin for {@code uuid}: session profile → base64 {@code textures}
    * property → {@code textures.SKIN.url} → PNG.
    *
    * @param uuid the player UUID (hyphens stripped for the API call)
    * @return the skin image, the bundled steve texture on any failure, or
    *         {@code null} if even the fallback is unavailable
    */
   public static BufferedImage fetchSkin(UUID uuid) {
      BufferedImage skin = fetchSkinOrNull(uuid);
      return skin != null ? skin : fallbackSkin();
   }

   /** Like {@link #fetchSkin} but {@code null} when the profile has no downloadable skin (offline / dev accounts). */
   public static BufferedImage fetchSkinOrNull(UUID uuid) {
      try {
         URI profileUri = URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid.toString().replace("-", ""));
         JsonObject profile;
         try (InputStreamReader reader = new InputStreamReader(profileUri.toURL().openStream(), StandardCharsets.UTF_8)) {
            profile = JsonParser.parseReader(reader).getAsJsonObject();
         }

         // 1.12 searched for `"value" : ` with spaces; the API answers compact JSON now, so that always fell back to steve
         String encoded = null;
         for (var property : profile.getAsJsonArray("properties")) {
            JsonObject object = property.getAsJsonObject();
            if ("textures".equals(object.get("name").getAsString())) {
               encoded = object.get("value").getAsString();
            }
         }

         JsonObject textures = JsonParser.parseString(new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)).getAsJsonObject();
         String skinUrl = textures.getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString();
         try (InputStream stream = URI.create(skinUrl).toURL().openStream()) {
            return ImageIO.read(stream);
         }
      } catch (Exception e) {
         return null;
      }
   }

   /** The bundled steve texture, or {@code null}. */
   public static BufferedImage fallbackSkin() {
      // 26.3 returns Optional<Resource>; a missing resource fails like 1.12's FileNotFoundException did
      try (InputStream stream = Minecraft.getInstance().getResourceManager().getResource(PortIds.of("goonercraft", "textures/player/steve.png")).orElseThrow().open()) {
         return ImageIO.read(stream);
      } catch (java.io.IOException | java.util.NoSuchElementException ioe) {
         return null;
      }
   }
}
