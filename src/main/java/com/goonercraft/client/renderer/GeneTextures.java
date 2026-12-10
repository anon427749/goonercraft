package com.goonercraft.client.renderer;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.platform.NativeImage;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.entity.Genes;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/// CLIENT: the textures of born girls ([Genes]) - one recoloured copy of her texture per gene set and outfit, made on
/// first use and cached. Which pixels are hair, eyes, accessories or face comes from the UV areas of those bones' cubes
/// in her current model (the same trick as `tools/blaze_texture.py`):
/// - hair: repainted in her hair colour, keeping the texture's shading (brightness relative to the hair's mean);
/// - eyes (`iris*` bones): repainted in her eye colour, white highlights kept;
/// - clothes and accessories (everything below the head, plus accent bones like Jenny's flower): coloured pixels hue
///   shifted by her clothes gene, dark and grey cloth dyed lightly in that hue;
/// - skin (warm, mid-saturated pixels anywhere outside hair and eyes): tanned;
/// - armor (`armor*` bones, every material's column): kept (diamond turned purple with her clothes' hue).
public final class GeneTextures {
   private static final Map<String, Identifier> CACHE = new HashMap<>();
   private static int made;

   /// What a texture pixel belongs to; a pixel used by several bones takes the highest.
   private enum Part { OTHER, FACE, HAIR, ACCENT, EYES, ARMOR }

   private GeneTextures() {
   }

   /// Recoloured textures being made in the background (their keys).
   private static final java.util.Set<String> MAKING = new java.util.HashSet<>();
   /// A recoloured texture → the texture it was made from.
   private static final Map<Identifier, Identifier> BASES = new HashMap<>();

   /// Her recoloured texture. Made in the background the first time (a 4096 px texture held the game for over a second
   /// when she spawned): until it is ready, and if it can't be made, she wears the base texture.
   public static Identifier texture(Identifier base, Genes genes, GirlAnimationProcessor<?> model, int outfit) {
      String key = base + "#" + outfit + "#" + genes.encode();
      Identifier texture = CACHE.get(key);
      if (texture != null) {
         return texture;
      }

      if (MAKING.add(key)) {
         java.util.List<PortBone> bones = new java.util.ArrayList<>(model.topLevelBones());
         Minecraft mc = Minecraft.getInstance();
         net.minecraft.util.Util.backgroundExecutor().execute(() -> {
            NativeImage image = null;
            try {
               image = make(base, genes, bones);
            } catch (Exception e) {
               image = null;
            }

            NativeImage made = image;
            mc.execute(() -> {
               MAKING.remove(key);
               CACHE.put(key, made == null ? base : register(made, base));
            });
         });
      }

      return base;
   }

   /// The texture a recoloured one was made from (itself for any other).
   public static Identifier baseOf(Identifier texture) {
      return BASES.getOrDefault(texture, texture);
   }

   private static Identifier register(NativeImage image, Identifier base) {
      String name = String.format(Locale.ROOT, "genes%d", made++);
      Identifier location = Identifier.withDefaultNamespace("dynamic/" + name);
      Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(() -> name, image));
      BASES.put(location, base);
      return location;
   }

   /// BACKGROUND: the recoloured pixels.
   private static NativeImage make(Identifier base, Genes genes, java.util.List<PortBone> bones) throws java.io.IOException {
      BufferedImage source;
      try (InputStream stream = Minecraft.getInstance().getResourceManager().getResource(base).orElseThrow().open()) {
         source = ImageIO.read(stream);
      }

      int width = source.getWidth();
      int height = source.getHeight();
      int[] pixels = source.getRGB(0, 0, width, height, null, 0, width);   // all at once: one by one was the slow part
      Part[] parts = new Part[width * height];
      Arrays.fill(parts, Part.OTHER);
      for (PortBone bone : bones) {
         mark(bone, Part.OTHER, parts, width, height);
      }

      float hairMean = meanLuminance(pixels, parts, Part.HAIR);
      float eyeMean = meanLuminance(pixels, parts, Part.EYES);
      NativeImage image = new NativeImage(width, height, true);
      for (int y = 0; y < height; y++) {
         for (int x = 0; x < width; x++) {
            int i = y * width + x;
            int argb = pixels[i];
            if (argb >>> 24 != 0) {   // the new image starts see-through
               image.setPixel(x, y, recolour(argb, parts[i], genes, hairMean, eyeMean));
            }
         }
      }

      return image;
   }

   /// Marks the texture pixels of a bone's cubes (and its children's) with its part. The player stand-in (`steve`) has
   /// his own texture.
   private static void mark(PortBone bone, Part inherited, Part[] parts, int width, int height) {
      String name = bone.getName();
      if (name.equals("steve")) {
         return;
      }

      Part part = partOf(name, inherited);
      for (GeoCube cube : bone.childCubes) {
         for (GeoQuad quad : cube.quads()) {
            if (quad == null) {
               continue;
            }

            float minU = 1.0F;
            float minV = 1.0F;
            float maxU = 0.0F;
            float maxV = 0.0F;
            for (GeoVertex vertex : quad.vertices()) {
               minU = Math.min(minU, vertex.texU());
               maxU = Math.max(maxU, vertex.texU());
               minV = Math.min(minV, vertex.texV());
               maxV = Math.max(maxV, vertex.texV());
            }

            int x0 = Math.max(0, (int)Math.floor(minU * width + 0.01F));
            int x1 = Math.min(width, (int)Math.ceil(maxU * width - 0.01F));
            int y0 = Math.max(0, (int)Math.floor(minV * height + 0.01F));
            int y1 = Math.min(height, (int)Math.ceil(maxV * height - 0.01F));
            // armor: also its other materials' columns, 72 / 4096 to the right each (GirlRenderer#calculateBoneArmorColor)
            for (int column = 0; column <= (part == Part.ARMOR ? 4 : 0); column++) {
               int shift = Math.round(column * 72.0F * width / 4096.0F);
               for (int x = Math.min(width, x0 + shift); x < Math.min(width, x1 + shift); x++) {
                  for (int y = y0; y < y1; y++) {
                     int i = y * width + x;
                     if (part.ordinal() > parts[i].ordinal()) {
                        parts[i] = part;
                     }
                  }
               }
            }
         }
      }

      for (PortBone child : bone.childBones) {
         mark(child, part, parts, width, height);
      }
   }

   /// A bone's part: irises are eyes, flowers / ribbons / bows are accents, hair bones (not Galath's `boob*Hair`) hair,
   /// the head the face; anything else takes its parent's.
   private static Part partOf(String name, Part inherited) {
      String lower = name.toLowerCase(Locale.ROOT);
      if (inherited == Part.ARMOR || lower.startsWith("armor")) {   // the armor keeps its material's colours
         return Part.ARMOR;
      }

      if (inherited == Part.EYES || lower.startsWith("iris")) {
         return Part.EYES;
      }

      if (inherited == Part.ACCENT || lower.contains("flower") || lower.contains("ribbon") || lower.startsWith("bow")) {
         return Part.ACCENT;
      }

      if (inherited == Part.HAIR || lower.startsWith("hair") || name.contains("Hair") && !lower.startsWith("boob")) {
         return Part.HAIR;
      }

      return lower.equals("head") ? Part.FACE : inherited;
   }

   private static int recolour(int argb, Part part, Genes genes, float hairMean, float eyeMean) {
      if (argb >>> 24 == 0) {
         return argb;
      }

      int alpha = argb & 0xFF000000;
      int r = argb >> 16 & 0xFF;
      int g = argb >> 8 & 0xFF;
      int b = argb & 0xFF;
      float[] hsv = Color.RGBtoHSB(r, g, b, null);
      switch (part) {
         case ARMOR -> {
            return argb;
         }
         case EYES -> {
            return genes.eyes() < 0 || isHighlight(hsv) ? argb : alpha | shade(genes.eyes(), luminance(r, g, b) / eyeMean);
         }
         case HAIR -> {
            return genes.hair() < 0 ? argb : alpha | shade(genes.hair(), luminance(r, g, b) / hairMean);
         }
         case ACCENT -> {
            return alpha | dye(hsv, genes.clothes(), r, g, b);
         }
         case FACE -> {
            return isSkin(hsv) ? alpha | tan(r, g, b, genes.tan()) : argb;
         }
         default -> {
            return alpha | (isSkin(hsv) ? tan(r, g, b, genes.tan()) : dye(hsv, genes.clothes(), r, g, b));
         }
      }
   }

   /// Warm, mid-saturated, not too dark: skin (and Bia's fur).
   private static boolean isSkin(float[] hsv) {
      float hue = hsv[0] * 360.0F;
      return (hue <= 50.0F || hue >= 345.0F) && hsv[1] >= 0.12F && hsv[1] <= 0.75F && hsv[2] >= 0.25F;
   }

   private static boolean isHighlight(float[] hsv) {
      return hsv[1] < 0.15F && hsv[2] > 0.8F;
   }

   /// Coloured cloth: hue shifted by `shift` degrees. Dark or grey cloth: lightly dyed in that hue. White and black stay.
   private static int dye(float[] hsv, float shift, int r, int g, int b) {
      if (shift == 0.0F) {
         return r << 16 | g << 8 | b;
      }

      if (hsv[1] >= 0.18F) {
         return Color.HSBtoRGB(hsv[0] + shift / 360.0F, hsv[1], hsv[2]) & 0xFFFFFF;
      }

      if (hsv[2] >= 0.08F && hsv[2] <= 0.8F) {
         return Color.HSBtoRGB(shift / 360.0F, 0.3F, hsv[2]) & 0xFFFFFF;
      }

      return r << 16 | g << 8 | b;
   }

   /// Darker and warmer.
   private static int tan(int r, int g, int b, float tan) {
      return channel(r * tan) << 16 | channel(g * (float)Math.pow(tan, 1.25)) << 8 | channel(b * (float)Math.pow(tan, 1.6));
   }

   /// `rgb` brightened or darkened by `factor` (the pixel's brightness relative to its part's mean keeps the shading).
   private static int shade(int rgb, float factor) {
      factor = Math.max(0.25F, Math.min(1.8F, factor));
      return channel((rgb >> 16 & 0xFF) * factor) << 16 | channel((rgb >> 8 & 0xFF) * factor) << 8 | channel((rgb & 0xFF) * factor);
   }

   private static int channel(float value) {
      return Math.max(0, Math.min(255, Math.round(value)));
   }

   private static float luminance(int r, int g, int b) {
      return 0.299F * r + 0.587F * g + 0.114F * b;
   }

   private static float meanLuminance(int[] pixels, Part[] parts, Part part) {
      double sum = 0.0;
      int count = 0;
      for (int i = 0; i < parts.length; i++) {
         if (parts[i] == part) {
            int argb = pixels[i];
            if (argb >>> 24 != 0 && (part != Part.EYES || !isHighlight(Color.RGBtoHSB(argb >> 16 & 0xFF, argb >> 8 & 0xFF, argb & 0xFF, null)))) {
               sum += luminance(argb >> 16 & 0xFF, argb >> 8 & 0xFF, argb & 0xFF);
               count++;
            }
         }
      }

      return count == 0 ? 128.0F : Math.max(8.0F, (float)(sum / count));
   }
}
