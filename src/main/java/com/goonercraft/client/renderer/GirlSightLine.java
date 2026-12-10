package com.goonercraft.client.renderer;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.VectorMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/// CLIENT: whether the player can see a girl in first person (a ray from his eye to a corner of her box that no solid
/// block stops), and the 1.12 block ray trace behind it.
final class GirlSightLine {
   private GirlSightLine() {
   }

   /// 1.12 "translucent or not in the SOLID render layer" test: blocks that don't fully occlude.
   static boolean portIsSolidLayer(BlockState state) {
      return state.canOcclude();
   }

   /**
    * First-person occlusion gate: the girl is only rendered when at least one
    * corner of her bounding box has an unobstructed (or translucent/non-solid)
    * ray from the player's eye. Gender Fluid bodies always render. In third person
    * the camera position is moved behind a solid block when needed.
    *
    * @return {@code true} if the girl may be drawn
    */
   static boolean canRenderPlayer(GirlRenderer<?> renderer, BaseGirlEntity girl, Player player) {
      if (girl.playerOwned()) {   // a player's girl body (Gender Fluid): his view is her eyes
         return true;
      }

      Level world = girl.level();
      Vec3 girlPos = girl.position();
      float halfWidth = girl.width * 1.5F;
      float height = girl.height * 1.5F;
      // from the camera entity's eye (the player's, unless spectating another entity or a cutscene camera)
      net.minecraft.world.entity.Entity viewer = GirlRenderer.mc.getCameraEntity() != null ? GirlRenderer.mc.getCameraEntity() : player;
      Vec3 eyePos = viewer.position().add(0.0, viewer.getEyeHeight(), 0.0);
      if (!GirlRenderer.mc.options.getCameraType().isFirstPerson() || viewer != player) {
         return true;   // the test is for his own eyes: a spectated entity or a cutscene camera sees her as it is
      }

      Vec3[] corners = new Vec3[]{
         girlPos.add(-halfWidth / 2.0F, 0.0, -halfWidth / 2.0F),
         girlPos.add(-halfWidth / 2.0F, 0.0, halfWidth / 2.0F),
         girlPos.add(halfWidth / 2.0F, 0.0, -halfWidth / 2.0F),
         girlPos.add(halfWidth / 2.0F, 0.0, halfWidth / 2.0F),
         girlPos.add(-halfWidth / 2.0F, height, -halfWidth / 2.0F),
         girlPos.add(-halfWidth / 2.0F, height, halfWidth / 2.0F),
         girlPos.add(halfWidth / 2.0F, height, -halfWidth / 2.0F),
         girlPos.add(halfWidth / 2.0F, height, halfWidth / 2.0F)
      };

      for (Vec3 corner : corners) {
         BlockHitResult hit = rayTraceBlocks(renderer, eyePos, corner, world);
         if (hit == null) {
            return true;
         }

         BlockState blockState = world.getBlockState(hit.getBlockPos());
         if (!portIsSolidLayer(blockState)) {
            return true;
         }
      }

      return false;
   }

   static float rayTraceBoneDistance(GirlRenderer<?> renderer, Level world, Vec3 eyePos, float yaw, float pitch) {
      BlockHitResult hit = rayTraceBlocks(renderer, eyePos, eyePos.add(VectorMath.rotateByYawPitch(new Vec3(0.0, 0.0, -4.0), yaw, pitch)), world);
      if (hit == null) {
         return 4.0F;
      }

      Vec3 hitVec = hit.getLocation();
      return hitVec == null ? 4.0F : (float)eyePos.distanceTo(hitVec);
   }

   /**
    * Block ray-trace (voxel DDA, mirrors vanilla semantics) with NaN guards —
    * used for the occlusion check. Returns the first solid block hit or
    * {@code null} (NaN inputs or no hit within 200 steps).
    */
   /// 1.12 `World.rayTraceBlocks` variant used for the visibility checks (only fully solid blocks stop it).
   static BlockHitResult rayTraceBlocks(GirlRenderer<?> renderer, Vec3 start, Vec3 end, Level world) {
      if (Double.isNaN(start.x) || Double.isNaN(start.y) || Double.isNaN(start.z)) {
         return null;
      }

      if (!Double.isNaN(end.x) && !Double.isNaN(end.y) && !Double.isNaN(end.z)) {
         int endX = Mth.floor(end.x);
         int endY = Mth.floor(end.y);
         int endZ = Mth.floor(end.z);
         int currentX = Mth.floor(start.x);
         int currentY = Mth.floor(start.y);
         int currentZ = Mth.floor(start.z);
         BlockPos currentPos = new BlockPos(currentX, currentY, currentZ);
         BlockState blockState = world.getBlockState(currentPos);
         if (!blockState.getCollisionShape(world, currentPos).isEmpty() && portIsSolidLayer(blockState)) {
            return portClip(world, currentPos, blockState, start, end);
         }

         int steps = 200;

         while (steps-- >= 0) {
            if (Double.isNaN(start.x) || Double.isNaN(start.y) || Double.isNaN(start.z)) {
               return null;
            }

            if (currentX == endX && currentY == endY && currentZ == endZ) {
               return null;
            }

            boolean stepX = true;
            boolean stepY = true;
            boolean stepZ = true;
            double nextX = 999.0;
            double nextY = 999.0;
            double nextZ = 999.0;
            if (endX > currentX) {
               nextX = currentX + 1.0;
            } else if (endX < currentX) {
               nextX = currentX + 0.0;
            } else {
               stepX = false;
            }

            if (endY > currentY) {
               nextY = currentY + 1.0;
            } else if (endY < currentY) {
               nextY = currentY + 0.0;
            } else {
               stepY = false;
            }

            if (endZ > currentZ) {
               nextZ = currentZ + 1.0;
            } else if (endZ < currentZ) {
               nextZ = currentZ + 0.0;
            } else {
               stepZ = false;
            }

            double tMaxX = 999.0;
            double tMaxY = 999.0;
            double tMaxZ = 999.0;
            double deltaX = end.x - start.x;
            double deltaY = end.y - start.y;
            double deltaZ = end.z - start.z;
            if (stepX) {
               tMaxX = (nextX - start.x) / deltaX;
            }

            if (stepY) {
               tMaxY = (nextY - start.y) / deltaY;
            }

            if (stepZ) {
               tMaxZ = (nextZ - start.z) / deltaZ;
            }

            if (tMaxX == -0.0) {
               tMaxX = -1.0E-4;
            }

            if (tMaxY == -0.0) {
               tMaxY = -1.0E-4;
            }

            if (tMaxZ == -0.0) {
               tMaxZ = -1.0E-4;
            }

            Direction facing;
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
               facing = endX > currentX ? Direction.WEST : Direction.EAST;
               start = new Vec3(nextX, start.y + deltaY * tMaxX, start.z + deltaZ * tMaxX);
            } else if (tMaxY < tMaxZ) {
               facing = endY > currentY ? Direction.DOWN : Direction.UP;
               start = new Vec3(start.x + deltaX * tMaxY, nextY, start.z + deltaZ * tMaxY);
            } else {
               facing = endZ > currentZ ? Direction.NORTH : Direction.SOUTH;
               start = new Vec3(start.x + deltaX * tMaxZ, start.y + deltaY * tMaxZ, nextZ);
            }

            currentX = Mth.floor(start.x) - (facing == Direction.EAST ? 1 : 0);
            currentY = Mth.floor(start.y) - (facing == Direction.UP ? 1 : 0);
            currentZ = Mth.floor(start.z) - (facing == Direction.SOUTH ? 1 : 0);
            currentPos = new BlockPos(currentX, currentY, currentZ);
            BlockState hitState = world.getBlockState(currentPos);
            boolean portal = hitState.getBlock() instanceof NetherPortalBlock || hitState.getBlock() instanceof EndPortalBlock;
            if ((portal || !hitState.getCollisionShape(world, currentPos).isEmpty()) && portIsSolidLayer(hitState)) {
               return portClip(world, currentPos, hitState, start, end);
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static BlockHitResult portClip(Level world, BlockPos pos, BlockState state, Vec3 start, Vec3 end) {
      VoxelShape shape = state.getCollisionShape(world, pos);
      return shape.isEmpty() ? null : shape.clip(start, end, pos);
   }
}
