package com.goonercraft.boss;

import io.netty.buffer.ByteBuf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// One boss attack as a shape in the world: drawn on every nearby client from the moment it is made (the warning), and
/// the very same shape decides who is hit at impact (server). What the player sees is what hits him, by construction.
///
/// Shapes (all but BEAM lie on the ground at `a.y` and reach `height` up from it, so a low shockwave can be jumped):
/// - CIRCLE: centre `a`, radius `r1`;
/// - RING: centre `a`, between `r1` and `r2` (a shockwave);
/// - LINE: a lane from `a` to `b`, `r1` wide on each side;
/// - CONE: a wedge from `a` towards `b`, as long as `a`..`b`, `r1` degrees to each side;
/// - BEAM: a tube from `a` to `b` in the air, radius `r1`.
/// Timing is in server game ticks: drawn from `start`, it hits at `start + warn`, keeps hitting every `interval` ticks
/// while `active` lasts (a breath), then fades over `FADE` ticks.
public final class Telegraph {
   public static final int CIRCLE = 0, RING = 1, LINE = 2, CONE = 3, BEAM = 4;
   public static final int FADE = 8;

   public final int id;
   public final int shape;
   public final Vec3 a;
   public final Vec3 b;
   public final float r1;
   public final float r2;
   public final float height;
   public final int colour;
   public final long start;
   public final int warn;
   public final int active;
   public final int interval;

   public Telegraph(int id, int shape, Vec3 a, Vec3 b, float r1, float r2, float height, int colour, long start, int warn, int active, int interval) {
      this.id = id;
      this.shape = shape;
      this.a = a;
      this.b = b;
      this.r1 = r1;
      this.r2 = r2;
      this.height = height;
      this.colour = colour;
      this.start = start;
      this.warn = warn;
      this.active = active;
      this.interval = Math.max(1, interval);
   }

   public long impact() {
      return this.start + this.warn;
   }

   public long end() {
      return this.impact() + Math.max(1, this.active);
   }

   /// Whether a body with this bounding box is inside the shape.
   public boolean contains(AABB box) {
      Vec3 feet = new Vec3((box.minX + box.maxX) / 2.0, box.minY, (box.minZ + box.maxZ) / 2.0);
      double half = (box.maxX - box.minX) / 2.0;          // his own width counts: touching the edge is a hit
      if (this.shape == BEAM) {
         return box.inflate(this.r1).clip(this.a, this.b).isPresent() || box.inflate(this.r1).contains(this.a);
      }

      if (box.maxY < this.a.y - 0.5 || feet.y > this.a.y + this.height) {
         return false;
      }

      double dx = feet.x - this.a.x;
      double dz = feet.z - this.a.z;
      double flat = Math.sqrt(dx * dx + dz * dz);
      switch (this.shape) {
         case CIRCLE:
            return flat <= this.r1 + half;
         case RING:
            return flat + half >= this.r1 && flat - half <= this.r2;
         case LINE: {
            double lx = this.b.x - this.a.x, lz = this.b.z - this.a.z;
            double length2 = lx * lx + lz * lz;
            double t = length2 < 1.0E-6 ? 0.0 : Math.max(0.0, Math.min(1.0, (dx * lx + dz * lz) / length2));
            double px = this.a.x + lx * t - feet.x, pz = this.a.z + lz * t - feet.z;
            return Math.sqrt(px * px + pz * pz) <= this.r1 + half;
         }
         case CONE: {
            double lx = this.b.x - this.a.x, lz = this.b.z - this.a.z;
            double length = Math.sqrt(lx * lx + lz * lz);
            if (flat > length + half) {
               return false;
            }
            if (flat < half + 0.5) {
               return true;
            }
            double cos = (dx * lx + dz * lz) / (flat * length);
            double angle = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
            double slack = Math.toDegrees(Math.atan2(half, flat));
            return angle <= this.r1 + slack;
         }
         default:
            return false;
      }
   }

   /// Where line of sight is checked from: an attack never hits through blocks it was not drawn through.
   public Vec3 source() {
      return this.shape == CIRCLE || this.shape == RING ? this.a.add(0.0, 0.6, 0.0) : this.a.add(0.0, this.shape == BEAM ? 0.0 : 0.6, 0.0);
   }

   public void write(ByteBuf buf) {
      buf.writeInt(this.id);
      buf.writeByte(this.shape);
      for (Vec3 v : new Vec3[]{this.a, this.b}) {
         buf.writeDouble(v.x);
         buf.writeDouble(v.y);
         buf.writeDouble(v.z);
      }
      buf.writeFloat(this.r1);
      buf.writeFloat(this.r2);
      buf.writeFloat(this.height);
      buf.writeInt(this.colour);
      buf.writeLong(this.start);
      buf.writeShort(this.warn);
      buf.writeShort(this.active);
      buf.writeShort(this.interval);
   }

   public static Telegraph read(ByteBuf buf) {
      int id = buf.readInt();
      int shape = buf.readByte();
      Vec3 a = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      Vec3 b = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      return new Telegraph(id, shape, a, b, buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readInt(), buf.readLong(), buf.readShort(),
         buf.readShort(), buf.readShort());
   }
}
