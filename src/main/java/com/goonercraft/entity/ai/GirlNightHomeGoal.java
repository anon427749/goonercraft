package com.goonercraft.entity.ai;

import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

/// At night a girl without a master goes home and stays in: she walks to the bed of her house (the nearest bed around
/// her home, else her home itself) and potters about the room until morning. Monsters are out, so she doesn't stand
/// in the field where you would have to talk to her among zombies.
public class GirlNightHomeGoal extends Goal {
   static final int BED_SEARCH = 12;
   static final double ARRIVED = 3.0;
   static final int ROOM = 3;
   private final BaseGirlEntity girl;
   private BlockPos home;
   private int searchCooldown;
   private int potterCooldown;

   public GirlNightHomeGoal(BaseGirlEntity girl) {
      this.girl = girl;
      this.setFlags(EnumSet.of(Goal.Flag.MOVE));
   }

   private boolean night() {
      return this.girl.level().isDarkOutside() && !this.girl.hasMaster() && this.girl.getCurrentAction() == Action.NULL
         && !this.girl.homePos.equals(Vec3.ZERO);
   }

   @Override
   public boolean canUse() {
      if (!this.night()) {
         this.home = null;
         return false;
      }

      if (this.home == null || --this.searchCooldown <= 0) {
         this.home = this.findHome();
         this.searchCooldown = 200;
      }

      return true;
   }

   @Override
   public boolean canContinueToUse() {
      return this.night() && this.home != null;
   }

   /// Her bed (the nearest one around her home), standing beside it; her home when she has no bed.
   private BlockPos findHome() {
      BlockPos centre = BlockPos.containing(this.girl.homePos);
      BlockPos best = null;
      double bestDistance = Double.MAX_VALUE;
      for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-BED_SEARCH, -3, -BED_SEARCH), centre.offset(BED_SEARCH, 3, BED_SEARCH))) {
         if (this.girl.level().getBlockState(pos).is(BlockTags.BEDS)) {
            double distance = pos.distSqr(centre);
            if (distance < bestDistance) {
               bestDistance = distance;
               best = pos.immutable();
            }
         }
      }

      return best != null ? best : centre;
   }

   @Override
   public void start() {
      this.potterCooldown = 0;
   }

   @Override
   public void tick() {
      if (this.home == null) {
         return;
      }

      Vec3 target = Vec3.atBottomCenterOf(this.home);
      double distance = this.girl.position().distanceTo(target);
      if (distance > ARRIVED + ROOM) {
         // on her way home
         if (this.girl.getNavigation().isDone() || this.girl.tickCount % 40 == 0) {
            this.girl.getNavigation().moveTo(target.x, target.y, target.z, 0.5);
         }

         return;
      }

      // home: a few slow steps around the room now and then
      if (--this.potterCooldown <= 0 && this.girl.getNavigation().isDone()) {
         this.potterCooldown = 80 + this.girl.getRandom().nextInt(120);
         int dx = this.girl.getRandom().nextInt(ROOM * 2 + 1) - ROOM;
         int dz = this.girl.getRandom().nextInt(ROOM * 2 + 1) - ROOM;
         BlockPos step = this.home.offset(dx, 0, dz);
         if (this.girl.level().getBlockState(step).isAir() || !this.girl.level().getBlockState(step).isSolid()) {
            this.girl.getNavigation().moveTo(step.getX() + 0.5, step.getY(), step.getZ() + 0.5, 0.3);
         }
      }
   }

   @Override
   public void stop() {
      this.girl.getNavigation().stop();
   }
}
