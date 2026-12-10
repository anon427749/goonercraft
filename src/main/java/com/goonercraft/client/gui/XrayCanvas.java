package com.goonercraft.client.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.HashMap;
import java.util.Map;

/// CLIENT: the bits of the HTML canvas the x-ray simulator draws with that Java2D lacks, so [XraySim] can be a line by
/// line port of it: offscreen layers in the same space as the picture, a gaussian blur (the canvas `blur()` filter),
/// the `screen`, `overlay`, `color` and `lighter` blend modes, and the goo filter (blur, then a hard alpha curve) that
/// melts the cum blobs into one liquid. All software, on a picture of a few thousand pixels.
final class XrayCanvas {
   enum Mode { NORMAL, SCREEN, OVERLAY, COLOR, LIGHTER }

   static final class Layer {
      final BufferedImage image;
      final int[] px;
      Graphics2D g;

      Layer(int w, int h) {
         this.image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
         this.px = ((DataBufferInt)this.image.getRaster().getDataBuffer()).getData();
      }
   }

   final int w, h;
   final Layer main;
   private final Map<String, Layer> layers = new HashMap<>();
   private final float[] mask;
   private final Map<Graphics2D, Layer> byGraphics = new java.util.IdentityHashMap<>();
   /// The disc coverage of the last [#cover] and the box it is in.
   final float[] cov;
   int cx0, cy0, cx1, cy1;

   XrayCanvas(int w, int h, double ovalCx, double ovalCy, double ovalRx, double ovalRy) {
      this.w = w;
      this.h = h;
      this.main = new Layer(w, h);
      // the window: everything outside the oval stays transparent (the canvas clip)
      Layer oval = new Layer(w, h);
      Graphics2D g = start(oval.image);
      g.setColor(Color.WHITE);
      g.fill(new Ellipse2D.Double(ovalCx - ovalRx, ovalCy - ovalRy, ovalRx * 2, ovalRy * 2));
      g.dispose();
      this.cov = new float[w * h];
      this.mask = new float[w * h];
      for (int i = 0; i < this.mask.length; i++) {
         this.mask[i] = (oval.px[i] >>> 24) / 255.0F;
      }
   }

   static Graphics2D start(BufferedImage image) {
      Graphics2D g = image.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
      g.setStroke(new BasicStroke(1.0F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      return g;
   }

   /// Clears the picture for a new frame; its graphics drawn through `t`.
   Graphics2D begin(AffineTransform t) {
      java.util.Arrays.fill(this.main.px, 0);
      if (this.main.g != null) {
         this.main.g.dispose();
      }

      this.main.g = start(this.main.image);
      this.main.g.setTransform(t);
      this.byGraphics.clear();
      this.byGraphics.put(this.main.g, this.main);
      return this.main.g;
   }

   /// An offscreen layer named `name`, cleared, drawing through `t` (the canvas `temp()` + `layer()`).
   Layer layer(String name, AffineTransform t) {
      Layer l = this.layers.computeIfAbsent(name, k -> new Layer(this.w, this.h));
      java.util.Arrays.fill(l.px, 0);
      if (l.g != null) {
         l.g.dispose();
      }

      l.g = start(l.image);
      l.g.setTransform(t);
      this.byGraphics.put(l.g, l);
      return l;
   }

   /// Draws `l` onto the picture, blurred by `blur` pixels (gaussian standard deviation), at `alpha`, blended by `mode`.
   void composite(Layer l, double blur, double alpha, Mode mode) {
      int[] src = l.px;
      if (blur >= 0.35) {
         src = blurred(l.px, blur);
      }

      blend(src, this.main.px, (float)alpha, mode);
   }

   private int[] scratch;

   int[] blurred(int[] px, double sigma) {
      if (this.scratch == null) {
         this.scratch = new int[this.w * this.h];
      }

      System.arraycopy(px, 0, this.scratch, 0, px.length);
      blur(this.scratch, this.w, this.h, sigma);
      return this.scratch;
   }

   /// An in place blur of an ARGB picture, close to a gaussian of standard deviation `sigma` (three box passes, on
   /// premultiplied colour so edges don't darken), only over the part that has anything in it: a layer is mostly empty,
   /// and the x-ray blurs a few dozen of them every frame.
   static void blur(int[] px, int w, int h, double sigma) {
      int x0 = w, y0 = h, x1 = -1, y1 = -1;
      for (int y = 0; y < h; y++) {
         int row = y * w;
         for (int x = 0; x < w; x++) {
            if (px[row + x] >>> 24 != 0) {
               if (x < x0) {
                  x0 = x;
               }

               if (x > x1) {
                  x1 = x;
               }

               if (y < y0) {
                  y0 = y;
               }

               y1 = y;
            }
         }
      }

      if (x1 < 0) {
         return;
      }

      int[] boxes = boxes(sigma);
      int pad = boxes[0] + boxes[1] + boxes[2] + 1;
      x0 = Math.max(0, x0 - pad);
      y0 = Math.max(0, y0 - pad);
      x1 = Math.min(w - 1, x1 + pad);
      y1 = Math.min(h - 1, y1 + pad);
      int bw = x1 - x0 + 1, bh = y1 - y0 + 1, n = bw * bh;
      float[][] c = new float[4][n];
      for (int y = 0; y < bh; y++) {
         for (int x = 0; x < bw; x++) {
            int v = px[(y + y0) * w + x + x0];
            float al = (v >>> 24) / 255.0F;
            int i = y * bw + x;
            c[0][i] = al;
            c[1][i] = (v >> 16 & 0xFF) * al;
            c[2][i] = (v >> 8 & 0xFF) * al;
            c[3][i] = (v & 0xFF) * al;
         }
      }

      float[] tmp = new float[n];
      for (float[] ch : c) {
         for (int r : boxes) {
            if (r > 0) {
               boxH(ch, tmp, bw, bh, r);
               boxV(tmp, ch, bw, bh, r);
            }
         }
      }

      for (int y = 0; y < bh; y++) {
         for (int x = 0; x < bw; x++) {
            int i = y * bw + x;
            float sa = c[0][i];
            px[(y + y0) * w + x + x0] = sa <= 1.0E-4F ? 0 : channel(sa * 255.0F) << 24 | channel(c[1][i] / sa) << 16 | channel(c[2][i] / sa) << 8 | channel(c[3][i] / sa);
         }
      }
   }

   /// The three box radii whose passes make a gaussian of `sigma` (the standard "boxes for gauss").
   static int[] boxes(double sigma) {
      double ideal = Math.sqrt(12.0 * sigma * sigma / 3 + 1);
      int wl = (int)Math.floor(ideal);
      if (wl % 2 == 0) {
         wl--;
      }

      int wu = wl + 2;
      double mIdeal = (12.0 * sigma * sigma - 3 * wl * wl - 12 * wl - 9) / (-4.0 * wl - 4);
      long m = Math.round(mIdeal);
      int[] r = new int[3];
      for (int i = 0; i < 3; i++) {
         r[i] = ((i < m ? wl : wu) - 1) / 2;
      }

      return r;
   }

   /// One box pass across (edges count as empty, like the canvas blur).
   static void boxH(float[] src, float[] dst, int w, int h, int r) {
      float k = 1.0F / (r + r + 1);
      for (int y = 0; y < h; y++) {
         int row = y * w;
         float sum = 0;
         for (int x = 0; x <= r && x < w; x++) {
            sum += src[row + x];
         }

         for (int x = 0; x < w; x++) {
            dst[row + x] = sum * k;
            int add = x + r + 1, sub = x - r;
            if (add < w) {
               sum += src[row + add];
            }

            if (sub >= 0) {
               sum -= src[row + sub];
            }
         }
      }
   }

   static void boxV(float[] src, float[] dst, int w, int h, int r) {
      float k = 1.0F / (r + r + 1);
      for (int x = 0; x < w; x++) {
         float sum = 0;
         for (int y = 0; y <= r && y < h; y++) {
            sum += src[y * w + x];
         }

         for (int y = 0; y < h; y++) {
            dst[y * w + x] = sum * k;
            int add = y + r + 1, sub = y - r;
            if (add < h) {
               sum += src[add * w + x];
            }

            if (sub >= 0) {
               sum -= src[sub * w + x];
            }
         }
      }
   }

   static int channel(float v) {
      return v <= 0.0F ? 0 : v >= 255.0F ? 255 : (int)(v + 0.5F);
   }

   /// `src` over `dst` at `alpha`, blended by `mode` (the W3C compositing formulas on straight colour).
   static void blend(int[] src, int[] dst, float alpha, Mode mode) {
      for (int i = 0; i < dst.length; i++) {
         int s = src[i];
         float as = (s >>> 24) / 255.0F * alpha;
         if (as <= 0.0F) {
            continue;
         }

         int d = dst[i];
         float ab = (d >>> 24) / 255.0F;
         float sr = (s >> 16 & 0xFF) / 255.0F, sg = (s >> 8 & 0xFF) / 255.0F, sb = (s & 0xFF) / 255.0F;
         float br = (d >> 16 & 0xFF) / 255.0F, bg = (d >> 8 & 0xFF) / 255.0F, bb = (d & 0xFF) / 255.0F;
         float ao, cr, cg, cb;
         if (mode == Mode.LIGHTER) {
            ao = Math.min(1.0F, as + ab);
            cr = Math.min(1.0F, sr * as + br * ab);
            cg = Math.min(1.0F, sg * as + bg * ab);
            cb = Math.min(1.0F, sb * as + bb * ab);
         } else {
            float mr = sr, mg = sg, mb = sb;
            if (mode != Mode.NORMAL && ab > 0.0F) {
               float xr, xg, xb;
               if (mode == Mode.SCREEN) {
                  xr = br + sr - br * sr;
                  xg = bg + sg - bg * sg;
                  xb = bb + sb - bb * sb;
               } else if (mode == Mode.OVERLAY) {
                  xr = overlay(br, sr);
                  xg = overlay(bg, sg);
                  xb = overlay(bb, sb);
               } else {   // color: her hue and saturation, the backdrop's lightness
                  float[] c = setLum(sr, sg, sb, lum(br, bg, bb));
                  xr = c[0];
                  xg = c[1];
                  xb = c[2];
               }

               mr = (1.0F - ab) * sr + ab * xr;
               mg = (1.0F - ab) * sg + ab * xg;
               mb = (1.0F - ab) * sb + ab * xb;
            }

            ao = as + ab * (1.0F - as);
            cr = mr * as + br * ab * (1.0F - as);
            cg = mg * as + bg * ab * (1.0F - as);
            cb = mb * as + bb * ab * (1.0F - as);
         }

         if (ao <= 1.0E-4F) {
            dst[i] = 0;
         } else {
            dst[i] = channel(ao * 255.0F) << 24 | channel(cr / ao * 255.0F) << 16 | channel(cg / ao * 255.0F) << 8 | channel(cb / ao * 255.0F);
         }
      }
   }

   static float overlay(float b, float s) {
      return b <= 0.5F ? 2.0F * b * s : 1.0F - 2.0F * (1.0F - b) * (1.0F - s);
   }

   static float lum(float r, float g, float b) {
      return 0.3F * r + 0.59F * g + 0.11F * b;
   }

   static float[] setLum(float r, float g, float b, float l) {
      float d = l - lum(r, g, b);
      r += d;
      g += d;
      b += d;
      float ll = lum(r, g, b), n = Math.min(r, Math.min(g, b)), x = Math.max(r, Math.max(g, b));
      if (n < 0.0F) {
         r = ll + (r - ll) * ll / (ll - n);
         g = ll + (g - ll) * ll / (ll - n);
         b = ll + (b - ll) * ll / (ll - n);
      }

      if (x > 1.0F) {
         r = ll + (r - ll) * (1.0F - ll) / (x - ll);
         g = ll + (g - ll) * (1.0F - ll) / (x - ll);
         b = ll + (b - ll) * (1.0F - ll) / (x - ll);
      }

      return new float[]{r, g, b};
   }

   /// The goo filters: `l` blurred by `std` pixels, then its alpha pushed hard (`24 a - 7` in the line colour, then
   /// `24 a - 11` in its own colour on top), so overlapping blobs read as one liquid with a darker rim.
   void goo(Layer l, double std, int lineRgb) {
      int[] b = this.blurred(l.px, std);
      int[] line = new int[b.length], fill = new int[b.length];
      for (int i = 0; i < b.length; i++) {
         float a = (b[i] >>> 24) / 255.0F;
         float la = Math.max(0.0F, Math.min(1.0F, 24.0F * a - 7.0F));
         float fa = Math.max(0.0F, Math.min(1.0F, 24.0F * a - 11.0F));
         line[i] = channel(la * 255.0F) << 24 | lineRgb & 0xFFFFFF;
         fill[i] = channel(fa * 255.0F) << 24 | b[i] & 0xFFFFFF;
      }

      blend(line, this.main.px, 1.0F, Mode.NORMAL);
      blend(fill, this.main.px, 1.0F, Mode.NORMAL);
   }

   /// A blurred copy of the picture screened over itself (bloom), `sigma` pixels, at `alpha`.
   void bloom(double sigma, double alpha) {
      int[] copy = this.main.px.clone();
      blur(copy, this.w, this.h, sigma);
      blend(copy, this.main.px, (float)alpha, Mode.SCREEN);
   }

   /// Cuts everything outside the window away.
   void clipOval() {
      int[] px = this.main.px;
      for (int i = 0; i < px.length; i++) {
         float m = this.mask[i];
         if (m < 1.0F) {
            px[i] = channel((px[i] >>> 24) * m) << 24 | px[i] & 0xFFFFFF;
         }
      }
   }

   /// The layer a graphics draws on.
   Layer layerOf(Graphics2D g) {
      return this.byGraphics.get(g);
   }

   /// Rasterizes a union of discs (`n` of x, y, r in `d`, seen through `t`) into [#cov]: each pixel covered as much as
   /// the disc that covers it most, antialiased by distance. The simulator's stamped tubes are made of these, and this
   /// is far cheaper than filling hundreds of overlapping circle paths.
   void cover(double[] d, int n, AffineTransform t) {
      int x0 = this.w, y0 = this.h, x1 = -1, y1 = -1;
      double scale = Math.sqrt(Math.abs(t.getDeterminant()));
      double[] pt = new double[2];
      float[] cov = this.cov;
      java.util.Arrays.fill(cov, 0.0F);
      for (int k = 0; k < n; k++) {
         pt[0] = d[k * 3];
         pt[1] = d[k * 3 + 1];
         t.transform(pt, 0, pt, 0, 1);
         double r = d[k * 3 + 2] * scale, cx = pt[0], cy = pt[1];
         if (r <= 0.0) {
            continue;
         }

         double thin = Math.min(1.0, r * 2.0);   // a disc thinner than a pixel covers only part of one
         int ax = Math.max(0, (int)Math.floor(cx - r - 0.5)), bx = Math.min(this.w - 1, (int)Math.ceil(cx + r + 0.5));
         int ay = Math.max(0, (int)Math.floor(cy - r - 0.5)), by = Math.min(this.h - 1, (int)Math.ceil(cy + r + 0.5));
         if (ax > bx || ay > by) {
            continue;
         }

         x0 = Math.min(x0, ax);
         y0 = Math.min(y0, ay);
         x1 = Math.max(x1, bx);
         y1 = Math.max(y1, by);
         double outer = (r + 0.5) * (r + 0.5), inner = r > 0.5 ? (r - 0.5) * (r - 0.5) : -1.0;
         for (int y = ay; y <= by; y++) {
            double dy = y + 0.5 - cy, dy2 = dy * dy;
            if (dy2 >= outer) {
               continue;
            }

            int row = y * this.w;
            for (int x = ax; x <= bx; x++) {
               double dx = x + 0.5 - cx, d2 = dx * dx + dy2;
               if (d2 >= outer) {
                  continue;
               }

               float c = d2 <= inner ? (float)thin : (float)(Math.max(0.0, Math.min(1.0, r + 0.5 - Math.sqrt(d2))) * thin);
               if (c > cov[row + x]) {
                  cov[row + x] = c;
               }
            }
         }
      }

      this.cx0 = x0;
      this.cy0 = y0;
      this.cx1 = x1;
      this.cy1 = y1;
   }

   /// Paints [#cov] onto `l` in `argb` at `alpha`, by the AlphaComposite `rule` (SRC_OVER, DST_OUT, DST_IN, SRC_ATOP).
   void paint(Layer l, int argb, float alpha, int rule) {
      float ca = (argb >>> 24) / 255.0F * alpha;
      int[] px = l.px;
      if (rule == AlphaComposite.DST_IN) {   // everything outside goes too
         for (int i = 0; i < px.length; i++) {
            px[i] = channel((px[i] >>> 24) * this.cov[i] * ca) << 24 | px[i] & 0xFFFFFF;
         }

         return;
      }

      float sr = argb >> 16 & 0xFF, sg = argb >> 8 & 0xFF, sb = argb & 0xFF;
      for (int y = this.cy0; y <= this.cy1; y++) {
         int row = y * this.w;
         for (int x = this.cx0; x <= this.cx1; x++) {
            int i = row + x;
            float c = this.cov[i];
            if (c <= 0.0F) {
               continue;
            }

            float as = c * ca;
            int d = px[i];
            float ab = (d >>> 24) / 255.0F;
            if (rule == AlphaComposite.DST_OUT) {
               px[i] = channel(ab * (1.0F - as) * 255.0F) << 24 | d & 0xFFFFFF;
               continue;
            }

            float br = d >> 16 & 0xFF, bg = d >> 8 & 0xFF, bb = d & 0xFF;
            if (rule == AlphaComposite.SRC_ATOP) {
               if (ab > 0.0F) {
                  px[i] = d & 0xFF000000 | channel(sr * as + br * (1.0F - as)) << 16 | channel(sg * as + bg * (1.0F - as)) << 8 | channel(sb * as + bb * (1.0F - as));
               }

               continue;
            }

            float ao = as + ab * (1.0F - as);
            if (ao > 1.0E-4F) {
               float kb = ab * (1.0F - as);
               px[i] = channel(ao * 255.0F) << 24 | channel((sr * as + br * kb) / ao) << 16 | channel((sg * as + bg * kb) / ao) << 8
                  | channel((sb * as + bb * kb) / ao);
            }
         }
      }
   }


   static Color rgba(int rgb, double a) {
      return new Color(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF, channel((float)(Math.max(0.0, Math.min(1.0, a)) * 255.0)));
   }

   static Color rgb(int rgb) {
      return new Color(rgb & 0xFFFFFF);
   }

   static void alpha(Graphics2D g, double a) {
      g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float)Math.max(0.0, Math.min(1.0, a))));
   }

   static void op(Graphics2D g, int rule) {
      g.setComposite(AlphaComposite.getInstance(rule));
   }

   static void width(Graphics2D g, double width) {
      g.setStroke(new BasicStroke((float)Math.max(0.01, width), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
   }
}
