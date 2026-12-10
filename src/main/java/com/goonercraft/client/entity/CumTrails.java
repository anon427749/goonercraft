package com.goonercraft.client.entity;

import com.goonercraft.entity.CumLeak;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.api.IPositionProvider;
import com.goonercraft.api.ITargetProvider;
import com.goonercraft.compat.PortIds;
import com.goonercraft.client.renderer.DynamicTrailRenderer;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/**
 * <b>Role.</b> CLIENT-only helper that renders the "cummy" cum-trail
 * overlays: holds a list of {@link DynamicTrailRenderer}s, updates them every
 * client tick and renders the bound texture in the world render pass. Girls
 * register trails from their animation sound listeners (e.g. the creampie
 * and masterbate keyframes in {@link GalathEntity#registerControllers} and
 * the threesome in {@link ManglelieEntity}); {@link #spawnCummyTrails(BaseGirlEntity)}
 * clears all trails of a girl (scene end).
 * <p>
 * <b>Pitfalls.</b> The render list is static and never cleared except via
 * {@code spawnCummyTrails} — trails leak if a girl despawns without a cum
 * reset path.
 */
/// Client only (register an instance on `NeoForge.EVENT_BUS` from client code). 1.12 `RenderWorldLastEvent` →
/// `SubmitCustomGeometryEvent`; the renderers submit through the event's collector.
public class CumTrails {
   static final Identifier cummyTexture = PortIds.of("goonercraft", "textures/cummy.png");
   static Minecraft mc;
   static List<DynamicTrailRenderer> trailRenderers = new ArrayList<>();

   @SubscribeEvent
   public void onRenderWorldLast(SubmitCustomGeometryEvent event) {
      mc = Minecraft.getInstance();
      float partialTicks = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      if (mc.player != null) {
         for (DynamicTrailRenderer renderer : trailRenderers) {
            renderer.renderTrail(mc, event.getPoseStack(), event.getSubmitNodeCollector(), partialTicks);
         }

         com.goonercraft.client.fluid.Fluids.render(event.getPoseStack(), event.getSubmitNodeCollector(), partialTicks);
      }
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Pre event) {
      for (DynamicTrailRenderer renderer : trailRenderers) {
         renderer.updateTrails();
      }

      trailRenderers.removeIf(DynamicTrailRenderer::expired);
      CumLeak.tick();
      com.goonercraft.client.fluid.Wetness.tick();
      com.goonercraft.client.fluid.Fluids.tick();
      com.goonercraft.client.fluid.GirlCum.tick();
      com.goonercraft.client.gui.GirlScreen.closeIfGone();   // her menu closes when she dies
   }

   /// How many trails of this girl are drawn (the scene test checks the cum after a scene).
   public static int trailsOf(BaseGirlEntity girl) {
      int count = 0;
      for (DynamicTrailRenderer renderer : trailRenderers) {
         if (renderer.ownerEntity == girl) {
            count++;
         }
      }

      return count;
   }

   public static void registerTrail(DynamicTrailRenderer renderer) {
      trailRenderers.add(renderer);
   }

   public static void createTrail(int maxSegmentsCount, IPositionProvider positionProvider, ITargetProvider targetProvider, BaseGirlEntity girl, float randomnessRadius, float maxDistance) {
      trailRenderers.add(new DynamicTrailRenderer(maxSegmentsCount, positionProvider, targetProvider, girl, randomnessRadius, maxDistance));
   }

   /**
    * Removes every cum trail owned by the given girl (called on scene end so
    * trails do not persist into the next scene).
    */
   public static void spawnCummyTrails(@Nonnull BaseGirlEntity girl) {
      ArrayList<DynamicTrailRenderer> toRemove = new ArrayList<>();

      for (DynamicTrailRenderer renderer : trailRenderers) {
         if (renderer.ownerEntity.getGirlId().equals(girl.getGirlId())) {
            toRemove.add(renderer);
         }
      }

      trailRenderers.removeAll(toRemove);
   }

}
