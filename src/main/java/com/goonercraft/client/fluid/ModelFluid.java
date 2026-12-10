package com.goonercraft.client.fluid;

import com.goonercraft.client.renderer.DynamicTrailRenderer;
import com.goonercraft.client.renderer.PortRenderTypes;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.mixin.PortModelPartAccessor;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/// CLIENT: cum on every other living thing (players, zombies, cows, villagers: anything a vanilla style
/// `LivingEntityRenderer` draws; the girls have [BodyFluid]). The same idea as on the girls: drops cling to the cube
/// faces of its model parts and follow its animation (a swinging arm or leg), run down a little, drop off, and leave a
/// stain that dries from fresh white and glossy to a faint crust ([PortRenderTypes#stain], the block stains' shader).
///
/// Capture: a flying drop near a living thing asks for its faces ([#catchDrop]); [#tag] then marks its render state
/// (a NeoForge render state modifier), and while it is drawn (`mixin.PortLivingFluidMixin`, at the end of `LivingEntityRenderer.submit`, its model posed)
/// [#capture] walks its model parts like `ModelPart.render` (visible parts only) and keeps the model matrix of every
/// cube. A clinging drop is (cube, face, s, t, volume); a stain is a 32 x 32 canvas per stained face in one atlas,
/// drawn as a quad just above the face with the part's pose. The sliding follows [BodyFluid] (gravity and its motion's
/// inertia along the face, adhesion, onto the next face over an edge).
///
/// Cost: nothing for a living thing without fluid on it and no drop near (one map lookup when its state is made);
/// [#MAX_ENTITIES] at once, [#MAX_CLINGS] drops and [#MAX_FACES] stained faces each, [#SLOTS] stained faces in all.
/// Gone when it dies or unloads, or after [#LIFETIME_TICKS].
public final class ModelFluid {
   static final int MAX_ENTITIES = 24;
   static final int MAX_CLINGS = 24;
   static final int MAX_FACES = 32;
   static final int CANVAS = 32;
   static final int ATLAS = 512;
   static final int ROW = ATLAS / CANVAS;
   static final int SLOTS = ROW * ROW;
   static final int UPLOAD_TICKS = 3;
   static final int DRY_TICKS = 20;
   /// About 4 minutes, then a stain is gone.
   static final int LIFETIME_TICKS = 20 * 60 * 4;
   static final double DRAW_DISTANCE = 48.0;

   /// The living thing a render state belongs to (set only while it has fluid on it or a drop near).
   public static final ContextKey<LivingEntity> ENTITY = new ContextKey<>(Identifier.fromNamespaceAndPath("goonercraft", "fluid_entity"));

   private static final Map<LivingEntity, Capture> CAPTURES = new WeakHashMap<>();
   private static final Random RANDOM = new Random();
   private static final ArrayDeque<Integer> FREE = new ArrayDeque<>();
   private static NativeImage image;
   private static DynamicTexture texture;
   private static Identifier atlasId;
   private static boolean dirty;
   private static int ticks;

   private ModelFluid() {
   }

   /// One drawn frame of its cubes (model space of the pose it was drawn with).
   static final class Frame {
      int count;
      ModelPart.Cube[] cubes = new ModelPart.Cube[64];
      float[] mats = new float[64 * 16];
      final IdentityHashMap<ModelPart.Cube, Integer> index = new IdentityHashMap<>();
      final Matrix4f pose = new Matrix4f();
      double camX;
      double camY;
      double camZ;
      float scale = 1.0F;
      double time;
      /// World data per cube and face (once per tick): corner 0, edge 1, edge 3, unit normal (12 floats), NaN for no
      /// face; a bounding sphere per cube (x y z r) and a box around all.
      float[] world;
      float[] spheres;
      int worldTick = Integer.MIN_VALUE;
      double minX;
      double minY;
      double minZ;
      double maxX;
      double maxY;
      double maxZ;

      void reset() {
         this.count = 0;
         this.index.clear();
         this.worldTick = Integer.MIN_VALUE;
      }

      void add(ModelPart.Cube cube, Matrix4f model) {
         if (this.count == this.cubes.length) {
            this.cubes = java.util.Arrays.copyOf(this.cubes, this.count * 2);
            this.mats = java.util.Arrays.copyOf(this.mats, this.count * 2 * 16);
         }

         model.get(this.mats, this.count * 16);
         this.cubes[this.count] = cube;
         this.index.put(cube, this.count);
         this.count++;
      }

      Matrix4f model(int rec) {
         return new Matrix4f().set(this.mats, rec * 16);
      }

      void ensureWorld() {
         if (this.worldTick == ticks) {
            return;
         }

         this.worldTick = ticks;
         if (this.world == null || this.world.length < this.count * 6 * 12) {
            this.world = new float[Math.max(this.count, 32) * 2 * 6 * 12];
            this.spheres = new float[Math.max(this.count, 32) * 2 * 4];
         }

         this.minX = this.minY = this.minZ = Double.MAX_VALUE;
         this.maxX = this.maxY = this.maxZ = -Double.MAX_VALUE;
         Matrix4f m = new Matrix4f();
         Vector3f a = new Vector3f();
         Vector3f b = new Vector3f();
         Vector3f d = new Vector3f();
         for (int rec = 0; rec < this.count; rec++) {
            m.set(this.pose).mul(this.model(rec));
            ModelPart.Polygon[] polygons = this.cubes[rec].polygons;
            float cx = 0.0F, cy = 0.0F, cz = 0.0F;
            int faces = 0;
            for (int q = 0; q < 6; q++) {
               int o = (rec * 6 + q) * 12;
               ModelPart.Polygon polygon = q < polygons.length ? polygons[q] : null;
               if (polygon == null || polygon.vertices().length != 4) {
                  this.world[o] = Float.NaN;
                  continue;
               }

               ModelPart.Vertex[] v = polygon.vertices();
               m.transformPosition(v[0].worldX(), v[0].worldY(), v[0].worldZ(), a);
               m.transformPosition(v[1].worldX(), v[1].worldY(), v[1].worldZ(), b);
               m.transformPosition(v[3].worldX(), v[3].worldY(), v[3].worldZ(), d);
               a.add((float)this.camX, (float)this.camY, (float)this.camZ);
               b.add((float)this.camX, (float)this.camY, (float)this.camZ);
               d.add((float)this.camX, (float)this.camY, (float)this.camZ);
               Vector3f e1 = new Vector3f(b).sub(a);
               Vector3f e3 = new Vector3f(d).sub(a);
               Vector3f n = new Vector3f(e1).cross(e3);
               Vector3f expected = m.transformDirection(new Vector3f(polygon.normal()));
               if (n.lengthSquared() < 1.0E-14F || !n.isFinite()) {
                  this.world[o] = Float.NaN;
                  continue;
               }

               n.normalize();
               if (n.dot(expected) < 0.0F) {
                  n.negate();
               }

               this.world[o] = a.x;
               this.world[o + 1] = a.y;
               this.world[o + 2] = a.z;
               this.world[o + 3] = e1.x;
               this.world[o + 4] = e1.y;
               this.world[o + 5] = e1.z;
               this.world[o + 6] = e3.x;
               this.world[o + 7] = e3.y;
               this.world[o + 8] = e3.z;
               this.world[o + 9] = n.x;
               this.world[o + 10] = n.y;
               this.world[o + 11] = n.z;
               cx += a.x + (e1.x + e3.x) * 0.5F;
               cy += a.y + (e1.y + e3.y) * 0.5F;
               cz += a.z + (e1.z + e3.z) * 0.5F;
               faces++;
               for (int k = 0; k < 4; k++) {
                  float px = a.x + ((k & 1) != 0 ? e1.x : 0.0F) + ((k & 2) != 0 ? e3.x : 0.0F);
                  float py = a.y + ((k & 1) != 0 ? e1.y : 0.0F) + ((k & 2) != 0 ? e3.y : 0.0F);
                  float pz = a.z + ((k & 1) != 0 ? e1.z : 0.0F) + ((k & 2) != 0 ? e3.z : 0.0F);
                  this.minX = Math.min(this.minX, px);
                  this.minY = Math.min(this.minY, py);
                  this.minZ = Math.min(this.minZ, pz);
                  this.maxX = Math.max(this.maxX, px);
                  this.maxY = Math.max(this.maxY, py);
                  this.maxZ = Math.max(this.maxZ, pz);
               }
            }

            int s = rec * 4;
            if (faces == 0) {
               this.spheres[s + 3] = -1.0F;
               continue;
            }

            cx /= faces;
            cy /= faces;
            cz /= faces;
            float r = 0.0F;
            for (int q = 0; q < 6; q++) {
               int o = (rec * 6 + q) * 12;
               if (Float.isNaN(this.world[o])) {
                  continue;
               }

               for (int k = 0; k < 4; k++) {
                  float px = this.world[o] + ((k & 1) != 0 ? this.world[o + 3] : 0.0F) + ((k & 2) != 0 ? this.world[o + 6] : 0.0F);
                  float py = this.world[o + 1] + ((k & 1) != 0 ? this.world[o + 4] : 0.0F) + ((k & 2) != 0 ? this.world[o + 7] : 0.0F);
                  float pz = this.world[o + 2] + ((k & 1) != 0 ? this.world[o + 5] : 0.0F) + ((k & 2) != 0 ? this.world[o + 8] : 0.0F);
                  r = Math.max(r, (px - cx) * (px - cx) + (py - cy) * (py - cy) + (pz - cz) * (pz - cz));
               }
            }

            this.spheres[s] = cx;
            this.spheres[s + 1] = cy;
            this.spheres[s + 2] = cz;
            this.spheres[s + 3] = (float)Math.sqrt(r);
         }

         this.minX -= 0.3;
         this.minY -= 0.3;
         this.minZ -= 0.3;
         this.maxX += 0.3;
         this.maxY += 0.3;
         this.maxZ += 0.3;
      }

      boolean hasFace(int rec, int quad) {
         return rec >= 0 && rec < this.count && quad >= 0 && quad < 6 && this.world != null && !Float.isNaN(this.world[(rec * 6 + quad) * 12]);
      }
   }

   /// One living thing's capture, its clinging drops and stains.
   static final class Capture {
      Frame building = new Frame();
      Frame last = new Frame();
      boolean lastValid;
      int wantFacesUntil;
      final List<Cling> clings = new ArrayList<>();
      final List<Stain> stains = new ArrayList<>();

      boolean wantsFaces() {
         return !this.clings.isEmpty() || !this.stains.isEmpty() || this.wantFacesUntil > ticks;
      }

      boolean recent() {
         return this.lastValid && ticks - this.last.time <= 4.0;
      }

      Stain stain(ModelPart.Cube cube, int quad) {
         for (Stain stain : this.stains) {
            if (stain.cube == cube && stain.quad == quad) {
               return stain;
            }
         }

         return null;
      }
   }

   /// A drop clinging to a face (as on the girls).
   static final class Cling {
      ModelPart.Cube cube;
      int quad;
      float s;
      float t;
      float ps;
      float pt;
      double vx;
      double vy;
      double vz;
      double volume;
      int age;
      int hangTicks;
      double wx;
      double wy;
      double wz;
      double fvx;
      double fvy;
      double fvz;
      double wtime = -1.0;
      boolean hasVelocity;

      double radius() {
         return Math.cbrt(this.volume * 0.75 / Math.PI);
      }
   }

   /// A stained face: its canvas (R amount, G fresh) in the atlas.
   static final class Stain {
      final ModelPart.Cube cube;
      final int quad;
      final int slot;
      final float[] amount = new float[CANVAS * CANVAS];
      final float[] fresh = new float[CANVAS * CANVAS];
      int age;
      boolean changed = true;

      Stain(ModelPart.Cube cube, int quad, int slot) {
         this.cube = cube;
         this.quad = quad;
         this.slot = slot;
      }
   }

   // =====================================================================================================
   // Render thread: the state's mark, the capture while it is drawn, its drops and stains
   // =====================================================================================================

   /// A render state modifier for every `LivingEntityRenderer` ([#registerStateModifier], run after its state is
   /// made and its render data cleared): marks it while it has fluid on it or a drop near. Never throws.
   public static void tag(LivingEntity entity, EntityRenderState state) {
      try {
         Capture capture = CAPTURES.isEmpty() || entity instanceof BaseGirlEntity ? null : CAPTURES.get(entity);
         LivingEntity mark = capture != null && capture.wantsFaces() ? entity : null;
         if (mark != null) {
            state.setRenderData(ENTITY, mark);
         }
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] model tag: {}", e.toString());
      }
   }

   /// Mod bus, client: [#tag] for the states of every `LivingEntityRenderer`.
   @SuppressWarnings({"unchecked", "rawtypes"})
   public static void registerStateModifier(RegisterRenderStateModifiersEvent event) {
      event.<LivingEntity, LivingEntityRenderState>registerEntityModifier((Class)LivingEntityRenderer.class, ModelFluid::tag);
   }

   /// At the end of `LivingEntityRenderer.submit`, `poseStack` still at its model's root: captures the cubes of its
   /// posed model and draws its drops and stains with them. Never throws.
   @SuppressWarnings({"unchecked", "rawtypes"})
   public static void capture(LivingEntityRenderState state, Model<?> model, PoseStack poseStack, SubmitNodeCollector collector) {
      LivingEntity entity = state.getRenderData(ENTITY);
      if (entity == null || model == null) {
         return;
      }

      try {
         Capture capture = CAPTURES.get(entity);
         if (capture == null) {
            return;
         }

         Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
         Matrix4f root = poseStack.last().pose();
         double ox = root.m30() - (state.x - camera.x);
         double oy = root.m31() - (state.y - camera.y);
         double oz = root.m32() - (state.z - camera.z);
         double reach = 3.0 + state.boundingBoxHeight * 1.5;
         if (!(ox * ox + oy * oy + oz * oz < reach * reach)) {
            return;   // not drawn in the world (a preview in a screen, like the inventory's: its pose is in pixels)
         }

         ((Model)model).setupAnim(state);   // as the model feature renderer will pose it (layers may have done it already)
         Frame frame = capture.building;
         frame.reset();
         frame.pose.set(poseStack.last().pose());
         frame.camX = camera.x;
         frame.camY = camera.y;
         frame.camZ = camera.z;
         frame.scale = (float)Math.cbrt(Math.abs(new Matrix3f(frame.pose).determinant()));
         if (!(frame.scale > 1.0E-4F) || !Float.isFinite(frame.scale)) {
            frame.scale = 1.0F;
         }

         frame.time = ticks + state.partialTick;
         walk(model.root(), new PoseStack(), frame);
         if (frame.count == 0) {
            return;
         }

         capture.building = capture.last;
         capture.last = frame;
         capture.lastValid = true;
         if (!state.isInvisible) {
            draw(capture, frame, poseStack, collector, state.lightCoords);
         }
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] model capture: {}", e.toString());
      }
   }

   /// Like `ModelPart.render`: visible parts, their cubes unless skipped.
   private static void walk(ModelPart part, PoseStack stack, Frame frame) {
      if (!part.visible) {
         return;
      }

      PortModelPartAccessor access = (PortModelPartAccessor)(Object)part;
      List<ModelPart.Cube> cubes = access.goonercraft$cubes();
      Map<String, ModelPart> children = access.goonercraft$children();
      if (cubes.isEmpty() && children.isEmpty()) {
         return;
      }

      stack.pushPose();
      part.translateAndRotate(stack);
      if (!part.skipDraw) {
         for (ModelPart.Cube cube : cubes) {
            frame.add(cube, stack.last().pose());
         }
      }

      for (ModelPart child : children.values()) {
         walk(child, stack, frame);
      }

      stack.popPose();
   }

   private static void draw(Capture capture, Frame frame, PoseStack poseStack, SubmitNodeCollector collector, int light) {
      double dx = frame.pose.m30();
      double dy = frame.pose.m31();
      double dz = frame.pose.m32();
      if (dx * dx + dy * dy + dz * dz > DRAW_DISTANCE * DRAW_DISTANCE) {
         return;
      }

      float partial = (float)(frame.time - Math.floor(frame.time));
      Matrix3f toModel = new Matrix3f(frame.pose).invert();
      Vector3f down = toModel.transform(new Vector3f(0.0F, -1.0F, 0.0F));
      if (!down.isFinite() || down.lengthSquared() < 1.0E-10F) {
         return;
      }

      down.normalize();
      float inv = 1.0F / frame.scale;
      List<float[]> beads = new ArrayList<>();
      for (Cling cling : capture.clings) {
         float[] f = face(frame, cling.cube, cling.quad);
         if (f == null) {
            continue;
         }

         float s = cling.ps + (cling.s - cling.ps) * partial;
         float t = cling.pt + (cling.t - cling.pt) * partial;
         Vector3f p = new Vector3f(f[0] + f[3] * s + f[6] * t, f[1] + f[4] * s + f[7] * t, f[2] + f[5] * s + f[8] * t);
         Vector3f n = new Vector3f(f[9], f[10], f[11]);
         float r = (float)cling.radius() * inv;
         float speed = (float)Math.sqrt(cling.vx * cling.vx + cling.vy * cling.vy + cling.vz * cling.vz);
         float stretch = Math.min(1.8F, 1.0F + speed * 120.0F);
         if (n.dot(down) > 0.55F) {
            float hang = Math.min(1.9F, 1.2F + cling.hangTicks * 0.01F);
            Vector3f c = new Vector3f(p).add(new Vector3f(down).mul(r * hang * 0.75F));
            beads.add(new float[]{0, c.x, c.y, c.z, down.x, down.y, down.z, r * hang, r * 0.85F, 0, 0, 0, 0});
         } else {
            float height = r * 0.62F;
            Vector3f c = new Vector3f(p).add(new Vector3f(n).mul(height * 0.42F));
            beads.add(new float[]{1, c.x, c.y, c.z, down.x, down.y, down.z, r * 1.2F * stretch, r * 0.95F / (float)Math.sqrt(stretch), n.x, n.y, n.z,
               height});
         }
      }

      List<float[]> quads = new ArrayList<>();
      if (atlasId != null && PortRenderTypes.fluidShaders()) {
         float lift = 0.003F * inv;
         for (Stain stain : capture.stains) {
            float[] f = face(frame, stain.cube, stain.quad);
            if (f == null) {
               continue;
            }

            float fade = stain.age > LIFETIME_TICKS - 400 ? Math.max(0.0F, (LIFETIME_TICKS - stain.age) / 400.0F) : 1.0F;
            float[] q = new float[4 * 5 + 5];
            int sx = stain.slot % ROW * CANVAS;
            int sy = stain.slot / ROW * CANVAS;
            for (int c = 0; c < 4; c++) {
               float u = c == 1 || c == 2 ? 1.0F : 0.0F;
               float v = c >= 2 ? 1.0F : 0.0F;
               q[c * 5] = f[0] + f[3] * u + f[6] * v + f[9] * lift;
               q[c * 5 + 1] = f[1] + f[4] * u + f[7] * v + f[10] * lift;
               q[c * 5 + 2] = f[2] + f[5] * u + f[8] * v + f[11] * lift;
               q[c * 5 + 3] = (sx + 0.5F + u * (CANVAS - 1.0F)) / ATLAS;
               q[c * 5 + 4] = (sy + 0.5F + v * (CANVAS - 1.0F)) / ATLAS;
            }

            q[20] = f[9];
            q[21] = f[10];
            q[22] = f[11];
            q[23] = fade;
            quads.add(q);
         }
      }

      if (!quads.isEmpty()) {
         Identifier id = atlasId;
         collector.submitCustomGeometry(poseStack, PortRenderTypes.stain(id), (pose, buffer) -> {
            try {
               for (float[] q : quads) {
                  emitQuad(pose, buffer, q, light);
               }
            } catch (RuntimeException e) {
               com.goonercraft.Main.LOGGER.warn("[fluid] model stains draw: {}", e.toString());
            }
         });
      }

      if (!beads.isEmpty()) {
         collector.submitCustomGeometry(poseStack, PortRenderTypes.fluid(DynamicTrailRenderer.texture()), (pose, buffer) -> {
            try {
               for (float[] bead : beads) {
                  Vector3f c = new Vector3f(bead[1], bead[2], bead[3]);
                  if (bead[0] == 0) {
                     FluidMesh.drop(pose, buffer, c, new Vector3f(bead[4], bead[5], bead[6]), bead[7], bead[8], 0.94F, light, false);
                  } else {
                     FluidMesh.bead(pose, buffer, c, new Vector3f(bead[9], bead[10], bead[11]), new Vector3f(bead[4], bead[5], bead[6]), bead[7], bead[8],
                        bead[12], 0.94F, light, false);
                  }
               }
            } catch (RuntimeException e) {
               com.goonercraft.Main.LOGGER.warn("[fluid] model clings draw: {}", e.toString());
            }
         });
      }
   }

   /// A face in the model space of its frame: corner 0, edge 1, edge 3, unit normal (12 floats); null when not drawn.
   private static float[] face(Frame frame, ModelPart.Cube cube, int quad) {
      Integer rec = frame.index.get(cube);
      ModelPart.Polygon[] polygons = cube.polygons;
      if (rec == null || quad >= polygons.length || polygons[quad] == null) {
         return null;
      }

      ModelPart.Polygon polygon = polygons[quad];
      ModelPart.Vertex[] v = polygon.vertices();
      Matrix4f m = frame.model(rec);
      Vector3f a = m.transformPosition(v[0].worldX(), v[0].worldY(), v[0].worldZ(), new Vector3f());
      Vector3f b = m.transformPosition(v[1].worldX(), v[1].worldY(), v[1].worldZ(), new Vector3f());
      Vector3f d = m.transformPosition(v[3].worldX(), v[3].worldY(), v[3].worldZ(), new Vector3f());
      Vector3f e1 = b.sub(a);
      Vector3f e3 = d.sub(a);
      Vector3f n = new Vector3f(e1).cross(e3);
      if (n.lengthSquared() < 1.0E-14F || !n.isFinite()) {
         return null;
      }

      n.normalize();
      if (n.dot(m.transformDirection(new Vector3f(polygon.normal()))) < 0.0F) {
         n.negate();
      }

      return new float[]{a.x, a.y, a.z, e1.x, e1.y, e1.z, e3.x, e3.y, e3.z, n.x, n.y, n.z};
   }

   private static void emitQuad(PoseStack.Pose pose, VertexConsumer buffer, float[] q, int light) {
      for (int c = 0; c < 4; c++) {
         buffer.addVertex(pose, q[c * 5], q[c * 5 + 1], q[c * 5 + 2])
            .setColor(1.0F, 1.0F, 1.0F, q[23])
            .setUv(q[c * 5 + 3], q[c * 5 + 4])
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, q[20], q[21], q[22]);
      }
   }

   // =====================================================================================================
   // Drops arriving
   // =====================================================================================================

   /// A flying drop moving to (`tx`, `ty`, `tz`) this tick: living things near it capture their faces from now on,
   /// and it sticks to the first face in its way. True: it clings now.
   static boolean catchDrop(Level level, FluidDrops.Drop drop, double tx, double ty, double tz) {
      AABB near = new AABB(drop.x, drop.y, drop.z, tx, ty, tz).inflate(1.2);
      List<LivingEntity> found = level.getEntitiesOfClass(LivingEntity.class, near, e -> !(e instanceof BaseGirlEntity) && e.isAlive() && !e.isSpectator());
      if (found.isEmpty()) {
         return false;
      }

      double r = drop.radius();
      double sx = tx - drop.x;
      double sy = ty - drop.y;
      double sz = tz - drop.z;
      double segment = sx * sx + sy * sy + sz * sz;
      LivingEntity bestEntity = null;
      Capture bestCapture = null;
      int bestRec = -1;
      int bestQuad = -1;
      double bestT = 2.0;
      float bestS = 0.0F;
      float bestU = 0.0F;
      for (LivingEntity entity : found) {
         if (drop.grace > 0 && entity == drop.source) {
            continue;
         }

         Capture capture = CAPTURES.get(entity);
         if (capture == null) {
            if (CAPTURES.size() >= MAX_ENTITIES) {
               continue;
            }

            capture = new Capture();
            CAPTURES.put(entity, capture);
         }

         capture.wantFacesUntil = ticks + 40;
         if (!capture.recent()) {
            continue;
         }

         Frame frame = capture.last;
         frame.ensureWorld();
         if (Math.max(drop.x, tx) < frame.minX || Math.min(drop.x, tx) > frame.maxX || Math.max(drop.y, ty) < frame.minY || Math.min(drop.y, ty) > frame.maxY
            || Math.max(drop.z, tz) < frame.minZ || Math.min(drop.z, tz) > frame.maxZ) {
            continue;
         }

         for (int rec = 0; rec < frame.count; rec++) {
            int sp = rec * 4;
            float sr = frame.spheres[sp + 3];
            if (sr < 0.0F) {
               continue;
            }

            double cx = frame.spheres[sp] - drop.x;
            double cy = frame.spheres[sp + 1] - drop.y;
            double cz = frame.spheres[sp + 2] - drop.z;
            double along = segment > 1.0E-12 ? Math.max(0.0, Math.min(1.0, (cx * sx + cy * sy + cz * sz) / segment)) : 0.0;
            double ex = cx - sx * along;
            double ey = cy - sy * along;
            double ez = cz - sz * along;
            if (ex * ex + ey * ey + ez * ez > (sr + r) * (sr + r)) {
               continue;
            }

            for (int q = 0; q < 6; q++) {
               if (!frame.hasFace(rec, q)) {
                  continue;
               }

               int o = (rec * 6 + q) * 12;
               float[] w = frame.world;
               double d0 = (drop.x - w[o]) * w[o + 9] + (drop.y - w[o + 1]) * w[o + 10] + (drop.z - w[o + 2]) * w[o + 11];
               double d1 = (tx - w[o]) * w[o + 9] + (ty - w[o + 1]) * w[o + 10] + (tz - w[o + 2]) * w[o + 11];
               if (d0 < -r * 0.5 || d1 > r || d0 <= d1) {
                  continue;   // behind it, not reaching it, or moving away
               }

               double t = Math.max(0.0, Math.min(1.0, (d0 - r) / (d0 - d1)));
               if (t >= bestT) {
                  continue;
               }

               double hx = drop.x + sx * t - w[o];
               double hy = drop.y + sy * t - w[o + 1];
               double hz = drop.z + sz * t - w[o + 2];
               double l1 = w[o + 3] * w[o + 3] + w[o + 4] * w[o + 4] + w[o + 5] * w[o + 5];
               double l3 = w[o + 6] * w[o + 6] + w[o + 7] * w[o + 7] + w[o + 8] * w[o + 8];
               double s = (hx * w[o + 3] + hy * w[o + 4] + hz * w[o + 5]) / l1;
               double u = (hx * w[o + 6] + hy * w[o + 7] + hz * w[o + 8]) / l3;
               if (s < 0.0 || s > 1.0 || u < 0.0 || u > 1.0) {
                  continue;
               }

               bestT = t;
               bestEntity = entity;
               bestCapture = capture;
               bestRec = rec;
               bestQuad = q;
               bestS = (float)s;
               bestU = (float)u;
            }
         }
      }

      if (bestEntity == null) {
         return false;
      }

      stick(bestCapture, bestCapture.last, bestCapture.last.cubes[bestRec], bestQuad, bestS, bestU, drop.volume);
      return true;
   }

   /// A drop stuck to its bounding box while it wasn't drawn ([FluidDrops]): onto the nearest outer face of its model
   /// within reach, once its model is drawn. True: it clings there now.
   static boolean adopt(LivingEntity entity, FluidDrops.Drop drop) {
      Capture capture = CAPTURES.isEmpty() ? null : CAPTURES.get(entity);
      if (capture == null) {
         if (CAPTURES.size() >= MAX_ENTITIES) {
            return false;
         }

         capture = new Capture();
         CAPTURES.put(entity, capture);
      }

      capture.wantFacesUntil = ticks + 40;
      if (!capture.recent()) {
         return false;
      }

      Frame frame = capture.last;
      frame.ensureWorld();
      double reach = 0.35;
      double best = reach * reach;
      int bestRec = -1;
      int bestQuad = -1;
      float bestS = 0.0F;
      float bestT = 0.0F;
      for (int rec = 0; rec < frame.count; rec++) {
         int sp = rec * 4;
         float sr = frame.spheres[sp + 3];
         double cx = drop.x - frame.spheres[sp];
         double cy = drop.y - frame.spheres[sp + 1];
         double cz = drop.z - frame.spheres[sp + 2];
         if (sr < 0.0F || cx * cx + cy * cy + cz * cz > (sr + reach) * (sr + reach)) {
            continue;
         }

         for (int q = 0; q < 6; q++) {
            if (!frame.hasFace(rec, q)) {
               continue;
            }

            int o = (rec * 6 + q) * 12;
            float[] w = frame.world;
            double dx = drop.x - w[o];
            double dy = drop.y - w[o + 1];
            double dz = drop.z - w[o + 2];
            if (dx * w[o + 9] + dy * w[o + 10] + dz * w[o + 11] < -0.01) {
               continue;   // only the outer side of a face
            }

            double l1 = w[o + 3] * w[o + 3] + w[o + 4] * w[o + 4] + w[o + 5] * w[o + 5];
            double l3 = w[o + 6] * w[o + 6] + w[o + 7] * w[o + 7] + w[o + 8] * w[o + 8];
            float fs = (float)Math.max(0.05, Math.min(0.95, (dx * w[o + 3] + dy * w[o + 4] + dz * w[o + 5]) / l1));
            float ft = (float)Math.max(0.05, Math.min(0.95, (dx * w[o + 6] + dy * w[o + 7] + dz * w[o + 8]) / l3));
            double qx = w[o] + w[o + 3] * fs + w[o + 6] * ft - drop.x;
            double qy = w[o + 1] + w[o + 4] * fs + w[o + 7] * ft - drop.y;
            double qz = w[o + 2] + w[o + 5] * fs + w[o + 8] * ft - drop.z;
            double d = qx * qx + qy * qy + qz * qz;
            if (d < best) {
               best = d;
               bestRec = rec;
               bestQuad = q;
               bestS = fs;
               bestT = ft;
            }
         }
      }

      if (bestRec < 0) {
         return false;
      }

      stick(capture, frame, frame.cubes[bestRec], bestQuad, bestS, bestT, drop.volume);
      return true;
   }

   /// Whether drops meet its model now (then they don't stick to its bounding box, see [FluidDrops]).
   static boolean modelled(LivingEntity entity) {
      Capture capture = CAPTURES.isEmpty() ? null : CAPTURES.get(entity);
      return capture != null && capture.recent();
   }

   private static void stick(Capture capture, Frame frame, ModelPart.Cube cube, int quad, float s, float t, double volume) {
      Cling cling = new Cling();
      cling.cube = cube;
      cling.quad = quad;
      cling.s = cling.ps = s;
      cling.t = cling.pt = t;
      cling.volume = volume;
      if (capture.clings.size() >= MAX_CLINGS) {
         for (Cling other : capture.clings) {
            if (other.cube == cube && other.quad == quad) {
               other.volume += volume;
               return;
            }
         }

         paint(capture, cling, frame, 0.6, 1.8F);
         return;
      }

      paint(capture, cling, frame, 0.55, 1.8F);
      capture.clings.add(cling);
   }

   // =====================================================================================================
   // Ticking
   // =====================================================================================================

   static void tick() {
      ticks++;
      if (CAPTURES.isEmpty()) {
         return;
      }

      boolean dry = ticks % DRY_TICKS == 0;
      for (Iterator<Map.Entry<LivingEntity, Capture>> it = CAPTURES.entrySet().iterator(); it.hasNext(); ) {
         Map.Entry<LivingEntity, Capture> entry = it.next();
         LivingEntity entity = entry.getKey();
         Capture capture = entry.getValue();
         if (entity.isRemoved() || !entity.isAlive()) {
            release(capture);   // dead or unloaded: all of it goes
            it.remove();
            continue;
         }

         if (dry) {
            dry(capture);
         }

         if (!capture.wantsFaces()) {
            it.remove();
            continue;
         }

         if (!capture.lastValid) {
            continue;
         }

         Frame frame = capture.last;
         if (ticks - frame.time > 200.0) {
            capture.clings.clear();   // not drawn for a long time
            continue;
         }

         if (ticks - frame.time > 8.0 || capture.clings.isEmpty()) {
            continue;
         }

         try {
            frame.ensureWorld();
            slide(entity, capture, frame);
         } catch (RuntimeException e) {
            capture.clings.clear();
            com.goonercraft.Main.LOGGER.warn("[fluid] model cling tick: {}", e.toString());
         }
      }

      if (dirty && ticks % UPLOAD_TICKS == 0 && texture != null) {
         for (Capture capture : CAPTURES.values()) {
            for (Stain stain : capture.stains) {
               if (stain.changed) {
                  write(stain);
                  stain.changed = false;
               }
            }
         }

         texture.upload();
         dirty = false;
      }
   }

   private static void slide(LivingEntity entity, Capture capture, Frame frame) {
      for (Iterator<Cling> it = capture.clings.iterator(); it.hasNext(); ) {
         Cling cling = it.next();
         cling.ps = cling.s;
         cling.pt = cling.t;
         cling.age++;
         Integer rec = frame.index.get(cling.cube);
         if (rec == null || !frame.hasFace(rec, cling.quad) || cling.volume < FluidDrops.REF_VOLUME * 0.04 || cling.age > 1600) {
            it.remove();   // a part is hidden, or it ran out (its stain stays)
            continue;
         }

         int o = (rec * 6 + cling.quad) * 12;
         float[] w = frame.world;
         double c0x = w[o], c0y = w[o + 1], c0z = w[o + 2];
         double e1x = w[o + 3], e1y = w[o + 4], e1z = w[o + 5];
         double e3x = w[o + 6], e3y = w[o + 7], e3z = w[o + 8];
         double nx = w[o + 9], ny = w[o + 10], nz = w[o + 11];
         double l1 = e1x * e1x + e1y * e1y + e1z * e1z;
         double l3 = e3x * e3x + e3y * e3y + e3z * e3z;
         if (l1 < 1.0E-10 || l3 < 1.0E-10) {
            it.remove();
            continue;
         }

         double px = c0x + e1x * cling.s + e3x * cling.t;
         double py = c0y + e1y * cling.s + e3y * cling.t;
         double pz = c0z + e1z * cling.s + e3z * cling.t;
         double ax = 0.0, ay = 0.0, az = 0.0;
         double fvx = 0.0, fvy = 0.0, fvz = 0.0;
         double dt = frame.time - cling.wtime;
         if (cling.wtime >= 0.0 && dt > 0.25 && dt < 6.0) {
            fvx = (px - cling.wx) / dt;
            fvy = (py - cling.wy) / dt;
            fvz = (pz - cling.wz) / dt;
            if (cling.hasVelocity && Math.abs(fvx) + Math.abs(fvy) + Math.abs(fvz) < 2.0) {
               ax = (fvx - cling.fvx) / dt;
               ay = (fvy - cling.fvy) / dt;
               az = (fvz - cling.fvz) / dt;
            }

            cling.fvx = fvx;
            cling.fvy = fvy;
            cling.fvz = fvz;
            cling.hasVelocity = true;
         }

         if (dt > 0.25 || cling.wtime < 0.0) {
            cling.wx = px;
            cling.wy = py;
            cling.wz = pz;
            cling.wtime = frame.time;
         }

         double heavy = Math.max(0.4, Math.min(2.2, Math.cbrt(cling.volume / FluidDrops.REF_VOLUME)));
         double gx = -ax * BodyFluid.INERTIA;
         double gy = -BodyFluid.GRAVITY * heavy - ay * BodyFluid.INERTIA;
         double gz = -az * BodyFluid.INERTIA;
         double pull = gx * nx + gy * ny + gz * nz;
         double adhesion = BodyFluid.ADHESION / heavy;
         boolean under = ny < -0.55;
         if (under) {
            cling.hangTicks++;
         } else {
            cling.hangTicks = 0;
         }

         if (Double.isFinite(pull) && (pull > adhesion || under && cling.hangTicks > 160 + RANDOM.nextInt(120))) {
            detach(entity, cling, px, py, pz, nx, ny, nz, fvx, fvy, fvz);
            it.remove();
            continue;
         }

         double tx = gx - nx * pull;
         double ty = gy - ny * pull;
         double tz = gz - nz * pull;
         double force = Math.sqrt(tx * tx + ty * ty + tz * tz);
         double drag = freshStreak(capture, cling) ? BodyFluid.STREAK_DRAG : BodyFluid.DRAG;
         cling.vx = (cling.vx + tx) * drag;
         cling.vy = (cling.vy + ty) * drag;
         cling.vz = (cling.vz + tz) * drag;
         double vn = cling.vx * nx + cling.vy * ny + cling.vz * nz;
         cling.vx -= nx * vn;
         cling.vy -= ny * vn;
         cling.vz -= nz * vn;
         double speed = Math.sqrt(cling.vx * cling.vx + cling.vy * cling.vy + cling.vz * cling.vz);
         if (force < 0.0008 / heavy && speed < 2.0E-4) {
            cling.vx = cling.vy = cling.vz = 0.0;
            speed = 0.0;
         }

         if (speed > 0.05) {
            double k = 0.05 / speed;
            cling.vx *= k;
            cling.vy *= k;
            cling.vz *= k;
            speed = 0.05;
         }

         cling.s += (float)((cling.vx * e1x + cling.vy * e1y + cling.vz * e1z) / l1);
         cling.t += (float)((cling.vx * e3x + cling.vy * e3y + cling.vz * e3z) / l3);
         cling.volume -= cling.volume * Math.min(0.5, speed * 1.4);
         if (speed > 0.0 || cling.age % 20 == 0) {
            paint(capture, cling, frame, speed > 0.0 ? 0.22 : 0.3, 1.15F);
         }

         if (cling.s < 0.0F || cling.s > 1.0F || cling.t < 0.0F || cling.t > 1.0F) {
            double qx = c0x + e1x * cling.s + e3x * cling.t;
            double qy = c0y + e1y * cling.s + e3y * cling.t;
            double qz = c0z + e1z * cling.s + e3z * cling.t;
            if (!handOff(frame, cling, rec, qx, qy, qz, nx, ny, nz, speed)) {
               detach(entity, cling, px, py, pz, nx, ny, nz, fvx, fvy, fvz);
               it.remove();
            }
         }
      }

      merge(capture, frame);
   }

   private static boolean freshStreak(Capture capture, Cling cling) {
      Stain stain = capture.stain(cling.cube, cling.quad);
      if (stain == null) {
         return false;
      }

      int x = Math.max(0, Math.min(CANVAS - 1, (int)(cling.s * CANVAS)));
      int y = Math.max(0, Math.min(CANVAS - 1, (int)(cling.t * CANVAS)));
      int i = y * CANVAS + x;
      return stain.amount[i] > 0.25F && stain.fresh[i] > 0.5F;
   }

   /// Over an edge of its face: onto the face there (of this cube, or of a cube right below or beside it). False:
   /// nothing there (it falls).
   private static boolean handOff(Frame frame, Cling cling, int rec, double qx, double qy, double qz, double nx, double ny, double nz, double moved) {
      double tolerance = 0.012 + moved * 2.0;
      int bestRec = -1;
      int bestQuad = -1;
      double best = Double.MAX_VALUE;
      float bestS = 0.0F;
      float bestT = 0.0F;
      for (int pass = 0; pass < 2 && bestRec < 0; pass++) {
         for (int r = pass == 0 ? rec : 0; r < (pass == 0 ? rec + 1 : frame.count); r++) {
            if (pass == 1) {
               int sp = r * 4;
               float sr = frame.spheres[sp + 3];
               double dx = qx - frame.spheres[sp];
               double dy = qy - frame.spheres[sp + 1];
               double dz = qz - frame.spheres[sp + 2];
               if (sr < 0.0F || dx * dx + dy * dy + dz * dz > (sr + tolerance) * (sr + tolerance)) {
                  continue;
               }
            }

            for (int q = 0; q < 6; q++) {
               if (r == rec && q == cling.quad || !frame.hasFace(r, q)) {
                  continue;
               }

               int o = (r * 6 + q) * 12;
               float[] w = frame.world;
               double dx = qx - w[o];
               double dy = qy - w[o + 1];
               double dz = qz - w[o + 2];
               double d = dx * w[o + 9] + dy * w[o + 10] + dz * w[o + 11];
               if (Math.abs(d) > tolerance) {
                  continue;
               }

               double l1 = w[o + 3] * w[o + 3] + w[o + 4] * w[o + 4] + w[o + 5] * w[o + 5];
               double l3 = w[o + 6] * w[o + 6] + w[o + 7] * w[o + 7] + w[o + 8] * w[o + 8];
               double s = (dx * w[o + 3] + dy * w[o + 4] + dz * w[o + 5]) / l1;
               double t = (dx * w[o + 6] + dy * w[o + 7] + dz * w[o + 8]) / l3;
               double out = Math.max(0.0, Math.max(-s, s - 1.0)) * Math.sqrt(l1) + Math.max(0.0, Math.max(-t, t - 1.0)) * Math.sqrt(l3);
               if (out > tolerance) {
                  continue;
               }

               double turn = 1.0 - (w[o + 9] * nx + w[o + 10] * ny + w[o + 11] * nz);
               double score = Math.abs(d) + out + turn * 0.004;
               if (score < best) {
                  best = score;
                  bestRec = r;
                  bestQuad = q;
                  bestS = (float)s;
                  bestT = (float)t;
               }
            }
         }
      }

      if (bestRec < 0) {
         return false;
      }

      cling.cube = frame.cubes[bestRec];
      cling.quad = bestQuad;
      cling.s = Math.max(0.02F, Math.min(0.98F, bestS));
      cling.t = Math.max(0.02F, Math.min(0.98F, bestT));
      cling.ps = cling.s;
      cling.pt = cling.t;
      return true;
   }

   /// It lets go: a free drop, heavy ones with a string back to the face for a moment.
   private static void detach(LivingEntity entity, Cling cling, double px, double py, double pz, double nx, double ny, double nz, double fvx, double fvy,
      double fvz) {
      double r = cling.radius();
      Vec3 at = new Vec3(px + nx * r, py + ny * r, pz + nz * r);
      Vec3 velocity = new Vec3(fvx * 0.8 + cling.vx + nx * 0.004, fvy * 0.8 + cling.vy, fvz * 0.8 + cling.vz + nz * 0.004);
      if (velocity.lengthSqr() > 0.04) {
         velocity = velocity.normalize().scale(0.2);
      }

      double string = cling.volume > FluidDrops.REF_VOLUME * 0.7 ? cling.volume * 0.18 : 0.0;
      FluidDrops.Drop drop = FluidDrops.emit(at, velocity, cling.volume - string, entity, 8);
      if (drop != null && string > 0.0) {
         FluidStrings.connect(new SurfaceAnchor(entity, cling.cube, cling.quad, Math.max(0.0F, Math.min(1.0F, cling.s)),
            Math.max(0.0F, Math.min(1.0F, cling.t))), new FluidStrings.DropAnchor(drop), string, null);
      }
   }

   private static void merge(Capture capture, Frame frame) {
      List<Cling> clings = capture.clings;
      for (int i = 0; i < clings.size(); i++) {
         Cling a = clings.get(i);
         Integer rec = frame.index.get(a.cube);
         if (rec == null || !frame.hasFace(rec, a.quad)) {
            continue;
         }

         int o = (rec * 6 + a.quad) * 12;
         float[] w = frame.world;
         double l1 = Math.sqrt(w[o + 3] * w[o + 3] + w[o + 4] * w[o + 4] + w[o + 5] * w[o + 5]);
         double l3 = Math.sqrt(w[o + 6] * w[o + 6] + w[o + 7] * w[o + 7] + w[o + 8] * w[o + 8]);
         for (int j = clings.size() - 1; j > i; j--) {
            Cling b = clings.get(j);
            if (b.cube != a.cube || b.quad != a.quad) {
               continue;
            }

            double ds = (a.s - b.s) * l1;
            double dt = (a.t - b.t) * l3;
            double reach = (a.radius() + b.radius()) * 0.9;
            if (ds * ds + dt * dt < reach * reach) {
               double total = a.volume + b.volume;
               a.s = (float)((a.s * a.volume + b.s * b.volume) / total);
               a.t = (float)((a.t * a.volume + b.t * b.volume) / total);
               a.ps = a.s;
               a.pt = a.t;
               a.vx = (a.vx * a.volume + b.vx * b.volume) / total;
               a.vy = (a.vy * a.volume + b.vy * b.volume) / total;
               a.vz = (a.vz * a.volume + b.vz * b.volume) / total;
               a.volume = total;
               clings.remove(j);
            }
         }
      }
   }

   // =====================================================================================================
   // Stains
   // =====================================================================================================

   /// Paints its stain at its place: `amount` at the middle, `size` times its radius (round on the face, whatever
   /// the face's size).
   private static void paint(Capture capture, Cling cling, Frame frame, double amount, float size) {
      Integer rec = frame.index.get(cling.cube);
      if (rec == null || !PortRenderTypes.fluidShaders()) {
         return;
      }

      frame.ensureWorld();
      if (!frame.hasFace(rec, cling.quad)) {
         return;
      }

      int o = (rec * 6 + cling.quad) * 12;
      float[] w = frame.world;
      double l1 = Math.sqrt(w[o + 3] * w[o + 3] + w[o + 4] * w[o + 4] + w[o + 5] * w[o + 5]);
      double l3 = Math.sqrt(w[o + 6] * w[o + 6] + w[o + 7] * w[o + 7] + w[o + 8] * w[o + 8]);
      if (l1 < 1.0E-5 || l3 < 1.0E-5) {
         return;
      }

      Stain stain = capture.stain(cling.cube, cling.quad);
      if (stain == null) {
         if (image == null && !makeAtlas()) {
            return;
         }

         if (capture.stains.size() >= MAX_FACES) {
            Stain oldest = capture.stains.get(0);
            for (Stain other : capture.stains) {
               if (other.age > oldest.age) {
                  oldest = other;
               }
            }

            free(capture, oldest);
         }

         if (FREE.isEmpty()) {
            return;   // the atlas is full
         }

         stain = new Stain(cling.cube, cling.quad, FREE.pop());
         capture.stains.add(stain);
      }

      double radius = cling.radius() * size;
      float cx = Math.max(0.0F, Math.min(1.0F, cling.s)) * CANVAS;
      float cy = Math.max(0.0F, Math.min(1.0F, cling.t)) * CANVAS;
      float rx = (float)Math.max(0.7, radius / l1 * CANVAS);
      float ry = (float)Math.max(0.7, radius / l3 * CANVAS);
      float strength = (float)(amount * Math.min(1.6, 0.6 + 0.4 * cling.volume / FluidDrops.REF_VOLUME));
      int x0 = Math.max(0, (int)Math.floor(cx - rx));
      int x1 = Math.min(CANVAS - 1, (int)Math.ceil(cx + rx));
      int y0 = Math.max(0, (int)Math.floor(cy - ry));
      int y1 = Math.min(CANVAS - 1, (int)Math.ceil(cy + ry));
      for (int y = y0; y <= y1; y++) {
         for (int x = x0; x <= x1; x++) {
            float dx = (x + 0.5F - cx) / rx;
            float dy = (y + 0.5F - cy) / ry;
            float d = dx * dx + dy * dy;
            if (d >= 1.0F) {
               continue;
            }

            float add = strength * (1.0F - d) * (1.0F - d);
            int i = y * CANVAS + x;
            float before = stain.amount[i];
            stain.amount[i] = Math.min(1.0F, before + add);
            stain.fresh[i] = (stain.fresh[i] * before + add) / Math.max(1.0E-4F, before + add);
         }
      }

      stain.age = 0;
      stain.changed = true;
      dirty = true;
   }

   /// Its stains dry (fresh to crust in about 45 s) and fade; faces with nothing left go.
   private static void dry(Capture capture) {
      for (Iterator<Stain> it = capture.stains.iterator(); it.hasNext(); ) {
         Stain stain = it.next();
         stain.age += DRY_TICKS;
         boolean any = false;
         for (int i = 0; i < stain.amount.length; i++) {
            if (stain.amount[i] <= 0.0F) {
               continue;
            }

            stain.fresh[i] = Math.max(0.0F, stain.fresh[i] - 0.022F);
            if (stain.fresh[i] <= 0.0F) {
               stain.amount[i] = stain.amount[i] * 0.995F - 0.0006F;
            }

            if (stain.amount[i] < 0.02F) {
               stain.amount[i] = 0.0F;
            } else {
               any = true;
            }
         }

         stain.changed = true;
         dirty = true;
         if (!any || stain.age > LIFETIME_TICKS) {
            clearSlot(stain);
            it.remove();
         }
      }
   }

   private static void free(Capture capture, Stain stain) {
      capture.stains.remove(stain);
      clearSlot(stain);
   }

   private static void clearSlot(Stain stain) {
      java.util.Arrays.fill(stain.amount, 0.0F);
      write(stain);
      FREE.push(stain.slot);
      dirty = true;
   }

   private static void release(Capture capture) {
      for (Stain stain : capture.stains) {
         clearSlot(stain);
      }

      capture.stains.clear();
      capture.clings.clear();
   }

   private static boolean makeAtlas() {
      try {
         image = new NativeImage(ATLAS, ATLAS, true);
         image.fillRect(0, 0, ATLAS, ATLAS, 0);
         texture = new DynamicTexture(() -> "goonercraft model stains", image);
         atlasId = Identifier.fromNamespaceAndPath("goonercraft", "dynamic/model_stains");
         Minecraft.getInstance().getTextureManager().register(atlasId, texture);
         FREE.clear();
         for (int i = 0; i < SLOTS; i++) {
            FREE.add(i);
         }

         return true;
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] model stain atlas: {}", e.toString());
         image = null;
         return false;
      }
   }

   private static void write(Stain stain) {
      if (image == null) {
         return;
      }

      int ox = stain.slot % ROW * CANVAS;
      int oy = stain.slot / ROW * CANVAS;
      for (int y = 0; y < CANVAS; y++) {
         for (int x = 0; x < CANVAS; x++) {
            int i = y * CANVAS + x;
            int r = Math.round(Math.min(1.0F, stain.amount[i]) * 255.0F);
            int g = Math.round(Math.min(1.0F, stain.fresh[i]) * 255.0F);
            image.setPixel(ox + x, oy + y, 0xFF000000 | r << 16 | g << 8);
         }
      }
   }

   // =====================================================================================================
   // Strings, housekeeping
   // =====================================================================================================

   /// A point of one of its faces as last drawn (a string's end), null when gone.
   static Vec3 surfacePoint(LivingEntity entity, ModelPart.Cube cube, int quad, float s, float t) {
      Capture capture = CAPTURES.get(entity);
      if (capture == null || !capture.recent()) {
         return null;
      }

      Frame frame = capture.last;
      frame.ensureWorld();
      Integer rec = frame.index.get(cube);
      if (rec == null || !frame.hasFace(rec, quad)) {
         return null;
      }

      int o = (rec * 6 + quad) * 12;
      float[] w = frame.world;
      return new Vec3(w[o] + w[o + 3] * s + w[o + 6] * t, w[o + 1] + w[o + 4] * s + w[o + 7] * t, w[o + 2] + w[o + 5] * s + w[o + 8] * t);
   }

   static final class SurfaceAnchor implements FluidStrings.Anchor {
      private final java.lang.ref.WeakReference<LivingEntity> entity;
      private final ModelPart.Cube cube;
      private final int quad;
      private final float s;
      private final float t;

      SurfaceAnchor(LivingEntity entity, ModelPart.Cube cube, int quad, float s, float t) {
         this.entity = new java.lang.ref.WeakReference<>(entity);
         this.cube = cube;
         this.quad = quad;
         this.s = s;
         this.t = t;
      }

      @Override
      public Vec3 pos() {
         LivingEntity e = this.entity.get();
         return e == null || e.isRemoved() ? null : surfacePoint(e, this.cube, this.quad, this.s, this.t);
      }
   }

   static void clear() {
      for (Capture capture : CAPTURES.values()) {
         release(capture);
      }

      CAPTURES.clear();
      FREE.clear();
      if (image != null) {
         image.fillRect(0, 0, ATLAS, ATLAS, 0);
         for (int i = 0; i < SLOTS; i++) {
            FREE.add(i);
         }
      }

      if (texture != null) {
         texture.upload();
      }

      dirty = false;
   }

   static int clingCount() {
      int n = 0;
      for (Capture capture : CAPTURES.values()) {
         n += capture.clings.size();
      }

      return n;
   }

   /// Dev: per living thing with fluid on it: clinging drops, stained faces, captured cubes.
   static String describe() {
      StringBuilder out = new StringBuilder();
      for (Map.Entry<LivingEntity, Capture> entry : CAPTURES.entrySet()) {
         Capture capture = entry.getValue();
         out.append(entry.getKey().getType().toShortString()).append(": clings ").append(capture.clings.size()).append(" stains ")
            .append(capture.stains.size()).append(" cubes ").append(capture.lastValid ? capture.last.count : -1).append("; ");
      }

      return out.toString();
   }
}
