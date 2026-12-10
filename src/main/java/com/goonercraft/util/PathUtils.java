package com.goonercraft.util;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;

/**
 * Pathfinding helpers for girl movement goals.
 */
public class PathUtils {
   public static BlockPos getPathEnd(Path path) {
      if (path == null) {
         return BlockPos.ZERO;
      }

      Node endPoint = path.getEndNode();
      return endPoint == null ? BlockPos.ZERO : new BlockPos(endPoint.x, endPoint.y, endPoint.z);
   }

   public static BlockPos getNavigatorTarget(Mob entity) {
      PathNavigation navigator = entity.getNavigation();
      Path path = navigator.getPath();
      return getPathEnd(path);
   }

   public static boolean isPathValid(Path path, BlockPos[] targets) {
      int length = path.getNodeCount();
      ArrayList points = new ArrayList();

      for (int i = 0; i < length; i++) {
         points.add(path.getNode(i));
      }

      for (Node point : (java.util.Collection<Node>) (points) ) {
         for (BlockPos target : targets) {
            if (point.x == target.getX() && point.y == target.getY() && point.z == target.getZ()) {
               return true;
            }
         }
      }

      return false;
   }

}
