package com.goonercraft.entity;

import net.minecraft.world.entity.player.Input;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/// SERVER: how the girls you fly on (Amalyth, Galath) steer: she flies where her rider looks, WASD picks the direction
/// relative to his look, Ctrl a little faster, Space a boost on top; all of it through momentum, so she eases into a
/// speed, carries a boost and glides out when no key is held instead of stopping dead.
final class RiddenFlight {
   /// Cruise speed (blocks a tick), with Ctrl held a little more; a boost kicks this much on top, up to [#MAX_SPEED].
   static final double CRUISE = 0.62;
   static final double SPRINT = 1.35;
   static final double BOOST_KICK = 1.5;
   static final double MAX_SPEED = 2.6;
   /// Momentum: the share of the difference to the speed he asks for she takes on each tick. Quick to start, slower to
   /// shed a boost (it carries her), slowest with no key held (she glides out instead of stopping dead).
   static final double ACCEL = 0.14;
   static final double SHED = 0.07;
   static final double GLIDE = 0.05;
   /// Degrees a tick her body turns towards where he looks: her flight follows his look at once, her body catches up a
   /// moment later (what she banks on).
   static final float TURN_RATE = 14.0F;

   private RiddenFlight() {
   }

   /// Her velocity for the next tick from this one's, her rider's keys and look.
   static Vec3 steer(Vec3 velocity, Input input, Vec3 look, float riderYaw, int tickCount, boolean onGround) {
      float yaw = riderYaw * Mth.DEG_TO_RAD;
      Vec3 right = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
      Vec3 wish = Vec3.ZERO;
      if (input.forward()) {
         wish = wish.add(look);
      }

      if (input.backward()) {
         wish = wish.subtract(look.scale(0.6));
      }

      if (input.left()) {
         wish = wish.subtract(right.scale(0.75));
      }

      if (input.right()) {
         wish = wish.add(right.scale(0.75));
      }

      Vec3 target;
      double rate;
      if (wish.lengthSqr() > 1.0E-4) {
         double cruise = CRUISE * (input.sprint() && input.forward() ? SPRINT : 1.0);
         target = wish.scale(cruise / Math.max(1.0, wish.length()));
         rate = velocity.length() > target.length() + 0.05 ? SHED : ACCEL;
      } else {
         target = new Vec3(0.0, Math.sin(tickCount * 0.1) * 0.03, 0.0);   // hovering, a slow bob with her wing beats
         rate = GLIDE;
      }

      velocity = velocity.add(target.subtract(velocity).scale(rate));
      if (onGround && velocity.y < 0.0) {
         velocity = new Vec3(velocity.x, 0.0, velocity.z);
      }

      return velocity;
   }

   /// CLIENT: how fast her ridden flight animation plays: its wing beat (a quick upstroke, a long glide down) at
   /// hovering pace, about twice as quick at cruising speed and over, so the flapping shows while she flies.
   static double flapSpeed(net.minecraft.world.entity.Entity girl) {
      double speed = Math.sqrt((girl.getX() - girl.xo) * (girl.getX() - girl.xo) + (girl.getZ() - girl.zo) * (girl.getZ() - girl.zo));
      return 1.0 + Math.min(1.0, speed / CRUISE) * 0.9;
   }

   /// A boost: a kick on top of her speed, capped, the way he steers (WASD: back with S, sideways with A or D), along
   /// his look with no key held.
   static Vec3 boost(Vec3 velocity, Input input, Vec3 look, float riderYaw) {
      float yaw = riderYaw * Mth.DEG_TO_RAD;
      Vec3 right = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
      Vec3 way = Vec3.ZERO;
      if (input.forward()) {
         way = way.add(look);
      }

      if (input.backward()) {
         way = way.subtract(look);
      }

      if (input.left()) {
         way = way.subtract(right);
      }

      if (input.right()) {
         way = way.add(right);
      }

      way = way.lengthSqr() < 1.0E-4 ? look : way.normalize();
      velocity = velocity.add(way.scale(BOOST_KICK));
      return velocity.length() > MAX_SPEED ? velocity.normalize().scale(MAX_SPEED) : velocity;
   }

   /// CLIENT: where her rider sits, for his camera: she draws him in her own pose (the rider bones Head2 and Torso2 of
   /// her model), so his eye goes just above and behind the head she draws for him, clear of her head and horns. Null
   /// until her model has placed those bones once, or on the server.
   static Vec3 riderSeat(BaseGirlEntity girl, net.minecraft.world.entity.Entity passenger) {
      Vec3 neck = girl.getCachedBoneOffset("Head2");
      Vec3 hips = girl.getCachedBoneOffset("Torso2");
      if (!girl.level().isClientSide() || Vec3.ZERO.equals(neck) || Vec3.ZERO.equals(hips) || girl.getFirstPassenger() != passenger) {
         return null;
      }

      double yaw = Math.toRadians(girl.yBodyRot);
      Vec3 eye = neck.add(neck.subtract(hips).scale(0.33)).add(Math.sin(yaw) * 0.7, 0.95, -Math.cos(yaw) * 0.7);
      return girl.position().add(eye).subtract(0.0, passenger.getEyeHeight(), 0.0);
   }
}
