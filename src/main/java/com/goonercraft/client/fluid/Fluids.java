package com.goonercraft.client.fluid;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/// CLIENT: ticks and draws the world fluids together ([FluidDrops], [BodyFluid], [ModelFluid], [FluidStrings],
/// [BlockStains]), clears them in a new world, and times them (dev stats). Called from [com.goonercraft.client.entity.CumTrails].
/// Never throws (an exception while rendering kills the client).
public final class Fluids {
   private static Level level;
   /// Dev: nanoseconds of the last tick and the last frame's gathering.
   private static long tickNanos;
   private static long renderNanos;

   private Fluids() {
   }

   /// Every client tick.
   public static void tick() {
      long start = System.nanoTime();
      Minecraft mc = Minecraft.getInstance();
      try {
         if (mc.level != level) {
            clear();
            level = mc.level;
         }

         if (level == null) {
            return;
         }

         Vec3 camera = mc.gameRenderer.mainCamera().position();
         FluidDrops.tick(level, camera);
         BodyFluid.tick();
         ModelFluid.tick();
         FluidStrings.sceneTick();
         FluidStrings.tick(level);
         BlockStains.tick(level);
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] tick: {}", e.toString());
      }

      tickNanos = System.nanoTime() - start;
   }

   /// In `SubmitCustomGeometryEvent` (`poseStack` at the camera).
   public static void render(PoseStack poseStack, SubmitNodeCollector collector, float partialTicks) {
      long start = System.nanoTime();
      Minecraft mc = Minecraft.getInstance();
      if (level == null || mc.level != level) {
         return;
      }

      try {
         Vec3 camera = mc.gameRenderer.mainCamera().position();
         BlockStains.render(poseStack, collector, camera, level);
         FluidDrops.render(poseStack, collector, camera, partialTicks, level);
         FluidStrings.render(poseStack, collector, camera, partialTicks, level);
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] render: {}", e.toString());
      }

      renderNanos = System.nanoTime() - start;
   }

   public static void clear() {
      FluidDrops.clear();
      FluidStrings.clear();
      BlockStains.clear();
      BodyFluid.clear();
      Goo.clear();
      ModelFluid.clear();
   }

   /// Dev: counts and costs.
   public static String stats() {
      return String.format(java.util.Locale.ROOT, "%s, clings %d, strings %d, stains %d (uploads %d), wet uploads %d, tick %.2f ms, gather %.2f ms; %s",
         FluidDrops.describe(), BodyFluid.clingCount() + ModelFluid.clingCount(), FluidStrings.count(), BlockStains.count(), BlockStains.uploads,
         WetMap.uploads, tickNanos / 1.0E6, renderNanos / 1.0E6, BodyFluid.describe() + ModelFluid.describe());
   }
}
