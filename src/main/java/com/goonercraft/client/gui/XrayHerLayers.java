package com.goonercraft.client.gui;

import static com.goonercraft.client.gui.XraySim.*;
import com.goonercraft.client.gui.XrayCanvas.Layer;
import com.goonercraft.client.gui.XrayCanvas.Mode;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.TexturePaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/// CLIENT: the x-ray simulator's layers of her ([XraySim#draw] calls them in order): the background, her skin tile
/// and skin, the glow, the ridges, the lumen, uterus, cum pool, cervix, the walls, the seep and the crest. `sim` holds
/// the state; drawing helpers (layers, compositing, stamps) stay in [XraySim].
final class XrayHerLayers {
   private XrayHerLayers() {
   }

   /// Her flesh filling the window: lighter in the middle, deeper toward the rim, with soft folds up either side.
   static void drawBackground(XraySim sim) {
      XrayCfg.Girl g = sim.cfg.girl;
      int[] p = sim.palette();
      int base = mix(p[0], g.skin, 0.5), rim = mix(p[1], base, 0.35);
      String key = base + "|" + rim + "|" + g.jelly + "|" + sim.cv.w + "x" + sim.cv.h;
      if (key.equals(sim.backgroundKey)) {   // it never moves: drawn once per girl and hole
         System.arraycopy(sim.background, 0, sim.cv.main.px, 0, sim.background.length);
         return;
      }

      Graphics2D c = sim.ctx;
      AffineTransform saved = c.getTransform();
      c.translate(OCX, OCY);
      c.scale(ORX / ORY, 1);
      fill(c, radial(0, -ORY * 0.05, ORY * 0.1, 0, 0, ORY, new double[]{0, 0.6, 1}, new Color[]{rgb(mix(base, 0xffffff, 0.2)), rgb(base), rgb(rim)}),
         new Rectangle2D.Double(-ORY, -ORY, 2 * ORY, 2 * ORY));
      c.setTransform(saved);
      Layer f = sim.cv.layer("bg", sim.baseT);
      for (int sg = -1; sg <= 1; sg += 2) {
         for (double[] ka : new double[][]{{0.6, 0.4}, {0.84, 0.3}}) {
            double x = OCX + sg * ORX * ka[0], y0 = OCY - ORY * 0.62, y1 = OCY + ORY * 0.72, bulge = sg * ORX * 0.1;
            Path2D a = new Path2D.Double();
            a.moveTo(x, y0);
            a.quadTo(x + bulge, OCY, x, y1);
            stroke(f.g, rgba(rim, ka[1]), 7, a);
            Path2D b = new Path2D.Double();
            b.moveTo(x - sg * 6, y0 + 10);
            b.quadTo(x - sg * 6 + bulge, OCY, x - sg * 6, y1 - 10);
            stroke(f.g, white(ka[1] * 0.7), 3, b);
         }
      }

      sim.cv.composite(f, Math.max(1, sim.baseT.getScaleX() * 4), 1, Mode.NORMAL);
      if (g.jelly > 0) {   // gel sheen: broad soft glossy arcs across the body
         Layer j = sim.cv.layer("bg", sim.baseT);
         Path2D a = new Path2D.Double();
         arc(a, OCX + ORX * 0.5, OCY + ORY * 0.25, ORY * 0.8, Math.PI * 1.08, Math.PI * 1.38, true);
         stroke(j.g, white(0.32 * g.jelly), 16, a);
         Path2D b = new Path2D.Double();
         arc(b, OCX + ORX * 0.7, OCY + ORY * 0.4, ORY * 0.7, Math.PI * 1.12, Math.PI * 1.3, true);
         stroke(j.g, white(0.32 * g.jelly), 7, b);
         sim.cv.composite(j, Math.max(1, sim.baseT.getScaleX() * 6), 1, Mode.NORMAL);
      }

      sim.background = sim.cv.main.px.clone();
      sim.backgroundKey = key;
   }

   /// The cervix from the front: two rounded lips leaning out from the os, parted by the tip pressing into it (or a
   /// condom's neck going through), pushed up by deep hits.
   static void drawCervix(XraySim sim) {
      XrayCfg.Girl g = sim.cfg.girl;
      Uterus u = sim.uu;
      double open = sim.cervixOpen, lw = g.uterusSize * 0.22, ll = g.uterusSize * 0.48;
      double ox = u.ox - u.ax * 3, oy = u.oy - u.ay * 3, axis = Math.atan2(u.ay, u.ax);
      List<double[]> lips = new ArrayList<>();
      Layer l = sim.layer("cervix");
      for (int sg = -1; sg <= 1; sg += 2) {
         double a = axis + sg * 0.75, dx = Math.cos(a), dy = Math.sin(a);
         double cx = ox + u.px * sg * open + dx * ll * 0.55, cy = oy + u.py * sg * open + dy * ll * 0.55;
         fill(l.g, radial(cx - u.ax * lw * 0.3, cy - u.ay * lw * 0.3, 0.5, cx, cy, ll * 0.7, new double[]{0, 0.65, 1},
            new Color[]{rgb(mix(g.glow, 0xffffff, 0.28)), rgb(g.glow), rgb(g.glowDeep)}), ellipse(cx, cy, ll * 0.62, lw, a));
         lips.add(new double[]{cx, cy, a, sg});
      }

      fill(l.g, rgb(mix(g.cervix, 0, 0.3)), ellipse(ox, oy, 2.4, Math.max(0.9, open * 0.9), axis));   // the os
      sim.composite(l, 0.9, 0.95);
      Layer f = sim.fx();
      for (double[] lip : lips) {   // a wet glint along each lip's lower edge
         double gx = lip[0] - u.ax * lw * 0.55 - u.px * lip[3] * lw * 0.2, gy = lip[1] - u.ay * lw * 0.55 - u.py * lip[3] * lw * 0.2;
         fill(f.g, white(0.7 * g.wetness), ellipse(gx, gy, ll * 0.22, 0.9, lip[2]));
      }

      sim.done(f, 0.4);
   }

   /// The cum in her womb is a liquid: it lies in the bottom of the cavity with a level surface, however little there is.
   /// The surface tilts and ripples with every thrust (slosh, ripple) and settles again.
   static void drawPool(XraySim sim) {
      double fill = clamp(sim.uFill / 2.2, 0, 1);
      if (fill < 0.004) {
         return;
      }

      XrayCfg.Cum k = sim.cfg.cum;
      Uterus u = sim.uu;
      double top = u.len * 0.92, base = u.len * 0.17;   // the cervix hides the lowest part
      double level = base + (top - base) * Math.pow(fill, 0.62);
      double half = u.wid * 0.75, tilt = sim.slosh, rip = sim.ripple;
      DoubleUnaryOperator surface = x -> level + tilt * x + rip * Math.sin(x * 0.55 + sim.t * 9) + rip * 0.5 * Math.sin(x * 1.1 - sim.t * 13);
      java.util.function.BiFunction<Double, Double, double[]> at = (x, a) -> new double[]{u.ox + u.px * x + u.ax * a, u.oy + u.py * x + u.ay * a};
      java.util.function.DoubleFunction<Path2D> body = drop -> {
         Path2D p = new Path2D.Double();
         double[] q = at.apply(-half, -6.0);
         p.moveTo(q[0], q[1]);
         for (double x = -half; x <= half; x += 1.5) {
            q = at.apply(x, surface.applyAsDouble(x) - drop);
            p.lineTo(q[0], q[1]);
         }

         q = at.apply(half, -6.0);
         p.lineTo(q[0], q[1]);
         p.closePath();
         return p;
      };
      Layer l = sim.layer("pool");
      sim.fill(l.g, rgb(k.shade), sim.stampUterus((u2, a) -> sim.cavityHalf(u2, a) - 0.4));
      // only what lies under the surface stays
      XrayCanvas.op(l.g, AlphaComposite.DST_IN);
      fill(l.g, Color.BLACK, body.apply(0));
      XrayCanvas.op(l.g, AlphaComposite.SRC_ATOP);
      fill(l.g, rgb(k.fill), body.apply(2.2));
      Path2D s = new Path2D.Double();
      for (double x = -half; x <= half; x += 1.5) {
         double[] q = at.apply(x, surface.applyAsDouble(x) - 0.5);
         if (x == -half) {
            s.moveTo(q[0], q[1]);
         } else {
            s.lineTo(q[0], q[1]);
         }
      }

      stroke(l.g, WHITE, 0.9, s);
      XrayCanvas.op(l.g, AlphaComposite.SRC_OVER);
      sim.composite(l, 0.3, 1);
   }

   /// The uterine cavity from the front: an inverted triangle with a darker lining, shaded toward the fundus.
   static void drawUterus(XraySim sim) {
      XrayCfg.Girl g = sim.cfg.girl;
      Layer l = sim.layer("uterusRim");
      sim.fill(l.g, rgb(g.glowDeep), sim.stampUterus((u, a) -> sim.uterusHalf(u, a) + 3));
      XrayCanvas.op(l.g, AlphaComposite.DST_OUT);
      sim.fill(l.g, WHITE, sim.stampUterus((u, a) -> sim.uterusHalf(u, a) + 0.8));
      XrayCanvas.op(l.g, AlphaComposite.SRC_OVER);
      sim.composite(l, 1.2, 0.55 * g.uterus);
      l = sim.layer("cavity");
      sim.fill(l.g, rgb(mix(g.lumen, g.glowDeep, 0.35)), sim.stampUterus((u, a) -> sim.cavityHalf(u, a) + 1.8));
      sim.fill(l.g, rgb(mix(g.glow, 0xffffff, 0.18)), sim.stampUterus(sim::cavityHalf));
      sim.composite(l, 0.8, g.uterus);
      l = sim.layer("cavity2");
      sim.fill(l.g, rgb(g.glowDeep), sim.stampUterus((u, a) -> a > u.len * 0.4 ? sim.cavityHalf(u, a) * 0.7 : 0));
      sim.composite(l, 3, 0.35 * g.uterus);
      drawPool(sim);
   }

   /// The canal cut open, seen face-on: a dark channel between wet, ruffled walls; the ruffles smooth out where he
   /// stretches them, the rectum's walls are smooth.
   static void drawLumen(XraySim sim) {
      XrayCfg.Girl g = sim.cfg.girl;
      int[] p = sim.palette();
      CPath path = sim.line;
      Canal canal = sim.canals[sim.hole];
      double r = sim.cfg.male.radius;
      boolean vag = sim.hole == VAG;
      double s0 = path.entranceS - 24, s1 = vag ? path.endS : Math.min(path.endS, path.entranceS + 360), sp = g.foldSpacing;
      DoubleUnaryOperator w = s -> canal.wAt(path, s);
      java.util.function.DoubleBinaryOperator fold = (s, ph) -> {
         double d = s - path.entranceS, st = clamp((w.applyAsDouble(s) - sim.restAt(sim.hole, s)) / (r * 0.6), 0, 1);
         double wave = 0.6 * Math.sin(2 * Math.PI * d / sp + ph) + 0.4 * Math.sin(2 * Math.PI * d / (sp * 0.53) + ph * 2.3 + 1.7);
         return (vag ? 1.4 + g.foldSize * 1.6 : 0.8 + g.foldSize * 0.6) * (1 - 0.85 * st) * (0.55 + 0.45 * wave);
      };
      DoubleUnaryOperator fl = s -> fold.applyAsDouble(s, 0), fr = s -> fold.applyAsDouble(s, 2.1);
      DoubleUnaryOperator inner = s -> Math.max(0.4, w.applyAsDouble(s) - (fl.applyAsDouble(s) + fr.applyAsDouble(s)) / 2);
      DoubleUnaryOperator off = s -> (fl.applyAsDouble(s) - fr.applyAsDouble(s)) / 2;
      Layer l = sim.layer("lumen");
      sim.fill(l.g, rgb(mix(p[0], 0xffffff, 0.3)), sim.stamp(path, s0, s1, s -> w.applyAsDouble(s) + 2.4));
      sim.fill(l.g, rgb(p[2]), sim.stamp(path, s0, s1, s -> inner.applyAsDouble(s) + 0.9, off));
      sim.fill(l.g, rgb(p[3]), sim.stamp(path, s0, s1, inner, off));
      sim.composite(l, 0.6, 1);
      // depth: darkest down the middle
      Layer l2 = sim.layer("depth");
      sim.fill(l2.g, rgb(mix(p[3], 0, 0.4)), sim.stamp(path, s0, s1, s -> inner.applyAsDouble(s) * 0.45, off));
      sim.composite(l2, 3, 0.5);
      // the far wall's ribbing seen down the channel: faint bands across it, bowed toward the deep end
      double ribs = sim.sp.ridges();
      Layer f = sim.fx();
      Color ribColor = rgba(p[0], (vag ? 0.2 : 0.12) + 0.3 * ribs);
      for (double s = path.entranceS + 4; s < s1 - 4; s += sp * 0.9) {
         Q q = path.at(s);
         double hw = inner.applyAsDouble(s) - 0.8, o = off.applyAsDouble(s);
         if (hw < 1.5) {
            continue;
         }

         Path2D pp = new Path2D.Double();
         pp.moveTo(q.x() + q.nx() * (o - hw), q.y() + q.ny() * (o - hw));
         pp.quadTo(q.x() + q.nx() * o + q.tx() * hw * 0.25, q.y() + q.ny() * o + q.ty() * hw * 0.25, q.x() + q.nx() * (o + hw), q.y() + q.ny() * (o + hw));
         stroke(f.g, ribColor, 1.3 + 1.2 * ribs, pp);
      }

      sim.done(f, 0.8);
      // wet edges catching the light (brighter on the lit wall) and a soft shadow round the outside of the walls
      int lit = sim.litSide(path.at((path.entranceS + s1) / 2));
      f = sim.fx();
      stroke(f.g, white((lit > 0 ? 0.75 : 0.35) * g.wetness), 0.8, sim.offsetLine(path, path.entranceS, s1 - 3,
         s -> w.applyAsDouble(s) - fr.applyAsDouble(s) + 0.3));
      stroke(f.g, white((lit < 0 ? 0.75 : 0.35) * g.wetness), 0.8, sim.offsetLine(path, path.entranceS, s1 - 3,
         s -> -(w.applyAsDouble(s) - fl.applyAsDouble(s) + 0.3)));
      sim.done(f, 0.4);
      f = sim.fx();
      for (int sg = -1; sg <= 1; sg += 2) {
         int side = sg;
         stroke(f.g, rgba(p[1], 0.5), 1.2, sim.offsetLine(path, s0, s1 - 2, s -> side * (w.applyAsDouble(s) + 1.8)));
      }

      sim.done(f, 0.9);
   }

   /// Ridged walls (reptiles, insects): bands across the flesh either side of the canal, flattening where stretched.
   static void drawRidges(XraySim sim) {
      double k = sim.sp.ridges();
      if (k <= 0) {
         return;
      }

      XrayCfg.Girl g = sim.cfg.girl;
      CPath path = sim.line;
      Canal canal = sim.canals[sim.hole];
      double r = sim.cfg.male.radius, gap = g.foldSpacing * 1.5, amt = sim.hole == ANAL ? k * 0.6 : k;
      Layer f = sim.fx();
      for (double s = path.entranceS + 4; s < Math.min(path.endS - 4, path.entranceS + 300); s += gap) {
         Q q = path.at(s);
         double w = canal.wAt(path, s), stretch = clamp((w - sim.restAt(sim.hole, s)) / (r * 0.6), 0, 1);
         double hl = w + g.glowSize * 0.5, bow = (3 + gap * 0.25) * (1 - 0.6 * stretch), a = amt * (1 - 0.55 * stretch);
         Object[][] bands = {{rgba(mix(g.glowDeep, 0, 0.25), 0.45 * a), gap * 0.3, 0.0}, {white(0.28 * a), gap * 0.1, -gap * 0.24}};
         for (Object[] band : bands) {
            double wd = (double)band[1], sh = (double)band[2];
            for (int sg = -1; sg <= 1; sg += 2) {
               double x0 = q.x() + q.nx() * sg * (w + 2) + q.tx() * sh, y0 = q.y() + q.ny() * sg * (w + 2) + q.ty() * sh;
               double x1 = q.x() + q.nx() * sg * hl + q.tx() * sh, y1 = q.y() + q.ny() * sg * hl + q.ty() * sh;
               Path2D pp = new Path2D.Double();
               pp.moveTo(x0, y0);
               pp.quadTo((x0 + x1) / 2 + q.tx() * bow, (y0 + y1) / 2 + q.ty() * bow, x1, y1);
               stroke(f.g, (Color)band[0], wd, pp);
            }
         }
      }

      sim.done(f, 0.7);
   }

   /// The canal's flesh as a soft flushed glow round it (the uterus a pink pear on top), deeper toward the lumen; the
   /// anal canal ringed by its sphincter. Some species glow from within on top of that.
   static void drawGlow(XraySim sim) {
      XrayCfg.Girl g = sim.cfg.girl;
      int[] p = sim.palette();
      CPath path = sim.line;
      Canal canal = sim.canals[sim.hole];
      boolean vag = sim.hole == VAG;
      DoubleUnaryOperator w = s -> canal.wAt(path, s);
      double s0 = path.entranceS - 24, s1 = path.endS;
      Layer l = sim.layer("glow");
      sim.fill(l.g, rgb(p[0]), sim.stamp(path, s0, s1, s -> w.applyAsDouble(s) + g.glowSize));
      if (vag) {
         XrayCanvas.alpha(l.g, g.uterus);
         sim.fill(l.g, rgb(p[0]), sim.stampUterus((u, a) -> sim.uterusHalf(u, a) + 8));
         XrayCanvas.alpha(l.g, 1);
      }

      sim.composite(l, 9, 0.75);
      l = sim.layer("glow2");
      sim.fill(l.g, rgb(p[1]), sim.stamp(path, s0, s1, s -> w.applyAsDouble(s) + g.glowSize * 0.42));
      if (vag) {
         XrayCanvas.alpha(l.g, g.uterus);
         sim.fill(l.g, rgb(p[1]), sim.stampUterus((u, a) -> sim.uterusHalf(u, a) * 0.85));
         XrayCanvas.alpha(l.g, 1);
      } else {
         for (int sg = -1; sg <= 1; sg += 2) {   // sphincter muscle either side of the anal canal
            double e = path.entranceS;
            int side = sg;
            sim.fill(l.g, rgb(p[1]), sim.stamp(path, e - 6, e + 30, s -> 1 + 6.5 * Math.sin(Math.PI * clamp((s - e + 6) / 36, 0, 1)),
               s -> side * (w.applyAsDouble(s) + 6)));
         }
      }

      sim.composite(l, 4, 0.55);
      drawRidges(sim);
      if (sim.sp.innerGlow() > 0) {
         Layer li = sim.layer("inner");
         sim.fill(li.g, rgb(sim.sp.inner()), sim.stamp(path, s0, s1, s -> w.applyAsDouble(s) + g.glowSize * 0.55));
         if (vag) {
            XrayCanvas.alpha(li.g, g.uterus);
            sim.fill(li.g, rgb(sim.sp.inner()), sim.stampUterus((u, a) -> sim.uterusHalf(u, a) * 0.8));
            XrayCanvas.alpha(li.g, 1);
         }

         double pulse = clamp(0.5 + 0.15 * Math.sin(sim.t * 3.1) + 0.45 * sim.throbAmt + 0.1 * Math.min(4, Math.abs(sim.vel)), 0, 1);
         sim.composite(li, 4, sim.sp.innerGlow() * pulse, Mode.OVERLAY);
         sim.composite(li, 7, sim.sp.innerGlow() * pulse * 0.3, Mode.SCREEN);
      }
   }

   /// Her species' pattern showing faintly through her flesh, riding with her.
   static void drawSkin(XraySim sim) {
      String kind = sim.sp.skin();
      if (kind == null) {
         return;
      }

      XrayCfg.Girl g = sim.cfg.girl;
      int color = switch (kind) {
         case "frost" -> 0xffffff;
         case "embers" -> 0xff8a1e;
         default -> g.skinDeep;
      };
      Object[] tile = skinTile(kind, color);
      BufferedImage img = (BufferedImage)tile[0];
      double k = (double)tile[1] / img.getWidth();
      TexturePaint pat = new TexturePaint(img, new Rectangle2D.Double(0, 0, img.getWidth() * k, img.getHeight() * k));
      double flick = 0.75 + 0.25 * Math.sin(sim.t * 7.3) * Math.sin(sim.t * 3.1);
      Rectangle2D all = new Rectangle2D.Double(-2000, -2000, 4000, 4000);
      if ("embers".equals(kind)) {
         Layer l = sim.layer("skin");
         fill(l.g, pat, all);
         sim.composite(l, 1.6, 0.5 * flick);
      }

      double a = switch (kind) {
         case "scales" -> 0.26;
         case "honeycomb" -> 0.24;
         case "frost" -> 0.5;
         default -> 0.65 * flick;
      };
      XrayCanvas.alpha(sim.ctx, a);
      fill(sim.ctx, pat, all);
      XrayCanvas.alpha(sim.ctx, 1);
   }

   /// Seamless skin pattern tiles (scales, honeycomb, frost, ember cracks), drawn white, then tinted: [image, units].
   static Object[] skinTile(String kind, int color) {
      return SKIN_TILES.computeIfAbsent(kind + color, key -> {
         int[] dims = switch (kind) {
            case "scales" -> new int[]{128, 128, 22};
            case "honeycomb" -> new int[]{52, 90, 15};
            case "frost" -> new int[]{160, 160, 64};
            default -> new int[]{256, 256, 120};
         };
         int w = dims[0], h = dims[1];
         BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
         Graphics2D t = XrayCanvas.start(img);
         Rng rnd = new Rng(5);
         t.setColor(WHITE);
         List<Runnable> draws = new ArrayList<>();
         if ("scales".equals(kind)) {   // overlapping rows of U-shaped scales, each with a small inner arc
            draws.add(() -> {
               for (int r = 0; r < 8; r++) {
                  for (int col = 0; col < 4; col++) {
                     double x = col * 32 + (r % 2) * 16, y = r * 16;
                     Path2D a = new Path2D.Double();
                     arc(a, x, y, 16, 0.08, Math.PI - 0.08, true);
                     XrayCanvas.alpha(t, 1);
                     stroke(t, WHITE, 2.6, a);
                     Path2D b = new Path2D.Double();
                     arc(b, x, y + 2, 9, 0.6, Math.PI - 0.6, true);
                     XrayCanvas.alpha(t, 0.4);
                     stroke(t, WHITE, 1.4, b);
                  }
               }
            });
         } else if ("honeycomb".equals(kind)) {
            draws.add(() -> {
               for (double[] cc : new double[][]{{0, 0}, {26, 45}}) {
                  Path2D a = new Path2D.Double();
                  double[][] pts = {{0, -30}, {26, -15}, {26, 15}, {0, 30}, {-26, 15}, {-26, -15}};
                  for (int i = 0; i < pts.length; i++) {
                     if (i == 0) {
                        a.moveTo(cc[0] + pts[i][0], cc[1] + pts[i][1]);
                     } else {
                        a.lineTo(cc[0] + pts[i][0], cc[1] + pts[i][1]);
                     }
                  }

                  a.closePath();
                  stroke(t, WHITE, 2, a);
               }
            });
         } else if ("frost".equals(kind)) {
            double[][] flakes = new double[7][];
            for (int i = 0; i < 7; i++) {
               flakes[i] = new double[]{rnd.next() * w, rnd.next() * h, 5 + rnd.next() * 9, rnd.next() * Math.PI};
            }

            double[][] dots = new double[22][];
            for (int i = 0; i < 22; i++) {
               dots[i] = new double[]{rnd.next() * w, rnd.next() * h, 0.6 + rnd.next() * 1.2};
            }

            draws.add(() -> {
               for (double[] f : flakes) {
                  for (int i = 0; i < 6; i++) {
                     double a = f[3] + i * Math.PI / 3, ex = f[0] + Math.cos(a) * f[2], ey = f[1] + Math.sin(a) * f[2];
                     Path2D p = new Path2D.Double();
                     p.moveTo(f[0], f[1]);
                     p.lineTo(ex, ey);
                     for (int sg = -1; sg <= 1; sg += 2) {
                        double mx = f[0] + Math.cos(a) * f[2] * 0.6, my = f[1] + Math.sin(a) * f[2] * 0.6;
                        p.moveTo(mx, my);
                        p.lineTo(mx + Math.cos(a + sg * 0.8) * f[2] * 0.35, my + Math.sin(a + sg * 0.8) * f[2] * 0.35);
                     }

                     stroke(t, WHITE, 1.3, p);
                  }
               }

               for (double[] d : dots) {
                  t.fill(new Ellipse2D.Double(d[0] - d[2], d[1] - d[2], d[2] * 2, d[2] * 2));
               }
            });
         } else {   // embers: glowing jagged cracks that branch
            List<double[][]> cracks = new ArrayList<>();
            for (int i = 0; i < 7; i++) {
               double x = rnd.next() * w, y = rnd.next() * h, a = rnd.next() * Math.PI * 2;
               List<double[]> pts = new ArrayList<>();
               pts.add(new double[]{x, y});
               for (int k = 0; k < 9; k++) {
                  a += (rnd.next() - 0.5) * 1.3;
                  x += Math.cos(a) * (8 + rnd.next() * 12);
                  y += Math.sin(a) * (8 + rnd.next() * 12);
                  pts.add(new double[]{x, y});
                  if (rnd.next() < 0.25) {
                     cracks.add(new double[][]{{x, y}, {x + Math.cos(a + 1) * 14, y + Math.sin(a + 1) * 14}});
                  }
               }

               cracks.add(pts.toArray(new double[0][]));
            }

            draws.add(() -> {
               for (double[] wa : new double[][]{{6, 0.3}, {1.8, 1}}) {
                  XrayCanvas.alpha(t, wa[1]);
                  for (double[][] pts : cracks) {
                     Path2D p = new Path2D.Double();
                     for (int i = 0; i < pts.length; i++) {
                        if (i == 0) {
                           p.moveTo(pts[i][0], pts[i][1]);
                        } else {
                           p.lineTo(pts[i][0], pts[i][1]);
                        }
                     }

                     stroke(t, WHITE, wa[0], p);
                  }
               }
            });
         }

         for (int ox = -w; ox <= w; ox += w) {
            for (int oy = -h; oy <= h; oy += h) {
               AffineTransform saved = t.getTransform();
               t.translate(ox, oy);
               for (Runnable d : draws) {
                  d.run();
               }

               t.setTransform(saved);
            }
         }

         t.setComposite(AlphaComposite.SrcIn);
         t.setColor(rgb(color));
         t.fillRect(0, 0, w, h);
         t.dispose();
         return new Object[]{img, (double)dims[2]};
      });
   }

   static void curve(Path2D p, double[] c1, double[] c2, double[] e) {
      p.curveTo(c1[0], c1[1], c2[0], c2[1], e[0], e[1]);
   }

   /// Demon womb crest: a heart sigil glowing over the uterus, upright on screen, brighter while she is being filled.
   static void drawCrest(XraySim sim) {
      if (sim.sp.crest() < 0) {
         return;
      }

      XrayCfg.Girl g = sim.cfg.girl;
      Uterus u = sim.uu;
      int col = mix(g.glowDeep, sim.sp.crest(), 0.6);
      double size = u.wid * 0.6;
      double[] exy = sim.cam.toLocal(1, 0), dxy = sim.cam.toLocal(0, 1);
      double cx = u.ox + u.ax * u.len * 0.5, cy = u.oy + u.ay * u.len * 0.5;
      java.util.function.BiFunction<Double, Double, double[]> pt = (x, y) -> new double[]{cx + (exy[0] * x + dxy[0] * y) * size, cy + (exy[1] * x + dxy[1] * y) * size};
      Path2D p = new Path2D.Double();
      for (double[] hk : new double[][]{{1, 0}, {0.42, 0.04}}) {
         double kk = hk[0], oy = hk[1];
         java.util.function.BiFunction<Double, Double, double[]> h = (x, y) -> pt.apply(x * kk, y * kk + oy);
         double[] a = h.apply(0.0, 0.42);
         p.moveTo(a[0], a[1]);
         curve(p, h.apply(-0.62, 0.02), h.apply(-0.42, -0.5), h.apply(0.0, -0.2));
         curve(p, h.apply(0.42, -0.5), h.apply(0.62, 0.02), h.apply(0.0, 0.42));
      }

      for (int sg = -1; sg <= 1; sg += 2) {
         double[] a = pt.apply(sg * 0.5, -0.08);
         p.moveTo(a[0], a[1]);
         curve(p, pt.apply(sg * 0.9, -0.45), pt.apply(sg * 1.28, -0.1), pt.apply(sg * 1.04, 0.14));
         a = pt.apply(sg * 0.46, 0.14);
         p.moveTo(a[0], a[1]);
         curve(p, pt.apply(sg * 0.85, 0.16), pt.apply(sg * 1.05, 0.42), pt.apply(sg * 0.78, 0.52));
      }

      double[] a = pt.apply(0.0, 0.42);
      p.moveTo(a[0], a[1]);
      a = pt.apply(0.0, 0.68);
      p.lineTo(a[0], a[1]);
      p.moveTo(a[0], a[1]);
      for (double[] xy : new double[][]{{0.07, 0.78}, {0, 0.88}, {-0.07, 0.78}}) {
         double[] b = pt.apply(xy[0], xy[1]);
         p.lineTo(b[0], b[1]);
      }

      p.closePath();
      a = pt.apply(-0.2, -0.44);
      p.moveTo(a[0], a[1]);
      double[] c1 = pt.apply(0.0, -0.66), c2 = pt.apply(0.2, -0.44);
      p.quadTo(c1[0], c1[1], c2[0], c2[1]);
      double b = clamp(0.45 + 0.12 * Math.sin(sim.t * 2.4) + 0.45 * sim.throbAmt + 0.6 * sim.uFill, 0, 1);
      Layer f = sim.fx();
      stroke(f.g, rgb(col), 3.6, p);
      sim.composite(f, 2.2, 0.7 * b, Mode.SCREEN);
      XrayCanvas.alpha(sim.ctx, 0.35 + 0.65 * b);
      stroke(sim.ctx, rgb(mix(col, 0xffffff, 0.25 + 0.4 * b)), 1.1, p);
      XrayCanvas.alpha(sim.ctx, 1);
   }

   /// The load in her canal: it coats the channel white from the deep end down, in strands that run ahead of each other
   /// and hang at their fronts; round the shaft it can only show along the walls. seep 1 = the first strand is at her
   /// opening.
   static void drawSeep(XraySim sim) {
      if (sim.seep <= 0) {
         return;
      }

      XrayCfg.Cum k = sim.cfg.cum;
      CPath path = sim.line;
      Canal canal = sim.canals[sim.hole];
      double e = path.entranceS, tip = sim.tipS();
      double top = path.endS - 1;
      if (sim.hole != VAG) {   // no end to run down from: as deep as he has been, a little past it
         int deepest = 0;
         for (int i = 0; i < canal.open.length; i++) {
            if (canal.open[i] > 0) {
               deepest = i;
            }
         }

         top = Math.min(path.endS - 1, e + deepest * STEP + 18);
      }

      double topS = top;
      DoubleUnaryOperator w = s -> canal.wAt(path, s);
      Layer l = sim.layer("seep");
      double[] strands = {-1, -0.66, -0.33, 0, 0.33, 0.66, 1};
      double[] pace = {1, 0.8, 0.9, 0.72, 0.86, 0.76, 0.94};
      for (Object[] paint : new Object[][]{{k.line, 0.5}, {k.shade, 0.15}, {k.fill, -0.15}}) {
         double grow = (double)paint[1];
         Color colour = rgb((int)paint[0]);
         for (int n = 0; n < strands.length; n++) {
            double u = strands[n];
            int nn = n;
            double front = topS - (topS - e) * Math.min(1, sim.seep * pace[n]);
            boolean edge = Math.abs(u) == 1;
            double from = edge ? front : Math.max(front, tip + 3);   // the middle strands stop at his tip
            if (from >= topS) {
               continue;
            }

            DoubleUnaryOperator r = s -> {
               double hang = Math.max(0, 1 - (s - front) / 18);   // fuller at the running front
               double wave = Math.sin(s * 0.19 + nn * 1.7) * Math.sin(s * 0.06 + nn * 2.9);
               return Math.max(0.5, w.applyAsDouble(s) * (edge ? 0.2 : 0.3)) * (1 + 0.28 * wave) + hang * 0.9 + grow;
            };
            sim.fill(l.g, colour, sim.stamp(path, from, topS, r, s -> u * Math.max(0, w.applyAsDouble(s) - r.applyAsDouble(s) * 0.55)));
         }
      }

      sim.composite(l, 0.35, 1);
   }

   /// The walls where they hug the shaft: a flushed rim plus a wet line, and a faint veil of her flesh over the part of
   /// him that is inside her.
   static void drawWalls(XraySim sim, double tip) {
      XrayCfg.Girl g = sim.cfg.girl;
      int[] p = sim.palette();
      CPath path = sim.line;
      Canal canal = sim.canals[sim.hole];
      double s0 = path.entranceS - 24, s1 = Math.min(tip, path.endS);
      if (s1 <= path.entranceS + 2) {
         return;
      }

      DoubleUnaryOperator w = s -> canal.wAt(path, s);
      int lit = sim.litSide(path.at((path.entranceS + s1) / 2));
      Layer l = sim.layer("veil");
      sim.fill(l.g, rgb(p[0]), sim.stamp(path, s0, s1, w));
      sim.composite(l, 1.5, 0.22 * (1 - 0.6 * g.jelly));   // see-through gel shows him more clearly
      Layer f = sim.fx();
      for (int sg = -1; sg <= 1; sg += 2) {
         int side = sg;
         stroke(f.g, rgba(p[1], 0.85), 2, sim.offsetLine(path, s0, s1, s -> side * (w.applyAsDouble(s) + 0.6)));
      }

      stroke(f.g, white(0.7 * g.wetness), 0.8, sim.offsetLine(path, path.entranceS, s1 - 2, s -> lit * (w.applyAsDouble(s) - 0.4)));
      sim.done(f, 0.8);
   }
}
