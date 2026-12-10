package com.goonercraft.client.model;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/// Procedural secondary motion ("jiggle") for a girl's soft parts, applied after the animations every frame (client).
///
/// Each part has a damped spring that follows a *driver* - a signal made from the animated motion of the bones under
/// it (root, hips, upper body, head). The spring lags behind, overshoots and settles; the lag is added on top of the
/// animated pose of the part's bones. So the bounce follows whatever the animation does (walking, idle, scenes) without
/// keyframes, and parts that are keyed by hand keep their keys (the offset only adds to them).
///
/// GeckoLib does not always reset bones an animation leaves alone, so every applied offset is remembered and taken out
/// again the next frame when the bone still holds the value we wrote (no accumulation, no drift).
public final class PortJiggle {
   private PortJiggle() {
   }

   /// One damped spring (unit mass): `x'' = k (target - x) - c x'`.
   static final class Spring {
      float position;
      float velocity;
      boolean started;

      /// Advances by dt seconds and returns the lag behind the target.
      float update(float target, float dt, float stiffness, float damping) {
         if (!this.started) {
            this.position = target;
            this.started = true;
         }

         for (float left = dt; left > 0.0F; left -= STEP) {
            float h = Math.min(STEP, left);
            this.velocity += (stiffness * (target - this.position) - damping * this.velocity) * h;
            this.position += this.velocity * h;
         }

         return this.position - target;
      }
   }

   /// What was written into one bone channel last frame.
   static final class Applied {
      float lastFinal = Float.NaN;
      float lastOffset;
   }

   static final class State {
      final Spring chestY = new Spring();
      final Spring chestZ = new Spring();
      final Spring buttY = new Spring();
      final Spring tails = new Spring();
      final Spring futa = new Spring();
      float lastWorldY = Float.NaN;
      final Map<String, Applied> applied = new HashMap<>();
      long lastNanos;
   }

   static final float STEP = 1.0F / 240.0F;
   static final float MAX_LAG = 3.0F;
   // spring tuning: stiffness / damping (lower damping = more bounce)
   static final float CHEST_K = 180.0F, CHEST_C = 9.0F;
   static final float BUTT_K = 140.0F, BUTT_C = 8.5F;
   static final float TAILS_K = 55.0F, TAILS_C = 5.5F;
   // how strongly the lag shows on the bones
   static final float CHEST_ROT = 0.11F, CHEST_ROT_Z = 0.05F, CHEST_POS = 0.25F, BUTT_ROT = 0.09F, TAIL_SWING = 0.55F, TAIL_LIFT = 0.07F;

   private static final Map<Object, State> STATES = new WeakHashMap<>();

   /// Adds this frame's jiggle to the girl's chest, butt and hair-tail bones (missing bones are skipped).
   public static void apply(Object entity, GirlAnimationProcessor<?> processor) {
      apply(entity, processor, 1.0F);
   }

   /// As [#apply(Object, GirlAnimationProcessor)] with the chest bounce scaled by `chest` (a small soft chest).
   public static void apply(Object entity, GirlAnimationProcessor<?> processor, float chest) {
      apply(entity, processor, chest, true);
   }

   /// As [#apply(Object, GirlAnimationProcessor, float)]; `tails` false leaves the hair tails to the animation (held in
   /// someone's hands: the snow girl's tails in his fists in doggy fast).
   public static void apply(Object entity, GirlAnimationProcessor<?> processor, float chest, boolean tails) {
      State state = STATES.computeIfAbsent(entity, e -> new State());
      long now = System.nanoTime();
      float dt = state.lastNanos == 0L ? 0.0F : Math.min((now - state.lastNanos) / 1.0E9F, 0.05F);
      state.lastNanos = now;

      // drivers: animated motion of the body (positions in pixels, rotations in radians -> scaled to pixels)
      float bodyY = posY(processor, "dd") + posY(processor, "slime") + posY(processor, "body");   // slime rig / Ellie rig
      float bodyZ = posZ(processor, "dd") + posZ(processor, "slime") + posZ(processor, "body");
      float chestY = bodyY + 4.0F * (rotX(processor, "upperBody") + rotX(processor, "torso"));
      float chestZ = bodyZ + posZ(processor, "upperBody");
      float buttY = bodyY + posY(processor, "hip") + 4.0F * rotX(processor, "hip");
      float turn = rotY(processor, "head") + rotY(processor, "upperBody") + rotZ(processor, "upperBody");

      float lagChestY = clamp(state.chestY.update(chestY, dt, CHEST_K, CHEST_C));
      float lagChestZ = clamp(state.chestZ.update(chestZ, dt, CHEST_K, CHEST_C));
      float lagButtY = clamp(state.buttY.update(buttY, dt, BUTT_K, BUTT_C));
      float lagTurn = Math.max(-0.6F, Math.min(0.6F, state.tails.update(turn, dt, TAILS_K, TAILS_C)));

      for (String side : new String[]{"boobL", "boobR"}) {
         PortBone bone = processor.getBone(side);
         if (bone != null) {
            add(state, side + ".rx", bone.getRotationX(), chest * (lagChestY * CHEST_ROT + lagChestZ * CHEST_ROT_Z), bone::setRotationX);
            add(state, side + ".py", bone.getPositionY(), chest * lagChestY * CHEST_POS, bone::setPositionY);
         }
      }

      for (String side : new String[]{"cheekL", "cheekR"}) {
         PortBone bone = processor.getBone(side);
         if (bone != null) {
            add(state, side + ".rx", bone.getRotationX(), lagButtY * BUTT_ROT, bone::setRotationX);
         }
      }

      String[][] tailBones = tails ? new String[][]{{"tailL2", "1"}, {"tailL3", "1.6"}, {"tailR2", "1"}, {"tailR3", "1.6"}} : new String[0][];
      for (String[] tail : tailBones) {
         PortBone bone = processor.getBone(tail[0]);
         if (bone != null) {
            float scale = Float.parseFloat(tail[1]);
            add(state, tail[0] + ".rz", bone.getRotationZ(), -lagTurn * TAIL_SWING * scale, bone::setRotationZ);
            add(state, tail[0] + ".rx", bone.getRotationX(), lagChestY * TAIL_LIFT * scale, bone::setRotationX);
         }
      }
   }

   /// The last futa lag worked out (pixels), for the dev probes.
   public static volatile float lastFutaLag, lastFutaDriver;
   public static volatile int futaCalls;
   static final float FUTA_K = 150.0F, FUTA_C = 5.5F;
   static final float FUTA_ROT = 0.08F, BALLS_POS = 0.30F, BALLS_ROT = 0.06F;

   /// Her futa bounces with her: a spring behind her body's animated motion (body, upper body, her flight tilt) and her
   /// rise and fall in the world (`worldY`, blocks), on her shaft's pitch and her balls (`futaCock`, `futaBallLL/LR`).
   /// Her flight animations key her breasts' bounce by hand but never her futa.
   public static void futa(Object entity, GirlAnimationProcessor<?> processor, double worldY) {
      State state = STATES.computeIfAbsent(entity, e -> new State());
      long now = System.nanoTime();
      float dt = state.lastNanos == 0L ? 0.0F : Math.min((now - state.lastNanos) / 1.0E9F, 0.05F);
      state.lastNanos = now;
      float y = (float)worldY * 16.0F;
      if (Float.isNaN(state.lastWorldY) || Math.abs(y - state.lastWorldY) > 48.0F) {
         state.lastWorldY = y;   // first frame, or a teleport: no jolt
      }
      state.lastWorldY += (y - state.lastWorldY) * 0.5F;
      float driver = posY(processor, "body") + 4.0F * (rotX(processor, "upperBody") + rotX(processor, "body") + rotX(processor, "rotationTool"))
         + 0.5F * state.lastWorldY;
      float lag = clamp(state.futa.update(driver, dt, FUTA_K, FUTA_C));
      lastFutaLag = lag;
      lastFutaDriver = driver;
      futaCalls++;
      PortBone cock = processor.getBone("futaCock");
      if (cock != null) {
         add(state, "futaCock.rx", cock.getRotationX(), lag * FUTA_ROT, cock::setRotationX);
      }

      for (String side : new String[]{"futaBallLL", "futaBallLR"}) {
         PortBone bone = processor.getBone(side);
         if (bone != null) {
            add(state, side + ".py", bone.getPositionY(), lag * BALLS_POS, bone::setPositionY);
            add(state, side + ".rx", bone.getRotationX(), lag * BALLS_ROT, bone::setRotationX);
         }
      }
   }

   /// An offset of a model's own on a bone value, kept per entity like the jiggle's (taken back off next frame when the
   /// animation left the bone alone), so it never piles up or sticks once the offset goes back to 0.
   public static void offset(Object entity, String key, float current, float offset, Consumer<Float> setter) {
      add(STATES.computeIfAbsent(entity, e -> new State()), key, current, offset, setter);
   }

   /// Writes `animated value + offset`, first removing last frame's offset if the animation left the bone alone.
   static void add(State state, String key, float current, float offset, Consumer<Float> setter) {
      Applied applied = state.applied.computeIfAbsent(key, k -> new Applied());
      float base = current == applied.lastFinal ? current - applied.lastOffset : current;
      float value = base + offset;
      setter.accept(value);
      applied.lastFinal = value;
      applied.lastOffset = offset;
   }

   private static float clamp(float lag) {
      return Math.max(-MAX_LAG, Math.min(MAX_LAG, lag));
   }

   private static float posY(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getPositionY();
   }

   private static float posZ(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getPositionZ();
   }

   private static float rotX(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getRotationX();
   }

   private static float rotY(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getRotationY();
   }

   private static float rotZ(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getRotationZ();
   }
}
