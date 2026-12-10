package com.goonercraft.client.model;

import com.goonercraft.client.util.SkinFetcher;
import com.goonercraft.compat.PortIds;
import com.goonercraft.item.AlliesLampItem;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the Allies Lamp item: the lamp geo with a skin-based
 * dynamic texture — the local player's fetched skin repainted with the lamp's
 * cyan/white/black face pixels. Falls back to the plain lamp texture on skin
 * fetch failure. Texture cached after first load.
 */
public class AlliesLampModel extends GirlModelBase<AlliesLampItem> {
   Identifier lampTexture = null;

   @Override
   public Identifier getModelLocation(AlliesLampItem item) {
      return PortIds.of("goonercraft", "geo/allie/lamp.geo.json");
   }

   @Override
   public Identifier getAnimationFileLocation(AlliesLampItem item) {
      return PortIds.of("goonercraft", "animations/allie/lamp.animation.json");
   }

   /**
    * Lazily builds and caches the skin-blended lamp texture (see class
    * javadoc). Synchronous {@link SkinFetcher} network call on first use.
    */
   @Override
   public Identifier getTextureLocation(AlliesLampItem item) {
      if (this.lampTexture != null) {
         return this.lampTexture;
      }

      // Port: 1.12 downloaded the skin synchronously on the render thread; fetch in the background instead and use
      // the plain lamp texture until it is ready.
      if (!this.portLampRequested) {
         this.portLampRequested = true;
         Minecraft mc = Minecraft.getInstance();
         java.util.UUID uuid = mc.player.getUUID();
         net.minecraft.util.Util.backgroundExecutor().execute(() -> {
            BufferedImage skin = SkinFetcher.fetchSkin(uuid);
            mc.execute(() -> {
               if (skin == null) {
                  return;
               }

               Graphics graphics = skin.getGraphics();
               graphics.setColor(new Color(185, 254, 255));
               graphics.fillRect(0, 0, 2, 2);
               graphics.setColor(new Color(255, 255, 255));
               graphics.fillRect(2, 0, 1, 2);
               graphics.setColor(new Color(0, 0, 0));
               graphics.fillRect(3, 0, 1, 2);
               this.lampTexture = portDynamicTexture("alliesLamp", skin);
            });
         });
      }

      return PortIds.of("goonercraft", "textures/entity/allie/lamp.png");
   }

   private boolean portLampRequested;


   public Identifier getLampTexture(AlliesLampItem item) {
      return PortIds.of("goonercraft", "animations/allie/lamp.animation.json");
   }

   /// Old `textureManager.getDynamicTextureLocation(name, new DynamicTexture(image))` (`minecraft:dynamic/<name>_<n>`).
   public static Identifier portDynamicTexture(String name, BufferedImage source) {
      NativeImage image = new NativeImage(source.getWidth(), source.getHeight(), true);

      for (int x = 0; x < source.getWidth(); x++) {
         for (int y = 0; y < source.getHeight(); y++) {
            image.setPixel(x, y, source.getRGB(x, y));
         }
      }

      Identifier location = PortIds.of("dynamic/" + name + "_" + ++portDynamicCount);
      Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(location::toString, image));
      return location;
   }

   private static int portDynamicCount = 0;
}
