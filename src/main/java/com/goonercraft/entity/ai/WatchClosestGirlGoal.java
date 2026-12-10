package com.goonercraft.entity.ai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.InteractGoal;

/**
 * <b>Role.</b> Vanilla "watch closest player" goal with a software kill
 * switch: {@link #isWatching} is set false by the follow goals while the girl
 * is actively following/attacking, so she stops staring at the player.
 */
/// 1.12 `EntityAIWatchClosest2` → 26.3 `InteractGoal` (look + move flags).
public class WatchClosestGirlGoal extends InteractGoal {
   public boolean isWatching = true;

   public WatchClosestGirlGoal(Mob entity, Class<? extends LivingEntity> watchedClass, float radius, float maxDist) {
      super(entity, watchedClass, radius, maxDist);
   }

   @Override
   public void tick() {
      if (this.isWatching) {
         super.tick();
      }
   }

}
