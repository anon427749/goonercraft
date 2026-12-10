package com.goonercraft.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/// CLIENT: a condom burning up in the blaze girl / freezing and shattering in the snow girl, drawn over the x-ray's
/// bare sheet (what shows where it is gone) in place of its tinted latex layer ([XrayHud#drawFrame]). Plain pixel work on the sheet frame's latex mask
/// (no Minecraft classes, so `tools/xray` can render the same effect into preview videos), over [#SECONDS] - as long as
/// the server keeps the condom in the burning / freezing state.
///
/// Burning: it heats up from the tip (her heat) and a few spots, scorches dark, and holes eat through it behind a
/// glowing ember edge that throws sparks and smoke. Freezing: frost creeps over it from the tip, it cracks into shards,
/// and the shards burst off and fall away in a puff of ice.
///
/// The pattern is anchored at the top of the latex (the tip), so it stays on the shaft while he thrusts.
///
/// [#ambient] is the elemental condoms' own look (no time limit): a fire condom has heat flowing up it and throws an
/// ember now and then, an ice one glints, has a frosty rim and sheds cold mist.
public final class LatexDestroy {
   public static final float SECONDS = 2.0F;
   /// Shard cells of the freezing condom.
   static final int CELLS = 10;
   /// Pixels from the tip that make one unit of "distance" for the spreading front.
   static final float REACH = 46.0F;

   final boolean fire;
   final Random random;
   final float[][] seeds;
   final float[][] cells;
   final List<Particle> particles = new ArrayList<>();
   final boolean[] released = new boolean[CELLS];
   float lastT = -1.0F;
   /// The farthest the front has to go (grows when a deeper frame shows more of him; starts at a typical shaft).
   float maxDistance = 1.5F;

   static final class Particle {
      float x;
      float y;
      float vx;
      float vy;
      float age;
      float life;
      float gravity;
      int kind;   // 0 spark, 1 smoke, 2 ice shard, 3 snow
   }

   public LatexDestroy(boolean fire, long seed) {
      this.fire = fire;
      this.random = new Random(seed);
      // spots it starts from: the tip first, then a few along the shaft (x: -1..1 of the half width, y: pixels down)
      this.seeds = new float[4][];
      this.seeds[0] = new float[]{0.0F, 2.0F, 0.0F};
      for (int i = 1; i < this.seeds.length; i++) {
         this.seeds[i] = new float[]{this.random.nextFloat() * 1.6F - 0.8F, 10.0F + this.random.nextFloat() * 50.0F, 0.12F + i * 0.1F};
      }

      this.cells = new float[CELLS][];
      for (int i = 0; i < CELLS; i++) {
         this.cells[i] = new float[]{this.random.nextFloat() * 2.0F - 1.0F, this.random.nextFloat() * 90.0F, 0.70F + 0.16F * this.random.nextFloat()};
      }
   }

   /// Draws the condom at `t` seconds into `out` (`w`×`h` ARGB, fully overwritten): `mask` is the frame of the
   /// latex layer (grey shading, alpha = latex), `tint` the latex colour (ARGB, alpha = how strongly it shows).
   public void draw(int[] mask, int w, int h, int tint, float t, int[] out) {
      java.util.Arrays.fill(out, 0);
      float dt = this.lastT < 0.0F || t < this.lastT ? 0.0F : Math.min(0.1F, t - this.lastT);
      this.lastT = t;
      float p = Math.max(0.0F, Math.min(1.0F, t / SECONDS));

      int x0 = w, x1 = -1, y0 = h;
      for (int y = 0; y < h; y++) {
         for (int x = 0; x < w; x++) {
            if ((mask[y * w + x] >>> 24) > 8) {
               x0 = Math.min(x0, x);
               x1 = Math.max(x1, x);
               y0 = Math.min(y0, y);
            }
         }
      }

      if (x1 >= 0) {
         float cx = (x0 + x1) / 2.0F;
         float half = Math.max(4.0F, (x1 - x0) / 2.0F);
         float[] distance = new float[w * h];
         for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
               if ((mask[y * w + x] >>> 24) > 0) {
                  float d = this.distance(x - cx, y - y0, half);
                  distance[y * w + x] = d;
                  this.maxDistance = Math.max(this.maxDistance, d);
               }
            }
         }

         if (this.fire) {
            this.burn(mask, distance, w, h, tint, p, t, dt, out);
         } else {
            this.freeze(mask, distance, w, h, tint, p, t, dt, cx, y0, half, out);
         }
      }

      this.particles(w, h, dt, out);
   }

   /// How far the front has to travel to reach this pixel (0 at the tip), with some noise so the edge is ragged.
   float distance(float dx, float dy, float half) {
      float best = Float.MAX_VALUE;
      for (float[] seed : this.seeds) {
         float sx = seed[0] * half - dx;
         float sy = seed[1] - dy;
         best = Math.min(best, (float)Math.sqrt(sx * sx + sy * sy) / REACH + seed[2]);
      }

      return best + 0.35F * noise(dx / 4.0F, dy / 4.0F);
   }

   /// The fire (`fire` true) or ice condom at `t` seconds into `out`, like [#draw].
   public void ambient(int[] mask, int w, int h, int tint, float t, int[] out) {
      java.util.Arrays.fill(out, 0);
      float dt = this.lastT < 0.0F || t < this.lastT ? 0.0F : Math.min(0.1F, t - this.lastT);
      this.lastT = t;
      for (int i = 0; i < mask.length; i++) {
         int m = mask[i];
         int a = m >>> 24;
         if (a == 0) {
            continue;
         }

         int x = i % w, y = i / w;
         float shade = (m & 0xFF) / 255.0F;
         float alpha = a / 255.0F * (tint >>> 24) / 255.0F;
         int color = scale(tint, shade);
         if (this.fire) {   // heat flowing up the latex
            float heat = noise(x * 0.35F, y * 0.25F + t * 3.5F);
            heat = Math.max(0.0F, heat - 0.35F) / 0.65F;
            out[i] = argb(alpha, lerp(color, scale(0xFFD060, 0.6F + 0.4F * shade), 0.8F * heat));
            if (a > 60 && this.random.nextFloat() < dt * 0.008F) {
               this.spawn(x, y, 0);
            }
         } else {
            // the edge of the latex proper (the mask's faint halo doesn't count)
            boolean rim = a > 60 && (x == 0 || y == 0 || x == w - 1 || y == h - 1 || mask[i - 1] >>> 24 <= 60 || mask[i + 1] >>> 24 <= 60
               || mask[i - w] >>> 24 <= 60 || mask[i + w] >>> 24 <= 60);
            int ice = rim ? lerp(color, 0xF4FCFF, 0.7F) : color;
            if (hash(x, y, (int)(t * 6.0F)) > 0.992F) {
               ice = 0xFFFFFF;   // glints
            }

            out[i] = argb(rim ? Math.max(alpha, 0.85F) : alpha, ice);
            if (a > 60 && this.random.nextFloat() < dt * 0.006F) {
               Particle mist = this.spawnAt(x, y, 3);
               mist.vy = 4.0F + this.random.nextFloat() * 6.0F;   // cold air sinks
            }
         }
      }

      this.particles(w, h, dt, out);
   }

   void burn(int[] mask, float[] distance, int w, int h, int tint, float p, float t, float dt, int[] out) {
      float front = p * (this.maxDistance + 0.1F) / 0.9F;   // all gone a little before the end
      int embers = 0;
      for (int i = 0; i < mask.length; i++) {
         int m = mask[i];
         int a = m >>> 24;
         if (a == 0) {
            continue;
         }

         int x = i % w, y = i / w;
         float shade = (m & 0xFF) / 255.0F;
         float local = front - distance[i];
         float alpha = a / 255.0F * (tint >>> 24) / 255.0F;
         int color = scale(tint, shade);
         if (local < -0.30F) {
            out[i] = argb(alpha, color);
         } else if (local < -0.10F) {   // heating up: amber
            float k = (local + 0.30F) / 0.20F;
            out[i] = argb(alpha + (0.9F - alpha) * k, lerp(color, scale(0xC86A22, 0.55F + 0.45F * shade), k));
         } else if (local < 0.0F) {   // scorched, glowing through in spots
            float k = (local + 0.10F) / 0.10F;
            int burnt = lerp(scale(0xC86A22, 0.55F + 0.45F * shade), 0x2A140A, k);
            if (noise(x * 0.9F + 31.0F, y * 0.9F + t * 4.0F) > 0.72F) {
               burnt = lerp(burnt, 0xFF7A18, 0.8F);
            }

            out[i] = argb(0.95F, burnt);
         } else if (local < 0.09F) {   // the ember edge
            float k = local / 0.09F;
            float flicker = 0.75F + 0.25F * noise(x * 0.7F, y * 0.7F + t * 9.0F);
            out[i] = argb(1.0F, scale(lerp(0xFFF0A0, 0xFF6A10, k), flicker));
            embers++;
            if (this.random.nextFloat() < dt * 1.6F) {
               this.spawn(x, y, 0);
            }
         } else if (local < 0.17F && hash(x, y, 7) < 0.35F) {   // embers cooling at the hole's rim
            out[i] = argb(0.8F * (1.0F - (local - 0.09F) / 0.08F), 0xB02A08);
         } else if (local < 0.2F && this.random.nextFloat() < dt * 0.12F) {
            this.spawn(x, y, 1);
         }
      }

      if (embers == 0 && p > 0.0F && p < 0.15F) {   // the very start: a glow at the tip
         this.spawn(w / 2.0F, 0, 1);
      }
   }

   void freeze(int[] mask, float[] distance, int w, int h, int tint, float p, float t, float dt, float cx, int y0, float half, int[] out) {
      float front = p * (this.maxDistance + 0.15F) / 0.5F;   // frosted all over at half time
      float crack = Math.max(0.0F, Math.min(1.0F, (p - 0.45F) / 0.22F));
      int[] cellOf = new int[mask.length];
      for (int c = 0; c < CELLS; c++) {
         if (!this.released[c] && p >= this.cells[c][2]) {
            this.released[c] = true;
            float sx = cx + this.cells[c][0] * half;
            float sy = y0 + this.cells[c][1];
            for (int k = 0; k < 6; k++) {
               this.spawn(sx, sy, 2);
            }

            for (int k = 0; k < 3; k++) {
               this.spawn(sx, sy, 3);
            }
         }
      }

      int[] frame = new int[mask.length];
      for (int i = 0; i < mask.length; i++) {
         int m = mask[i];
         int a = m >>> 24;
         if (a == 0) {
            continue;
         }

         int x = i % w, y = i / w;
         float shade = (m & 0xFF) / 255.0F;
         float local = front - distance[i];
         float alpha = a / 255.0F * (tint >>> 24) / 255.0F;
         int color = scale(tint, shade);
         // frost has grain: patches of white and pale blue, with fine needle streaks
         float grain = noise(x * 0.25F + 7.0F, y * 0.25F);
         int ice = scale(lerp(0xB4DEF4, 0xEEF9FF, grain), 0.78F + 0.22F * shade);
         if (hash(x + y, x - y >> 1, 13) > 0.985F) {
            ice = 0xFFFFFF;
         }
         if (local < -0.12F) {
            frame[i] = argb(alpha, color);
         } else if (local < 0.0F) {   // the frost's crystal fringe
            float k = (local + 0.12F) / 0.12F;
            frame[i] = noise(x * 0.6F, y * 0.6F) < k ? argb(Math.max(alpha, 0.8F), lerp(color, ice, 0.7F)) : argb(alpha, color);
         } else {
            float k = Math.min(1.0F, local / 0.25F);
            int frosted = lerp(lerp(color, ice, 0.6F), ice, k);
            if (hash(x, y, (int)(t * 10.0F)) > 0.993F) {
               frosted = 0xFFFFFF;   // glints
            }

            frame[i] = argb(Math.max(alpha, 0.78F + 0.12F * k), frosted);
         }

         // which shard it belongs to, and whether it lies on a crack
         float dx = x - cx, dy = y - y0;
         int nearest = 0;
         float d1 = Float.MAX_VALUE, d2 = Float.MAX_VALUE;
         int second = 0;
         for (int c = 0; c < CELLS; c++) {
            float ex = this.cells[c][0] * half - dx, ey = this.cells[c][1] - dy;
            float d = (float)Math.sqrt(ex * ex + ey * ey);
            if (d < d1) {
               d2 = d1;
               second = nearest;
               d1 = d;
               nearest = c;
            } else if (d < d2) {
               d2 = d;
               second = c;
            }
         }

         cellOf[i] = nearest;
         float order = 0.7F * hash(Math.min(nearest, second), Math.max(nearest, second), 11) + 0.3F * hash(x, y, 5);
         if (crack > 0.0F && d2 - d1 < 0.8F && order < crack) {
            frame[i] = argb(0.9F, 0x4A80B0);
         } else if (crack > 0.0F && d2 - d1 < 1.8F && order < crack) {
            frame[i] = argb(0.95F, 0xFFFFFF);   // the bright lip of a crack
         }
      }

      // shards still on him stay put; the ones that broke off fly out and fall, fading
      for (int i = 0; i < mask.length; i++) {
         if (frame[i] == 0) {
            continue;
         }

         int c = cellOf[i];
         if (p < this.cells[c][2]) {
            out[i] = frame[i];
            continue;
         }

         float s = (p - this.cells[c][2]) * SECONDS;
         float fade = 1.0F - s / 0.32F;
         if (fade <= 0.0F) {
            continue;
         }

         float dirX = this.cells[c][0] >= 0.0F ? 1.0F : -1.0F;
         int x = Math.round(i % w + dirX * (10.0F + 14.0F * Math.abs(this.cells[c][0])) * s);
         int y = Math.round(i / w - 12.0F * s + 90.0F * s * s);
         if (x >= 0 && x < w && y >= 0 && y < h) {
            int pixel = frame[i];
            out[y * w + x] = over(out[y * w + x], ((int)((pixel >>> 24) * fade) << 24) | pixel & 0xFFFFFF);
         }
      }
   }

   void spawn(float x, float y, int kind) {
      this.spawnAt(x, y, kind);
   }

   Particle spawnAt(float x, float y, int kind) {
      Particle particle = new Particle();
      particle.x = x;
      particle.y = y;
      particle.kind = kind;
      Random r = this.random;
      switch (kind) {
         case 0 -> {
            particle.vx = (r.nextFloat() - 0.5F) * 14.0F;
            particle.vy = -(14.0F + r.nextFloat() * 24.0F);
            particle.life = 0.35F + r.nextFloat() * 0.4F;
            particle.gravity = 10.0F;
         }
         case 1 -> {
            particle.vx = (r.nextFloat() - 0.5F) * 8.0F;
            particle.vy = -(16.0F + r.nextFloat() * 12.0F);
            particle.life = 0.45F + r.nextFloat() * 0.3F;
         }
         case 2 -> {
            float angle = r.nextFloat() * 6.2832F;
            float speed = 18.0F + r.nextFloat() * 26.0F;
            particle.vx = (float)Math.cos(angle) * speed;
            particle.vy = (float)Math.sin(angle) * speed - 10.0F;
            particle.life = 0.4F + r.nextFloat() * 0.35F;
            particle.gravity = 110.0F;
         }
         default -> {
            particle.vx = (r.nextFloat() - 0.5F) * 16.0F;
            particle.vy = (r.nextFloat() - 0.5F) * 16.0F;
            particle.life = 0.5F + r.nextFloat() * 0.4F;
            particle.gravity = 6.0F;
         }
      }

      this.particles.add(particle);
      return particle;
   }

   void particles(int w, int h, float dt, int[] out) {
      for (int i = this.particles.size() - 1; i >= 0; i--) {
         Particle particle = this.particles.get(i);
         particle.age += dt;
         if (particle.age >= particle.life) {
            this.particles.remove(i);
            continue;
         }

         particle.vy += particle.gravity * dt;
         particle.x += particle.vx * dt;
         particle.y += particle.vy * dt;
         float k = particle.age / particle.life;
         int x = (int)particle.x, y = (int)particle.y;
         if (x < 0 || x >= w || y < 0 || y >= h) {
            continue;
         }

         int color = switch (particle.kind) {
            case 0 -> argb(1.0F - k * 0.6F, k < 0.4F ? lerp(0xFFF6C0, 0xFFA020, k / 0.4F) : lerp(0xFFA020, 0xC02000, (k - 0.4F) / 0.6F));
            case 1 -> argb(0.45F * (1.0F - k), 0x504844);
            case 2 -> argb(1.0F - k * 0.7F, k < 0.5F ? 0xF4FCFF : 0xA8DCF4);
            default -> argb(0.6F * (1.0F - k), 0xFFFFFF);
         };
         out[y * w + x] = over(out[y * w + x], color);
         if (particle.kind == 1 && x + 1 < w) {   // smoke puffs are a little wider
            out[y * w + x + 1] = over(out[y * w + x + 1], color);
         }
      }
   }

   static float hash(int x, int y, int z) {
      int n = x * 374761393 + y * 668265263 + z * 1274126177;
      n = (n ^ n >>> 13) * 1274126177;
      return ((n ^ n >>> 16) & 0xFFFFFF) / (float)0x1000000;
   }

   /// Smooth value noise, 0..1.
   static float noise(float x, float y) {
      int ix = (int)Math.floor(x), iy = (int)Math.floor(y);
      float fx = x - ix, fy = y - iy;
      fx = fx * fx * (3.0F - 2.0F * fx);
      fy = fy * fy * (3.0F - 2.0F * fy);
      float a = hash(ix, iy, 1), b = hash(ix + 1, iy, 1), c = hash(ix, iy + 1, 1), d = hash(ix + 1, iy + 1, 1);
      return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy;
   }

   static int argb(float alpha, int rgb) {
      return (int)(Math.max(0.0F, Math.min(1.0F, alpha)) * 255.0F) << 24 | rgb & 0xFFFFFF;
   }

   static int scale(int rgb, float k) {
      int r = Math.min(255, (int)((rgb >> 16 & 0xFF) * k));
      int g = Math.min(255, (int)((rgb >> 8 & 0xFF) * k));
      int b = Math.min(255, (int)((rgb & 0xFF) * k));
      return r << 16 | g << 8 | b;
   }

   static int lerp(int from, int to, float k) {
      k = Math.max(0.0F, Math.min(1.0F, k));
      int r = (int)((from >> 16 & 0xFF) + ((to >> 16 & 0xFF) - (from >> 16 & 0xFF)) * k);
      int g = (int)((from >> 8 & 0xFF) + ((to >> 8 & 0xFF) - (from >> 8 & 0xFF)) * k);
      int b = (int)((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
      return r << 16 | g << 8 | b;
   }

   /// `top` over `under` (both ARGB, straight alpha).
   static int over(int under, int top) {
      float ta = (top >>> 24) / 255.0F, ua = (under >>> 24) / 255.0F;
      float a = ta + ua * (1.0F - ta);
      if (a <= 0.0F) {
         return 0;
      }

      int r = (int)(((top >> 16 & 0xFF) * ta + (under >> 16 & 0xFF) * ua * (1.0F - ta)) / a);
      int g = (int)(((top >> 8 & 0xFF) * ta + (under >> 8 & 0xFF) * ua * (1.0F - ta)) / a);
      int b = (int)(((top & 0xFF) * ta + (under & 0xFF) * ua * (1.0F - ta)) / a);
      return (int)(a * 255.0F) << 24 | r << 16 | g << 8 | b;
   }
}
