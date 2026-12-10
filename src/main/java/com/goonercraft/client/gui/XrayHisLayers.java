package com.goonercraft.client.gui;

import static com.goonercraft.client.gui.XraySim.*;
import com.goonercraft.client.gui.XrayCanvas.Layer;
import com.goonercraft.client.gui.XrayCanvas.Mode;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/// CLIENT: the x-ray simulator's layers of him: the shaft with its veins and the condom (sheath, reservoir and its
/// shape). `sim` holds the state.
final class XrayHisLayers {
   private XrayHisLayers() {
   }

   /// The shaft: a soft-shaded tube with a distinct glans (redder toward its raised corona, the groove behind it, the
   /// meatus, a seam down the underside), raised veins, and a wet sheen.
   static void drawShaft(XraySim sim, double tip, double r0) {
      XrayCfg.Male m = sim.cfg.male;
      if (m.rod) {
         drawRod(sim, tip, r0);
         return;
      }

      XrayCfg.Girl g = sim.cfg.girl;
      CPath path = sim.line;
      double gl = m.glansLength, s0 = tip - m.length - 10, cor = tip - gl;
      DoubleUnaryOperator r = s -> sim.prof(tip - s, r0, gl);
      int lit = sim.litSide(path.at(cor));
      Discs clip = new Discs();
      for (double s = s0; s <= tip; s += 1.5) {
         double rr = r.applyAsDouble(s);
         if (rr <= 0.05) {
            continue;
         }

         Q q = path.at(s);
         clip.add(q.x(), q.y(), rr);
      }

      sim.fill(sim.ctx, rgb(m.dark), clip);
      Layer l = sim.layer("shaft");
      sim.fill(l.g, rgb(m.shade), sim.stamp(path, s0, tip, s -> r.applyAsDouble(s) * 0.86, s -> lit * r.applyAsDouble(s) * 0.1));
      sim.fill(l.g, rgb(m.skin), sim.stamp(path, s0, tip, s -> r.applyAsDouble(s) * 0.62, s -> lit * r.applyAsDouble(s) * 0.24));
      sim.fill(l.g, rgb(mix(m.skin, 0xffffff, 0.5)), sim.stamp(path, s0, tip, s -> r.applyAsDouble(s) * 0.28, s -> lit * r.applyAsDouble(s) * 0.44));
      sim.fill(l.g, rgba(m.glans, 0.85), sim.stamp(path, cor + 2, tip, s -> r.applyAsDouble(s) * 0.82, s -> lit * r.applyAsDouble(s) * 0.08));
      sim.compositeClipped(l, 2.4, 1, clip);
      l = sim.layer("glans");
      sim.fill(l.g, rgb(mix(m.glans, m.dark, 0.4)), sim.stamp(path, cor + 1, tip - gl * 0.5, s -> r.applyAsDouble(s) * 0.95, s -> -lit * r.applyAsDouble(s) * 0.05));
      sim.fill(l.g, rgb(mix(m.glans, 0xffffff, 0.45)), sim.stamp(path, tip - gl * 0.72, tip - gl * 0.15, s -> r.applyAsDouble(s) * 0.3, s -> lit * r.applyAsDouble(s) * 0.4));
      sim.compositeClipped(l, 2.2, 0.55, clip);
      drawVeins(sim, path, tip, r0, lit, clip);
      // corona: the rim stands proud of the shaft, with a groove just behind it
      Q cq = path.at(cor);
      double rc = r0 * 1.06;
      java.util.function.BiFunction<Double, Double, Path2D> ring = (d, bow) -> {
         Path2D p = new Path2D.Double();
         p.moveTo(cq.x() + cq.nx() * rc + cq.tx() * d, cq.y() + cq.ny() * rc + cq.ty() * d);
         p.quadTo(cq.x() - cq.tx() * (bow - d), cq.y() - cq.ty() * (bow - d), cq.x() - cq.nx() * rc + cq.tx() * d, cq.y() - cq.ny() * rc + cq.ty() * d);
         return p;
      };
      Layer f = sim.fx();
      stroke(f.g, rgba(m.dark, 0.6), 2.8, ring.apply(-3.2, 6.0));
      sim.done(f, 1);
      f = sim.fx();
      stroke(f.g, rgba(mix(m.dark, 0x5a2a35, 0.35), 0.75), 1.1, ring.apply(0.0, 6.0));
      stroke(f.g, white(0.6), 0.9, ring.apply(1.5, 5.0));
      // the seam down the underside running into the frenulum
      stroke(f.g, rgba(m.dark, 0.32), 0.8, sim.offsetLine(path, s0 + 20, cor - 3, s -> -lit * r0 * 0.3 + Math.sin(s * 0.11) * 0.4));
      stroke(f.g, rgba(m.dark, 0.5), 1, sim.offsetLine(path, cor - 2, cor + gl * 0.32, s -> -lit * r0 * (0.3 - 0.25 * smooth((s - cor) / (gl * 0.32)))));
      // the meatus: a short slit at the very tip, with a lit lip beside it
      stroke(f.g, rgba(mix(m.glans, 0x4a1424, 0.65), 0.85), 1.1, sim.offsetLine(path, tip - gl * 0.24, tip - 0.6, s -> 0));
      stroke(f.g, white(0.45), 0.5, sim.offsetLine(path, tip - gl * 0.22, tip - 1, s -> lit * 0.9));
      sim.done(f, 0.5);
      // wet sheen: soft glow streak, crisp core, a few glints
      f = sim.fx();
      stroke(f.g, white(0.55 + 0.35 * g.wetness), 2.6, sim.offsetLine(path, s0 + 16, tip - 6, s -> lit * r.applyAsDouble(s) * 0.58));
      sim.done(f, 1);
      stroke(sim.ctx, white(0.9), 0.8, sim.offsetLine(path, s0 + 26, cor - 10, s -> lit * r.applyAsDouble(s) * 0.58));
      for (double k : new double[]{0.25, 0.5, 0.72}) {
         Q q = path.at(tip - gl * k);
         Path2D p = new Path2D.Double();
         circle(p, q.x() + q.nx() * lit * r0 * 0.5, q.y() + q.ny() * lit * r0 * 0.5, 0.9);
         fill(sim.ctx, white(0.9), p);
      }

      f = sim.fx();
      stroke(f.g, white(0.35), 0.9, sim.offsetLine(path, s0, tip - 2, s -> -lit * (r.applyAsDouble(s) - 0.8)));
      sim.done(f, 0.5);
   }

   /// A blaze rod ([XrayCfg#applyRod]): a straight golden rod with a blunt end, darker bands across it like the item's
   /// pixel segments, lit along one side, and a hot glow round it.
   static void drawRod(XraySim sim, double tip, double r0) {
      XrayCfg.Male m = sim.cfg.male;
      CPath path = sim.line;
      double s0 = tip - m.length - 10;
      DoubleUnaryOperator r = s -> sim.prof(tip - s, r0, m.glansLength);
      int lit = sim.litSide(path.at(tip - 20));
      Discs clip = new Discs();
      for (double s = s0; s <= tip; s += 1.5) {
         double rr = r.applyAsDouble(s);
         if (rr <= 0.05) {
            continue;
         }

         Q q = path.at(s);
         clip.add(q.x(), q.y(), rr);
      }

      // the heat round it first, then the rod over it
      Layer f = sim.fx();
      stroke(f.g, rgba(0xff8a1a, 0.35), r0 * 2.9, sim.offsetLine(path, s0 + 4, tip - 1, s -> 0));
      sim.done(f, 1);
      sim.fill(sim.ctx, rgb(m.dark), clip);
      Layer l = sim.layer("shaft");
      sim.fill(l.g, rgb(m.shade), sim.stamp(path, s0, tip, s -> r.applyAsDouble(s) * 0.88, s -> lit * r.applyAsDouble(s) * 0.08));
      sim.fill(l.g, rgb(m.skin), sim.stamp(path, s0, tip, s -> r.applyAsDouble(s) * 0.6, s -> lit * r.applyAsDouble(s) * 0.22));
      sim.fill(l.g, rgb(m.glans), sim.stamp(path, s0, tip, s -> r.applyAsDouble(s) * 0.22, s -> lit * r.applyAsDouble(s) * 0.45));
      for (double s = tip - 14; s > s0 + 6; s -= 18) {   // the bands
         sim.fill(l.g, rgba(m.vein, 0.75), sim.stamp(path, s - 2.6, s + 2.6, s_ -> r.applyAsDouble(s_) * 0.97, s_ -> 0));
         sim.fill(l.g, rgba(m.dark, 0.55), sim.stamp(path, s - 1.0, s + 1.0, s_ -> r.applyAsDouble(s_) * 0.97, s_ -> 0));
      }

      sim.compositeClipped(l, 1.2, 1, clip);
      // a crisp edge along its lit side, and the blunt end catching the light
      f = sim.fx();
      stroke(f.g, white(0.7), 1.0, sim.offsetLine(path, s0 + 8, tip - 3, s -> lit * r.applyAsDouble(s) * 0.62));
      stroke(f.g, rgba(m.dark, 0.6), 1.2, sim.offsetLine(path, s0, tip - 2, s -> -lit * (r.applyAsDouble(s) - 0.9)));
      sim.done(f, 0.6);
   }

   /// Raised veins: each with a shadow under it and the light along its top, tapering out at both ends.
   static void drawVeins(XraySim sim, CPath path, double tip, double r, int lit, Discs clip) {
      XrayCfg.Male m = sim.cfg.male;
      double k = m.veins;
      if (k <= 0) {
         return;
      }

      double s1 = tip - m.glansLength - 7, span = m.length - m.glansLength - 12;
      Object[][] passes = {{m.dark, 0.6, -0.8, 1.0, 0.5}, {m.vein, 0.0, 0.0, 0.6, 0.8}, {0xffffff, -0.6, 0.45, 0.5, 0.4}};
      for (Object[] pass : passes) {
         double grow = (double)pass[1], shift = (double)pass[2];
         Layer l = sim.layer("veins");
         Discs p = new Discs();
         for (double[] v : VEINS) {
            for (double f = v[0]; f <= v[1]; f += 0.004) {
               double kk = (f - v[0]) / (v[1] - v[0]), taper = Math.sqrt(Math.sin(Math.PI * kk)), rr = (v[7] * 0.5 + grow) * k * taper;
               if (rr <= 0.05) {
                  continue;
               }

               double s = s1 - f * span;
               Q q = path.at(s);
               double u = (lerp(v[2], v[3], kk) * r + v[4] * r * Math.sin(v[5] * s + v[6])) * lit + shift * lit * k;
               p.add(q.x() + q.nx() * u, q.y() + q.ny() * u, rr);
            }
         }

         sim.fill(l.g, rgb((int)pass[0]), p);
         sim.compositeClipped(l, (double)pass[3], (double)pass[4], clip);
      }
   }

   static Path2D disc(double x, double y, double r) {
      Path2D p = new Path2D.Double();
      circle(p, x, y, Math.max(0.3, r));
      return p;
   }

   /// The condom: a thin latex skin over the shaft with a rolled ring at its base and a reservoir tip. Latex reads by its
   /// outline, its tint and glossy streaks; the cum is drawn first so the latex tints it.
   static void drawCondom(XraySim sim, double tip, double r0) {
      XrayCfg.Condom c = sim.cfg.condom;
      XrayCfg.Cum k = sim.cfg.cum;
      XrayCfg.Male m = sim.cfg.male;
      CPath path = sim.line;
      double gl = m.glansLength, base = tip - m.length * 0.86;
      DoubleUnaryOperator r = s -> sim.prof(tip - s, r0, gl) + 1.3;
      int lit = sim.litSide(path.at(tip - gl));
      ResShape sh = resShape(sim, tip);
      double bx = sh.bx(), by = sh.by(), rb = sh.rb(), rn = sh.rn(), mx = sh.mx(), my = sh.my();
      Q q = sh.q();
      java.util.function.BiFunction<Double, Double, Discs> res = (gg, from) -> {
         Discs p = new Discs();
         for (int i = (int)Math.floor(from * sh.discs().size()); i < sh.discs().size(); i++) {
            double[] d = sh.discs().get(i);
            if (d[2] + gg > 0.05) {
               p.add(d[0], d[1], d[2] + gg);
            }
         }

         return p;
      };
      boolean torn = "torn".equals(sim.variant) && sim.popped;
      java.util.function.DoubleFunction<Discs> film = gg -> {
         if (torn) {
            return sim.stamp(path, base, tip - gl * 0.35, s -> r.applyAsDouble(s) + gg);
         }

         return sim.stamp(path, base, tip, s -> r.applyAsDouble(s) + gg).plus(res.apply(gg, 0.0));
      };
      double[] lxy = sim.cam.toLocal(LIGHT_X, LIGHT_Y), dxy = sim.cam.toLocal(0, 1);
      double lx = lxy[0], ly = lxy[1], dx = dxy[0], dy = dxy[1];
      Graphics2D ctx = sim.ctx;
      boolean gone = sim.latexEffect != null && sim.latexDestroying;
      double fill = sim.reservoir() ? sim.condomFill : 0;
      if (fill > 0.01 && !gone) {
         // cum pooled in the blob, sitting toward the bottom so a little air stays on top, and some in the neck
         double rc = Math.max(0.6, rb - 1.2), sag = (rb - rc) * 0.7, cx = bx + dx * sag, cy = by + dy * sag, f = Math.min(1, fill * 2);
         sim.fill(ctx, rgb(k.line), res.apply(-1.2 - (1 - f) * rn, 0.25));
         fill(ctx, rgb(k.line), disc(cx, cy, rc + 0.5));
         sim.fill(ctx, rgb(k.shade), res.apply(-1.7 - (1 - f) * rn, 0.25));
         fill(ctx, rgb(k.shade), disc(cx, cy, rc));
         fill(ctx, rgb(k.fill), disc(cx + lx * rc * 0.22, cy + ly * rc * 0.22, rc * 0.7));
         // too much for the tip: it is squeezed back down around the glans, under the latex
         double of = clamp((fill - 0.6) / 0.55, 0, 1);
         if (of > 0) {
            for (Object[] cw : new Object[][]{{k.line, 2.2}, {k.fill, 1.4}}) {
               for (int sg = -1; sg <= 1; sg += 2) {
                  int side = sg;
                  stroke(ctx, rgb((int)cw[0]), (double)cw[1] * of, sim.offsetLine(path, tip - (gl + 26) * of, tip - 1.5, s -> side * (r.applyAsDouble(s) - 1)));
               }
            }
         }
      }

      if (sim.jet > 0 && !gone) {   // the spurt shooting into the tip
         Path2D p = new Path2D.Double();
         p.moveTo(q.x(), q.y());
         p.quadTo(mx, my, bx, by);
         stroke(ctx, rgb(k.fill), 2.6 * sim.jet / 0.18, p);
      }

      // the latex ends at the ring: its rounded end must not tint the shaft below it
      java.util.function.Consumer<Graphics2D> belowRing = l -> {
         Q e = path.at(base);
         double ww = 90;
         Path2D p = new Path2D.Double();
         p.moveTo(e.x() + e.nx() * ww, e.y() + e.ny() * ww);
         p.lineTo(e.x() - e.nx() * ww, e.y() - e.ny() * ww);
         p.lineTo(e.x() - e.nx() * ww - e.tx() * ww, e.y() - e.ny() * ww - e.ty() * ww);
         p.lineTo(e.x() + e.nx() * ww - e.tx() * ww, e.y() + e.ny() * ww - e.ty() * ww);
         p.closePath();
         XrayCanvas.op(l, AlphaComposite.DST_OUT);
         fill(l, Color.BLACK, p);
         XrayCanvas.op(l, AlphaComposite.SRC_OVER);
      };
      if (sim.latexEffect != null) {
         // burning up / freezing, or a fire / ice condom: the effect draws the latex from its mask (grey shading)
         Layer mask = sim.layer("latexMask");
         sim.fill(mask.g, rgb(0xd8d8d8), film.apply(0));
         XrayCanvas.op(mask.g, AlphaComposite.SRC_ATOP);
         sim.fill(mask.g, rgb(0x8c8c8c), sim.stamp(path, base, tip, s -> r.applyAsDouble(s) * 0.62, s -> -lit * r.applyAsDouble(s) * 0.5));
         XrayCanvas.op(mask.g, AlphaComposite.SRC_OVER);
         belowRing.accept(mask.g);
         int[] out = new int[mask.px.length];
         if (sim.latexDestroying) {
            sim.latexEffect.draw(mask.px, sim.cv.w, sim.cv.h, sim.latexTint, sim.latexSeconds, out);
         } else {
            sim.latexEffect.ambient(mask.px, sim.cv.w, sim.cv.h, sim.latexTint, sim.latexSeconds, out);
         }

         XrayCanvas.blend(out, sim.cv.main.px, 1.0F, Mode.NORMAL);
         if (gone) {
            return;
         }
      } else {
         // tinted film, darker on the shadow side
         Layer cl = sim.layer("condom");
         sim.fill(cl.g, rgb(c.color), film.apply(0));
         XrayCanvas.op(cl.g, AlphaComposite.SRC_ATOP);
         if (c.rainbow) {   // the flag's six stripes running along it, side by side across the film
            int[] stripes = com.goonercraft.item.CondomItem.STRIPES;
            for (int j = 0; j < stripes.length; j++) {
               double at = -1.0 + (2.0 * j + 1.0) / stripes.length;
               sim.fill(cl.g, rgb(stripes[j]), sim.stamp(path, base - 2, tip + 4, s -> (r.applyAsDouble(s) + 1.5) / stripes.length * 1.15,
                  s -> at * (r.applyAsDouble(s) + 1.5)));
            }
         }

         sim.fill(cl.g, rgb(mix(c.color, c.line, 0.6)), sim.stamp(path, base, tip, s -> r.applyAsDouble(s) * 0.62, s -> -lit * r.applyAsDouble(s) * 0.5));
         if (!torn) {
            fill(cl.g, rgb(mix(c.color, c.line, 0.6)), disc(bx - lx * rb * 0.45, by - ly * rb * 0.45, rb * 0.75));
         }

         XrayCanvas.op(cl.g, AlphaComposite.SRC_OVER);
         belowRing.accept(cl.g);
         if (c.tint > 0) {
            sim.composite(cl, 0.3, c.tint, Mode.COLOR);
         }

         sim.composite(cl, 0.3, c.alpha);
      }

      // outline: the film seen edge-on, a band just inside the silhouette
      Layer ce = sim.layer("condomEdge");
      sim.fill(ce.g, rgb(c.line), film.apply(0));
      XrayCanvas.op(ce.g, AlphaComposite.DST_OUT);
      sim.fill(ce.g, WHITE, film.apply(-1.2));
      XrayCanvas.op(ce.g, AlphaComposite.SRC_OVER);
      belowRing.accept(ce.g);
      sim.composite(ce, 0.35, clamp(c.alpha * 1.5 + 0.35, 0, 1));
      if (torn) {
         Q e = path.at(tip - gl * 0.35);
         double spread = 1 + 1.5 * sim.popT / 0.5;
         for (double[] sl : new double[][]{{1, 5}, {0.35, 7}, {-0.3, 6}, {-1, 5}}) {
            double rr = r.applyAsDouble(tip - gl * 0.35) * sl[0], x0 = e.x() + e.nx() * rr, y0 = e.y() + e.ny() * rr;
            Path2D p = new Path2D.Double();
            p.moveTo(x0, y0);
            p.lineTo(x0 + e.tx() * sl[1] + e.nx() * sl[0] * spread * 2.2, y0 + e.ty() * sl[1] + e.ny() * sl[0] * spread * 2.2);
            stroke(ctx, rgba(c.line, 0.9), 1.2, p);
         }
      }

      // latex bunched up near the root, and the rolled rim
      for (int i = 0; i < 4; i++) {
         double s = base + 4 + i * 5.5, rr = r.applyAsDouble(s) * (i % 2 == 1 ? 0.9 : 0.6), skk = i % 2 == 1 ? 1.6 : -1.2;
         Q p = path.at(s);
         Path2D pp = new Path2D.Double();
         pp.moveTo(p.x() - p.nx() * rr, p.y() - p.ny() * rr);
         pp.quadTo(p.x() + p.tx() * skk, p.y() + p.ty() * skk, p.x() + p.nx() * rr * 0.4 + p.tx() * skk * 0.5, p.y() + p.ny() * rr * 0.4 + p.ty() * skk * 0.5);
         stroke(ctx, rgba(c.line, 0.5), 0.6, pp);
      }

      Q p0 = path.at(base);
      double rr0 = r.applyAsDouble(base) + 0.9;
      for (Object[] ring : new Object[][]{{rgb(mix(c.line, 0, 0.25)), 4.8, 0.0}, {rgb(mix(c.color, c.line, 0.4)), 3.4, 0.0}, {white(0.75), 0.7, -0.6}}) {
         double o = (double)ring[2];
         Path2D pp = new Path2D.Double();
         pp.moveTo(p0.x() + p0.nx() * rr0 + p0.tx() * o, p0.y() + p0.ny() * rr0 + p0.ty() * o);
         pp.lineTo(p0.x() - p0.nx() * rr0 + p0.tx() * o, p0.y() - p0.ny() * rr0 + p0.ty() * o);
         stroke(ctx, (Color)ring[0], (double)ring[1], pp);
      }

      // gloss: a soft main highlight with a crisp core, a thin second one, a reflected rim on the shadow side, glints
      Layer f = sim.fx();
      stroke(f.g, white(0.7), 2, sim.offsetLine(path, base + 8, tip - gl * 0.4, s -> lit * r.applyAsDouble(s) * 0.6));
      sim.done(f, 0.7);
      stroke(ctx, white(0.9), 0.8, sim.offsetLine(path, base + 14, tip - gl * 0.5, s -> lit * r.applyAsDouble(s) * 0.6));
      stroke(ctx, white(0.5), 0.6, sim.offsetLine(path, base + 18, tip - gl - 4, s -> lit * r.applyAsDouble(s) * 0.84));
      stroke(ctx, white(0.3), 0.7, sim.offsetLine(path, base + 4, tip - 3, s -> -lit * (r.applyAsDouble(s) - 1)));
      Q gq = path.at(tip - gl * 0.5);
      double ga = Math.atan2(gq.ty(), gq.tx());
      fill(ctx, white(0.9), ellipse(gq.x() + gq.nx() * lit * r0 * 0.5, gq.y() + gq.ny() * lit * r0 * 0.5, gl * 0.22, 1, ga));
      double ra = Math.atan2(ly, lx);
      fill(ctx, white(0.9), ellipse(bx + lx * rb * 0.45, by + ly * rb * 0.45, Math.max(0.6, rb * 0.3), Math.max(0.4, rb * 0.15), ra + Math.PI / 2));
      fill(ctx, white(0.9), disc(bx + lx * rb * 0.1 - ly * rb * 0.35, by + ly * rb * 0.1 + lx * rb * 0.35, Math.max(0.35, rb * 0.07)));
      Path2D a = new Path2D.Double();
      arc(a, bx, by, Math.max(0.5, rb - 1.4), ra + Math.PI * 0.75, ra + Math.PI * 1.25, true);
      stroke(ctx, white(0.35), 0.7, a);
   }

   static ResShape resShape(XraySim sim, double tip) {
      CPath path = sim.line;
      Q q = path.at(tip);
      double rb = sim.resRadius(), rn = sim.resNeck();
      List<double[]> discs = new ArrayList<>();
      if (sim.hole == ANAL && sim.resLong > 0.5) {
         double[] l = sim.resLongShape();
         double hl = l[0], rl = l[1], sc = tip + rn * 0.5 + hl;
         for (double s = tip; s < sc - hl * 0.6; s += 1) {
            Q p = path.at(s);
            discs.add(new double[]{p.x(), p.y(), rn});
         }

         for (double s = sc - hl; s <= sc + hl; s += 0.7) {
            Q p = path.at(s);
            double k = (s - sc) / hl;
            discs.add(new double[]{p.x(), p.y(), Math.max(rn * 0.8, rl * Math.sqrt(Math.max(0, 1 - k * k)))});
         }

         Q c = path.at(sc);
         return new ResShape(discs, c.x(), c.y(), rl, rn, q.x() + q.tx() * hl, q.y() + q.ty() * hl, q);
      }

      Q e = path.at(path.entranceS);
      double sh = sim.recoil * sim.resU;   // up in her womb it rides her recoil
      double[] b = sim.res != null ? sim.res : new double[]{q.x() + q.tx() * (1.2 + rb * 0.9), q.y() + q.ty() * (1.2 + rb * 0.9)};
      double bx = b[0] + e.tx() * sh, by = b[1] + e.ty() * sh;
      double dist = Math.hypot(bx - q.x(), by - q.y()), mx = q.x() + q.tx() * dist * 0.55, my = q.y() + q.ty() * dist * 0.55;
      double u0 = Math.max(0, 1 - 1.6 * rb / Math.max(dist, 1e-3));
      int n = Math.max(16, (int)Math.ceil(dist / 1.2));
      for (int i = 0; i <= n; i++) {
         double u = (double)i / n, w = 1 - u;
         discs.add(new double[]{w * w * q.x() + 2 * w * u * mx + u * u * bx, w * w * q.y() + 2 * w * u * my + u * u * by, lerp(rn, rb, smooth((u - u0) / (1 - u0)))});
      }

      return new ResShape(discs, bx, by, rb, rn, mx, my, q);
   }
}
