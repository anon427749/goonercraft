package com.goonercraft.client.renderer;

import com.goonercraft.client.renderer.AmalythVfx.Draw;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/// CLIENT: effects ported from pixelfx (refs/pixelfx, https://github.com/patch-gg/pixelfx, MIT, Copyright (c) 2026
/// Patch and Hugo Duprez, see `tools/workbench/vfx/PIXELFX_LICENSE.txt`) into the world as voxels: the same recipes,
/// beats, launch speeds and cooling curves, moved from a flat picture into 3D. pixelfx's look comes from its colour
/// ramps (8 steps, hot first, every particle cooling down them with its age) and layered recipes (a flash star on the
/// floor, shock fronts, rocks that bounce, dust columns, flame puffs that burn out into smoke); both are kept here.
/// Sizes: model pixels (16 to the block); pixelfx pixels are taken as 1/16 block x [#K].
/// Every place is a closed form of the effect's age (pixelfx `fly`, a [#hop] for bouncing rocks), so nothing is
/// simulated frame by frame.
public final class PixelFx {
   /// pixelfx pixels to blocks.
   static final float K = 0.045F;

   /// Ramps, hot first (index 0 white hot, the last the coolest).
   public static final float[][] VOIDFIRE = ramp("ffffff", "ffe6fb", "ffb4ef", "ff6ee2", "ff3cdc", "c21fa8", "8a1a7a", "4a1050", "1e0828");
   public static final float[][] FIRE = ramp("ffffff", "fff3a6", "ffe26b", "ffc23d", "ff8a2a", "f2561d", "c9281f", "8a1f17", "4a1712");
   public static final float[][] ARCANE = ramp("ffffff", "ecc8ff", "c684ff", "9a48ec", "6b2cc0", "481c88", "2b1252", "140a26");
   public static final float[][] STAR = ramp("ffffff", "fff6c8", "ffe36e", "f5c030", "d88a1c", "8a4a12", "3a1e0c");
   /// End stone: light, body, shade, lip, dust.
   static final float[] STONE_LIGHT = rgb("f2eec0"), STONE_BODY = rgb("dcd79e"), STONE_SHADE = rgb("aaa46c"), STONE_LIP = rgb("858050");
   static final float[] DUST = rgb("cfc9a0"), DUST_LIT = rgb("ece8c8"), SMOKE = rgb("3a2a48"), SOOT = rgb("201a24");

   private PixelFx() {
   }

   static float[] rgb(String hex) {
      int c = Integer.parseInt(hex, 16);
      return new float[]{(c >> 16 & 255) / 255.0F, (c >> 8 & 255) / 255.0F, (c & 255) / 255.0F};
   }

   static float[][] ramp(String... hex) {
      float[][] r = new float[hex.length][];
      for (int i = 0; i < hex.length; i++) {
         r[i] = rgb(hex[i]);
      }
      return r;
   }

   /// A ramp's colour at heat `h` (1 hot, 0 cold).
   static float[] at(float[][] ramp, float h) {
      int i = Mth.clamp(Math.round((1.0F - Mth.clamp(h, 0.0F, 1.0F)) * (ramp.length - 1)), 0, ramp.length - 1);
      return ramp[i];
   }

   /// A ramp built round one colour (a telegraph's): white, lighter, it, darker, near black.
   public static float[][] around(int colour) {
      float[] c = {(colour >> 16 & 255) / 255.0F, (colour >> 8 & 255) / 255.0F, (colour & 255) / 255.0F};
      if (c[0] > 0.8F && c[2] < 0.5F) {
         return FIRE;   // the meteors' orange
      }
      if (c[2] > 0.6F && c[0] > 0.6F) {
         return VOIDFIRE;
      }
      return new float[][]{{1, 1, 1}, AmalythVfx.mix(c, new float[]{1, 1, 1}, 0.7F), AmalythVfx.mix(c, new float[]{1, 1, 1}, 0.4F), c,
         AmalythVfx.mix(c, new float[]{0, 0, 0}, 0.3F), AmalythVfx.mix(c, new float[]{0, 0, 0}, 0.55F), AmalythVfx.mix(c, new float[]{0, 0, 0}, 0.8F)};
   }

   // ---- closed forms ----

   /// pixelfx `fly` in blocks: v in blocks/s, gravity g, drag.
   static float[] fly(float vx, float vy, float vz, float t, float g, float drag) {
      return AmalythVfx.fly(vx, vy, vz, t, g, drag);
   }

   /// A rock thrown from the floor: flies, lands, hops once with `bounce` of its speed, then rests. {x, y, z}, y >= 0.
   static float[] hop(float vx, float vy, float vz, float t, float g, float drag, float bounce) {
      float land = landing(vx, vy, vz, g, drag);
      if (t < land) {
         return fly(vx, vy, vz, t, g, drag);
      }
      float[] at = fly(vx, vy, vz, land, g, drag);
      float[] before = fly(vx, vy, vz, land - 0.01F, g, drag);
      float ux = (at[0] - before[0]) / 0.01F * bounce, uy = -(at[1] - before[1]) / 0.01F * bounce, uz = (at[2] - before[2]) / 0.01F * bounce;
      float land2 = landing(ux, uy, uz, g, drag);
      float[] p = fly(ux, uy, uz, Math.min(t - land, land2), g, drag);
      return new float[]{at[0] + p[0], Math.max(0.0F, p[1]), at[2] + p[2]};
   }

   /// When something launched upwards from y = 0 comes back down (s).
   static float landing(float vx, float vy, float vz, float g, float drag) {
      if (vy <= 0.0F) {
         return 0.0F;
      }
      float lo = 0.01F, hi = 0.05F;
      while (fly(vx, vy, vz, hi, g, drag)[1] > 0.0F && hi < 8.0F) {
         lo = hi;
         hi *= 1.6F;
      }
      for (int i = 0; i < 16; i++) {
         float mid = (lo + hi) / 2.0F;
         if (fly(vx, vy, vz, mid, g, drag)[1] > 0.0F) {
            lo = mid;
         } else {
            hi = mid;
         }
      }
      return hi;
   }

   static float h(int seed, int i) {
      return AmalythVfx.hash(seed, i);
   }

   static float r(int seed, int i, float a, float b) {
      return AmalythVfx.range(seed, i, a, b);
   }

   static float clamp(float x) {
      return AmalythVfx.clamp(x);
   }

   static float smooth(float a, float b, float x) {
      return AmalythVfx.smooth(a, b, x);
   }

   static float outCubic(float t) {
      t = clamp(t);
      float u = 1 - t;
      return 1 - u * u * u;
   }

   static float outBack(float t) {
      float c = 1.70158F, u = t - 1;
      return 1 + (c + 1) * u * u * u + c * u * u;
   }

   // ---- melee / claw-swipe ----

   /// pixelfx claw-swipe: three claw marks rake down one after another (0.04 s apart), each a lens that tears open fast
   /// (outExpo over 0.05 s), white hot, cooling through the ramp over 0.42 s, then closing up from both ends and leaving a
   /// dotted scar; hot flecks thrown along the rake, motes and drips off it, a glint at the claw tip. In front of her on
   /// a plane tilted across her body; `heavy`: wider marks, a burst at the end. `side` 1 / -1: which way they rake.
   static void clawSwipe(Draw d, Vec3 c, float[] f, float age, int seed, boolean heavy, float side, float[][] pal) {
      float rake = 0.05F, stagger = 0.04F, close0 = 0.16F, close = 0.3F;
      float radius = heavy ? 2.1F : 1.6F;
      float span = (heavy ? 1.9F : 1.6F);
      for (int m = 0; m < 3; m++) {
         float u = age - m * stagger;
         if (u < 0) {
            continue;
         }
         float rr = radius + m * 0.18F;
         float width = (heavy ? 0.32F : 0.24F) - m * 0.03F;
         float head = span * AmalythVfx.outExpo(clamp(u / rake));
         float shut = smooth(close0, close0 + close, u);
         float lo = span / 2 * shut, hi = Math.min(head, span - span / 2 * shut);
         float heat = clamp(1 - u / 0.42F);
         float drop = 0.35F * m;
         for (float s = lo; s < hi; s += 0.035F) {
            float v = s / span;
            float w = width * (float)Math.pow(Math.sin(Math.PI * v), 1.15) * (1 - 0.55F * shut);
            if (w < 0.02F) {
               continue;
            }
            Vec3 p = arc(c, f, rr, side * (v - 0.5F) * 2.2F, 0.9F - v * 1.2F - drop, side);
            int rows = Math.max(1, (int)(w / 0.04F));
            for (int k = 0; k < rows; k++) {
               float off = rows == 1 ? 0 : (k / (float)(rows - 1)) * 2 - 1;
               float ci = (1 - heat) * 0.65F + Math.abs(off) * 0.2F + (head < span ? (span - s) / span * 0.06F : 0);
               d.dot(p.x, p.y + off * w * 0.5, p.z, 0.7F, at(pal, 1 - ci), k == rows / 2 && ((int)(s * 40)) % 3 == 0, 1.0F);
            }
         }
         float scar = 0.8F * (1 - clamp((u - close0 - close * 0.5F) / 0.4F));
         if (shut > 0.05F && scar > 0) {
            for (float s = 0.04F * span; s < span; s += 0.09F) {
               if (s > lo && s < hi) {
                  continue;
               }
               Vec3 p = arc(c, f, rr, side * (s / span - 0.5F) * 2.2F, 0.9F - s / span * 1.2F - drop, side);
               d.dot(p.x, p.y, p.z, 0.5F, pal[pal.length - 3], false, scar);
            }
         }
         Vec3 end = arc(c, f, rr, side * (head / span - 0.5F) * 2.2F, 0.9F - head / span * 1.2F - drop, side);
         float g = u - rake * 0.4F;
         if (g > 0 && g < 0.16F) {   // the tip glints as it tears in
            float s = 5 * outBack(Math.min(1, g / 0.04F)) * (1 - g / 0.16F);
            for (int[] o : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
               d.dot(end.x + o[0] * s * 0.012, end.y + o[1] * s * 0.012, end.z, s * 0.25F, o[0] == 0 && o[1] == 0 ? pal[0] : pal[2], o[0] == 0 && o[1] == 0);
            }
         }
         if (u > rake * 0.7F) {   // hot flecks thrown on along the rake, falling
            float t = u - rake * 0.7F;
            for (int i = 0; i < 7; i++) {
               float sp = r(seed + m, i, 2.4F, 5.8F), a = r(seed + m, i + 7, -0.5F, 0.5F);
               float[] p = fly(f[2] * side * sp * Mth.cos(a), -sp * Mth.sin(a) * 0.6F + 0.6F, f[3] * side * sp * Mth.cos(a), t, 9.0F, 2.0F);
               float life = r(seed + m, i + 14, 0.12F, 0.32F);
               if (t < life) {
                  d.dot(end.x + p[0], end.y + p[1], end.z + p[2], 0.6F, at(pal, 1 - t / life * 0.7F), true);
               }
            }
            for (int i = 0; i < 2; i++) {   // drips running off the wound
               float s = span * r(seed + m, i + 30, 0.35F, 0.75F);
               Vec3 p = arc(c, f, rr - 0.05F, side * (s / span - 0.5F) * 2.2F, 0.9F - s / span * 1.2F - drop, side);
               float fall = 0.55F * 9.8F * t * t / 2 * 0.3F;
               if (t < 1.2F) {
                  d.dot(p.x, p.y - fall, p.z, 0.55F, pal[4], false, 1 - t / 1.2F);
               }
            }
         }
      }
   }

   /// A point on a claw mark: round her front at `radius`, `across` (radians to her right), `up` blocks.
   static Vec3 arc(Vec3 c, float[] f, float radius, float across, float up, float side) {
      float x = Mth.sin(across), z = Mth.cos(across);
      return c.add(f[2] * x * radius + f[0] * z * radius * 0.55, up, f[3] * x * radius + f[1] * z * radius * 0.55);
   }

   // ---- fire / fire-breath ----

   /// pixelfx fire-breath along `dir` from `mouth`: puffs blown out that slow, swell, rise and cool (the heart of the
   /// stream stays hot longer than its edges), many burning out into rolling smoke; white-hot tongues fluttering at the
   /// lips; bright streaks racing out; sparks flung ahead and falling; embers lifting off the far end. `on` scales it
   /// in and out, `length` blocks.
   static void fireBreath(Draw d, Vec3 mouth, Vec3 dir, float length, float age, float on, int seed, float[][] pal) {
      Vec3 side = dir.cross(new Vec3(0, 1, 0)).normalize();
      Vec3 up = side.cross(dir).normalize();
      float spread = 0.3F, speed = length / 0.62F;
      float roar = 0.85F + 0.15F * Mth.sin(age * 19.0F + seed);
      int n = 320;
      for (int i = 0; i < n; i++) {     // the cone
         float e = r(seed, i, -1, 1), e2 = r(seed, i + n, -1, 1);
         float fl = r(seed, i + 2 * n, 0.42F, 0.8F) * (1 - 0.3F * Math.abs(e));
         boolean sm = h(seed, i + 3 * n) < 0.2F + 0.4F * Math.abs(e);
         float sl = r(seed, i + 4 * n, 0.5F, 0.85F);
         float life = fl + (sm ? sl : 0);
         float age0 = (age + h(seed, i + 5 * n) * life) % life;      // looped: each puff born again and again
         if (age - age0 < 0 || age0 > age) {
            continue;
         }
         float sp = speed * r(seed, i + 6 * n, 0.75F, 1.1F) * roar;
         float ta = Math.min(age0, fl);
         float[] q = fly(sp, 0, 0, ta, 0, 2.4F);              // along the stream, slowing
         double along = q[0] * 0.8, rise = 1.6 * ta * ta * 0.5;
         double cross = e * along * spread, cross2 = e2 * along * spread * 0.7;
         Vec3 p = mouth.add(dir.scale(along)).add(side.scale(cross)).add(up.scale(cross2 + rise));
         if (age0 < fl) {
            float u = age0 / fl, edge = Math.abs(e);
            float heat = Math.min(0.999F, (float)Math.pow(u, 1.5) * (0.85F + 0.2F * edge) + 0.3F * edge * edge);
            float size = r(seed, i + 7 * n, 3.0F, 5.2F) * (0.75F + 1.6F * u) * 0.55F * on;
            d.dot(p.x, p.y, p.z, size, at(pal, 1 - heat), heat < 0.3F, 0.95F);
         } else if (sm && age0 - fl < sl) {
            float k = 1 - (age0 - fl) / sl;
            double sa = age0 - fl;
            d.dot(p.x, p.y + sa * 0.7, p.z, r(seed, i + 8 * n, 3.0F, 5.0F) * 0.7F * on, SMOKE, false, 0.55F * k);
         }
      }
      for (int i = 0; i < 70; i++) {   // the roar: bright streaks racing out through the heart of the cone
         float e = r(seed + 1, i, -0.6F, 0.6F), life = r(seed + 1, i + 70, 0.12F, 0.26F);
         float a = (age + h(seed + 1, i + 140) * life) % life;
         float v = r(seed + 1, i + 210, 1.1F, 1.6F) * speed;
         float[] q = fly(v, 0, 0, a, 0, 2.0F);
         float k = 1 - a / life;
         for (int j = 0; j < 4; j++) {
            double along = q[0] - j * 0.09;
            if (along < 0) {
               break;
            }
            Vec3 p = mouth.add(dir.scale(along)).add(side.scale(e * along * spread));
            d.dot(p.x, p.y, p.z, 0.45F * on, j == 0 ? (k > 0.5F ? pal[0] : pal[1]) : (k > 0.5F ? pal[2] : pal[3]), false);
         }
      }
      for (int i = 0; i < 40; i++) {   // sparks flung out ahead and falling
         float life = r(seed + 2, i, 0.25F, 0.55F), a = (age + h(seed + 2, i + 40) * life) % life;
         float d0 = r(seed + 2, i + 80, 0.2F, length * 0.55F), e = r(seed + 2, i + 120, -1, 1), v = r(seed + 2, i + 160, 3.0F, 6.0F);
         float[] q = fly(v, 0.8F, 0, a, 0, 2.0F);
         Vec3 p = mouth.add(dir.scale(d0 + q[0] * 0.6)).add(side.scale(e * d0 * spread * 1.8 + e * q[0] * 0.3)).add(0, -4.0 * a * a, 0);
         d.dot(p.x, p.y, p.z, 0.5F * on, at(pal, 0.9F - a / life * 0.6F), true);
      }
      for (int i = 0; i < 18; i++) {   // embers lifting off the far end, swaying
         float life = r(seed + 3, i, 0.8F, 1.4F), a = (age + h(seed + 3, i + 18) * life) % life;
         Vec3 base = mouth.add(dir.scale(length * r(seed + 3, i + 36, 0.55F, 1.0F))).add(side.scale(r(seed + 3, i + 54, -1, 1) * length * 0.2));
         double sway = 0.2 * (Mth.sin(a * 2.3F + i) - Mth.sin(i));
         d.dot(base.x + side.x * sway, base.y + a * r(seed + 3, i + 72, 0.6F, 1.3F), base.z + side.z * sway,
            (h(seed + 3, i + 90) < 0.2F ? 0.9F : 0.5F) * on, at(pal, 0.7F - a / life * 0.5F), true, 1 - a / life);
      }
      for (int j = 0; j < 4; j++) {    // the jet at the lips: white hot tongues fluttering as she roars
         float len = new float[]{1.9F, 1.45F, 1.35F, 0.9F}[j] * roar * (0.85F + 0.2F * Mth.sin(age * 31 + j * 2.1F));
         float tilt = new float[]{0, -0.08F, 0.08F, 0}[j];
         for (float s = 0; s < len; s += 0.06F) {
            float w = (1 - s / len) * 0.12F;
            Vec3 p = mouth.add(dir.scale(s)).add(side.scale(tilt * s * 3)).add(up.scale(Mth.sin(s * 6 + age * 20 + j) * 0.03));
            d.dot(p.x, p.y, p.z, (0.9F + w * 10) * on, at(pal, 1 - s / len * 0.45F), false);
         }
      }
      d.dot(mouth.x, mouth.y, mouth.z, 9.0F * roar * on, pal[1], true, 0.45F);
   }

   // ---- impacts / ground-slam ----

   /// pixelfx ground-slam at `c` (on the floor), `reach` blocks: a flat half-star flash along the floor, shock fronts
   /// rolling out (hot colours cooling to dust), sparks low and high, cracks glowing out from the dent with embers in
   /// them, rocks erupting and hopping, a fan of grit, a dust column shooting up and spreading with a bank at its foot,
   /// fine dust settling out of it.
   static void groundSlam(Draw d, Vec3 c, float reach, float t, int seed, float[][] pal) {
      groundSlam(d, c, reach, t, seed, pal, false);
   }

   /// `lite`: one of many along a lane, no dust column, a third of the rocks and grit, no cracks.
   static void groundSlam(Draw d, Vec3 c, float reach, float t, int seed, float[][] pal, boolean lite) {
      float wave = 0.6F, dur = 2.6F;
      float fade = 1 - smooth(dur - 0.9F, dur - 0.15F, t);
      float heat = (float)Math.pow(clamp(1 - t / 0.8F), 1.4);
      double y0 = c.y + 0.02;
      // the dent: a glowing dish while hot, soot after
      for (int i = 0; i < 40; i++) {
         float a = h(seed, i) * Mth.TWO_PI, rr = (float)Math.sqrt(h(seed, i + 40)) * 0.75F;
         d.dot(c.x + Mth.cos(a) * rr, y0, c.z + Mth.sin(a) * rr, 1.4F, heat > 0.5F ? pal[2] : heat > 0.2F ? pal[3] : SOOT, false, fade);
      }
      // cracks: jagged walks out from the dent, hot near it, embers flickering in them
      for (int k = 0; k < (lite ? 0 : 10); k++) {
         float a0 = k / 10.0F * Mth.TWO_PI + h(seed + 5, k) * 0.5F, len = r(seed + 5, k + 10, 22, 58) * K;
         float grow = len * outCubic(clamp((t - h(seed + 5, k + 20) * 0.06F) / 0.1F));
         double x = c.x, z = c.z;
         float dir = a0;
         for (float s = 0; s < grow; s += 0.07F) {
            dir += (h(seed + 7 * k, (int)(s * 14)) - 0.5F) * 0.55F;
            x += Mth.cos(dir) * 0.07;
            z += Mth.sin(dir) * 0.07;
            float hot = heat * clamp(1.2F - s / (40 * K));
            float[] col = hot > 0.6F ? pal[0] : hot > 0.35F ? pal[2] : hot > 0.12F ? pal[4] : SOOT;
            d.dot(x, y0, z, 0.9F, col, hot > 0.35F && ((int)(s * 14)) % 4 == 0, fade);
            if (hot > 0.05F && h(seed + 9 * k, (int)(s * 14)) < 0.08F && t > 0.1F) {   // an ember in the crack
               float fl = 0.6F + 0.4F * Mth.sin(t * 23 + s * 9);
               d.dot(x, y0 + 0.03, z, 1.1F, fl > 0.7F ? pal[1] : pal[3], true, fade);
            }
         }
      }
      // shock fronts: a crest racing out, white, then hot, then dust
      float u = clamp((t - 0.03F) / (wave + 0.16F));
      if (t > 0.015F && u < 1) {
         float fr = 7 * K + (reach - 7 * K) * outCubic(clamp((t - 0.015F) / wave));
         float hgt = (6 + 28 * (float)Math.pow(1 - u, 0.75)) * K * 0.6F, k = u < 0.7F ? 1 : (1 - u) / 0.3F;
         float[][] cols = u < 0.14F ? new float[][]{pal[0], pal[1], pal[2]} : u < 0.34F ? new float[][]{pal[1], pal[2], pal[3]}
            : u < 0.55F ? new float[][]{pal[2], pal[3], STONE_LIP} : new float[][]{STONE_LIP, STONE_LIGHT, DUST};
         int n = (int)(fr * 26);
         for (int i = 0; i < n; i++) {
            float a = i / (float)n * Mth.TWO_PI;
            for (int j = 0; j < 3; j++) {
               double yy = y0 + hgt * (j / 2.0) * (0.6 + 0.4 * h(seed + 11, i));
               d.dot(c.x + Mth.cos(a) * (fr - j * 0.05), yy, c.z + Mth.sin(a) * (fr - j * 0.05), 1.2F * (1.2F - u * 0.6F), cols[j], j == 0 && i % 5 == 0, k);
            }
         }
      }
      // sparks off the stone: low ones skittering along the floor, the rest up
      for (int i = 0; i < (lite ? 20 : 56); i++) {
         boolean low = i < 14;
         float a = r(seed + 13, i, 0, Mth.TWO_PI), sp = low ? r(seed + 13, i + 56, 150, 380) * K : r(seed + 13, i + 56, 200, 500) * K;
         float el = low ? r(seed + 13, i + 112, 0.04F, 0.3F) : r(seed + 13, i + 112, 0.5F, 1.4F);
         float life = low ? r(seed + 13, i + 168, 0.2F, 0.5F) : r(seed + 13, i + 168, 0.25F, 0.65F);
         if (t > life) {
            continue;
         }
         float[] p = fly(Mth.cos(a) * Mth.cos(el) * sp, Mth.sin(el) * sp, Mth.sin(a) * Mth.cos(el) * sp, t, 9.0F, 2.0F);
         d.dot(c.x + p[0], y0 + Math.max(0, p[1]), c.z + p[2], 0.6F, at(pal, 1 - t / life * 0.8F), true);
      }
      // rocks erupt from the dent: three heavy ones that barely clear it, the rest thrown high; they hop once and rest
      for (int i = 0; i < (lite ? 6 : 20); i++) {
         float s = i < 3 ? 4 : 1 + (int)(h(seed + 17, i) * 3);
         float a = r(seed + 17, i + 20, 0, Mth.TWO_PI), sp = (s > 3 ? r(seed + 17, i + 40, 110, 190) : r(seed + 17, i + 40, 170, 380) * (s > 2 ? 0.8F : 1)) * K;
         float el = r(seed + 17, i + 60, 0.9F, 1.45F);
         float life = r(seed + 17, i + 80, 1.9F, 2.7F);
         if (t > life) {
            continue;
         }
         float[] p = hop(Mth.cos(a) * Mth.cos(el) * sp, Mth.sin(el) * sp, Mth.sin(a) * Mth.cos(el) * sp, t, 9.8F, 0.4F, 0.38F);
         float k = 1 - smooth(life - 0.4F, life, t);
         float[] col = h(seed + 17, i + 100) < 0.5F ? STONE_BODY : STONE_SHADE;
         d.dot(c.x + p[0], y0 + p[1] + s * 0.03, c.z + p[2], s * 1.1F, heat > 0.4F && i < 6 ? pal[3] : col, false, k);
      }
      // grit: a fan of floor bits that bounce and settle
      for (int i = 0; i < (lite ? 30 : 110); i++) {
         float a = r(seed + 19, i, 0, Mth.TWO_PI), sp = r(seed + 19, i + 110, 110, 380) * K * 0.8F, el = r(seed + 19, i + 220, 0.5F, 1.3F);
         float life = r(seed + 19, i + 330, 1.0F, 2.2F);
         if (t > life) {
            continue;
         }
         float[] p = hop(Mth.cos(a) * Mth.cos(el) * sp, Mth.sin(el) * sp, Mth.sin(a) * Mth.cos(el) * sp, t, 9.8F, 1.0F, 0.3F);
         float[] col = new float[][]{STONE_LIGHT, STONE_BODY, STONE_BODY, STONE_SHADE, STONE_SHADE, STONE_LIP}[(int)(h(seed + 19, i + 440) * 6)];
         d.dot(c.x + p[0], y0 + p[1], c.z + p[2], h(seed + 19, i + 550) < 0.35F ? 0.9F : 0.55F, col, false, 1 - smooth(life - 0.3F, life, t));
      }
      // the dust cloud: a column shooting up and spreading at its top, lit on top, a heavy bank at its foot
      for (int i = 0; i < (lite ? 0 : 38); i++) {
         boolean core = i < 14, bank = i >= 28;
         float delay = r(seed + 23, i, 0.02F, core ? 0.22F : 0.1F), life = r(seed + 23, i + 40, 1.4F, 2.7F);
         float tt = t - delay;
         if (tt < 0 || tt > life) {
            continue;
         }
         float a = r(seed + 23, i + 80, 0, Mth.TWO_PI);
         float out = core ? r(seed + 23, i + 120, 0, 12) * K : r(seed + 23, i + 120, 14, bank ? 70 : 38) * K;
         float vy = bank ? r(seed + 23, i + 160, 4, 20) * K : r(seed + 23, i + 160, 50, 130) * K * (core ? 1 : 0.45F);
         float[] p = fly(Mth.cos(a) * out, vy, Mth.sin(a) * out, tt, -0.3F, 1.6F);
         float k = tt / life, size = (core ? r(seed + 23, i + 200, 4.5F, 9) : r(seed + 23, i + 200, 4, 9)) * (0.7F + 0.8F * k) * 0.75F;
         boolean lit = h(seed + 23, i + 240) < 0.35F;
         d.dot(c.x + p[0] + Mth.cos(a) * 0.1, y0 + 0.15 + p[1], c.z + p[2] + Mth.sin(a) * 0.1, size, lit ? DUST_LIT : DUST, false, 0.85F * (1 - k * k));
      }
      // the flash: a flat star on the floor, long rays along it, short ones up
      if (t < 0.07F) {
         float k = t < 0.035F ? 1 : 0.5F, sc = t < 0.035F ? 1 : 1.25F;
         for (int ray = 0; ray < 8; ray++) {
            float a = ray / 8.0F * Mth.TWO_PI + h(seed + 29, ray) * 0.2F, len = (ray % 2 == 0 ? r(seed + 29, ray + 8, 34, 40) : r(seed + 29, ray + 8, 15, 20)) * K * sc;
            for (float s = 0; s < len; s += 0.05F) {
               float w = 1 - s / len;
               d.dot(c.x + Mth.cos(a) * s, y0 + 0.03, c.z + Mth.sin(a) * s, 1.6F * w + 0.4F, w > 0.6F ? pal[0] : w > 0.3F ? pal[1] : pal[3], false, k);
            }
         }
         for (float s = 0; s < 24 * K * sc; s += 0.05F) {
            d.dot(c.x, y0 + s, c.z, 1.6F * (1 - s / (24 * K)), pal[0], false, k);
         }
         d.flat(c.x, y0 + 0.02, c.z, 60 * K, pal[1], 0.4F * k);
      }
      if (heat > 0) {
         d.flat(c.x, y0 + 0.01, c.z, 2.0F, pal[3], 0.22F * heat);
      }
   }

   // ---- fire / meteor (the impact) ----

   /// pixelfx meteor's impact at `c`: a white flash and a fireball thrown up with smoke, a column of flame, sparks,
   /// embers, burning brands, rocks hopping away, grit, a rolling dust band, and a crater of hot rock cooling to soot.
   static void meteorImpact(Draw d, Vec3 c, float radius, float t, int seed, float[][] pal) {
      float dur = 2.4F, fade = 1 - smooth(dur - 0.8F, dur - 0.1F, t);
      double y0 = c.y + 0.02;
      // the crater: hot rock pooled in the dent cooling down the ramp to soot
      for (int i = 0; i < 90; i++) {
         float a = h(seed, i) * Mth.TWO_PI, dd = (float)Math.sqrt(h(seed, i + 90));
         float T = (float)Math.pow(clamp(1 - t / 2.6F), 1.3) * (1.25F - dd) - h(seed, i + 180) * 0.35F;
         float rr = dd * radius * 0.85F * Math.min(1, t / 0.08F);
         float[] col = T > 0.06F ? at(pal, Math.min(1, T)) : SOOT;
         d.dot(c.x + Mth.cos(a) * rr, y0, c.z + Mth.sin(a) * rr, 1.6F, col, T > 0.5F && i % 4 == 0, fade);
      }
      // the fireball: puffs thrown up and out, swelling and cooling, half of them burning into smoke
      for (int i = 0; i < 43; i++) {
         boolean column = i >= 34;
         float a = r(seed + 3, i, 0, Mth.TWO_PI), out = column ? r(seed + 3, i + 50, 0, 14) * K : r(seed + 3, i + 50, 50, 210) * K * 0.6F;
         float vy = column ? r(seed + 3, i + 100, 130, 220) * K : r(seed + 3, i + 100, 40, 160) * K;
         float life = column ? r(seed + 3, i + 150, 0.8F, 1.2F) : r(seed + 3, i + 150, 0.5F, 1.1F);
         float delay = column ? r(seed + 3, i + 200, 0, 0.12F) : 0;
         float tt = t - delay;
         if (tt < 0) {
            continue;
         }
         float[] p = fly(Mth.cos(a) * out, vy, Mth.sin(a) * out, tt, -1.2F, 2.2F);
         boolean smokes = column || h(seed + 3, i + 250) < 0.5F;
         if (tt < life) {
            float u = tt / life, size = r(seed + 3, i + 300, 5, 9) * (0.6F + 0.9F * u) * 0.55F;
            d.dot(c.x + p[0], y0 + 0.2 + p[1], c.z + p[2], size, at(pal, 1 - (float)Math.pow(u, 1.2)), u < 0.3F, 0.95F);
         } else if (smokes && tt < life + 1.6F) {
            float k = (tt - life) / 1.6F;
            d.dot(c.x + p[0], y0 + 0.2 + p[1] + k * 0.8, c.z + p[2], r(seed + 3, i + 350, 6, 10) * 0.6F, SMOKE, false, 0.6F * (1 - k));
         }
      }
      // sparks and embers
      for (int i = 0; i < 90; i++) {
         float a = r(seed + 5, i, 0, Mth.TWO_PI), el = r(seed + 5, i + 90, 0.3F, 1.45F), sp = r(seed + 5, i + 180, 100, 300) * K;
         float life = r(seed + 5, i + 270, 0.2F, 0.7F);
         if (t > life) {
            continue;
         }
         float[] p = fly(Mth.cos(a) * Mth.cos(el) * sp, Mth.sin(el) * sp, Mth.sin(a) * Mth.cos(el) * sp, t, 9.0F, 2.0F);
         d.dot(c.x + p[0], y0 + 0.25 + p[1], c.z + p[2], 0.55F, at(pal, 1 - t / life * 0.8F), true);
      }
      for (int i = 0; i < 36; i++) {
         float a = r(seed + 7, i, 0, Mth.TWO_PI), sp = r(seed + 7, i + 36, 40, 150) * K, life = r(seed + 7, i + 72, 1.2F, 2.6F);
         if (t > life) {
            continue;
         }
         float[] p = fly(Mth.cos(a) * sp, 70 * K + Mth.sin(a) * sp * 0.3F, Mth.sin(a) * sp * 0.5F + Mth.cos(a) * sp * 0.5F, t, -0.5F, 1.6F);
         d.dot(c.x + p[0], y0 + 0.35 + p[1], c.z + p[2], 0.7F, at(pal, 0.75F - t / life * 0.5F), true, 1 - t / life);
      }
      // burning brands: bigger chunks trailing fire, then rocks and grit hopping away
      for (int i = 0; i < 10; i++) {
         float a = r(seed + 9, i, 0, Mth.TWO_PI), el = r(seed + 9, i + 10, 0.7F, 1.3F), sp = r(seed + 9, i + 20, 130, 240) * K, life = r(seed + 9, i + 30, 0.7F, 1.3F);
         if (t > life) {
            continue;
         }
         for (int j = 0; j < 5; j++) {
            float tt = Math.max(0, t - j * 0.025F);
            float[] p = fly(Mth.cos(a) * Mth.cos(el) * sp, Mth.sin(el) * sp, Mth.sin(a) * Mth.cos(el) * sp, tt, 9.8F, 0.6F);
            d.dot(c.x + p[0], y0 + 0.3 + p[1], c.z + p[2], j == 0 ? 1.4F : 1.0F - j * 0.15F, j == 0 ? STONE_SHADE : at(pal, 0.8F - j * 0.12F), j == 1);
         }
      }
      for (int i = 0; i < 28; i++) {
         float a = r(seed + 11, i, 0, Mth.TWO_PI), vy = r(seed + 11, i + 28, 140, 340) * K, out = r(seed + 11, i + 56, 20, 110) * K;
         float life = r(seed + 11, i + 84, 1.8F, 2.8F);
         if (t > life) {
            continue;
         }
         float[] p = hop(Mth.cos(a) * out, vy, Mth.sin(a) * out, t, 9.8F, 0.4F, 0.3F);
         d.dot(c.x + p[0], y0 + p[1] + 0.05, c.z + p[2], 1 + (int)(h(seed + 11, i + 112) * 3) * 0.6F, h(seed + 11, i + 140) < 0.5F ? STONE_BODY : STONE_SHADE, false, 1 - smooth(life - 0.4F, life, t));
      }
      // the dust band rolling out along the floor
      float k = t / 0.5F;
      if (k > 0 && k < 1) {
         float rr = radius * 2.2F * outCubic(k);
         int n = (int)(rr * 22);
         for (int i = 0; i < n; i++) {
            float a = i / (float)n * Mth.TWO_PI;
            d.dot(c.x + Mth.cos(a) * rr, y0 + 0.05 + h(seed + 13, i) * 0.12, c.z + Mth.sin(a) * rr, 2.2F * (1.15F - k), i % 3 == 0 ? pal[4] : DUST, false, 1.15F - k);
         }
      }
      if (t < 0.12F) {   // the flash
         d.flat(c.x, y0 + 0.03, c.z, radius * 3.2F, pal[0], 0.55F * (1 - t / 0.12F));
         d.dot(c.x, y0 + 0.6, c.z, radius * 14 * (1 - t / 0.12F), pal[1], true, 0.4F);
      }
   }

   // ---- fire / meteor (the flight), fireball ----

   /// pixelfx meteor's flight on a fireball at `at` flying along `dir`: a lumpy hot head (white on its leading face),
   /// a comet of flame puffs shed behind it that swell, cool and burn into smoke, sparks and embers thrown off.
   /// `t`: its age (s), for the puffs' loop.
   static void comet(Draw d, Vec3 at, Vec3 dir, float t, int seed, float[][] pal) {
      Vec3 side = dir.cross(new Vec3(0, 1, 0));
      side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
      Vec3 up = side.cross(dir).normalize();
      for (int i = 0; i < 26; i++) {   // the head: a ball of cubes, white on the leading face
         float a = h(seed, i) * Mth.TWO_PI, b = r(seed, i + 30, -1.2F, 1.2F), rr = r(seed, i + 60, 0.12F, 0.28F);
         Vec3 off = dir.scale(Mth.sin(b) * rr).add(side.scale(Mth.cos(a) * Mth.cos(b) * rr)).add(up.scale(Mth.sin(a) * Mth.cos(b) * rr));
         float face = (float)off.normalize().dot(dir) * 0.5F + 0.5F;
         d.dot(at.x + off.x, at.y + off.y, at.z + off.z, 2.4F, at(pal, 0.45F + face * 0.55F), face > 0.7F);
      }
      for (int i = 0; i < 40; i++) {   // the comet: puffs shed behind, swelling and cooling, some into smoke
         float life = r(seed + 1, i, 0.3F, 0.6F), a = (t + h(seed + 1, i + 40) * life) % life, u = a / life;
         Vec3 p = at.subtract(dir.scale(u * 2.4 + 0.15)).add(side.scale(r(seed + 1, i + 80, -1, 1) * 0.25 * (0.3 + u)))
            .add(up.scale(r(seed + 1, i + 120, -1, 1) * 0.25 * (0.3 + u) + u * 0.3));
         if (h(seed + 1, i + 160) < 0.35F && u > 0.6F) {
            d.dot(p.x, p.y, p.z, 3.5F * u, SMOKE, false, 0.6F * (1 - u));
         } else {
            d.dot(p.x, p.y, p.z, r(seed + 1, i + 200, 1.8F, 3.2F) * (0.7F + u), at(pal, 0.95F - u * 0.85F), u < 0.25F, 0.95F);
         }
      }
      for (int i = 0; i < 10; i++) {   // sparks and embers thrown off it
         float life = r(seed + 2, i, 0.2F, 0.5F), a = (t + h(seed + 2, i + 10) * life) % life;
         Vec3 p = at.subtract(dir.scale(a * 3)).add(side.scale(r(seed + 2, i + 20, -1, 1) * a * 2.5)).add(0, -a * a * 3 + r(seed + 2, i + 30, -1, 1) * a, 0);
         d.dot(p.x, p.y, p.z, 0.55F, at(pal, 0.9F - a / life * 0.6F), true);
      }
   }

   /// pixelfx fireball-throw's release, at her mouth: a flash, a ring of flame puffs blown out round the shot, sparks
   /// flung forward.
   static void muzzle(Draw d, Vec3 at, Vec3 dir, float t, int seed, float[][] pal) {
      Vec3 side = dir.cross(new Vec3(0, 1, 0));
      side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
      Vec3 up = side.cross(dir).normalize();
      if (t < 0.1F) {
         d.dot(at.x, at.y, at.z, 14 * (1 - t / 0.1F), pal[0], true, 0.6F);
      }
      for (int i = 0; i < 22; i++) {
         float a = i / 22.0F * Mth.TWO_PI, u = clamp(t / 0.45F);
         float rr = 0.2F + 0.9F * outCubic(u);
         Vec3 p = at.add(dir.scale(0.4 * u)).add(side.scale(Mth.cos(a) * rr)).add(up.scale(Mth.sin(a) * rr));
         d.dot(p.x, p.y, p.z, 2.4F * (1 - u * 0.6F), at(pal, 0.9F - u * 0.8F), i % 4 == 0, 1 - u);
      }
      for (int i = 0; i < 24; i++) {
         float life = r(seed, i, 0.2F, 0.45F);
         if (t > life) {
            continue;
         }
         float sp = r(seed, i + 24, 4, 9);
         float[] q = fly(sp, 0, 0, t, 0, 3.0F);
         Vec3 p = at.add(dir.scale(q[0])).add(side.scale(r(seed, i + 48, -1, 1) * q[0] * 0.25)).add(up.scale(r(seed, i + 72, -1, 1) * q[0] * 0.25 - t * t * 2));
         d.dot(p.x, p.y, p.z, 0.6F, at(pal, 1 - t / life * 0.8F), true);
      }
   }

   // ---- moves / dash-strike: the boost ----

   /// pixelfx dash-strike's burst, for her boost along `dir`: a shock ring kicked out behind her across the flight
   /// line and a second fainter one, wind streaks rushing past her for a moment, a wake off her wingtips and tail.
   static void windBurst(Draw d, Vec3 c, Vec3 dir, float t, int seed, float[][] pal, Vec3 wingL, Vec3 wingR, Vec3 tail) {
      Vec3 side = dir.cross(new Vec3(0, 1, 0));
      side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
      Vec3 up = side.cross(dir).normalize();
      if (t < 0.14F) {                          // the kick: a white flash and a flat burst star across her flight line
         float k = 1 - t / 0.14F;
         d.dot(c.x, c.y, c.z, 40 * k, pal[1], true, 0.45F * k);
         for (int ray = 0; ray < 10; ray++) {
            float a = ray / 10.0F * Mth.TWO_PI, len = (ray % 2 == 0 ? 2.6F : 1.4F) * (0.6F + 0.4F * (1 - k));
            for (float s = 0.3F; s < len; s += 0.12F) {
               Vec3 p = c.subtract(dir.scale(0.4)).add(side.scale(Mth.cos(a) * s)).add(up.scale(Mth.sin(a) * s));
               d.dot(p.x, p.y, p.z, 3.2F * (1 - s / len) + 0.8F, s < len * 0.4F ? pal[0] : pal[2], false, k);
            }
         }
      }
      for (int ring = 0; ring < 3; ring++) {     // shock rings kicked out behind her, she flies on out of them
         float u = clamp((t - ring * 0.07F) / 0.5F);
         if (u <= 0 || u >= 1) {
            continue;
         }
         Vec3 at = c.subtract(dir.scale(0.6 + 1.2 * u + ring * 0.9));
         float rr = (1.0F - ring * 0.2F) + (3.2F - ring * 0.6F) * outCubic(u);
         int n = (int)(rr * 34);
         for (int i = 0; i < n; i++) {
            float a = i / (float)n * Mth.TWO_PI;
            Vec3 p = at.add(side.scale(Mth.cos(a) * rr)).add(up.scale(Mth.sin(a) * rr));
            d.dot(p.x, p.y, p.z, (4.5F - ring) * (1 - u * 0.6F), u < 0.25F ? pal[0] : at(pal, 0.9F - u * 0.55F), i % 5 == 0, 1 - u * u);
         }
      }
      for (int i = 0; i < 46; i++) {             // wind streaks tearing past her, all round, for most of a second
         float life = r(seed, i, 0.25F, 0.55F), start = r(seed, i + 200, 0.0F, 0.35F), u = (t - start) / life;
         if (u <= 0 || u >= 1) {
            continue;
         }
         float a = r(seed, i + 30, 0, Mth.TWO_PI), rr = r(seed, i + 60, 0.8F, 2.2F);
         Vec3 base = c.add(side.scale(Mth.cos(a) * rr)).add(up.scale(Mth.sin(a) * rr));
         float head = 3.0F - u * 7.0F, len = r(seed, i + 90, 1.2F, 2.6F);
         for (float s = 0; s < len; s += 0.1F) {
            Vec3 p = base.add(dir.scale(head - s));
            d.dot(p.x, p.y, p.z, 1.3F * (1 - s / len) + 0.4F, s < 0.3F ? pal[0] : pal[3], s < 0.15F, (1 - u) * 0.9F);
         }
      }
      float k = 1 - clamp(t / 0.9F);
      Vec3[] tips = {wingL, wingR, tail};
      for (int j = 0; j < 3; j++) {               // a wake off her wingtips and tail
         for (int s = 1; s < 26; s++) {
            Vec3 p = tips[j].subtract(dir.scale(s * 0.18));
            d.dot(p.x, p.y, p.z, 2.4F * (1 - s / 26.0F) * k + 0.3F, s < 4 ? pal[1] : j == 2 ? pal[5] : pal[3], s < 4, k);
         }
      }
   }

   /// A glittering streak along her teleport, from where she left to where she is: bright first, crumbling into motes.
   static void streak(Draw d, Vec3 from, Vec3 to, float t, int seed, float[][] pal) {
      float life = 0.7F;
      if (t > life) {
         return;
      }
      Vec3 line = to.subtract(from);
      double len = line.length();
      float k = 1 - t / life;
      for (double s = 0; s < len; s += 0.12) {
         Vec3 p = from.add(line.scale(s / len));
         float jit = (h(seed, (int)(s * 6)) - 0.5F) * 0.25F * (1 - k);
         float drop = t * t * 1.2F * h(seed, (int)(s * 6) + 99);
         d.dot(p.x + jit, p.y + jit - drop, p.z - jit, (t < 0.1F ? 4.0F : 2.2F) * k, at(pal, t < 0.1F ? 1 : 0.8F - t), ((int)(s * 6)) % 3 == 0, k);
      }
   }

   // ---- arcane / blink-out, blink-in ----

   /// pixelfx blink-out at `c` (her middle): she crackles with gathering light (sparks drawn in, a glow growing), flashes
   /// white, squeezes into a line of light that collapses and pops away in sparks.
   static void blinkOut(Draw d, Vec3 c, float t, int seed, float[][] pal) {
      float gather = 0.25F, flash = 0.3F, squeeze = 0.42F, pop = 0.5F;
      if (t < gather) {
         float k = t / gather;
         for (int i = 0; i < 40; i++) {
            float ph = (k + h(seed, i)) % 1.0F, a = r(seed, i + 40, 0, Mth.TWO_PI), el = r(seed, i + 80, -1.2F, 1.2F), rr = 1.6F * (1 - ph);
            d.dot(c.x + Mth.cos(a) * Mth.cos(el) * rr, c.y + Mth.sin(el) * rr * 1.2, c.z + Mth.sin(a) * Mth.cos(el) * rr, 0.7F, at(pal, 0.5F + ph * 0.5F), ph > 0.7F);
         }
         for (int i = 0; i < 4; i++) {   // crackles: short jagged arcs over her
            double x = c.x, y = c.y - 0.8 + h(seed + i, (int)(t * 30)) * 1.6, z = c.z;
            for (int j = 0; j < 6; j++) {
               x += (h(seed + i * 7, j + (int)(t * 30)) - 0.5) * 0.25;
               y += (h(seed + i * 11, j + (int)(t * 30)) - 0.5) * 0.25;
               z += (h(seed + i * 13, j + (int)(t * 30)) - 0.5) * 0.25;
               d.dot(x, y, z, 0.5F, pal[1], j % 2 == 0);
            }
         }
         d.dot(c.x, c.y, c.z, 10 * k, pal[2], true, 0.4F * k);
      } else if (t < flash) {
         d.dot(c.x, c.y, c.z, 30, pal[0], true, 0.5F * (1 - (t - gather) / (flash - gather)));
      }
      if (t >= gather && t < squeeze) {   // a line of light, squeezing thin
         float k = (t - gather) / (squeeze - gather), half = 1.1F * (1 - k * 0.6F), w = 0.5F * (1 - k);
         for (float y = -half; y < half; y += 0.05F) {
            d.dot(c.x, c.y + y, c.z, 1.2F + w * 6, Math.abs(y) < half * 0.5F ? pal[0] : pal[2], ((int)(y * 20)) % 3 == 0);
         }
      } else if (t >= squeeze && t < pop) {
         float k = (t - squeeze) / (pop - squeeze), half = 0.45F * (1 - k);
         for (float y = -half; y < half; y += 0.04F) {
            d.dot(c.x, c.y + y, c.z, 1.0F, pal[0], true);
         }
      }
      if (t >= pop) {   // it pops away in sparks
         float tt = t - pop;
         for (int i = 0; i < 46; i++) {
            float a = r(seed + 3, i, 0, Mth.TWO_PI), el = r(seed + 3, i + 46, -1.4F, 1.4F), sp = r(seed + 3, i + 92, 2.0F, 6.0F), life = r(seed + 3, i + 138, 0.25F, 0.6F);
            if (tt > life) {
               continue;
            }
            float[] p = fly(Mth.cos(a) * Mth.cos(el) * sp, Mth.sin(el) * sp, Mth.sin(a) * Mth.cos(el) * sp, tt, 2.0F, 3.0F);
            d.dot(c.x + p[0], c.y + p[1], c.z + p[2], 0.65F, at(pal, 1 - tt / life * 0.85F), true);
         }
      }
   }

   /// pixelfx blink-in at `c`: glittering bits spiral in to a point of light that opens into a line, then into a
   /// burst of her colour as she forms.
   static void blinkIn(Draw d, Vec3 c, float t, int seed, float[][] pal) {
      float in = 0.3F, line = 0.42F, open = 0.6F;
      if (t < in) {
         float k = t / in;
         for (int i = 0; i < 50; i++) {
            float a = r(seed, i, 0, Mth.TWO_PI) + k * 5, el = r(seed, i + 50, -1.0F, 1.0F), rr = 2.2F * (1 - AmalythVfx.outExpo(k)) * r(seed, i + 100, 0.6F, 1);
            d.dot(c.x + Mth.cos(a) * Mth.cos(el) * rr, c.y + Mth.sin(el) * rr, c.z + Mth.sin(a) * Mth.cos(el) * rr, 0.6F, at(pal, 0.4F + k * 0.6F), i % 4 == 0);
         }
         d.dot(c.x, c.y, c.z, 3 * k, pal[0], true);
      } else if (t < line) {
         float k = (t - in) / (line - in), half = 1.1F * outBack(k);
         for (float y = -half; y < half; y += 0.05F) {
            d.dot(c.x, c.y + y, c.z, 1.2F, pal[0], ((int)(y * 20)) % 3 == 0);
         }
      } else if (t < open) {
         float k = (t - line) / (open - line);
         for (int i = 0; i < 60; i++) {    // the line opens into her shape: a column of light widening, cooling
            float y = r(seed + 5, i, -1.0F, 1.0F), a = r(seed + 5, i + 60, 0, Mth.TWO_PI), rr = 0.35F * k * (1 - Math.abs(y) * 0.4F);
            d.dot(c.x + Mth.cos(a) * rr, c.y + y, c.z + Mth.sin(a) * rr, 1.0F, at(pal, 1 - k * 0.7F), i % 5 == 0, 1 - k * 0.5F);
         }
         d.dot(c.x, c.y, c.z, 22 * (1 - k), pal[1], true, 0.35F);
      }
      if (t > line) {   // a ring of glints thrown out round her feet
         float tt = t - line;
         for (int i = 0; i < 30; i++) {
            float a = i / 30.0F * Mth.TWO_PI, life = r(seed + 9, i, 0.4F, 0.8F);
            if (tt > life) {
               continue;
            }
            float rr = 0.3F + 2.4F * AmalythVfx.outExpo(tt / life);
            d.dot(c.x + Mth.cos(a) * rr, c.y - 0.95 + tt * 0.6, c.z + Mth.sin(a) * rr, 0.7F, at(pal, 1 - tt / life), i % 3 == 0, 1 - tt / life);
         }
      }
   }

   // ---- status / stunned ----

   /// pixelfx stunned over `head`: three spinning stars on a tilted ring round the head, ducking behind it and sweeping
   /// round in front, trailing glitter.
   static void stunned(Draw d, Vec3 head, float t, float fade, int seed) {
      float spin = t * 4.2F, tilt = 0.32F, radius = 0.55F;
      for (int s = 0; s < 3; s++) {
         float a = spin + s * Mth.TWO_PI / 3;
         double x = head.x + Mth.cos(a) * radius, z = head.z + Mth.sin(a) * radius * 0.9, y = head.y + Mth.sin(a + 0.6F) * radius * tilt;
         float front = 0.75F + 0.25F * Mth.sin(a);      // bigger in front, smaller behind
         float twirl = t * 9 + s;
         for (int arm = 0; arm < 5; arm++) {             // a five pointed star, spinning on itself
            float aa = twirl + arm * Mth.TWO_PI / 5;
            for (int j = 1; j <= 3; j++) {
               d.dot(x + Mth.cos(aa) * j * 0.035 * front, y + Mth.sin(aa) * j * 0.035 * front, z, (1.0F - j * 0.18F) * front * fade, STAR[j], false, fade);
            }
         }
         d.dot(x, y, z, 1.1F * front * fade, STAR[0], true, fade);
         for (int g = 1; g <= 6; g++) {                  // glitter trailing it
            float ga = a - g * 0.16F;
            float tw = 0.5F + 0.5F * Mth.sin(t * 20 + g * 3 + s);
            d.dot(head.x + Mth.cos(ga) * radius, head.y + Mth.sin(ga + 0.6F) * radius * tilt, head.z + Mth.sin(ga) * radius * 0.9,
               0.45F * (1 - g / 7.0F) * fade * tw, STAR[1 + g / 2], false, fade);
         }
      }
   }
}
