package com.goonercraft.entity;

import java.util.Locale;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/// Inherited looks of a girl born from a [Pregnancy] (roadmap 7), painted into a recoloured copy of her texture
/// (`GeneTextures`, client): her hair colour and eye colour (RGB, -1 = her mother's base look), a hue shift for her
/// clothes and accessories (degrees, 0 = unchanged) and a skin tan (1 = her normal skin, lower = darker and warmer).
/// Rolled at birth from the mother's genes (her base look when she has none): each trait is either inherited or rerolled,
/// so every daughter looks clearly different - and her own daughters drift on from her.
///
/// State: [BaseGirlEntity#GENES] = `"<hair rrggbb|->|<eyes rrggbb|->|<clothes hue>|<tan>"`, "" for a girl who wasn't born.
public record Genes(int hair, int eyes, float clothes, float tan) {
   /// Off for now (the user, 2026-11-29): no colour variants of the girls. Every girl, a daughter too, wears her type's
   /// own look; the genes stay saved, so turning this on brings the colours of girls born meanwhile back.
   public static final boolean COLOURS = false;

   /// The base look of a girl: nothing changed.
   public static final Genes BASE = new Genes(-1, -1, 0.0F, 1.0F);
   public static final float MIN_TAN = 0.72F;
   /// Hair colours: platinum, blonde, copper, auburn, chestnut, raven, silver, pink.
   private static final int[] HAIR = {0xF2E4BC, 0xE6BE5A, 0xD06C34, 0x8E3A24, 0x6A4028, 0x2C2632, 0xC8CCD8, 0xF08CB4};
   /// Eye colours: blue, green, amber, violet, grey, red, teal.
   private static final int[] EYES = {0x3C78E0, 0x3CA050, 0xD08A20, 0x8A50D0, 0x8A96A0, 0xC03030, 0x2AA6A0};
   /// Chance a daughter keeps her mother's hair / eyes / clothes colours instead of rolling new ones.
   private static final float KEEP_HAIR = 0.3F;
   private static final float KEEP_EYES = 0.25F;
   private static final float KEEP_CLOTHES = 0.2F;
   /// How far a rolled colour channel may wander (0-255).
   private static final int JITTER = 14;

   /// Her genes, or null when she wasn't born (both sides: synced).
   public static Genes of(BaseGirlEntity girl) {
      String state = girl.getEntityData().get(BaseGirlEntity.GENES);
      if (state.isEmpty()) {
         return null;
      }

      String[] parts = state.split("\\|");
      try {
         return new Genes(colour(parts[0]), colour(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3]));
      } catch (RuntimeException e) {
         return null;
      }
   }

   public String encode() {
      return String.format(Locale.ROOT, "%s|%s|%.1f|%.3f", hex(this.hair), hex(this.eyes), this.clothes, this.tan);
   }

   /// SERVER, at birth: the daughter's genes - per trait the mother's, or a new roll (jittered so no two match).
   public static Genes roll(Genes mother, RandomSource random) {
      int hair = random.nextFloat() < KEEP_HAIR ? mother.hair : jitter(HAIR[random.nextInt(HAIR.length)], random);
      int eyes = random.nextFloat() < KEEP_EYES ? mother.eyes : jitter(EYES[random.nextInt(EYES.length)], random);
      float clothes = random.nextFloat() < KEEP_CLOTHES ? mother.clothes : 30.0F + random.nextFloat() * 300.0F;
      float tan = Mth.clamp(mother.tan - Math.abs((float)random.nextGaussian()) * 0.09F + 0.03F, MIN_TAN, 1.0F);
      return new Genes(hair, eyes, clothes, tan);
   }

   private static int colour(String part) {
      return part.equals("-") ? -1 : Integer.parseInt(part, 16);
   }

   private static String hex(int rgb) {
      return rgb < 0 ? "-" : String.format(Locale.ROOT, "%06x", rgb);
   }

   private static int jitter(int rgb, RandomSource random) {
      int r = Mth.clamp((rgb >> 16 & 0xFF) + random.nextInt(2 * JITTER + 1) - JITTER, 0, 255);
      int g = Mth.clamp((rgb >> 8 & 0xFF) + random.nextInt(2 * JITTER + 1) - JITTER, 0, 255);
      int b = Mth.clamp((rgb & 0xFF) + random.nextInt(2 * JITTER + 1) - JITTER, 0, 255);
      return r << 16 | g << 8 | b;
   }
}
