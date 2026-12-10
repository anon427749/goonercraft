package com.goonercraft.client.renderer;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/// CLIENT: the condom worn in a scene ([BaseGirlEntity#CONDOM]) as one smooth latex sheath around the dick of the player
/// stand-in. Its [GirlRenderer] records the dick's vertices and the root bone's pivot during the steve pass
/// ([#recordLatexCube], [#recordLatexBase]) and her entrance ([#latexHole]); [#renderCondom] then builds and draws the
/// sheath (rings per slice, rim, tip dome and reservoir with the loads, torn / burning / freezing looks).
final class CondomLatex {
   private final GirlRenderer<?> renderer;

   CondomLatex(GirlRenderer<?> renderer) {
      this.renderer = renderer;
   }

   /// The condom on the dick of the player stand-in while he wears one in this scene ([BaseGirlEntity#CONDOM]): one smooth
   /// translucent sheath around the dick - not copies of its cubes (it is built from hundreds of tiny pieces; copies of
   /// them z-fight with them). The steve pass records the dick's vertices ([#latexDepth]) and the pivot of its root bone
   /// (the base); [#renderCondom] cuts the vertices into slices along the axis from the base through their centre and
   /// puts a ring around every slice, a little wider than its widest vertex: a rolled rim at the base, a dome over the
   /// tip and the reservoir nub, white with the loads in it. Torn, the sheath stops short with ragged flaps. Only the faces
   /// turned to the camera are drawn (one even layer of latex), more opaque at the grazing edges like real latex.
   private static final Identifier CONDOM_LAYER = PortIds.of("goonercraft", "textures/entity/condom_layer.png");
   private static final int LATEX_SLICES = 10;
   private static final int LATEX_SIDES = 16;
   private float[] latexPoints = new float[3 * 2048];
   private int latexCount;
   @Nullable
   private Vector3f latexBase;
   /// Where her entrance is this frame (render space): recorded in her pass, before his ([#renderCondom] cuts the
   /// condom there - inside her it only poked through her skin).
   @Nullable
   Vector3f latexHole;

   /// Records the vertices of a cube of the dick (render space) for [#renderCondom].
   void recordLatexCube(GeoCube cube) {
      GirlRenderer.MATRIX_STACK.push();
      GirlRenderer.MATRIX_STACK.moveToPivot(cube);
      GirlRenderer.MATRIX_STACK.rotate(cube);
      GirlRenderer.MATRIX_STACK.moveBackFromPivot(cube);
      Matrix4f matrix = GirlRenderer.MATRIX_STACK.getModelMatrix();
      Vector4f pos = new Vector4f();
      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            for (GeoVertex vertex : quad.vertices()) {
               matrix.transform(pos.set(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F));
               if (this.latexCount * 3 + 3 > this.latexPoints.length) {
                  this.latexPoints = java.util.Arrays.copyOf(this.latexPoints, this.latexPoints.length * 2);
               }

               this.latexPoints[this.latexCount * 3] = pos.x();
               this.latexPoints[this.latexCount * 3 + 1] = pos.y();
               this.latexPoints[this.latexCount * 3 + 2] = pos.z();
               this.latexCount++;
            }
         }
      }

      GirlRenderer.MATRIX_STACK.pop();
   }

   /// Records the base of the dick: the current origin (the root bone's pivot).
   void recordLatexBase() {
      Vector4f origin = GirlRenderer.MATRIX_STACK.getModelMatrix().transform(new Vector4f(0.0F, 0.0F, 0.0F, 1.0F));
      this.latexBase = new Vector3f(origin.x(), origin.y(), origin.z());
   }

   /// Draws the condom around the recorded dick (and forgets it).
   void renderCondom(PortGeoBuffer buffer) {
      int count = this.latexCount;
      Vector3f base = this.latexBase;
      Vector3f hole = this.latexHole;
      this.latexCount = 0;
      this.latexBase = null;
      this.latexHole = null;
      if (count < 8 || base == null) {
         return;
      }

      float[] points = this.latexPoints;
      Vector3f axis = new Vector3f();
      for (int i = 0; i < count; i++) {
         axis.add(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]);
      }

      Vector3f middle = new Vector3f(axis).div(count);
      axis.set(middle).sub(base);
      if (axis.lengthSquared() < 1.0E-12F) {
         return;
      }

      // along the dick itself: the long axis of its vertices through their centre (a few rounds of power iteration on
      // their spread). Base-to-centre was slanted wherever the root bone's pivot sits off the shaft's middle line (the
      // stand-in's `cock`: two units above it) and the sheath came out fat and crooked. The pivot only says which end
      // is the base.
      float xx = 0, xy = 0, xz = 0, yy = 0, yz = 0, zz = 0;
      for (int i = 0; i < count; i++) {
         float dx = points[i * 3] - middle.x, dy = points[i * 3 + 1] - middle.y, dz = points[i * 3 + 2] - middle.z;
         xx += dx * dx; xy += dx * dy; xz += dx * dz; yy += dy * dy; yz += dy * dz; zz += dz * dz;
      }

      Vector3f longAxis = new Vector3f(axis).normalize();
      for (int round = 0; round < 12; round++) {
         float nx = xx * longAxis.x + xy * longAxis.y + xz * longAxis.z;
         float ny = xy * longAxis.x + yy * longAxis.y + yz * longAxis.z;
         float nz = xz * longAxis.x + yz * longAxis.y + zz * longAxis.z;
         longAxis.set(nx, ny, nz);
         if (longAxis.lengthSquared() < 1.0E-12F) {
            longAxis.set(axis);
            break;
         }

         longAxis.normalize();
      }

      if (longAxis.dot(axis) < 0.0F) {
         longAxis.negate();
      }

      axis.set(longAxis).normalize();
      float tMin = Float.MAX_VALUE;
      float tMax = -Float.MAX_VALUE;
      for (int i = 0; i < count; i++) {
         float t = latexT(points, i, base, axis);
         tMin = Math.min(tMin, t);
         tMax = Math.max(tMax, t);
      }

      float length = tMax - tMin;
      if (length < 1.0E-5F) {
         return;
      }

      // every slice: the centre of its vertices, then its radius (the farthest vertex from the axis through that centre)
      int slices = LATEX_SLICES;
      Vector3f[] centres = new Vector3f[slices];
      int[] counts = new int[slices];
      float[] radii = new float[slices];
      for (int s = 0; s < slices; s++) {
         centres[s] = new Vector3f();
      }

      for (int i = 0; i < count; i++) {
         int s = Mth.clamp((int)((latexT(points, i, base, axis) - tMin) / length * slices), 0, slices - 1);
         centres[s].add(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]);
         counts[s]++;
      }

      for (int s = 0; s < slices; s++) {
         if (counts[s] > 0) {
            centres[s].div(counts[s]);
         }
      }

      // the radius: the 90th percentile of the vertices' distances from the axis, not the farthest - the dick is built
      // from many small turned cubes whose corners stick out (with the farthest corner the condom sat loose and fat)
      Vector3f offset = new Vector3f();
      float[][] distances = new float[slices][];
      int[] filled = new int[slices];
      for (int s = 0; s < slices; s++) {
         distances[s] = new float[counts[s]];
      }

      for (int i = 0; i < count; i++) {
         int s = Mth.clamp((int)((latexT(points, i, base, axis) - tMin) / length * slices), 0, slices - 1);
         offset.set(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]).sub(centres[s]);
         offset.fma(-offset.dot(axis), axis);
         distances[s][filled[s]++] = offset.length();
      }

      for (int s = 0; s < slices; s++) {
         if (counts[s] > 0) {
            java.util.Arrays.sort(distances[s]);
            radii[s] = distances[s][Math.min(counts[s] - 1, (int)(counts[s] * 0.9F))];
         }
      }

      // empty slices take their neighbours' values
      for (int s = 0; s < slices; s++) {
         if (counts[s] == 0) {
            int before = s - 1;
            while (before >= 0 && counts[before] == 0) {
               before--;
            }

            int after = s + 1;
            while (after < slices && counts[after] == 0) {
               after++;
            }

            int from = before >= 0 ? before : after;
            int to = after < slices ? after : before;
            if (from < 0 || from >= slices) {
               return;
            }

            float f = from == to ? 0.0F : (s - from) / (float)(to - from);
            centres[s].set(centres[from]).lerp(centres[to], f);
            radii[s] = Mth.lerp(f, radii[from], radii[to]);
         }
      }

      // the latex is smooth: no dips between slices, the centre line averaged (and put back on its slice's place)
      float maxRadius = 0.0F;
      float[] smooth = new float[slices];
      Vector3f[] line = new Vector3f[slices];
      float baseT = base.dot(axis);
      for (int s = 0; s < slices; s++) {
         float neighbours = 0.5F * (radii[Math.max(0, s - 1)] + radii[Math.min(slices - 1, s + 1)]);
         smooth[s] = 0.6F * radii[s] + 0.4F * neighbours;
         maxRadius = Math.max(maxRadius, smooth[s]);
         Vector3f centre = new Vector3f(centres[Math.max(0, s - 1)]).add(centres[s]).add(centres[s]).add(centres[Math.min(slices - 1, s + 1)]).div(4.0F);
         float t = tMin + (s + 0.5F) * length / slices;
         line[s] = centre.fma(t - (centre.dot(axis) - baseT), axis);
      }

      int state = this.renderer.renderEntity.getEntityData().get(BaseGirlEntity.CONDOM);
      boolean torn = state == BaseGirlEntity.CONDOM_TORN;
      this.latexState = state;
      float partialTick = this.renderer.portState == null ? 0.0F : this.renderer.portState.portPartialTick;
      float loads = torn ? 0.0F : CondomFx.loads(this.renderer.renderEntity, partialTick);
      float margin = maxRadius * 0.04F;   // a thin film over the skin
      List<float[]> rings = new ArrayList<>();
      // the thin rolled rim a quarter of the way up the shaft, where the condom starts
      float rimAt = (slices - 1) * 0.25F;
      Vector3f rimCentre = latexLine(line, rimAt);
      float rimR = latexRadius(smooth, rimAt) + margin;
      float minor = maxRadius * 0.11F;
      for (float b : new float[]{-90.0F, -45.0F, 0.0F, 45.0F, 90.0F}) {
         float a = b * Mth.DEG_TO_RAD;
         latexRing(rings, new Vector3f(rimCentre).fma(minor * Mth.sin(a), axis), axis, rimR + minor * Mth.cos(a), 0.0F).rim();
      }

      // the sleeve: a small gap around the shaft, a slight bulge over the head; from 2 loads cum creeps back over the head
      float headCum = Mth.clamp((loads - 1.0F) / 3.0F, 0.0F, 1.0F);
      int last = torn ? slices * 6 / 10 : slices - 1;
      for (int s = (int)Math.ceil(rimAt + 0.5F); s <= last; s++) {
         float along = s / (float)(slices - 1);
         float bump = maxRadius * 0.04F * (float)Math.exp(-Math.pow((along - 0.8F) / 0.1F, 2.0));
         float cum = headCum <= 0.0F ? 0.0F : Mth.clamp((along - (1.0F - 0.38F * headCum)) / 0.08F, 0.0F, 1.0F);
         latexRing(rings, line[s], axis, smooth[s] + margin + bump, cum);
      }

      if (torn) {
         // the ragged edge a little further on
         latexRing(rings, new Vector3f(line[last]).fma(0.6F * length / slices, axis), axis, (smooth[last] + margin) * 0.95F, 0.0F).ragged();
      } else {
         Vector3f tip = new Vector3f(line[last]).fma(tMax - (line[last].dot(axis) - baseT), axis);
         float rTip = smooth[last] + margin;
         float tipCum = headCum > 0.0F ? 1.0F : 0.0F;
         // the dome over the tip, narrowing into the reservoir's neck (no waist: the neck is half the tip's width)
         for (float angle : new float[]{30.0F, 55.0F, 70.0F}) {
            float a = angle * Mth.DEG_TO_RAD;
            latexRing(rings, new Vector3f(tip).fma(rTip * 0.5F * Mth.sin(a), axis), axis, rTip * Mth.cos(a), tipCum);
         }

         Vector3f neck = new Vector3f(tip).fma(rTip * 0.5F, axis);
         this.latexReservoir(rings, neck, axis, rTip * 0.5F, maxRadius, loads, tipCum, this.reservoirSwing(neck, loads, partialTick));
      }

      // inside her the condom is hidden anyway, and only poked through her skin: drop the rings past her entrance
      // (when the entrance is on the dick's line - he is in her), the part outside and the rim stay
      if (hole != null) {
         Vector3f toHole = new Vector3f(hole).sub(base);
         float tHole = toHole.dot(axis);
         float offAxis = new Vector3f(toHole).fma(-tHole, axis).length();
         if (offAxis < maxRadius * 2.5F && tHole > 0.0F && tHole < tMax + maxRadius) {
            rings.removeIf(ring -> (ring[0] - base.x()) * axis.x() + (ring[1] - base.y()) * axis.y() + (ring[2] - base.z()) * axis.z() > tHole);
         }
      }

      this.drawLatex(buffer, rings, torn);
   }

   /// CLIENT: when each girl's condom started burning up / freezing (her [BaseGirlEntity#CONDOM] state turned so).
   private static final java.util.Map<BaseGirlEntity, Long> DESTROY_START = new java.util.WeakHashMap<>();

   /// How far a burning / freezing condom is gone (0..1 over 2 s), 0 for any other.
   private float latexDestroyed(int state) {
      if (state != BaseGirlEntity.CONDOM_BURNING && state != BaseGirlEntity.CONDOM_FREEZING) {
         DESTROY_START.remove(this.renderer.renderEntity);
         return 0.0F;
      }

      long now = net.minecraft.util.Util.getMillis();
      long start = DESTROY_START.computeIfAbsent(this.renderer.renderEntity, g -> now);
      return Mth.clamp((now - start) / 2000.0F, 0.0F, 1.0F);
   }

   /// The latex colour of her partner's condom ([BaseGirlEntity#CONDOM_LOOK]): its dye, red-orange (fire), pale blue
   /// (ice), else the green of a plain one.
   private float[] latexColor() {
      String[] look = this.renderer.renderEntity.getEntityData().get(BaseGirlEntity.CONDOM_LOOK).split("[|]", -1);
      if ("fire".equals(look[0])) {
         return new float[]{0.95F, 0.33F, 0.16F};
      }

      if ("ice".equals(look[0])) {
         return new float[]{0.66F, 0.9F, 1.0F};
      }

      if ("rainbow".equals(look[0])) {   // its first stripe ([#drawLatex] paints them all round it)
         int rgb = com.goonercraft.item.CondomItem.STRIPES[0];
         return new float[]{(rgb >> 16 & 255) / 255.0F, (rgb >> 8 & 255) / 255.0F, (rgb & 255) / 255.0F};
      }

      if (look.length > 1 && !look[1].isEmpty() && !"-1".equals(look[1])) {
         int rgb = Integer.parseInt(look[1]);
         return new float[]{(rgb >> 16 & 255) / 255.0F, (rgb >> 8 & 255) / 255.0F, (rgb & 255) / 255.0F};
      }

      return new float[]{0.32F, 0.84F, 0.42F};
   }

   /// Burning / freezing spots: the distance (in ring/side cells) from a quad to the nearest of a few seeds; the spots
   /// spread from the seeds as it goes (`destroyed` 0..1).
   private static final float[][] DESTROY_SEEDS = {{0.3F, 2.0F}, {0.55F, 9.0F}, {0.8F, 5.0F}, {0.45F, 13.0F}};

   private static float destroyDistance(int ring, int count, int side, int sides) {
      float best = Float.MAX_VALUE;
      for (float[] seed : DESTROY_SEEDS) {
         float dr = (ring - seed[0] * (count - 1)) / 2.0F;
         float ds = Math.abs(side - seed[1]);
         ds = Math.min(ds, sides - ds);
         best = Math.min(best, (float)Math.sqrt(dr * dr + ds * ds));
      }

      return best;
   }

   /// Droop of the reservoir toward gravity (degrees), its length and widest radius (times the dick's radius), by loads.
   private static final float[] RESERVOIR_DROOP = {0.0F, 45.0F, 75.0F, 100.0F, 115.0F};
   private static final float[] RESERVOIR_LENGTH = {0.41F, 0.53F, 0.68F, 0.82F, 0.97F};
   private static final float[] RESERVOIR_RADIUS = {0.25F, 0.32F, 0.41F, 0.5F, 0.59F};

   /// The reservoir: a short neck bending toward gravity, then a teardrop hanging that way - fuller and lower with every
   /// load (fractional while one spurts in, see [CondomFx]), white with the cum in it.
   private void latexReservoir(List<float[]> rings, Vector3f start, Vector3f axis, float neckR, float dickR, float loads, float neckCum, Vector3f swing) {
      float droop = latexTable(RESERVOIR_DROOP, loads) * Mth.DEG_TO_RAD;
      float len = latexTable(RESERVOIR_LENGTH, loads) * dickR;
      float bulbR = latexTable(RESERVOIR_RADIUS, loads) * dickR;
      float cum = Mth.clamp(loads, 0.0F, 1.0F);
      Vector3f down = new Vector3f(0.0F, -1.0F, 0.0F);
      Vector3f side = new Vector3f(down).fma(-down.dot(axis), axis);
      if (side.lengthSquared() < 1.0E-6F) {
         droop = 0.0F;
         side.set(Math.abs(axis.x()) < 0.9F ? 1.0F : 0.0F, 0.0F, Math.abs(axis.x()) < 0.9F ? 0.0F : 1.0F).fma(-0.0F, axis);
      }

      side.normalize();
      droop = Math.min(droop, (float)Math.acos(Mth.clamp(axis.dot(down), -1.0F, 1.0F)));
      Vector3f pos = new Vector3f(start);
      float bend = dickR * 0.18F;
      int bendRings = 4;
      for (int i = 0; i <= bendRings; i++) {
         float s = i / (float)bendRings;
         float phi = droop * s * s * (3.0F - 2.0F * s);
         Vector3f dir = new Vector3f(axis).mul(Mth.cos(phi)).fma(Mth.sin(phi), side);
         if (i > 0) {
            pos.fma(bend / bendRings, dir);
         }

         latexRing(rings, pos, dir, neckR * (1.0F + 0.08F * s), Math.max(neckCum, cum * s));
      }

      Vector3f hang = new Vector3f(axis).mul(Mth.cos(droop)).fma(Mth.sin(droop), side);
      int bulbRings = 9;
      for (int i = 1; i <= bulbRings; i++) {
         float u = i / (float)bulbRings;
         Vector3f dir = new Vector3f(swing).mul(u).add(hang).normalize();   // the swing bends it more toward the bottom
         pos.fma(len / bulbRings, dir);
         float ellipse = bulbR * (float)Math.sqrt(Math.max(0.0, 1.0 - Math.pow((u - 0.45F) / 0.55F, 2.0)));
         float w = Math.min(1.0F, u / 0.25F);
         w = w * w * (3.0F - 2.0F * w);
         latexRing(rings, pos, dir, Mth.lerp(w, neckR * 1.08F, ellipse), cum);
      }
   }

   /// The reservoir's swing (per girl / stand-in, CLIENT): a damped spring that the tip's acceleration pushes the other way
   /// - it lags when he starts moving or thrusts, sways back and settles; the fuller, the heavier and slower. Returned as
   /// an offset to add to the hanging direction (render space, world aligned).
   private static final java.util.Map<BaseGirlEntity, float[]> SWING = new java.util.WeakHashMap<>();
   static final float SWING_STIFFNESS = 90.0F;
   static final float SWING_DAMPING = 5.0F;
   static final float SWING_MAX = 0.9F;

   private Vector3f reservoirSwing(Vector3f neck, float loads, float partialTick) {
      // the neck in the world: render space is the camera's position plus world-aligned offsets
      net.minecraft.world.phys.Vec3 cam = GirlRenderer.mc.gameRenderer.mainCamera().position();
      float wx = (float)(neck.x() + cam.x), wy = (float)(neck.y() + cam.y), wz = (float)(neck.z() + cam.z);
      long now = System.nanoTime();
      // 0..2 last position, 3..5 last velocity, 6..8 swing, 9..11 swing speed, 12 last time (ms, float-safe offset)
      float[] st = SWING.computeIfAbsent(this.renderer.renderEntity, k -> new float[]{wx, wy, wz, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1});
      float t = (now / 1_000_000L % 1_000_000L) / 1000.0F;
      float dt = st[12] < 0.0F ? 0.0F : t - st[12];
      st[12] = t;
      if (dt <= 0.0F || dt > 0.25F) {   // first frame, a pause or a wrap: start over at rest
         st[0] = wx; st[1] = wy; st[2] = wz;
         st[3] = st[4] = st[5] = 0.0F;
         return new Vector3f(st[6], st[7], st[8]);
      }

      float vx = (wx - st[0]) / dt, vy = (wy - st[1]) / dt, vz = (wz - st[2]) / dt;
      float ax = Mth.clamp((vx - st[3]) / dt, -60.0F, 60.0F), ay = Mth.clamp((vy - st[4]) / dt, -60.0F, 60.0F), az = Mth.clamp((vz - st[5]) / dt, -60.0F, 60.0F);
      st[0] = wx; st[1] = wy; st[2] = wz;
      st[3] = vx; st[4] = vy; st[5] = vz;
      float heavy = 1.0F + 0.25F * Mth.clamp(loads, 0.0F, 4.0F);
      float push = 0.035F;
      for (float left = dt; left > 0.0F; left -= 1.0F / 240.0F) {
         float h = Math.min(1.0F / 240.0F, left);
         for (int k = 0; k < 3; k++) {
            float a = k == 0 ? ax : k == 1 ? ay : az;
            st[9 + k] += (-SWING_STIFFNESS / heavy * st[6 + k] - SWING_DAMPING * st[9 + k] - a * push) * h;
            st[6 + k] += st[9 + k] * h;
         }
      }

      Vector3f swing = new Vector3f(st[6], st[7], st[8]);
      if (swing.length() > SWING_MAX) {
         swing.normalize(SWING_MAX);
      }

      return swing;
   }

   /// A value of a per-load table at fractional loads.
   private static float latexTable(float[] table, float loads) {
      float at = Mth.clamp(loads, 0.0F, table.length - 1);
      int i = Math.min((int)at, table.length - 2);
      return Mth.lerp(at - i, table[i], table[i + 1]);
   }

   private static Vector3f latexLine(Vector3f[] line, float at) {
      int i = Mth.clamp((int)at, 0, line.length - 2);
      return new Vector3f(line[i]).lerp(line[i + 1], Mth.clamp(at - i, 0.0F, 1.0F));
   }

   private static float latexRadius(float[] radii, float at) {
      int i = Mth.clamp((int)at, 0, radii.length - 2);
      return Mth.lerp(Mth.clamp(at - i, 0.0F, 1.0F), radii[i], radii[i + 1]);
   }

   private static float latexT(float[] points, int i, Vector3f base, Vector3f axis) {
      return (points[i * 3] - base.x()) * axis.x() + (points[i * 3 + 1] - base.y()) * axis.y() + (points[i * 3 + 2] - base.z()) * axis.z();
   }

   /// A ring of the sheath: its centre, the direction it faces (the sheath's local axis), radius and how much cum shows
   /// behind it (0..1); [LatexRing#rim] / [LatexRing#ragged] mark the rolled rim and the torn edge.
   private static LatexRing latexRing(List<float[]> rings, Vector3f centre, Vector3f dir, float radius, float cum) {
      float[] ring = {centre.x(), centre.y(), centre.z(), radius, cum, 0.0F, dir.x(), dir.y(), dir.z(), 0.0F};
      rings.add(ring);
      return new LatexRing(ring);
   }

   private record LatexRing(float[] ring) {
      void rim() {
         this.ring[9] = 1.0F;
      }

      void ragged() {
         this.ring[5] = 1.0F;
      }
   }

   /// The sheath: quads between the rings, only those facing the camera (the pose's origin). Every ring has its own axis
   /// (the reservoir bends); the ring frames are carried along without twisting.
   /// The condom state while it is drawn ([#drawLatex]: burning / freezing spots).
   private int latexState = -1;

   private void drawLatex(PortGeoBuffer buffer, List<float[]> rings, boolean torn) {
      int sides = LATEX_SIDES;
      float[] tint = this.latexColor();
      String kind = this.renderer.renderEntity.getEntityData().get(BaseGirlEntity.CONDOM_LOOK).split("[|]", -1)[0];
      // a plain condom is clear latex; a dyed / fire / ice one is coloured all through, so it shows less of him
      boolean coloured = !(tint[0] == 0.32F && tint[1] == 0.84F && tint[2] == 0.42F);
      float time = (net.minecraft.util.Util.getMillis() % 100000L) / 1000.0F;
      float destroyed = this.latexDestroyed(this.latexState);
      boolean burning = this.latexState == BaseGirlEntity.CONDOM_BURNING;
      float spread = destroyed * 9.0F;   // spot radius in cells
      int count = rings.size();
      Vector3f[][] pos = new Vector3f[count][sides + 1];
      Vector3f[][] normal = new Vector3f[count][sides + 1];
      Vector3f u = null;
      for (int i = 0; i < count; i++) {
         float[] ring = rings.get(i);
         Vector3f axis = new Vector3f(ring[6], ring[7], ring[8]).normalize();
         if (u == null) {
            u = new Vector3f(Math.abs(axis.y()) < 0.9F ? 0.0F : 1.0F, Math.abs(axis.y()) < 0.9F ? 1.0F : 0.0F, 0.0F).cross(axis).normalize();
         } else {
            u.fma(-u.dot(axis), axis).normalize();
         }

         Vector3f v = new Vector3f(axis).cross(u).normalize();
         float[] prev = rings.get(Math.max(0, i - 1));
         float[] next = rings.get(Math.min(count - 1, i + 1));
         float dt = (next[0] - prev[0]) * axis.x() + (next[1] - prev[1]) * axis.y() + (next[2] - prev[2]) * axis.z();
         float slope = Math.abs(dt) < 1.0E-6F ? 0.0F : (next[3] - prev[3]) / dt;
         for (int k = 0; k <= sides; k++) {
            float angle = k * Mth.TWO_PI / sides;
            Vector3f radial = new Vector3f(u).mul(Mth.cos(angle)).fma(Mth.sin(angle), v);
            float along = ring[5] > 0.0F ? (k % 2 == 0 ? 0.5F : -0.25F) * ring[3] : 0.0F;
            pos[i][k] = new Vector3f(ring[0], ring[1], ring[2]).fma(ring[3], radial).fma(along, axis);
            normal[i][k] = new Vector3f(radial).fma(-slope, axis).normalize();
         }
      }

      PoseStack.Pose pose = buffer.poseStack().last();
      Vector3f[] quad = new Vector3f[4];
      Vector3f[] quadNormal = new Vector3f[4];
      Vector3f view = new Vector3f();
      Vector3f faceNormal = new Vector3f();
      buffer.begin(PortGeoBuffer.QUADS);
      buffer.bindTexture(CONDOM_LAYER);
      for (int i = 0; i + 1 < count; i++) {
         float cum = 0.5F * (rings.get(i)[4] + rings.get(i + 1)[4]);
         boolean rim = rings.get(i)[9] > 0.0F && rings.get(i + 1)[9] > 0.0F;
         for (int k = 0; k < sides; k++) {
            float spot = destroyed > 0.0F ? destroyDistance(i, count, k, sides) : Float.MAX_VALUE;
            if (spot < spread) {
               continue;   // burnt / shattered away here
            }

            float glow = destroyed > 0.0F ? Mth.clamp(1.0F - (spot - spread) / 1.6F, 0.0F, 1.0F) : 0.0F;   // the spot's edge
            quad[0] = pos[i][k];
            quad[1] = pos[i][k + 1];
            quad[2] = pos[i + 1][k + 1];
            quad[3] = pos[i + 1][k];
            quadNormal[0] = normal[i][k];
            quadNormal[1] = normal[i][k + 1];
            quadNormal[2] = normal[i + 1][k + 1];
            quadNormal[3] = normal[i + 1][k];
            // turned away from the camera (at the pose's origin): not drawn
            view.set(quad[0]).add(quad[1]).add(quad[2]).add(quad[3]).div(4.0F);
            faceNormal.set(quadNormal[0]).add(quadNormal[1]).add(quadNormal[2]).add(quadNormal[3]);
            pose.pose().transformPosition(view);
            pose.normal().transform(faceNormal);
            if (faceNormal.dot(view) > 0.0F) {
               continue;
            }

            if ("rainbow".equals(kind)) {   // the flag's stripes running along it
               int stripe = com.goonercraft.item.CondomItem.stripe(k, sides);
               tint = new float[]{(stripe >> 16 & 255) / 255.0F, (stripe >> 8 & 255) / 255.0F, (stripe & 255) / 255.0F};
            }

            for (int corner = 0; corner < 4; corner++) {
               view.set(quad[corner]);
               pose.pose().transformPosition(view);
               faceNormal.set(quadNormal[corner]);
               pose.normal().transform(faceNormal).normalize();
               float facing = view.lengthSquared() < 1.0E-12F ? 1.0F : Math.abs(faceNormal.dot(view.normalize()));
               float edge = (1.0F - facing) * (1.0F - facing);
               // latex: a thin layer - he shows through it; denser only at the grazing edges and on the rolled rim, a
               // soft gloss where it faces the camera; a coloured one tints a little more; cum behind it shows white
               float shade = 0.85F + 0.15F * Math.max(0.0F, quadNormal[corner].y());
               float r = tint[0] * shade;
               float g = tint[1] * shade;
               float b = tint[2] * shade;
               float alpha = coloured ? (torn ? 0.2F : 0.3F) + edge * 0.4F : (torn ? 0.12F : 0.18F) + edge * 0.45F;
               float gloss = (float)Math.pow(facing, 16.0) * 0.3F;
               r = Mth.lerp(gloss, r, 1.0F);
               g = Mth.lerp(gloss, g, 1.0F);
               b = Mth.lerp(gloss, b, 1.0F);
               alpha = Math.min(1.0F, alpha + gloss * 0.25F);

               if ("fire".equals(kind)) {   // heat shimmering along it
                  float heat = 0.5F + 0.5F * Mth.sin(time * 5.0F - i * 0.8F + k * 0.6F);
                  r = Mth.lerp(0.35F * heat, r, 1.0F);
                  g = Mth.lerp(0.3F * heat, g, 0.72F);
               } else if ("ice".equals(kind)) {   // frosted edges
                  r = Mth.lerp(edge * 0.6F, r, 0.95F);
                  g = Mth.lerp(edge * 0.6F, g, 0.99F);
                  b = Mth.lerp(edge * 0.6F, b, 1.0F);
               }

               if (rim) {
                  r *= 0.85F;
                  g *= 0.85F;
                  b *= 0.85F;
                  alpha = Math.max(alpha, 0.7F);
               }

               if (glow > 0.0F) {   // the edge of a burning spot glows orange, of a freezing one white-blue
                  r = Mth.lerp(glow, r, burning ? 1.0F : 0.92F);
                  g = Mth.lerp(glow, g, burning ? 0.55F : 0.97F);
                  b = Mth.lerp(glow, b, burning ? 0.1F : 1.0F);
                  alpha = Math.max(alpha, 0.85F * glow);
               }

               r = Mth.lerp(cum, r, 0.95F);
               g = Mth.lerp(cum, g, 0.96F);
               b = Mth.lerp(cum, b, 0.86F);
               alpha = Mth.lerp(cum, alpha, 0.86F);

               buffer.pos(quad[corner].x(), quad[corner].y(), quad[corner].z())
                  .tex(corner == 1 || corner == 2 ? 1.0 : 0.0, corner >= 2 ? 1.0 : 0.0)
                  .color(r, g, b, alpha)
                  .normal(quadNormal[corner].x(), quadNormal[corner].y(), quadNormal[corner].z())
                  .endVertex();
            }
         }
      }

      buffer.drawOnTop(PortRenderTypes.latex(CONDOM_LAYER));   // over the dick, never hiding it
   }
}
