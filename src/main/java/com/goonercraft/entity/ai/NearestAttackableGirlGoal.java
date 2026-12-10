package com.goonercraft.entity.ai;

import com.goonercraft.entity.KoboldEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;

/**
 * <b>Role.</b> Nearest-target goal that only attacks tamed kobolds
 * ({@code hasMaster()}), with optional darkness requirement and a
 * radius-chance gate. Used for hostile mobs that hunt kobold tribe members.
 */
public class NearestAttackableGirlGoal extends NearestAttackableTargetGoal<KoboldEntity> {
   private final int targetRadius;
   private final boolean isValid;

   public NearestAttackableGirlGoal(PathfinderMob creature, boolean mustSeeMod, boolean nearbyOnly) {
      this(creature, mustSeeMod, false, nearbyOnly);
   }

   public NearestAttackableGirlGoal(PathfinderMob creature, boolean mustSeeMod, boolean nearbyOnly, boolean onlyNearby) {
      this(creature, 10, mustSeeMod, nearbyOnly, null, onlyNearby);
   }

   public NearestAttackableGirlGoal(PathfinderMob creature, int targetChance, boolean checkSight, boolean onlyNearby, @Nullable TargetingConditions.Selector targetSelector, boolean isValid) {
      super(creature, KoboldEntity.class, targetChance, checkSight, onlyNearby, targetSelector);
      this.targetRadius = targetChance;
      this.isValid = isValid;
   }

   /**
    * Filters candidates: skips daylight when {@code isValid} is set, applies
    * the 1/radius random gate, then picks the nearest kobold with a master.
    */
   @Override
   public boolean canUse() {
      if (this.isValid) {
         float brightness = this.mob.getLightLevelDependentMagicValue();
         if (brightness >= 0.5F) {
            return false;
         }
      }

      if (this.targetRadius > 0 && this.mob.getRandom().nextInt(this.targetRadius) != 0) {
         return false;
      }

      if (!(this.mob.level() instanceof ServerLevel level)) {
         return false;
      }

      TargetingConditions conditions = this.targetConditions.range(this.getFollowDistance());
      List<KoboldEntity> candidates = level.getEntitiesOfClass(this.targetType, this.getTargetSearchArea(this.getFollowDistance()), candidate -> conditions.test(level, this.mob, candidate));
      if (candidates.isEmpty()) {
         return false;
      }

      ArrayList<KoboldEntity> masters = new ArrayList<>();

      for (KoboldEntity kobold : candidates) {
         if (kobold.hasMaster()) {
            masters.add(kobold);
         }
      }

      if (masters.isEmpty()) {
         return false;
      }

      masters.sort(Comparator.comparingDouble(this.mob::distanceToSqr));
      this.target = masters.get(0);
      return true;
   }

}
