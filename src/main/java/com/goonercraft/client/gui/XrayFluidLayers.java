package com.goonercraft.client.gui;

import static com.goonercraft.client.gui.XraySim.*;
import com.goonercraft.client.gui.XrayCanvas.Layer;
import com.goonercraft.client.gui.XrayCanvas.Mode;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// CLIENT: the x-ray simulator's fluid and effect layers: cum (coat blobs, particles, drops), bubbles, sparks and the
/// burst effects. `sim` holds the state (particles are stepped in [XraySim]).
final class XrayFluidLayers {
   private XrayFluidLayers() {
   }

   /// Speed lines beside the shaft low in the canal, impact flashes at the deep end and where the bodies meet.
   static void drawFx(XraySim sim, double tip, double r) {
      CPath path = sim.line;
      double speed = Math.abs(sim.vel);
      Layer f = sim.fx();
      if (sim.cfg.fx.motionLines > 0 && speed > 0.6) {
         double a = clamp((speed - 0.6) / 3, 0, 0.45), len = clamp(speed * 9, 8, 34), dir = sim.vel > 0 ? 1 : -1;
         for (int i = 0; i < 3; i++) {
            for (int sg = -1; sg <= 1; sg += 2) {
               Q q = path.at(path.entranceS + 16 + i * 16);
               double off = r + 10 + i * 5, x = q.x() + q.nx() * sg * off, y = q.y() + q.ny() * sg * off;
               Path2D p = new Path2D.Double();
               p.moveTo(x, y);
               p.lineTo(x - q.tx() * len * dir, y - q.ty() * len * dir);
               stroke(f.g, white(a), 1.2, p);
            }
         }
      }

      for (Fx e : sim.fx) {
         double p = 1 - e.life / e.max;
         if (e.deep) {   // a hit on her cervix: a soft warm flash there
            Q q = path.at(Math.min(e.s + 2, path.endS));
            double r0 = 6 + p * 10;
            fill(f.g, radial(q.x(), q.y(), 0, q.x(), q.y(), r0, new double[]{0, 1},
               new Color[]{new Color(255, 236, 240, XrayCanvas.channel((float)(0.55 * (1 - p) * 255))), new Color(255, 200, 215, 0)}), XrayHisLayers.disc(q.x(), q.y(), r0));
         } else {
            double base = Math.atan2(e.dy, e.dx);
            for (int i = 0; i < 3; i++) {
               double rr = 6 + p * 16 + i * 4;
               Path2D a = new Path2D.Double();
               arc(a, e.x, e.y, rr, base - 0.6, base + 0.6, true);
               stroke(f.g, white((1 - p) * 0.8), 1.4, a);
            }
         }
      }

      sim.done(f, 0.5);
   }

   static void drawDrops(XraySim sim) {
      double[] l = sim.cam.toLocal(LIGHT_X, LIGHT_Y);
      int drip = sim.sp.drip();
      for (Drop d : sim.drops) {
         double r = d.r > 0 ? d.r : 1.4;
         fill(sim.ctx, drip >= 0 ? rgba(drip, 0.85) : white(0.7), XrayHisLayers.disc(d.x, d.y, r));
         fill(sim.ctx, WHITE, XrayHisLayers.disc(d.x + l[0] * r * 0.4, d.y + l[1] * r * 0.4, r * 0.35));
      }
   }

   /// Cum blobs (in the canal in view, its womb, or dripping) drawn to a layer and run through the goo filter, so they
   /// merge into one glossy fluid.
   static void drawCum(XraySim sim) {
      List<double[]> coat = coatBlobs(sim, sim.tipS());
      List<Part> parts = new ArrayList<>();
      for (Part p : sim.parts) {
         if (p.mode == sim.hole || p.mode == DRIP || p.mode == UTERUS && sim.hole == VAG) {
            parts.add(p);
         }
      }

      if (parts.isEmpty() && coat.isEmpty() && sim.cumStart == null && (sim.residue == null || sim.residue.isEmpty())) {
         return;
      }

      XrayCfg.Cum k = sim.cfg.cum;
      Layer layer = sim.layer("goo");
      Graphics2D t = layer.g;
      int n = parts.size();
      double[][] xy = new double[n][];
      for (int i = 0; i < n; i++) {
         xy[i] = partXY(sim, parts.get(i));
      }

      double[] l = sim.cam.toLocal(LIGHT_X, LIGHT_Y);
      double lx = l[0], ly = l[1];
      // sticky strings: each glob joined to its two nearest neighbours by a strand that thins out as they pull apart
      List<double[]> pairs = new ArrayList<>();
      java.util.Set<Long> seen = new java.util.HashSet<>();
      for (int i = 0; i < n; i++) {
         int n1 = -1, n2 = -1;
         double d1 = Double.MAX_VALUE, d2b = Double.MAX_VALUE;
         for (int j = 0; j < n; j++) {
            if (j == i) {
               continue;
            }

            double dx = xy[j][0] - xy[i][0], dy = xy[j][1] - xy[i][1], d2 = dx * dx + dy * dy;
            if (d2 < d1) {
               n2 = n1;
               d2b = d1;
               n1 = j;
               d1 = d2;
            } else if (d2 < d2b) {
               n2 = j;
               d2b = d2;
            }
         }

         for (int pick = 0; pick < 2; pick++) {
            int j = pick == 0 ? n1 : n2;
            double dd = pick == 0 ? d1 : d2b;
            if (j < 0 || j < i && seen.contains((long)j * 100000 + i)) {
               continue;
            }

            Part a = parts.get(i), b = parts.get(j);
            double d = Math.sqrt(dd), reach = (a.r + b.r) * 2.2;
            if (d < reach && d > (a.r + b.r) * 0.6) {
               pairs.add(new double[]{i, j, Math.min(a.r, b.r) * (0.2 + 0.8 * (1 - d / reach))});
               seen.add((long)i * 100000 + j);
            }
         }
      }

      CPath line = sim.line;
      Canal canal = sim.canals[sim.hole];
      double tipNow = sim.tipS();
      java.util.function.BiConsumer<Color, Double> strand = (style, wk) -> {
         Map<Long, Path2D> byWidth = new HashMap<>();
         for (double[] pr : pairs) {
            long key = Math.round(pr[2] * wk / 0.4);
            Path2D p = byWidth.computeIfAbsent(key, kk -> new Path2D.Double());
            p.moveTo(xy[(int)pr[0]][0], xy[(int)pr[0]][1]);
            p.lineTo(xy[(int)pr[1]][0], xy[(int)pr[1]][1]);
         }

         for (Map.Entry<Long, Path2D> e : byWidth.entrySet()) {
            stroke(t, style, Math.max(0.3, e.getKey() * 0.4), e.getValue());
         }

         // cum squeezed back along the shaft runs as a film down each side, from the tip to the lowest of it
         for (int side = -1; side <= 1; side += 2) {
            double lo = Double.MAX_VALUE;
            int count = 0;
            for (Part p : parts) {
               if (p.film && p.side == side && p.mode == sim.hole) {
                  lo = Math.min(lo, p.s);
                  count++;
               }
            }

            if (count < 2) {
               continue;
            }

            int sd = side;
            stroke(t, style, Math.min(2.6, 0.9 + count * 0.08) * wk * 1.4,
               sim.offsetLine(line, Math.max(lo, line.entranceS - 6), Math.min(tipNow, line.endS) - 1, s -> sd * (canal.wAt(line, s) - 0.9)));
         }
      };
      // a darker shadow side and a white lit side on every blob, so a big pool still reads as rounded goo
      Color shadow = rgb(mix(k.shade, k.line, 0.55));
      double[] held = new double[n];
      for (int i = 0; i < n; i++) {   // a blob in her canal can't be wider than the canal is there
         Part p = parts.get(i);
         held[i] = p.mode == sim.hole && !p.film ? Math.min(p.r, canal.wAt(line, p.s) * 0.85 + 0.3) : p.r;
      }

      strand.accept(shadow, 1.2);
      Discs blobs = new Discs();
      for (int i = 0; i < n; i++) {
         blobs.add(xy[i][0], xy[i][1], held[i] * 1.05);
      }

      for (double[] c : coat) {
         blobs.add(c[0], c[1], c[2]);
      }

      sim.fill(t, shadow, blobs);
      strand.accept(rgb(k.shade), 0.8);
      blobs = new Discs();
      for (int i = 0; i < n; i++) {
         blobs.add(xy[i][0] + lx * held[i] * 0.2, xy[i][1] + ly * held[i] * 0.2, held[i] * 0.85);
      }

      sim.fill(t, rgb(k.shade), blobs);
      blobs = new Discs();
      for (int i = 0; i < n; i++) {
         blobs.add(xy[i][0] + lx * held[i] * 0.38, xy[i][1] + ly * held[i] * 0.38, held[i] * 0.58);
      }

      for (double[] c : coat) {
         blobs.add(c[0] + lx * c[2] * 0.3, c[1] + ly * c[2] * 0.3, c[2] * 0.7);
      }

      sim.fill(t, rgb(k.fill), blobs);
      // since he came: streams running back down his shaft from the glans, and cum creeping down her walls from the deep
      // end; more of both the more of him is coated
      if (sim.cumStart != null && !sim.reservoir()) {
         double e = sim.t - sim.cumStart, r0 = sim.radius(), gl = sim.cfg.male.glansLength, amount = Math.min(1, sim.coat);
         double run = Math.min(sim.cfg.male.length * 0.8, 10 + e * 40) * amount;
         for (double[] st : new double[][]{{0.55, 1.6, 0}, {-0.35, 1.2, 0.4}, {0.1, 0.9, 0.8}}) {
            // from behind the rim of a flared head (the horse's, the Warden's), else from the glans
            double from = tipNow - gl * (sim.cfg.male.creature ? 0.72 : 0.35), to = from - Math.max(0, run - st[2] * 20);
            if (to >= from) {
               continue;
            }

            stroke(t, rgb(k.shade), st[1] * (0.6 + amount * 0.6), sim.offsetLine(line, Math.max(to, line.entranceS - 10), from, x -> st[0] * sim.prof(tipNow - x, r0, gl)));
         }

         double top = sim.hole == VAG ? line.endS - 2 : Math.min(line.endS, tipNow + 4);
         double flow = Math.min(top - line.entranceS, e * 14) * amount;
         for (int side = -1; side <= 1; side += 2) {
            int sd = side;
            stroke(t, rgb(k.shade), 1.4 + amount, sim.offsetLine(line, top - flow, top, x -> sd * (canal.wAt(line, x) - 1.0)));
         }
      }

      sim.cv.goo(layer, Math.max(0.6, sim.ppu * 1.5), k.line);
      // the residue path his coated shaft left on her walls while pulling out, fading
      if (sim.residue != null && !sim.residue.isEmpty()) {
         for (Map.Entry<Integer, Double> en : sim.residue.entrySet()) {
            double s = en.getKey(), a = sim.coat * Math.exp(-(sim.t - en.getValue()) / 1.4) * 0.85;
            if (a < 0.03 || s < tipNow) {
               continue;
            }

            for (int side = -1; side <= 1; side += 2) {
               int sd = side;
               stroke(sim.ctx, rgba(k.fill, a), 1.6, sim.offsetLine(line, s, s + 4, x -> sd * (canal.wAt(line, x) - 1.2)));
            }

            stroke(sim.ctx, rgba(k.fill, a), 3.2, sim.offsetLine(line, s, s + 4, x -> 0));   // and down the middle
         }
      }

      for (int i = 0; i < n; i++) {
         Part p = parts.get(i);
         if (p.shine || i % 3 == 0) {
            fill(sim.ctx, WHITE, XrayHisLayers.disc(xy[i][0] + lx * p.r * 0.45, xy[i][1] + ly * p.r * 0.45, Math.max(0.6, p.r * 0.22)));
         }
      }
   }

   /// Cum left on the shaft after finishing: smears biased toward the glans, shown once it slides back out.
   static List<double[]> coatBlobs(XraySim sim, double tip) {
      List<double[]> out = new ArrayList<>();
      if (sim.coat <= 0.02 || sim.reservoir()) {
         return out;
      }

      if (sim.coatSpots == null) {
         Rng r = new Rng(31);
         sim.coatSpots = new double[46][];
         for (int i = 0; i < 46; i++) {
            sim.coatSpots[i] = new double[]{Math.pow(r.next(), 1.7), r.next() * 2 - 1, 1 + r.next() * 2.2, r.next()};
         }
      }

      CPath line = sim.line;
      double r0 = sim.radius(), gl = sim.cfg.male.glansLength, reach = Math.min(sim.insideLen, sim.cfg.male.length * 0.9), ent = line.entranceS;
      for (double[] c : sim.coatSpots) {
         double s = tip - 1 - c[0] * reach, emerged = clamp((ent + 4 - s) / 8, 0, 1);
         if (emerged <= 0) {
            continue;
         }

         Q q = line.at(s);
         double rr = sim.prof(tip - s, r0, gl), u = c[1] * rr * 0.92, rad = c[2] * Math.sqrt(sim.coat) * emerged;
         out.add(new double[]{q.x() + q.nx() * u, q.y() + q.ny() * u, rad});
         out.add(new double[]{q.x() + q.nx() * u - q.tx() * rad * (1 + 2 * c[3]), q.y() + q.ny() * u - q.ty() * rad * (1 + 2 * c[3]), rad * 0.8});
      }

      return out;
   }

   static double[] partXY(XraySim sim, Part p) {
      if (p.mode == DRIP) {
         return new double[]{p.x, p.y};
      }

      if (p.mode == UTERUS) {
         Uterus u = sim.uu;
         return new double[]{u.ox + u.ax * p.s + u.px * p.u, u.oy + u.ay * p.s + u.py * p.u};
      }

      Q q = sim.path(p.mode).at(p.s);
      return new double[]{q.x() + q.nx() * p.u, q.y() + q.ny() * p.u};
   }

   /// Bubbles hanging in a jelly body, bobbing and riding the recoil.
   static void drawBubbles(XraySim sim, Anatomy an) {
      double j = sim.cfg.girl.jelly;
      if (j <= 0) {
         return;
      }

      double[] l = sim.cam.toLocal(LIGHT_X, LIGHT_Y);
      for (double[] b : an.bubbles) {
         double x = b[0] + Math.sin(sim.t * 1.7 + b[3]) * 1.4, y = b[1] + Math.cos(sim.t * 1.3 + b[3]) * 1.4 - sim.cheekLift * b[2] * 0.2;
         Path2D d = XrayHisLayers.disc(x, y, b[2]);
         fill(sim.ctx, white(0.12 * j), d);
         stroke(sim.ctx, white(0.6 * j), 0.6, d);
         fill(sim.ctx, white(0.85 * j), XrayHisLayers.disc(x + l[0] * b[2] * 0.4, y + l[1] * b[2] * 0.4, Math.max(0.4, b[2] * 0.22)));
      }
   }

   static void drawSparks(XraySim sim) {
      if (sim.sparks.isEmpty()) {
         return;
      }

      Layer add = null;
      double[] exy = sim.cam.toLocal(1, 0), dxy = sim.cam.toLocal(0, 1);
      for (Spark p : sim.sparks) {
         double a = p.life / p.max;
         if (p.ember) {
            if (add == null) {
               add = sim.layer("embers");
            }

            fill(add.g, new Color(255, 110, 20, XrayCanvas.channel((float)(0.35 * a * 255))), XrayHisLayers.disc(p.x, p.y, p.r * 3));
            fill(add.g, new Color(255, (int)Math.round(150 + 90 * a), (int)Math.round(60 + 80 * a), XrayCanvas.channel((float)(a * 255))),
               XrayHisLayers.disc(p.x, p.y, p.r * (0.5 + 0.5 * a)));
         } else {
            double k = Math.sin(Math.PI * a);
            Path2D s = new Path2D.Double();
            s.moveTo(p.x - exy[0] * p.r * k, p.y - exy[1] * p.r * k);
            s.lineTo(p.x + exy[0] * p.r * k, p.y + exy[1] * p.r * k);
            s.moveTo(p.x - dxy[0] * p.r * k, p.y - dxy[1] * p.r * k);
            s.lineTo(p.x + dxy[0] * p.r * k, p.y + dxy[1] * p.r * k);
            stroke(sim.ctx, white(0.95 * k), 0.6, s);
            fill(sim.ctx, white(k), XrayHisLayers.disc(p.x, p.y, 0.5));
         }
      }

      if (add != null) {
         sim.composite(add, 0, 1, Mode.LIGHTER);
      }
   }
}
