package com.goonercraft.client.compat;

import com.goonercraft.compat.PortIds;
import com.goonercraft.Main;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;

/// 1.12 `Gui` / `GlStateManager` drawing helpers on top of 26.3 [GuiGraphicsExtractor] (client only).
public final class PortGuiDraw {
   /// Size 1.12 `drawTexturedModalRect` assumed for every texture.
   public static final int PORT_TEXTURE_SIZE = 256;

   private PortGuiDraw() {
   }

   /// Old `Minecraft.getTickLength()` (ticks elapsed since the previous frame; 1.12 kept counting while paused).
   public static float tickLength() {
      return Minecraft.getInstance().getDeltaTracker().getRealtimeDeltaTicks();
   }

   /// 1.12 `FontRenderer` drew colours without an alpha byte fully opaque; 26.3 skips text with alpha 0.
   public static int textColor(int color) {
      return (color & 0xFC000000) == 0 ? color | 0xFF000000 : color;
   }

   /// Old `GlStateManager.color(1, 1, 1, alpha)` as a blit tint.
   public static int alphaTint(float alpha) {
      return ARGB.white(Math.max(0.0F, Math.min(1.0F, alpha)));
   }

   /// Old `drawTexturedModalRect(x, y, u, v, w, h)` on a 256x256 texture (UVs wrap like the old GL_REPEAT textures).
   public static void blit(GuiGraphicsExtractor g, Identifier texture, int x, int y, int u, int v, int width, int height) {
      blit(g, texture, x, y, u, v, width, height, -1);
   }

   /// [#blit(GuiGraphicsExtractor, Identifier, int, int, int, int, int, int)] with an ARGB tint (old `GlStateManager.color`).
   public static void blit(GuiGraphicsExtractor g, Identifier texture, int x, int y, int u, int v, int width, int height, int color) {
      if (texture == null || width <= 0 || height <= 0) {
         return;
      }

      int du = 0;
      while (du < width) {
         int su = Math.floorMod(u + du, PORT_TEXTURE_SIZE);
         int sw = Math.min(width - du, PORT_TEXTURE_SIZE - su);
         int dv = 0;
         while (dv < height) {
            int sv = Math.floorMod(v + dv, PORT_TEXTURE_SIZE);
            int sh = Math.min(height - dv, PORT_TEXTURE_SIZE - sv);
            g.blit(RenderPipelines.GUI_TEXTURED, texture, x + du, y + dv, su, sv, sw, sh, PORT_TEXTURE_SIZE, PORT_TEXTURE_SIZE, color);
            dv += sh;
         }

         du += sw;
      }
   }

   /// Old `drawTexturedModalRect(float x, float y, u, v, w, h)`.
   public static void blit(GuiGraphicsExtractor g, Identifier texture, float x, float y, int u, int v, int width, int height) {
      g.pose().pushMatrix();
      g.pose().translate(x, y);
      blit(g, texture, 0, 0, u, v, width, height, -1);
      g.pose().popMatrix();
   }

   /// Old `drawModalRectWithCustomSizedTexture(x, y, u, v, w, h, textureWidth, textureHeight)`.
   public static void blitSized(GuiGraphicsExtractor g, Identifier texture, int x, int y, float u, float v, int width, int height, int textureWidth, int textureHeight) {
      g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, textureWidth, textureHeight);
   }

   /// Old `fontRenderer.drawString(text, x, y, color)` (no shadow).
   public static void drawString(GuiGraphicsExtractor g, String text, int x, int y, int color) {
      g.text(Minecraft.getInstance().font, text, x, y, textColor(color), false);
   }

   /// Old `drawString(fontRenderer, text, x, y, color)` / `drawStringWithShadow` (shadow).
   public static void drawStringWithShadow(GuiGraphicsExtractor g, String text, int x, int y, int color) {
      g.text(Minecraft.getInstance().font, text, x, y, textColor(color), true);
   }

   /// Old `drawCenteredString(fontRenderer, text, x, y, color)` (shadow).
   public static void drawCenteredString(GuiGraphicsExtractor g, String text, int x, int y, int color) {
      g.centeredText(Minecraft.getInstance().font, text, x, y, textColor(color));
   }

   /// Old click sound `PositionedSoundRecord.getMasterRecord(SoundEvents.UI_BUTTON_CLICK, 1.0F)`.
   public static void playClickSound() {
      Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
   }

   /// AWT image → GPU image (ARGB pixels).
   public static NativeImage toNativeImage(BufferedImage image) {
      NativeImage out = new NativeImage(image.getWidth(), image.getHeight(), false);
      for (int y = 0; y < image.getHeight(); y++) {
         for (int x = 0; x < image.getWidth(); x++) {
            out.setPixel(x, y, image.getRGB(x, y));
         }
      }

      return out;
   }

   /// Old `new DynamicTexture(BufferedImage)`.
   public static DynamicTexture dynamicTexture(String label, BufferedImage image) {
      return new DynamicTexture(() -> label, toNativeImage(image));
   }

   /// Old `textureManager.getDynamicTextureLocation(name, texture)`: registers the texture under a fresh id.
   public static Identifier registerDynamicTexture(String name, DynamicTexture texture) {
      String path = "dynamic/" + name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_") + "_" + portDynamicCounter++;
      Identifier id = PortIds.of(Main.MODID, path);
      Minecraft.getInstance().getTextureManager().register(id, texture);
      return id;
   }

   private static int portDynamicCounter = 1;
}
