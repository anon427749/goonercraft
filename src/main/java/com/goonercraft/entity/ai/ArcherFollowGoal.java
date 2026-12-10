package com.goonercraft.entity.ai;

import com.goonercraft.entity.AmberEntity;
import com.goonercraft.entity.BaseGirlEntity;

/// Amber's follow goal: Jenny's ([GirlFollowGoal]: she follows, rides along, goes down instead of dying, picks the
/// same fights), but she is an archer. With a bow and arrows she stands where she is and shoots ([AmberEntity#aimAt]:
/// her full draw, the arrow from her quiver with the bow's enchantments), at any range; only a mob right on her with
/// a weapon in her hand gets the blade. Without a bow or arrows she fights like Jenny.
public class ArcherFollowGoal extends GirlFollowGoal {
   /// Closer than this, and with a weapon in her hand, she uses it instead of the bow.
   static final double MELEE_RANGE = 2.5;
   final AmberEntity amber;

   public ArcherFollowGoal(AmberEntity amber) {
      super(amber);
      this.amber = amber;
   }

   @Override
   protected void setState(GirlFollowAiBase.GirlFollowAiBaseState state) {
      if (state == GirlFollowAiBase.GirlFollowAiBaseState.ATTACK && this.target != null && this.hasRanged() && this.hasArrows()
         && this.girl.getSensing().hasLineOfSight(this.target)
         && (this.companion.inventory().getStackInSlot(0).isEmpty() || this.girl.distanceTo(this.target) > MELEE_RANGE)) {
         this.navigator.stop();
         this.dataManager.set(BaseGirlEntity.ATTACK_MODE, 2);
         this.lastDistance = this.girl.distanceTo(this.master);
         this.masterPos = this.master.position();
         this.amber.aimAt(this.target, this::shootArrow);
         return;
      }

      this.amber.stopAiming();
      super.setState(state);
   }

   /// An archer picks her mobs from further off than Jenny's sword reach (only with a bow and arrows).
   @Override
   protected double scanRange() {
      return this.hasRanged() && this.hasArrows() ? 14.0 : super.scanRange();
   }

   @Override
   public void stop() {
      super.stop();
      this.amber.stopAiming();
   }
}
