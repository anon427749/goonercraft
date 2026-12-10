package com.goonercraft.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.goonercraft.boss.Telegraph;
import com.goonercraft.networking.BossFxPacket;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import com.goonercraft.entity.GalathEntity;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/// CLIENT: the bosses' attack warnings ([Telegraph]), drawn by the world, not by the boss (they show while she is off
/// screen) and timed in game ticks (no drift when the game lags). A ground warning is a glowing outline of exactly the
/// area that will be hit, with a fill growing from its source until it reaches the outline: the moment it is full, it
/// hits, with a bright flash. A breath or beam glows steadily while it hurts. Also the camera shake and hit sparks of
/// [BossFxPacket]. Game-bus listener, registered in `RenderHandler`.
public class BossFxRenderer {
   static final List<Telegraph> LIVE = new ArrayList<>();
   static final List<long[]> CANCELLED = new ArrayList<>();         // id, game time it was called off
   /// Warnings whose impact was already shown (AmalythVfx#impact).
   static final java.util.Set<Integer> HIT = new java.util.HashSet<>();
   static final int SIDES = 48;
   static final float LIFT = 0.04F;
   static float shake;
   static int shakeTicks;
   static int shakeLength;
   static final RandomSource RANDOM = RandomSource.create();

   /// A short camera shake of `strength` over `ticks` (a stronger one already running wins): the bosses' impacts, and
   /// the harder thrusts of a scene while his edge meter is in the red ([com.goonercraft.entity.GirlScenes]).
   public static void kick(float strength, int ticks) {
      if (strength > shake * shakeTicks / Math.max(1.0F, shakeLength)) {
         shake = strength;
         shakeTicks = ticks;
         shakeLength = ticks;
      }
   }

   /// The warnings drawn now (dev: the fight check's player jumps the low ones he sees).
   public static List<Telegraph> live() {
      return List.copyOf(LIVE);
   }

   public static void onPacket(int kind, Telegraph telegraph, int id, Vec3 at, float radius, float strength, int ticks, int colour) {
      Minecraft mc = Minecraft.getInstance();
      mc.execute(() -> {
         if (mc.level == null) {
            return;
         }
         switch (kind) {
            case BossFxPacket.TELEGRAPH -> LIVE.add(telegraph);
            case BossFxPacket.CANCEL -> CANCELLED.add(new long[]{id, mc.level.getGameTime()});
            case BossFxPacket.SHAKE -> {
               if (mc.player != null) {
                  double d = mc.player.position().distanceTo(at);
                  float s = strength * (float)Math.max(0.0, 1.0 - d / Math.max(1.0, radius));
                  if (s > shake * shakeTicks / Math.max(1.0F, shakeLength)) {
                     shake = s;
                     shakeTicks = ticks;
                     shakeLength = ticks;
                  }
               }
            }
            case BossFxPacket.RIDE -> AmalythVfx.ride(id, ticks, at);
            case BossFxPacket.SPARK -> {
               DustParticleOptions dust = new DustParticleOptions(colour, 1.0F);
               for (int i = 0; i < ticks; i++) {
                  double vx = RANDOM.nextGaussian() * 0.25, vy = RANDOM.nextDouble() * 0.3, vz = RANDOM.nextGaussian() * 0.25;
                  mc.level.addParticle(i % 3 == 0 ? ParticleTypes.CRIT : dust, at.x, at.y, at.z, vx, vy, vz);
               }
            }
            default -> {
            }
         }
      });
   }

   @SubscribeEvent
   public void onCamera(ViewportEvent.ComputeCameraAngles event) {
      if (shakeTicks <= 0) {
         return;
      }
      float left = (shakeTicks - (float)event.getPartialTick()) / Math.max(1, shakeLength);
      float s = shake * Math.max(0.0F, left) * 10.0F;
      event.setPitch(event.getPitch() + (RANDOM.nextFloat() - 0.5F) * s);
      event.setYaw(event.getYaw() + (RANDOM.nextFloat() - 0.5F) * s);
   }

   @SubscribeEvent
   public void onTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
      if (shakeTicks > 0) {
         shakeTicks--;
      }
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         LIVE.clear();
         CANCELLED.clear();
         return;
      }
      long now = mc.level.getGameTime();
      LIVE.removeIf(t -> now > t.end() + Telegraph.FADE || now < t.start - 200);
      GROUND.clear();
      for (Telegraph t : LIVE) {
         boolean cancelled = CANCELLED.stream().anyMatch(c -> c[0] == t.id);
         if ((t.shape == Telegraph.CIRCLE || t.shape == Telegraph.LINE) && !cancelled && now >= t.impact() && now < t.impact() + 3 && HIT.add(t.id)) {
            if (t.shape == Telegraph.CIRCLE) {
               AmalythVfx.impact(t.a, t.r1, t.colour);
            } else {
               AmalythVfx.impactLine(t.a, t.b, t.r1, t.colour);
            }
            if (t.colour == GalathEntity.CHARM || t.colour == GalathEntity.SHADOW || t.colour == GalathEntity.HELLFIRE) {
               impactSound(mc, t);   // Galath's (Amalyth's fight plays its own blasts)
            }
         }
      }
      HIT.removeIf(id -> LIVE.stream().noneMatch(t -> t.id == id));
      CANCELLED.removeIf(c -> now > c[1] + Telegraph.FADE);
   }

   /// The blast of a warning going off, where it goes off (its flash had none): a boom for a circle, bigger the wider
   /// it is, a rush along a line.
   static void impactSound(Minecraft mc, Telegraph t) {
      var random = mc.level.getRandom();
      float vary = 0.94F + random.nextFloat() * 0.12F;
      if (t.shape == Telegraph.CIRCLE) {
         float size = Mth.clamp(t.r1 / 3.0F, 0.4F, 2.0F);
         mc.level.playLocalSound(t.a.x, t.a.y + 0.5, t.a.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.HOSTILE,
            0.6F + 0.4F * size, (1.5F - 0.3F * size) * vary, false);
         mc.level.playLocalSound(t.a.x, t.a.y + 0.5, t.a.z, net.minecraft.sounds.SoundEvents.MACE_SMASH_GROUND, net.minecraft.sounds.SoundSource.HOSTILE,
            1.0F, 0.9F * vary, false);
      } else {
         Vec3 mid = t.a.add(t.b).scale(0.5);
         mc.level.playLocalSound(mid.x, mid.y + 0.5, mid.z, net.minecraft.sounds.SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), net.minecraft.sounds.SoundSource.HOSTILE,
            1.2F, 0.8F * vary, false);
         mc.level.playLocalSound(mid.x, mid.y + 0.5, mid.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.HOSTILE,
            0.5F, 1.4F * vary, false);
      }
   }

   @SubscribeEvent
   public void onSubmit(SubmitCustomGeometryEvent event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || LIVE.isEmpty()) {
         return;
      }
      CameraRenderState camera = event.getLevelRenderState().cameraRenderState;
      float now = mc.level.getGameTime() + camera.cameraEntityPartialTicks;
      Iterator<Telegraph> it = LIVE.iterator();
      while (it.hasNext()) {
         Telegraph t = it.next();
         float fade = 1.0F;
         for (long[] c : CANCELLED) {
            if (c[0] == t.id) {
               fade = Math.max(0.0F, 1.0F - (now - c[1]) / Telegraph.FADE);
            }
         }
         if (fade > 0.0F) {
            this.draw(event, t, now, camera.pos, fade);
         }
      }
   }

   /// One telegraph at time `now`: before impact a dim fill, a pulsing outline and the fill growing towards it; at
   /// impact a bright flash, a steady glow while it stays active, then a fade.
   void draw(SubmitCustomGeometryEvent event, Telegraph t, float now, Vec3 camera, float fade) {
      float age = now - t.start;
      if (age < 0.0F) {
         return;
      }
      float toImpact = t.warn - age;
      float progress = Mth.clamp(age / t.warn, 0.0F, 1.0F);
      float sinceImpact = -toImpact;
      float base;
      float outline;
      float fill;
      if (toImpact > 0.0F) {
         float pulse = 0.5F + 0.5F * Mth.sin(age * (0.35F + 0.9F * progress));   // faster as it nears
         base = 0.12F + 0.1F * progress;
         outline = 0.55F + 0.45F * pulse;
         fill = 0.45F + 0.35F * progress;
      } else if (sinceImpact < Math.max(1, t.active)) {
         float flash = Math.max(0.0F, 1.0F - sinceImpact / 4.0F);
         base = 0.55F + 0.45F * flash + (t.active > 1 ? 0.1F * Mth.sin(now * 1.7F) : 0.0F);
         outline = 1.0F;
         fill = 0.0F;
         progress = 1.0F;
      } else {
         float out = Math.max(0.0F, 1.0F - (sinceImpact - Math.max(1, t.active)) / Telegraph.FADE);
         base = 0.35F * out;
         outline = 0.6F * out;
         fill = 0.0F;
      }
      base *= fade;
      outline *= fade;
      fill *= fade;
      int c = t.colour;
      float r = (c >> 16 & 255) / 255.0F, g = (c >> 8 & 255) / 255.0F, b = (c & 255) / 255.0F;
      boolean white = toImpact <= 0.0F && sinceImpact < 3.0F;            // the flash runs white hot
      Vec3 a = t.a.subtract(camera);
      Vec3 e = t.b.subtract(camera);
      PoseStack poseStack = event.getPoseStack();
      switch (t.shape) {
         case Telegraph.CIRCLE, Telegraph.RING, Telegraph.LINE, Telegraph.CONE ->
            this.tiles(event, poseStack, t, camera, base, outline, fill, progress, r, g, b, white, toImpact > 0.0F);
         case Telegraph.BEAM -> {
            float width = toImpact > 0.0F ? 0.06F + 0.06F * progress : t.r1 * 2.0F;    // a thin aim line, then the real beam
            this.beam(event, a, e, width, r, g, b, toImpact > 0.0F ? outline * 0.8F : base, white);
            if (toImpact <= 0.0F) {
               this.beam(event, a, e, width * 0.35F, 1.0F, 1.0F, 1.0F, base * 0.8F, false);
            }
         }
         default -> {
         }
      }
   }

   /// Tiles a block holds per side: the warning is drawn in pixels of this size, like the world it lies on.
   static final int PER_BLOCK = 4;
   static final float TILE = 1.0F / PER_BLOCK;
   /// The top of the ground in each block column near a warning (cleared every tick: blocks may change).
   static final java.util.Map<Long, Float> GROUND = new java.util.HashMap<>();

   /// The ground's top in this column, within a few blocks of `y` (NaN: none, open air or void).
   static float ground(net.minecraft.world.level.Level level, int x, int z, double y) {
      long key = ((long)x << 32) ^ (z & 0xFFFFFFFFL) ^ (((long)Math.floor(y) & 0x3FFL) << 54);
      Float cached = GROUND.get(key);
      if (cached != null) {
         return cached;
      }
      float top = Float.NaN;
      net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
      for (int by = (int)Math.floor(y) + 2; by >= (int)Math.floor(y) - 4; by--) {
         pos.set(x, by, z);
         var shape = level.getBlockState(pos).getCollisionShape(level, pos);
         if (!shape.isEmpty()) {
            top = (float)(by + shape.max(net.minecraft.core.Direction.Axis.Y));
            break;
         }
      }
      GROUND.put(key, top);
      return top;
   }

   /// Where a ground point lies in a warning: {inside 0/1, distance to its edge (blocks), how far from its source the
   /// fill reaches it (0..1)}.
   static float[] where(Telegraph t, double x, double z) {
      double dx = x - t.a.x, dz = z - t.a.z, flat = Math.sqrt(dx * dx + dz * dz);
      switch (t.shape) {
         case Telegraph.CIRCLE -> {
            return new float[]{flat <= t.r1 ? 1 : 0, (float)(t.r1 - flat), (float)(flat / Math.max(0.01, t.r1))};
         }
         case Telegraph.RING -> {
            boolean in = flat >= t.r1 && flat <= t.r2;
            return new float[]{in ? 1 : 0, (float)Math.min(flat - t.r1, t.r2 - flat), (float)((flat - t.r1) / Math.max(0.01, t.r2 - t.r1))};
         }
         case Telegraph.LINE -> {
            double lx = t.b.x - t.a.x, lz = t.b.z - t.a.z, len = Math.sqrt(lx * lx + lz * lz);
            double along = len < 1.0E-4 ? 0.0 : (dx * lx + dz * lz) / len;
            double across = len < 1.0E-4 ? flat : Math.abs(dx * lz - dz * lx) / len;
            boolean in = along >= 0.0 && along <= len && across <= t.r1;
            return new float[]{in ? 1 : 0, (float)Math.min(t.r1 - across, Math.min(along, len - along)), (float)(along / Math.max(0.01, len))};
         }
         default -> {   // CONE: r1 is the half angle in degrees
            double lx = t.b.x - t.a.x, lz = t.b.z - t.a.z, len = Math.sqrt(lx * lx + lz * lz);
            if (flat < 1.0E-4) {
               return new float[]{1, 0, 0};
            }
            double cos = (dx * lx + dz * lz) / (flat * Math.max(1.0E-4, len));
            double angle = Math.toDegrees(Math.acos(Mth.clamp(cos, -1.0, 1.0)));
            boolean in = flat <= len && angle <= t.r1;
            double side = flat * Math.sin(Math.toRadians(Math.max(0.0, t.r1 - angle)));
            return new float[]{in ? 1 : 0, (float)Math.min(len - flat, side), (float)(flat / Math.max(0.01, len))};
         }
      }
   }

   /// A ground warning as pixel tiles lying on the blocks under it (each tile on its own column's top, one layer, so
   /// steps and slopes don't cut it and nothing fights for the same depth): a dim floor, the fill growing from the source
   /// with a bright front, a pulsing border two tiles wide, a little dither so it reads as pixels. At impact it flashes.
   void tiles(SubmitCustomGeometryEvent event, PoseStack poseStack, Telegraph t, Vec3 camera, float base, float outline, float fill,
      float progress, float r, float g, float b, boolean white, boolean warning) {
      Minecraft mc = Minecraft.getInstance();
      double length = Math.hypot(t.b.x - t.a.x, t.b.z - t.a.z);
      double reach = switch (t.shape) {
         case Telegraph.CIRCLE -> t.r1;
         case Telegraph.RING -> t.r2;
         case Telegraph.LINE -> length + t.r1;
         default -> length;
      };
      int x0 = (int)Math.floor((t.a.x - reach) * PER_BLOCK), x1 = (int)Math.ceil((t.a.x + reach) * PER_BLOCK);
      int z0 = (int)Math.floor((t.a.z - reach) * PER_BLOCK), z1 = (int)Math.ceil((t.a.z + reach) * PER_BLOCK);
      if ((long)(x1 - x0) * (z1 - z0) > 60000L) {
         return;
      }
      float[] buf = new float[4096];
      int n = 0;
      float border = 2 * TILE;
      for (int ix = x0; ix < x1; ix++) {
         for (int iz = z0; iz < z1; iz++) {
            double cx = (ix + 0.5) * TILE, cz = (iz + 0.5) * TILE;
            float[] w = where(t, cx, cz);
            if (w[0] < 0.5F) {
               continue;
            }
            float top = ground(mc.level, Mth.floor(cx), Mth.floor(cz), t.a.y);
            if (Float.isNaN(top)) {
               continue;
            }
            float dither = 0.84F + 0.16F * (((ix * 73856093) ^ (iz * 19349663)) >>> 8 & 7) / 7.0F;
            float light = base;
            if (warning && fill > 0.0F && w[2] <= progress) {
               light = Math.max(light, fill * 0.55F * (w[2] > progress - 0.07F ? 1.7F : 1.0F));
            }
            if (w[1] < border) {
               light = Math.max(light, outline);
            }
            light *= dither;
            if (light <= 0.004F) {
               continue;
            }
            if (n + 4 > buf.length) {
               buf = java.util.Arrays.copyOf(buf, buf.length * 2);
            }
            buf[n] = (float)(ix * TILE);
            buf[n + 1] = (float)(iz * TILE);
            buf[n + 2] = top;
            buf[n + 3] = light;
            n += 4;
         }
      }
      if (n == 0) {
         return;
      }
      final float[] tiles = buf;
      final int count = n;
      event.getSubmitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, v) -> {
         for (int i = 0; i < count; i += 4) {
            double x = tiles[i] - camera.x, z = tiles[i + 1] - camera.z, y = tiles[i + 2] - camera.y;
            double lift = 0.015 + 0.0012 * Math.sqrt(x * x + y * y + z * z);   // farther away a little higher: no depth fight
            double yy = y + lift, gap = 0.012;                                   // a hairline between tiles: pixels
            double xa = x + gap, xb = x + TILE - gap, za = z + gap, zb = z + TILE - gap;
            float light = tiles[i + 3];
            put(v, pose, xa, yy, za, r, g, b, light, white);
            put(v, pose, xa, yy, zb, r, g, b, light, white);
            put(v, pose, xb, yy, zb, r, g, b, light, white);
            put(v, pose, xb, yy, za, r, g, b, light, white);
         }
      });
   }

   static void put(VertexConsumer v, PoseStack.Pose pose, double x, double y, double z, float r, float g, float b, float light, boolean white) {
      float k = Mth.clamp(light, 0.0F, 1.0F);
      float w = white ? 0.6F : 0.0F;
      v.addVertex(pose, (float)x, (float)y, (float)z).setColor((int)(255 * k * (r + (1 - r) * w)), (int)(255 * k * (g + (1 - g) * w)),
         (int)(255 * k * (b + (1 - b) * w)), 255);
   }

   /// A flat ring between `inner` and `outer` (a disc when `inner` is 0) on the ground at `c`.
   void disc(SubmitCustomGeometryEvent event, PoseStack poseStack, Vec3 c, float inner, float outer, float r, float g, float b, float light, boolean white) {
      if (outer <= inner || light <= 0.004F) {
         return;
      }
      double y = c.y + LIFT;
      event.getSubmitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, v) -> {
         for (int i = 0; i < SIDES; i++) {
            double a0 = Math.PI * 2 * i / SIDES, a1 = Math.PI * 2 * (i + 1) / SIDES;
            for (double[] q : new double[][]{{inner, a0}, {inner, a1}, {outer, a1}, {outer, a0}}) {
               put(v, pose, c.x + Math.cos(q[1]) * q[0], y, c.z + Math.sin(q[1]) * q[0], r, g, b, light, white);
            }
            for (double[] q : new double[][]{{outer, a0}, {outer, a1}, {inner, a1}, {inner, a0}}) {      // both sides
               put(v, pose, c.x + Math.cos(q[1]) * q[0], y, c.z + Math.sin(q[1]) * q[0], r, g, b, light, white);
            }
         }
      });
   }

   /// The lane from `from` to `to`, `half` wide on each side, between fractions `f0` and `f1` of its length.
   void lane(SubmitCustomGeometryEvent event, PoseStack poseStack, Vec3 from, Vec3 to, float half, float f0, float f1, float r, float g, float b, float light, boolean white) {
      if (f1 <= f0 || light <= 0.004F) {
         return;
      }
      Vec3 d = new Vec3(to.x - from.x, 0.0, to.z - from.z);
      Vec3 side = new Vec3(-d.z, 0.0, d.x).normalize().scale(half);
      Vec3 s = from.add(d.scale(f0)), e = from.add(d.scale(f1));
      double y = from.y + LIFT;
      event.getSubmitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, v) -> {
         Vec3[] q = {s.subtract(side), s.add(side), e.add(side), e.subtract(side)};
         for (int i = 0; i < 4; i++) {
            put(v, pose, q[i].x, y, q[i].z, r, g, b, light, white);
         }
         for (int i = 3; i >= 0; i--) {
            put(v, pose, q[i].x, y, q[i].z, r, g, b, light, white);
         }
      });
   }

   void laneEdges(SubmitCustomGeometryEvent event, PoseStack poseStack, Vec3 from, Vec3 to, float half, float r, float g, float b, float light, boolean white) {
      Vec3 d = new Vec3(to.x - from.x, 0.0, to.z - from.z);
      Vec3 side = new Vec3(-d.z, 0.0, d.x).normalize();
      for (int k = -1; k <= 1; k += 2) {
         Vec3 off = side.scale(k * (half - 0.07));
         this.lane(event, poseStack, from.add(off), to.add(off), 0.07F, 0.0F, 1.0F, r, g, b, light, white);
      }
      Vec3 tip = to.subtract(d.normalize().scale(0.07));
      this.lane(event, poseStack, tip.subtract(side.scale(half)), tip.add(side.scale(half)), 0.07F, 0.0F, 1.0F, r, g, b, light, white);
   }

   /// A wedge from `from` towards `to`, `half` degrees to each side, between fractions `f0` and `f1` of its length.
   void wedge(SubmitCustomGeometryEvent event, PoseStack poseStack, Vec3 from, Vec3 to, float half, float f0, float f1, float r, float g, float b, float light, boolean white) {
      if (f1 <= f0 || light <= 0.004F) {
         return;
      }
      double length = Math.hypot(to.x - from.x, to.z - from.z);
      double heading = Math.atan2(to.z - from.z, to.x - from.x);
      double spread = Math.toRadians(half);
      int steps = Math.max(6, (int)(half / 4));
      double y = from.y + LIFT;
      double n = length * f0, f = length * f1;
      event.getSubmitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, v) -> {
         for (int i = 0; i < steps; i++) {
            double a0 = heading - spread + 2 * spread * i / steps, a1 = heading - spread + 2 * spread * (i + 1) / steps;
            double[][] q = {{n, a0}, {n, a1}, {f, a1}, {f, a0}};
            for (double[] p : q) {
               put(v, pose, from.x + Math.cos(p[1]) * p[0], y, from.z + Math.sin(p[1]) * p[0], r, g, b, light, white);
            }
            for (int j = 3; j >= 0; j--) {
               put(v, pose, from.x + Math.cos(q[j][1]) * q[j][0], y, from.z + Math.sin(q[j][1]) * q[j][0], r, g, b, light, white);
            }
         }
      });
   }

   /// A beam: two crossed quads `width` wide (exactly the width that hurts).
   void beam(SubmitCustomGeometryEvent event, Vec3 from, Vec3 to, float width, float r, float g, float b, float light, boolean white) {
      if (light <= 0.004F) {
         return;
      }
      Vec3 dir = to.subtract(from).normalize();
      Vec3 up = Math.abs(dir.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
      Vec3 p = dir.cross(up).normalize().scale(width / 2.0);
      Vec3 q = dir.cross(p).normalize().scale(width / 2.0);
      event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), RenderTypes.lightning(), (pose, v) -> {
         for (Vec3 side : new Vec3[]{p, q}) {
            Vec3[] c = {from.subtract(side), from.add(side), to.add(side), to.subtract(side)};
            for (Vec3 x : c) {
               put(v, pose, x.x, x.y, x.z, r, g, b, light, white);
            }
            for (int j = 3; j >= 0; j--) {
               put(v, pose, c[j].x, c[j].y, c[j].z, r, g, b, light, white);
            }
         }
      });
   }
}
