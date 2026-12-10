package com.goonercraft;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;

/**
 * Static predicate helpers used by the mod's mob AI (e.g. targeting and
 * daylight checks for entities like the slime/goblin NPCs). Pure functions —
 * no state, no side effects; safe to call from any thread.
 */
public class MobPredicates {
   /**
    * Whether {@code target} is an acceptable combat target. Creepers, zombie
    * pigmen, guardians and endermen are excluded (explosive/reflection hazards).
    *
    * @return {@code false} for the excluded vanilla mobs, {@code true} otherwise
    */
   public static boolean isValidTarget(Entity target) {
      if (target instanceof Creeper) {
         return false;
      } else if (target instanceof ZombifiedPiglin) {
         return false;
      } else {
         return target instanceof Guardian ? false : !(target instanceof Enderman);
      }
   }

   /**
    * Checks whether the line of sight from {@code from} to the entity's eye
    * position is unobstructed (no block hit), i.e. the entity is "in daylight".
    *
    * @return {@code true} if no block occludes the ray, {@code false} otherwise
    */
   public static boolean isDaylight(Level world, Vec3 from, Entity entity) {
      // 1.12 rayTraceBlocks(from, to, stopOnLiquid = true, ignoreBlockWithoutBoundingBox = true, false)
      BlockHitResult result = world.clip(
         new ClipContext(from, entity.position().add(0.0, entity.getEyeHeight(), 0.0), ClipContext.Block.COLLIDER, ClipContext.Fluid.SOURCE_ONLY, entity)
      );
      return result == null ? true : result.getType() != Type.BLOCK;
   }

}
