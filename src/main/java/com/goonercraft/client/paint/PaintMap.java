package com.goonercraft.client.paint;

import com.goonercraft.paint.Paint;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/// CLIENT: one girl's marker paint as a texture in her own texture coordinates ([#RES] square, premultiplied colour),
/// drawn over her skin by [com.goonercraft.client.renderer.PortRenderTypes#paint].
///
/// The ops ([Paint]) live in her rest pose, so they are painted by where each texel is on her body at rest, not by
/// where it is in her texture: every face she is drawn with is learned from her renderer ([#learn]: its texture
/// rectangle and its four rest pose corners), and a brush dab colours the texels of all faces within its radius in 3D.
/// A line runs on smoothly over the edge of a cube onto the next face, over the stacked cubes of her breasts and butt,
/// wherever their pieces sit in her texture. A stamp is projected along its normal onto the faces turned towards it.
final class PaintMap {
   /// Texels per side of her atlas (1024 read blurry up close).
   static final int RES = 2048;
   /// The ring the brush's preview draws ([#preview]: never saved).
   static final int RING = 99;
   private static int made;

   /// One face of hers: its rectangle in the atlas (texels, [#PAD] more round it) and its rest pose corners (blocks).
   static final class Face {
      int ax, ay, aw, ah;
      boolean packed;
      float[] r0 = new float[3], e1 = new float[3], e3 = new float[3], n = new float[3];
      float[] min = new float[3], max = new float[3];
      float len1, len3;
      /// Blocks per texel (for the soft edge).
      float texel;
      /// Where paint shows on this face (a dressed face: only her bare skin, [SkinFaces]).
      SkinFaces.Mask mask = SkinFaces.ALL;
   }

   /// Texels round each face in the atlas, painted as if the face went on (linear filtering never reads another face).
   static final int PAD = 3;
   /// Texels per block the atlas is packed at (smaller when her faces don't fit).
   float density;
   private int packedCount;
   private final IdentityHashMap<Object, Face> byQuad;

   final List<Face> faces;
   private final IdentityHashMap<Object, Boolean> known;
   final int[] px = new int[RES * RES];
   /// The coverage being gathered: one for all maps (they are painted one at a time, on the render thread).
   private static float[] cov;
   /// The map whose faces this one paints on (a preview layer: [#preview]), or null.
   private final PaintMap of;
   /// The texels the last preview wrote (cleared for the next one).
   private int[] previewed = new int[0];
   private int previewedCount;
   /// The changed rectangle since the last upload (texels, inclusive; empty: x0 > x1).
   private int dx0 = Integer.MAX_VALUE, dy0 = Integer.MAX_VALUE, dx1 = -1, dy1 = -1;

   PaintMap() {
      this(null);
   }

   /// A map on its own, or a layer on `of`'s faces and atlas (her preview).
   PaintMap(PaintMap of) {
      this.of = of;
      this.faces = of == null ? new ArrayList<>() : of.faces;
      this.byQuad = of == null ? new IdentityHashMap<>() : of.byQuad;
      this.known = of == null ? new IdentityHashMap<>() : of.known;
      if (cov == null) {
         cov = new float[RES * RES];
      }
   }

   private void mark(int index) {
      int x = index % RES;
      int y = index / RES;
      this.dx0 = Math.min(this.dx0, x);
      this.dx1 = Math.max(this.dx1, x);
      this.dy0 = Math.min(this.dy0, y);
      this.dy1 = Math.max(this.dy1, y);
   }

   private void markAll() {
      this.dx0 = 0;
      this.dy0 = 0;
      this.dx1 = RES - 1;
      this.dy1 = RES - 1;
   }

   /// The preview layer: `op` (a stamp, or a [#RING] for the brush) drawn alone, the last one wiped first.
   void preview(Paint.Op op) {
      for (int i = 0; i < this.previewedCount; i++) {
         this.px[this.previewed[i]] = 0;
         this.mark(this.previewed[i]);
      }

      this.previewedCount = 0;
      this.recording = true;
      if (op != null) {
         this.apply(op);
      }

      this.recording = false;
      this.any = true;
      this.dirty = true;
   }

   private boolean recording;
   private int[] touched = new int[4096];
   private int touchedCount;
   List<Paint.Op> ops = new ArrayList<>();
   /// The ops' source (the synced array or the session's list version): an unchanged source isn't painted again.
   Object source;
   /// The synced paint last painted (null: paint again from whatever is synced), the session's version painted.
   int[] sourceArray;
   int rebuildVersion = -1;
   private boolean dirty;
   boolean rebuild;
   boolean any;
   private long uploadedAt;
   private NativeImage image;
   private DynamicTexture texture;
   private Identifier id;

   boolean knows(Object quad) {
      return this.known.containsKey(quad);
   }

   /// A face she was drawn with: its rest positions `rest` (x y z per corner, in the order her quad has them, 0 1 2 3
   /// round the face) and its outward normal at rest. Its place in the atlas comes at the next [#refresh].
   void learn(Object quad, float[] rest, float[] normal) {
      this.learn(quad, rest, normal, SkinFaces.ALL);
   }

   void learn(Object quad, float[] rest, float[] normal, SkinFaces.Mask mask) {
      this.known.put(quad, Boolean.TRUE);
      Face f = new Face();
      f.mask = mask == null ? SkinFaces.ALL : mask;
      for (int k = 0; k < 3; k++) {
         f.r0[k] = rest[k];
         f.e1[k] = rest[3 + k] - rest[k];
         f.e3[k] = rest[9 + k] - rest[k];
      }

      f.n = norm(normal);
      f.len1 = len(f.e1);
      f.len3 = len(f.e3);
      if (f.len1 < 1.0E-5F || f.len3 < 1.0E-5F) {
         return;   // no area
      }

      for (int k = 0; k < 3; k++) {
         f.min[k] = Math.min(Math.min(rest[k], rest[3 + k]), Math.min(rest[6 + k], rest[9 + k]));
         f.max[k] = Math.max(Math.max(rest[k], rest[3 + k]), Math.max(rest[6 + k], rest[9 + k]));
      }

      this.faces.add(f);
      this.byQuad.put(quad, f);
   }

   /// The atlas coordinates (0..1, u v per corner) of a quad's corners, null while it has no place yet.
   float[] atlasUv(Object quad) {
      Face f = this.byQuad.get(quad);
      if (f == null || !f.packed) {
         return null;
      }

      float x0 = f.ax / (float)RES, y0 = f.ay / (float)RES, x1 = (f.ax + f.aw) / (float)RES, y1 = (f.ay + f.ah) / (float)RES;
      return new float[]{x0, y0, x1, y0, x1, y1, x0, y1};
   }

   /// Every face a rectangle of the atlas (shelves, tallest first), as many texels a block as fit; painted again.
   private void pack() {
      double area = 0.0;
      for (Face f : this.faces) {
         area += f.len1 * f.len3;
      }

      float d = (float)Math.min(1024.0, Math.sqrt(0.55 * RES * RES / Math.max(1.0E-4, area)));
      List<Face> order = new ArrayList<>(this.faces);
      order.sort((a, b) -> Float.compare(b.len3, a.len3));
      for (int attempt = 0; attempt < 12; attempt++, d *= 0.88F) {
         int x = 4, y = 4, shelf = 0;
         boolean fits = true;
         for (Face f : order) {
            f.aw = Math.max(2, Math.round(f.len1 * d));
            f.ah = Math.max(2, Math.round(f.len3 * d));
            int w = f.aw + 2 * PAD, h = f.ah + 2 * PAD;
            if (x + w > RES) {
               x = 4;
               y += shelf;
               shelf = 0;
            }

            if (y + h > RES) {
               fits = false;
               break;
            }

            f.ax = x + PAD;
            f.ay = y + PAD;
            x += w;
            shelf = Math.max(shelf, h);
         }

         if (fits) {
            break;
         }
      }

      for (Face f : this.faces) {
         f.packed = true;
         f.texel = f.len1 / f.aw;
      }

      this.density = d;
      this.packedCount = this.faces.size();
      this.rebuild = true;
   }

   /// Her ops replaced (painted again from scratch).
   void setOps(List<Paint.Op> ops, Object source) {
      this.ops = ops;
      this.source = source;
      this.rebuild = true;
   }

   /// Painted again from all ops if anything asked for it.
   void refresh() {
      if (this.of == null && this.faces.size() != this.packedCount) {
         this.pack();
      }

      if (!this.rebuild || this.faces.isEmpty()) {
         return;
      }

      this.rebuild = false;
      java.util.Arrays.fill(this.px, 0);
      for (Paint.Op op : this.ops) {
         this.apply(op);
      }

      this.any = !this.ops.isEmpty();
      this.dirty = true;
      this.markAll();
   }

   /// One op painted over what is there.
   void apply(Paint.Op op) {
      this.ring = op.type == RING;
      if (op.type == Paint.STAMP) {
         this.stamp(op);
      } else {
         for (int p = 0; p < op.points(); p++) {
            this.segment(op, p == 0 ? p : p - 1, p);
         }

         this.composite(op);
      }

      this.any = true;
   }

   /// A line's piece from point `a` to point `b` (a == b: one dab), into the coverage; [#composite] puts it on.
   void segment(Paint.Op op, int a, int b) {
      float[] d = op.data;
      float r = op.radius;
      float ax = d[a * 6], ay = d[a * 6 + 1], az = d[a * 6 + 2];
      float bx = d[b * 6], by = d[b * 6 + 1], bz = d[b * 6 + 2];
      float l = (float)Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
      int steps = Math.max(1, (int)Math.ceil(l / Math.max(1.0E-4F, r * 0.3F)));
      for (int i = a == b ? steps : 1; i <= steps; i++) {
         float t = (float)i / steps;
         float[] c = {ax + (bx - ax) * t, ay + (by - ay) * t, az + (bz - az) * t};
         float[] n = norm(new float[]{d[a * 6 + 3] + (d[b * 6 + 3] - d[a * 6 + 3]) * t, d[a * 6 + 4] + (d[b * 6 + 4] - d[a * 6 + 4]) * t,
            d[a * 6 + 5] + (d[b * 6 + 5] - d[a * 6 + 5]) * t});
         this.dab(c, n, r);
      }
   }

   /// A round dab of radius `r` (blocks) at `c` on the faces near it (not those turned away from the surface it is on).
   private void dab(float[] c, float[] n, float r) {
      for (Face f : this.faces) {
         float edge = Math.max(f.texel * 1.6F, r * 0.1F);
         float reach = r + edge;
         if (c[0] + reach < f.min[0] || c[0] - reach > f.max[0] || c[1] + reach < f.min[1] || c[1] - reach > f.max[1]
               || c[2] + reach < f.min[2] || c[2] - reach > f.max[2] || dot(f.n, n) < -0.25F) {
            continue;
         }

         if (!f.packed) {
            continue;
         }

         float[] rel = {c[0] - f.r0[0], c[1] - f.r0[1], c[2] - f.r0[2]};
         float s = dot(rel, f.e1) / (f.len1 * f.len1);
         float t = dot(rel, f.e3) / (f.len3 * f.len3);
         int x0 = Math.max(f.ax - PAD, (int)Math.floor(f.ax + (s - reach / f.len1) * f.aw));
         int x1 = Math.min(f.ax + f.aw + PAD - 1, (int)Math.ceil(f.ax + (s + reach / f.len1) * f.aw));
         int y0 = Math.max(f.ay - PAD, (int)Math.floor(f.ay + (t - reach / f.len3) * f.ah));
         int y1 = Math.min(f.ay + f.ah + PAD - 1, (int)Math.ceil(f.ay + (t + reach / f.len3) * f.ah));
         for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
               float fs = (x + 0.5F - f.ax) / f.aw;
               float ft = (y + 0.5F - f.ay) / f.ah;
               float px = f.r0[0] + f.e1[0] * fs + f.e3[0] * ft - c[0];
               float py = f.r0[1] + f.e1[1] * fs + f.e3[1] * ft - c[1];
               float pz = f.r0[2] + f.e1[2] * fs + f.e3[2] * ft - c[2];
               float dist = (float)Math.sqrt(px * px + py * py + pz * pz);
               float a = this.ring ? 1.0F - Math.abs(dist - r) / Math.max(edge, r * 0.12F) : (r + edge * 0.5F - dist) / edge;   // the brush's outline: a ring
               if (a > 0.0F && f.mask.at(fs, ft)) {
                  this.cover(y * RES + x, Math.min(1.0F, a));
               }
            }
         }
      }
   }

   /// A stamp projected onto her along its normal: its picture's alpha into the coverage, then put on.
   private void stamp(Paint.Op op) {
      float[] d = op.data;
      float[] c = {d[0], d[1], d[2]};
      float[] n = norm(new float[]{d[3], d[4], d[5]});
      float[] up = new float[]{d[6], d[7], d[8]};
      float along = dot(up, n);
      up = norm(new float[]{up[0] - n[0] * along, up[1] - n[1] * along, up[2] - n[2] * along});
      float[] right = norm(cross(up, n));
      int[] size = Stamps.size(op.stamp);
      float w = op.width;
      float h = w * size[1] / Math.max(1.0F, size[0]);
      float depth = Math.max(w, h) * 0.45F;
      float reach = 0.5F * (float)Math.sqrt(w * w + h * h) + depth;
      for (Face f : this.faces) {
         if (c[0] + reach < f.min[0] || c[0] - reach > f.max[0] || c[1] + reach < f.min[1] || c[1] - reach > f.max[1]
               || c[2] + reach < f.min[2] || c[2] - reach > f.max[2] || dot(f.n, n) < -0.3F) {   // (the steps between her stacked cubes too: letters had gaps)
            continue;
         }

         if (!f.packed) {
            continue;
         }

         for (int y = f.ay - PAD; y < f.ay + f.ah + PAD; y++) {
            for (int x = f.ax - PAD; x < f.ax + f.aw + PAD; x++) {
               float fs = (x + 0.5F - f.ax) / f.aw;
               float ft = (y + 0.5F - f.ay) / f.ah;

               float px = f.r0[0] + f.e1[0] * fs + f.e3[0] * ft - c[0];
               float py = f.r0[1] + f.e1[1] * fs + f.e3[1] * ft - c[1];
               float pz = f.r0[2] + f.e1[2] * fs + f.e3[2] * ft - c[2];
               float dz = px * n[0] + py * n[1] + pz * n[2];
               if (Math.abs(dz) > depth) {
                  continue;
               }

               float sx = (px * right[0] + py * right[1] + pz * right[2]) / w + 0.5F;
               float sy = 0.5F - (px * up[0] + py * up[1] + pz * up[2]) / h;
               float a = Stamps.sample(op.stamp, sx, sy);
               if (a > 0.003F && f.mask.at(fs, ft)) {
                  this.cover(y * RES + x, a);
               }
            }
         }
      }

      this.composite(op);
   }

   private boolean ring;

   private void cover(int index, float a) {
      if (cov[index] == 0.0F) {
         if (this.touchedCount == this.touched.length) {
            this.touched = java.util.Arrays.copyOf(this.touched, this.touched.length * 2);
         }

         this.touched[this.touchedCount++] = index;
      }

      if (a > cov[index]) {
         cov[index] = a;
      }
   }

   /// The coverage gathered for `op` put on (its colour over what is there, or erased), and cleared.
   void composite(Paint.Op op) {
      float ca = (op.argb >>> 24) / 255.0F;
      float cr = (op.argb >> 16 & 255) / 255.0F;
      float cg = (op.argb >> 8 & 255) / 255.0F;
      float cb = (op.argb & 255) / 255.0F;
      boolean erase = op.type == Paint.ERASE;
      for (int i = 0; i < this.touchedCount; i++) {
         int index = this.touched[i];
         float a = cov[index];
         cov[index] = 0.0F;
         this.mark(index);
         if (this.recording) {
            if (this.previewedCount == this.previewed.length) {
               this.previewed = java.util.Arrays.copyOf(this.previewed, Math.max(4096, this.previewed.length * 2));
            }

            this.previewed[this.previewedCount++] = index;
         }

         int dst = this.px[index];
         float da = (dst >>> 24) / 255.0F;
         float dr = (dst >> 16 & 255) / 255.0F;
         float dg = (dst >> 8 & 255) / 255.0F;
         float db = (dst & 255) / 255.0F;
         if (erase) {
            float keep = 1.0F - a;
            da *= keep;
            dr *= keep;
            dg *= keep;
            db *= keep;
         } else {
            float sa = a * ca;
            dr = cr * sa + dr * (1.0F - sa);
            dg = cg * sa + dg * (1.0F - sa);
            db = cb * sa + db * (1.0F - sa);
            da = sa + da * (1.0F - sa);
         }

         this.px[index] = Math.round(da * 255.0F) << 24 | Math.round(dr * 255.0F) << 16 | Math.round(dg * 255.0F) << 8 | Math.round(db * 255.0F);
      }

      this.touchedCount = 0;
      this.dirty = true;
   }

   /// Puts the texture up when it changed (at most 20 times a second); its id, null while nothing is on her.
   Identifier upload() {
      this.refresh();
      if (!this.any) {
         return null;
      }

      long now = System.currentTimeMillis();
      if (this.dirty && (this.image == null || now - this.uploadedAt >= (this.of != null ? 16L : 50L))) {
         if (this.image == null) {
            this.image = new NativeImage(RES, RES, false);
            for (int y = 0; y < RES; y++) {
               for (int x = 0; x < RES; x++) {
                  this.image.setPixel(x, y, this.px[y * RES + x]);
               }
            }

            String name = String.format(Locale.ROOT, "paint%d", made++);
            this.id = Identifier.fromNamespaceAndPath("goonercraft", "dynamic/" + name);
            this.texture = new DynamicTexture(() -> name, this.image);
            Minecraft.getInstance().getTextureManager().register(this.id, this.texture);
         } else if (this.dx1 >= this.dx0 && this.dy1 >= this.dy0) {
            this.uploadRect(this.dx0, this.dy0, this.dx1, this.dy1);
         }

         this.dx0 = this.dy0 = Integer.MAX_VALUE;
         this.dx1 = this.dy1 = -1;
         this.dirty = false;
         this.uploadedAt = now;
      }

      return this.id;
   }

   /// Only the changed texels up to the GPU (a whole 2048 texture each time was too slow while drawing).
   private void uploadRect(int x0, int y0, int x1, int y1) {
      int w = x1 - x0 + 1;
      int h = y1 - y0 + 1;
      java.nio.ByteBuffer bytes = org.lwjgl.system.MemoryUtil.memAlloc(w * h * 4);
      try {
         java.nio.IntBuffer ints = bytes.order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
         for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
               int argb = this.px[y * RES + x];
               // the texture's bytes are R G B A (little endian: A B G R as an int)
               ints.put(argb & 0xFF00FF00 | argb >> 16 & 0xFF | (argb & 0xFF) << 16);
            }
         }

         com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToTexture(this.texture.getTexture(), bytes, 0, 0, x0, y0, w, h);
      } finally {
         org.lwjgl.system.MemoryUtil.memFree(bytes);
      }
   }

   void close() {
      if (this.id != null) {
         Minecraft.getInstance().getTextureManager().release(this.id);
         this.id = null;
         this.image = null;
         this.texture = null;
      }
   }

   /// Her surface's way out around `c` (rest pose): the normals of the faces within `radius`, weighted by their area and
   /// nearness, on the side `hint` faces. Her round parts are stacked cubes: one face's own normal (the top of a step
   /// on her butt) would lay a stamp on its side.
   float[] smoothNormal(float[] c, float[] hint, float radius) {
      float[] sum = new float[3];
      for (Face f : this.faces) {
         float cx = (f.min[0] + f.max[0]) * 0.5F - c[0];
         float cy = (f.min[1] + f.max[1]) * 0.5F - c[1];
         float cz = (f.min[2] + f.max[2]) * 0.5F - c[2];
         float d = (float)Math.sqrt(cx * cx + cy * cy + cz * cz);
         if (d > radius || dot(f.n, hint) < -0.2F) {
            continue;
         }

         float w = f.len1 * f.len3 * (1.0F - d / radius);
         sum[0] += f.n[0] * w;
         sum[1] += f.n[1] * w;
         sum[2] += f.n[2] * w;
      }

      return len(sum) < 1.0E-8F ? hint : norm(sum);
   }

   static float dot(float[] a, float[] b) {
      return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
   }

   static float[] cross(float[] a, float[] b) {
      return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
   }

   static float len(float[] a) {
      return (float)Math.sqrt(dot(a, a));
   }

   static float[] norm(float[] a) {
      float l = len(a);
      return l < 1.0E-8F ? new float[]{0.0F, 1.0F, 0.0F} : new float[]{a[0] / l, a[1] / l, a[2] / l};
   }
}
