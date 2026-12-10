package com.goonercraft.client.fluid;

import net.minecraft.world.phys.Vec3;

/// CLIENT: a sticky string of fluid hanging from a point (her hole while it leaks): a short Verlet chain pinned at the
/// top, a heavy drop at the bottom. It stretches under the drop's weight and keeps its volume, so it thins as it gets
/// longer, thinnest in the middle; past a few times its rest length it snaps in the middle: the lower half falls as a
/// drop ([#snapped]), the upper half springs back up as a stub and the next string grows from it. Simulated per client
/// tick, drawn with the previous tick's nodes interpolated ([#render]).
public final class Strand {
   static final int NODES = 8;
   /// Gravity per tick² (blocks): slow, honey like.
   static final double GRAVITY = 0.006;
   static final double DAMPING = 0.86;
   /// Constraint passes per tick.
   static final int ITERATIONS = 4;

   final double[] pos = new double[NODES * 3];
   final double[] prev = new double[NODES * 3];
   final double[] last = new double[NODES * 3];
   /// Rest length of the whole string (blocks): grows while it is fed.
   double rest = 0.02;
   /// Fluid in it (blocks³): its thickness.
   double volume;
   /// Length at which it snaps (a little different every time).
   double snapAt;
   /// A drop that just broke off (position, velocity), null when none; taken by the caller.
   public double[] snapped;
   private final java.util.Random random = new java.util.Random();
   private boolean started;

   public Strand(double volume) {
      this.volume = volume;
      this.snapAt = 0.18 + this.random.nextDouble() * 0.2;
   }

   /// One client tick with the top at `top` (world); `feed` = fluid running into it this tick.
   public void tick(Vec3 top, double feed) {
      if (top == null || !Double.isFinite(top.x + top.y + top.z)) {
         return;
      }

      if (this.started && Math.abs(this.pos[1] - top.y) + Math.abs(this.pos[0] - top.x) + Math.abs(this.pos[2] - top.z) > 1.0) {
         this.started = false;   // she moved away at once (teleport, a new scene pose): start again where she is
         this.rest = 0.02;
      }

      if (!this.started) {
         for (int i = 0; i < NODES; i++) {
            set(this.pos, i, top.x, top.y - this.rest * i / (NODES - 1), top.z);
            set(this.prev, i, top.x, top.y - this.rest * i / (NODES - 1), top.z);
         }

         this.started = true;
      }

      System.arraycopy(this.pos, 0, this.last, 0, this.pos.length);
      this.volume += feed;
      this.rest = Math.min(this.rest + 0.004 + feed * 400.0, 2.0);
      for (int i = 1; i < NODES; i++) {
         for (int k = 0; k < 3; k++) {
            int o = i * 3 + k;
            double v = (this.pos[o] - this.prev[o]) * DAMPING;
            this.prev[o] = this.pos[o];
            // the bottom node carries the drop: more weight
            this.pos[o] += v + (k == 1 ? -GRAVITY * (i == NODES - 1 ? 3.0 : 1.0) : 0.0);
         }
      }

      double segment = this.rest / (NODES - 1);
      for (int pass = 0; pass < ITERATIONS; pass++) {
         set(this.pos, 0, top.x, top.y, top.z);
         for (int i = 0; i + 1 < NODES; i++) {
            int a = i * 3;
            int b = a + 3;
            double dx = this.pos[b] - this.pos[a];
            double dy = this.pos[b + 1] - this.pos[a + 1];
            double dz = this.pos[b + 2] - this.pos[a + 2];
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < 1.0E-9 || d <= segment) {
               continue;   // a string only pulls, it doesn't push
            }

            double diff = (d - segment) / d;
            double wa = i == 0 ? 0.0 : 0.5;
            double wb = 1.0 - wa;
            this.pos[a] += dx * diff * wa;
            this.pos[a + 1] += dy * diff * wa;
            this.pos[a + 2] += dz * diff * wa;
            this.pos[b] -= dx * diff * wb;
            this.pos[b + 1] -= dy * diff * wb;
            this.pos[b + 2] -= dz * diff * wb;
         }
      }

      // snap: the stretch is counted apart from the solver (it keeps the segments near their rest length)
      if (this.length() > this.snapAt) {
         int bottom = (NODES - 1) * 3;
         this.snapped = new double[]{this.pos[bottom], this.pos[bottom + 1], this.pos[bottom + 2],
            this.pos[bottom] - this.prev[bottom], this.pos[bottom + 1] - this.prev[bottom + 1], this.pos[bottom + 2] - this.prev[bottom + 2],
            this.volume * 0.6};
         // the upper half springs back as a stub
         double stub = this.rest * 0.15;
         for (int i = 0; i < NODES; i++) {
            double t = (double)i / (NODES - 1);
            int o = i * 3;
            double x = top.x + (this.pos[o] - top.x) * 0.15;
            double y = top.y - stub * t;
            double z = top.z + (this.pos[o + 2] - top.z) * 0.15;
            set(this.pos, i, x, y, z);
            set(this.prev, i, x, y + 0.002, z);
         }

         this.rest = stub;
         this.volume *= 0.4;
         this.snapAt = 0.18 + this.random.nextDouble() * 0.2;
      }
   }

   double length() {
      double length = 0.0;
      for (int i = 0; i + 1 < NODES; i++) {
         int a = i * 3;
         double dx = this.pos[a + 3] - this.pos[a];
         double dy = this.pos[a + 4] - this.pos[a + 1];
         double dz = this.pos[a + 5] - this.pos[a + 2];
         length += Math.sqrt(dx * dx + dy * dy + dz * dz);
      }

      return length;
   }

   /// The string as a tube (relative to `camera`): radius from its volume over its length, thinnest in the middle,
   /// a pear shaped drop at the bottom.
   public void render(com.mojang.blaze3d.vertex.PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer buffer, Vec3 camera,
      float partialTicks, int light) {
      if (!this.started) {
         return;
      }

      float[] points = new float[NODES * 3];
      float[] radius = new float[NODES];
      float[] alpha = new float[NODES];
      double length = Math.max(0.01, this.length());
      double base = Math.sqrt(this.volume / (Math.PI * length));
      for (int i = 0; i < NODES; i++) {
         for (int k = 0; k < 3; k++) {
            int o = i * 3 + k;
            double at = this.last[o] + (this.pos[o] - this.last[o]) * partialTicks;
            points[o] = (float)(at - (k == 0 ? camera.x : k == 1 ? camera.y : camera.z));
         }

         double t = (double)i / (NODES - 1);
         double neck = 1.0 - 0.6 * Math.sin(Math.PI * t);   // thinner in the middle, thicker where it hangs and at the drop
         radius[i] = (float)Math.max(0.0016, Math.min(0.024, base * neck * 1.8));
         alpha[i] = (float)Math.min(0.97, 0.78 + radius[i] * 20.0);
      }

      FluidMesh.tube(pose, buffer, points, radius, alpha, NODES, light);
      // the drop gathering at its end, and a little bead where it hangs from her
      int b = (NODES - 1) * 3;
      float drop = (float)Math.max(0.006, Math.min(0.03, Math.cbrt(this.volume * 0.75 / Math.PI) * 1.1));
      FluidMesh.drop(pose, buffer, new org.joml.Vector3f(points[b], points[b + 1] - drop * 0.4F, points[b + 2]), new org.joml.Vector3f(0.0F, -1.0F, 0.0F),
         drop * 1.25F, drop, 0.9F, light);
      FluidMesh.drop(pose, buffer, new org.joml.Vector3f(points[0], points[1], points[2]), new org.joml.Vector3f(0.0F, -1.0F, 0.0F),
         radius[0] * 1.6F, radius[0] * 1.4F, 0.9F, light);
   }

   private static void set(double[] array, int node, double x, double y, double z) {
      array[node * 3] = x;
      array[node * 3 + 1] = y;
      array[node * 3 + 2] = z;
   }
}
