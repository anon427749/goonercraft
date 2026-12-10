package com.goonercraft.client.renderer;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.EnergyBallEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.networking.GalathVfxPacket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// CLIENT: Galath's effects in 3D. The same beats, curves and particle maths as the workbench preview
/// (`tools/workbench/vfx.js`, ported from pixelfx, MIT, see `tools/workbench/vfx/PIXELFX_LICENSE.txt`), started by the
/// `vfx:<name>` markers of her animation file; `sfx:<name>` markers play layered vanilla sounds by id with a little
/// pitch variation. Everything is drawn as position-colour quads in her post render pass: cubes for particles, strips for
/// trails and tubes for the beam. Sizes are model pixels (16 to the block). [#cube] rebuilds her model piece by piece for
/// the summon and takes it apart for the desummon.
public final class GalathVfx {
   private static final float[][] RAMP = {{0.10F, 0.04F, 0.13F}, {0.23F, 0.07F, 0.25F}, {0.42F, 0.11F, 0.30F}, {0.60F, 0.18F, 0.24F}, {0.77F, 0.29F, 0.42F}, {0.94F, 0.65F, 0.75F}, {1.0F, 1.0F, 1.0F}};
   private static final float R = 19.0F, R2 = 16.6F, RI = 11.5F, BEAM_W = 5.2F, TOP = 120.0F;
   private static final float BUILD_FROM = 0.45F, BUILD_TO = 1.65F, HUSH = 1.72F, FUSE = 1.9F, SETTLE = 2.25F, GONE = 2.9F;
   private static final float LEAVE_FROM = 0.85F, LEAVE_TO = 2.1F, BURN = 0.45F, DESUMMON_END = 2.8F;
   private static final String[] TRAIL_BONES = {"head", "torso", "hip", "armL", "armR", "lowerArmL", "lowerArmR", "legL", "legR", "shinL", "shinR", "wingR", "wingL"};

   private record Cue(String id, float volume, float pitch, int delayMs) {
   }

   private static final Map<String, Cue[]> SOUNDS = new HashMap<>();

   private static void sound(String marker, Cue... cues) {
      SOUNDS.put(marker, cues);
   }

   static {
      sound("sfx:s_open", new Cue("block.respawn_anchor.charge", 0.55F, 0.7F, 0), new Cue("block.enchantment_table.use", 0.7F, 0.85F, 0));
      sound("sfx:s_build", new Cue("block.beacon.ambient", 0.7F, 1.15F, 0));
      sound("sfx:s_rise", new Cue("block.beacon.activate", 0.8F, 1.2F, 0));
      sound("sfx:s_hush", new Cue("block.end_portal_frame.fill", 0.8F, 0.8F, 0));
      sound("sfx:s_fuse", new Cue("block.end_portal.spawn", 0.9F, 1.25F, 0), new Cue("item.mace.smash_ground", 1.0F, 0.8F, 0), new Cue("item.totem.use", 0.5F, 1.3F, 50));
      sound("sfx:d_open", new Cue("block.respawn_anchor.charge", 0.5F, 0.8F, 0));
      sound("sfx:d_burn", new Cue("block.end_portal_frame.fill", 0.9F, 1.1F, 0), new Cue("block.beacon.deactivate", 0.9F, 1.1F, 0));
      sound("sfx:d_leave", new Cue("block.beacon.ambient", 0.6F, 0.8F, 0), new Cue("block.portal.travel", 0.25F, 1.6F, 0));
      sound("sfx:d_end", new Cue("block.respawn_anchor.deplete", 0.8F, 0.9F, 0));
      sound("vfx:slash", new Cue("item.trident.throw", 0.55F, 1.25F, 0));
      sound("vfx:slash2", new Cue("entity.player.attack.strong", 0.7F, 0.95F, 80));
      sound("vfx:charge", new Cue("block.respawn_anchor.charge", 0.5F, 1.1F, 0), new Cue("entity.warden.sonic_charge", 0.4F, 1.3F, 0));
      sound("vfx:balls", new Cue("entity.wither.shoot", 0.9F, 0.9F, 0), new Cue("entity.breeze.shoot", 0.6F, 0.75F, 0));
      sound("vfx:windup", new Cue("entity.warden.sonic_charge", 0.55F, 0.85F, 0));
      sound("vfx:dash", new Cue("item.trident.riptide_1", 0.9F, 1.1F, 0), new Cue("entity.ender_dragon.flap", 0.7F, 1.2F, 0));
      sound("vfx:knockout", new Cue("item.mace.smash_ground", 1.0F, 0.85F, 0), new Cue("entity.ender_dragon.hurt", 0.6F, 1.2F, 0), new Cue("entity.player.attack.crit", 0.8F, 0.9F, 0));
      sound("sfx:gather", new Cue("entity.evoker.prepare_attack", 0.8F, 1.0F, 0), new Cue("block.enchantment_table.use", 0.5F, 1.2F, 0));
      sound("sfx:launch", new Cue("entity.breeze.shoot", 1.0F, 1.35F, 0), new Cue("entity.firework_rocket.launch", 0.7F, 1.5F, 0));
      sound("sfx:pop", new Cue("entity.firework_rocket.blast", 1.3F, 1.1F, 0), new Cue("entity.generic.explode", 0.55F, 1.5F, 0), new Cue("entity.breeze.deflect", 0.8F, 1.2F, 0));
      sound("sfx:warn", new Cue("block.bell.use", 1.0F, 0.7F, 0), new Cue("block.note_block.bass", 1.0F, 0.6F, 0));
      sound("sfx:sigil", new Cue("block.enchantment_table.use", 1.0F, 0.7F, 0), new Cue("block.respawn_anchor.charge", 0.6F, 1.3F, 0));
      sound("sfx:strike", new Cue("entity.lightning_bolt.impact", 1.2F, 1.3F, 0), new Cue("item.mace.smash_ground", 1.1F, 1.0F, 0), new Cue("entity.generic.explode", 0.5F, 1.6F, 0));
      sound("sfx:lock", new Cue("block.beacon.power_select", 0.9F, 1.6F, 0));
      sound("sfx:lance", new Cue("entity.warden.sonic_boom", 1.2F, 1.5F, 0), new Cue("entity.wither.shoot", 1.0F, 0.8F, 0));
      sound("vfx:shield", new Cue("block.conduit.activate", 0.7F, 1.3F, 0), new Cue("block.beacon.power_select", 0.5F, 1.2F, 0));
      sound("vfx:block", new Cue("item.shield.block", 1.0F, 0.9F, 0), new Cue("item.mace.smash_air", 0.6F, 1.1F, 0));
   }

   private static final class Effect {
      final String name;
      final long start = Util.getMillis();
      final Vec3 origin;

      Effect(String name, Vec3 origin) {
         this.name = name;
         this.origin = origin;
      }

      float age() {
         return (Util.getMillis() - this.start) / 1000.0F;
      }
   }

   private record Blade(float time, Vec3 base, Vec3 tip) {
   }

   private static final class State {
      final List<Effect> effects = new ArrayList<>();
      final ArrayDeque<Blade> blade = new ArrayDeque<>();
      final ArrayDeque<Vec3[]> ghosts = new ArrayDeque<>();
      final Map<Integer, ArrayDeque<Vec3>> balls = new HashMap<>();
      long ghostAt;
   }

   private static final Map<BaseGirlEntity, State> STATES = new WeakHashMap<>();
   /// Effects on a spot of the world, not on her: a skeleton coming up.
   private static final List<Effect> GROUND = new ArrayList<>();

   private GalathVfx() {
   }

   private static State state(BaseGirlEntity girl) {
      return STATES.computeIfAbsent(girl, g -> new State());
   }

   /// A cue at `at` (where the blast is: her bolts and sigils go off far from her), or at her when null.
   private static void soundAt(BaseGirlEntity girl, Cue cue, Vec3 at) {
      SoundEvent event = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(cue.id));
      float pitch = cue.pitch * (0.94F + girl.getRNG().nextFloat() * 0.12F);
      Vec3 spot = at != null ? at : girl.position().add(0.0, 1.0, 0.0);
      girl.level().playLocalSound(spot.x, spot.y, spot.z, event, SoundSource.HOSTILE, cue.volume, pitch, false);
   }

   /// A marker of her animation, true when it was one of these. Client.
   public static boolean onMarker(BaseGirlEntity girl, String marker) {
      return onMarker(girl, marker, null);
   }

   /// A marker whose sounds play at `at` (or at her when null).
   public static boolean onMarker(BaseGirlEntity girl, String marker, Vec3 at) {
      boolean ours = marker.startsWith("vfx:") || marker.startsWith("sfx:");
      if (!ours) {
         return false;
      }

      Cue[] cues = SOUNDS.get(marker);
      if (cues != null) {
         for (Cue cue : cues) {
            if (cue.delayMs == 0) {
               soundAt(girl, cue, at);
            } else {
               Thread sleeper = new Thread(() -> {
                  try {
                     Thread.sleep(cue.delayMs);
                  } catch (InterruptedException e) {
                     return;
                  }

                  Minecraft.getInstance().execute(() -> soundAt(girl, cue, at));
               }, "goonercraft-vfx-sound");
               sleeper.setDaemon(true);
               sleeper.start();
            }
         }
      }

      if (marker.startsWith("vfx:") && !marker.equals("vfx:summon") && !marker.equals("vfx:desummon")) {
         start(girl, marker.substring(4));
      }

      return true;
   }

   public static void start(BaseGirlEntity girl, String name) {
      state(girl).effects.add(new Effect(name, girl.position()));
   }

   /// A skeleton is coming up here: a small dark ring and thrown earth. Client.
   public static void rise(Vec3 pos) {
      GROUND.add(new Effect("rise", pos));
   }

   @Nullable
   private static Effect find(State state, String name) {
      for (Effect effect : state.effects) {
         if (effect.name.equals(name)) {
            return effect;
         }
      }

      return null;
   }

   /// Whether the game's own lines (hair, wing skin) wait: she isn't whole yet.
   public static boolean hidesOverlay(BaseGirlEntity girl) {
      State state = STATES.get(girl);
      if (state == null) {
         return false;
      }

      Effect summon = find(state, "summon");
      if (summon != null && summon.age() < FUSE + 0.12F) {
         return true;
      }

      Effect desummon = find(state, "desummon");
      return desummon != null && desummon.age() > BURN;
   }

   private static float clamp(float x) {
      return x < 0.0F ? 0.0F : Math.min(x, 1.0F);
   }

   private static float smooth(float a, float b, float x) {
      float t = clamp((x - a) / (b - a));
      return t * t * (3.0F - 2.0F * t);
   }

   private static float outExpo(float t) {
      return t >= 1.0F ? 1.0F : 1.0F - (float)Math.pow(2.0, -10.0 * t);
   }

   private static float hash(int a, int b) {
      int h = a * 374761393 + b * 668265263;
      h = (h ^ h >>> 13) * 1274126177;
      return ((h ^ h >>> 16) & 0xFFFFFF) / 16777216.0F;
   }

   private static float range(int a, int b, float from, float to) {
      return from + (to - from) * hash(a, b);
   }

   /// The tint of a cube of her model while she is being rebuilt or taken apart: null leaves it alone, an empty array
   /// hides it, three numbers multiply its colour (the hot ghost of her).
   private static final float[] HIDDEN = new float[0];
   private static final float[] GHOST = {1.0F, 0.42F, 0.62F};
   private static final float[] GHOST_HOT = {1.0F, 0.85F, 0.9F};

   @Nullable
   public static float[] cube(BaseGirlEntity girl, GeoCube cube) {
      State state = STATES.get(girl);
      if (state == null) {
         return null;
      }

      Effect summon = find(state, "summon");
      Effect desummon = summon == null ? find(state, "desummon") : null;
      if (summon == null && desummon == null) {
         return null;
      }

      float h = height(cube), noise = hash(System.identityHashCode(cube), 7);
      if (summon != null) {
         float t = summon.age(), arrive = BUILD_FROM + (BUILD_TO - BUILD_FROM) * h + (noise - 0.45F) * 0.14F;
         if (t < arrive) {
            return HIDDEN;
         }

         if (t >= FUSE + 0.03F + (1.0F - h) * 0.2F) {
            return null;
         }

         return t > HUSH ? GHOST_HOT : GHOST;
      }

      float t = desummon.age();
      if (t < BURN + (1.0F - h) * 0.2F) {
         return null;
      }

      return t >= LEAVE_FROM + (LEAVE_TO - LEAVE_FROM) * (1.0F - h) + (noise - 0.5F) * 0.14F ? HIDDEN : GHOST;
   }

   private static float height(GeoCube cube) {
      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            for (GeoVertex vertex : quad.vertices()) {
               float y = vertex.posY();
               return clamp((y > 4.0F ? y / 16.0F : y) / 2.2F);
            }
         }
      }

      return 0.5F;
   }

   // ---- drawing ----

   /// Everything of one frame, as flat numbers: quads of four corners (x, y, z, r, g, b, a), in blocks.
   private static final class Draw {
      float[] data = new float[1 << 16];
      int size;

      void vertex(float x, float y, float z, float[] c, float a) {
         if (this.size + 7 > this.data.length) {
            this.data = Arrays.copyOf(this.data, this.data.length * 2);
         }

         float[] d = this.data;
         int i = this.size;
         d[i] = x / 16.0F;
         d[i + 1] = y / 16.0F;
         d[i + 2] = z / 16.0F;
         d[i + 3] = c[0];
         d[i + 4] = c[1];
         d[i + 5] = c[2];
         d[i + 6] = a;
         this.size += 7;
      }

      void box(float x, float y, float z, float s, float[] c, float a) {
         if (s < 0.02F) {
            return;
         }

         float h = s / 2.0F, x0 = x - h, x1 = x + h, y0 = y - h, y1 = y + h, z0 = z - h, z1 = z + h;
         float[][] corners = {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
         int[] faces = {0, 3, 2, 1, 4, 5, 6, 7, 0, 1, 5, 4, 3, 7, 6, 2, 0, 4, 7, 3, 1, 2, 6, 5};
         for (int f : faces) {
            float[] p = corners[f];
            this.vertex(p[0], p[1], p[2], c, a);
         }
      }

      /// A particle with its soft shell.
      void dot(float x, float y, float z, float s, float[] c, boolean glow) {
         this.box(x, y, z, s, c, 1.0F);
         if (glow) {
            this.box(x, y, z, s * 2.6F, c, 0.16F);
         }
      }

      void quad(float[] a, float[] b, float[] c, float[] d, float[] colour, float alphaA, float alphaB) {
         this.vertex(a[0], a[1], a[2], colour, alphaA);
         this.vertex(b[0], b[1], b[2], colour, alphaA);
         this.vertex(c[0], c[1], c[2], colour, alphaB);
         this.vertex(d[0], d[1], d[2], colour, alphaB);
      }

      void emit(PoseStack.Pose pose, VertexConsumer out) {
         float[] d = this.data;
         for (int i = 0; i < this.size; i += 7) {
            out.addVertex(pose, d[i], d[i + 1], d[i + 2]).setUv(0.0F, 0.0F).setColor(d[i + 3], d[i + 4], d[i + 5], d[i + 6]);
         }
      }
   }

   private static void ring(Draw d, float x, float y, float z, float radius, float reveal, float spin, float[] c, float size, int every) {
      int n = (int)Math.ceil(Math.PI * 2.0 * radius / 0.5);
      for (int i = 0; i < n * reveal; i++) {
         float a = i / (float)n * Mth.TWO_PI + spin;
         d.dot(x + Mth.cos(a) * radius, y, z + Mth.sin(a) * radius, size, c, i % every == 0);
      }
   }

   private static void line(Draw d, float[] p, float[] q, float y, float reveal, float[] c, float size) {
      int n = (int)Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1]) / 0.5);
      for (int i = 0; i < n * reveal; i++) {
         float u = i / (float)n;
         d.dot(p[0] + (q[0] - p[0]) * u, y, p[1] + (q[1] - p[1]) * u, size, c, i % 5 == 0);
      }
   }

   private static void circle(Draw d, float x, float y, float z, float t, float heat, float gone) {
      float spin = t * 0.28F, keep = 1.0F - gone, size = 0.5F * keep, scale = 1.0F + 0.12F * gone;
      if (size < 0.03F) {
         return;
      }

      float[] a = heat > 0.5F ? RAMP[6] : RAMP[5], b = heat > 0.5F ? RAMP[5] : RAMP[3];
      float write = smooth(0.0F, 0.42F, t);
      ring(d, x, y + 0.2F, z, R * scale, write, spin, a, size, 3);
      ring(d, x, y + 0.2F, z, (R - 0.8F) * scale, write, spin, b, size * 0.6F, 9);
      ring(d, x, y + 0.2F, z, R2 * scale, smooth(0.08F, 0.46F, t), -spin, b, size * 0.8F, 7);
      ring(d, x, y + 0.2F, z, RI * scale, smooth(0.2F, 0.52F, t), spin * 1.6F, a, size * 0.8F, 5);
      float star = smooth(0.3F, 0.62F, t);
      float[][] v = new float[5][];
      for (int k = 0; k < 5; k++) {
         float g = -Mth.HALF_PI + k * Mth.TWO_PI / 5.0F + spin * 1.6F;
         v[k] = new float[]{x + Mth.cos(g) * RI * scale, z + Mth.sin(g) * RI * scale};
      }

      for (int k = 0; k < 5; k++) {
         line(d, v[k], v[(k + 2) % 5], y + 0.2F, clamp(star * 5.0F - k), a, size * 0.85F);
      }
   }

   /// The column: rings of quads, streaked, soft toward the top.
   private static void beam(Draw d, float x, float y0, float z, float radius, float height, float t, float power) {
      int sides = 16, rows = 18;
      for (int i = 0; i < rows; i++) {
         float v0 = i / (float)rows, v1 = (i + 1) / (float)rows;
         float a0 = power * Math.min(1.0F, (1.0F - v0) * 5.0F), a1 = power * Math.min(1.0F, (1.0F - v1) * 5.0F);
         for (int k = 0; k < sides; k++) {
            float g0 = k * Mth.TWO_PI / sides, g1 = (k + 1) * Mth.TWO_PI / sides;
            float streak = hash(k, (int)(i + t * 26.0F) / 3);
            float[] c = streak > 0.72F ? RAMP[6] : streak > 0.3F ? RAMP[5] : RAMP[4];
            float[] p0 = {x + Mth.cos(g0) * radius, y0 + height * v0, z + Mth.sin(g0) * radius};
            float[] p1 = {x + Mth.cos(g1) * radius, y0 + height * v0, z + Mth.sin(g1) * radius};
            float[] p2 = {x + Mth.cos(g1) * radius, y0 + height * v1, z + Mth.sin(g1) * radius};
            float[] p3 = {x + Mth.cos(g0) * radius, y0 + height * v1, z + Mth.sin(g0) * radius};
            d.quad(p0, p1, p2, p3, c, clamp(a0 * (0.5F + 0.5F * streak)), clamp(a1 * (0.5F + 0.5F * streak)));
         }
      }
   }

   /// Motes spiralling from the ring to a height on her: the pieces of her on their way.
   private static void pieces(Draw d, float x, float y, float z, float t, boolean leaving) {
      for (int i = 0; i < 420; i++) {
         float arrive = BUILD_FROM + (BUILD_TO - BUILD_FROM) * hash(i, 1), flight = 0.55F;
         float u = leaving ? (t - (LEAVE_TO - (arrive - BUILD_FROM) * 1.04F)) / flight : (t - (arrive - flight)) / flight;
         if (u < 0.0F || u > 1.0F) {
            continue;
         }

         float e = u * u * (3.0F - 2.0F * u);
         if (leaving) {
            e = 1.0F - e;
         }

         float a = hash(i, 2) * Mth.TWO_PI + range(i, 3, 1.6F, 3.0F) * (1.0F - e), r = R * (1.0F - e) + 2.0F * e * hash(i, 4);
         float h = 32.0F * hash(i, 1) * e * e + range(i, 5, 0.0F, 4.0F) * Mth.sin(Mth.PI * u) + 0.3F;
         d.dot(x + Mth.cos(a) * r, y + h, z + Mth.sin(a) * r, 0.3F + 0.32F * e, e > 0.8F ? RAMP[6] : RAMP[5], e > 0.85F);
      }
   }

   private static boolean summon(Draw d, Effect e, Vec3 here, GalathEntity g) {
      float t = e.age();
      if (t >= GONE + 0.25F) {
         return false;
      }

      float x = (float)(e.origin.x - here.x) * 16.0F, y = (float)(e.origin.y - here.y) * 16.0F + 0.05F, z = (float)(e.origin.z - here.z) * 16.0F;
      float heat = smooth(HUSH, FUSE, t) * (1.0F - smooth(FUSE + 0.1F, SETTLE + 0.3F, t)), gone = smooth(SETTLE + 0.05F, GONE, t);
      circle(d, x, y, z, t, heat, gone);
      if (t < BUILD_TO + 0.1F) {
         pieces(d, x, y, z, t, false);
      }

      float hush = smooth(HUSH, FUSE, t), u = t - FUSE;
      if (hush > 0.0F && t < FUSE) {
         beam(d, x, y + TOP * (1.0F - outExpo(hush)) * 0.4F, z, hush * 0.45F, TOP, t, 0.9F);
      }

      if (u >= 0.0F) {
         float width = BEAM_W * (1.0F + 1.1F * (float)Math.exp(-u * 16.0F)) * (1.0F - smooth(0.16F, SETTLE - FUSE + 0.42F, u));
         float lift = smooth(0.42F, 0.68F, u) * TOP;
         if (width > 0.05F) {
            beam(d, x, y + lift, z, width, TOP - lift, t, 0.75F + 0.5F * (float)Math.exp(-u * 8.0F));
         }

         for (int i = 0; i < 3; i++) {
            float w = u - i * 0.1F;
            if (w >= 0.0F && w < 0.55F) {
               ring(d, x, y + 0.3F, z, R * (1.0F + 2.4F * outExpo(w / 0.55F)), 1.0F, i, i > 0 ? RAMP[4] : RAMP[6], 0.62F * (1.0F - w / 0.55F), 4);
            }
         }

         for (int i = 0; i < 120; i++) {
            float life = range(i, 11, 0.35F, 0.95F);
            if (u <= life) {
               float a = hash(i, 12) * Mth.TWO_PI, sp = range(i, 13, 30.0F, 95.0F), f = (1.0F - (float)Math.exp(-2.4F * u)) / 2.4F;
               float py = Math.max(0.2F, range(i, 14, 14.0F, 62.0F) * f - 20.0F * u * u);
               d.dot(x + Mth.cos(a) * (4.0F + sp * f), y + py, z + Mth.sin(a) * (4.0F + sp * f), range(i, 15, 0.3F, 0.6F) * (1.0F - u / life), i % 4 == 0 ? RAMP[6] : i % 4 == 1 ? RAMP[1] : RAMP[4], i % 4 == 0);
            }
         }

         if (u < 0.3F) {
            float s = 14.0F * (1.0F - u / 0.3F);
            d.box(x, y + 22.0F, z, s, RAMP[6], 0.5F * (1.0F - u / 0.3F));
            d.box(x, y + 22.0F, z, s * 2.2F, RAMP[5], 0.22F * (1.0F - u / 0.3F));
         }
      }

      return true;
   }

   private static boolean desummon(Draw d, Effect e, Vec3 here) {
      float t = e.age();
      if (t >= DESUMMON_END) {
         return false;
      }

      float x = (float)(e.origin.x - here.x) * 16.0F, y = (float)(e.origin.y - here.y) * 16.0F + 0.05F, z = (float)(e.origin.z - here.z) * 16.0F;
      circle(d, x, y, z, t, smooth(0.3F, BURN, t) * (1.0F - smooth(BURN, 0.9F, t)), smooth(LEAVE_TO + 0.15F, DESUMMON_END, t));
      float flash = t - BURN;
      if (flash >= 0.0F && flash < 0.45F) {
         beam(d, x, y, z, BEAM_W * 0.7F * (1.0F - flash / 0.45F), TOP, t, 1.0F);
         ring(d, x, y + 0.3F, z, R * (1.0F + 1.6F * outExpo(flash / 0.45F)), 1.0F, 0.0F, RAMP[6], 0.55F * (1.0F - flash / 0.45F), 4);
      }

      if (t > LEAVE_FROM - 0.2F && t < LEAVE_TO + 0.6F) {
         pieces(d, x, y, z, t, true);
      }

      return true;
   }

   private static void orb(Draw d, float x, float y, float z, float radius, float t, int seed) {
      for (int i = 0; i < 40; i++) {
         float a = hash(seed, i) * Mth.TWO_PI + t * range(seed, i + 100, 2.0F, 6.0F), b = (float)Math.acos(range(seed, i + 200, -1.0F, 1.0F));
         float r = radius * (0.72F + 0.34F * Mth.sin(t * 19.0F + i));
         d.dot(x + Mth.sin(b) * Mth.cos(a) * r, y + Mth.cos(b) * r, z + Mth.sin(b) * Mth.sin(a) * r, 0.2F + radius * 0.13F, i % 4 == 0 ? RAMP[6] : i % 4 == 1 ? RAMP[5] : RAMP[3], i % 6 == 0);
      }

      d.box(x, y, z, radius * 1.1F, RAMP[1], 1.0F);
      d.box(x, y, z, radius * 3.0F, RAMP[4], 0.14F);
   }

   private static float[] px(Vec3 v) {
      return new float[]{(float)v.x * 16.0F, (float)v.y * 16.0F, (float)v.z * 16.0F};
   }

   private static boolean charge(Draw d, Effect e, GalathEntity g) {
      float t = e.age();
      if (t >= 1.05F) {
         return false;
      }

      float grow = smooth(0.0F, 0.85F, t);
      String[] hands = {"energyBallR", "energyBallL"};
      for (int h = 0; h < 2; h++) {
         if (!g.getDataManager().get(h == 0 ? GalathEntity.LEFT_ENERGY_BALL_ALIVE : GalathEntity.RIGHT_ENERGY_BALL_ALIVE)) {
            continue;   // this hand's ball was knocked out of it
         }

         float[] c = px(g.getCachedBoneOffset(hands[h]));
         orb(d, c[0], c[1], c[2], 0.5F + 2.0F * grow, t, 201 + h);
         for (int i = 0; i < 30; i++) {
            float u = (t * range(h, i, 1.3F, 2.1F) + hash(h + 5, i)) % 1.0F, a = hash(h + 9, i) * Mth.TWO_PI + u * 3.0F, b = range(h + 13, i, -1.0F, 1.0F);
            float r = (13.0F + range(h + 17, i, 0.0F, 6.0F)) * (1.0F - u) * (1.0F - u) + 1.5F, s = Mth.sqrt(1.0F - b * b);
            d.dot(c[0] + Mth.cos(a) * s * r, c[1] + b * r, c[2] + Mth.sin(a) * s * r, 0.34F * u + 0.1F, u > 0.7F ? RAMP[6] : RAMP[4], false);
         }
      }

      return true;
   }

   private static void trackBalls(State s, GalathEntity g, Vec3 here, Draw d, float t) {
      List<EnergyBallEntity> found = g.level().getEntitiesOfClass(EnergyBallEntity.class, new AABB(here, here).inflate(40.0));
      Map<Integer, ArrayDeque<Vec3>> next = new HashMap<>();
      for (EnergyBallEntity ball : found) {
         BALL_SEEN.put(ball, Util.getMillis());
         ArrayDeque<Vec3> trail = s.balls.getOrDefault(ball.getId(), new ArrayDeque<>());
         trail.addFirst(ball.position());
         while (trail.size() > 30) {
            trail.removeLast();
         }

         next.put(ball.getId(), trail);
         int k = 0;
         for (Vec3 p : trail) {
            float[] c = px(p.subtract(here));
            if (k == 0) {
               orb(d, c[0], c[1], c[2], 2.4F, t, 221);
            } else {
               float f = 1.0F - k / 31.0F, j = 0.15F + k * 0.05F;
               d.dot(c[0] + range(k, 1, -j, j), c[1] + range(k, 2, -j, j), c[2] + range(k, 3, -j, j), 1.1F * f + 0.1F, k < 8 ? RAMP[6] : k < 18 ? RAMP[4] : RAMP[2], k % 7 == 0);
            }

            k++;
         }
      }

      s.balls.clear();
      s.balls.putAll(next);
   }

   private static boolean windup(Draw d, Effect e, GalathEntity g) {
      float t = e.age(), life = 2.3F;
      if (t >= life) {
         return false;
      }

      float[] c = px(g.getCachedBoneOffset("torso"));
      float k = smooth(0.0F, life, t);
      for (int i = 0; i < 100; i++) {
         float u = (t * range(i, 1, 0.5F, 0.9F) * (1.0F + k) + hash(i, 2)) % 1.0F, a = hash(i, 3) * Mth.TWO_PI + u * 4.0F + t * 2.0F, r = (26.0F - 12.0F * k) * (1.0F - u) + 5.0F;
         d.dot(c[0] + Mth.cos(a) * r, c[1] + range(i, 4, -16.0F, 18.0F) * (1.0F - u * 0.6F), c[2] + Mth.sin(a) * r, 0.3F + 0.2F * u, u > 0.8F ? RAMP[5] : i % 2 == 0 ? RAMP[2] : RAMP[1], u > 0.92F);
      }

      return true;
   }

   /// After-images: her bones where they were, a little fainter each step back.
   private static boolean dash(Draw d, Effect e, State s, GalathEntity g, Vec3 here) {
      float t = e.age();
      if (t >= 2.2F || g.getCurrentAction() != Action.RAPE_CHARGE) {
         s.ghosts.clear();
         return false;
      }

      long now = Util.getMillis();
      if (now - s.ghostAt > 45L) {
         s.ghostAt = now;
         Vec3[] frame = new Vec3[TRAIL_BONES.length];
         for (int i = 0; i < frame.length; i++) {
            frame[i] = g.getCachedBoneOffset(TRAIL_BONES[i]).add(here);
         }

         s.ghosts.addFirst(frame);
         while (s.ghosts.size() > 8) {
            s.ghosts.removeLast();
         }
      }

      int k = 0;
      for (Vec3[] frame : s.ghosts) {
         float alpha = 0.42F * (1.0F - k / 8.0F);
         float[] colour = RAMP[Math.max(2, 5 - k / 2)];
         for (Vec3 bone : frame) {
            float[] c = px(bone.subtract(here));
            d.box(c[0], c[1] - 2.0F, c[2], 6.0F, colour, alpha);
         }

         k++;
      }

      return true;
   }

   private static boolean knockout(Draw d, Effect e, GalathEntity g) {
      float t = e.age();
      if (t >= 0.8F) {
         return false;
      }

      float[] c = px(g.getCachedBoneOffset("torso"));
      if (t < 0.2F) {
         d.box(c[0], c[1], c[2], 22.0F * (1.0F - t / 0.2F), RAMP[6], 0.4F);
      }

      if (t < 0.42F) {
         float f = t / 0.42F, radius = 6.0F + 34.0F * outExpo(f);
         int n = (int)(radius * 6.0F);
         for (int i = 0; i < n; i++) {
            float a = i / (float)n * Mth.TWO_PI;
            d.dot(c[0] + Mth.cos(a) * radius * 0.8F, c[1] + Mth.sin(a) * radius, c[2] + Mth.cos(a) * radius * 0.6F, 0.6F * (1.0F - f), RAMP[6], i % 5 == 0);
         }
      }

      for (int i = 0; i < 80; i++) {
         float life = range(i, 1, 0.35F, 0.8F);
         if (t <= life) {
            float a = hash(i, 2) * Mth.TWO_PI, b = range(i, 3, -1.0F, 1.0F), s = Mth.sqrt(1.0F - b * b), sp = range(i, 4, 50.0F, 170.0F), f = (1.0F - (float)Math.exp(-2.2F * t)) / 2.2F;
            d.dot(c[0] + Mth.cos(a) * s * sp * f, c[1] + (b * sp + 20.0F) * f - 30.0F * t * t, c[2] + Mth.sin(a) * s * sp * f, range(i, 5, 0.3F, 0.75F) * (1.0F - t / life), i % 3 == 0 ? RAMP[6] : i % 3 == 1 ? RAMP[4] : RAMP[2], i % 3 == 0);
         }
      }

      return true;
   }

   /// The blade's real path: grip and tip remembered every frame, a strip between them, hot at the front.
   private static void sampleBlade(State s, GalathEntity g, Vec3 here) {
      if (g.getCurrentAction() == Action.ATTACK_SWORD) {
         float time = Util.getMillis() / 1000.0F;
         Vec3 start = g.getCachedBoneOffset("weaponStart").add(here), end = g.getCachedBoneOffset("weaponEnd").add(here);
         s.blade.addFirst(new Blade(time, start.lerp(end, 0.16), start.lerp(end, 0.55)));
         while (s.blade.size() > 40) {
            s.blade.removeLast();
         }
      } else {
         s.blade.clear();
      }
   }

   private static boolean slash(Draw d, Effect e, State s, Vec3 here) {
      float t = e.age();
      if (t > 0.5F) {
         return false;
      }

      float now = Util.getMillis() / 1000.0F, start = e.start / 1000.0F % 1.0E7F;
      Blade newer = null;
      for (Blade blade : s.blade) {
         if (now - blade.time > 0.3F) {
            break;
         }

         if (newer != null) {
            float aNew = 1.0F - (now - newer.time) / 0.3F, aOld = 1.0F - (now - blade.time) / 0.3F;
            float[] p0 = px(newer.tip.subtract(here)), p1 = px(newer.base.subtract(here)), p2 = px(blade.base.subtract(here)), p3 = px(blade.tip.subtract(here));
            float[] c = aNew > 0.75F ? RAMP[6] : aNew > 0.45F ? RAMP[5] : RAMP[3];
            d.quad(p0, p1, p2, p3, c, 0.85F * aNew, 0.85F * aOld);
         }

         newer = blade;
      }

      return true;
   }

   private static void shield(Draw d, float[] c, float t, boolean dome) {
      int rows = 12, sides = 24;
      float radius = dome ? 23.0F : 21.0F;
      for (int i = 0; i < rows; i++) {
         float b0 = -Mth.HALF_PI + Mth.PI * i / rows, b1 = -Mth.HALF_PI + Mth.PI * (i + 1) / rows;
         for (int k = 0; k < sides; k++) {
            float a0 = k * Mth.TWO_PI / sides + t * 0.33F, a1 = (k + 1) * Mth.TWO_PI / sides + t * 0.33F;
            boolean grid = i % 3 == 0 || k % 4 == 0;
            float alpha = grid ? 0.5F : 0.07F;
            float[] p0 = {c[0] + Mth.cos(b0) * Mth.cos(a0) * radius, c[1] + Mth.sin(b0) * radius, c[2] + Mth.cos(b0) * Mth.sin(a0) * radius};
            float[] p1 = {c[0] + Mth.cos(b0) * Mth.cos(a1) * radius, c[1] + Mth.sin(b0) * radius, c[2] + Mth.cos(b0) * Mth.sin(a1) * radius};
            float[] p2 = {c[0] + Mth.cos(b1) * Mth.cos(a1) * radius, c[1] + Mth.sin(b1) * radius, c[2] + Mth.cos(b1) * Mth.sin(a1) * radius};
            float[] p3 = {c[0] + Mth.cos(b1) * Mth.cos(a0) * radius, c[1] + Mth.sin(b1) * radius, c[2] + Mth.cos(b1) * Mth.sin(a0) * radius};
            d.quad(p0, p1, p2, p3, grid ? RAMP[5] : RAMP[4], alpha, alpha);
         }
      }
   }

   private static boolean ground(Draw d, Effect e, Vec3 here) {
      float t = e.age();
      if (t > 1.1F) {
         return false;
      }

      float x = (float)(e.origin.x - here.x) * 16.0F, y = (float)(e.origin.y - here.y) * 16.0F, z = (float)(e.origin.z - here.z) * 16.0F, near = smooth(0.0F, 0.14F, t);
      float fade = 1.0F - smooth(0.7F, 1.1F, t);
      ring(d, x, y + 0.25F, z, 8.5F * near, 1.0F, 0.0F, RAMP[4], 0.4F * fade, 4);
      ring(d, x, y + 0.25F, z, 6.4F * near, 1.0F, 0.0F, RAMP[3], 0.3F * fade, 9);
      for (int i = 0; i < 40; i++) {
         float born = range(i, 1, 0.04F, 0.42F), life = range(i, 2, 0.3F, 0.7F), u = t - born;
         if (u >= 0.0F && u <= life) {
            float a = hash(i, 3) * Mth.TWO_PI, sp = range(i, 4, 6.0F, 22.0F), f = (1.0F - (float)Math.exp(-2.0F * u)) / 2.0F;
            d.dot(x + Mth.cos(a) * (3.0F + sp * f), y + Math.max(0.2F, range(i, 5, 10.0F, 34.0F) * f - 10.0F * u * u), z + Mth.sin(a) * (3.0F + sp * f), range(i, 6, 0.3F, 0.6F) * (1.0F - u / life), i % 3 == 0 ? RAMP[4] : i % 3 == 1 ? RAMP[1] : RAMP[0], false);
         }
      }

      return true;
   }

   // ---- the ranged attacks, told by the server (GalathVfxPacket). All in the world, drawn in her pass. ----

   /// A bolt of her volley: stepped on the client with the same steering as the server, so both agree.
   private static final class Bolt {
      Vec3 pos;
      Vec3 vel;
      final long born = Util.getMillis();
      long stepped = this.born;
      final ArrayDeque<Vec3> trail = new ArrayDeque<>();
      final int seed;

      Bolt(Vec3 pos, Vec3 vel, int seed) {
         this.pos = pos;
         this.vel = vel;
         this.seed = seed;
      }
   }

   private record Mark(int kind, long start, Vec3 a, Vec3 b) {
      float age() {
         return (Util.getMillis() - this.start) / 1000.0F;
      }
   }

   private static final List<Bolt> BOLTS = new ArrayList<>();
   private static final List<Mark> MARKS = new ArrayList<>();
   private static final int MARK_AIM = 100;

   public static void onPacket(int kind, int girlId, Vec3 a, Vec3 b) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || !(mc.level.getEntity(girlId) instanceof GalathEntity g)) {
         return;
      }

      long now = Util.getMillis();
      switch (kind) {
         case GalathVfxPacket.BOLT -> {
            BOLTS.add(new Bolt(a, b, BOLTS.size() + (int)(now & 255L)));
            onMarker(g, "sfx:launch");   // with the bolt itself (her animation's markers could be skipped)
         }
         case GalathVfxPacket.POP, GalathVfxPacket.BLOCKED -> {
            Bolt nearest = null;
            for (Bolt bolt : BOLTS) {
               if (nearest == null || bolt.pos.distanceToSqr(a) < nearest.pos.distanceToSqr(a)) {
                  nearest = bolt;
               }
            }

            if (nearest != null) {
               BOLTS.remove(nearest);
            }

            MARKS.add(new Mark(kind, now, a, b));
            onMarker(g, kind == GalathVfxPacket.POP ? "sfx:pop" : "vfx:block", a);
         }
         case GalathVfxPacket.SIGIL -> {
            MARKS.add(new Mark(kind, now, a, b));
            onMarker(g, "sfx:sigil", a);
         }
         case GalathVfxPacket.STRIKE -> {
            MARKS.add(new Mark(kind, now, a, b));
            onMarker(g, "sfx:strike", a);
         }
         case GalathVfxPacket.WARN, GalathVfxPacket.WARN_LINE -> {
            MARKS.add(new Mark(kind, now, a, b));
            onMarker(g, "sfx:warn", a);
         }
         case GalathVfxPacket.LOCK -> {
            MARKS.add(new Mark(kind, now, a, b));
            onMarker(g, "sfx:lock");
         }
         case GalathVfxPacket.LANCE -> {
            MARKS.removeIf(m -> m.kind == GalathVfxPacket.LOCK);
            Vec3 hand = g.getCachedBoneOffset("energyBallR");   // out of her pointing hand, where her aim line came from
            MARKS.add(new Mark(kind, now, Vec3.ZERO.equals(hand) ? a : g.position().add(hand), b));
            onMarker(g, "sfx:lance");
         }
         default -> {
         }
      }
   }

   private static void crystal(Draw d, float[] c, float size, float spin, float[] colour, float alpha) {
      float[][] v = new float[6][];
      for (int i = 0; i < 4; i++) {
         float a = spin + i * Mth.HALF_PI;
         v[i] = new float[]{c[0] + Mth.cos(a) * size * 0.62F, c[1], c[2] + Mth.sin(a) * size * 0.62F};
      }

      v[4] = new float[]{c[0], c[1] + size * 1.25F, c[2]};
      v[5] = new float[]{c[0], c[1] - size * 1.25F, c[2]};
      for (int i = 0; i < 4; i++) {
         float[] p = v[i], q = v[(i + 1) % 4];
         d.quad(v[4], p, q, q, colour, alpha, alpha);
         d.quad(v[5], q, p, p, colour, alpha, alpha);
      }
   }

   private static void star(Draw d, float[] c, float size, float[] colour) {
      for (int i = -5; i <= 5; i++) {
         float k = (5.5F - Math.abs(i)) / 5.5F;
         d.dot(c[0] + i * size / 5.0F, c[1], c[2], 0.5F * k, colour, true);
         d.dot(c[0], c[1] + i * size / 5.0F, c[2], 0.5F * k, colour, true);
         d.dot(c[0], c[1], c[2] + i * size / 5.0F, 0.5F * k, colour, true);
      }
   }

   private static void shards(Draw d, float[] c, float age, float life, int seed, int count, float speed, float gravity) {
      for (int k = 0; k < count; k++) {
         float own = life * range(seed, k + 1, 0.5F, 1.0F);
         if (age > own) {
            continue;
         }

         float a = hash(seed, k + 40) * Mth.TWO_PI, b = range(seed, k + 80, -1.0F, 1.0F), s = Mth.sqrt(1.0F - b * b), sp = speed * range(seed, k + 120, 0.4F, 1.0F);
         float f = (1.0F - (float)Math.exp(-3.0F * age)) / 3.0F;
         d.dot(c[0] + Mth.cos(a) * s * sp * f, c[1] + b * sp * f - gravity * age * age, c[2] + Mth.sin(a) * s * sp * f, 0.5F * (1.0F - age / own), k % 3 == 0 ? RAMP[6] : k % 3 == 1 ? RAMP[5] : RAMP[3], k % 3 == 0);
      }
   }

   private static void trailStrip(Draw d, ArrayDeque<Vec3> trail, Vec3 here, float width) {
      Vec3 last = null;
      int k = 0, n = trail.size();
      for (Vec3 p : trail) {
         if (last != null) {
            float a0 = 1.0F - (k - 1) / (float)n, a1 = 1.0F - k / (float)n, w0 = width * a0, w1 = width * a1;
            float[] q0 = px(last.subtract(here)), q1 = px(p.subtract(here));
            float[] c = k < n / 4 ? RAMP[6] : k < n / 2 ? RAMP[5] : RAMP[3];
            d.quad(new float[]{q0[0], q0[1] + w0, q0[2]}, new float[]{q0[0], q0[1] - w0, q0[2]}, new float[]{q1[0], q1[1] - w1, q1[2]}, new float[]{q1[0], q1[1] + w1, q1[2]}, c, 0.8F * a0, 0.8F * a1);
            d.quad(new float[]{q0[0] + w0, q0[1], q0[2]}, new float[]{q0[0] - w0, q0[1], q0[2]}, new float[]{q1[0] - w1, q1[1], q1[2]}, new float[]{q1[0] + w1, q1[1], q1[2]}, c, 0.8F * a0, 0.8F * a1);
            d.quad(new float[]{q0[0], q0[1], q0[2] + w0}, new float[]{q0[0], q0[1], q0[2] - w0}, new float[]{q1[0], q1[1], q1[2] - w1}, new float[]{q1[0], q1[1], q1[2] + w1}, c, 0.8F * a0, 0.8F * a1);
         }

         last = p;
         k++;
      }
   }

   private static void bolts(Draw d, GalathEntity g, Vec3 here, float time) {
      LivingEntity target = g.getTargetEntity();
      long now = Util.getMillis();
      for (Iterator<Bolt> it = BOLTS.iterator(); it.hasNext(); ) {
         Bolt b = it.next();
         if (now - b.born > 3000L) {
            it.remove();
            continue;
         }

         while (now - b.stepped >= 50L) {
            b.stepped += 50L;
            if (target != null) {
               Vec3 to = target.position().add(0.0, target.getEyeHeight() * 0.7, 0.0).subtract(b.pos).normalize();
               b.vel = b.vel.scale(0.86).add(to.scale(0.16)).normalize().scale(com.goonercraft.entity.GalathFlightData.BOLT_SPEED);
            }

            b.pos = b.pos.add(b.vel);
         }

         Vec3 at = b.pos.add(b.vel.scale((now - b.stepped) / 50.0));
         b.trail.addFirst(at);
         while (b.trail.size() > 26) {
            b.trail.removeLast();
         }

         float[] c = px(at.subtract(here));
         float spin = time * 9.0F + b.seed;
         crystal(d, c, 4.2F, spin, RAMP[4], 0.9F);   // twice the old size: they were hard to see
         crystal(d, c, 2.4F, -spin * 1.4F, RAMP[6], 1.0F);
         d.box(c[0], c[1], c[2], 10.0F, RAMP[4], 0.16F);
         for (int i = 0; i < 3; i++) {
            float a = spin * 0.7F + i * Mth.TWO_PI / 3.0F;
            d.dot(c[0] + Mth.cos(a) * 3.2F, c[1] + Mth.sin(a * 2.0F) * 1.4F, c[2] + Mth.sin(a) * 3.2F, 0.42F, RAMP[5], true);
         }

         trailStrip(d, b.trail, here, 2.4F);
         float born = (now - b.born) / 1000.0F;
         if (born < 0.16F) {
            float[] from = px(b.trail.peekLast().subtract(here));
            d.box(from[0], from[1], from[2], 7.0F * (1.0F - born / 0.16F), RAMP[6], 0.4F);
         }
      }
   }

   private static boolean sigil(Draw d, Mark m, Vec3 here) {
      float t = m.age(), strike = 1.1F;
      if (t >= strike + 0.05F) {
         return false;
      }

      float[] c = px(m.a.subtract(here));
      float k = t / strike, r = 22.0F;
      ring(d, c[0], c[1] + 0.25F, c[2], r, smooth(0.0F, 0.16F, t), t, RAMP[5], 0.5F, 3);
      ring(d, c[0], c[1] + 0.25F, c[2], r * k, 1.0F, -t, k > 0.75F ? RAMP[6] : RAMP[4], 0.42F, 5);
      float[][] v = new float[5][];
      for (int i = 0; i < 5; i++) {
         float g = -Mth.HALF_PI + i * Mth.TWO_PI / 5.0F + t * 0.9F;
         v[i] = new float[]{c[0] + Mth.cos(g) * r * 0.86F, c[2] + Mth.sin(g) * r * 0.86F};
      }

      for (int i = 0; i < 5; i++) {
         line(d, v[i], v[(i + 2) % 5], c[1] + 0.25F, clamp(k * 3.0F - i * 0.3F), k > 0.75F ? RAMP[6] : RAMP[3], 0.34F);
      }

      return true;
   }

   private static boolean strike(Draw d, Mark m, Vec3 here) {
      float t = m.age();
      if (t >= 0.7F) {
         return false;
      }

      float[] c = px(m.a.subtract(here));
      if (t < 0.28F) {
         beam(d, c[0], c[1], c[2], 11.0F * (1.0F - t / 0.28F) + 1.0F, TOP * 1.3F, t, 1.2F);
      }

      ring(d, c[0], c[1] + 0.3F, c[2], 6.0F + 26.0F * outExpo(t / 0.5F), 1.0F, 0.0F, RAMP[6], 0.6F * (1.0F - t / 0.7F), 4);
      shards(d, c, t, 0.65F, 301, 46, 130.0F, 60.0F);
      return true;
   }

   private static boolean pop(Draw d, Mark m, Vec3 here) {
      float t = m.age();
      if (t >= 0.5F) {
         return false;
      }

      float[] c = px(m.a.subtract(here));
      if (t < 0.14F) {
         star(d, c, 8.0F * (1.0F - t / 0.14F), RAMP[6]);
         d.box(c[0], c[1], c[2], 10.0F * (1.0F - t / 0.14F), RAMP[5], 0.3F);
      }

      shards(d, c, t, 0.45F, 311, 26, 95.0F, 26.0F);
      return true;
   }

   /// A line from her hand to where the lance will go: it follows the target, then locks white just before it fires.
   private static void aim(Draw d, GalathEntity g, Vec3 here, float time) {
      if (g.getCurrentAction() != Action.GALATH_LANCE) {
         return;
      }

      Mark lock = null;
      for (Mark m : MARKS) {
         if (m.kind == GalathVfxPacket.LOCK) {
            lock = m;
         }
      }

      LivingEntity target = g.getTargetEntity();
      Vec3 to = lock != null ? lock.a : target == null ? null : target.position().add(0.0, target.getEyeHeight() * 0.7, 0.0);
      if (to == null) {
         return;
      }

      float[] from = px(g.getCachedBoneOffset("energyBallR")), end = px(to.subtract(here));
      orb(d, from[0], from[1], from[2], 2.2F, time, 321);
      int n = (int)Math.min(160.0, Math.hypot(Math.hypot(end[0] - from[0], end[1] - from[1]), end[2] - from[2]) / 1.3);
      boolean locked = lock != null;
      for (int i = 0; i < n; i++) {
         float u = i / (float)n;
         if (locked || (i + (int)(time * 26.0F)) % 3 != 0) {
            d.dot(from[0] + (end[0] - from[0]) * u, from[1] + (end[1] - from[1]) * u, from[2] + (end[2] - from[2]) * u, locked ? 0.62F : 0.36F, locked ? RAMP[6] : RAMP[4], locked && i % 4 == 0);
         }
      }
   }

   private static boolean lance(Draw d, Mark m, Vec3 here) {
      float t = m.age();
      if (t >= 0.55F) {
         return false;
      }

      float[] a = px(m.a.subtract(here)), b = px(m.b.subtract(here));
      float w = 5.5F * (1.0F - smooth(0.08F, 0.55F, t)) * (1.0F + 0.7F * (float)Math.exp(-t * 18.0F));
      float[][] offsets = {{w, 0.0F, 0.0F}, {0.0F, w, 0.0F}, {0.0F, 0.0F, w}};
      int n = 24;
      for (int i = 0; i < n; i++) {
         float u0 = i / (float)n, u1 = (i + 1) / (float)n;
         float[] p0 = {a[0] + (b[0] - a[0]) * u0, a[1] + (b[1] - a[1]) * u0, a[2] + (b[2] - a[2]) * u0}, p1 = {a[0] + (b[0] - a[0]) * u1, a[1] + (b[1] - a[1]) * u1, a[2] + (b[2] - a[2]) * u1};
         float[] c = hash(i, (int)(t * 30.0F)) > 0.5F ? RAMP[6] : RAMP[5];
         for (float[] o : offsets) {
            d.quad(new float[]{p0[0] + o[0], p0[1] + o[1], p0[2] + o[2]}, new float[]{p0[0] - o[0], p0[1] - o[1], p0[2] - o[2]}, new float[]{p1[0] - o[0], p1[1] - o[1], p1[2] - o[2]}, new float[]{p1[0] + o[0], p1[1] + o[1], p1[2] + o[2]}, c, 0.75F, 0.75F);
         }
      }

      shards(d, b, t, 0.5F, 331, 30, 120.0F, 40.0F);
      if (t < 0.2F) {
         ring(d, a[0], a[1], a[2], 4.0F + 30.0F * t, 1.0F, 0.0F, RAMP[6], 0.5F, 4);
      }

      return true;
   }

   /// Something is coming here: a red disc on the floor, and a ring closing on it that says when.
   private static boolean warnCircle(Draw d, Mark m, Vec3 here) {
      float t = m.age(), length = (float)m.b.x;
      if (t >= length) {
         return false;
      }

      float[] c = px(m.a.subtract(here));
      float radius = (float)m.b.y * 16.0F, k = t / length;
      float[] red = {0.95F, 0.14F, 0.2F};
      int rings = 10, sides = 28;
      for (int i = 0; i < rings; i++) {
         float r0 = radius * i / rings, r1 = radius * (i + 1) / rings;
         for (int s = 0; s < sides; s++) {
            float a0 = s * Mth.TWO_PI / sides, a1 = (s + 1) * Mth.TWO_PI / sides;
            d.quad(new float[]{c[0] + Mth.cos(a0) * r0, c[1] + 0.2F, c[2] + Mth.sin(a0) * r0}, new float[]{c[0] + Mth.cos(a1) * r0, c[1] + 0.2F, c[2] + Mth.sin(a1) * r0},
               new float[]{c[0] + Mth.cos(a1) * r1, c[1] + 0.2F, c[2] + Mth.sin(a1) * r1}, new float[]{c[0] + Mth.cos(a0) * r1, c[1] + 0.2F, c[2] + Mth.sin(a0) * r1}, red, 0.14F + 0.14F * k, 0.14F + 0.14F * k);
         }
      }

      ring(d, c[0], c[1] + 0.3F, c[2], radius, 1.0F, 0.0F, red, 0.5F, 4);
      ring(d, c[0], c[1] + 0.32F, c[2], radius * k, 1.0F, 0.0F, RAMP[6], 0.55F, 5);
      return true;
   }

   /// A lane on the floor: chevrons running along it the way the attack will come.
   private static boolean warnLine(Draw d, Mark m, Vec3 here) {
      float t = m.age(), length = 1.3F;
      if (t >= length) {
         return false;
      }

      float[] a = px(m.a.subtract(here)), b = px(m.b.subtract(here));
      float dx = b[0] - a[0], dz = b[2] - a[2], full = Mth.sqrt(dx * dx + dz * dz);
      if (full < 1.0F) {
         return false;
      }

      float nx = -dz / full, nz = dx / full, half = 9.0F, fade = 1.0F - smooth(length - 0.25F, length, t);
      float[] red = {0.95F, 0.14F, 0.2F};
      float[] p0 = {a[0] + nx * half, a[1] + 0.2F, a[2] + nz * half}, p1 = {a[0] - nx * half, a[1] + 0.2F, a[2] - nz * half};
      float[] p2 = {b[0] - nx * half, b[1] + 0.2F, b[2] - nz * half}, p3 = {b[0] + nx * half, b[1] + 0.2F, b[2] + nz * half};
      d.quad(p0, p1, p2, p3, red, 0.22F * fade, 0.22F * fade);
      int count = (int)(full / 14.0F);
      for (int i = 0; i < count; i++) {
         float u = ((i + t * 3.0F) % count) / count;
         float x = a[0] + dx * u, y = a[1] + (b[1] - a[1]) * u + 0.3F, z = a[2] + dz * u;
         for (int k = -6; k <= 6; k++) {
            float back = Math.abs(k) * 0.9F;
            d.box(x + nx * k * 1.2F - dx / full * back, y, z + nz * k * 1.2F - dz / full * back, 0.6F * fade, RAMP[6], 1.0F);
         }
      }

      return true;
   }

   /// Her blade, along the bones the game gives it: a long dark edge with a hot rim, a horned guard.
   private static void blade(Draw d, GalathEntity g) {
      float[] grip = px(g.getCachedBoneOffset("weaponStart")), far = px(g.getCachedBoneOffset("weaponEnd"));
      float dx = far[0] - grip[0], dy = far[1] - grip[1], dz = far[2] - grip[2], full = Mth.sqrt(dx * dx + dy * dy + dz * dz);
      if (full < 0.5F) {
         return;
      }

      dx /= full;
      dy /= full;
      dz /= full;
      float sx = -dz, sz = dx, side = Mth.sqrt(sx * sx + sz * sz);
      if (side < 0.01F) {
         sx = 1.0F;
         sz = 0.0F;
         side = 1.0F;
      }

      sx /= side;
      sz /= side;
      float length = full * 0.62F;
      int steps = 12;
      for (int i = 0; i < steps; i++) {
         float u0 = i / (float)steps, u1 = (i + 1) / (float)steps;
         float w0 = bladeWidth(u0), w1 = bladeWidth(u1), a0 = u0 * length + 1.0F, a1 = u1 * length + 1.0F;
         float[] p0 = {grip[0] + dx * a0 + sx * w0, grip[1] + dy * a0, grip[2] + dz * a0 + sz * w0}, p1 = {grip[0] + dx * a0 - sx * w0, grip[1] + dy * a0, grip[2] + dz * a0 - sz * w0};
         float[] p2 = {grip[0] + dx * a1 - sx * w1, grip[1] + dy * a1, grip[2] + dz * a1 - sz * w1}, p3 = {grip[0] + dx * a1 + sx * w1, grip[1] + dy * a1, grip[2] + dz * a1 + sz * w1};
         d.quad(p0, p1, p2, p3, RAMP[1], 1.0F, 1.0F);
         d.quad(p3, p2, p1, p0, RAMP[1], 1.0F, 1.0F);
         d.dot(p0[0], p0[1], p0[2], 0.42F, RAMP[4], i % 3 == 0);
         d.dot(p1[0], p1[1], p1[2], 0.42F, RAMP[5], i % 3 == 1);
         d.box(grip[0] + dx * a0, grip[1] + dy * a0, grip[2] + dz * a0, 0.42F, RAMP[3], 1.0F);
      }

      for (int k = -5; k <= 5; k++) {   // the guard, its ends swept forward like her horns
         float sweep = k * k * 0.1F;
         d.box(grip[0] + sx * k * 0.8F + dx * (1.0F + sweep), grip[1] + dy * (1.0F + sweep), grip[2] + sz * k * 0.8F + dz * (1.0F + sweep), 0.9F, RAMP[2], 1.0F);
      }

      for (int k = 1; k <= 5; k++) {
         d.box(grip[0] - dx * k * 0.8F, grip[1] - dy * k * 0.8F, grip[2] - dz * k * 0.8F, 0.8F, RAMP[0], 1.0F);
      }
   }

   private static float bladeWidth(float u) {
      return 1.7F * (1.0F - u * u * u) + 0.12F + 0.28F * Mth.sin(u * 9.0F) * (1.0F - u);
   }

   private static void world(Draw d, GalathEntity g, Vec3 here, float time) {
      bolts(d, g, here, time);
      aim(d, g, here, time);
      MARKS.removeIf(m -> {
         boolean live = switch (m.kind) {
            case GalathVfxPacket.POP, GalathVfxPacket.BLOCKED -> pop(d, m, here);
            case GalathVfxPacket.SIGIL -> sigil(d, m, here);
            case GalathVfxPacket.STRIKE -> strike(d, m, here);
            case GalathVfxPacket.LANCE -> lance(d, m, here);
            case GalathVfxPacket.LOCK -> m.age() < 1.2F;
            case GalathVfxPacket.WARN -> warnCircle(d, m, here);
            case GalathVfxPacket.WARN_LINE -> warnLine(d, m, here);
            default -> false;
         };
         return !live;
      });
   }

   /// Whether her new look is drawing this energy ball, so the old sprite stays away.
   public static boolean drawsBall(EnergyBallEntity ball) {
      return Util.getMillis() - BALL_SEEN.getOrDefault(ball, 0L) < 400L;
   }

   private static final Map<EnergyBallEntity, Long> BALL_SEEN = new WeakHashMap<>();

   /// Her effects of this frame. `buffer`'s pose is world aligned, its origin on her (as the overlay lines'). Client.
   public static void render(PortGeoBuffer buffer, GalathEntity g) {
      State s = state(g);
      Action action = g.getCurrentAction();
      // her summon and desummon are her old animations again (the user: simpler; the rebuild piece by piece was clunky):
      // the "summon" / "desummon" effects below aren't started any more

      Vec3 here = g.position();
      sampleBlade(s, g, here);
      Draw d = new Draw();
      float time = (Util.getMillis() % 100000L) / 1000.0F;
      trackBalls(s, g, here, d, time);
      world(d, g, here, time);
      if (g.renderSword) {
         blade(d, g);
      }

      for (Iterator<Effect> it = s.effects.iterator(); it.hasNext(); ) {
         Effect e = it.next();
         boolean live;
         switch (e.name) {
            case "summon" -> live = summon(d, e, here, g);
            case "desummon" -> live = desummon(d, e, here);
            case "slash", "slash2" -> live = slash(d, e, s, here);
            case "charge" -> live = charge(d, e, g);
            case "windup" -> live = windup(d, e, g);
            case "dash" -> live = dash(d, e, s, g, here);
            case "knockout" -> live = knockout(d, e, g);
            case "block" -> {
               live = e.age() < 0.6F;
               if (live) {
                  shield(d, px(g.getCachedBoneOffset("torso")), e.age(), true);
               }
            }
            default -> live = false;
         }

         if (!live) {
            it.remove();
         }
      }

      if (g.getDataManager().get(GalathEntity.SHIELD)) {
         shield(d, px(g.getCachedBoneOffset("torso")), time, false);
      }

      GROUND.removeIf(e -> !ground(d, e, here));
      if (d.size > 0) {
         buffer.collector().submitCustomGeometry(buffer.poseStack(), RenderTypes.debugQuads(), d::emit);
      }
   }
}
