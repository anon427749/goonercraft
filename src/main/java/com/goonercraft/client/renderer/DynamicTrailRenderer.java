package com.goonercraft.client.renderer;

import com.goonercraft.client.fluid.FluidMesh;
import com.goonercraft.client.fluid.Strand;
import com.goonercraft.util.TrailSegment;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.Reference;
import com.goonercraft.api.IPositionProvider;
import com.goonercraft.api.ITargetProvider;
import com.goonercraft.entity.BaseGirlEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * <b>Role.</b> CLIENT-side ribbon/trail renderer used by girl scene effects
 * (energy tendrils etc.). Maintains a ring of {@link TrailSegment}s that are
 * spawned from the source position provider, drift toward the target provider
 * with jitter, and are drawn as a sorted translucent polyline with per-segment
 * partial-tick interpolation.
 * <p>
 * <b>Pitfalls.</b> {@code renderTrailSegments} insertion-sorts segments by
 * distance (bubble pass) so the strip renders back-to-front — reordering logic
 * must stay. {@link RotationHelper#lerpVec3dDouble} here is correct (render
 * interpolation by partial ticks); do not swap to the INT step variant.
 */
public class DynamicTrailRenderer {
   static final int MAX_TICKS_AGE = 30;
   static final int SEGMENTS_PER_TICK = 6;
   static final int BATCH_SIZE = 6;
   static final float ALPHA_THRESHOLD = 0.15F;
   List<TrailSegment> trailSegments = new ArrayList<>();
   final int maxSegmentsCount;
   final IPositionProvider sourcePositionProvider;
   final ITargetProvider targetPositionProvider;
   public final BaseGirlEntity ownerEntity;
   final float randomnessRadius;
   final float maxDistance;
   /// A slow trail ([#leak]) spawns this many segments per client tick instead of 6 per frame (0 = the old burst).
   int spawnPerTick;
   /// Client ticks until the trail is gone ([#leak]); -1 = until the girl's trails are cleared.
   int ticksLeft = -1;

   public DynamicTrailRenderer(int maxSegmentsCount, IPositionProvider sourcePositionProvider, ITargetProvider targetPositionProvider, BaseGirlEntity ownerEntity, float randomnessRadius, float maxDistance) {
      this.maxSegmentsCount = maxSegmentsCount;
      this.sourcePositionProvider = sourcePositionProvider;
      this.targetPositionProvider = targetPositionProvider;
      this.ownerEntity = ownerEntity;
      this.randomnessRadius = randomnessRadius;
      this.maxDistance = maxDistance;
   }

   /// A slow leak instead of a burst: `perTick` segments every client tick (until the segment count is reached), the
   /// whole trail gone after `lifetime` ticks.
   /// Size factor of the drops of a leak ([#leak]): 1 = the dribble after a scene; bigger for a short spurt.
   float dropScale = 1.0F;

   public DynamicTrailRenderer dropScale(float scale) {
      this.dropScale = scale;
      return this;
   }

   public DynamicTrailRenderer leak(int perTick, int lifetime) {
      this.spawnPerTick = perTick;
      this.ticksLeft = lifetime;
      return this;
   }

   /// Whether its lifetime ([#leak]) is over.
   public boolean expired() {
      return this.ticksLeft == 0;
   }

   /// Drops of a leak let out so far ([FluidDrops]).
   private int emitted;
   /// Client ticks since the leak started.
   private int leakAge;

   /// A leak's drops go to the shared emitter ([FluidDrops]): out of her hole, slowly, sticking to her thighs and the
   /// blocks below.
   private void emitDrops(int count) {
      if (this.emitted == 0) {
         // the first of it lands on her around her hole and runs down
         com.goonercraft.client.fluid.BodyFluid.splash(this.ownerEntity, this.targetPositionProvider.getTargetPosition(this.ownerEntity), 0.09,
            Math.round(3 * this.dropScale), com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 0.7 * this.dropScale);
      }

      for (int i = 0; i < count && this.emitted < this.maxSegmentsCount; i++) {
         Vec3 at = this.targetPositionProvider.getTargetPosition(this.ownerEntity);
         Vec3 source = this.sourcePositionProvider.getPosition(this.ownerEntity);
         // the old trail's velocity (per second, its 0.05 s step) as blocks per tick
         Vec3 velocity = new Vec3(
            source.x + (Reference.RANDOM.nextFloat() * 2.0F - 1.0F) * this.randomnessRadius,
            source.y + (Reference.RANDOM.nextFloat() * 2.0F - 1.0F) * this.randomnessRadius,
            source.z + (Reference.RANDOM.nextFloat() * 2.0F - 1.0F) * this.randomnessRadius
         ).scale(0.05);
         double volume = com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * this.dropScale * (0.5 + Reference.RANDOM.nextFloat());
         // she doesn't catch her own leak for a while: it falls off her (it coated her whole body before)
         com.goonercraft.client.fluid.FluidDrops.emit(at, velocity, volume, this.ownerEntity, 12);
         this.emitted++;
      }
   }

   private void spawnSegments(int count) {
      for (int i = 0; i < count && this.trailSegments.size() < this.maxSegmentsCount; i++) {
         Vec3 sourcePos = this.sourcePositionProvider.getPosition(this.ownerEntity);
         this.trailSegments
            .add(
               new TrailSegment(
                  this.ownerEntity.level(),
                  this.targetPositionProvider.getTargetPosition(this.ownerEntity),
                  new Vec3(
                     sourcePos.x + (Reference.RANDOM.nextFloat() * 2.0F - 1.0F) * this.randomnessRadius,
                     sourcePos.y + (Reference.RANDOM.nextFloat() * 2.0F - 1.0F) * this.randomnessRadius,
                     sourcePos.z + (Reference.RANDOM.nextFloat() * 2.0F - 1.0F) * this.randomnessRadius
                  )
               )
            );
      }
   }

   /// The fluid's tint texture (plain soft white; the look comes from the mesh and the fluid shader).
   public static Identifier texture() {
      return Identifier.fromNamespaceAndPath("goonercraft", "textures/fluid/cum.png");
   }

   /// A leak's string hanging from her hole while it runs ([Strand]); null otherwise.
   private Strand strand;
   /// Fluid fed into the string per tick while it leaks (blocks³).
   static final double STRAND_FEED = 1.6E-6;

   /// Client only. 1.12 drew white GL_POLYGONs (a new one whenever two points were further apart than
   /// `maxDistance`) relative to the interpolated player position with culling off. Now the segments are strung into
   /// smooth tubes (a new one where two points are further apart than `maxDistance`) with a round drop at each end,
   /// drawn with the fluid shader ([PortRenderTypes#fluid]); `poseStack` is at the camera (as in `SubmitCustomGeometryEvent`).
   public void renderTrail(Minecraft minecraft, PoseStack poseStack, SubmitNodeCollector collector, float partialTicks) {
      if (this.spawnPerTick == 0 && this.trailSegments.size() < this.maxSegmentsCount) {
         this.spawnSegments(6);
      }

      if (this.spawnPerTick > 0) {
         this.renderDrops(minecraft, poseStack, collector, partialTicks);
         return;
      }

      Vec3 camera = minecraft.gameRenderer.mainCamera().position();
      this.renderTrailSegments();
      List<List<Vec3>> lines = new ArrayList<>();
      List<Vec3> line = new ArrayList<>();
      Vec3 lastPos = null;

      for (TrailSegment segment : this.trailSegments) {
         Vec3 segmentPos = RotationHelper.lerpVec3dDouble(segment.offset, segment.velocity, partialTicks);
         if (lastPos == null) {
            lastPos = segmentPos;
         }

         if (lastPos.distanceTo(segmentPos) > this.maxDistance) {
            lines.add(line);
            line = new ArrayList<>();
         }

         line.add(segmentPos.subtract(camera));
         lastPos = segmentPos;
      }

      lines.add(line);
      int light = this.light(minecraft);
      collector.submitCustomGeometry(poseStack, PortRenderTypes.fluid(texture()), (pose, buffer) -> {
         for (List<Vec3> points : lines) {
            portStrand(pose, buffer, points, light);
         }
      });
   }

   /// A string of fluid through `points` (camera relative): a tube thickest in its middle, thinning to its ends, with
   /// a drop on each end.
   static void portStrand(PoseStack.Pose pose, VertexConsumer buffer, List<Vec3> points, int light) {
      int count = points.size();
      if (count == 0) {
         return;
      }

      float[] xyz = new float[count * 3];
      float[] radius = new float[count];
      float[] alpha = new float[count];
      for (int i = 0; i < count; i++) {
         Vec3 p = points.get(i);
         xyz[i * 3] = (float)p.x;
         xyz[i * 3 + 1] = (float)p.y;
         xyz[i * 3 + 2] = (float)p.z;
         double t = count == 1 ? 0.5 : (double)i / (count - 1);
         radius[i] = (float)(0.006 + 0.012 * Math.sin(Math.PI * t));
         alpha[i] = 0.85F;
      }

      FluidMesh.tube(pose, buffer, xyz, radius, alpha, count, light);
      Vector3f down = new Vector3f(0.0F, -1.0F, 0.0F);
      FluidMesh.drop(pose, buffer, new Vector3f(xyz[0], xyz[1], xyz[2]), down, 0.016F, 0.013F, 0.92F, light);
      int e = (count - 1) * 3;
      FluidMesh.drop(pose, buffer, new Vector3f(xyz[e], xyz[e + 1], xyz[e + 2]), down, 0.019F, 0.015F, 0.92F, light);
   }

   /// The light where the fluid is (her block): one lookup per trail and frame.
   private int light(Minecraft minecraft) {
      if (minecraft.level == null) {
         return LightCoordsUtil.FULL_BRIGHT;
      }

      return LightCoordsUtil.getLightCoords(minecraft.level, BlockPos.containing(this.ownerEntity.getX(), this.ownerEntity.getY() + 0.5, this.ownerEntity.getZ()));
   }

   /// A leak ([#leak]): the string hanging from her hole ([Strand]); its drops, the puddles and stains are the shared
   /// fluids ([com.goonercraft.client.fluid.Fluids]).
   private void renderDrops(Minecraft minecraft, PoseStack poseStack, SubmitNodeCollector collector, float partialTicks) {
      Strand strand = this.strand;
      if (strand == null) {
         return;
      }

      Vec3 camera = minecraft.gameRenderer.mainCamera().position();
      int light = this.light(minecraft);
      collector.submitCustomGeometry(poseStack, PortRenderTypes.fluid(texture()), (pose, buffer) -> {
         try {
            strand.render(pose, buffer, camera, partialTicks, light);
         } catch (RuntimeException e) {
            com.goonercraft.Main.LOGGER.warn("[fluid] leak strand: {}", e.toString());
         }
      });
   }

   /// Client tick of a leak: the string hanging from her hole, fed while drops still come; its snapped ends fall as
   /// drops.
   private void tickLeak() {
      boolean feeding = this.emitted < this.maxSegmentsCount && (this.ticksLeft < 0 || this.ticksLeft > 120);
      if (feeding) {
         if (this.strand == null) {
            this.strand = new Strand(8.0E-6 * this.dropScale);
         }

         Vec3 top = this.targetPositionProvider.getTargetPosition(this.ownerEntity);
         this.strand.tick(top, STRAND_FEED * this.dropScale);
         if (this.strand.snapped != null) {
            double[] s = this.strand.snapped;
            this.strand.snapped = null;
            com.goonercraft.client.fluid.FluidDrops.emit(new Vec3(s[0], s[1], s[2]), new Vec3(s[3], s[4], s[5]),
               Math.max(s[6], com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 0.6 * this.dropScale), this.ownerEntity, 2);
         }
      } else {
         this.strand = null;
      }
   }

   public void updateTrails() {
      if (this.spawnPerTick > 0) {
         // a gush first, then it slows to a drip
         this.leakAge++;
         int count = this.leakAge < 16 ? this.spawnPerTick
            : Reference.RANDOM.nextFloat() < Math.max(0.1F, 1.2F - this.leakAge / 70.0F) ? 1 : 0;
         this.emitDrops(count);
      }

      for (TrailSegment segment : this.trailSegments) {
         segment.onUpdate();
      }

      if (this.spawnPerTick > 0) {
         this.tickLeak();
      }

      if (this.ticksLeft > 0) {
         this.ticksLeft--;
      }
   }

   void renderTrailSegments() {
      if (!this.trailSegments.isEmpty() && this.trailSegments.size() > 1) {
         for (int i = 1; i < this.trailSegments.size(); i++) {
            TrailSegment segment = this.trailSegments.get(i);
            Vec3 velocity = segment.velocity;

            int j;
            for (j = i - 1; j >= 0 && velocity.distanceTo(this.trailSegments.get(j).velocity) < velocity.distanceTo(this.trailSegments.get(j + 1).velocity); j--) {
               this.trailSegments.set(j + 1, this.trailSegments.get(j));
            }

            this.trailSegments.set(j + 1, segment);
         }
      }
   }

}
