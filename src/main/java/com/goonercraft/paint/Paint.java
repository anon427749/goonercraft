package com.goonercraft.paint;

import java.util.ArrayList;
import java.util.List;

/// What is drawn on a girl with the marker ([com.goonercraft.item.MarkerItem]): free lines, erased lines and stamps,
/// in her rest pose (blocks, the space her cum lies in: [com.goonercraft.client.fluid.Wetness#restOf]), so they follow
/// her whatever she does and look the same on every client. Drawn by [com.goonercraft.client.paint.PaintMap].
///
/// Stored and synced as one int array ([BaseGirlEntity#PAINT]): `[VERSION, op count, ops...]`, each op
///
/// - LINE / ERASE: `type, argb, radius (1/10000 block), point count, then per point x y z (1/4096 block) and its
///   surface normal packed ([#packNormal])`;
/// - STAMP: `type, argb, stamp index ([#STAMPS]), x y z, normal, up (packed), width (1/10000 block)`.
public final class Paint {
   public static final int VERSION = 1;
   public static final int LINE = 1, ERASE = 2, STAMP = 3;
   /// Fixed point scales.
   public static final float POS = 4096.0F, SIZE = 10000.0F;
   /// The most ints a girl's paint may take (a little over 100 KB): about 2000 line points or a few hundred stamps.
   public static final int MAX_INTS = 26000;
   /// The stamps, in the order of their index (`textures/paint/<id>.png`, white on clear, tinted with the colour).
   public static final String[] STAMPS = {"heart", "cum_slut", "insert_here", "ruler", "slut", "tally", "arrow", "star", "kiss", "good_girl", "free", "open_24_7", "use_me", "curved_arrow", "swoop_arrow"};
   /// Width over height of each stamp's picture.
   public static final float[] STAMP_ASPECT = {1.0F, 3.2F, 2.0F, 0.32F, 2.4F, 1.6F, 0.55F, 1.0F, 1.4F, 2.6F, 2.6F, 3.0F, 2.4F, 1.0F, 1.6F};

   /// One op as the client keeps it while drawing.
   public static final class Op {
      public int type;
      public int argb;
      public float radius;
      /// LINE / ERASE: x y z nx ny nz per point; STAMP: x y z nx ny nz ux uy uz.
      public float[] data = new float[0];
      public int stamp;
      public float width;

      public int points() {
         return this.data.length / 6;
      }
   }

   private Paint() {
   }

   public static int packNormal(float x, float y, float z) {
      int ix = Math.round((Math.max(-1.0F, Math.min(1.0F, x)) * 0.5F + 0.5F) * 1023.0F);
      int iy = Math.round((Math.max(-1.0F, Math.min(1.0F, y)) * 0.5F + 0.5F) * 1023.0F);
      int iz = Math.round((Math.max(-1.0F, Math.min(1.0F, z)) * 0.5F + 0.5F) * 1023.0F);
      return ix | iy << 10 | iz << 20;
   }

   public static float[] unpackNormal(int packed) {
      float x = ((packed & 1023) / 1023.0F - 0.5F) * 2.0F;
      float y = ((packed >> 10 & 1023) / 1023.0F - 0.5F) * 2.0F;
      float z = ((packed >> 20 & 1023) / 1023.0F - 0.5F) * 2.0F;
      float l = (float)Math.sqrt(x * x + y * y + z * z);
      return l < 1.0E-5F ? new float[]{0.0F, 0.0F, 1.0F} : new float[]{x / l, y / l, z / l};
   }

   public static int[] encode(List<Op> ops) {
      List<Integer> out = new ArrayList<>();
      out.add(VERSION);
      out.add(ops.size());
      for (Op op : ops) {
         out.add(op.type);
         out.add(op.argb);
         if (op.type == STAMP) {
            out.add(op.stamp);
            for (int i = 0; i < 3; i++) {
               out.add(Math.round(op.data[i] * POS));
            }

            out.add(packNormal(op.data[3], op.data[4], op.data[5]));
            out.add(packNormal(op.data[6], op.data[7], op.data[8]));
            out.add(Math.round(op.width * SIZE));
         } else {
            out.add(Math.round(op.radius * SIZE));
            int n = op.points();
            out.add(n);
            for (int p = 0; p < n; p++) {
               for (int i = 0; i < 3; i++) {
                  out.add(Math.round(op.data[p * 6 + i] * POS));
               }

               out.add(packNormal(op.data[p * 6 + 3], op.data[p * 6 + 4], op.data[p * 6 + 5]));
            }
         }
      }

      int[] array = new int[out.size()];
      for (int i = 0; i < array.length; i++) {
         array[i] = out.get(i);
      }

      return array;
   }

   /// The ops in `data`; an empty list for nothing, a newer version or broken data (never throws).
   public static List<Op> decode(int[] data) {
      List<Op> ops = new ArrayList<>();
      try {
         if (data == null || data.length < 2 || data[0] != VERSION) {
            return ops;
         }

         int count = data[1];
         int i = 2;
         for (int o = 0; o < count; o++) {
            Op op = new Op();
            op.type = data[i++];
            op.argb = data[i++];
            if (op.type == STAMP) {
               op.stamp = Math.floorMod(data[i++], STAMPS.length);
               float[] n = new float[9];
               for (int k = 0; k < 3; k++) {
                  n[k] = data[i++] / POS;
               }

               float[] nn = unpackNormal(data[i++]);
               float[] up = unpackNormal(data[i++]);
               System.arraycopy(nn, 0, n, 3, 3);
               System.arraycopy(up, 0, n, 6, 3);
               op.data = n;
               op.width = data[i++] / SIZE;
            } else if (op.type == LINE || op.type == ERASE) {
               op.radius = data[i++] / SIZE;
               int points = data[i++];
               if (points < 0 || points > MAX_INTS) {
                  return new ArrayList<>();
               }

               op.data = new float[points * 6];
               for (int p = 0; p < points; p++) {
                  for (int k = 0; k < 3; k++) {
                     op.data[p * 6 + k] = data[i++] / POS;
                  }

                  float[] nn = unpackNormal(data[i++]);
                  System.arraycopy(nn, 0, op.data, p * 6 + 3, 3);
               }
            } else {
               return new ArrayList<>();
            }

            ops.add(op);
         }
      } catch (RuntimeException e) {
         return new ArrayList<>();
      }

      return ops;
   }

   /// Whether `data` is paint a client may send: decodes, fits, sane sizes (SERVER check).
   public static boolean valid(int[] data) {
      if (data == null || data.length > MAX_INTS) {
         return false;
      }

      if (data.length == 0) {
         return true;
      }

      List<Op> ops = decode(data);
      if (ops.isEmpty() && data.length > 2) {
         return false;
      }

      for (Op op : ops) {
         if (op.type == STAMP ? !(op.width > 0.0F && op.width < 2.0F) : !(op.radius > 0.0F && op.radius < 0.5F)) {
            return false;
         }

         for (float v : op.data) {
            if (!Float.isFinite(v) || Math.abs(v) > 4.0F) {
               return false;
            }
         }
      }

      return true;
   }
}
