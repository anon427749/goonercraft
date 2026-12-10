package com.goonercraft.client.fluid;

import java.util.List;

/// CLIENT: a puddle of landed drops on one floor, as one smooth surface: every drop adds a soft round bump to a field
/// on a fine grid (a 2D metaball sum), the surface is a low dome where the field is high and thins to nothing at its
/// edge (alpha fades out there, so the outline is soft and round, drops close together flow into one puddle). Built
/// again only when a drop lands ([#rebuild]); drawn every frame from the cached grid ([FluidMesh#surface]).
public final class Puddle {
   /// Grid cell (blocks): a quarter model pixel.
   static final float CELL = 1.0F / 64.0F;
   /// How far one drop spreads (blocks).
   static final float SPREAD = 0.065F;
   /// Field level of the puddle's edge, and its height in the middle (blocks).
   static final float EDGE = 0.55F;
   static final float HEIGHT = 0.02F;

   /// Floor height (block top) the puddle lies on.
   public final double floor;
   /// The grid: nx x nz vertices of x y z, normal, alpha (world x z, y above the floor), see [FluidMesh#surface].
   public float[] grid;
   public int nx;
   public int nz;
   public double originX;
   public double originZ;
   public int drops = -1;

   public Puddle(double floor) {
      this.floor = floor;
   }

   /// Recomputes the surface from the drops' world x z (pairs, or x z weight); `volume` scales each drop's bump (a
   /// bigger load).
   public void rebuild(List<double[]> drops, float volume) {
      this.drops = drops.size();
      if (drops.isEmpty()) {
         this.grid = null;
         return;
      }

      double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
      for (double[] d : drops) {
         minX = Math.min(minX, d[0]);
         maxX = Math.max(maxX, d[0]);
         minZ = Math.min(minZ, d[1]);
         maxZ = Math.max(maxZ, d[1]);
      }

      float margin = SPREAD * 2.5F;
      this.originX = Math.floor((minX - margin) / CELL) * CELL;
      this.originZ = Math.floor((minZ - margin) / CELL) * CELL;
      this.nx = Math.min(128, (int)Math.ceil((maxX + margin - this.originX) / CELL) + 1);
      this.nz = Math.min(128, (int)Math.ceil((maxZ + margin - this.originZ) / CELL) + 1);
      float[] field = new float[this.nx * this.nz];
      float inv = 1.0F / (SPREAD * SPREAD);
      for (double[] d : drops) {
         int ci = (int)Math.round((d[0] - this.originX) / CELL);
         int ck = (int)Math.round((d[1] - this.originZ) / CELL);
         int reach = (int)Math.ceil(SPREAD * 2.5F / CELL);
         for (int i = Math.max(0, ci - reach); i < Math.min(this.nx, ci + reach + 1); i++) {
            for (int k = Math.max(0, ck - reach); k < Math.min(this.nz, ck + reach + 1); k++) {
               double dx = this.originX + i * CELL - d[0];
               double dz = this.originZ + k * CELL - d[1];
               field[i * this.nz + k] += volume * (d.length > 2 ? (float)d[2] : 1.0F) * (float)Math.exp(-(dx * dx + dz * dz) * inv);
            }
         }
      }

      float[] height = new float[field.length];
      float[] alpha = new float[field.length];
      for (int i = 0; i < field.length; i++) {
         float f = field[i];
         float t = Math.max(0.0F, Math.min(1.0F, (f - EDGE * 0.7F) / (EDGE * 1.6F)));
         height[i] = HEIGHT * (float)Math.sqrt(t) * Math.min(1.0F, 0.6F + 0.1F * f);
         float edge = Math.max(0.0F, Math.min(1.0F, (f - EDGE * 0.55F) / (EDGE * 0.6F)));
         alpha[i] = edge * edge * (3.0F - 2.0F * edge);
      }

      this.grid = new float[field.length * 7];
      for (int i = 0; i < this.nx; i++) {
         for (int k = 0; k < this.nz; k++) {
            int o = (i * this.nz + k) * 7;
            float h = height[i * this.nz + k];
            float hx = height[Math.min(this.nx - 1, i + 1) * this.nz + k] - height[Math.max(0, i - 1) * this.nz + k];
            float hz = height[i * this.nz + Math.min(this.nz - 1, k + 1)] - height[i * this.nz + Math.max(0, k - 1)];
            float nxv = -hx / (2.0F * CELL);
            float nzv = -hz / (2.0F * CELL);
            float len = (float)Math.sqrt(nxv * nxv + 1.0F + nzv * nzv);
            this.grid[o] = i * CELL;
            this.grid[o + 1] = h + 0.0015F;
            this.grid[o + 2] = k * CELL;
            this.grid[o + 3] = nxv / len;
            this.grid[o + 4] = 1.0F / len;
            this.grid[o + 5] = nzv / len;
            this.grid[o + 6] = alpha[i * this.nz + k];
         }
      }
   }
}
