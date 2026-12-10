package com.goonercraft.entity.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;

/**
 * <b>Role.</b> Door interaction for girl NPCs: scans for a wooden door within
 * 3 blocks ahead on the current path, opens it when close enough, walks
 * through and closes it behind. Requires a {@link PathNavigateGround}
 * navigator (doors are ground-only).
 * <p>
 * <b>Pitfalls.</b> The constructor throws for non-ground navigators — only
 * add this goal to ground-walking girls. The close happens when the entity
 * passes the door plane ({@code approachX * dx + approachZ * dz < 0}).
 */
public class DoorInteractAiGoal extends Goal {
   protected Mob entity;
   protected BlockPos doorPosition = BlockPos.ZERO;
   protected DoorBlock doorBlock;
   boolean hasOpenedDoor;
   float approachX;
   float approachZ;
   int ticksRemaining = 10;

   public DoorInteractAiGoal(Mob entity) {
      this.entity = entity;
      if (!(entity.getNavigation() instanceof GroundPathNavigation)) {
         throw new IllegalArgumentException("Unsupported mob type for DoorInteractGoal");
      }
   }

   @Override
   public boolean canUse() {
      boolean found = true;

      for (int x = -3; x < 5; x++) {
         for (int z = -3; z < 5; z++) {
            BlockState state = this.entity.level().getBlockState(this.entity.blockPosition().offset(x, 0, z));
            if (state.getBlock() instanceof DoorBlock && DoorBlock.isWoodenDoor(state)) {
               found = false;
               break;
            }
         }

         if (!found) {
            break;
         }
      }

      if (found) {
         return false;
      }

      GroundPathNavigation navigator = (GroundPathNavigation)this.entity.getNavigation();
      Path path = navigator.getPath();
      if (path != null && !path.isDone() && navigator.getNodeEvaluator().canPassDoors()) {
         for (int i = 0; i < Math.min(path.getNextNodeIndex() + 2, path.getNodeCount()); i++) {
            Node point = path.getNode(i);
            this.doorPosition = new BlockPos(point.x, point.y + 1, point.z);
            if (this.entity.distanceToSqr(this.doorPosition.getX(), this.entity.getY(), this.doorPosition.getZ()) <= 2.25) {
               this.doorBlock = this.findDoorBlock(this.doorPosition);
               if (this.doorBlock != null) {
                  return true;
               }
            }
         }

         this.doorPosition = this.entity.blockPosition().above();
         this.doorBlock = this.findDoorBlock(this.doorPosition);
         return this.doorBlock != null;
      } else {
         return false;
      }
   }

   @Override
   public boolean canContinueToUse() {
      return this.ticksRemaining >= 0;
   }

   @Override
   public void start() {
      this.hasOpenedDoor = false;
      this.approachX = (float)(this.doorPosition.getX() + 0.5F - this.entity.getX());
      this.approachZ = (float)(this.doorPosition.getZ() + 0.5F - this.entity.getZ());
      this.portToggle(true);
   }

   @Override
   public boolean requiresUpdateEveryTick() {
      return true;
   }

   @Override
   public void tick() {
      float dx = (float)(this.doorPosition.getX() + 0.5F - this.entity.getX());
      float dz = (float)(this.doorPosition.getZ() + 0.5F - this.entity.getZ());
      float dot = this.approachX * dx + this.approachZ * dz;
      if (dot < 0.0F && --this.ticksRemaining <= 0) {
         this.portToggle(false);
         this.hasOpenedDoor = true;
      }
   }

   @Override
   public void stop() {
      this.ticksRemaining = 10;
   }

   /// Old `BlockDoor.toggleDoor(world, pos, open)`.
   private void portToggle(boolean open) {
      BlockState state = this.entity.level().getBlockState(this.doorPosition);
      if (state.getBlock() instanceof DoorBlock door) {
         door.setOpen(this.entity, this.entity.level(), state, this.doorPosition, open);
      }
   }

   private DoorBlock findDoorBlock(BlockPos pos) {
      BlockState state = this.entity.level().getBlockState(pos);
      Block block = state.getBlock();
      return block instanceof DoorBlock && DoorBlock.isWoodenDoor(state) ? (DoorBlock)block : null;
   }

}
