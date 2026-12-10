package com.goonercraft.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.goonercraft.compat.PortIds;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/// CLIENT: netherite armor on the girls. Their textures only have diamond, gold, iron, chainmail and leather columns,
/// so netherite is made from her diamond armor: the same pieces and shading, its cyan turned into netherite's dark
/// greys by brightness. Only her armor's part of the texture (the [#window] its armor bones use) is copied into a
/// texture of its own, once per girl texture; the armor bones are drawn with it, their UVs moved into that part.
public final class NetheriteArmor {
   /// Netherite's ramp, dark to light (its armor item's colours).
   private static final int[][] RAMP = {{30, 25, 27}, {49, 41, 43}, {68, 59, 61}, {86, 79, 82}, {118, 108, 111}};
   /// By her texture and the piece's window; null values: that one can't be made.
   private static final Map<String, Texture> TEXTURES = new HashMap<>();

   private NetheriteArmor() {
   }

   /// The netherite texture and where in her texture it was cut (u0, v0, width, height; normalized).
   public record Texture(Identifier id, float[] window) {
   }

   /// Her texture's netherite armor for the armor bones whose UVs lie in `window` (diamond column, normalized
   /// u0, v0, u1, v1); null when her texture can't be read (a skin made at runtime): netherite is tinted iron then.
   @Nullable
   public static Texture of(Identifier base, float[] window) {
      if (base == null || window == null) {
         return null;
      }

      String key = base + "|" + java.util.Arrays.toString(window);
      if (!TEXTURES.containsKey(key)) {
         TEXTURES.put(key, build(base, window));
      }

      return TEXTURES.get(key);
   }

   @Nullable
   private static Texture build(Identifier base, float[] window) {
      NativeImage source;
      try (InputStream in = Minecraft.getInstance().getResourceManager().getResource(base).orElseThrow().open()) {
         source = NativeImage.read(in);
      } catch (Exception e) {
         return null;
      }

      try {
         int w = source.getWidth();
         int h = source.getHeight();
         int x0 = Math.max(0, (int)Math.floor(window[0] * w));
         int y0 = Math.max(0, (int)Math.floor(window[1] * h));
         int x1 = Math.min(w, (int)Math.ceil(window[2] * w));
         int y1 = Math.min(h, (int)Math.ceil(window[3] * h));
         if (x1 <= x0 || y1 <= y0) {
            return null;
         }

         NativeImage out = new NativeImage(x1 - x0, y1 - y0, true);
         for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
               out.setPixel(x - x0, y - y0, netherite(source.getPixel(x, y)));
            }
         }

         Identifier id = PortIds.of("goonercraft", "dynamic/netherite_" + TEXTURES.size());
         Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "goonercraft netherite " + base, out));
         return new Texture(id, new float[]{(float)x0 / w, (float)y0 / h, (float)(x1 - x0) / w, (float)(y1 - y0) / h});
      } finally {
         source.close();
      }
   }

   /// A diamond armor pixel (ARGB) as netherite: its brightness picks the shade on [#RAMP]; alpha kept.
   static int netherite(int argb) {
      int alpha = argb >>> 24;
      if (alpha == 0) {
         return 0;
      }

      int r = argb >> 16 & 0xFF;
      int g = argb >> 8 & 0xFF;
      int b = argb & 0xFF;
      // diamond's shades run from a dark teal outline (~90) to its light cyan (~210)
      float t = Math.max(0.0F, Math.min(1.0F, ((0.3F * r + 0.59F * g + 0.11F * b) - 70.0F) / 150.0F));
      float at = t * (RAMP.length - 1);
      int i = Math.min(RAMP.length - 2, (int)at);
      float f = at - i;
      int[] c = new int[3];
      for (int k = 0; k < 3; k++) {
         c[k] = Math.round(RAMP[i][k] + (RAMP[i + 1][k] - RAMP[i][k]) * f);
      }

      return alpha << 24 | c[0] << 16 | c[1] << 8 | c[2];
   }
}
