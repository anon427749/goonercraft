package com.goonercraft.client.renderer;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;

/// CLIENT: the condom's fill as it plays out ([GirlRenderer] condom, roadmap 7). When the loads in a worn condom
/// ([BaseGirlEntity#CONDOM]) go up, the new load arrives over [#FILL_TICKS] in [#PULSES] spurts instead of at once: the
/// dick twitches with every spurt ([#twitch]) and the reservoir fills step by step ([#loads] is fractional meanwhile).
public final class CondomFx {
   static final int FILL_TICKS = 44;
   /// When the spurts come, in ticks after the load was counted.
   static final int[] PULSES = {2, 7, 15, 23, 31};
   private static final Map<BaseGirlEntity, Fill> FILLS = new WeakHashMap<>();

   private CondomFx() {
   }

   private static final class Fill {
      int seen = -1;
      float from;
      int to;
      long start = Long.MIN_VALUE;
   }

   private static Fill fill(BaseGirlEntity girl) {
      Fill fill = FILLS.computeIfAbsent(girl, g -> new Fill());
      int state = girl.getEntityData().get(BaseGirlEntity.CONDOM);
      int loads = state < 0 || state == BaseGirlEntity.CONDOM_TORN || state == BaseGirlEntity.CONDOM_WARDEN || state >= BaseGirlEntity.CONDOM_BURNING ? 0 : Math.min(4, state);
      if (fill.seen < 0 || loads < fill.seen) {
         fill.from = loads;
         fill.start = Long.MIN_VALUE;
      } else if (loads > fill.seen) {
         fill.from = fill.seen;
         fill.start = girl.level().getGameTime();
      }

      fill.seen = loads;
      fill.to = loads;
      return fill;
   }

   private static float age(BaseGirlEntity girl, Fill fill, float partialTick) {
      return fill.start == Long.MIN_VALUE ? Float.MAX_VALUE : girl.level().getGameTime() - fill.start + partialTick;
   }

   /// The loads to draw, 0..4: fractional while a new load spurts in (one step per spurt).
   public static float loads(BaseGirlEntity girl, float partialTick) {
      Fill fill = fill(girl);
      float age = age(girl, fill, partialTick);
      if (age >= FILL_TICKS) {
         return fill.to;
      }

      float done = 0.0F;
      float[] steps = {0.0F, 0.35F, 0.65F, 0.88F, 1.0F};
      for (int i = 1; i < PULSES.length; i++) {
         float t = Mth.clamp((age - PULSES[i]) / 4.0F, 0.0F, 1.0F);
         done = Math.max(done, Mth.lerp(t, steps[i - 1], steps[i]));
      }

      return Mth.lerp(done, fill.from, fill.to);
   }

   /// The dick's twitch now (radians, up is negative X like the scene animations): a quick kick per spurt, each weaker.
   public static float twitch(BaseGirlEntity girl, float partialTick) {
      Fill fill = fill(girl);
      float age = age(girl, fill, partialTick);
      if (age >= FILL_TICKS) {
         return 0.0F;
      }

      float angle = 0.0F;
      for (int i = 0; i < PULSES.length; i++) {
         float t = age - PULSES[i];
         if (t >= 0.0F && t < 5.0F) {
            float strength = 1.0F - i * 0.15F;
            angle += (t < 2.4F ? Mth.sin(t / 2.4F * Mth.PI) : -0.12F * Mth.sin((t - 2.4F) / 2.6F * Mth.PI)) * 5.0F * strength;
         }
      }

      return -angle * Mth.DEG_TO_RAD;
   }
}
