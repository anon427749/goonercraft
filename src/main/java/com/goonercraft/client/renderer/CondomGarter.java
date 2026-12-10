package com.goonercraft.client.renderer;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.PortMatrixStack;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.item.CondomItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/// The condom garter ([AbstractGirlNpcEntity#TROPHY_FIRST]): while she keeps used condoms, a thin opaque band goes
/// around her left thigh with every condom hanging from it, tied off, its reservoir end white and fuller with each load
/// and swaying as she moves.
///
/// Drawn right after the girl's pass ([GirlRenderer#renderModel]): it walks her bones again the way the pass does
/// ([GirlRenderer#renderRecursively]: translate, pivot, rotate, scale) down to `legL`, records the thigh (its cubes and
/// those of the bones under it, down to the knee) and the pivots of `legL` (hip) and `shinL` (knee), and fits the band
/// snugly around its cross-section [#AT] of the way down. Each condom is as long as the thigh is thick and white from its
/// end as far as its loads reach ([#FILL]). Models without a `legL` (Allie, the goblin) get no garter. The condoms are the latex of
/// the worn condom ([GirlRenderer#renderCondom], its maths copied here): translucent green, only the faces turned to the
/// camera drawn, white where the cum is.
final class CondomGarter {
   private static final Identifier LAYER = PortIds.of("goonercraft", "textures/entity/condom_layer.png");
   private static final float AT = 0.4F;   // mid-thigh (0.65 sat by the knee)
   private static final int BAND_SIDES = 20;
   private static final int LATEX_SIDES = 16;
   /// Length and widest radius of a hanging condom (times the thigh's radius), by loads.
   private static final float[] LENGTH = {0.0F, 1.7F, 1.9F, 2.1F, 2.3F};
   private static final float[] RADIUS = {0.0F, 0.17F, 0.21F, 0.25F, 0.29F};
   /// How far up from its end a hanging condom is white (part of its length), by loads.
   private static final float[] FILL = {0.0F, 0.14F, 0.26F, 0.38F, 0.5F};

   private CondomGarter() {
   }

   /// The loads of the condoms on her garter (empty slots left out), null when she wears none.
   @Nullable
   static int[] loads(BaseGirlEntity entity) {
      if (entity.playerOwned()) {   // a player who is her: his own garter slots (Gender Fluid)
         int[] loads = Arrays.stream(com.goonercraft.genderfluid.GenderFluid.trophyLoads(entity)).filter(l -> l > 0).toArray();
         return loads.length == 0 ? null : loads;
      }

      if (!(entity instanceof AbstractGirlNpcEntity npc)) {
         return null;
      }

      int[] loads = Arrays.stream(npc.trophyLoads()).filter(l -> l > 0).toArray();
      return loads.length == 0 ? null : loads;
   }

   /// The latex colours of the condoms on her garter, in the order of [#loads].
   static int[] colors(BaseGirlEntity entity) {
      if (entity.playerOwned()) {
         int[] loads = com.goonercraft.genderfluid.GenderFluid.trophyLoads(entity);
         int[] all = com.goonercraft.genderfluid.GenderFluid.trophyColors(entity);
         return java.util.stream.IntStream.range(0, loads.length).filter(i -> loads[i] > 0).map(i -> all[i]).toArray();
      }

      if (!(entity instanceof AbstractGirlNpcEntity npc)) {
         return new int[0];
      }

      int[] loads = npc.trophyLoads();
      int[] all = npc.trophyColors();
      return java.util.stream.IntStream.range(0, loads.length).filter(i -> loads[i] > 0).map(i -> all[i]).toArray();
   }

   /// Draws her garter (if she has one) after the pass that drew her with `model`'s bones.
   static void render(GirlRenderer<?> renderer, GirlAnimationProcessor<?> model, PortGeoBuffer buffer) {
      BaseGirlEntity girl = renderer.renderEntity;
      int[] loads = girl == null ? null : loads(girl);
      if (loads == null) {
         return;
      }

      Thigh thigh = new Thigh(renderer.activeCustomPartBones);
      PortMatrixStack stack = GirlRenderer.MATRIX_STACK;
      for (PortBone bone : model.topLevelBones()) {
         if (!bone.getName().equals("steve") && thigh.top == null) {
            thigh.find(stack, bone);
         }
      }

      float partialTick = renderer.portState == null ? 0.0F : renderer.portState.portPartialTick;
      thigh.draw(buffer, girl, loads, partialTick);
   }

   /// The thigh as the pass left it: render-space vertices, hip and knee.
   private static final class Thigh {
      private final Set<String> customParts;
      float[] xyz = new float[3 * 512];
      int count;
      @Nullable
      Vector3f top;
      @Nullable
      Vector3f knee;

      Thigh(Set<String> customParts) {
         this.customParts = customParts;
      }

      /// Searches `legL` below this bone (with the bone's transform applied, like the pass).
      void find(PortMatrixStack stack, PortBone bone) {
         if (bone.isHidden) {
            return;
         }

         stack.push();
         try {
            applyBone(stack, bone);
            if ("legL".equals(bone.getName())) {
               this.top = origin(stack);
               stack.moveBackFromPivot(bone);
               this.record(stack, bone);
               return;
            }

            stack.moveBackFromPivot(bone);
            for (PortBone child : bone.childBones) {
               if (this.top != null) {
                  return;
               }

               this.find(stack, child);
            }
         } finally {
            stack.pop();
         }
      }

      /// Records the cubes of `legL` and everything under it that shapes the thigh (`curvesL`, the front and back bulges
      /// `fsideL`/`bsideL` under `kneeL`...) - not the leg below the knee (`shinL`, whose pivot is the knee) nor armor.
      private void record(PortMatrixStack stack, PortBone bone) {
         if (!this.customParts.contains(bone.getName())) {
            for (GeoCube cube : bone.childCubes) {
               this.recordCube(stack, cube);
            }
         }

         for (PortBone child : bone.childBones) {
            String name = child.getName();
            if (child.isHidden || name.startsWith("armor")) {
               continue;
            }

            stack.push();
            applyBone(stack, child);
            if ("shinL".equals(name)) {
               this.knee = origin(stack);
            } else {
               stack.moveBackFromPivot(child);
               this.record(stack, child);
            }

            stack.pop();
         }
      }

      private void recordCube(PortMatrixStack stack, GeoCube cube) {
         stack.push();
         stack.moveToPivot(cube);
         stack.rotate(cube);
         stack.moveBackFromPivot(cube);
         Matrix4f matrix = stack.getModelMatrix();
         Vector4f pos = new Vector4f();
         for (GeoQuad quad : cube.quads()) {
            if (quad != null) {
               for (GeoVertex vertex : quad.vertices()) {
                  matrix.transform(pos.set(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F));
                  if (this.count * 3 + 3 > this.xyz.length) {
                     this.xyz = Arrays.copyOf(this.xyz, this.xyz.length * 2);
                  }

                  this.xyz[this.count * 3] = pos.x();
                  this.xyz[this.count * 3 + 1] = pos.y();
                  this.xyz[this.count * 3 + 2] = pos.z();
                  this.count++;
               }
            }
         }

         stack.pop();
      }

      Vector3f get(int i, Vector3f into) {
         return into.set(this.xyz[i * 3], this.xyz[i * 3 + 1], this.xyz[i * 3 + 2]);
      }

      void draw(PortGeoBuffer buffer, BaseGirlEntity girl, int[] loads, float partialTick) {
         Vector3f top = this.top;
         if (top == null || this.count < 8) {

            return;
         }

         Vector3f p = new Vector3f();
         Vector3f axis;
         float length;
         if (this.knee != null && this.knee.distanceSquared(top) > 1.0E-10F) {
            axis = new Vector3f(this.knee).sub(top);
            length = axis.length();
            axis.div(length);
         } else {
            // no knee bone: from the hip through the middle of the thigh, as long as the thigh reaches
            axis = new Vector3f();
            for (int i = 0; i < this.count; i++) {
               axis.add(this.get(i, p));
            }

            axis.div(this.count).sub(top);
            if (axis.lengthSquared() < 1.0E-12F) {
               return;
            }

            axis.normalize();
            length = 0.0F;
            for (int i = 0; i < this.count; i++) {
               length = Math.max(length, this.get(i, p).sub(top).dot(axis));
            }
         }

         if (length < 1.0E-5F) {
            return;
         }

         // the thigh where the band sits, measured across (away from her middle) and front to back: an oval, wider than
         // deep - the band is a rounded box of those half-widths around their middle
         float at = AT * length;
         float half = 0.12F * length;
         Vector3f outward = new Vector3f(top.x(), 0.0F, top.z());
         outward.fma(-outward.dot(axis), axis);
         if (outward.lengthSquared() < 1.0E-10F) {
            outward.set(1.0F, 0.0F, 0.0F).fma(-axis.x(), axis);
         }

         outward.normalize();
         Vector3f around = new Vector3f(axis).cross(outward).normalize();
         float minA = Float.MAX_VALUE;
         float maxA = -Float.MAX_VALUE;
         float minB = Float.MAX_VALUE;
         float maxB = -Float.MAX_VALUE;
         int inSlice = 0;
         // its cross-section there: every face edge of the thigh's cubes that crosses that height, cut there (the vertices
         // are recorded face by face, 4 each), plus the vertices close to it
         Vector3f q = new Vector3f();
         List<float[]> slice = new ArrayList<>();
         for (int face = 0; face + 3 < this.count; face += 4) {
            for (int e = 0; e < 4; e++) {
               this.get(face + e, p).sub(top);
               this.get(face + (e + 1) % 4, q).sub(top);
               float d0 = p.dot(axis) - at;
               float d1 = q.dot(axis) - at;
               if (Math.abs(d0) <= half * 0.25F) {
                  q.set(p);
               } else if (d0 * d1 > 0.0F || Math.abs(d0 - d1) < 1.0E-9F) {
                  continue;
               } else {
                  q.sub(p).mul(d0 / (d0 - d1)).add(p);
               }

               minA = Math.min(minA, q.dot(outward));
               maxA = Math.max(maxA, q.dot(outward));
               minB = Math.min(minB, q.dot(around));
               maxB = Math.max(maxB, q.dot(around));
               slice.add(new float[]{q.dot(outward), q.dot(around)});
               inSlice++;
            }
         }

         if (inSlice < 4 || maxA - minA < 1.0E-5F || maxB - minB < 1.0E-5F) {
            return;
         }

         Vector3f centre = new Vector3f(top).fma(at, axis).fma(0.5F * (minA + maxA), outward).fma(0.5F * (minB + maxB), around);
         Oval thigh = new Oval(centre, axis, outward, around, 0.5F * (maxA - minA), 0.5F * (maxB - minB),
            profile(slice, 0.5F * (minA + maxA), 0.5F * (minB + maxB), Math.min(maxA - minA, maxB - minB) * 0.3F));

         // the size the condoms go by: how deep her thigh is (front to back)
         float radius = thigh.b();
         // the band: a hair outside the skin, a rounded strip a sixth of the thigh's length wide
         float margin = radius * 0.05F;
         float width = length * 0.16F;
         List<float[]> band = new ArrayList<>();
         for (float a : new float[]{-90.0F, -55.0F, -20.0F, 20.0F, 55.0F, 90.0F}) {
            float rad = a * Mth.DEG_TO_RAD;
            band.add(new float[]{0.5F * width * Mth.sin(rad), margin * (1.0F + 1.2F * Mth.cos(rad))});
         }

         // the condoms hang from its lower edge on the outer side of the thigh (away from her middle), side by side
         float time = girl.tickCount + partialTick;
         float walk = Mth.clamp(girl.walkAnimation.speed(partialTick), 0.0F, 1.0F);
         Vector3f down = new Vector3f(0.0F, -1.0F, 0.0F);
         List<List<float[]>> condoms = new ArrayList<>();
         List<List<float[]>> knots = new ArrayList<>();
         float spread = 30.0F * Mth.DEG_TO_RAD;
         for (int c = 0; c < loads.length; c++) {
            float angle = (c - (loads.length - 1) * 0.5F) * spread;
            Vector3f radial = new Vector3f(outward).mul(Mth.cos(angle)).fma(Mth.sin(angle), around);
            Vector3f attach = new Vector3f(centre).fma(thigh.extent(radial) + 2.0F * margin, radial).fma(0.5F * width, axis);
            // a pendulum: hangs toward gravity, a little away from the thigh, swinging more while she walks
            float swing = (0.08F + 0.35F * walk) * Mth.sin(time * (0.13F + 0.5F * walk) + c * 1.9F);
            float swingBack = (0.04F + 0.2F * walk) * Mth.sin(time * (0.11F + 0.45F * walk) + c * 2.7F + 1.0F);
            Vector3f hang = new Vector3f(down).fma(0.3F, radial).fma(swing, around).fma(swingBack, radial).normalize();
            condoms.add(condom(attach, hang, thigh, radius, Math.min(loads[c], CondomItem.WORN_OUT)));
            // the knot that ties it to the band
            float knotR = radius * 0.09F;
            List<float[]> knot = new ArrayList<>();
            for (float a : new float[]{-90.0F, -45.0F, 0.0F, 45.0F, 90.0F}) {
               float rad = a * Mth.DEG_TO_RAD;
               ring(knot, new Vector3f(attach).fma(knotR * Mth.sin(rad), hang), hang, knotR * 0.5F + knotR * 0.8F * Mth.cos(rad), 0.0F);
            }

            knots.add(knot);
         }

         buffer.begin(PortGeoBuffer.QUADS);
         buffer.bindTexture(LAYER);
         // deep pink satin band (shows on skin and dark legwear), knots of the green latex
         thigh.band(buffer, band, 0.72F, 0.14F, 0.34F);
         int[] colors = colors(girl);
         for (int c = 0; c < knots.size(); c++) {   // each knot in its condom's latex, a little darker (tied tight)
            int rgb = CondomItem.shown(c < colors.length ? colors[c] : 0x52D66B);
            tube(buffer, knots.get(c), (rgb >> 16 & 255) / 255.0F * 0.75F, (rgb >> 8 & 255) / 255.0F * 0.75F, (rgb & 255) / 255.0F * 0.75F);
         }

         buffer.draw();
         for (int c = 0; c < condoms.size(); c++) {
            // each in its own colour; its cum lies at the bottom and sloshes as it swings (fuller with more loads)
            float slosh = (0.15F + 0.6F * walk) * Mth.sin(time * (0.21F + 0.4F * walk) + c * 2.3F);
            latex(buffer, condoms.get(c), c < colors.length ? colors[c] : 0x52D66B, table(FILL, Math.min(loads[c], CondomItem.WORN_OUT)), slosh);
         }
      }
   }

   /// A cross-section of the thigh: a rounded box (superellipse) of half-widths `a` (across) and `b` (front to back).
   /// Bins of the strap's profile around the thigh.
   private static final int PROFILE_BINS = 48;

   /// Her thigh's cross-section as radii around its middle (`PROFILE_BINS` directions): the farthest cut point in each
   /// direction, gaps filled between neighbours, smoothed - so the strap follows her shape (flat inside, round outside,
   /// the bulge of her butt...) instead of a box. Null when there are too few points.
   @Nullable
   private static float[] profile(List<float[]> slice, float ca, float cb, float floor) {
      if (slice.size() < 6) {
         return null;
      }

      float[] r = new float[PROFILE_BINS];
      boolean[] set = new boolean[PROFILE_BINS];
      for (float[] point : slice) {
         float da = point[0] - ca;
         float db = point[1] - cb;
         int bin = Math.floorMod(Math.round((float)Math.atan2(db, da) / Mth.TWO_PI * PROFILE_BINS), PROFILE_BINS);
         float d = (float)Math.sqrt(da * da + db * db);
         if (!set[bin] || d > r[bin]) {
            r[bin] = d;
            set[bin] = true;
         }
      }

      for (int i = 0; i < PROFILE_BINS; i++) {   // empty directions: between the nearest set ones
         if (set[i]) {
            continue;
         }

         int before = 1;
         while (before < PROFILE_BINS && !set[Math.floorMod(i - before, PROFILE_BINS)]) {
            before++;
         }

         int after = 1;
         while (after < PROFILE_BINS && !set[(i + after) % PROFILE_BINS]) {
            after++;
         }

         if (before >= PROFILE_BINS) {
            return null;
         }

         float a = r[Math.floorMod(i - before, PROFILE_BINS)];
         float b = r[(i + after) % PROFILE_BINS];
         r[i] = Mth.lerp(before / (float)(before + after), a, b);
      }

      for (int pass = 0; pass < 2; pass++) {   // no corners poking out of the strap
         float[] smooth = new float[PROFILE_BINS];
         for (int i = 0; i < PROFILE_BINS; i++) {
            smooth[i] = Math.max(r[i], 0.25F * r[Math.floorMod(i - 1, PROFILE_BINS)] + 0.5F * r[i] + 0.25F * r[(i + 1) % PROFILE_BINS]);
         }

         r = smooth;
      }

      for (int i = 0; i < PROFILE_BINS; i++) {
         r[i] = Math.max(r[i], floor);
      }

      return r;
   }

   private record Oval(Vector3f centre, Vector3f axis, Vector3f outward, Vector3f around, float a, float b, @Nullable float[] profile) {
      private static final float ROUND = 4.0F;

      /// Its radius toward this direction (perpendicular to the axis): from her measured profile, else a rounded box.
      float extent(Vector3f dir) {
         if (this.profile != null) {
            float t = (float)Math.atan2(dir.dot(this.around), dir.dot(this.outward)) / Mth.TWO_PI * PROFILE_BINS;
            int i = Mth.floor(t);
            float f = t - i;
            return Mth.lerp(f, this.profile[Math.floorMod(i, PROFILE_BINS)], this.profile[Math.floorMod(i + 1, PROFILE_BINS)]);
         }

         float c = Math.abs(dir.dot(this.outward));
         float s = Math.abs(dir.dot(this.around));
         double k = Math.pow(c / this.a, ROUND) + Math.pow(s / this.b, ROUND);
         return k < 1.0E-12 ? Math.max(this.a, this.b) : (float)Math.pow(k, -1.0 / ROUND);
      }

      /// An opaque band around it: profile = (offset along the axis, distance outside the skin) per ring.
      void band(PortGeoBuffer buffer, List<float[]> profile, float r, float g, float b) {
         int sides = BAND_SIDES * 2;
         int count = profile.size();
         Vector3f[][] pos = new Vector3f[count][sides + 1];
         Vector3f[] radial = new Vector3f[sides + 1];
         float[] extent = new float[sides + 1];
         for (int k = 0; k <= sides; k++) {
            float angle = k * Mth.TWO_PI / sides;
            radial[k] = new Vector3f(this.outward).mul(Mth.cos(angle)).fma(Mth.sin(angle), this.around);
            extent[k] = this.extent(radial[k]);
         }

         for (int i = 0; i < count; i++) {
            for (int k = 0; k <= sides; k++) {
               pos[i][k] = new Vector3f(this.centre).fma(profile.get(i)[0], this.axis).fma(extent[k] + profile.get(i)[1], radial[k]);
            }
         }

         Vector3f normal = new Vector3f();
         for (int i = 0; i + 1 < count; i++) {
            for (int k = 0; k < sides; k++) {
               Vector3f[] quad = {pos[i][k], pos[i][k + 1], pos[i + 1][k + 1], pos[i + 1][k]};
               for (int corner = 0; corner < 4; corner++) {
                  int ring = corner >= 2 ? i + 1 : i;
                  int side = corner == 1 || corner == 2 ? k + 1 : k;
                  // rounded edges: the normal tips along the axis toward the band's edges
                  float tilt = profile.get(ring)[0] / Math.max(1.0E-6F, Math.abs(profile.get(0)[0]));
                  normal.set(radial[side]).fma(tilt * 0.8F, this.axis).normalize();
                  float shade = 0.8F + 0.35F * Math.max(0.0F, normal.y());
                  vertex(buffer, quad[corner], normal, corner, Math.min(1.0F, r * shade), Math.min(1.0F, g * shade), Math.min(1.0F, b * shade), 1.0F);
               }
            }
         }
      }
   }

   /// Like [GirlRenderer#renderRecursively] up to the pivot: translate, to the pivot, rotate, scale.
   private static void applyBone(PortMatrixStack stack, PortBone bone) {
      stack.translate(bone);
      stack.moveToPivot(bone);
      stack.rotate(bone);
      stack.scale(bone);
   }

   private static Vector3f origin(PortMatrixStack stack) {
      Vector4f origin = stack.getModelMatrix().transform(new Vector4f(0.0F, 0.0F, 0.0F, 1.0F));
      return new Vector3f(origin.x(), origin.y(), origin.z());
   }

   /// A used condom hanging from `attach` along `hang`: a narrow tied-off neck, then the reservoir end - longer and
   /// rounder with more loads, white from the bottom up as far as the loads reach ([#FILL]: 1 just the tip, 4 up to
   /// its middle). Rings are kept out of the thigh.
   private static List<float[]> condom(Vector3f attach, Vector3f hang, Oval thigh, float thighR, int fills) {
      float len = table(LENGTH, fills) * thighR;
      float bulbR = table(RADIUS, fills) * thighR;
      float neckR = thighR * 0.06F;
      float fill = table(FILL, fills);
      List<float[]> rings = new ArrayList<>();
      Vector3f pos = new Vector3f();
      Vector3f away = new Vector3f();
      int count = 14;
      for (int i = 0; i <= count; i++) {
         float u = i / (float)count;
         pos.set(attach).fma(len * u, hang);
         // the neck widens into a teardrop, widest a third from the bottom and rounded off at the end
         float body = (float)Math.sqrt(Math.max(0.0, 1.0 - Math.pow((u - 0.68F) / 0.32F, 2.0)));
         float w = Mth.clamp((u - 0.15F) / 0.4F, 0.0F, 1.0F);
         w = w * w * (3.0F - 2.0F * w);
         float radius = u >= 0.68F ? Math.max(bulbR * body, neckR * 0.3F) : Mth.lerp(w, neckR, bulbR);
         // out of the thigh: at least its own radius outside the skin
         away.set(pos).sub(thigh.centre());
         away.fma(-away.dot(thigh.axis()), thigh.axis());
         float distance = away.length();
         float need = distance < 1.0E-6F ? 0.0F : thigh.extent(new Vector3f(away).div(distance)) * 1.03F + radius;
         if (distance < need && distance > 1.0E-6F) {
            pos.fma((need - distance) / distance, away);
         }

         ring(rings, pos, hang, radius, Mth.clamp((u - (1.0F - fill)) / 0.06F, 0.0F, 1.0F));
      }

      return rings;
   }

   private static float table(float[] table, float loads) {
      float at = Mth.clamp(loads, 0.0F, table.length - 1);
      int i = Math.min((int)at, table.length - 2);
      return Mth.lerp(at - i, table[i], table[i + 1]);
   }

   /// A ring: centre, radius, cum behind it (0..1), the direction it faces.
   private static void ring(List<float[]> rings, Vector3f centre, Vector3f dir, float radius, float cum) {
      rings.add(new float[]{centre.x(), centre.y(), centre.z(), radius, cum, dir.x(), dir.y(), dir.z()});
   }

   /// The vertices and normals around every ring; the ring frames are carried along without twisting.
   private static void frames(List<float[]> rings, int sides, Vector3f[][] pos, Vector3f[][] normal) {
      int count = rings.size();
      Vector3f u = null;
      for (int i = 0; i < count; i++) {
         float[] ring = rings.get(i);
         Vector3f axis = new Vector3f(ring[5], ring[6], ring[7]).normalize();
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
            pos[i][k] = new Vector3f(ring[0], ring[1], ring[2]).fma(ring[3], radial);
            normal[i][k] = new Vector3f(radial).fma(-slope, axis).normalize();
         }
      }
   }

   /// An opaque tube through the rings, with a soft sheen on the faces turned up (inside an open buffer).
   private static void tube(PortGeoBuffer buffer, List<float[]> rings, float r, float g, float b) {
      int count = rings.size();
      int sides = BAND_SIDES;
      Vector3f[][] pos = new Vector3f[count][sides + 1];
      Vector3f[][] normal = new Vector3f[count][sides + 1];
      frames(rings, sides, pos, normal);
      for (int i = 0; i + 1 < count; i++) {
         for (int k = 0; k < sides; k++) {
            Vector3f[] quad = {pos[i][k], pos[i][k + 1], pos[i + 1][k + 1], pos[i + 1][k]};
            Vector3f[] quadNormal = {normal[i][k], normal[i][k + 1], normal[i + 1][k + 1], normal[i + 1][k]};
            for (int corner = 0; corner < 4; corner++) {
               float shade = 0.8F + 0.35F * Math.max(0.0F, quadNormal[corner].y());
               vertex(buffer, quad[corner], quadNormal[corner], corner, Math.min(1.0F, r * shade), Math.min(1.0F, g * shade), Math.min(1.0F, b * shade), 1.0F);
            }
         }
      }
   }

   /// The condom's latex (as [GirlRenderer#renderCondom] draws it): only the faces turned to the camera (at the pose's
   /// origin), translucent green and more opaque at the grazing edges, white where the cum is.
   /// One condom: its latex (colour `rgb`, [CondomItem#RAINBOW]: the flag's stripes along it) and the cum in it - a liquid: it fills the lowest `fill` of the condom
   /// (whatever way it hangs), its surface level and tilting with `slosh` (-1..1) as the condom swings.
   private static void latex(PortGeoBuffer buffer, List<float[]> rings, int rgb, float fill, float slosh) {
      float lr = (rgb >> 16 & 255) / 255.0F;
      float lg = (rgb >> 8 & 255) / 255.0F;
      float lb = (rgb & 255) / 255.0F;
      int count = rings.size();
      int sides = LATEX_SIDES;
      Vector3f[][] pos = new Vector3f[count][sides + 1];
      Vector3f[][] normal = new Vector3f[count][sides + 1];
      frames(rings, sides, pos, normal);
      float minY = Float.MAX_VALUE;
      float maxY = -Float.MAX_VALUE;
      Vector3f middle = new Vector3f();
      for (Vector3f[] ring : pos) {
         for (Vector3f v : ring) {
            minY = Math.min(minY, v.y());
            maxY = Math.max(maxY, v.y());
            middle.add(v);
         }
      }

      middle.div(count * (sides + 1));
      float height = Math.max(1.0E-5F, maxY - minY);
      float level = minY + fill * height * 0.85F;
      float soft = height * 0.05F;
      // the surface tilts toward one side of the swing (in the plane across the condom)
      Vector3f tiltDir = new Vector3f(rings.get(count - 1)[5], 0.0F, rings.get(count - 1)[7]);
      if (tiltDir.lengthSquared() < 1.0E-8F) {
         tiltDir.set(1.0F, 0.0F, 0.0F);
      }

      tiltDir.normalize();
      float tilt = slosh * 0.5F;
      PoseStack.Pose pose = buffer.poseStack().last();
      Vector3f view = new Vector3f();
      Vector3f faceNormal = new Vector3f();
      buffer.begin(PortGeoBuffer.QUADS);
      buffer.bindTexture(LAYER);
      for (int i = 0; i + 1 < count; i++) {
         for (int k = 0; k < sides; k++) {
            Vector3f[] quad = {pos[i][k], pos[i][k + 1], pos[i + 1][k + 1], pos[i + 1][k]};
            Vector3f[] quadNormal = {normal[i][k], normal[i][k + 1], normal[i + 1][k + 1], normal[i + 1][k]};
            view.set(quad[0]).add(quad[1]).add(quad[2]).add(quad[3]).div(4.0F);
            faceNormal.set(quadNormal[0]).add(quadNormal[1]).add(quadNormal[2]).add(quadNormal[3]);
            pose.pose().transformPosition(view);
            pose.normal().transform(faceNormal);
            if (faceNormal.dot(view) > 0.0F) {
               continue;
            }

            for (int corner = 0; corner < 4; corner++) {
               view.set(quad[corner]);
               pose.pose().transformPosition(view);
               faceNormal.set(quadNormal[corner]);
               pose.normal().transform(faceNormal).normalize();
               float facing = view.lengthSquared() < 1.0E-12F ? 1.0F : Math.abs(faceNormal.dot(view.normalize()));
               float edge = (1.0F - facing) * (1.0F - facing);
               float shade = 0.85F + 0.15F * Math.max(0.0F, quadNormal[corner].y());
               // under the liquid's surface (level, tilted by the slosh) it shows white
               float surface = level + tilt * new Vector3f(quad[corner]).sub(middle).dot(tiltDir);
               float cum = fill <= 0.0F ? 0.0F : Mth.clamp((surface - quad[corner].y()) / soft, 0.0F, 1.0F);
               if (rgb == CondomItem.RAINBOW) {   // the flag's stripes running along it
                  int stripe = CondomItem.stripe(k, sides);
                  lr = (stripe >> 16 & 255) / 255.0F;
                  lg = (stripe >> 8 & 255) / 255.0F;
                  lb = (stripe & 255) / 255.0F;
               }

               float r = Mth.lerp(cum, lr * shade, 0.95F);
               float g = Mth.lerp(cum, lg * shade, 0.96F);
               float b = Mth.lerp(cum, lb * shade, 0.86F);
               float alpha = Mth.lerp(cum, 0.24F + edge * 0.55F, 0.86F);
               vertex(buffer, quad[corner], quadNormal[corner], corner, r, g, b, alpha);
            }
         }
      }

      buffer.draw();
   }

   private static void vertex(PortGeoBuffer buffer, Vector3f pos, Vector3f normal, int corner, float r, float g, float b, float a) {
      buffer.pos(pos.x(), pos.y(), pos.z())
         .tex(corner == 1 || corner == 2 ? 1.0 : 0.0, corner >= 2 ? 1.0 : 0.0)
         .color(r, g, b, a)
         .normal(normal.x(), normal.y(), normal.z())
         .endVertex();
   }
}
