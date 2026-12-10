package com.goonercraft.entity;

import java.util.Set;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;

/// 1.12 `EntityAITasks` call shapes (`tasks.addTask(p, goal)`, `tasks.removeTask(goal)`) on top of a 26.3
/// [GoalSelector]. [BaseGirlEntity] exposes `tasks` (→ `goalSelector`) and `targetTasks` (→ `targetSelector`).
public final class PortTasks {
   private final GoalSelector selector;

   PortTasks(GoalSelector selector) {
      this.selector = selector;
   }

   public void addTask(int priority, Goal goal) {
      this.selector.addGoal(priority, goal);
   }

   public void removeTask(Goal goal) {
      this.selector.removeGoal(goal);
   }

   /// Old `tasks.taskEntries` (read only view of the registered goals).
   public Set<WrappedGoal> taskEntries() {
      return this.selector.getAvailableGoals();
   }

   public GoalSelector unwrap() {
      return this.selector;
   }
}
