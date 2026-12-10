package com.goonercraft.util;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;

/**
 * <b>Role.</b> One particle segment of a {@link DynamicTrailRenderer} trail:
 * integrates velocity/position with gravity + air resistance
 * ({@link #onUpdate}) and resolves block collisions by sliding along the
 * blocking axis (Bresenham line check), then parks the segment until reset.
 * <p>
 * <b>Pitfalls.</b> {@link #onUpdate} does NOTHING while {@code position} is
 * zero (parked state) — that is the collision stop, not a bug. The 0.95 decay /
 * 0.4905 gravity constants are tuned together; changing one without the other
 * alters trail length and bounce behavior. {@link #bresenhamLine} must include
 * both endpoints for the collision slide to be exact.
 */
public class TrailSegment {
   public static final float GRAVITY = 9.81F;
   public static final float TIME_DELTA = 0.05F;
   public static final float AIR_RESISTANCE = 0.05F;
   public static final float COLLISION_OFFSET = 0.03F;
   Level world;
   public Vec3 offset;
   public Vec3 velocity;
   Vec3 position;

   public TrailSegment(Level world, Vec3 velocity, Vec3 position) {
      this.world = world;
      this.velocity = velocity;
      this.offset = velocity;
      this.position = position;
   }

   /// Whether it hit a block and stopped (parked; `velocity` is where it rests).
   public boolean landed() {
      return Vec3.ZERO.equals(this.position);
   }

   public void onUpdate() {
      if (Vec3.ZERO.equals(this.position)) {
         this.offset = this.velocity;
      } else {
         this.position = new Vec3(this.position.x * 0.95F, (this.position.y - 0.49050003F) * 0.95F, this.position.z * 0.95F);
         this.offset = this.velocity;
         this.velocity = new Vec3(
            this.velocity.x + this.position.x * 0.05F,
            this.velocity.y + this.position.y * 0.05F,
            this.velocity.z + this.position.z * 0.05F
         );
         BlockPos hitPos = BlockPos.containing(this.offset);
         BlockPos lastHitPos = null;

         for (BlockPos blockPos : bresenhamLine(BlockPos.containing(this.offset), BlockPos.containing(this.velocity))) {
            if (!this.world.getBlockState(blockPos).is(Blocks.AIR)) {
               lastHitPos = blockPos;
               break;
            }

            hitPos = blockPos;
         }

         if (lastHitPos != null) {
            int hitX = lastHitPos.getX();
            int lastX = hitPos.getX();
            if (hitX - lastX != 0) {
               double maxX = Math.max(hitX, lastX);
               double slopeXY = (this.offset.y - this.velocity.y) / (this.offset.x - this.velocity.x);
               double interceptY = this.velocity.y - slopeXY * this.velocity.x;
               double y = slopeXY * maxX + interceptY;
               double slopeZY = (this.offset.z - this.velocity.z) / (this.offset.x - this.velocity.x);
               double interceptZ = this.velocity.z - slopeZY * this.velocity.x;
               double z = slopeZY * maxX + interceptZ;
               this.velocity = new Vec3(maxX + 0.03F * (hitX > lastX ? -1 : 1), y, z);
               this.position = new Vec3(0.0, 0.0, 0.0);
            } else {
               int hitY = lastHitPos.getY();
               int lastY = hitPos.getY();
               if (hitY - lastY != 0) {
                  double maxY = Math.max(hitY, lastY);
                  double slopeXY2 = (this.offset.x - this.velocity.x) / (this.offset.y - this.velocity.y);
                  double x = this.velocity.x - slopeXY2 * this.velocity.y;
                  double x2 = slopeXY2 * maxY + x;
                  double slopeZY2 = (this.offset.z - this.velocity.z) / (this.offset.y - this.velocity.y);
                  double z2 = this.velocity.z - slopeZY2 * this.velocity.y;
                  double z3 = slopeZY2 * maxY + z2;
                  this.velocity = new Vec3(x2, maxY + 0.03F * (hitY > lastY ? -1 : 1), z3);
                  this.position = new Vec3(0.0, 0.0, 0.0);
               } else {
                  int hitZ = lastHitPos.getZ();
                  int lastZ = hitPos.getZ();
                  if (hitZ - lastZ != 0) {
                     double maxZ = Math.max(hitZ, lastZ);
                     double slopeYZ = (this.offset.y - this.velocity.y) / (this.offset.z - this.velocity.z);
                     double y2 = this.velocity.y - slopeYZ * this.velocity.z;
                     double y3 = slopeYZ * maxZ + y2;
                     double slopeXZ = (this.offset.x - this.velocity.x) / (this.offset.z - this.velocity.z);
                     double x3 = this.velocity.x - slopeXZ * this.velocity.z;
                     double x4 = slopeXZ * maxZ + x3;
                     this.velocity = new Vec3(x4, y3, maxZ + 0.03F * (hitZ > lastZ ? -1 : 1));
                     this.position = new Vec3(0.0, 0.0, 0.0);
                  }
               }
            }
         }
      }
   }

   static List<BlockPos> bresenhamLine(BlockPos start, BlockPos end) {
      ArrayList points = new ArrayList();
      points.add(start);
      int x0 = start.getX();
      int y0 = start.getY();
      int z0 = start.getZ();
      int x1 = end.getX();
      int y1 = end.getY();
      int z1 = end.getZ();
      int dx = Math.abs(x1 - x0);
      int dy = Math.abs(y1 - y0);
      int dz = Math.abs(z1 - z0);
      int sx = x0 < x1 ? 1 : -1;
      int sy = y0 < y1 ? 1 : -1;
      int sz = z0 < z1 ? 1 : -1;
      int maxStep = Math.max(dx, Math.max(dy, dz));
      int x = x0;
      int y = y0;
      int z = z0;
      int errX = maxStep / 2;
      int errY = maxStep / 2;
      int errZ = maxStep / 2;

      for (int i = 0; i < maxStep; i++) {
         points.add(new BlockPos(x, y, z));
         errX -= dx;
         errY -= dy;
         errZ -= dz;
         if (errX < 0) {
            x += sx;
            errX += maxStep;
         } else if (errY < 0) {
            y += sy;
            errY += maxStep;
         } else if (errZ < 0) {
            z += sz;
            errZ += maxStep;
         }
      }

      points.add(end);
      return points;
   }

}
