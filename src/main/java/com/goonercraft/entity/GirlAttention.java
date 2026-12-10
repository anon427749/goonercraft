package com.goonercraft.entity;

import java.util.UUID;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/// SERVER: a girl giving a player her attention: he right-clicked her or talks to her, so she walks to the spot in
/// front of him and faces him, her own walking goals paused, until he closes her menu, walks off or a scene starts.
final class GirlAttention {
   private final BaseGirlEntity girl;

   GirlAttention(BaseGirlEntity girl) {
      this.girl = girl;
   }

   /// The player she is giving her attention to (he right-clicked her or talks to her), and until when (her tick).
   private UUID attending;
   private int attendUntil;
   /// Where she stands for him: in front of him as he looked at her when he clicked (fixed, so she doesn't run around
   /// him when he turns), and where he stood then.
   private Vec3 attendSpot;
   private Vec3 attendFrom;
   /// How long she stays with him after his last click or word (her menu open; closing it lets her go at once).
   static final int ATTEND_TICKS = 400;

   /// SERVER: he wants her: she comes and stands in front of him, facing him, while her menu is open ([#ATTEND_TICKS]
   /// at most; [#stopAttending] when he closes it).
   void attend(Player player) {
      if (!player.getUUID().equals(this.attending) || this.attendSpot == null || player.position().distanceToSqr(this.attendFrom) > 1.0) {
         Vec3 ahead = player.getViewVector(1.0F).multiply(1.0, 0.0, 1.0);
         ahead = ahead.lengthSqr() < 1.0E-4 ? Vec3.ZERO : ahead.normalize().scale(1.7);
         this.attendSpot = player.position().add(ahead);
         this.attendFrom = player.position();
      }

      this.attending = player.getUUID();
      this.attendUntil = girl.tickCount + ATTEND_TICKS;
   }

   /// SERVER: he closed her menu: she goes back to what she was doing.
   void stopAttending(Player player) {
      if (player.getUUID().equals(this.attending)) {
         this.attending = null;
         this.attendSpot = null;
         girl.getNavigation().stop();
      }
   }

   void tick() {
      // while she attends to him her own walking goals (strolling, going home) wait, so she doesn't wander off mid talk
      if (this.attending == null) {
         girl.goalSelector.enableControlFlag(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE);
         return;
      }

      girl.goalSelector.disableControlFlag(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE);

      Player player = girl.level().getPlayerByUUID(this.attending);
      if (player == null || girl.tickCount > this.attendUntil || girl.getCurrentAction() != Action.NULL || girl.getInteractionPlayerUUID() != null
         || girl.isPassenger() || girl.isNoAi() || girl.distanceToSqr(player) > 24.0 * 24.0
         || this.attendSpot == null || player.position().distanceToSqr(this.attendFrom) > 3.0 * 3.0) {   // he walked off
         this.attending = null;
         this.attendSpot = null;
         return;
      }

      Vec3 spot = this.attendSpot;
      if (girl.position().distanceToSqr(spot.x, girl.getY(), spot.z) > 0.6 * 0.6 && girl.distanceToSqr(player) > 1.2 * 1.2) {
         if (girl.tickCount % 10 == 0 && girl.getNavigation().isDone()) {
            girl.getNavigation().moveTo(spot.x, spot.y, spot.z, 0.5);
         }
      } else if (!girl.getNavigation().isDone()) {
         girl.getNavigation().stop();
      }

      girl.getLookControl().setLookAt(player, 30.0F, 30.0F);
      if (girl.getNavigation().isDone()) {
         double dx = player.getX() - girl.getX();
         double dz = player.getZ() - girl.getZ();
         float yaw = (float)(Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0F;
         girl.setYRot(net.minecraft.util.Mth.approachDegrees(girl.getYRot(), yaw, 20.0F));
         girl.yBodyRot = girl.getYRot();
      }
   }
}
