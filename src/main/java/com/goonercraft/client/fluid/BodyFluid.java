package com.goonercraft.client.fluid;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.goonercraft.client.renderer.DynamicTrailRenderer;
import com.goonercraft.client.renderer.PortGeoBuffer;
import com.goonercraft.client.renderer.PortRenderTypes;
import com.goonercraft.entity.BaseGirlEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/// CLIENT: cum on the girls' bodies: drops that cling to her cube faces and run down them, and where they go, a stain
/// in her overlay ([WetMap#paintCum], drawn by the wet shader: fresh white and glossy, drying to a faint crust).
///
/// Her cube faces are captured while she is drawn ([#begin], [#cube], [#end]: the model matrix of every cube of her body,
/// her pose, the camera), only while fluid is on her or near her. A clinging drop is stored as (cube, face, s, t,
/// volume): it follows her animation by itself, its world place is rebuilt from the captured matrices. Per client tick
/// (Fournier 1998, "surface droplets"): gravity and her own motion's inertia projected into the face pull it along,
/// slowed by a viscous drag (less on a fresh streak: later drops run faster down old trails); the part of the force
/// that pulls it off the face (gravity under a cube, a sharp thrust) against its adhesion (smaller drops stick better)
/// throws it off as a free drop ([FluidDrops]), sometimes with a string back to her ([FluidStrings]). Over a face's
/// edge it moves onto the next face of the cube, or of a cube below (down her thigh to her shin); drops on one face
/// merge. A moving drop loses volume into the stain it paints, and is gone when empty: the streak stays.
///
/// Also the anchors for strings ([#anchor]: her mouth, her holes, the tip of the stand-in's dick), captured at the bone
/// while drawn. Budget: [#MAX_CLINGS] per girl; no capture, no ticking for a girl that has none and no drop near.
public final class BodyFluid {
   static final int MAX_CLINGS = 40;
   /// Gravity along a face (blocks per tick²): a drop of [FluidDrops#REF_VOLUME] runs down a thigh in a few seconds.
   static final double GRAVITY = 0.0032;
   static final double ADHESION = 0.0045;
   static final double DRAG = 0.55;
   static final double STREAK_DRAG = 0.72;
   /// Share of her own acceleration felt by a drop (the rest is soaked up by the goo's viscosity).
   static final double INERTIA = 0.35;

   private static final Map<BaseGirlEntity, Capture> CAPTURES = new WeakHashMap<>();
   private static final Random RANDOM = new Random();
   private static Capture current;
   private static int ticks;

   private BodyFluid() {
   }

   /// One drawn frame of her cubes.
   static final class Frame {
      int count;
      GeoCube[] cubes = new GeoCube[256];
      float[] mats = new float[256 * 16];
      final IdentityHashMap<GeoCube, Integer> index = new IdentityHashMap<>();
      /// Cubes of the player stand-in (`steve`: him in her scene): drops land on him too and cling ([Cling]).
      final java.util.Set<GeoCube> partner = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
      final Matrix4f pose = new Matrix4f();
      double camX;
      double camY;
      double camZ;
      float scale = 1.0F;
      double time;
      boolean faces;
      /// World data per cube and face (lazily per tick): corner 0, edge 1, edge 3, unit normal (12 floats), NaN for
      /// no face; and a bounding sphere per cube (x y z r).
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
         this.partner.clear();
         this.faces = false;
         this.worldTick = Integer.MIN_VALUE;
      }

      void add(GeoCube cube, Matrix4f model) {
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

      /// World data of all its faces (once per tick).
      void ensureWorld() {
         if (this.worldTick == ticks) {
            return;
         }

         this.worldTick = ticks;
         if (this.world == null || this.world.length < this.count * 6 * 12) {
            this.world = new float[Math.max(this.count, 64) * 2 * 6 * 12];
            this.spheres = new float[Math.max(this.count, 64) * 2 * 4];
         }

         this.minX = this.minY = this.minZ = Double.MAX_VALUE;
         this.maxX = this.maxY = this.maxZ = -Double.MAX_VALUE;
         Matrix4f m = new Matrix4f();
         Vector3f a = new Vector3f();
         Vector3f b = new Vector3f();
         Vector3f d = new Vector3f();
         for (int rec = 0; rec < this.count; rec++) {
            m.set(this.pose).mul(this.model(rec));
            GeoQuad[] quads = this.cubes[rec].quads();
            float cx = 0.0F, cy = 0.0F, cz = 0.0F;
            int corners = 0;
            float[] pts = new float[6 * 12];
            for (int q = 0; q < 6; q++) {
               int o = (rec * 6 + q) * 12;
               GeoQuad quad = q < quads.length ? quads[q] : null;
               if (quad == null || quad.vertices().length != 4) {
                  this.world[o] = Float.NaN;
                  continue;
               }

               GeoVertex[] v = quad.vertices();
               m.transformPosition(v[0].posX(), v[0].posY(), v[0].posZ(), a);
               m.transformPosition(v[1].posX(), v[1].posY(), v[1].posZ(), b);
               m.transformPosition(v[3].posX(), v[3].posY(), v[3].posZ(), d);
               a.add((float)this.camX, (float)this.camY, (float)this.camZ);
               b.add((float)this.camX, (float)this.camY, (float)this.camZ);
               d.add((float)this.camX, (float)this.camY, (float)this.camZ);
               Vector3f e1 = new Vector3f(b).sub(a);
               Vector3f e3 = new Vector3f(d).sub(a);
               Vector3f n = new Vector3f(e1).cross(e3);
               Vector3f expected = new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ());
               m.transformDirection(expected);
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
               // the face's middle for the cube's sphere
               cx += a.x + (e1.x + e3.x) * 0.5F;
               cy += a.y + (e1.y + e3.y) * 0.5F;
               cz += a.z + (e1.z + e3.z) * 0.5F;
               corners++;
               this.minX = Math.min(this.minX, a.x);
               this.minY = Math.min(this.minY, a.y);
               this.minZ = Math.min(this.minZ, a.z);
               this.maxX = Math.max(this.maxX, a.x);
               this.maxY = Math.max(this.maxY, a.y);
               this.maxZ = Math.max(this.maxZ, a.z);
            }

            int s = rec * 4;
            if (corners == 0) {
               this.spheres[s + 3] = -1.0F;
               continue;
            }

            cx /= corners;
            cy /= corners;
            cz /= corners;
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
         return rec >= 0 && rec < this.count && quad >= 0 && quad < 6 && !Float.isNaN(this.world[(rec * 6 + quad) * 12]);
      }
   }

   /// One girl's capture and her clinging drops.
   static final class Capture {
      Frame building = new Frame();
      Frame last = new Frame();
      boolean lastValid;
      int wantFacesUntil;
      WetLayout layout;
      final List<Cling> clings = new ArrayList<>();
      /// Pending splashes: x y z radius count volume.
      final List<double[]> splashes = new ArrayList<>();
      /// Anchors (world x y z, tick).
      final Map<String, double[]> anchors = new HashMap<>();
      final Matrix4f pose = new Matrix4f();
      double camX;
      double camY;
      double camZ;
      /// Whose capture this is (for her cum surface).
      BaseGirlEntity girl;
      /// Her own dick as drawn ([BaseGirlEntity#dickBones]): the cubes under its tip bone and under its base bone,
      /// summed this frame (model space x y z, count); the bones' own frames when they have no cubes; and the result
      /// (world tip, world base, tick).
      String[] dick;
      final double[] dickTipSum = new double[4];
      final double[] dickBaseSum = new double[4];
      final double[] dickTipBone = new double[4];
      final double[] dickBaseBone = new double[4];
      double[] dickWorld;

      boolean wantsFaces() {
         return !this.clings.isEmpty() || !this.splashes.isEmpty() || this.wantFacesUntil > ticks;
      }
   }

   /// A drop clinging to a face.
   static final class Cling {
      GeoCube cube;
      int quad;
      float s;
      float t;
      float ps;
      float pt;
      /// Its sliding velocity (world, blocks per tick).
      double vx;
      double vy;
      double vz;
      double volume;
      int age;
      int hangTicks;
      /// Its face point when last ticked (world) and her velocity there, for her acceleration.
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

   // =====================================================================================================
   // Capture while she is drawn (render thread)
   // =====================================================================================================

   /// Before her model is drawn ([com.goonercraft.client.renderer.GirlRenderer#renderModel]). Never throws.
   public static void begin(BaseGirlEntity girl, PoseStack poseStack, float partialTicks) {
      current = null;
      try {
         Capture capture = CAPTURES.get(girl);
         WetLayout layout = Wetness.layoutOf(girl);
         if (layout == null) {
            return;
         }

         if (capture == null) {
            capture = new Capture();
            CAPTURES.put(girl, capture);
         }

         Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
         capture.layout = layout;
         capture.pose.set(poseStack.last().pose());
         capture.camX = camera.x;
         capture.camY = camera.y;
         capture.camZ = camera.z;
         Frame frame = capture.building;
         frame.reset();
         capture.girl = girl;
         frame.faces = capture.wantsFaces() || Wetness.hasCum(girl) || Goo.has(girl);   // her goo follows her pose every frame
         frame.pose.set(capture.pose);
         frame.camX = camera.x;
         frame.camY = camera.y;
         frame.camZ = camera.z;
         frame.scale = (float)Math.cbrt(Math.abs(new Matrix3f(capture.pose).determinant()));
         if (!(frame.scale > 1.0E-4F) || !Float.isFinite(frame.scale)) {
            frame.scale = 1.0F;
         }

         frame.time = ticks + partialTicks;
         capture.dick = girl.dickBones();
         java.util.Arrays.fill(capture.dickTipSum, 0.0);
         java.util.Arrays.fill(capture.dickBaseSum, 0.0);
         java.util.Arrays.fill(capture.dickTipBone, 0.0);
         java.util.Arrays.fill(capture.dickBaseBone, 0.0);
         current = capture;
      } catch (RuntimeException e) {
         current = null;
         com.goonercraft.Main.LOGGER.warn("[fluid] capture: {}", e.toString());
      }
   }

   /// A cube of hers as drawn (`model` = the model matrix of [com.goonercraft.client.renderer.GirlRenderer#MATRIX_STACK]
   /// with the cube's own rotation).
   public static void cube(String boneName, GeoCube cube, Matrix4f model) {
      Capture capture = current;
      if (capture == null || cube == null) {
         return;
      }

      if (capture.dick != null) {
         dickCube(capture, boneName, cube, model);
      }

      if (!capture.building.faces) {
         return;
      }

      Byte region = capture.layout.boneRegion.get(boneName);
      if (region != null && region == WetLayout.BLOCKED && capture.layout.under(boneName, "steve")) {
         // the stand-in: him in her scene, cum lands on him too
         capture.building.add(cube, model);
         capture.building.partner.add(cube);
         return;
      }

      if (region == null || region <= WetLayout.NONE) {
         return;   // her hair, eyes, accessories
      }

      capture.building.add(cube, model);
   }

   /// A bone's frame as drawn (after its pivot and rotation): records the string anchors in it.
   public static void bone(String boneName, Matrix4f model, boolean hidden) {
      Capture capture = current;
      if (capture != null && !hidden && capture.dick != null) {
         // her dick's bones' own frames (used when they carry no cubes)
         double[] at = boneName.equals(capture.dick[0]) ? capture.dickTipBone : boneName.equals(capture.dick[1]) ? capture.dickBaseBone : null;
         if (at != null) {
            at[0] = model.m30();
            at[1] = model.m31();
            at[2] = model.m32();
            at[3] = 1.0;
         }
      }

      if (capture == null || hidden || !WetLayout.ANCHOR_BONES.contains(boneName)) {
         return;
      }

      for (Map.Entry<String, String> entry : capture.layout.anchorBone.entrySet()) {
         if (!entry.getValue().equals(boneName)) {
            continue;
         }

         Vector3f local = capture.layout.anchorLocal.get(entry.getKey());
         if (local == null) {
            continue;
         }

         Vector3f p = new Matrix4f(capture.pose).mul(model).transformPosition(new Vector3f(local));
         if (p.isFinite()) {
            capture.anchors.put(entry.getKey(), new double[]{p.x + capture.camX, p.y + capture.camY, p.z + capture.camZ, ticks});
         }
      }
   }

   /// After her model is drawn: keeps the frame and draws her clinging drops with her pose (they move with her).
   public static void end(PortGeoBuffer buffer) {
      Capture capture = current;
      current = null;
      if (capture == null) {
         return;
      }

      if (capture.dick != null) {
         dickResult(capture);
      }

      try {
         Frame frame = capture.building;
         if (!frame.faces) {
            return;
         }

         capture.building = capture.last;
         capture.last = frame;
         capture.lastValid = true;
         if (!capture.clings.isEmpty()) {
            drawClings(capture, frame, buffer);
         }

         if (capture.girl != null && capture.layout != null && Goo.has(capture.girl)) {
            // her goo where she is drawn now: drawn as one liquid with everyone's after the level ([GooRenderer]), or
            // without its shaders as plain glossy domes here
            BaseGirlEntity girl = capture.girl;
            int raw = girl.level().getMaxLocalRawBrightness(net.minecraft.core.BlockPos.containing(girl.getEyePosition()));
            GooRenderer.brightness = 0.14F + 0.86F * (float)Math.pow(raw / 15.0, 1.25);
            net.minecraft.world.phys.Vec3 camera = new net.minecraft.world.phys.Vec3(frame.camX, frame.camY, frame.camZ);
            if (GooRenderer.enabled()) {
               Goo.pose(girl, capture.layout, frame, camera, GooRenderer::sphere, false);   // her coating is drawn by her wet overlay; strings here
            } else {
               drawDomes(girl, capture.layout, frame, camera, buffer);
            }
         }
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] clings: {}", e.toString());
      }
   }

   /// A drawn cube of hers that lies under her dick's tip or base bone: its middle summed (model space).
   private static void dickCube(Capture capture, String boneName, GeoCube cube, Matrix4f model) {
      boolean tip = capture.layout.under(boneName, capture.dick[0]);
      boolean base = !tip && capture.layout.under(boneName, capture.dick[1]);
      if (!tip && !base) {
         return;
      }

      GeoQuad[] quads = cube.quads();
      float x = 0.0F, y = 0.0F, z = 0.0F;
      int n = 0;
      for (GeoQuad quad : quads) {
         if (quad == null) {
            continue;
         }

         for (GeoVertex v : quad.vertices()) {
            x += v.posX();
            y += v.posY();
            z += v.posZ();
            n++;
         }
      }

      if (n == 0) {
         return;
      }

      Vector3f c = model.transformPosition(x / n, y / n, z / n, new Vector3f());
      if (!c.isFinite()) {
         return;
      }

      double[] sum = tip ? capture.dickTipSum : capture.dickBaseSum;
      sum[0] += c.x;
      sum[1] += c.y;
      sum[2] += c.z;
      sum[3] += 1.0;
   }

   /// Her dick's tip and base where she was just drawn (world): the middles of their cubes (or the bones' frames).
   private static void dickResult(Capture capture) {
      double[] tip = capture.dickTipSum[3] > 0.0 ? capture.dickTipSum : capture.dickTipBone[3] > 0.0 ? capture.dickTipBone : null;
      double[] base = capture.dickBaseSum[3] > 0.0 ? capture.dickBaseSum : capture.dickBaseBone[3] > 0.0 ? capture.dickBaseBone : null;
      if (tip == null || base == null) {
         return;
      }

      Vector3f t = capture.pose.transformPosition((float)(tip[0] / tip[3]), (float)(tip[1] / tip[3]), (float)(tip[2] / tip[3]), new Vector3f());
      Vector3f b = capture.pose.transformPosition((float)(base[0] / base[3]), (float)(base[1] / base[3]), (float)(base[2] / base[3]), new Vector3f());
      if (t.isFinite() && b.isFinite()) {
         capture.dickWorld = new double[]{t.x + capture.camX, t.y + capture.camY, t.z + capture.camZ, b.x + capture.camX, b.y + capture.camY,
            b.z + capture.camZ, ticks};
      }
   }

   /// Her own dick as last drawn: {tip, base} in the world, null when she has none or it wasn't drawn just now.
   public static Vec3[] dick(BaseGirlEntity girl) {
      Capture capture = girl == null ? null : CAPTURES.get(girl);
      double[] d = capture == null ? null : capture.dickWorld;
      return d == null || ticks - d[6] > 3 ? null : new Vec3[]{new Vec3(d[0], d[1], d[2]), new Vec3(d[3], d[4], d[5])};
   }

   /// Her goo without the screen space renderer: each particle a glossy round drop (shader packs, fluid shaders off).
   private static void drawDomes(BaseGirlEntity girl, WetLayout layout, Frame frame, net.minecraft.world.phys.Vec3 camera, PortGeoBuffer buffer) {
      Matrix4f toModel = new Matrix4f(frame.pose).invert();
      float inv = 1.0F / frame.scale;
      List<float[]> domes = new ArrayList<>();
      Goo.pose(girl, layout, frame, camera, (x, y, z, radius, nx, ny, nz, half, fresh) -> {
         Vector3f c = toModel.transformPosition(x, y, z, new Vector3f());
         domes.add(new float[]{c.x, c.y, c.z, radius * inv, fresh});
      });
      if (domes.isEmpty()) {
         return;
      }

      int light = buffer.packedLight();
      OrderedSubmitNodeCollector collector = buffer.collector() instanceof SubmitNodeCollector full ? full.order(PortGeoBuffer.BLEND_ORDER + 1) : buffer.collector();
      collector.submitCustomGeometry(buffer.poseStack(), PortRenderTypes.fluid(DynamicTrailRenderer.texture()), (pose, consumer) -> {
         Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F);
         for (float[] d : domes) {
            FluidMesh.drop(pose, consumer, new Vector3f(d[0], d[1], d[2]), up, d[3], d[3], 0.6F + 0.34F * d[4], light, true);
         }
      });
   }

   private static void drawClings(Capture capture, Frame frame, PortGeoBuffer buffer) {
      float partial = (float)(frame.time - Math.floor(frame.time));
      // gravity in her model space (blocks): which way is down on her
      Matrix3f toModel = new Matrix3f(frame.pose).invert();
      Vector3f down = toModel.transform(new Vector3f(0.0F, -1.0F, 0.0F));
      if (!down.isFinite() || down.lengthSquared() < 1.0E-10F) {
         return;
      }

      down.normalize();
      float inv = 1.0F / frame.scale;
      List<float[]> beads = new ArrayList<>();
      Vector3f a = new Vector3f();
      Vector3f b = new Vector3f();
      Vector3f d = new Vector3f();
      for (Cling cling : capture.clings) {
         Integer rec = frame.index.get(cling.cube);
         if (rec == null) {
            continue;
         }

         GeoQuad[] quads = cling.cube.quads();
         GeoQuad quad = cling.quad < quads.length ? quads[cling.quad] : null;
         if (quad == null) {
            continue;
         }

         Matrix4f m = frame.model(rec);
         GeoVertex[] v = quad.vertices();
         m.transformPosition(v[0].posX(), v[0].posY(), v[0].posZ(), a);
         m.transformPosition(v[1].posX(), v[1].posY(), v[1].posZ(), b);
         m.transformPosition(v[3].posX(), v[3].posY(), v[3].posZ(), d);
         float s = cling.ps + (cling.s - cling.ps) * partial;
         float t = cling.pt + (cling.t - cling.pt) * partial;
         Vector3f e1 = new Vector3f(b).sub(a);
         Vector3f e3 = new Vector3f(d).sub(a);
         Vector3f p = new Vector3f(a).add(new Vector3f(e1).mul(s)).add(new Vector3f(e3).mul(t));
         Vector3f n = new Vector3f(e1).cross(e3);
         Vector3f expected = m.transformDirection(new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ()));
         if (n.lengthSquared() < 1.0E-14F) {
            continue;
         }

         n.normalize();
         if (n.dot(expected) < 0.0F) {
            n.negate();
         }

         float r = (float)cling.radius() * inv;
         float speed = (float)Math.sqrt(cling.vx * cling.vx + cling.vy * cling.vy + cling.vz * cling.vz);
         float stretch = Math.min(1.8F, 1.0F + speed * 120.0F);
         if (n.dot(down) > 0.55F) {
            // under a cube: it hangs, pulled long by its weight
            float hang = Math.min(1.9F, 1.2F + cling.hangTicks * 0.01F);
            Vector3f c = new Vector3f(p).add(new Vector3f(down).mul(r * hang * 0.75F));
            beads.add(new float[]{0, c.x, c.y, c.z, down.x, down.y, down.z, r * hang, r * 0.85F, 0, 0, 0});
         } else {
            // a flat lens sunk into her skin (its middle only a little above the face): its rim meets the stain painted
            // under it at a shallow angle, so the drop and the layer it leaves read as one liquid, not a bead sat on top
            float height = r * 0.4F;
            Vector3f c = new Vector3f(p).add(new Vector3f(n).mul(height * 0.12F));
            beads.add(new float[]{1, c.x, c.y, c.z, down.x, down.y, down.z, r * 1.5F * stretch, r * 1.25F / (float)Math.sqrt(stretch), n.x, n.y, n.z,
               height});
         }
      }

      if (beads.isEmpty()) {
         return;
      }

      if (GooRenderer.enabled()) {
         // the same goo as the rest (on the stand-in: cum that landed on him), camera relative where he is drawn
         Vector3f c = new Vector3f(), n = new Vector3f();
         for (float[] bead : beads) {
            frame.pose.transformPosition(bead[1], bead[2], bead[3], c);
            float r = bead[7] * frame.scale;
            if (bead[0] == 0) {
               GooRenderer.sphere(c.x, c.y, c.z, r * 0.9F, 0.0F, 1.0F, 0.0F, r * 0.9F, 1.0F);   // hanging: round
            } else {
               frame.pose.transformDirection(bead[9], bead[10], bead[11], n);
               if (n.lengthSquared() > 1.0E-10F) {
                  n.normalize();
                  GooRenderer.sphere(c.x, c.y, c.z, r, n.x, n.y, n.z, bead[12] * frame.scale * 1.6F, 1.0F);   // a flat blob on him
               }
            }
         }

         return;
      }

      int light = buffer.packedLight();
      OrderedSubmitNodeCollector collector = buffer.collector() instanceof SubmitNodeCollector full ? full.order(PortGeoBuffer.BLEND_ORDER + 1) : buffer.collector();
      collector.submitCustomGeometry(buffer.poseStack(), PortRenderTypes.fluid(DynamicTrailRenderer.texture()), (pose, consumer) -> {
         try {
            for (float[] bead : beads) {
               Vector3f c = new Vector3f(bead[1], bead[2], bead[3]);
               if (bead[0] == 0) {
                  FluidMesh.drop(pose, consumer, c, new Vector3f(bead[4], bead[5], bead[6]), bead[7], bead[8], 0.94F, light, false);
               } else {
                  FluidMesh.bead(pose, consumer, c, new Vector3f(bead[9], bead[10], bead[11]), new Vector3f(bead[4], bead[5], bead[6]), bead[7], bead[8],
                     bead[12], 0.94F, light, false);
               }
            }
         } catch (RuntimeException e) {
            com.goonercraft.Main.LOGGER.warn("[fluid] clings draw: {}", e.toString());
         }
      });
   }

   // =====================================================================================================
   // Ticking
   // =====================================================================================================

   static void tick() {
      ticks++;
      for (Iterator<Map.Entry<BaseGirlEntity, Capture>> it = CAPTURES.entrySet().iterator(); it.hasNext(); ) {
         Map.Entry<BaseGirlEntity, Capture> entry = it.next();
         BaseGirlEntity girl = entry.getKey();
         Capture capture = entry.getValue();
         if (girl.isRemoved()) {
            it.remove();
            continue;
         }

         if (!capture.lastValid) {
            continue;
         }

         Frame frame = capture.last;
         if (ticks - frame.time > 200.0) {
            capture.clings.clear();   // not drawn for a long time
            capture.splashes.clear();
            continue;
         }

         if (ticks - frame.time <= 8.0 && capture.layout != null) {
            try {
               Goo.tick(girl, capture.layout, frame);   // her goo creeps down her, runs, merges, drips
            } catch (RuntimeException e) {
               com.goonercraft.Main.LOGGER.warn("[fluid] goo: {}", e.toString());
            }
         }

         if (ticks - frame.time > 8.0 || capture.clings.isEmpty() && capture.splashes.isEmpty()) {
            continue;   // not drawn just now: they wait
         }

         try {
            frame.ensureWorld();
            splashes(girl, capture, frame);
            slide(girl, capture, frame);
         } catch (RuntimeException e) {
            capture.clings.clear();
            com.goonercraft.Main.LOGGER.warn("[fluid] cling tick: {}", e.toString());
         }
      }
   }

   private static void slide(BaseGirlEntity girl, Capture capture, Frame frame) {
      WetMap map = capture.clings.isEmpty() ? null : Wetness.mapOf(girl);
      for (Iterator<Cling> it = capture.clings.iterator(); it.hasNext(); ) {
         Cling cling = it.next();
         cling.ps = cling.s;
         cling.pt = cling.t;
         cling.age++;
         Integer rec = frame.index.get(cling.cube);
         if (rec == null || !frame.hasFace(rec, cling.quad) || cling.volume < FluidDrops.REF_VOLUME * 0.04 || cling.age > 2400) {
            it.remove();   // her outfit changed, a part is hidden, or it ran out (its streak stays)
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
         // her motion at this point, from frame to frame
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
         // the force on it: gravity, and her acceleration felt the other way
         double gx = -ax * INERTIA;
         double gy = -GRAVITY * heavy - ay * INERTIA;
         double gz = -az * INERTIA;
         double pull = gx * nx + gy * ny + gz * nz;   // > 0: away from her
         double adhesion = ADHESION / heavy;
         boolean under = ny < -0.55;
         if (under) {
            cling.hangTicks++;
         } else {
            cling.hangTicks = 0;
         }

         if (Double.isFinite(pull) && (pull > adhesion || under && cling.hangTicks > 160 + RANDOM.nextInt(120))) {
            detach(girl, cling, px, py, pz, nx, ny, nz, fvx, fvy, fvz);
            it.remove();
            continue;
         }

         double tx = gx - nx * pull;
         double ty = gy - ny * pull;
         double tz = gz - nz * pull;
         double force = Math.sqrt(tx * tx + ty * ty + tz * tz);
         double drag = DRAG;
         if (map != null && freshStreak(map, cling, frame, rec)) {
            drag = STREAK_DRAG;
         }

         cling.vx = (cling.vx + tx) * drag;
         cling.vy = (cling.vy + ty) * drag;
         cling.vz = (cling.vz + tz) * drag;
         double vn = cling.vx * nx + cling.vy * ny + cling.vz * nz;
         cling.vx -= nx * vn;
         cling.vy -= ny * vn;
         cling.vz -= nz * vn;
         double speed = Math.sqrt(cling.vx * cling.vx + cling.vy * cling.vy + cling.vz * cling.vz);
         if (force < 0.0008 / heavy && speed < 2.0E-4) {
            cling.vx = cling.vy = cling.vz = 0.0;   // too small to run: it stays put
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
         if (map != null && (cling.age < 3 || speed > 0.0 || cling.age % 20 == 0)) {
            // a resting drop paints rarely: every paint is a texture upload
            paint(map, cling, frame, cling.age < 3 ? 0.55 : speed > 0.0 ? 0.22 : 0.3, cling.age < 3 ? 1.8F : 1.15F);
         }

         // a lot of it on a steep or overhanging part: now and then a drop of it lets go on a string and falls, the rest
         // runs on (a light drop just runs: [#handOff] carries it round the curve)
         if (cling.volume > FluidDrops.REF_VOLUME * 2.5 && ny < 0.25 && RANDOM.nextInt(40) == 0) {
            double shed = cling.volume * 0.35;
            double r = cling.radius();
            FluidDrops.Drop drop = FluidDrops.emit(new Vec3(px + nx * r, py + ny * r - r, pz + nz * r), new Vec3(fvx * 0.6, -0.004 + fvy * 0.6, fvz * 0.6),
               shed * 0.85, girl, 8);
            if (drop != null) {
               FluidStrings.connect(new SurfaceAnchor(girl, cling.cube, cling.quad, Math.max(0.0F, Math.min(1.0F, cling.s)),
                  Math.max(0.0F, Math.min(1.0F, cling.t))), new FluidStrings.DropAnchor(drop), shed * 0.15, girl);
               cling.volume -= shed;
            }
         }

         if (cling.s < 0.0F || cling.s > 1.0F || cling.t < 0.0F || cling.t > 1.0F) {
            double qx = c0x + e1x * cling.s + e3x * cling.t;
            double qy = c0y + e1y * cling.s + e3y * cling.t;
            double qz = c0z + e1z * cling.s + e3z * cling.t;
            if (!handOff(frame, cling, rec, qx, qy, qz, nx, ny, nz, speed)) {
               detach(girl, cling, px, py, pz, nx, ny, nz, fvx, fvy, fvz);
               it.remove();
            }
         }
      }

      merge(capture, frame);
   }

   /// Whether it runs on a fresh streak of cum (lower drag).
   private static boolean freshStreak(WetMap map, Cling cling, Frame frame, int rec) {
      float[] p = restPoint(map, cling, Math.max(0.0F, Math.min(1.0F, cling.s)), Math.max(0.0F, Math.min(1.0F, cling.t)));
      int i = p == null ? -1 : map.cellAt(p[0], p[1], p[2]);
      return i >= 0 && map.cum[i] > 0.25F && map.fresh[i] > 0.5F;
   }

   /// Texture coordinates of a point of its face.
   private static float[] uv(Cling cling, float s, float t) {
      GeoQuad[] quads = cling.cube.quads();
      GeoQuad quad = cling.quad < quads.length ? quads[cling.quad] : null;
      if (quad == null) {
         return null;
      }

      GeoVertex[] v = quad.vertices();
      float u = v[0].texU() + (v[1].texU() - v[0].texU()) * s + (v[3].texU() - v[0].texU()) * t;
      float w = v[0].texV() + (v[1].texV() - v[0].texV()) * s + (v[3].texV() - v[0].texV()) * t;
      return new float[]{u, w};
   }

   /// Its place in her rest pose ([WetLayout#rest]): where the cum grid keeps it. Null for a cube outside the layout.
   private static float[] restPoint(WetMap map, Cling cling, float s, float t) {
      Matrix4f rest = map.layout.rest.get(cling.cube);
      GeoQuad[] quads = cling.cube.quads();
      GeoQuad quad = cling.quad < quads.length ? quads[cling.quad] : null;
      if (rest == null || quad == null) {
         return null;
      }

      GeoVertex[] v = quad.vertices();
      float x = v[0].posX() + (v[1].posX() - v[0].posX()) * s + (v[3].posX() - v[0].posX()) * t;
      float y = v[0].posY() + (v[1].posY() - v[0].posY()) * s + (v[3].posY() - v[0].posY()) * t;
      float z = v[0].posZ() + (v[1].posZ() - v[0].posZ()) * s + (v[3].posZ() - v[0].posZ()) * t;
      Vector3f p = rest.transformPosition(x, y, z, new Vector3f());
      return new float[]{p.x, p.y, p.z};
   }

   /// Paints its stain at its place, `amount` at the middle, `size` times its radius: into the cum grid around her rest
   /// pose, so the stain belongs to her whole body (round parts made of many small cubes, stacked parts, gaps between
   /// parts all show one continuous stain).
   private static void paint(WetMap map, Cling cling, Frame frame, double amount, float size) {
      float[] p = restPoint(map, cling, Math.max(0.0F, Math.min(1.0F, cling.s)), Math.max(0.0F, Math.min(1.0F, cling.t)));
      if (p == null) {
         return;
      }

      float radius = (float)(cling.radius() / frame.scale) * size * 1.15F;
      float strength = (float)(amount * Math.min(1.6, 0.6 + 0.4 * cling.volume / FluidDrops.REF_VOLUME));
      // at least two cells wide: the grid is read smoothly, a one cell blob averaged away to nearly nothing
      map.paintCum(p[0], p[1], p[2], Math.max(WetMap.CELL * 2.2F, radius * 1.4F), strength * 1.5F);
   }

   /// Cum per [FluidDrops#REF_VOLUME] of drop put into the grid (summed over its cells).
   static final float CUM_PER_DROP = 7.0F;

   /// A drop that landed, put into her cum grid as a soft blob about its own size, its amount by its volume. False:
   /// its face is not in her layout.
   private static boolean deposit(WetMap map, Cling cling, Frame frame) {
      float[] p = restPoint(map, cling, Math.max(0.0F, Math.min(1.0F, cling.s)), Math.max(0.0F, Math.min(1.0F, cling.t)));
      if (p == null) {
         return false;
      }

      // about the drop's own size in her rest pose (her grid is in blocks of her model), at least two cells (less is softened away)
      float cells = Math.max(2.2F, Math.min(3.2F, (float)(cling.radius() * 1.5 / WetMap.CELL)));
      // the kernel (1 - d^2)^2 over a ball of r cells sums to about 0.957 r^3
      float peak = (float)(cling.volume / FluidDrops.REF_VOLUME) * CUM_PER_DROP / (0.957F * cells * cells * cells);
      // its middle a little out from her skin: the half under it couldn't be seen
      Matrix4f rest = map.layout.rest.get(cling.cube);
      GeoQuad quad = cling.cube.quads()[cling.quad];
      Vector3f n = rest.transformDirection(quad.normalX(), quad.normalY(), quad.normalZ(), new Vector3f());
      if (n.lengthSquared() > 1.0E-10F) {
         n.normalize(cells * WetMap.CELL * 0.45F);
         p[0] += n.x;
         p[1] += n.y;
         p[2] += n.z;
      }

      map.paintCum(p[0], p[1], p[2], cells * WetMap.CELL, peak);
      return true;
   }

   /// Over an edge of its face: onto the face there (of this cube, or of a cube right below or beside it), the one
   /// that continues the surface best. False: nothing there (it falls).
   private static boolean handOff(Frame frame, Cling cling, int rec, double qx, double qy, double qz, double nx, double ny, double nz, double moved) {
      // over a seam between parts (an elbow, the butt's small faces, butt to thigh) it finds the next surface; a light
      // drop reaches further (it clings and runs on round the curve), a heavy one drips at a real gap
      double light = Math.max(0.0, 1.0 - cling.volume / (FluidDrops.REF_VOLUME * 3.0));
      double tolerance = 0.03 + 0.035 * light + moved * 2.0;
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

               double turn = 1.0 - (w[o + 9] * nx + w[o + 10] * ny + w[o + 11] * nz);   // 0 = the same direction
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

   /// It lets go of her: a free drop, heavy ones with a string back to her for a moment.
   private static void detach(BaseGirlEntity girl, Cling cling, double px, double py, double pz, double nx, double ny, double nz, double fvx, double fvy,
      double fvz) {
      double r = cling.radius();
      Vec3 at = new Vec3(px + nx * r, py + ny * r, pz + nz * r);
      Vec3 velocity = new Vec3(fvx * 0.8 + cling.vx + nx * 0.004, fvy * 0.8 + cling.vy, fvz * 0.8 + cling.vz + nz * 0.004);
      if (velocity.lengthSqr() > 0.04) {
         velocity = velocity.normalize().scale(0.2);
      }

      double string = cling.volume > FluidDrops.REF_VOLUME * 0.7 ? cling.volume * 0.18 : 0.0;
      FluidDrops.Drop drop = FluidDrops.emit(at, velocity, cling.volume - string, girl, 8);
      if (drop != null && string > 0.0) {
         FluidStrings.connect(new SurfaceAnchor(girl, cling.cube, cling.quad, Math.max(0.0F, Math.min(1.0F, cling.s)),
            Math.max(0.0F, Math.min(1.0F, cling.t))), new FluidStrings.DropAnchor(drop), string, girl);
      }
   }

   /// Drops close together on one face run into one.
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
   // Drops arriving on her
   // =====================================================================================================

   /// A free drop near a girl: she captures her faces for a while (so it can stick to her).
   static void wantFacesNear(double x, double y, double z) {
      for (Map.Entry<BaseGirlEntity, Capture> entry : CAPTURES.entrySet()) {
         BaseGirlEntity girl = entry.getKey();
         double dx = girl.getX() - x;
         double dy = girl.getY() + 1.0 - y;
         double dz = girl.getZ() - z;
         if (dx * dx + dy * dy + dz * dz < 16.0) {
            entry.getValue().wantFacesUntil = ticks + 40;
         }
      }
   }

   /// A flying drop moving to (`tx`, `ty`, `tz`) this tick: sticks to the first face of a girl in its way. True: it
   /// clings now.
   static boolean catchDrop(FluidDrops.Drop drop, double tx, double ty, double tz) {
      double r = drop.radius();
      for (Map.Entry<BaseGirlEntity, Capture> entry : CAPTURES.entrySet()) {
         Capture capture = entry.getValue();
         BaseGirlEntity girl = entry.getKey();
         if (!capture.lastValid || ticks - capture.last.time > 4.0 || drop.grace > 0 && drop.source == girl) {
            continue;
         }

         Frame frame = capture.last;
         frame.ensureWorld();
         if (Math.max(drop.x, tx) < frame.minX || Math.min(drop.x, tx) > frame.maxX || Math.max(drop.y, ty) < frame.minY || Math.min(drop.y, ty) > frame.maxY
            || Math.max(drop.z, tz) < frame.minZ || Math.min(drop.z, tz) > frame.maxZ) {
            continue;
         }

         double sx = tx - drop.x;
         double sy = ty - drop.y;
         double sz = tz - drop.z;
         double segment = sx * sx + sy * sy + sz * sz;
         int bestRec = -1;
         int bestQuad = -1;
         double bestT = 2.0;
         float bestS = 0.0F;
         float bestU = 0.0F;
         for (int rec = 0; rec < frame.count; rec++) {
            int sp = rec * 4;
            float sr = frame.spheres[sp + 3];
            if (sr < 0.0F) {
               continue;
            }

            // distance from the sphere's middle to the drop's path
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
                  continue;   // behind it, or not reaching it, or moving away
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
               bestRec = rec;
               bestQuad = q;
               bestS = (float)s;
               bestU = (float)u;
            }
         }

         if (bestRec >= 0) {
            stick(girl, capture, frame.cubes[bestRec], bestQuad, bestS, bestU, drop.volume);
            return true;
         }
      }

      return false;
   }

   private static void stick(BaseGirlEntity girl, Capture capture, GeoCube cube, int quad, float s, float t, double volume) {
      Cling cling = new Cling();
      cling.cube = cube;
      cling.quad = quad;
      cling.s = cling.ps = s;
      cling.t = cling.pt = t;
      cling.volume = volume;
      // on a girl with a body field it becomes goo on her at once ([Goo]: it creeps down her, runs, drips); a sliding
      // drop of its own on top of that was a second liquid
      boolean onHim = capture.lastValid && capture.last.partner.contains(cube);   // the stand-in: drops cling on him
      WetMap grid = capture.lastValid && !onHim ? Wetness.mapOf(girl) : null;
      float[] at = grid == null ? null : restPoint(grid, cling, s, t);
      if (at != null && Goo.add(girl, grid.layout, at[0], at[1], at[2], volume)) {
         // goo on her ([Goo]); the grid keeps a faint wet film under it (her sheen)
         cling.volume = volume * 0.25;
         deposit(grid, cling, capture.last);
         return;
      }

      if (grid != null && !onHim && deposit(grid, cling, capture.last)) {
         return;
      }

      if (capture.clings.size() >= MAX_CLINGS) {
         // full: it joins the nearest one on the same face, else only its stain stays
         for (Cling other : capture.clings) {
            if (other.cube == cube && other.quad == quad) {
               other.volume += volume;
               return;
            }
         }

         WetMap map = Wetness.mapOf(girl);
         if (map != null) {
            paint(map, cling, capture.last, 0.6, 1.8F);
         }

         return;
      }

      capture.clings.add(cling);
   }

   /// Cum splashed onto her around `at` (world): `count` drops of `volume` each on her faces within `radius`, done
   /// the next time her faces are captured.
   public static void splash(BaseGirlEntity girl, Vec3 at, double radius, int count, double volume) {
      if (girl == null || at == null || !Double.isFinite(at.x + at.y + at.z + radius + volume) || count <= 0) {
         return;
      }

      Capture capture = CAPTURES.get(girl);
      if (capture == null) {
         capture = new Capture();
         CAPTURES.put(girl, capture);
      }

      if (capture.splashes.size() < 8) {
         capture.splashes.add(new double[]{at.x, at.y, at.z, radius, Math.min(count, 24), volume});
      }

      capture.wantFacesUntil = ticks + 40;
   }

   private static void splashes(BaseGirlEntity girl, Capture capture, Frame frame) {
      for (double[] splash : capture.splashes) {
         double radius = splash[3];
         for (int n = 0; n < (int)splash[4]; n++) {
            double x = splash[0] + RANDOM.nextGaussian() * radius * 0.5;
            double y = splash[1] + RANDOM.nextGaussian() * radius * 0.5;
            double z = splash[2] + RANDOM.nextGaussian() * radius * 0.5;
            int bestRec = -1;
            int bestQuad = -1;
            double best = radius * radius;
            float bestS = 0.0F;
            float bestT = 0.0F;
            for (int rec = 0; rec < frame.count; rec++) {
               int sp = rec * 4;
               float sr = frame.spheres[sp + 3];
               double cx = x - frame.spheres[sp];
               double cy = y - frame.spheres[sp + 1];
               double cz = z - frame.spheres[sp + 2];
               if (sr < 0.0F || cx * cx + cy * cy + cz * cz > (sr + radius) * (sr + radius)) {
                  continue;
               }

               for (int q = 0; q < 6; q++) {
                  if (!frame.hasFace(rec, q)) {
                     continue;
                  }

                  int o = (rec * 6 + q) * 12;
                  float[] w = frame.world;
                  double dx = x - w[o];
                  double dy = y - w[o + 1];
                  double dz = z - w[o + 2];
                  if (dx * w[o + 9] + dy * w[o + 10] + dz * w[o + 11] < -0.01) {
                     continue;   // inside her: only the outer side of a face
                  }

                  double l1 = w[o + 3] * w[o + 3] + w[o + 4] * w[o + 4] + w[o + 5] * w[o + 5];
                  double l3 = w[o + 6] * w[o + 6] + w[o + 7] * w[o + 7] + w[o + 8] * w[o + 8];
                  float s = (float)Math.max(0.05, Math.min(0.95, (dx * w[o + 3] + dy * w[o + 4] + dz * w[o + 5]) / l1));
                  float t = (float)Math.max(0.05, Math.min(0.95, (dx * w[o + 6] + dy * w[o + 7] + dz * w[o + 8]) / l3));
                  double qx = w[o] + w[o + 3] * s + w[o + 6] * t - x;
                  double qy = w[o + 1] + w[o + 4] * s + w[o + 7] * t - y;
                  double qz = w[o + 2] + w[o + 5] * s + w[o + 8] * t - z;
                  double d = qx * qx + qy * qy + qz * qz;
                  if (d < best) {
                     best = d;
                     bestRec = rec;
                     bestQuad = q;
                     bestS = s;
                     bestT = t;
                  }
               }
            }

            if (bestRec >= 0) {
               stick(girl, capture, frame.cubes[bestRec], bestQuad, bestS, bestT, splash[5] * (0.6 + RANDOM.nextDouble() * 0.8));
            }
         }
      }

      capture.splashes.clear();
   }

   // =====================================================================================================
   // Anchors for strings
   // =====================================================================================================

   /// An anchor of hers as last drawn (`mouth`, `vagina`, `asshole`, `fuckhole`, `nut` = the tip of the stand-in's
   /// dick), null when it wasn't drawn just now.
   public static Vec3 anchor(BaseGirlEntity girl, String name) {
      Capture capture = girl == null ? null : CAPTURES.get(girl);
      double[] a = capture == null ? null : capture.anchors.get(name);
      return a == null || ticks - a[3] > 3 ? null : new Vec3(a[0], a[1], a[2]);
   }

   /// A point of one of her faces as last drawn (a string's end on her body), null when gone.
   static Vec3 surfacePoint(BaseGirlEntity girl, GeoCube cube, int quad, float s, float t) {
      Capture capture = CAPTURES.get(girl);
      if (capture == null || !capture.lastValid || ticks - capture.last.time > 4.0) {
         return null;
      }

      Frame frame = capture.last;
      Integer rec = frame.index.get(cube);
      GeoQuad[] quads = cube.quads();
      if (rec == null || quad >= quads.length || quads[quad] == null) {
         return null;
      }

      GeoVertex[] v = quads[quad].vertices();
      Matrix4f m = new Matrix4f(frame.pose).mul(frame.model(rec));
      Vector3f a = m.transformPosition(v[0].posX(), v[0].posY(), v[0].posZ(), new Vector3f());
      Vector3f b = m.transformPosition(v[1].posX(), v[1].posY(), v[1].posZ(), new Vector3f());
      Vector3f d = m.transformPosition(v[3].posX(), v[3].posY(), v[3].posZ(), new Vector3f());
      Vector3f p = new Vector3f(a).add(new Vector3f(b).sub(a).mul(s)).add(new Vector3f(d).sub(a).mul(t));
      return p.isFinite() ? new Vec3(p.x + frame.camX, p.y + frame.camY, p.z + frame.camZ) : null;
   }

   /// A string's end on her body.
   static final class SurfaceAnchor implements FluidStrings.Anchor {
      private final java.lang.ref.WeakReference<BaseGirlEntity> girl;
      private final GeoCube cube;
      private final int quad;
      private final float s;
      private final float t;

      SurfaceAnchor(BaseGirlEntity girl, GeoCube cube, int quad, float s, float t) {
         this.girl = new java.lang.ref.WeakReference<>(girl);
         this.cube = cube;
         this.quad = quad;
         this.s = s;
         this.t = t;
      }

      @Override
      public Vec3 pos() {
         BaseGirlEntity g = this.girl.get();
         return g == null || g.isRemoved() ? null : surfacePoint(g, this.cube, this.quad, this.s, this.t);
      }
   }

   static void clear() {
      CAPTURES.clear();
      current = null;
   }

   static int clingCount() {
      int n = 0;
      for (Capture capture : CAPTURES.values()) {
         n += capture.clings.size();
      }

      return n;
   }

   /// Dev: per girl with fluid on her: clinging drops and whether her faces are captured.
   static String describe() {
      StringBuilder out = new StringBuilder();
      for (Map.Entry<BaseGirlEntity, Capture> entry : CAPTURES.entrySet()) {
         Capture capture = entry.getValue();
         out.append(entry.getKey().getName().getString()).append(": clings ").append(capture.clings.size()).append(" cubes ")
            .append(capture.lastValid ? capture.last.count : -1).append(" anchors ").append(capture.anchors.keySet()).append("; ");
      }

      return out.toString();
   }
}
