package com.goonercraft.client.fluid;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/// CLIENT: smooth meshes for the fluids, written into a quads buffer of [com.goonercraft.client.renderer.PortRenderTypes#fluid]
/// (positions relative to the camera): round drops stretched along their fall, tubes for strands, and height field
/// surfaces for puddles. Smooth normals everywhere, the shader does the gloss.
public final class FluidMesh {
   /// Rings and segments of a drop: 10 x 6 quads, round enough at drop size.
   static final int DROP_LON = 10;
   static final int DROP_LAT = 6;
   /// Sides of a strand tube.
   static final int TUBE_SIDES = 8;

   private FluidMesh() {
   }

   /// An ellipsoid drop around `c`: `along` its half length on `axis` (unit), `across` its half width.
   public static void drop(PoseStack.Pose pose, VertexConsumer buffer, Vector3f c, Vector3f axis, float along, float across, float alpha, int light) {
      drop(pose, buffer, c, axis, along, across, alpha, light, false);
   }

   /// [#drop], `coarse`: fewer quads (far away).
   public static void drop(PoseStack.Pose pose, VertexConsumer buffer, Vector3f c, Vector3f axis, float along, float across, float alpha, int light, boolean coarse) {
      if (!axis.isFinite() || axis.lengthSquared() < 1.0E-8F) {
         return;
      }

      Vector3f a = new Vector3f(axis).normalize();
      Vector3f u = perpendicular(a);
      Vector3f w = new Vector3f(a).cross(u).normalize();
      ellipsoid(pose, buffer, c, a, along, u, across, w, across, alpha, light, coarse ? 6 : DROP_LON, coarse ? 4 : DROP_LAT);
   }

   /// A bead lying on a surface: flattened along `normal` (its height `height`), `along` long on `axis` (in the surface),
   /// `width` wide across it.
   public static void bead(PoseStack.Pose pose, VertexConsumer buffer, Vector3f c, Vector3f normal, Vector3f axis, float along, float width, float height,
      float alpha, int light, boolean coarse) {
      if (!normal.isFinite() || !axis.isFinite() || normal.lengthSquared() < 1.0E-8F) {
         return;
      }

      Vector3f n = new Vector3f(normal).normalize();
      Vector3f a = new Vector3f(axis).sub(new Vector3f(n).mul(axis.dot(n)));
      if (a.lengthSquared() < 1.0E-8F) {
         a = perpendicular(n);
      }

      a.normalize();
      Vector3f b = new Vector3f(n).cross(a).normalize();
      ellipsoid(pose, buffer, c, a, along, b, width, n, height, alpha, light, coarse ? 6 : DROP_LON, coarse ? 4 : DROP_LAT);
   }

   /// An ellipsoid with three orthonormal axes and their half sizes; the poles lie on `ax`.
   static void ellipsoid(PoseStack.Pose pose, VertexConsumer buffer, Vector3f c, Vector3f ax, float rx, Vector3f ay, float ry, Vector3f az, float rz,
      float alpha, int light, int lon, int lat) {
      if (!c.isFinite() || !(rx > 0.0F && rx < 1.0F) || !(ry > 0.0F && ry < 1.0F) || !(rz > 0.0F && rz < 1.0F) || !Float.isFinite(alpha)
         || Math.abs(c.x) > 96.0F || Math.abs(c.y) > 96.0F || Math.abs(c.z) > 96.0F) {
         return;   // never send NaN / huge geometry to the GPU
      }

      float[][] ring = new float[(lat + 1) * (lon + 1)][6];
      for (int i = 0; i <= lat; i++) {
         double theta = Math.PI * i / lat;   // 0 at the top (along +ax)
         float ct = (float)Math.cos(theta);
         float st = (float)Math.sin(theta);
         for (int j = 0; j <= lon; j++) {
            double phi = 2.0 * Math.PI * j / lon;
            float cp = (float)Math.cos(phi);
            float sp = (float)Math.sin(phi);
            float[] v = ring[i * (lon + 1) + j];
            float a = ct * rx;
            float b = st * cp * ry;
            float d = st * sp * rz;
            v[0] = c.x + ax.x * a + ay.x * b + az.x * d;
            v[1] = c.y + ax.y * a + ay.y * b + az.y * d;
            v[2] = c.z + ax.z * a + ay.z * b + az.z * d;
            // normal = gradient of the ellipsoid
            float na = ct / rx;
            float nb = st * cp / ry;
            float nd = st * sp / rz;
            float nx = ax.x * na + ay.x * nb + az.x * nd;
            float ny = ax.y * na + ay.y * nb + az.y * nd;
            float nz = ax.z * na + ay.z * nb + az.z * nd;
            float len = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1.0E-6F) {
               nx /= len;
               ny /= len;
               nz /= len;
            }

            v[3] = nx;
            v[4] = ny;
            v[5] = nz;
         }
      }

      for (int i = 0; i < lat; i++) {
         for (int j = 0; j < lon; j++) {
            vertex(pose, buffer, ring[i * (lon + 1) + j], alpha, light);
            vertex(pose, buffer, ring[(i + 1) * (lon + 1) + j], alpha, light);
            vertex(pose, buffer, ring[(i + 1) * (lon + 1) + j + 1], alpha, light);
            vertex(pose, buffer, ring[i * (lon + 1) + j + 1], alpha, light);
         }
      }
   }

   /// A tube through `points` (x y z per point) with a radius and an alpha per point; round ends are left to the
   /// caller (a drop at each end).
   public static void tube(PoseStack.Pose pose, VertexConsumer buffer, float[] points, float[] radius, float[] alpha, int count, int light) {
      if (count < 2 || count * 3 > points.length) {
         return;
      }

      for (int i = 0; i < count; i++) {
         if (!Float.isFinite(points[i * 3]) || !Float.isFinite(points[i * 3 + 1]) || !Float.isFinite(points[i * 3 + 2])
            || !(radius[i] >= 0.0F && radius[i] < 0.5F) || !Float.isFinite(alpha[i]) || Math.abs(points[i * 3]) > 96.0F
            || Math.abs(points[i * 3 + 1]) > 96.0F || Math.abs(points[i * 3 + 2]) > 96.0F) {
            return;   // NaN, or far from the camera: not drawn
         }
      }

      float[][][] rings = new float[count][TUBE_SIDES + 1][6];
      Vector3f previousU = null;
      for (int i = 0; i < count; i++) {
         int a = Math.max(0, i - 1);
         int b = Math.min(count - 1, i + 1);
         Vector3f dir = new Vector3f(points[b * 3] - points[a * 3], points[b * 3 + 1] - points[a * 3 + 1], points[b * 3 + 2] - points[a * 3 + 2]);
         if (dir.lengthSquared() < 1.0E-12F) {
            dir.set(0.0F, -1.0F, 0.0F);
         }

         dir.normalize();
         // a frame carried along the tube (no twisting)
         Vector3f u = previousU == null ? perpendicular(dir) : new Vector3f(previousU).sub(new Vector3f(dir).mul(previousU.dot(dir)));
         if (u.lengthSquared() < 1.0E-8F) {
            u = perpendicular(dir);
         }

         u.normalize();
         previousU = u;
         Vector3f w = new Vector3f(dir).cross(u).normalize();
         for (int s = 0; s <= TUBE_SIDES; s++) {
            double phi = 2.0 * Math.PI * s / TUBE_SIDES;
            float cp = (float)Math.cos(phi);
            float sp = (float)Math.sin(phi);
            float nx = u.x * cp + w.x * sp;
            float ny = u.y * cp + w.y * sp;
            float nz = u.z * cp + w.z * sp;
            float[] v = rings[i][s];
            v[0] = points[i * 3] + nx * radius[i];
            v[1] = points[i * 3 + 1] + ny * radius[i];
            v[2] = points[i * 3 + 2] + nz * radius[i];
            v[3] = nx;
            v[4] = ny;
            v[5] = nz;
         }
      }

      for (int i = 0; i + 1 < count; i++) {
         for (int s = 0; s < TUBE_SIDES; s++) {
            vertex(pose, buffer, rings[i][s], alpha[i], light);
            vertex(pose, buffer, rings[i + 1][s], alpha[i + 1], light);
            vertex(pose, buffer, rings[i + 1][s + 1], alpha[i + 1], light);
            vertex(pose, buffer, rings[i][s + 1], alpha[i], light);
         }
      }
   }

   /// A puddle surface (see [Puddle]): a grid of `nx` x `nz` vertices, each x y z, normal, alpha (7 floats), relative
   /// to the camera after adding `offset`.
   public static void surface(PoseStack.Pose pose, VertexConsumer buffer, float[] grid, int nx, int nz, float ox, float oy, float oz, int light) {
      surface(pose, buffer, grid, nx, nz, ox, oy, oz, light, 1.0F);
   }

   /// [#surface] with all of it `fade` as see-through (a puddle soaking in).
   public static void surface(PoseStack.Pose pose, VertexConsumer buffer, float[] grid, int nx, int nz, float ox, float oy, float oz, int light, float fade) {
      if (!Float.isFinite(ox + oy + oz) || Math.abs(ox) > 64.0F || Math.abs(oy) > 64.0F || Math.abs(oz) > 64.0F || grid.length < nx * nz * 7) {
         return;
      }
      float[] v = new float[6];
      for (int i = 0; i + 1 < nx; i++) {
         for (int k = 0; k + 1 < nz; k++) {
            int a = i * nz + k;
            int b = (i + 1) * nz + k;
            int c = (i + 1) * nz + k + 1;
            int d = i * nz + k + 1;
            if (grid[a * 7 + 6] + grid[b * 7 + 6] + grid[c * 7 + 6] + grid[d * 7 + 6] <= 0.0F) {
               continue;
            }

            for (int corner : new int[]{a, d, c, b}) {
               int o = corner * 7;
               v[0] = grid[o] + ox;
               v[1] = grid[o + 1] + oy;
               v[2] = grid[o + 2] + oz;
               v[3] = grid[o + 3];
               v[4] = grid[o + 4];
               v[5] = grid[o + 5];
               vertex(pose, buffer, v, grid[o + 6] * fade, light);
            }
         }
      }
   }

   private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, float[] v, float alpha, int light) {
      buffer.addVertex(pose, v[0], v[1], v[2])
         .setColor(1.0F, 1.0F, 1.0F, alpha)
         .setUv(0.5F, 0.5F)
         .setOverlay(OverlayTexture.NO_OVERLAY)
         .setLight(light)
         .setNormal(pose, v[3], v[4], v[5]);
   }

   /// A unit vector at right angles to `axis`.
   static Vector3f perpendicular(Vector3f axis) {
      Vector3f helper = Math.abs(axis.y) < 0.9F ? new Vector3f(0.0F, 1.0F, 0.0F) : new Vector3f(1.0F, 0.0F, 0.0F);
      return new Vector3f(axis).cross(helper).normalize();
   }
}
