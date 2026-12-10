package com.goonercraft.util;

import com.google.common.collect.Sets;
import com.goonercraft.compat.PortSide;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Nameable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> World helpers for girl AI, bed placement and tribe logic:
 * angle normalization, light-based look-vector estimation, surface height,
 * structure/bed placement checks, ring particles, double-block (bed/chest)
 * resolution and entity tracking queries.
 * <p>
 * <b>Pitfalls.</b> {@link #getEntityLookVector} deliberately returns straight-up
 * inside {@link SexWorldClient} (the preload world has no light data) — keep
 * that branch. {@link #getStatePos} returns {@code null} for malformed beds and
 * the callers (tribe bed tracking, {@link SendBlocksPacket}) must handle it.
 */
public class WorldUtils {
   public static float normalizeAngleDiff(float angle1, float angle2) {
      angle1 = TrigMath.NormalizeAngle(angle1);
      angle2 = TrigMath.NormalizeAngle(angle2);
      float diff = Math.abs(angle1 - angle2);
      float opposite = 360.0F - diff;
      float minDiff = Math.min(diff, opposite);
      return angle1 > angle2 ? -minDiff : minDiff;
   }

   public static Vec3 getEntityLookVector(LivingEntity entity, float partialTicks) {
      Level world = entity.level();
      BlockPos pos = BlockPos.containing(Math.floor(entity.getX()), Math.floor(entity.getY()), Math.floor(entity.getZ()));
      HashMap lightMap = new HashMap();
      int maxLight = 0;

      for (int dx = -1; dx < 2; dx++) {
         for (int dy = -1; dy < 2; dy++) {
            for (int dz = -1; dz < 2; dz++) {
               // 1.12 world.getLight(pos, false): max(sky light minus darkening, block light)
               int light = world.getMaxLocalRawBrightness(pos.offset(dx, dy, dz));
               lightMap.put(new Vec3(dx, dy, dz), light);
               if (light > maxLight) {
                  maxLight = light;
               }
            }
         }
      }

      Vec3 bestOffset = null;

      for (Entry entry : (java.util.Set<Entry>) lightMap.entrySet()) {
         if ((Integer)entry.getValue() == maxLight) {
            if (bestOffset != null) {
               bestOffset = null;
               break;
            }

            bestOffset = (Vec3)entry.getKey();
         }
      }

      if (bestOffset == null) {
         bestOffset = new Vec3(0.2, 0.8, 0.0);
      } else {
         bestOffset = new Vec3(bestOffset.x, bestOffset.y, -bestOffset.z);
         float yaw = -RotationHelper.lerp(entity.yBodyRotO, entity.yBodyRot, partialTicks);
         bestOffset = VectorMath.rotateByYaw(bestOffset, yaw);
      }

      return bestOffset.normalize();
   }

   /// Scans from the top of the world down (1.12: from y 255) for the first of the listed blocks.
   public static int getHeightAt(LevelReader world, int x, int z) {
      HashSet transparentBlocks = Sets.newHashSet(
         new Block[]{Blocks.GRASS_BLOCK, Blocks.SAND, Blocks.RED_SANDSTONE, Blocks.WATER, Blocks.STONE, Blocks.COBBLESTONE}
      );
      int y = world.getMaxY() + 1;
      int minY = world.getMinY();
      boolean isTransparent = false;

      while (!isTransparent && y-- >= minY) {
         Block block = world.getBlockState(new BlockPos(x, y, z)).getBlock();
         isTransparent = transparentBlocks.contains(block);
      }

      return y;
   }

   public static BlockPos getSurfaceBlockPos(LevelReader world, BlockPos pos) {
      return new BlockPos(pos.getX(), getHeightAt(world, pos.getX(), pos.getZ()), pos.getZ());
   }

   public static boolean canPlaceStructure(Level world, BlockPos pos) {
      return canPlaceBlock(world, pos, null, null, null);
   }

   public static boolean canPlaceBlock(Level world, BlockPos pos, Vec3 hitVec, Direction face, Player player) {
      BlockState state = world.getBlockState(pos);
      Block block = state.getBlock();
      if (block instanceof AbstractBedBlock) {
         return true;
      }

      BlockEntity tileEntity = world.getBlockEntity(pos);
      if (tileEntity instanceof Nameable nameable) {
         Component displayName = nameable.getDisplayName();
         if (displayName != null && (displayName.toString().contains(" bed") || displayName.toString().contains("bed "))) {
            return true;
         }
      }

      if (face != null && hitVec != null) {
         String blockName = state.getCloneItemStack(pos, world, false, player).getHoverName().getString().toLowerCase();
         return blockName.contains(" bed") || blockName.contains("bed ");
      } else {
         return false;
      }
   }

   public static void spawnParticles(Level world, ParticleOptions particleType, Vec3 center, int count, double radius, double speed) {
      for (int i = 0; i < count; i++) {
         float progress = (float)i / count;
         double angle = (Math.PI * 2) * progress;
         double sin = Math.sin(angle);
         double cos = Math.cos(angle);
         sin *= radius;
         cos *= radius;
         world.addParticle(
            particleType, center.x + sin, center.y, center.z + cos, 0.0, Reference.RANDOM.nextFloat() * speed, 0.0
         );
      }
   }

   public static BlockPos getStatePos(BlockPos pos, BlockState state) {
      Direction facing = null;
      BedPart partType = null;

      // 1.12 iterated the properties: the PropertyDirection is the facing, the (other) PropertyEnum the bed part
      for (Object value : state.getValues().map(entry -> (Object)entry.value()).toList()) {
         if (value instanceof Direction direction) {
            facing = direction;
         } else if (value instanceof BedPart part) {
            partType = part;
         }
      }

      if (facing == null) {
         System.out.println("bed is fucked up - it has no facing value");
         return null;
      }

      if (partType == null) {
         System.out.println("bed is fucked up - it has no partType value");
         return null;
      }

      BlockPos pairedPos = null;
      if (partType == BedPart.FOOT) {
         if (facing == Direction.NORTH) {
            pairedPos = pos.north();
         }

         if (facing == Direction.EAST) {
            pairedPos = pos.east();
         }

         if (facing == Direction.SOUTH) {
            pairedPos = pos.south();
         }

         if (facing == Direction.WEST) {
            pairedPos = pos.west();
         }
      } else {
         if (facing == Direction.NORTH) {
            pairedPos = pos.south();
         }

         if (facing == Direction.EAST) {
            pairedPos = pos.west();
         }

         if (facing == Direction.SOUTH) {
            pairedPos = pos.north();
         }

         if (facing == Direction.WEST) {
            pairedPos = pos.east();
         }
      }

      if (pairedPos == null) {
         System.out.println("bed is fucked up - it appears to be positioned vertically (wtf?)");
         return null;
      } else {
         return pairedPos;
      }
   }

   public static Set<? extends Player> getNearbyPlayers(Entity entity) {
      ServerLevel serverLevel = entity == null || PortSide.server() == null ? null : PortSide.server().getLevel(entity.level().dimension());
      return serverLevel == null
         ? Collections.emptySet()
         : new HashSet<>(serverLevel.getChunkSource().chunkMap.getPlayersWatching(entity));
   }

}
