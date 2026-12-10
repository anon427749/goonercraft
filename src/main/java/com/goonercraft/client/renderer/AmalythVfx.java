package com.goonercraft.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.goonercraft.entity.AmalythEntity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/// CLIENT: Amalyth's fight effects in 3D, in the workbench's style (`tools/workbench/vfx.js` and `vfx_amalyth.js`,
/// pixelfx's maths, MIT, see `tools/workbench/vfx/PIXELFX_LICENSE.txt`): every spark, mote, link and speck of dust is a
/// little glowing cube, every place a closed form of its age. Started by the `vfx:<name>` markers of her animation file
/// (tools/amalyth_moves.py) through [AmalythEntity#onAnyMarker]; each marker also plays layered vanilla sounds. Drawn by
/// the world (game-bus listener, registered in `RenderHandler`), so they show while she is off screen.
///
/// | marker | move | effect |
/// | warnline / dive / skid | her pounce | chevrons running along her path / wind streaks and a wake off her wingtips / dust ploughed up |
/// | snarewarn / snare | chain snare | a blinking gold line / two gold chains, link by link, thrown and hauled back |
/// | clawtrail / clawheavy | claw combo | a magenta arc behind each claw / a wider one that ends in a burst of shards |
/// | tailspin | tail sweep | the arc of her tail tip and a ring of dust thrown out at her feet |
/// | voidstep | void step | the dark folding in where she was, bursting out where she lands |
/// | inhale / breath | breath | motes drawn into her mouth / a voxel flame stream, pale at the mouth, violet at the end |
/// | leap / slam | dive | dust ring and streaks as she takes off / a shockwave of light and dust, debris flying |
/// | gather | meteor call | motes spiralling up round her into a turning rune ring over her hands |
/// | crack | crack slam | glowing cracks running out over the ground, chips thrown up |
/// | roar | roar | rings of force rolling out from her mouth, dust lifted off the ground |
/// | stagger | stunned | little stars circling her head |
public class AmalythVfx {
   static final float[] MAGENTA = {1.0F, 0.235F, 0.86F};
   static final float[] MAGENTA_DARK = {0.54F, 0.10F, 0.48F};
   static final float[] PALE = {1.0F, 0.78F, 0.96F};
   static final float[] WHITE = {1.0F, 0.96F, 1.0F};
   static final float[] VOID = {0.16F, 0.04F, 0.24F};
   static final float[] VIOLET = {0.55F, 0.22F, 0.95F};
   static final float[] GOLD = {0.89F, 0.67F, 0.20F};
   static final float[] GOLD_LIGHT = {1.0F, 0.89F, 0.49F};
   static final float[] GOLD_DARK = {0.58F, 0.40F, 0.10F};
   static final float[] DUST = {0.86F, 0.84F, 0.64F};
   static final float[] DUST_DARK = {0.60F, 0.58F, 0.42F};
   static final float[] STAR = {1.0F, 0.92F, 0.45F};

   /// How long each effect lives (s).
   static final Map<String, Float> LIFE = new HashMap<>();

   static {
      LIFE.put("warnline", 1.5F);
      LIFE.put("dive", 0.5F);
      LIFE.put("skid", 1.0F);
      LIFE.put("snarewarn", 0.6F);
      LIFE.put("snare", 1.05F);
      LIFE.put("clawtrail", 0.75F);
      LIFE.put("clawheavy", 2.6F);
      LIFE.put("tailspin", 0.9F);
      LIFE.put("voidstep", 1.2F);
      LIFE.put("inhale", 1.6F);
      LIFE.put("breath", 2.1F);
      LIFE.put("skybreath", 1.4F);
      LIFE.put("leap", 0.8F);
      LIFE.put("slam", 2.6F);
      LIFE.put("gather", 3.8F);
      LIFE.put("crack", 2.6F);
      LIFE.put("roar", 1.8F);
      LIFE.put("stagger", 5.0F);
      LIFE.put("rideboost", 0.9F);
      LIFE.put("rideblink", 1.1F);
      LIFE.put("ridebreath", 0.5F);
      LIFE.put("rideblast", 2.4F);
   }

   private record Cue(String id, float volume, float pitch) {
   }

   static final Map<String, Cue[]> SOUNDS = new HashMap<>();

   static {
      SOUNDS.put("warnline", new Cue[]{new Cue("entity.ender_dragon.growl", 0.8F, 1.25F), new Cue("block.respawn_anchor.charge", 0.5F, 1.3F)});
      SOUNDS.put("skid", new Cue[]{new Cue("block.gravel.step", 1.0F, 0.7F), new Cue("entity.generic.big_fall", 0.6F, 1.2F)});
      SOUNDS.put("snarewarn", new Cue[]{new Cue("block.amethyst_block.resonate", 0.8F, 1.4F), new Cue("block.chain.step", 0.8F, 0.9F)});
      SOUNDS.put("dive", new Cue[]{new Cue("entity.ender_dragon.flap", 0.8F, 1.3F)});
      SOUNDS.put("snare", new Cue[]{new Cue("block.chain.break", 1.0F, 0.8F), new Cue("item.trident.throw", 0.8F, 0.9F)});
      SOUNDS.put("clawtrail", new Cue[]{new Cue("entity.player.attack.sweep", 0.9F, 1.15F)});
      SOUNDS.put("clawheavy", new Cue[]{new Cue("entity.player.attack.sweep", 1.0F, 0.8F), new Cue("entity.player.attack.strong", 0.8F, 0.85F)});
      SOUNDS.put("tailspin", new Cue[]{new Cue("entity.player.attack.sweep", 1.0F, 0.6F), new Cue("entity.breeze.wind_burst", 0.6F, 0.8F)});
      SOUNDS.put("voidstep", new Cue[]{new Cue("entity.enderman.teleport", 0.9F, 0.7F), new Cue("block.respawn_anchor.deplete", 0.6F, 1.2F)});
      SOUNDS.put("inhale", new Cue[]{new Cue("block.respawn_anchor.charge", 0.6F, 0.8F)});
      SOUNDS.put("breath", new Cue[]{new Cue("entity.ender_dragon.shoot", 1.0F, 0.9F), new Cue("block.fire.ambient", 1.0F, 0.7F)});
      SOUNDS.put("leap", new Cue[]{new Cue("entity.ender_dragon.flap", 1.0F, 0.9F), new Cue("entity.breeze.jump", 0.7F, 0.8F)});
      SOUNDS.put("slam", new Cue[]{new Cue("item.mace.smash_ground_heavy", 1.0F, 0.85F), new Cue("entity.generic.explode", 0.5F, 1.3F)});
      SOUNDS.put("gather", new Cue[]{new Cue("block.beacon.activate", 0.8F, 1.3F), new Cue("block.enchantment_table.use", 0.8F, 0.8F)});
      SOUNDS.put("crack", new Cue[]{new Cue("item.mace.smash_ground", 1.0F, 0.7F), new Cue("block.deepslate.break", 1.0F, 0.6F)});
      SOUNDS.put("stagger", new Cue[]{new Cue("entity.player.attack.knockback", 0.8F, 0.6F)});
   }

   static final class Effect {
      final String name;
      final long start = Util.getMillis();
      final Vec3 origin;
      final float yaw;
      final int seed;
      /// Where he looked when it started (ridden moves).
      Vec3 dir = new Vec3(0, 0, 1);
      /// Bone samples (time, x, y, z in blocks) for the trails.
      final Map<String, ArrayDeque<float[]>> trails = new HashMap<>();

      Effect(String name, Vec3 origin, float yaw, int seed) {
         this.name = name;
         this.origin = origin;
         this.yaw = yaw;
         this.seed = seed;
      }

      float age() {
         return (Util.getMillis() - this.start) / 1000.0F;
      }
   }

   static final Map<AmalythEntity, List<Effect>> EFFECTS = new WeakHashMap<>();
   /// Impacts on a spot of the world (a ground warning hitting), not on her: {x, y, z, radius, colour, start ms}.
   static final List<double[]> IMPACTS = new ArrayList<>();

   /// A lane warning just hit (client, from BossFxRenderer): blasts all along it.
   public static void impactLine(Vec3 a, Vec3 b, float half, int colour) {
      double length = Math.hypot(b.x - a.x, b.z - a.z);
      for (double t = 0.5; t < length && IMPACTS.size() < 64; t += Math.max(1.2, half * 2.2)) {
         Vec3 at = a.add(new Vec3(b.x - a.x, 0, b.z - a.z).scale(t / length));
         IMPACTS.add(new double[]{at.x, a.y, at.z, Math.max(0.7, half * 1.2), colour, Util.getMillis() + (long)(t * 25), 1});
      }
   }

   /// Ridden moves' effects (BossFxPacket#RIDE): boost and breath follow her, the teleport keeps where she left, the
   /// blast stays where the fireball burst.
   public static void ride(int girl, int effect, Vec3 at) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return;
      }
      if (effect == com.goonercraft.networking.BossFxPacket.RIDE_BLAST) {
         RIDE.add(new Effect("rideblast", at, 0.0F, ++seeds * 7919));
         return;
      }
      if (effect == com.goonercraft.networking.BossFxPacket.RIDE_BOOST && mc.level.getEntity(girl) instanceof com.goonercraft.entity.GalathEntity galath) {
         Vec3 look = mc.player != null && mc.player.getVehicle() == galath ? mc.player.getViewVector(1.0F) : galath.getViewVector(1.0F);
         Effect e = new Effect("rideboost", at, 0.0F, ++seeds * 7919);
         e.dir = galath.getDeltaMovement().lengthSqr() > 0.01 ? galath.getDeltaMovement().normalize() : look.normalize();
         OTHER_BOOSTS.put(e, new java.lang.ref.WeakReference<>(galath));
         return;
      }
      if (!(mc.level.getEntity(girl) instanceof AmalythEntity amalyth)) {
         return;
      }
      String name = switch (effect) {
         case com.goonercraft.networking.BossFxPacket.RIDE_BOOST -> "rideboost";
         case com.goonercraft.networking.BossFxPacket.RIDE_BLINK -> "rideblink";
         default -> "ridebreath";
      };
      Vec3 look = mc.player != null && mc.player.getVehicle() == amalyth ? mc.player.getViewVector(1.0F) : amalyth.getViewVector(1.0F);
      float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
      Effect e = new Effect(name, at, yaw, ++seeds * 7919);
      e.dir = look.normalize();
      EFFECTS.computeIfAbsent(amalyth, a -> new ArrayList<>()).add(e);
   }

   /// Galath's ridden boosts (her own colours), with the girl each follows.
   static final Map<Effect, java.lang.ref.WeakReference<net.minecraft.world.entity.Entity>> OTHER_BOOSTS = new HashMap<>();
   /// Galath's crimson and rose, for her boost's burst.
   static final float[][] SUCCUBUS = PixelFx.ramp("ffffff", "ffe0ea", "ffb0c8", "f06a95", "c83a6a", "92224e", "5e1438", "2e0a1e");

   /// Ridden effects on a spot of the world (the fireball's blast).
   static final List<Effect> RIDE = new ArrayList<>();

   /// A ground warning just hit here (client, from BossFxRenderer): a blast of its colour as wide as it was.
   public static void impact(Vec3 at, float radius, int colour) {
      if (IMPACTS.size() < 64) {
         IMPACTS.add(new double[]{at.x, at.y, at.z, radius, colour, Util.getMillis()});
      }
   }
   static int seeds;

   /// A marker of her animation (client): true when it was one of hers.
   public static boolean onMarker(AmalythEntity amalyth, String marker) {
      if (!marker.startsWith("vfx:")) {
         return false;
      }
      String name = marker.substring(4);
      if (!LIFE.containsKey(name)) {
         return false;
      }
      List<Effect> list = EFFECTS.computeIfAbsent(amalyth, a -> new ArrayList<>());
      if (name.equals("dive") || name.equals("stagger")) {   // looping markers: one at a time
         list.removeIf(e -> e.name.equals(name));
      }
      list.add(new Effect(name, amalyth.position(), amalyth.yBodyRot, ++seeds * 7919));
      for (String bone : new String[]{"head", "customHandR", "customHandL", "tail6", "tail4", "wingLV13", "wingRV13", "body"}) {
         amalyth.getCachedBoneOffset(bone);   // tracked from now on
      }
      Cue[] cues = SOUNDS.get(name);
      if (cues != null) {
         for (Cue cue : cues) {
            float pitch = cue.pitch * (0.94F + amalyth.getRandom().nextFloat() * 0.12F);
            amalyth.level().playLocalSound(amalyth.getX(), amalyth.getY() + 1.0, amalyth.getZ(),
               SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(cue.id)), SoundSource.HOSTILE, cue.volume, pitch, false);
         }
      }
      return true;
   }

   // ---- maths ----

   static float clamp(float x) {
      return x < 0.0F ? 0.0F : Math.min(x, 1.0F);
   }

   static float smooth(float a, float b, float x) {
      float t = clamp((x - a) / (b - a));
      return t * t * (3.0F - 2.0F * t);
   }

   static float outExpo(float t) {
      return t >= 1.0F ? 1.0F : 1.0F - (float)Math.pow(2.0, -10.0 * t);
   }

   static float hash(int a, int b) {
      int h = a * 374761393 + b * 668265263;
      h = (h ^ h >>> 13) * 1274126177;
      return ((h ^ h >>> 16) & 0xFFFFFF) / 16777216.0F;
   }

   static float range(int a, int b, float from, float to) {
      return from + (to - from) * hash(a, b);
   }

   /// pixelfx `fly`: launched at v (blocks/s), gravity g, linear drag; where it is after t seconds.
   static float[] fly(float vx, float vy, float vz, float t, float g, float drag) {
      if (drag <= 0.0F) {
         return new float[]{vx * t, vy * t - 0.5F * g * t * t, vz * t};
      }
      float f = (1.0F - (float)Math.exp(-drag * t)) / drag, vt = g / drag;
      return new float[]{vx * f, -(vt * t) + (vy + vt) * f, vz * f};
   }

   static float[] mix(float[] a, float[] b, float t) {
      return new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
   }

   // ---- drawing: quads of position and colour, in blocks relative to the camera ----

   public static final class Draw {
      float[] data = new float[1 << 16];
      int size;
      final Vec3 cam;

      Draw(Vec3 cam) {
         this.cam = cam;
      }

      void vertex(double x, double y, double z, float[] c, float a) {
         if (this.size + 7 > this.data.length) {
            this.data = Arrays.copyOf(this.data, this.data.length * 2);
         }
         float[] d = this.data;
         int i = this.size;
         d[i] = (float)(x - this.cam.x);
         d[i + 1] = (float)(y - this.cam.y);
         d[i + 2] = (float)(z - this.cam.z);
         d[i + 3] = c[0];
         d[i + 4] = c[1];
         d[i + 5] = c[2];
         d[i + 6] = a;
         this.size += 7;
      }

      static final int[] FACES = {0, 3, 2, 1, 4, 5, 6, 7, 0, 1, 5, 4, 3, 7, 6, 2, 0, 4, 7, 3, 1, 2, 6, 5};

      /// A cube of side `s` blocks.
      void box(double x, double y, double z, float s, float[] c, float a) {
         if (s < 0.004F || a <= 0.01F) {
            return;
         }
         double h = s / 2.0;
         double[][] k = {{x - h, y - h, z - h}, {x + h, y - h, z - h}, {x + h, y + h, z - h}, {x - h, y + h, z - h},
            {x - h, y - h, z + h}, {x + h, y - h, z + h}, {x + h, y + h, z + h}, {x - h, y + h, z + h}};
         for (int f : FACES) {
            this.vertex(k[f][0], k[f][1], k[f][2], c, a);
         }
      }

      /// A particle (`s` in model pixels, 16 to the block) with its soft glow shell.
      void dot(double x, double y, double z, float s, float[] c, boolean glow, float a) {
         this.box(x, y, z, s / 16.0F, c, a);
         if (glow) {
            this.box(x, y, z, s * 2.6F / 16.0F, c, 0.16F * a);
         }
      }

      void dot(double x, double y, double z, float s, float[] c, boolean glow) {
         this.dot(x, y, z, s, c, glow, 1.0F);
      }

      /// A flat glowing square on the ground (`size` blocks), both faces: a flash that lies on the floor.
      void flat(double x, double y, double z, float size, float[] c, float a) {
         if (size < 0.01F || a <= 0.01F) {
            return;
         }
         double h = size / 2.0;
         this.vertex(x - h, y, z - h, c, a);
         this.vertex(x - h, y, z + h, c, a);
         this.vertex(x + h, y, z + h, c, a);
         this.vertex(x + h, y, z - h, c, a);
         this.vertex(x + h, y, z - h, c, a);
         this.vertex(x + h, y, z + h, c, a);
         this.vertex(x - h, y, z + h, c, a);
         this.vertex(x - h, y, z - h, c, a);
      }

      void emit(PoseStack.Pose pose, VertexConsumer out) {
         float[] d = this.data;
         for (int i = 0; i < this.size; i += 7) {
            out.addVertex(pose, d[i], d[i + 1], d[i + 2]).setUv(0.0F, 0.0F).setColor(d[i + 3], d[i + 4], d[i + 5], d[i + 6]);
         }
      }
   }

   /// Her facing at the effect's start: {front x, front z, right x, right z}.
   static float[] frame(float yaw) {
      float r = yaw * Mth.DEG_TO_RAD;
      float fx = -Mth.sin(r), fz = Mth.cos(r);
      return new float[]{fx, fz, -fz, fx};
   }

   static Vec3 bone(AmalythEntity a, String name, float partial) {
      Vec3 off = a.getCachedBoneOffset(name);
      Vec3 at = a.getPosition(partial);
      return Vec3.ZERO.equals(off) ? at.add(0, 1.6, 0) : at.add(off);
   }

   /// Her mouth: a little in front of her head (her model's `mouth` bone is a scene anchor, not her mouth).
   static Vec3 mouth(AmalythEntity a, float partial) {
      float r = a.getYHeadRot() * Mth.DEG_TO_RAD;
      return bone(a, "head", partial).add(-Mth.sin(r) * 0.3, -0.12, Mth.cos(r) * 0.3);
   }

   // ---- the render ----

   @SubscribeEvent
   public void onSubmit(SubmitCustomGeometryEvent event) {
      Minecraft mc = Minecraft.getInstance();
      com.goonercraft.entity.AmalythEntity aiming = com.goonercraft.client.entity.AmalythBlinkAim.aimingWith();
      if (mc.level == null || aiming == null && EFFECTS.isEmpty() && IMPACTS.isEmpty() && RIDE.isEmpty() && OTHER_BOOSTS.isEmpty() && mc.level.getEntitiesOfClass(
         net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball.class, new AABB(event.getLevelRenderState().cameraRenderState.pos, event.getLevelRenderState().cameraRenderState.pos).inflate(64)).isEmpty()) {
         return;
      }
      CameraRenderState camera = event.getLevelRenderState().cameraRenderState;
      float partial = camera.cameraEntityPartialTicks;
      Draw d = new Draw(camera.pos);
      for (Iterator<Map.Entry<AmalythEntity, List<Effect>>> it = EFFECTS.entrySet().iterator(); it.hasNext(); ) {
         Map.Entry<AmalythEntity, List<Effect>> entry = it.next();
         AmalythEntity a = entry.getKey();
         if (a.isRemoved() || a.level() != mc.level) {
            it.remove();
            continue;
         }
         entry.getValue().removeIf(e -> e.age() > LIFE.get(e.name) || !draw(d, a, e, e.age(), partial));
      }
      IMPACTS.removeIf(i -> Util.getMillis() >= (long)i[5] && !impact(d, i, (Util.getMillis() - (long)i[5]) / 1000.0F));
      OTHER_BOOSTS.entrySet().removeIf(entry -> {
         Effect e = entry.getKey();
         net.minecraft.world.entity.Entity g = entry.getValue().get();
         if (g == null || g.isRemoved() || e.age() > LIFE.get(e.name)) {
            return true;
         }
         var girl = (com.goonercraft.entity.BaseGirlEntity)g;
         Vec3 here = g.getPosition(partial);
         PixelFx.windBurst(d, here.add(0, 1.0, 0), e.dir, e.age(), e.seed, SUCCUBUS, here.add(girl.getCachedBoneOffset("wingLV13")),
            here.add(girl.getCachedBoneOffset("wingRV13")), here.add(0, 0.8, 0).subtract(e.dir.scale(0.8)));
         return false;
      });
      RIDE.removeIf(e -> {
         float age = e.age();
         if (age > LIFE.get(e.name)) {
            return true;
         }
         PixelFx.meteorImpact(d, e.origin, 1.8F, age, e.seed, PixelFx.VOIDFIRE);
         return false;
      });
      for (var ball : mc.level.getEntitiesOfClass(net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball.class,
         new AABB(camera.pos, camera.pos).inflate(64))) {   // her fireballs: a comet of void fire
         Vec3 at = ball.getPosition(partial);
         Vec3 v = ball.getDeltaMovement();
         PixelFx.comet(d, at, v.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : v.normalize(), (ball.tickCount + partial) / 20.0F, ball.getId() * 977, PixelFx.VOIDFIRE);
      }
      if (aiming != null) {   // seen through walls and her own wings: it may well land behind them
         Draw ghost = new Draw(camera.pos);
         blinkGhost(ghost, aiming, partial);
         if (ghost.size > 0) {
            event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), PortRenderTypes.seeThroughQuads(), ghost::emit);
         }
      }
      if (d.size > 0) {
         event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), RenderTypes.debugQuads(), d::emit);
      }
   }

   /// Her blink ghost's skeleton: chains of bones (their pivots as her model last placed them), drawn as lines of
   /// glowing cubes: spine to head, arms, legs, each wing's frame and the spokes of its membrane, the tail.
   static final String[][] GHOST_CHAINS = {
      {"body", "upperBody", "torso", "neck", "head", "eyes"},
      {"torso", "armL", "lowerArmL"}, {"torso", "armR", "lowerArmR"},
      {"body", "legL", "shinL"}, {"body", "legR", "shinR"},
      {"torso", "wingL", "wingLjoint", "wingL2", "wingLjoint2", "wingL3", "wingLV13"}, {"wingL", "wingLV0"}, {"wingLjoint", "wingLV4"}, {"wingLjoint2", "wingLV8"},
      {"torso", "wingR", "wingRjoint", "wingR2", "wingR2joint", "wingR3", "wingRV13"}, {"wingR", "wingRV0"}, {"wingRjoint", "wingRV4"}, {"wingR2joint", "wingRV8"},
      {"upperBody", "hip", "tail1", "tail2", "tail3", "tail4", "tail5", "tail6"}};

   /// Her ridden blink being aimed (client.entity.AmalythBlinkAim): a see-through ghost of her where she will land (her
   /// skeleton as she is posed right now, in glowing cubes with a shimmer running up it), a turning ring of motes under it
   /// and a dotted line out to it. Nothing while there is no room or the blink is cooling down. Drawn through walls.
   static void blinkGhost(Draw d, AmalythEntity a, float partial) {
      Vec3 to = com.goonercraft.client.entity.AmalythBlinkAim.target(a, partial);
      if (to == null) {
         return;
      }
      Vec3 here = a.getPosition(partial);
      float t = (Util.getMillis() % 100000L) / 1000.0F;
      float pulse = 0.8F + 0.2F * Mth.sin(t * 6.0F);
      for (String[] chain : GHOST_CHAINS) {
         Vec3 last = null;
         for (String name : chain) {
            Vec3 off = a.getCachedBoneOffset(name);
            if (Vec3.ZERO.equals(off)) {
               last = null;
               continue;
            }
            Vec3 p = to.add(off);
            d.box(p.x, p.y, p.z, 0.22F, PALE, 0.55F * pulse);
            if (last != null) {
               double length = last.distanceTo(p);
               for (double s = 0.14; s < length; s += 0.14) {
                  Vec3 q = last.add(p.subtract(last).scale(s / length));
                  float wave = 0.5F + 0.5F * Mth.sin(t * 5.0F - (float)(q.y - to.y) * 3.0F);
                  d.box(q.x, q.y, q.z, 0.13F, mix(MAGENTA, PALE, wave * 0.7F), 0.5F * pulse);
               }
            }
            last = p;
         }
      }
      for (int i = 0; i < 28; i++) {   // the ring she will land in, turning
         float ang = i / 28.0F * Mth.TWO_PI + t * 1.4F;
         d.dot(to.x + Mth.cos(ang) * 1.4, to.y + 0.1 + 0.08 * Mth.sin(t * 4.0F + i), to.z + Mth.sin(ang) * 1.4, 1.6F, i % 2 == 0 ? MAGENTA : VIOLET, true, 0.8F);
      }
      Vec3 from = here.add(0.0, 1.2, 0.0), end = to.add(0.0, 1.2, 0.0);
      double length = from.distanceTo(end);
      for (double s = 1.5; s < length - 0.5; s += 0.9) {   // the line out, motes drifting along it
         double k = (s + (t * 3.0) % 0.9) / length;
         Vec3 p = from.add(end.subtract(from).scale(Math.min(1.0, k)));
         d.dot(p.x, p.y, p.z, 1.1F, PALE, false, 0.5F);
      }
   }

   static boolean draw(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      switch (e.name) {
         case "warnline" -> warnline(d, a, e, age, partial);
         case "dive" -> dive(d, a, e, age, partial);
         case "skid" -> skid(d, a, e, age, partial);
         case "snarewarn" -> snarewarn(d, a, e, age, partial);
         case "snare" -> snare(d, a, e, age, partial);
         case "clawtrail" -> claw(d, a, e, age, partial, false);
         case "clawheavy" -> claw(d, a, e, age, partial, true);
         case "tailspin" -> tailspin(d, a, e, age, partial);
         case "voidstep" -> voidstep(d, a, e, age, partial);
         case "inhale" -> inhale(d, a, e, age, partial);
         case "breath" -> breath(d, a, e, age, partial);
         case "skybreath" -> skybreath(d, a, e, age, partial);
         case "leap" -> leap(d, a, e, age, partial);
         case "slam" -> slam(d, a, e, age, partial);
         case "gather" -> gather(d, a, e, age, partial);
         case "crack" -> crack(d, a, e, age, partial);
         case "roar" -> roar(d, a, e, age, partial);
         case "stagger" -> stagger(d, a, e, age, partial);
         case "rideboost" -> PixelFx.windBurst(d, a.getPosition(partial).add(0, 1.0, 0), e.dir, age, e.seed, PixelFx.VOIDFIRE,
            bone(a, "wingLV13", partial), bone(a, "wingRV13", partial), bone(a, "tail6", partial));
         case "rideblink" -> {
            Vec3 to = a.getPosition(partial).add(0, 1.2, 0);
            PixelFx.blinkOut(d, e.origin, age, e.seed, PixelFx.ARCANE);
            PixelFx.streak(d, e.origin, to, age, e.seed, PixelFx.VOIDFIRE);
            PixelFx.blinkIn(d, to, Math.max(0.0F, age - 0.05F), e.seed + 1, PixelFx.VOIDFIRE);
         }
         case "ridebreath" -> PixelFx.muzzle(d, mouth(a, partial), e.dir, age, e.seed, PixelFx.VOIDFIRE);
         default -> {
            return false;
         }
      }
      return true;
   }

   /// A ground warning just hit here: pixelfx meteor's impact in the warning's colour ramp, as wide as the warning was.
   /// False once it is over.
   static boolean impact(Draw d, double[] i, float age) {
      if (age > 2.4F) {
         return false;
      }
      int seed = (int)(i[0] * 31 + i[2] * 17) * 92821;
      if (i.length > 6) {   // a lane: ground slams running along it
         PixelFx.groundSlam(d, new Vec3(i[0], i[1], i[2]), (float)i[3] * 1.4F, age, seed, PixelFx.around((int)i[4]), true);
      } else {
         PixelFx.meteorImpact(d, new Vec3(i[0], i[1], i[2]), (float)i[3], age, seed, PixelFx.around((int)i[4]));
      }
      return true;
   }

   /// Her charge line: chevrons running out along her path, blinking faster as she is about to go.
   static void warnline(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float life = 1.5F, length = 14.0F;
      float[] f = frame(e.yaw);
      Vec3 o = e.origin;
      float reveal = smooth(0.0F, 0.35F, age), fade = 1.0F - smooth(life - 0.15F, life, age);
      float blink = 0.55F + 0.45F * Mth.sin(age * (8.0F + 18.0F * age));
      float run = (age * 7.5F) % 1.5F;
      for (float dd = run; dd < length * reveal; dd += 1.5F) {
         for (int s = -4; s <= 4; s++) {
            float back = Math.abs(s) * 0.056F, side = s * 0.0625F;
            double x = o.x + f[0] * (dd - back) + f[2] * side, z = o.z + f[1] * (dd - back) + f[3] * side;
            d.dot(x, o.y + 0.06, z, 0.8F, s == 0 ? WHITE : blink > 0.5F ? PALE : MAGENTA, s == 0, fade);
         }
      }
   }

   /// Her dive: wind tearing past in streaks, a thin wake off her wingtips and tail.
   static void dive(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float life = 0.5F;
      Vec3 body = bone(a, "body", partial);
      float[] f = frame(a.yBodyRot);
      for (int i = 0; i < 26; i++) {
         float off = range(e.seed, i, -0.9F, 0.9F), up = range(e.seed, i + 50, 0.25F, 1.9F);
         float speed = range(e.seed, i + 100, 0.8F, 1.4F), len = range(e.seed, i + 150, 0.6F, 1.4F);
         float run = ((age / life) * speed + hash(e.seed, i + 200)) % 1.0F;
         float start = 1.25F - run * 4.4F;
         for (float j = 0; j < len; j += 0.125F) {
            float dd = start - j;
            d.dot(body.x + f[0] * dd + f[2] * off, a.getY() + up, body.z + f[1] * dd + f[3] * off, 0.35F, j < 0.25F ? PALE : MAGENTA_DARK, false);
         }
      }
      String[] bones = {"wingLV13", "wingRV13", "tail6"};
      for (int k = 0; k < 3; k++) {
         Vec3 p = bone(a, bones[k], partial);
         for (int j = 1; j < 16; j++) {
            d.dot(p.x - f[0] * j * 0.14, p.y, p.z - f[1] * j * 0.14, 0.5F * (1 - j / 16.0F), k == 2 ? MAGENTA_DARK : MAGENTA, j < 3);
         }
      }
   }

   /// The skid: dust ploughed up ahead and to the sides.
   static void skid(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float life = 1.0F;
      float[] f = frame(e.yaw);
      Vec3 o = a.getPosition(partial);
      for (int i = 0; i < 80; i++) {
         float side = range(e.seed, i, -1, 1), speed = range(e.seed, i + 80, 1.3F, 3.8F), up = range(e.seed, i + 160, 0.6F, 2.1F);
         float[] p = fly(f[0] * speed * 0.6F + f[2] * side * speed, up, f[1] * speed * 0.6F + f[3] * side * speed, age, 3.8F, 3.5F);
         float s = (1 - age / life) * range(e.seed, i + 240, 1.0F, 2.4F);
         if (p[1] < -0.03F) {
            continue;
         }
         d.dot(o.x + f[0] * 0.6 + p[0], o.y + 0.03 + Math.max(0, p[1]), o.z + f[1] * 0.6 + p[2], s, i % 3 == 0 ? DUST_DARK : DUST, false);
      }
   }

   static final float SNARE = 7.0F;

   /// Where her chains will go: a thin gold line, blinking.
   static void snarewarn(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float[] f = frame(e.yaw);
      Vec3 o = a.getPosition(partial);
      boolean on = Mth.sin(age * 40.0F) > 0.0F;
      for (float dd = 0.5F; dd < SNARE; dd += 0.25F) {
         d.dot(o.x + f[0] * dd, o.y + 0.05, o.z + f[1] * dd, on ? 0.75F : 0.45F, on ? GOLD_LIGHT : GOLD_DARK, ((int)(dd * 4)) % 4 == 0);
      }
   }

   /// Her chains: two of them shoot out from her hand, bite at the end, then she hauls them home.
   static void snare(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float life = 1.05F;
      float[] f = frame(e.yaw);
      Vec3 hand = bone(a, "customHandR", partial);
      Vec3 base = a.getPosition(partial);
      float out = age < 0.15F ? (float)Math.pow(age / 0.15F, 0.6) : age < 0.4F ? 1.0F : 1.0F - smooth(0.4F, life, age);
      for (int k = 0; k < 2; k++) {
         float spread = (k == 0 ? 1 : -1) * 0.375F;
         Vec3 end = new Vec3(base.x + f[0] * SNARE + f[2] * spread, base.y + 0.9, base.z + f[1] * SNARE + f[3] * spread);
         Vec3 reach = hand.lerp(end, out);
         Vec3 along = reach.subtract(hand);
         double length = along.length();
         if (length < 0.1) {
            continue;
         }
         along = along.normalize();
         Vec3 side = along.cross(new Vec3(0, 1, 0)).normalize();
         float sag = age < 0.15F ? 0.0F : 0.25F * smooth(0.15F, 0.4F, age);
         int count = (int)(length / 0.16);
         for (int i = 0; i <= count; i++) {
            float u = i / (float)Math.max(1, count);
            Vec3 c = hand.add(along.scale(length * u)).add(0, -sag * Mth.sin(Mth.PI * u), 0);
            Vec3 across = i % 2 == 0 ? new Vec3(0, 1, 0) : side;
            float[] colour = (i + k) % 3 == 0 ? GOLD_LIGHT : GOLD;
            for (int j = 0; j < 10; j++) {         // a link: a ring of gold cubes, face on or side on
               float an = j / 10.0F * Mth.TWO_PI;
               Vec3 p = c.add(along.scale(Mth.cos(an) * 0.1)).add(across.scale(Mth.sin(an) * 0.056));
               d.dot(p.x, p.y, p.z, 0.45F, colour, j == 0);
            }
         }
         float bite = 1.0F - smooth(0.6F, life, age);
         d.dot(reach.x, reach.y, reach.z, 3.5F, GOLD_LIGHT, true, 0.5F * bite);
      }
      if (age < 0.25F) {
         d.dot(hand.x, hand.y, hand.z, 5.0F, GOLD_LIGHT, true, 0.6F * (1 - age / 0.25F));
      }
   }

   /// Samples a bone into an effect's trail each frame while young, and draws the trail: magenta at the head, fading
   /// into violet, wide as the swing.
   static void trail(Draw d, AmalythEntity a, Effect e, String bone, float age, float partial, float keep, float width, float[] hot, float[] cold, float sampleUntil) {
      ArrayDeque<float[]> t = e.trails.computeIfAbsent(bone, b -> new ArrayDeque<>());
      if (age < sampleUntil) {
         Vec3 p = bone(a, bone, partial);
         t.addLast(new float[]{age, (float)p.x, (float)p.y, (float)p.z});
      }
      while (!t.isEmpty() && age - t.peekFirst()[0] > keep) {
         t.removeFirst();
      }
      float[] prev = null;
      for (float[] s : t) {
         float k = 1.0F - (age - s[0]) / keep;
         if (prev != null) {
            double dx = s[1] - prev[1], dy = s[2] - prev[2], dz = s[3] - prev[3];
            int steps = Math.max(1, (int)(Math.sqrt(dx * dx + dy * dy + dz * dz) / 0.06));
            for (int i = 0; i < steps; i++) {
               float u = i / (float)steps;
               d.dot(prev[1] + dx * u, prev[2] + dy * u, prev[3] + dz * u, width * (0.4F + 0.6F * k), mix(cold, hot, k), k > 0.6F, Math.min(1.0F, k * 1.4F));
            }
         }
         prev = s;
      }
   }

   /// A claw swipe: pixelfx claw-swipe in front of her, raking the other way each swipe (the heavy one wider), plus the
   /// glowing trails behind her claws.
   static void claw(Draw d, AmalythEntity a, Effect e, float age, float partial, boolean heavy) {
      trail(d, a, e, "customHandR", age, partial, 0.18F, heavy ? 1.6F : 1.1F, WHITE, MAGENTA, 0.3F);
      trail(d, a, e, "customHandL", age, partial, 0.18F, heavy ? 1.6F : 1.1F, PALE, MAGENTA_DARK, 0.3F);
      float[] f = frame(e.yaw);
      Vec3 c = a.getPosition(partial).add(f[0] * 0.45, 1.35, f[1] * 0.45);
      float side = (e.seed / 7919) % 2 == 0 ? 1.0F : -1.0F;
      PixelFx.clawSwipe(d, c, f, age, e.seed, heavy, side, PixelFx.VOIDFIRE);
      if (heavy && age > 0.12F) {
         PixelFx.groundSlam(d, a.getPosition(partial).add(f[0] * 1.6, 0, f[1] * 1.6), 1.6F, age - 0.12F, e.seed + 3, PixelFx.VOIDFIRE);
      }
   }


   /// The tail sweep: the arc of her tail tip and a ring of dust thrown out at her feet.
   static void tailspin(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      trail(d, a, e, "tail6", age, partial, 0.3F, 2.0F, PALE, MAGENTA_DARK, 0.55F);
      trail(d, a, e, "tail4", age, partial, 0.25F, 1.3F, MAGENTA, VOID, 0.55F);
      float t = age - 0.15F;
      if (t > 0) {
         Vec3 o = a.getPosition(partial);
         float r = 0.6F + 3.4F * outExpo(t / 0.7F), fade = 1 - smooth(0.3F, 0.75F, t);
         int n = 64;
         for (int i = 0; i < n; i++) {
            float an = i / (float)n * Mth.TWO_PI + hash(e.seed, i) * 0.1F;
            float hop = Mth.sin(Mth.PI * clamp(t / 0.75F)) * range(e.seed, i + 64, 0.1F, 0.45F);
            d.dot(o.x + Mth.cos(an) * r, o.y + 0.05 + hop, o.z + Mth.sin(an) * r, 1.8F * fade, i % 3 == 0 ? DUST_DARK : DUST, false, fade);
         }
      }
   }

   /// The void step: pixelfx blink-out where she was, blink-in where she lands.
   static void voidstep(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      PixelFx.blinkOut(d, e.origin.add(0, 1.0, 0), age, e.seed, PixelFx.ARCANE);
      if (age > 0.35F) {
         PixelFx.blinkIn(d, a.getPosition(partial).add(0, 1.0, 0), age - 0.35F, e.seed + 1, PixelFx.VOIDFIRE);
      }
   }

   /// The inhale before her breath: motes drawn spiralling into her mouth.
   static void inhale(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      Vec3 m = mouth(a, partial);
      for (int i = 0; i < 48; i++) {
         float phase = (age * 0.9F + hash(e.seed, i)) % 1.0F;
         float r = 2.6F * (1 - phase) * (1 - phase);
         float th = range(e.seed, i + 48, 0, Mth.TWO_PI) + phase * 5.0F, ph = range(e.seed, i + 96, -0.9F, 0.9F);
         float grow = smooth(0, 0.3F, age);
         d.dot(m.x + Mth.cos(th) * Mth.cos(ph) * r, m.y + Mth.sin(ph) * r, m.z + Mth.sin(th) * Mth.cos(ph) * r, (0.5F + phase * 0.9F) * grow,
            phase > 0.8F ? WHITE : i % 2 == 0 ? MAGENTA : VIOLET, phase > 0.85F);
      }
      d.dot(m.x, m.y, m.z, 4.0F * smooth(0.3F, 1.5F, age), PALE, true, 0.7F);
   }

   /// Her breath: pixelfx fire-breath in her void fire, from her mouth along her breath's cone (her facing when none).
   static void breath(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float life = 2.1F, length = 11.0F;
      Vec3 m = mouth(a, partial);
      float r = a.getYHeadRot() * Mth.DEG_TO_RAD;
      Vec3 aimAt = a.position().add(-Mth.sin(r) * length, 0.3, Mth.cos(r) * length);
      for (com.goonercraft.boss.Telegraph t : BossFxRenderer.LIVE) {    // her breath's cone: the stream fills exactly it
         if (t.shape == com.goonercraft.boss.Telegraph.CONE && t.a.distanceTo(a.position()) < 4.0) {
            aimAt = t.b.add(0, 0.3, 0);
            length = (float)Math.hypot(t.b.x - t.a.x, t.b.z - t.a.z);
         }
      }
      float on = smooth(0, 0.12F, age) * (1 - smooth(life - 0.25F, life, age));
      PixelFx.fireBreath(d, m, aimAt.subtract(m).normalize(), length, age, on, e.seed, PixelFx.VOIDFIRE);
   }

   /// Her breath scene's finish: head tipped back, a plume of void fire up at the sky (a little forward of straight up).
   static void skybreath(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float r = a.getYHeadRot() * Mth.DEG_TO_RAD;
      Vec3 up = new Vec3(-Mth.sin(r) * 0.3, 1.0, Mth.cos(r) * 0.3).normalize();
      Vec3 m = bone(a, "head", partial).add(up.scale(0.4));
      float on = smooth(0, 0.12F, age) * (1 - smooth(1.15F, 1.4F, age));
      PixelFx.fireBreath(d, m, up, 6.5F, age, on, e.seed, PixelFx.VOIDFIRE);
   }

   /// Take off: a ring of dust and streaks rushing down past her.
   static void leap(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      Vec3 o = e.origin;
      float r = 0.5F + 3.0F * outExpo(age / 0.6F), fade = 1 - smooth(0.25F, 0.8F, age);
      for (int i = 0; i < 56; i++) {
         float an = i / 56.0F * Mth.TWO_PI;
         d.dot(o.x + Mth.cos(an) * r, o.y + 0.08 + hash(e.seed, i) * 0.3F * fade, o.z + Mth.sin(an) * r, 2.0F * fade, i % 3 == 0 ? DUST_DARK : DUST, false, fade);
      }
      Vec3 b = a.getPosition(partial);
      for (int i = 0; i < 18; i++) {
         float off = range(e.seed, i + 60, -0.8F, 0.8F), off2 = range(e.seed, i + 80, -0.8F, 0.8F);
         float run = (age * 2.5F + hash(e.seed, i + 100)) % 1.0F;
         for (int j = 0; j < 8; j++) {
            d.dot(b.x + off, b.y + 0.4 + run * 2.0 - j * 0.12, b.z + off2, 0.4F * fade, j == 0 ? PALE : MAGENTA_DARK, false, fade);
         }
      }
   }

   /// Her landing: pixelfx ground-slam, big.
   static void slam(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      PixelFx.groundSlam(d, a.getPosition(partial), 6.0F, age, e.seed, PixelFx.VOIDFIRE);
   }

   /// Calling the meteors: motes spiral up round her into a turning rune ring over her raised hands.
   static void gather(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float life = 3.8F;
      Vec3 o = a.getPosition(partial);
      Vec3 hands = bone(a, "customHandR", partial).add(bone(a, "customHandL", partial)).scale(0.5);
      float on = smooth(0, 0.4F, age) * (1 - smooth(life - 0.4F, life, age));
      for (int i = 0; i < 70; i++) {
         float u = (age * 0.45F + hash(e.seed, i)) % 1.0F;
         float th = range(e.seed, i + 70, 0, Mth.TWO_PI) + u * 7.0F, r = 2.4F * (1 - u) + 0.3F;
         double y = o.y + u * (hands.y - o.y + 0.6);
         d.dot(o.x + Mth.cos(th) * r, y, o.z + Mth.sin(th) * r, (0.6F + u) * on, u > 0.8F ? WHITE : i % 2 == 0 ? MAGENTA : VIOLET, u > 0.85F);
      }
      float spin = age * 2.2F;
      for (int k = 0; k < 2; k++) {
         float rr = k == 0 ? 1.1F : 0.75F;
         int n = k == 0 ? 36 : 24;
         for (int i = 0; i < n; i++) {
            float an = i / (float)n * Mth.TWO_PI + (k == 0 ? spin : -spin * 1.4F);
            boolean rune = i % 3 == 0;
            d.dot(hands.x + Mth.cos(an) * rr, hands.y + 0.5 + k * 0.12, hands.z + Mth.sin(an) * rr, (rune ? 1.2F : 0.6F) * on, rune ? PALE : MAGENTA, rune, on);
         }
      }
      d.dot(hands.x, hands.y + 0.5, hands.z, 5.0F * on * (0.8F + 0.2F * Mth.sin(age * 9.0F)), WHITE, true, 0.6F);
   }

   /// The crack slam: pixelfx ground-slam where her fists hit.
   static void crack(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float[] f = frame(e.yaw);
      PixelFx.groundSlam(d, e.origin.add(f[0] * 0.8, 0, f[1] * 0.8), 4.5F, age, e.seed, PixelFx.VOIDFIRE);
   }

   /// The roar: rings of force rolling out from her mouth, dust lifted off the ground round her.
   static void roar(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      Vec3 m = mouth(a, partial);
      for (int ring = 0; ring < 4; ring++) {
         float t = age - ring * 0.3F;
         if (t <= 0 || t > 0.9F) {
            continue;
         }
         float r = 0.3F + 5.0F * outExpo(t / 0.9F), fade = 1 - smooth(0.25F, 0.9F, t);
         int n = (int)(r * 14);
         for (int i = 0; i < n; i++) {          // a sphere's equator and a tilted ring: reads as a shell
            float an = i / (float)n * Mth.TWO_PI;
            d.dot(m.x + Mth.cos(an) * r, m.y, m.z + Mth.sin(an) * r, 1.2F * fade, ring % 2 == 0 ? PALE : MAGENTA, false, fade * 0.9F);
            d.dot(m.x + Mth.cos(an) * r * 0.7, m.y + Mth.sin(an) * r * 0.7, m.z + Mth.sin(an + 1.3F) * r * 0.35, 0.8F * fade, MAGENTA, false, fade * 0.6F);
         }
      }
      Vec3 o = a.getPosition(partial);
      for (int i = 0; i < 60; i++) {
         float th = range(e.seed, i, 0, Mth.TWO_PI), r0 = range(e.seed, i + 60, 1.0F, 5.0F);
         float u = (age * 0.8F + hash(e.seed, i + 120)) % 1.0F;
         float fade = 1 - smooth(1.4F, 1.8F, age);
         d.dot(o.x + Mth.cos(th) * (r0 + u * 1.2F), o.y + u * 1.5F, o.z + Mth.sin(th) * (r0 + u * 1.2F), 1.6F * (1 - u) * fade, i % 2 == 0 ? DUST : DUST_DARK, false);
      }
   }

   /// Stunned: pixelfx stunned, stars circling her head.
   static void stagger(Draw d, AmalythEntity a, Effect e, float age, float partial) {
      float fade = smooth(0, 0.2F, age) * (1 - smooth(4.6F, 5.0F, age));
      PixelFx.stunned(d, bone(a, "head", partial).add(0, 0.55, 0), age, fade, e.seed);
   }
}
