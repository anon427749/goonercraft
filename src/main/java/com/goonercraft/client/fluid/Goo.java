package com.goonercraft.client.fluid;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/// CLIENT: the cum on a girl as goo: particles that stick to her and move with her, drawn as one smooth liquid by
/// [GooRenderer] (screen space: their spheres blur together into one glossy surface).
///
///   - a drop that lands on her becomes a particle at that spot ([#add]), bound to her body like her own skin: its place
///     is kept in her rest pose ([WetLayout#rest]) and drawn through her two nearest parts ([BodyField.Field]);
///   - it clings while small; a heavy one creeps downhill along her skin (gravity as she is posed now), slowly, and
///     leaves a thinner trail behind it (a run); particles that touch flow together into one;
///   - a heavy one hanging under her (the bottom of a breast, her butt) lets a drop go now and then;
///   - where goo lies across two of her parts that touch (her thighs, her breasts, an arm on her side), a string forms
///     between them ([Spring]); when the parts move apart it stretches, thins and sags, and past its limit it snaps;
///   - it dries: slowly less of it, and it turns from white to a clearer film.
final class Goo {
   /// A particle's footprint on her skin per its own radius (it spreads out flat as it lands), and how high its dome
   /// stands per its footprint.
   static final float SPREAD = 2.0F;
   static final float DOME = 0.42F;
   /// Volumes (blocks³): below [#STICK] it doesn't move; above [#DRIP] hanging under her it may drip; below [#GONE] it
   /// is dried away.
   static final double STICK = FluidDrops.REF_VOLUME * 1.2;
   static final double DRIP = FluidDrops.REF_VOLUME * 3.5;
   static final double GONE = FluidDrops.REF_VOLUME * 0.05;
   /// Gravity along her skin (blocks per tick²) for a fully mobile particle, the drag per tick, the top speed.
   static final float PULL = 0.0007F;
   static final float DRAG = 0.82F;
   static final float TOP_SPEED = 0.006F;
   /// A run's trail: a particle every this many footprints moved, with this share of the volume.
   static final float TRAIL_STEP = 0.3F;
   static final float TRAIL_SHARE = 0.06F;
   /// Particles per girl at most (the smallest merge into a neighbour past it).
   static final int MAX = 700;
   /// A landing drop splits into a piece per this much volume (at most 7).
   static final double SPLAT_PIECE = FluidDrops.REF_VOLUME * 0.12;
   /// Strings: how far apart (world, blocks) they snap; how much goo a string holds of its ends' smaller one.
   static final float SNAP = 0.32F;
   static final float STRING_SHARE = 0.35F;

   static final class Particle {
      /// Place in her rest pose, on her skin.
      float x;
      float y;
      float z;
      /// Sliding velocity (rest pose, blocks per tick).
      float vx;
      float vy;
      float vz;
      double volume;
      float fresh = 1.0F;
      float moved;
      /// Where it was drawn last (world, camera relative to the frame's camera: x y z, normal), valid with [#posed].
      final float[] world = new float[6];
      boolean posed;
      int links;
      boolean dead;

      float footprint() {
         return (float)Math.cbrt(this.volume * 0.75 / Math.PI) * SPREAD;
      }
   }

   /// A string between two particles on different parts of her, made where they touched.
   static final class Spring {
      final Particle a;
      final Particle b;
      final float rest;
      float length;

      Spring(Particle a, Particle b, float rest) {
         this.a = a;
         this.b = b;
         this.rest = rest;
         this.length = rest;
      }
   }

   static final class Body {
      final List<Particle> particles = new ArrayList<>();
      final List<Spring> springs = new ArrayList<>();
      WetLayout layout;
      int ticks;
   }

   static final Map<BaseGirlEntity, Body> BODIES = new WeakHashMap<>();
   private static final Random RANDOM = new Random();

   private Goo() {
   }

   /// A drop of `volume` landed on her at rest point (`x`, `y`, `z`) (on the face of a cube of `layout`). False while her
   /// body field isn't ready (the caller paints it the old way).
   static boolean add(BaseGirlEntity girl, WetLayout layout, float x, float y, float z, double volume) {
      BodyField.Field f = layout == null ? null : BodyField.fieldOf(layout);
      if (f == null || !Float.isFinite(x + y + z) || volume <= 0.0) {
         return false;
      }

      Body body = BODIES.computeIfAbsent(girl, g -> new Body());
      if (body.layout != layout) {
         body.particles.clear();
         body.springs.clear();
         body.layout = layout;
      }

      // a splat: a few smaller particles round the spot (many small ones melt into one shape when drawn; one big one
      // is a disc), the first in the middle
      int pieces = (int)Math.max(1, Math.min(9, Math.round(volume / SPLAT_PIECE)));
      float spread = (float)Math.cbrt(volume * 0.75 / Math.PI) * SPREAD * 0.8F;
      for (int k = 0; k < pieces; k++) {
         Particle p = new Particle();
         float angle = RANDOM.nextFloat() * 6.2832F, out = k == 0 ? 0.0F : spread * (0.4F + 0.6F * RANDOM.nextFloat());
         // round the spot in her rest pose: any two directions across her skin there
         Vector3f n = new Vector3f();
         Particle at = new Particle();
         at.x = x;
         at.y = y;
         at.z = z;
         normalAt(f, at, n);
         Vector3f u = Math.abs(n.y) < 0.9F ? new Vector3f(0.0F, 1.0F, 0.0F).cross(n).normalize() : new Vector3f(1.0F, 0.0F, 0.0F).cross(n).normalize();
         Vector3f v = new Vector3f(n).cross(u);
         float c = (float)Math.cos(angle) * out, sn = (float)Math.sin(angle) * out;
         p.x = x + u.x * c + v.x * sn;
         p.y = y + u.y * c + v.y * sn;
         p.z = z + u.z * c + v.z * sn;
         p.volume = volume / pieces * (k == 0 ? 1.6 : 0.9);
         snap(f, p);
         body.particles.add(p);
      }

      if (body.particles.size() > MAX) {
         shrink(body);
      }

      return true;
   }

   /// Whether she has goo on her.
   static boolean has(BaseGirlEntity girl) {
      Body body = BODIES.get(girl);
      return body != null && !body.particles.isEmpty();
   }

   static void clear() {
      BODIES.clear();
   }

   static int count() {
      int n = 0;
      for (Body body : BODIES.values()) {
         n += body.particles.size();
      }

      return n;
   }

   // =====================================================================================================
   // Ticking
   // =====================================================================================================

   /// One tick of her goo with her pose of `frame` (fresh: drawn just now).
   static void tick(BaseGirlEntity girl, WetLayout layout, BodyFluid.Frame frame) {
      Body body = BODIES.get(girl);
      if (body == null || body.particles.isEmpty() && body.springs.isEmpty()) {
         return;
      }

      BodyField.Field f = BodyField.fieldOf(layout);
      if (f == null || body.layout != layout) {
         return;
      }

      body.ticks++;
      Matrix4f[] now = BodyField.partMatrices(f, frame);
      Vector3f downModel = new Matrix3f(frame.pose).invert().transform(new Vector3f(0.0F, -1.0F, 0.0F));
      if (!downModel.isFinite() || downModel.lengthSquared() < 1.0E-10F) {
         return;
      }

      downModel.normalize();
      Vector3f normal = new Vector3f(), down = new Vector3f();
      Matrix3f rot = new Matrix3f();
      List<Particle> born = new ArrayList<>();
      boolean moved = false;
      for (Particle p : body.particles) {
         int cell = cellOf(p);
         if (cell < 0 || f.partA[cell] < 0) {
            p.dead = true;   // off her (her model changed under it)
            continue;
         }

         // drying: a little less of it, less fresh
         p.volume *= p.fresh > 0.0F ? 0.99985 : 0.9993;
         p.fresh = Math.max(0.0F, p.fresh - 1.0F / 1800.0F);
         if (p.volume < GONE) {
            p.dead = true;
            continue;
         }

         Matrix4f part = now[f.partA[cell]];
         if (part == null) {
            continue;   // its part isn't drawn just now
         }

         part.get3x3(rot);
         rot.transformTranspose(downModel, down);
         if (down.lengthSquared() < 1.0E-10F) {
            continue;
         }

         down.normalize();
         normalAt(f, p, normal);
         float under = normal.dot(down);   // > 0: an underside
         float mobility = (float)Math.max(0.0, Math.min(1.0, (p.volume - STICK) / (STICK * 3.0)));
         if (under > 0.6F && p.volume > DRIP && RANDOM.nextInt(30) == 0 && p.posed) {
            drip(girl, frame, p);
            continue;
         }

         if (mobility <= 0.0F) {
            p.vx = p.vy = p.vz = 0.0F;
            continue;
         }

         // along her skin, gravity without its part into her; slowed by its own thickness
         float tx = down.x - normal.x * under, ty = down.y - normal.y * under, tz = down.z - normal.z * under;
         p.vx = (p.vx + tx * PULL * mobility) * DRAG;
         p.vy = (p.vy + ty * PULL * mobility) * DRAG;
         p.vz = (p.vz + tz * PULL * mobility) * DRAG;
         float speed = (float)Math.sqrt(p.vx * p.vx + p.vy * p.vy + p.vz * p.vz);
         if (speed > TOP_SPEED) {
            float k = TOP_SPEED / speed;
            p.vx *= k;
            p.vy *= k;
            p.vz *= k;
            speed = TOP_SPEED;
         }

         if (speed < 1.0E-6F) {
            continue;
         }

         float ox = p.x, oy = p.y, oz = p.z;
         p.x += p.vx;
         p.y += p.vy;
         p.z += p.vz;
         snap(f, p);
         int to = cellOf(p);
         if (to < 0 || f.partA[to] < 0 || Math.abs(f.dist[to]) > WetMap.CELL * 2.5F) {
            // off an edge of her (a gap below): it hangs there and drips
            p.x = ox;
            p.y = oy;
            p.z = oz;
            p.vx = p.vy = p.vz = 0.0F;
            if (p.volume > DRIP * 0.6 && p.posed && RANDOM.nextInt(12) == 0) {
               drip(girl, frame, p);
            }

            continue;
         }

         // a run leaves a trail behind it
         p.moved += speed;
         float step = p.footprint() * TRAIL_STEP;
         if (p.moved > step && p.volume > STICK * 1.5) {
            // the run's trail: a thin film painted into her cum map where it was
            p.moved = 0.0F;
            double left = p.volume * TRAIL_SHARE;
            p.volume -= left;
            WetMap map = Wetness.peekMap(girl);
            if (map != null) {
               float r = Math.max(WetMap.CELL * 1.6F, p.footprint() * 0.7F);
               map.paintCum(ox, oy, oz, r, (float)(left / FluidDrops.REF_VOLUME * BodyFluid.CUM_PER_DROP / (0.957 * Math.pow(r / WetMap.CELL, 3))));
            }
         }

         moved = true;
      }

      body.particles.addAll(born);
      if (moved || body.ticks % 20 == 0) {
         WetMap map = Wetness.peekMap(girl);
         if (map != null) {
            map.cumVersion++;   // the coating shows where the goo is now (and its drying)
         }
      }
      if (body.ticks % 2 == 0) {
         merge(body);
      }

      body.particles.removeIf(p -> p.dead);
      body.springs.removeIf(s -> s.a.dead || s.b.dead);
      if (body.particles.size() > MAX) {
         shrink(body);
      }
   }

   /// A drop lets go from `p` where it was drawn last: most of it falls, a little stays on her.
   private static void drip(BaseGirlEntity girl, BodyFluid.Frame frame, Particle p) {
      double falls = p.volume * 0.65;
      p.volume -= falls;
      float r = p.footprint() * DOME;
      Vec3 at = new Vec3(p.world[0] + p.world[3] * r + frame.camX, p.world[1] + p.world[4] * r + frame.camY, p.world[2] + p.world[5] * r + frame.camZ);
      FluidDrops.emit(at, new Vec3(0.0, -0.004, 0.0), falls, girl, 10);
   }

   /// Particles that touch flow into one (the bigger keeps its place, a little moved towards the other).
   private static void merge(Body body) {
      List<Particle> ps = body.particles;
      int n = ps.size();
      for (int i = 0; i < n; i++) {
         Particle a = ps.get(i);
         if (a.dead) {
            continue;
         }

         float fa = a.footprint();
         for (int j = i + 1; j < n; j++) {
            Particle b = ps.get(j);
            if (b.dead) {
               continue;
            }

            float dx = a.x - b.x, dy = a.y - b.y, dz = a.z - b.z;
            float reach = (fa + b.footprint()) * 0.22F;
            if (dx * dx + dy * dy + dz * dz >= reach * reach) {
               continue;
            }

            Particle big = a.volume >= b.volume ? a : b, small = big == a ? b : a;
            double total = big.volume + small.volume;
            float w = (float)(small.volume / total);
            big.x += (small.x - big.x) * w;
            big.y += (small.y - big.y) * w;
            big.z += (small.z - big.z) * w;
            big.vx = (float)((big.vx * big.volume + small.vx * small.volume) / total);
            big.vy = (float)((big.vy * big.volume + small.vy * small.volume) / total);
            big.vz = (float)((big.vz * big.volume + small.vz * small.volume) / total);
            big.fresh = (float)((big.fresh * big.volume + small.fresh * small.volume) / total);
            big.volume = total;
            small.dead = true;
            if (small == a) {
               break;
            }

            fa = a.footprint();
         }
      }
   }

   /// Too many: the smallest go into their nearest neighbour.
   private static void shrink(Body body) {
      body.particles.sort((p, q) -> Double.compare(p.volume, q.volume));
      while (body.particles.size() > MAX * 0.9) {
         Particle small = body.particles.remove(0);
         Particle best = null;
         float bestD = Float.MAX_VALUE;
         for (Particle p : body.particles) {
            float dx = p.x - small.x, dy = p.y - small.y, dz = p.z - small.z;
            float d = dx * dx + dy * dy + dz * dz;
            if (d < bestD) {
               bestD = d;
               best = p;
            }
         }

         if (best != null) {
            best.volume += small.volume;
         }

         small.dead = true;
      }

      body.springs.removeIf(s -> s.a.dead || s.b.dead);
   }

   /// Paints her particles as they lie now into her cum map's live layer ([WetMap#live]), which goes up with her cum:
   /// the goo is drawn as a coating on her skin by her wet overlay (wet.fsh), the particles only move it.
   static void paintLive(BaseGirlEntity girl, WetMap map) {
      for (int z = map.liveMinZ; z <= map.liveMaxZ; z++) {
         for (int y = map.liveMinY; y <= map.liveMaxY; y++) {
            for (int x = map.liveMinX; x <= map.liveMaxX; x++) {
               int i = WetMap.cell(x, y, z);
               map.live[i] = 0.0F;
               map.liveFresh[i] = 0.0F;
            }
         }
      }

      map.liveMinX = map.liveMinY = map.liveMinZ = Integer.MAX_VALUE;
      map.liveMaxX = map.liveMaxY = map.liveMaxZ = -1;
      map.anyLive = false;
      Body body = BODIES.get(girl);
      if (body == null || body.particles.isEmpty() || body.layout != map.layout) {
         return;
      }

      for (Particle p : body.particles) {
         float r = Math.max(WetMap.CELL * 1.8F, p.footprint() * 0.9F);
         float cells = r / WetMap.CELL;
         float peak = (float)(p.volume / FluidDrops.REF_VOLUME * BodyFluid.CUM_PER_DROP / (0.957 * cells * cells * cells));
         float cx = (p.x - WetMap.MIN_X) / WetMap.CELL, cy = (p.y - WetMap.MIN_Y) / WetMap.CELL, cz = (p.z - WetMap.MIN_Z) / WetMap.CELL;
         int x0 = Math.max(0, (int)Math.floor(cx - cells)), x1 = Math.min(WetMap.GX - 1, (int)Math.ceil(cx + cells));
         int y0 = Math.max(0, (int)Math.floor(cy - cells)), y1 = Math.min(WetMap.GY - 1, (int)Math.ceil(cy + cells));
         int z0 = Math.max(0, (int)Math.floor(cz - cells)), z1 = Math.min(WetMap.GZ - 1, (int)Math.ceil(cz + cells));
         for (int z = z0; z <= z1; z++) {
            for (int y = y0; y <= y1; y++) {
               for (int x = x0; x <= x1; x++) {
                  float dx = x + 0.5F - cx, dy = y + 0.5F - cy, dz = z + 0.5F - cz;
                  float d = (dx * dx + dy * dy + dz * dz) / (cells * cells);
                  if (d >= 1.0F) {
                     continue;
                  }

                  float add = peak * (1.0F - d) * (1.0F - d);
                  int i = WetMap.cell(x, y, z);
                  float before = map.live[i];
                  map.live[i] = Math.min(1.5F, before + add);
                  map.liveFresh[i] = (map.liveFresh[i] * before + p.fresh * add) / Math.max(1.0E-5F, before + add);
               }
            }
         }

         map.liveMinX = Math.min(map.liveMinX, x0);
         map.liveMinY = Math.min(map.liveMinY, y0);
         map.liveMinZ = Math.min(map.liveMinZ, z0);
         map.liveMaxX = Math.max(map.liveMaxX, x1);
         map.liveMaxY = Math.max(map.liveMaxY, y1);
         map.liveMaxZ = Math.max(map.liveMaxZ, z1);
         map.anyLive = true;
      }
   }

   // =====================================================================================================
   // Posing (each frame, before it is drawn) and strings
   // =====================================================================================================

   /// Places her particles where she is drawn in `frame` (world, relative to the frame's camera), updates her strings,
   /// and hands each sphere to `out` (camera relative to `camera`): x y z radius freshness.
   static void pose(BaseGirlEntity girl, WetLayout layout, BodyFluid.Frame frame, Vec3 camera, SphereSink out) {
      pose(girl, layout, frame, camera, out, true);
   }

   /// As [#pose(BaseGirlEntity, WetLayout, BodyFluid.Frame, Vec3, SphereSink)]; `particles` false: her strings only (the
   /// particles are drawn as her coating).
   static void pose(BaseGirlEntity girl, WetLayout layout, BodyFluid.Frame frame, Vec3 camera, SphereSink out, boolean particles) {
      Body body = BODIES.get(girl);
      BodyField.Field f = layout == null ? null : BodyField.fieldOf(layout);
      if (body == null || f == null || body.layout != layout) {
         return;
      }

      Matrix4f[] now = BodyField.partMatrices(f, frame);
      Matrix4f toWorld = new Matrix4f(frame.pose);
      Vector3f p = new Vector3f(), q = new Vector3f(), n = new Vector3f(), m = new Vector3f();
      float shiftX = (float)(frame.camX - camera.x), shiftY = (float)(frame.camY - camera.y), shiftZ = (float)(frame.camZ - camera.z);
      for (Particle particle : body.particles) {
         particle.posed = false;
         int cell = cellOf(particle);
         if (cell < 0 || f.partA[cell] < 0) {
            continue;
         }

         int a = f.partA[cell], b = f.partB[cell];
         Matrix4f ma = now[a], mb = b >= 0 ? now[b] : null;
         float wa = (f.weightA[cell] & 0xFF) / 255.0F;
         if (ma == null) {
            if (mb == null) {
               continue;
            }

            ma = mb;
            wa = 1.0F;
         } else if (mb == null) {
            wa = 1.0F;
         }

         normalAt(f, particle, n);
         ma.transformPosition(particle.x, particle.y, particle.z, p);
         ma.transformDirection(n.x, n.y, n.z, m);
         if (wa < 0.999F) {
            mb.transformPosition(particle.x, particle.y, particle.z, q);
            p.lerp(q, 1.0F - wa);
            Vector3f nb = mb.transformDirection(n.x, n.y, n.z, new Vector3f());
            m.lerp(nb, 1.0F - wa);
         }

         toWorld.transformPosition(p);
         toWorld.transformDirection(m);
         if (!p.isFinite() || m.lengthSquared() < 1.0E-12F) {
            continue;
         }

         m.normalize();
         particle.world[0] = p.x;
         particle.world[1] = p.y;
         particle.world[2] = p.z;
         particle.world[3] = m.x;
         particle.world[4] = m.y;
         particle.world[5] = m.z;
         particle.posed = true;
         // a flat ellipsoid lying on her skin: its footprint wide, its height low (the half in her is hidden by her)
         float foot = particle.footprint();
         if (particles) {
            out.sphere(p.x + shiftX, p.y + shiftY, p.z + shiftZ, foot, m.x, m.y, m.z, foot * DOME, particle.fresh);
         }
      }

      strings(girl, body, frame, shiftX, shiftY, shiftZ, out);
   }

   /// Makes strings where goo on two of her parts touches, stretches and snaps them, and draws them as rows of small
   /// spheres (thinner in the middle, sagging).
   private static void strings(BaseGirlEntity girl, Body body, BodyFluid.Frame frame, float sx, float sy, float sz, SphereSink out) {
      List<Particle> ps = body.particles;
      // new strings: particles of different parts that touch now (once in a while)
      if (body.ticks % 5 == 0 && body.springs.size() < 40) {
         for (int i = 0; i < ps.size(); i++) {
            Particle a = ps.get(i);
            if (!a.posed || a.links >= 2) {
               continue;
            }

            for (int j = i + 1; j < ps.size(); j++) {
               Particle b = ps.get(j);
               if (!b.posed || b.links >= 2 || Math.abs(a.x - b.x) + Math.abs(a.y - b.y) + Math.abs(a.z - b.z) < (a.footprint() + b.footprint()) * 1.5F) {
                  continue;   // neighbours on the same spot of her are one goo, not a string
               }

               float d = dist(a, b);
               if (d < (a.footprint() + b.footprint()) * 0.9F && !linked(body, a, b)) {
                  body.springs.add(new Spring(a, b, Math.max(d, 0.01F)));
                  a.links++;
                  b.links++;
                  break;
               }
            }
         }
      }

      for (Iterator<Spring> it = body.springs.iterator(); it.hasNext(); ) {
         Spring s = it.next();
         if (!s.a.posed || !s.b.posed) {
            continue;
         }

         s.length = dist(s.a, s.b);
         double goo = Math.min(s.a.volume, s.b.volume) * STRING_SHARE;
         float thick = (float)Math.sqrt(goo / (Math.PI * Math.max(0.01F, s.length)));
         if (s.length > SNAP || thick < 0.0025F) {
            // it snaps: the middle falls
            it.remove();
            s.a.links--;
            s.b.links--;
            Vec3 mid = new Vec3((s.a.world[0] + s.b.world[0]) * 0.5 + frame.camX, (s.a.world[1] + s.b.world[1]) * 0.5 + frame.camY,
               (s.a.world[2] + s.b.world[2]) * 0.5 + frame.camZ);
            FluidDrops.emit(mid, new Vec3(0.0, -0.01, 0.0), goo * 0.4, girl, 6);
            s.a.volume -= goo * 0.2;
            s.b.volume -= goo * 0.2;
            continue;
         }

         if (s.length < s.rest * 1.3F) {
            continue;   // not pulled apart: the goo between them is just goo
         }

         // a sagging, thinning row of spheres from end to end
         float sag = Math.min(0.06F, s.length * 0.22F) * (1.0F - Math.min(1.0F, s.length / SNAP) * 0.6F);
         int count = Math.max(4, Math.min(28, (int)Math.ceil(s.length / Math.max(0.003F, thick * 1.1F))));
         float fresh = (s.a.fresh + s.b.fresh) * 0.5F;
         for (int k = 1; k < count; k++) {
            float t = (float)k / count;
            float x = s.a.world[0] + (s.b.world[0] - s.a.world[0]) * t;
            float y = s.a.world[1] + (s.b.world[1] - s.a.world[1]) * t - sag * 4.0F * t * (1.0F - t);
            float z = s.a.world[2] + (s.b.world[2] - s.a.world[2]) * t;
            float radius = thick * (1.0F - 0.55F * (float)Math.sin(Math.PI * t)) * 1.2F;
            out.sphere(x + sx, y + sy, z + sz, radius, 0.0F, 1.0F, 0.0F, radius, fresh);
         }
      }
   }

   private static boolean linked(Body body, Particle a, Particle b) {
      for (Spring s : body.springs) {
         if (s.a == a && s.b == b || s.a == b && s.b == a) {
            return true;
         }
      }

      return false;
   }

   private static float dist(Particle a, Particle b) {
      float dx = a.world[0] - b.world[0], dy = a.world[1] - b.world[1], dz = a.world[2] - b.world[2];
      return (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
   }

   /// Receives the spheres to draw.
   interface SphereSink {
      /// A particle: camera relative centre, radius along her skin, the normal out of her skin (world), half its height
      /// along it (a string's bead: round, half height = radius), freshness.
      void sphere(float x, float y, float z, float radius, float nx, float ny, float nz, float half, float fresh);
   }

   // =====================================================================================================
   // Her skin
   // =====================================================================================================

   static int cellOf(Particle p) {
      int gx = (int)Math.floor((p.x - WetMap.MIN_X) / WetMap.CELL), gy = (int)Math.floor((p.y - WetMap.MIN_Y) / WetMap.CELL),
         gz = (int)Math.floor((p.z - WetMap.MIN_Z) / WetMap.CELL);
      return gx < 0 || gy < 0 || gz < 0 || gx >= WetMap.GX || gy >= WetMap.GY || gz >= WetMap.GZ ? -1 : WetMap.cell(gx, gy, gz);
   }

   /// The way out of her skin at `p`, read smoothly from her body field.
   static void normalAt(BodyField.Field f, Particle p, Vector3f out) {
      float e = WetMap.CELL;
      out.set(BodyField.distanceAt(f, p.x + e, p.y, p.z) - BodyField.distanceAt(f, p.x - e, p.y, p.z),
         BodyField.distanceAt(f, p.x, p.y + e, p.z) - BodyField.distanceAt(f, p.x, p.y - e, p.z),
         BodyField.distanceAt(f, p.x, p.y, p.z + e) - BodyField.distanceAt(f, p.x, p.y, p.z - e));
      if (out.lengthSquared() > 1.0E-14F) {
         out.normalize();
      } else {
         out.set(0.0F, 1.0F, 0.0F);
      }
   }

   /// Onto her skin: along her field's gradient to where its distance is zero.
   static void snap(BodyField.Field f, Particle p) {
      Vector3f n = new Vector3f();
      for (int k = 0; k < 2; k++) {
         float d = BodyField.distanceAt(f, p.x, p.y, p.z);
         if (Math.abs(d) > BodyField.BAND * 0.95F) {
            return;   // outside her field: left where it is
         }

         normalAt(f, p, n);
         p.x -= n.x * d;
         p.y -= n.y * d;
         p.z -= n.z * d;
      }
   }
}
