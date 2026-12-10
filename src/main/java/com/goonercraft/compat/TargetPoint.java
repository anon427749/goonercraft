package com.goonercraft.compat;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/// Replacement for Forge 1.12's `NetworkRegistry.TargetPoint`. The old int dimension ids (0 overworld, -1 nether,
/// 1 end) are still accepted; prefer the [Level] / [ResourceKey] constructors in new code.
public final class TargetPoint {
   public final ResourceKey<Level> dimension;
   public final double x;
   public final double y;
   public final double z;
   public final double range;

   public TargetPoint(ResourceKey<Level> dimension, double x, double y, double z, double range) {
      this.dimension = dimension;
      this.x = x;
      this.y = y;
      this.z = z;
      this.range = range;
   }

   public TargetPoint(Level level, double x, double y, double z, double range) {
      this(level.dimension(), x, y, z, range);
   }

   public TargetPoint(int dimension, double x, double y, double z, double range) {
      this(PortSide.dimensionKey(dimension), x, y, z, range);
   }
}
