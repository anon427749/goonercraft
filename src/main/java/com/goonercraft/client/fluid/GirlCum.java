package com.goonercraft.client.fluid;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.phys.Vec3;

/// CLIENT: a finish in pulses through [FluidDrops#spurt], the same real fluid as his own ([com.goonercraft.client.self.SelfActions]).
///   - [#fromBones]: her own dick (Galath's futa, Elliot): every pulse leaves the tip bone along base -> tip, so it
///     follows her pose; used when he finishes inside her, so they come together;
///   - [#aimed]: his dick in her scene (the stand-in's tip) at a point on her (Amber's handjob: one of her eyes), each
///     pulse aimed with the arc's drop, so the first lands on the spot.
/// Bone positions come from her tracked bones ([BaseGirlEntity#getBoneWorldPosition], filled in when she is drawn):
/// [#track] them a little before (a bone tracked the first time reads zero until her next frame). Ticked from
/// [com.goonercraft.client.entity.CumTrails].
public final class GirlCum {
   /// Ticks between pulses, and the strength lost per pulse (the first is the strongest).
   static final int PULSE_TICKS = 8;
   /// A pulse pumps out over this many ticks, a few drops each tick from where the tip is then: the stream stays on the
   /// tip while it comes (all of it at once left the tip at once: a rope in the air ahead of the dick).
   static final int STREAM_TICKS = 5;
   static final int DROPS_PER_TICK = 3;
   static final double FADE = 0.2;

   static final List<Shot> SHOTS = new ArrayList<>();
   /// The source of his drops in her scene (not her: they must catch on her face at once).
   static final Object HIS = new Object();

   static final class Shot {
      final BaseGirlEntity girl;
      final Supplier<Vec3> from;
      final Supplier<Vec3> direction;
      final int pulses;
      final double speed;
      final double volume;
      /// Whose drops they are (a drop doesn't catch on its source for its first ticks): her for her own, him for his.
      final Object source;
      /// Where on her it lands for sure (aimed shots): drops put right onto her faces there ([BodyFluid#splash]),
      /// so it stays on the spot even when her pose turns that face down; null for her own.
      Supplier<Vec3> onto;
      /// This pulse's aim off the spot (aimed shots): each pulse a rope of its own, not all in one blob.
      Vec3 jitter = Vec3.ZERO;
      int fired;
      int wait;
      int tries;
      /// Clear liquid (her squirt), not cum.
      boolean clear;
      /// The pulse being pumped out: ticks left, its last drop, its shot id.
      int streaming;
      FluidDrops.Drop last;
      int streamShot;

      Shot(BaseGirlEntity girl, Supplier<Vec3> from, Supplier<Vec3> direction, int pulses, double speed, double volume, Object source) {
         this.girl = girl;
         this.source = source;
         this.from = from;
         this.direction = direction;
         this.pulses = pulses;
         this.speed = speed;
         this.volume = volume;
      }
   }

   private GirlCum() {
   }

   /// Starts tracking her bones (their world places are known from her next frame on).
   public static void track(BaseGirlEntity girl, String... bones) {
      for (String bone : bones) {
         girl.getCachedBoneOffset(bone);
      }
   }

   /// Whether she is in the middle of a finish.
   public static boolean active(BaseGirlEntity girl) {
      return SHOTS.stream().anyMatch(s -> s.girl == girl);
   }

   /// Her own finish out of her dick as drawn ([BaseGirlEntity#dickBones], [BodyFluid#dick]: right on her rig even
   /// where its bones are scaled), `pulses` spurts along it, a little past its tip.
   public static void fromDick(BaseGirlEntity girl, int pulses) {
      if (active(girl) || girl.dickBones() == null) {
         return;
      }

      SHOTS.add(new Shot(girl, () -> {
         Vec3[] d = BodyFluid.dick(girl);
         if (d == null) {
            return null;
         }

         Vec3 along = d[0].subtract(d[1]);
         return along.lengthSqr() < 1.0E-8 ? d[0] : d[0].add(along.normalize().scale(0.03));
      }, () -> {
         Vec3[] d = BodyFluid.dick(girl);
         return d == null ? null : d[0].subtract(d[1]);
      }, pulses, 0.32, FluidDrops.REF_VOLUME * 6.0, girl));
   }

   /// His solo finish (Elliot's): `pulses` soft spurts out of his tip that come down on his own belly and chest and stay
   /// there (thrown like [#aimed], so they stick to him; his own [#fromDick] drops don't land on him).
   public static void ontoSelf(BaseGirlEntity girl, int pulses, double speed) {
      if (active(girl) || girl.dickBones() == null) {
         return;
      }

      aimed(girl, () -> {
         Vec3[] d = BodyFluid.dick(girl);
         if (d == null) {
            return null;
         }

         Vec3 along = d[0].subtract(d[1]);
         return along.lengthSqr() < 1.0E-8 ? d[0] : d[0].add(along.normalize().scale(0.03));
      }, () -> {
         Vec3[] d = BodyFluid.dick(girl);
         Vec3 mouth = BodyFluid.anchor(girl, "mouth");
         return d == null || mouth == null ? null : d[1].add(mouth.subtract(d[1]).scale(0.45));   // his belly and chest
      }, pulses, speed);
   }

   /// Her own finish: `pulses` spurts out of `tip` along `base` -> `tip` (nothing while one is still going).
   public static void fromBones(BaseGirlEntity girl, String tip, String base, int pulses) {
      if (active(girl)) {
         return;
      }

      track(girl, tip, base);
      SHOTS.add(new Shot(girl, () -> bone(girl, tip), () -> {
         Vec3 t = bone(girl, tip);
         Vec3 b = bone(girl, base);
         return t == null || b == null ? null : t.subtract(b);
      }, pulses, 0.32, FluidDrops.REF_VOLUME * 6.0, girl));
   }

   /// His finish in her scene: `pulses` spurts from `from` that come down on `target` (both read each pulse).
   public static void aimed(BaseGirlEntity girl, Supplier<Vec3> from, Supplier<Vec3> target, int pulses, double speed) {
      Shot[] self = new Shot[1];
      Shot shot = new Shot(girl, from, () -> {
         Vec3 at = from.get();
         Vec3 to = target.get();
         return at == null || to == null ? null : arc(at, to.add(self[0].jitter), speed);
      }, pulses, speed, FluidDrops.REF_VOLUME * 5.0, HIS);
      self[0] = shot;
      shot.onto = target;
      SHOTS.add(shot);
   }

   /// She squirts (her solo finish, the `solo_squirt` scene hook): clear liquid in a few quick pulses from her pussy,
   /// forward and a little up, the way her hips face.
   public static void squirt(BaseGirlEntity girl) {
      Shot shot = new Shot(girl, () -> {
         Vec3 at = BodyFluid.anchor(girl, "vagina");
         return at != null ? at : girl.position().add(0.0, 0.35, 0.0);
      }, () -> {
         double yaw = Math.toRadians(girl.yBodyRot);
         return new Vec3(-Math.sin(yaw), 0.55, Math.cos(yaw));
      }, 4, 0.27, FluidDrops.REF_VOLUME * 9.0, girl);
      shot.clear = true;
      SHOTS.add(shot);
   }

   /// A drop of precum from her own dick's tip ([BaseGirlEntity#dickBones]): it wells up and rolls off. False: she
   /// has none, or it isn't drawn just now.
   public static boolean precum(BaseGirlEntity girl, double volume) {
      Vec3[] dick = BodyFluid.dick(girl);
      if (dick == null) {
         return false;
      }

      Vec3 tip = dick[0];
      Vec3 base = dick[1];

      Vec3 along = tip.subtract(base);
      along = along.lengthSqr() > 1.0E-8 ? along.normalize() : Vec3.ZERO;
      FluidDrops.emit(tip.add(along.scale(0.01)), along.scale(0.004).add(0.0, -0.004, 0.0), FluidDrops.REF_VOLUME * volume, girl, 6);
      return true;
   }

   /// A tracked bone's place in the world, null until it has been drawn once.
   public static Vec3 bone(BaseGirlEntity girl, String name) {
      Vec3 offset = girl.getCachedBoneOffset(name);
      return offset.lengthSqr() < 1.0E-10 ? null : offset.add(girl.position());
   }

   /// The way to throw a drop at `speed` from `at` so it comes down on `to`: aimed above it by the fall over the flight.
   static Vec3 arc(Vec3 at, Vec3 to, double speed) {
      Vec3 d = to.subtract(at);
      double flight = d.length() / Math.max(0.05, speed * 0.93);
      double lift = Math.min(0.5 * FluidDrops.GRAVITY * flight * flight, d.length() * 1.2);
      return d.add(0.0, lift, 0.0);
   }

   public static void tick() {
      SHOTS.removeIf(shot -> {
         if (!shot.girl.isAlive() || shot.fired >= shot.pulses || shot.tries > 60) {
            return true;
         }

         if (shot.wait-- > 0) {
            return false;
         }

         if (shot.onto != null && shot.fired > 0 && shot.tries == 0 && shot.streaming == 0) {   // the later pulses a little beside and below the first
            java.util.Random random = new java.util.Random();
            shot.jitter = new Vec3(random.nextGaussian() * 0.07, -0.03 * shot.fired + random.nextGaussian() * 0.03, random.nextGaussian() * 0.07);
         }

         Vec3 from = shot.from.get();
         Vec3 direction = shot.direction.get();
         if (from == null || direction == null || direction.lengthSqr() < 1.0E-8) {
            shot.tries++;   // her bones not drawn yet: try again next tick
            return false;
         }

         double strength = Math.max(0.3, 1.0 - FADE * shot.fired);
         if (shot.streaming == 0) {   // a new pulse
            shot.streaming = STREAM_TICKS;
            shot.last = null;
            shot.streamShot = FluidDrops.newShot();
            Vec3 onto = shot.onto == null ? null : shot.onto.get();
            if (onto != null && shot.fired == 0) {   // the first lands right on the spot for sure (her pose may turn it away)
               BodyFluid.splash(shot.girl, onto, 0.03, 3, FluidDrops.REF_VOLUME * 0.7);
            }
         }

         // this tick's part of the pulse: strongest at its start, slowing to its end, from the tip where it is now
         int done = STREAM_TICKS - shot.streaming;
         Vec3 dir = direction.normalize();
         java.util.Random random = new java.util.Random();
         for (int k = 0; k < DROPS_PER_TICK; k++) {
            double t = (done + (double)k / DROPS_PER_TICK) / STREAM_TICKS;   // 0 at the pulse's start, 1 at its end
            double speed = shot.speed * (0.6 + 0.4 * strength) * (1.0 - 0.55 * t) * (0.96 + random.nextDouble() * 0.08);
            Vec3 spread = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(0.001 + 0.003 * t);
            // a drop emitted later in the tick has flown less: started a little behind along the stream
            Vec3 at = from.add(dir.scale(speed * (1.0 - (double)k / DROPS_PER_TICK)));
            double share = shot.volume * strength / (STREAM_TICKS * DROPS_PER_TICK) * (1.5 - t);
            FluidDrops.Drop drop = FluidDrops.streamDrop(at, dir.scale(speed).add(spread), share, shot.source, shot.last, shot.streamShot, shot.clear);
            if (drop != null) {
               shot.last = drop;
            }
         }

         if (--shot.streaming > 0) {
            return false;   // the pulse goes on next tick
         }

         shot.fired++;
         shot.wait = PULSE_TICKS;
         return false;
      });
   }
}
