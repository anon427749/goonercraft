package com.goonercraft.entity.ai;

import java.util.EnumSet;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;

/**
 * <b>Role.</b> Leftover vanilla villager-breeding AI (an unused side effect of
 * the deobf that is still registered nowhere for girls). Makes a villager
 * mate with a nearby villager, then breeds a child through the
 * {@link BabyEntitySpawnEvent}.
 * <p>
 * <b>Pitfalls.</b> Nothing in the mod attaches this goal — it is dead code
 * kept jar-faithful. Do not wire it to any girl.
 */
/// 1.12 villager mating goal. 26.3 villagers have no "mating"/"willing to mate" flags (their breeding is brain
/// driven), so only the timing, looking, walking and child spawning are kept.
public class GirlAiBase extends Goal {
   private final Villager targetVillager;
   private Villager homeVillager;
   private final Level world;
   private int tickInterval;

   public GirlAiBase(Villager villager) {
      this.targetVillager = villager;
      this.world = villager.level();
      this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
   }

   @Override
   public boolean canUse() {
      if (this.tickInterval != 0) {
         return false;
      }

      List<Villager> candidates = this.world
         .getEntitiesOfClass(Villager.class, this.targetVillager.getBoundingBox().inflate(8.0, 3.0, 8.0), other -> other != this.targetVillager);
      Villager nearest = null;
      double best = Double.MAX_VALUE;

      for (Villager candidate : candidates) {
         double dist = this.targetVillager.distanceToSqr(candidate);
         if (dist < best) {
            best = dist;
            nearest = candidate;
         }
      }

      if (nearest == null) {
         return false;
      }

      this.homeVillager = nearest;
      return true;
   }

   @Override
   public void start() {
      this.tickInterval = 300;
   }

   @Override
   public void stop() {
   }

   @Override
   public boolean canContinueToUse() {
      return true;
   }

   @Override
   public boolean requiresUpdateEveryTick() {
      return true;
   }

   @Override
   public void tick() {
      this.tickInterval--;
      this.targetVillager.getLookControl().setLookAt(this.homeVillager, 10.0F, 30.0F);
      if (this.targetVillager.distanceToSqr(this.homeVillager) > 2.25) {
         this.targetVillager.getNavigation().moveTo(this.homeVillager, 0.25);
      }

      if (this.tickInterval <= 0) {
         this.breedVillagers();
         this.targetVillager.goalSelector.removeGoal(this);
      }

      if (this.targetVillager.getRandom().nextInt(35) == 0) {
         this.world.broadcastEntityEvent(this.targetVillager, (byte)12);
      }
   }

   private void breedVillagers() {
      if (!(this.world instanceof ServerLevel level)) {
         return;
      }

      AgeableMob child = this.targetVillager.getBreedOffspring(level, this.homeVillager);
      this.homeVillager.setAge(6000);
      this.targetVillager.setAge(6000);
      BabyEntitySpawnEvent spawnEvent = new BabyEntitySpawnEvent(this.targetVillager, this.homeVillager, child);
      if (!NeoForge.EVENT_BUS.post(spawnEvent).isCanceled() && spawnEvent.getChild() != null) {
         AgeableMob spawnedChild = spawnEvent.getChild();
         spawnedChild.setAge(-24000);
         spawnedChild.snapTo(this.targetVillager.getX(), this.targetVillager.getY(), this.targetVillager.getZ(), 0.0F, 0.0F);
         this.world.addFreshEntity(spawnedChild);
         this.world.broadcastEntityEvent(spawnedChild, (byte)12);
      }
   }

}
