package com.goonercraft.entity.ai;

import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.ManglelieEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> The Manglelie player-avoidance goal — flees from nearby
 * players, but only while no Galath "mommy" with a master is within
 * {@code distance} blocks (a mommied Mang never runs away).
 * <p>
 * <b>Pitfalls.</b> Also sets the data-manager "scared" flag
 * ({@link ManglelieEntity#SCARED}, key 115) while executing so the movement
 * animation switches to the scared run.
 */
public class AvoidPlayerGoal extends AvoidEntityGoal<Player> {
   final ManglelieEntity manglelieEntity;
   final float distance;

   public AvoidPlayerGoal(ManglelieEntity manglelie, float dist, double farSpeed, double nearSpeed) {
      super(manglelie, Player.class, dist, farSpeed, nearSpeed);
      this.manglelieEntity = manglelie;
      this.distance = dist;
   }

   /**
    * True while the Mang is bound to a corrupting Galath (never flees then)
    * or no unbound master-Galath is near enough to protect her.
    */
   boolean shouldAvoid() {
      if (this.manglelieEntity.getCorruptPlayerUUID() != null) {
         return true;
      }

      BlockPos pos = this.manglelieEntity.blockPosition();
      BlockPos offset = BlockPos.containing(this.distance, this.distance, this.distance);

      for (GalathEntity galath : this.manglelieEntity.level().getEntitiesOfClass(GalathEntity.class, new AABB(Vec3.atLowerCornerOf(pos.offset(offset)), Vec3.atLowerCornerOf(pos.subtract(offset))))) {
         if (!galath.level().isClientSide() && !galath.isRemoved() && galath.hasMaster()) {
            return true;
         }
      }

      return false;
   }

   @Override
   public boolean canUse() {
      return this.shouldAvoid() ? false : super.canUse();
   }

   @Override
   public boolean canContinueToUse() {
      return this.shouldAvoid() ? false : super.canContinueToUse();
   }

   @Override
   public void start() {
      this.manglelieEntity.getDataManager().set(ManglelieEntity.SCARED, true);
      super.start();
   }

   @Override
   public void stop() {
      this.manglelieEntity.getDataManager().set(ManglelieEntity.SCARED, false);
      super.stop();
   }

}
