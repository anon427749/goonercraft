package com.goonercraft.client.paint;

import com.goonercraft.Main;
import com.goonercraft.paint.Paint;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/// CLIENT: the stamps' pictures as alpha masks (`textures/paint/<id>.png`, white on clear), read once.
final class Stamps {
   /// Per stamp: its alpha (0..1, row by row) and its size; null until read, an empty mask if it can't be read.
   private static final float[][] MASKS = new float[Paint.STAMPS.length][];
   private static final int[][] SIZES = new int[Paint.STAMPS.length][];

   private Stamps() {
   }

   static Identifier texture(int index) {
      return Identifier.fromNamespaceAndPath(Main.MODID, "textures/paint/" + Paint.STAMPS[Math.floorMod(index, Paint.STAMPS.length)] + ".png");
   }

   static float[] mask(int index) {
      int i = Math.floorMod(index, Paint.STAMPS.length);
      if (MASKS[i] == null) {
         load(i);
      }

      return MASKS[i];
   }

   static int[] size(int index) {
      int i = Math.floorMod(index, Paint.STAMPS.length);
      if (SIZES[i] == null) {
         load(i);
      }

      return SIZES[i];
   }

   private static void load(int i) {
      MASKS[i] = new float[1];
      SIZES[i] = new int[]{1, 1};
      try {
         Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(texture(i));
         if (resource.isEmpty()) {
            return;
         }

         try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
            int w = image.getWidth();
            int h = image.getHeight();
            float[] alpha = new float[w * h];
            for (int y = 0; y < h; y++) {
               for (int x = 0; x < w; x++) {
                  alpha[y * w + x] = (image.getPixel(x, y) >>> 24) / 255.0F;
               }
            }

            MASKS[i] = alpha;
            SIZES[i] = new int[]{w, h};
         }
      } catch (Exception e) {
         Main.LOGGER.warn("[paint] stamp {}: {}", Paint.STAMPS[i], e.toString());
      }
   }

   /// The mask at (u, v) in 0..1 (bilinear), 0 outside.
   static float sample(int index, float u, float v) {
      if (u < 0.0F || v < 0.0F || u > 1.0F || v > 1.0F) {
         return 0.0F;
      }

      float[] m = mask(index);
      int[] s = size(index);
      int w = s[0];
      int h = s[1];
      if (m.length < w * h || w < 2 || h < 2) {
         return 0.0F;
      }

      float x = u * (w - 1);
      float y = v * (h - 1);
      int x0 = Math.min(w - 2, (int)x);
      int y0 = Math.min(h - 2, (int)y);
      float fx = x - x0;
      float fy = y - y0;
      float a = m[y0 * w + x0] * (1 - fx) + m[y0 * w + x0 + 1] * fx;
      float b = m[(y0 + 1) * w + x0] * (1 - fx) + m[(y0 + 1) * w + x0 + 1] * fx;
      return a * (1 - fy) + b * fy;
   }
}
