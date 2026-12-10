package com.goonercraft.entity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;

/// Spiral searches around a girl for blocks (her bed, structure blocks), optionally only in some biomes.
public final class GirlBlockSearch {
   private GirlBlockSearch() {
   }

   /// 1.12 had a single bed block; any bed now matches a bed target.
   private static boolean portBlockMatches(Block block, Block targetBlock) {
      return block == targetBlock || targetBlock instanceof BedBlock && block instanceof BedBlock;
   }

   private static boolean portBiomeAllowed(BaseGirlEntity girl, @Nullable HashSet<Biome> biomes, BlockPos pos) {
      return biomes == null || biomes.contains(girl.level().getBiome(pos).value());
   }

   public static BlockPos findNearestStructureBlock(BaseGirlEntity girl, BlockPos origin, int requiredCount, Block targetBlock, int maxRadius, int heightRange, @Nullable HashSet<Biome> allowedBiomes) {
      int step = 1;
      byte dir = -1;
      BlockPos pos = origin;
      int found = 0;

      while (step < maxRadius) {
         for (int i = 0; i < 2; i++) {
            dir *= -1;

            for (int j = 0; j < step; j++) {
               pos = pos.offset(0, 0, dir);

               for (int h = -heightRange; h < heightRange + 1; h++) {
                  if (portBlockMatches(girl.level().getBlockState(pos.offset(0, h, dir)).getBlock(), targetBlock)) {
                     found++;
                     if (found >= requiredCount && portBiomeAllowed(girl, allowedBiomes, pos.offset(dir, h, 0))) {
                        return pos.offset(0, h, dir);
                     }
                  }
               }
            }

            for (int k = 0; k < step; k++) {
               pos = pos.offset(dir, 0, 0);

               for (int h2 = -heightRange; h2 < heightRange + 1; h2++) {
                  if (portBlockMatches(girl.level().getBlockState(pos.offset(dir, h2, 0)).getBlock(), targetBlock)) {
                     found++;
                     if (found >= requiredCount && portBiomeAllowed(girl, allowedBiomes, pos.offset(dir, h2, 0))) {
                        return pos.offset(dir, h2, 0);
                     }
                  }
               }
            }

            step++;
         }
      }

      return null;
   }

   public static List<BlockPos> findBlocksInRadius(BaseGirlEntity girl, BlockPos center, Class blockClass, int maxRadius, int height, @Nullable HashSet<Biome> biomes) {
      int radius = 1;
      byte step = -1;
      BlockPos base = center;
      ArrayList<BlockPos> found = new ArrayList<>();

      while (radius < maxRadius) {
         for (int pass = 0; pass < 2; pass++) {
            step *= -1;

            for (int i = 0; i < radius; i++) {
               base = base.offset(0, 0, step);

               for (int yOffset = -height; yOffset < height + 1; yOffset++) {
                  if (blockClass.isInstance(girl.level().getBlockState(base.offset(0, yOffset, step)).getBlock())
                     && portBiomeAllowed(girl, biomes, base.offset(step, yOffset, 0))) {
                     found.add(base.offset(0, yOffset, step));
                  }
               }
            }

            for (int j = 0; j < radius; j++) {
               base = base.offset(step, 0, 0);

               for (int zOffset = -height; zOffset < height + 1; zOffset++) {
                  if (blockClass.isInstance(girl.level().getBlockState(base.offset(step, zOffset, 0)).getBlock())
                     && portBiomeAllowed(girl, biomes, base.offset(step, zOffset, 0))) {
                     found.add(base.offset(step, zOffset, 0));
                  }
               }
            }

            radius++;
         }
      }

      return found;
   }
}
