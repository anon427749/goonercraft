package com.goonercraft.client.fluid;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/// CLIENT: a girl's body as a field around her rest pose ([WetLayout#rest]), on the cells of her cum grid ([WetMap]):
/// for every cell the signed distance to her skin (outside +) and her two nearest parts with a blend weight. Her model
/// is many flat cubes (a round butt is a dozen small ones at angles): her goo ([Goo]) lies on this one smooth surface
/// instead, slides along it (its gradient is the way out of her skin) and is drawn through her two nearest parts there,
/// so it rides on her and doesn't tear where parts meet. Built once per model, off the render thread.
final class BodyField {
   /// How far from her skin her body field is known (blocks): further out it reads this.
   static final float BAND = WetMap.CELL * 3.5F;

   private BodyField() {
   }

   /// For every grid cell: signed distance to her body, the two nearest parts and the first one's weight.
   static final class Field {
      final float[] dist = new float[WetMap.GX * WetMap.GY * WetMap.GZ];
      final short[] partA = new short[dist.length];
      final short[] partB = new short[dist.length];
      final byte[] weightA = new byte[dist.length];
      GeoCube[] parts;
      Matrix4f[] restInverse;
   }

   private static final Map<WetLayout, CompletableFuture<Field>> FIELDS = new WeakHashMap<>();

   /// Her body field, null while it is being made (a moment after cum first lands on a model).
   static Field fieldOf(WetLayout layout) {
      CompletableFuture<Field> future = FIELDS.computeIfAbsent(layout, l -> CompletableFuture.supplyAsync(() -> build(l)));
      return future.isDone() && !future.isCompletedExceptionally() ? future.join() : null;
   }

   private static Field build(WetLayout layout) {
      Field f = new Field();
      java.util.Arrays.fill(f.dist, BAND);
      java.util.Arrays.fill(f.partA, (short)-1);
      java.util.Arrays.fill(f.partB, (short)-1);
      float[] distB = new float[f.dist.length];
      java.util.Arrays.fill(distB, Float.MAX_VALUE);
      float[] absA = new float[f.dist.length];
      java.util.Arrays.fill(absA, Float.MAX_VALUE);
      int count = layout.rest.size();
      f.parts = new GeoCube[count];
      f.restInverse = new Matrix4f[count];
      int index = 0;
      Vector3f p0 = new Vector3f(), p1 = new Vector3f(), p3 = new Vector3f(), n = new Vector3f();
      for (Map.Entry<GeoCube, Matrix4f> entry : layout.rest.entrySet()) {
         short part = (short)index;
         f.parts[index] = entry.getKey();
         f.restInverse[index] = new Matrix4f(entry.getValue()).invert();
         index++;
         Matrix4f rest = entry.getValue();
         for (GeoQuad quad : entry.getKey().quads()) {
            if (quad == null || quad.vertices().length != 4) {
               continue;
            }

            GeoVertex[] v = quad.vertices();
            rest.transformPosition(v[0].posX(), v[0].posY(), v[0].posZ(), p0);
            rest.transformPosition(v[1].posX(), v[1].posY(), v[1].posZ(), p1);
            rest.transformPosition(v[3].posX(), v[3].posY(), v[3].posZ(), p3);
            float e1x = p1.x - p0.x, e1y = p1.y - p0.y, e1z = p1.z - p0.z;
            float e3x = p3.x - p0.x, e3y = p3.y - p0.y, e3z = p3.z - p0.z;
            float l1 = e1x * e1x + e1y * e1y + e1z * e1z, l3 = e3x * e3x + e3y * e3y + e3z * e3z;
            if (l1 < 1.0E-10F || l3 < 1.0E-10F) {
               continue;
            }

            n.set(e1y * e3z - e1z * e3y, e1z * e3x - e1x * e3z, e1x * e3y - e1y * e3x).normalize();
            Vector3f expected = rest.transformDirection(new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ()));
            if (n.dot(expected) < 0.0F) {
               n.negate();
            }

            float minX = Math.min(p0.x, Math.min(p1.x, Math.min(p3.x, p1.x + e3x))) - BAND;
            float maxX = Math.max(p0.x, Math.max(p1.x, Math.max(p3.x, p1.x + e3x))) + BAND;
            float minY = Math.min(p0.y, Math.min(p1.y, Math.min(p3.y, p1.y + e3y))) - BAND;
            float maxY = Math.max(p0.y, Math.max(p1.y, Math.max(p3.y, p1.y + e3y))) + BAND;
            float minZ = Math.min(p0.z, Math.min(p1.z, Math.min(p3.z, p1.z + e3z))) - BAND;
            float maxZ = Math.max(p0.z, Math.max(p1.z, Math.max(p3.z, p1.z + e3z))) + BAND;
            int x0 = cellIndex(minX, WetMap.MIN_X, WetMap.GX), x1 = cellIndex(maxX, WetMap.MIN_X, WetMap.GX);
            int y0 = cellIndex(minY, WetMap.MIN_Y, WetMap.GY), y1 = cellIndex(maxY, WetMap.MIN_Y, WetMap.GY);
            int z0 = cellIndex(minZ, WetMap.MIN_Z, WetMap.GZ), z1 = cellIndex(maxZ, WetMap.MIN_Z, WetMap.GZ);
            for (int gz = z0; gz <= z1; gz++) {
               float cz = center(gz, WetMap.MIN_Z);
               for (int gy = y0; gy <= y1; gy++) {
                  float cy = center(gy, WetMap.MIN_Y);
                  for (int gx = x0; gx <= x1; gx++) {
                     float cx = center(gx, WetMap.MIN_X);
                     float dx = cx - p0.x, dy = cy - p0.y, dz = cz - p0.z;
                     float s = Math.max(0.0F, Math.min(1.0F, (dx * e1x + dy * e1y + dz * e1z) / l1));
                     float t = Math.max(0.0F, Math.min(1.0F, (dx * e3x + dy * e3y + dz * e3z) / l3));
                     float qx = cx - (p0.x + e1x * s + e3x * t), qy = cy - (p0.y + e1y * s + e3y * t), qz = cz - (p0.z + e1z * s + e3z * t);
                     float d = (float)Math.sqrt(qx * qx + qy * qy + qz * qz);
                     if (d > BAND) {
                        continue;
                     }

                     int i = WetMap.cell(gx, gy, gz);
                     float signed = qx * n.x + qy * n.y + qz * n.z >= 0.0F ? d : -d;
                     if (d < absA[i]) {
                        if (f.partA[i] != part) {   // the old nearest part becomes the second
                           f.partB[i] = f.partA[i];
                           distB[i] = absA[i];
                        }

                        absA[i] = d;
                        f.dist[i] = signed;
                        f.partA[i] = part;
                     } else if (part != f.partA[i] && d < distB[i]) {
                        distB[i] = d;
                        f.partB[i] = part;
                     }
                  }
               }
            }
         }
      }

      // blend weights: the nearer part most; the second one in as they get about as near (a joint, a seam)
      for (int i = 0; i < f.dist.length; i++) {
         if (f.partA[i] < 0) {
            continue;
         }

         if (f.partB[i] < 0 || distB[i] > absA[i] + WetMap.CELL * 2.0F) {
            f.weightA[i] = (byte)255;
            f.partB[i] = -1;
            continue;
         }

         float wa = 1.0F / (absA[i] + 0.005F), wb = 1.0F / (distB[i] + 0.005F);
         f.weightA[i] = (byte)Math.round(255.0F * wa / (wa + wb));
      }

      return f;
   }

   static int cellIndex(float v, float min, int size) {
      return Math.max(0, Math.min(size - 1, (int)Math.floor((v - min) / WetMap.CELL)));
   }

   static float center(int g, float min) {
      return min + (g + 0.5F) * WetMap.CELL;
   }

   /// Her body field's distance at a rest point, read smoothly between cell centres.
   static float distanceAt(Field f, float x, float y, float z) {
      float gx = (x - WetMap.MIN_X) / WetMap.CELL - 0.5F, gy = (y - WetMap.MIN_Y) / WetMap.CELL - 0.5F, gz = (z - WetMap.MIN_Z) / WetMap.CELL - 0.5F;
      int x0 = Math.max(0, Math.min(WetMap.GX - 2, (int)Math.floor(gx)));
      int y0 = Math.max(0, Math.min(WetMap.GY - 2, (int)Math.floor(gy)));
      int z0 = Math.max(0, Math.min(WetMap.GZ - 2, (int)Math.floor(gz)));
      float ax = Math.max(0.0F, Math.min(1.0F, gx - x0)), ay = Math.max(0.0F, Math.min(1.0F, gy - y0)), az = Math.max(0.0F, Math.min(1.0F, gz - z0));
      float d = 0.0F;
      for (int k = 0; k < 8; k++) {
         float w = ((k & 1) == 0 ? 1.0F - ax : ax) * ((k >> 1 & 1) == 0 ? 1.0F - ay : ay) * ((k >> 2) == 0 ? 1.0F - az : az);
         d += w * f.dist[WetMap.cell(x0 + (k & 1), y0 + (k >> 1 & 1), z0 + (k >> 2))];
      }

      return d;
   }

   /// Each part's matrix from her rest pose to where it is drawn in `frame` (null: not drawn).
   static Matrix4f[] partMatrices(Field f, BodyFluid.Frame frame) {
      Matrix4f[] now = new Matrix4f[f.parts.length];
      for (int k = 0; k < f.parts.length; k++) {
         Integer rec = frame.index.get(f.parts[k]);
         if (rec != null) {
            now[k] = frame.model(rec).mul(f.restInverse[k]);
         }
      }

      return now;
   }
}
