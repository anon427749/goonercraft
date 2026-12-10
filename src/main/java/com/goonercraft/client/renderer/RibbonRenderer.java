package com.goonercraft.client.renderer;

import com.goonercraft.util.VectorMath;
import com.goonercraft.util.RgbaColor;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> CLIENT-side renderer for animated ribbons (scene effects, editor
 * previews). Builds a wavy quad strip whose per-segment rotation is driven by
 * three {@link WaveFunction}s evaluated over time, then draws it as a colored
 * triangle strip.
 * <p>
 * <b>Pitfall.</b> {@code renderRibbonStrip} draws 4 faces per segment pair and
 * assumes the caller began a {@code POSITION_COLOR} buffer — do not change the
 * vertex format or the strip tears.
 */
public class RibbonRenderer {
   /// Old immediate draw (Tessellator + POSITION_COLOR quads) → one submission with a position-colour quads render type.
   public static void renderRibbon(PoseStack poseStack, SubmitNodeCollector collector, Minecraft minecraft, RibbonRenderer.RibbonConfig config) {
      collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, buffer) -> renderRibbon(pose, buffer, minecraft, config));
   }

   /// The geometry of [#renderRibbon] written into `buffer` (POSITION_COLOR quads).
   public static void renderRibbon(PoseStack.Pose pose, VertexConsumer buffer, Minecraft minecraft, RibbonRenderer.RibbonConfig config) {
      Vec3[] basePoints = new Vec3[]{
         new Vec3(-config.thickness, -config.advance, 0.0), new Vec3(-config.thickness, config.advance, 0.0), new Vec3(config.thickness, config.advance, 0.0), new Vec3(config.thickness, -config.advance, 0.0)
      };
      Vec3 advanceVec = new Vec3(0.0, 0.0, -config.length);
      Vec3 widthVec = VectorMath.scale(advanceVec.normalize(), config.width);
      Vec3[] startQuad = new Vec3[4];
      System.arraycopy(basePoints, 0, startQuad, 0, 4);
      ArrayList segments = new ArrayList();
      float ticks = minecraft.player.tickCount + minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);

      for (int i = 0; i <= config.segmentCount; i++) {
         Vec3[] quad = new Vec3[4];
         float progress = 1.0F - (float)i / config.segmentCount;

         for (int j = 0; j < 4; j++) {
            Vec3 point = basePoints[j];
            quad[j] = new Vec3(point.x * progress, point.y, point.z).add(widthVec);
         }

         segments.add(quad);
         advanceVec = VectorMath.rotateByEuler(advanceVec, config.xWaveFn.getPoint(i, ticks), config.yWaveFn.getPoint(i, ticks), config.zWaveFn.getPoint(i, ticks));
         widthVec = widthVec.add(advanceVec);
      }

      renderRibbonStrip(pose, buffer, startQuad, (Vec3[])segments.get(0), config.color);

      for (int i2 = 0; i2 < config.segmentCount - 1; i2++) {
         Vec3[] quadA = (Vec3[])segments.get(i2);
         Vec3[] quadB = (Vec3[])segments.get(i2 + 1);
         renderRibbonStrip(pose, buffer, quadA, quadB, config.color);
      }

   }

   static float getWaveOffset(float x, float frequency, float time, int index, float amplitude) {
      return (float)(Math.sin(x * frequency + time * index) * amplitude);
   }

   static void renderRibbonStrip(PoseStack.Pose pose, VertexConsumer buffer, Vec3[] quadA, Vec3[] quadB, RgbaColor color) {
      buffer.addVertex(pose, (float)quadA[1].x, (float)quadA[1].y, (float)quadA[1].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[2].x, (float)quadA[2].y, (float)quadA[2].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[2].x, (float)quadB[2].y, (float)quadB[2].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[1].x, (float)quadB[1].y, (float)quadB[1].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[0].x, (float)quadA[0].y, (float)quadA[0].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[1].x, (float)quadA[1].y, (float)quadA[1].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[1].x, (float)quadB[1].y, (float)quadB[1].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[0].x, (float)quadB[0].y, (float)quadB[0].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[2].x, (float)quadA[2].y, (float)quadA[2].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[3].x, (float)quadA[3].y, (float)quadA[3].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[3].x, (float)quadB[3].y, (float)quadB[3].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[2].x, (float)quadB[2].y, (float)quadB[2].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[0].x, (float)quadA[0].y, (float)quadA[0].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadA[3].x, (float)quadA[3].y, (float)quadA[3].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[3].x, (float)quadB[3].y, (float)quadB[3].z).setColor(color.red, color.green, color.blue, color.alpha);
      buffer.addVertex(pose, (float)quadB[0].x, (float)quadB[0].y, (float)quadB[0].z).setColor(color.red, color.green, color.blue, color.alpha);
   }

   @FunctionalInterface
   public interface WaveFunction {
      float getPoint(int index, float time);
   }

   public static class RibbonConfig {
      public RgbaColor color;
      public float width;
      public int segmentCount;
      public float length;
      public RibbonRenderer.WaveFunction xWaveFn;
      public RibbonRenderer.WaveFunction yWaveFn;
      public RibbonRenderer.WaveFunction zWaveFn;
      public float thickness;
      public float advance;

      public RibbonConfig(RgbaColor color, float width, int segmentCount, float length, RibbonRenderer.WaveFunction xWaveFn, RibbonRenderer.WaveFunction yWaveFn, RibbonRenderer.WaveFunction zWaveFn, float thickness, float advance) {
         this.color = color;
         this.width = width;
         this.segmentCount = segmentCount;
         this.length = length;
         this.xWaveFn = xWaveFn;
         this.yWaveFn = yWaveFn;
         this.zWaveFn = zWaveFn;
         this.thickness = thickness;
         this.advance = advance;
      }

      public RibbonRenderer.RibbonConfig copy() {
         return new RibbonRenderer.RibbonConfig(this.color, this.width, this.segmentCount, this.length, this.xWaveFn, this.yWaveFn, this.zWaveFn, this.thickness, this.advance);
      }
   }
}
