package com.goonercraft.client.gui;

import com.goonercraft.client.gui.XrayCanvas.Layer;
import com.goonercraft.client.gui.XrayCanvas.Mode;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.MultipleGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/// CLIENT: the x-ray simulator, ported line by line from `tools/xray/simulator/index.html` (its `Sim` class and helpers),
/// the same one the Blockbench workbench runs live (`tools/workbench/xray.js`). Her canals are centreline paths with
/// spring walls; his shaft has a fixed length and slides along the active canal, its depth set from outside every frame
/// ([XrayHud] reads it from the scene). The view is a portrait oval cut-away of the canal, opening at the bottom, the
/// deep end (and womb) at the top, at one fixed scale for every girl ([#SPAN]). Every soft shape is a union of discs
/// stamped along its path, so curves never break apart. Drawn with Java2D into an [XrayCanvas].
final class XraySim {
   static final int BASE_W = 300, BASE_H = 520;
   static final double STEP = 2, LEAD = 560, CONTACT = 16;
   /// The window's height in canal units, the same for every girl (the deepest one, Galath, fits).
   static final double SPAN = 314;
   static final double OCX = BASE_W / 2.0, OCY = BASE_H / 2.0, ORX = BASE_W / 2.0 - 4, ORY = BASE_H / 2.0 - 4;
   static final double LIGHT_X, LIGHT_Y;
   static final int VAG = 0, ANAL = 1, UTERUS = 2, DRIP = 3;

   static {
      double l = Math.hypot(-0.45, -0.89);
      LIGHT_X = -0.45 / l;
      LIGHT_Y = -0.89 / l;
   }

   // ---------- helpers ----------
   static double clamp(double v, double a, double b) {
      return Math.max(a, Math.min(b, v));
   }

   static double lerp(double a, double b, double t) {
      return a + (b - a) * t;
   }

   static double smooth(double t) {
      t = clamp(t, 0, 1);
      return t * t * (3 - 2 * t);
   }

   /// The simulator's seeded random numbers (mulberry32), so a girl's view behaves the same as in the workbench.
   static final class Rng {
      int a;

      Rng(int seed) {
         this.a = seed;
      }

      double next() {
         this.a += 0x6D2B79F5;
         int t = (this.a ^ this.a >>> 15) * (1 | this.a);
         t = t + (t ^ t >>> 7) * (61 | t) ^ t;
         return ((t ^ t >>> 14) & 0xFFFFFFFFL) / 4294967296.0;
      }
   }

   static int mix(int a, int b, double t) {
      int r = (int)Math.round(clamp(lerp(a >> 16 & 0xFF, b >> 16 & 0xFF, t), 0, 255));
      int g = (int)Math.round(clamp(lerp(a >> 8 & 0xFF, b >> 8 & 0xFF, t), 0, 255));
      int bl = (int)Math.round(clamp(lerp(a & 0xFF, b & 0xFF, t), 0, 255));
      return r << 16 | g << 8 | bl;
   }

   static double brightness(int c) {
      return (0.3 * (c >> 16 & 0xFF) + 0.59 * (c >> 8 & 0xFF) + 0.11 * (c & 0xFF)) / 255.0;
   }

   /// Her flesh coloured to go with her skin: a pale girl's insides lighter and pinker, a dark girl's deeper.
   static int toned(int flesh, int skin) {
      double b = brightness(skin);
      return b > 0.86 ? mix(flesh, 0xffd9df, Math.min(0.34, (b - 0.86) * 4)) : mix(flesh, 0x7c3236, Math.min(0.55, (0.86 - b) * 1.15));
   }

   static Color rgba(int c, double a) {
      return XrayCanvas.rgba(c, a);
   }

   static Color rgb(int c) {
      return XrayCanvas.rgb(c);
   }

   static final Color WHITE = Color.WHITE;

   static Color white(double a) {
      return rgba(0xffffff, a);
   }

   /// A union of discs (x, y, r in her units): the stuff every soft shape is made of, rasterized by [XrayCanvas#cover].
   static final class Discs {
      double[] d = new double[3 * 256];
      int n;

      void add(double x, double y, double r) {
         if (this.n * 3 + 3 > this.d.length) {
            this.d = java.util.Arrays.copyOf(this.d, this.d.length * 2);
         }

         this.d[this.n * 3] = x;
         this.d[this.n * 3 + 1] = y;
         this.d[this.n * 3 + 2] = r;
         this.n++;
      }

      Discs plus(Discs o) {
         for (int i = 0; i < o.n; i++) {
            this.add(o.d[i * 3], o.d[i * 3 + 1], o.d[i * 3 + 2]);
         }

         return this;
      }
   }

   /// Fills a disc union with `paint` (a colour) on the layer `g` draws on, honouring its composite (alpha and rule).
   void fill(Graphics2D g, Paint paint, Discs discs) {
      Layer l = this.cv.layerOf(g);
      int rule = AlphaComposite.SRC_OVER;
      float alpha = 1.0F;
      if (g.getComposite() instanceof AlphaComposite ac) {
         rule = ac.getRule();
         alpha = ac.getAlpha();
      }

      this.cv.cover(discs.d, discs.n, g.getTransform());
      this.cv.paint(l, ((Color)paint).getRGB(), alpha, rule);
   }

   static void circle(Path2D p, double x, double y, double r) {
      p.append(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2), false);
   }

   /// A canvas `arc()` (radians, clockwise on screen) as a polyline.
   static void arc(Path2D p, double cx, double cy, double r, double a0, double a1, boolean move) {
      int n = Math.max(4, (int)Math.ceil(Math.abs(a1 - a0) * Math.max(4, r) / 2));
      for (int i = 0; i <= n; i++) {
         double a = lerp(a0, a1, (double)i / n), x = cx + Math.cos(a) * r, y = cy + Math.sin(a) * r;
         if (i == 0 && move) {
            p.moveTo(x, y);
         } else {
            p.lineTo(x, y);
         }
      }
   }

   /// A rotated ellipse (canvas `ellipse()`).
   static java.awt.Shape ellipse(double cx, double cy, double rx, double ry, double rot) {
      AffineTransform t = AffineTransform.getTranslateInstance(cx, cy);
      t.rotate(rot);
      return t.createTransformedShape(new Ellipse2D.Double(-rx, -ry, rx * 2, ry * 2));
   }

   /// A canvas radial gradient (inner circle at x0 y0 r0, outer x1 y1 r1).
   static Paint radial(double x0, double y0, double r0, double x1, double y1, double r1, double[] stops, Color[] colors) {
      float[] f = new float[stops.length];
      for (int i = 0; i < stops.length; i++) {
         f[i] = (float)clamp((r0 + stops[i] * (r1 - r0)) / r1, 0, 1);
         if (i > 0 && f[i] <= f[i - 1]) {
            f[i] = Math.min(1.0F, f[i - 1] + 1.0E-4F);
         }
      }

      if (f.length > 1 && f[f.length - 1] <= f[f.length - 2]) {
         f[f.length - 2] = f[f.length - 1] - 1.0E-4F;
      }

      return new RadialGradientPaint(new Point2D.Double(x1, y1), (float)Math.max(0.01, r1), new Point2D.Double(x0, y0), f, colors,
         MultipleGradientPaint.CycleMethod.NO_CYCLE);
   }

   /// Shaft half-thickness at distance `rel` behind the tip: domed glans, corona, slight neck, then the shaft.
   double prof(double rel, double r, double gl) {
      if (rel < 0) {
         return 0;
      }

      if (this.cfg.male.rod) {   // a blaze rod: straight, its end only a little rounded
         return rel < gl ? r * (0.72 + 0.28 * Math.sqrt(rel / gl)) : r;
      }

      if (this.cfg.male.creature) {
         double point = gl * 0.55, lip = gl * 0.68;
         if (rel < point) {
            return r * (0.12 + 1.23 * Math.pow(rel / point, 1.35));
         }

         if (rel < lip) {
            return r * 1.35;
         }

         if (rel < gl) {
            return lerp(r * 1.35, r * 0.8, Math.min(1, (rel - lip) / ((gl - lip) * 0.45)));
         }

         double ridge = Math.pow(Math.sin(Math.PI * (rel - gl) / 15), 2);
         return r * lerp(0.86, 1.0, Math.min(1, (rel - gl) / 20)) * (1 + 0.13 * ridge);
      }

      if (rel < gl) {
         double q = rel / gl;
         return r * 1.08 * Math.sqrt(Math.max(0, q * (2 - q)));
      }

      if (rel < gl + 8) {
         return lerp(r * 1.08, r * 0.94, (rel - gl) / 8);
      }

      if (rel < gl + 24) {
         return lerp(r * 0.94, r, (rel - gl - 8) / 16);
      }

      return r;
   }

   /// The shaft's veins behind the glans: a..b from the corona toward the root, drifting from u0 to u1 (times the radius,
   /// + toward the light) with a slow wiggle; w is width.
   static final double[][] VEINS = {
      {0.04, 0.98, 0.42, 0.2, 0.1, 0.05, 0.3, 2.2},
      {0.22, 0.6, 0.38, -0.08, 0.06, 0.09, 1.1, 1.3},
      {0.45, 0.95, -0.5, -0.3, 0.08, 0.07, 2, 1.5},
      {0.1, 0.34, 0.44, 0.68, 0.05, 0.12, 0.7, 1},
      {0.62, 0.85, -0.35, 0.05, 0.05, 0.1, 2.6, 0.9}};

   // ---------- curved paths ----------
   record Q(double x, double y, double tx, double ty, double nx, double ny) {
   }

   static final class CPath {
      final int n;
      final double entranceS, endS;
      final double[] x, y, tx, ty;

      CPath(List<double[]> pts, double entranceS, double endS) {
         this.n = pts.size();
         this.entranceS = entranceS;
         this.endS = endS;
         this.x = new double[this.n];
         this.y = new double[this.n];
         this.tx = new double[this.n];
         this.ty = new double[this.n];
         for (int i = 0; i < this.n; i++) {
            this.x[i] = pts.get(i)[0];
            this.y[i] = pts.get(i)[1];
         }

         for (int i = 0; i < this.n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(this.n - 1, i + 1);
            double dx = this.x[b] - this.x[a], dy = this.y[b] - this.y[a], l = Math.hypot(dx, dy);
            l = l == 0 ? 1 : l;
            this.tx[i] = dx / l;
            this.ty[i] = dy / l;
         }
      }

      Q at(double s) {
         double f = clamp(s / STEP, 0, this.n - 1);
         int i = (int)Math.floor(f), j = Math.min(i + 1, this.n - 1);
         double k = f - i;
         double tx = lerp(this.tx[i], this.tx[j], k), ty = lerp(this.ty[i], this.ty[j], k), l = Math.hypot(tx, ty);
         l = l == 0 ? 1 : l;
         tx /= l;
         ty /= l;
         return new Q(lerp(this.x[i], this.x[j], k), lerp(this.y[i], this.y[j], k), tx, ty, -ty, tx);
      }
   }

   /// Heading keyframes ([s from the opening, degrees]) integrated into a path; outside the opening it keeps bending by
   /// `leadCurve` degrees per 100 units.
   static CPath buildPath(double x0, double y0, double[][] keys, double length, double leadCurve, double tail) {
      DoubleUnaryOperator heading = s -> {
         if (s <= keys[0][0]) {
            return keys[0][1];
         }

         for (int i = 1; i < keys.length; i++) {
            if (s <= keys[i][0]) {
               return lerp(keys[i - 1][1], keys[i][1], smooth((s - keys[i - 1][0]) / (keys[i][0] - keys[i - 1][0])));
            }
         }

         return keys[keys.length - 1][1];
      };
      int nLead = (int)Math.round(LEAD / STEP);
      List<double[]> lead = new ArrayList<>();
      double x = x0, y = y0;
      for (int i = 1; i <= nLead; i++) {
         double a = (heading.applyAsDouble(0) + leadCurve * (i * STEP) / 100) * Math.PI / 180;
         x -= Math.cos(a) * STEP;
         y -= Math.sin(a) * STEP;
         lead.add(new double[]{x, y});
      }

      List<double[]> pts = new ArrayList<>();
      for (int i = lead.size() - 1; i >= 0; i--) {
         pts.add(lead.get(i));
      }

      pts.add(new double[]{x0, y0});
      x = x0;
      y = y0;
      for (double s = STEP; s <= length + tail + 1e-6; s += STEP) {
         double a = heading.applyAsDouble(s - STEP / 2) * Math.PI / 180;
         x += Math.cos(a) * STEP;
         y += Math.sin(a) * STEP;
         pts.add(new double[]{x, y});
      }

      return new CPath(pts, nLead * STEP, nLead * STEP + length);
   }

   static final class Uterus {
      double ox, oy, ax, ay, len, wid, px, py;

      Uterus copy() {
         Uterus u = new Uterus();
         u.ox = this.ox;
         u.oy = this.oy;
         u.ax = this.ax;
         u.ay = this.ay;
         u.len = this.len;
         u.wid = this.wid;
         u.px = this.px;
         u.py = this.py;
         return u;
      }
   }

   static final class Anatomy {
      CPath vag, rec;
      Uterus uterus;
      final List<double[]> bubbles = new ArrayList<>();
   }

   static final class Cam {
      double rot, scale, ax, ay, ex, ey, c, s;

      double[] toScreen(double vx, double vy) {
         return new double[]{vx * this.c - vy * this.s, vx * this.s + vy * this.c};
      }

      double[] toLocal(double sx, double sy) {
         return new double[]{sx * this.c + sy * this.s, -sx * this.s + sy * this.c};
      }
   }

   static final class Canal {
      double[] w, v, open;

      int sync(CPath path, double rest) {
         int n = (int)Math.floor((path.endS - path.entranceS) / STEP) + 1;
         if (this.w == null || this.w.length != n) {
            this.w = new double[n];
            java.util.Arrays.fill(this.w, rest);
            this.v = new double[n];
            this.open = new double[n];
         }

         return n;
      }

      double wAt(CPath path, double s) {
         if (this.w == null) {
            return 0;
         }

         double f = clamp((s - path.entranceS) / STEP, 0, this.w.length - 1);
         int i = (int)Math.floor(f), j = Math.min(i + 1, this.w.length - 1);
         return lerp(this.w[i], this.w[j], f - i);
      }
   }

   static final class Part {
      int mode, side;
      double s, u, vs, vu, r, age, x, y, vx, vy, life, uT;
      /// leak: cum his tip pushed out deep in her womb that runs straight back past his head and down his shaft.
      boolean shine, pass, film, dead, leak;
   }

   static final class Drop {
      double x, y, vx, vy, life, r;
   }

   static final class Fx {
      boolean deep;
      double x, y, dx, dy, s, life, max;
   }

   static final class Spark {
      boolean ember;
      double x, y, vx, vy, life, max, r;
   }

   // ---------- state ----------
   XrayCfg cfg;
   XrayCfg.Species sp;
   final int seed;
   String action = "manual", variant = "bare", position = "doggy";
   int hole = VAG;
   double slosh, sloshV, ripple, lastVel, dripRate = 1, seep, manualTarget = 0.3;
   int prefill, popAt = 2;
   Rng rng;
   double t, actionT, depth, vel;
   Canal[] canals;
   List<Part> parts;
   List<Drop> drops;
   List<Fx> fx;
   List<Spark> sparks;
   double condomFill, condomTarget, resAl, resWob, resWobV, jet, resU, resLong, popT;
   double[] res;
   double[] resInU;
   /// How far past her cervix his tip is (0: not in her womb); the womb keeps room round his head for what he pumps in.
   double headIn;
   boolean popped;
   int pulseIdx, shots;
   double throbAmt, shake;
   boolean hitArmed;
   double body, bodyV, uPush, uPushV, prevGap, uFill, uPool, recoil, recoilV, coat, insideLen, tipVel;
   Double prevTip, cumStart, pullMax;
   double pullFrom, pushPeak, fleshV, flesh, mergeT;
   Map<Integer, Double> residue;
   double[][] coatSpots;

   XraySim(XrayCfg cfg, int seed) {
      this.cfg = cfg;
      this.sp = XrayCfg.species(cfg.girl.species);
      this.seed = seed;
      this.reset();
   }

   /// Her settings changed (the Warden came or went, her skin): the geometry is rebuilt, her canals and cum stay.
   void setCfg(XrayCfg cfg) {
      this.cfg = cfg;
      this.sp = XrayCfg.species(cfg.girl.species);
      this.anatomy = null;
      this.cam = null;
      this.grav = null;
   }

   void reset() {
      this.rng = new Rng(this.seed);
      this.t = 0;
      this.actionT = 0;
      this.depth = 0;
      this.vel = 0;
      this.canals = new Canal[]{new Canal(), new Canal()};
      this.parts = new ArrayList<>();
      this.drops = new ArrayList<>();
      this.fx = new ArrayList<>();
      this.sparks = new ArrayList<>();
      this.emptyCondom();
      this.pulseIdx = 0;
      this.throbAmt = 0;
      this.shake = 0;
      this.hitArmed = true;
      this.body = 0;
      this.bodyV = 0;
      this.uPush = 0;
      this.uPushV = 0;
      this.prevGap = 1e9;
      this.uFill = 0;
      this.uPool = 0;
      this.shots = 0;
      this.recoil = 0;
      this.recoilV = 0;
      this.coat = 0;
      this.insideLen = 0;
      this.tipVel = 0;
      this.prevTip = null;
   }

   void setAction(String name) {
      this.action = name;
      this.actionT = 0;
      this.pulseIdx = 0;
      this.pullFrom = this.depth;
      if ("start".equals(name)) {
         this.depth = 0;
         this.vel = 0;
         this.parts.clear();
         this.emptyCondom();
         this.coat = 0;
         this.insideLen = 0;
         this.uPool = 0;
         this.uFill = 0;
         this.shots = 0;
         this.cumStart = null;
         this.residue = new LinkedHashMap<>();
         this.pullMax = null;
      }
   }

   void emptyCondom() {
      double pre = this.latex() ? this.prefill : 0;
      this.condomFill = pre;
      this.condomTarget = pre;
      this.res = null;
      this.resAl = 0;
      this.resWob = 0;
      this.resWobV = 0;
      this.jet = 0;
      this.resU = 0;
      this.resLong = 0;
      this.resInU = null;
      this.popped = false;
      this.popT = 0;
   }

   /// A condom is on (intact or about to tear); its reservoir works until a torn one pops.
   boolean latex() {
      return "condom".equals(this.variant) || "torn".equals(this.variant);
   }

   boolean reservoir() {
      return "condom".equals(this.variant) || "torn".equals(this.variant) && !this.popped;
   }

   /// The tear: the reservoir bursts at the tip, everything in it goes into her at once, the latex left ragged.
   void pop() {
      double tip = this.tipS(), amount = Math.max(0.3, this.condomFill);
      this.popped = true;
      this.popT = 0.5;
      this.throbAmt = 1;
      this.resWobV += 30;
      this.coat = Math.min(1, this.coat + 0.6);
      for (int k = 0, n = (int)Math.round(amount * this.cfg.cum.perPulse * 1.6); k < n; k++) {
         Part p = new Part();
         p.mode = this.hole;
         p.s = tip + 1;
         p.u = (this.rng.next() - 0.5) * 6;
         p.vs = 60 + this.rng.next() * 220;
         p.vu = (this.rng.next() - 0.5) * 140;
         p.r = 1.8 + Math.pow(this.rng.next(), 1.5) * 3.8;
         p.shine = this.rng.next() < 0.3;
         this.parts.add(p);
      }

      this.condomFill = 0;
      this.condomTarget = 0;
      this.res = null;
      this.resU = 0;
      this.resLong = 0;
      this.resInU = null;
      this.trim();
   }

   void trim() {
      if (this.parts.size() > 600) {
         this.parts.subList(0, this.parts.size() - 600).clear();
      }
   }

   // ---------- anatomy, camera, gravity (cached) ----------
   private Anatomy anatomy;
   Cam cam;
   private double[] grav;

   Anatomy anatomy() {
      if (this.anatomy != null) {
         return this.anatomy;
      }

      XrayCfg.Girl g = this.cfg.girl;
      Anatomy a = new Anatomy();
      // cut open from the front both canals run straight: the vagina up to the cervix with the uterus on top, the
      // rectum straight up past the deepest the shaft gets, then bending away out of the window
      a.vag = buildPath(0, 0, new double[][]{{0, g.vagAngle}}, g.canalLength, 0, this.cfg.deep ? g.uterusSize * 1.4 : 0);
      Q end = a.vag.at(a.vag.endS);
      double ua = Math.atan2(end.ty(), end.tx());
      Uterus u = new Uterus();
      u.ox = end.x();
      u.oy = end.y();
      u.ax = Math.cos(ua);
      u.ay = Math.sin(ua);
      u.len = g.uterusSize * 1.25;
      u.wid = g.uterusSize;
      u.px = -u.ay;
      u.py = u.ax;
      a.uterus = u;
      a.rec = buildPath(g.analX, g.analY, new double[][]{{0, -90}, {g.analDepth + 40, -90}, {g.rectumLength, -60}}, g.rectumLength, 0, 0);
      Rng br = new Rng(17);
      for (int i = 0; i < 46; i++) {
         CPath p = br.next() < 0.6 ? a.vag : a.rec;
         double s = p.entranceS + 10 + br.next() * (Math.min(p.endS, p.entranceS + 220) - p.entranceS - 10);
         Q q = p.at(s);
         double side = br.next() < 0.5 ? -1 : 1;
         double uu = side * (26 + br.next() * 90);
         a.bubbles.add(new double[]{q.x() + q.nx() * uu, q.y() + q.ny() * uu, 1.2 + Math.pow(br.next(), 2) * 7, br.next() * 6.28});
      }

      this.anatomy = a;
      return a;
   }

   /// The window's camera: the active canal upright, its opening just inside the bottom of the oval, one scale for all.
   Cam camera() {
      if (this.cam != null) {
         return this.cam;
      }

      CPath path = this.path(this.hole);
      Q e = path.at(path.entranceS);
      Cam c = new Cam();
      c.rot = -Math.PI / 2 - Math.atan2(e.ty(), e.tx());
      c.c = Math.cos(c.rot);
      c.s = Math.sin(c.rot);
      c.scale = ORY * 2 * 0.95 / SPAN;
      c.ax = OCX;
      c.ay = OCY + ORY * 0.97;
      c.ex = e.x();
      c.ey = e.y();
      this.cam = c;
      return c;
   }

   /// Which way is down for her in this position, along the canal (the window shows the canal from the front).
   double[] gravity() {
      if (this.grav != null) {
         return this.grav;
      }

      CPath path = this.path(this.hole);
      Q e = path.at(path.entranceS);
      double fy = XrayCfg.flipY(this.position) ? -1 : 1;
      double rot = Math.PI - Math.atan2(e.ty(), e.tx()) + fy * XrayCfg.tilt(this.position) * Math.PI / 180;
      double y = 520 * fy, gx = -y * Math.sin(-rot), gy = y * Math.cos(-rot), along = gx * e.tx() + gy * e.ty();
      this.grav = new double[]{e.tx() * along, e.ty() * along};
      return this.grav;
   }

   /// The hole or position changed: the camera and gravity follow.
   void framing(int hole, String position) {
      if (hole != this.hole || !position.equals(this.position)) {
         this.hole = hole;
         this.position = position;
         this.cam = null;
         this.grav = null;
      }
   }

   CPath path(int hole) {
      Anatomy a = this.anatomy();
      return hole == ANAL ? a.rec : a.vag;
   }

   CPath path() {
      return this.path(this.hole);
   }

   /// Half-width of a canal left alone at s: a flat-pressed tube even empty; the anal canal shut at the sphincter.
   double restAt(int hole, double s) {
      XrayCfg.Girl g = this.cfg.girl;
      double d = s - this.path(hole).entranceS;
      if (hole == ANAL) {
         return (g.rectumRest * 5.5 + 2) * lerp(0.2, 1, smooth((d - 8) / 34));
      }

      return (g.restRadius * 5 + 2.5) * lerp(0.75, 1, smooth(d / 30));
   }

   /// Shut, before he has been there: a slit his tip has to part. Where he has been stays open ([#restAt]).
   double closedAt(int hole, double s) {
      return Math.min(this.restAt(hole, s), 1.1 + this.cfg.girl.restRadius * 0.3);
   }

   /// His pelvis meets hers here: a canal deeper than he is long never gets its cervix touched.
   double reachS(int hole) {
      return this.path(hole).entranceS + this.cfg.male.length - CONTACT * 0.4;
   }

   double maxDepthS(int hole) {
      CPath p = this.path(hole);
      double r = this.reachS(hole);
      if (this.cfg.deep && hole == VAG) {
         return Math.min(p.endS + this.anatomy().uterus.len * this.cfg.wombReach, r);   // he goes through the cervix
      }

      return hole == ANAL ? Math.min(Math.min(p.entranceS + this.cfg.girl.analDepth, p.endS - 6), r) : Math.min(p.endS - 3, r);
   }

   double tipS() {
      return this.tipS(this.depth);
   }

   double tipS(double d) {
      CPath p = this.path();
      double cap = this.cfg.deep && this.hole == VAG ? p.endS + this.anatomy().uterus.len * this.cfg.wombCap : p.endS - 0.5;
      return Math.min(Math.min(lerp(p.entranceS - 20, this.maxDepthS(this.hole), d), cap), this.reachS(this.hole) + 3);
   }

   double radius() {
      return this.cfg.male.radius * (1 + this.cfg.male.throb * this.throbAmt);
   }

   double targetDepth() {
      XrayCfg.Actions a = this.cfg.actions;
      double t = this.actionT;
      switch (this.action) {
         case "start":
            return a.startTo * (1 - Math.pow(1 - Math.min(t / a.startDuration, 1), 3));
         case "slow":
         case "fast": {
            XrayCfg.Stroke st = "slow".equals(this.action) ? a.slow : a.fast;
            return lerp(st.shallow, st.deep, strokeCurve(t / st.period % 1, st.snap));
         }
         case "finish":
            return a.finishDepth + 0.012 * Math.max(0, Math.sin(2 * Math.PI * t / a.throbPeriod)) + 0.015 * this.throbAmt;
         case "pullout":
            return lerp(this.pullFrom, a.pullTo, smooth((t - a.pullDelay) / a.pullDuration));
         default:
            return this.manualTarget;
      }
   }

   /// The stroke: accelerate into the thrust over the first 42 % of the loop, ease back out over the rest (0..1 deep).
   static double strokeCurve(double p, double snap) {
      double in = 0.42;
      return p < in ? Math.pow(p / in, snap) : 1 - smooth((p - in) / (1 - in));
   }

   /// How far the shaft (and condom reservoir) pushes the wall out at s.
   double occupancy(double s, double tip, double r) {
      double rel = tip - s;
      if (rel > this.cfg.male.length + 8) {
         return 0;
      }

      double occ = this.prof(rel, r, this.cfg.male.glansLength);
      if (this.latex()) {
         if (rel >= 0) {
            occ += 1.3;
         } else if (this.reservoir()) {
            occ = Math.max(occ, this.resWidth(-rel));
         }
      }

      return occ;
   }

   double resRadius() {
      return (2.6 + 11 * Math.sqrt(this.condomFill * this.cfg.cum.perPulse / 18)) * (1 + 0.14 * this.resWob);
   }

   double resNeck() {
      return Math.max(2.2, this.resRadius() * 0.42);
   }

   double[] resLongShape() {
      double rb = this.resRadius(), hl = rb * lerp(1, 1.9, this.resLong);
      return new double[]{hl, rb * rb / hl};
   }

   double resWidth(double d) {
      double rn = this.resNeck();
      if (this.hole == ANAL && this.resLong > 0.5) {
         double[] l = this.resLongShape();
         double hl = l[0], rl = l[1], k = (d - rn * 0.5 - hl) / hl;
         if (k > 1) {
            return 0;
         }

         return d < rn * 0.5 + hl * 0.4 ? rn : Math.max(rn * 0.8, rl * Math.sqrt(Math.max(0, 1 - k * k)));
      }

      if (this.resU > 0.5) {
         return rn;
      }

      double rb = this.resRadius(), x = d - this.resAl;
      return Math.abs(x) < rb ? Math.sqrt(rb * rb - x * x) * 0.85 + 0.6 : x < 0 ? rn : 0;
   }

   /// The reservoir: a soft blob ahead of the glans, filled in spurts, trailing the tip; in her pussy a full one squeezes
   /// through the cervix into the womb, up her rectum it is drawn out long, outside her it droops with gravity.
   void stepReservoir(double h, double tip, double r0, double gx, double gy) {
      this.condomFill += (this.condomTarget - this.condomFill) * Math.min(1, h * 9);
      this.resWobV += (-300 * this.resWob - 6 * this.resWobV) * h;
      this.resWob += this.resWobV * h;
      this.jet = Math.max(0, this.jet - h);
      CPath path = this.path();
      Q q = path.at(tip);
      double r = this.resRadius(), rest = 1.2 + r * 0.9;
      boolean inside = tip > path.entranceS + r;
      double wantU = this.hole == VAG && inside && this.condomFill > 0.04 && path.endS - tip < 14 + 50 * Math.min(1, this.condomFill) ? 1 : 0;
      this.resU += (wantU - this.resU) * Math.min(1, h * 5);
      this.resLong += ((this.hole == ANAL && tip > path.entranceS + 6 ? 1 : 0) - this.resLong) * Math.min(1, h * 6);
      double tx = q.x() + q.tx() * rest, ty = q.y() + q.ty() * rest;
      if (this.res == null) {
         this.res = new double[]{tx, ty, 0, 0};
      }

      double[] b = this.res;
      double k = inside ? 1400 : 300, c = inside ? 60 : 4, gk = inside ? 0 : 9 * Math.min(1, this.condomFill + 0.1);
      b[2] += (k * (tx - b[0]) - c * b[2] + gx * gk) * h;
      b[3] += (k * (ty - b[1]) - c * b[3] + gy * gk) * h;
      b[0] += b[2] * h;
      b[1] += b[3] * h;
      double dx = b[0] - q.x(), dy = b[1] - q.y();
      double al = Math.max(dx * q.tx() + dy * q.ty(), inside ? rest * 0.75 : r * 0.25), la = dx * q.nx() + dy * q.ny();
      la = clamp(la, inside ? -r0 * 0.22 : -rest * 1.7, inside ? r0 * 0.22 : rest * 1.7);
      double len = Math.hypot(al, la), max = rest * (inside ? 1.45 : 2.3);
      if (len > max) {
         al *= max / len;
         la *= max / len;
      }

      b[0] = q.x() + q.tx() * al + q.nx() * la;
      b[1] = q.y() + q.ty() * al + q.ny() * la;
      this.resAl = al;
      this.resInU = null;
      if (this.resU > 0.001) {
         Uterus u = this.liveUterus();
         double au = Math.min(u.len * 0.55, r * 0.9 + 4);
         b[0] = lerp(b[0], u.ox + u.ax * au, this.resU);
         b[1] = lerp(b[1], u.oy + u.ay * au, this.resU);
         this.resInU = new double[]{au, r * this.resU, this.resNeck() * this.resU};
      }
   }

   /// One spurt. Only a share of it reaches her womb, less the further his tip is from her cervix; the rest stays in her
   /// canal. In a condom it goes into the reservoir instead.
   void pulse() {
      this.throbAmt = 1;
      this.shots++;
      if ("torn".equals(this.variant) && !this.popped && this.pulseIdx >= this.popAt) {
         this.pop();
      }

      if (this.reservoir()) {
         this.condomTarget = Math.min(4, this.condomTarget + 1.0 / this.cfg.cum.pulses);
         this.resWobV += 9;
         this.jet = 0.18;
         return;
      }

      this.coat = Math.min(1, this.coat + 1.2 / this.cfg.cum.pulses);
      if (this.cumStart == null) {
         this.cumStart = this.t;
      }

      double tip = this.tipS(), gap = Math.max(0, this.path().endS - tip), share = this.hole == VAG ? clamp(1 - gap / 60, 0.07, 0.9) : 0;
      double into = tip - this.path().endS;
      if (this.cfg.deep && this.hole == VAG && into > 4) {
         this.pulseInWomb(into);
         this.trim();
         return;
      }

      for (int k = 0; k < this.cfg.cum.perPulse; k++) {
         boolean pass = this.rng.next() < share;
         Part p = new Part();
         p.mode = this.hole;
         p.s = tip + 2;
         p.u = (this.rng.next() - 0.5) * 4;
         p.vs = 140 + this.rng.next() * 200 + (pass ? gap * 7 : 0);
         p.vu = (this.rng.next() - 0.5) * 90;
         p.r = 1.8 + Math.pow(this.rng.next(), 1.5) * 3.8;
         p.shine = this.rng.next() < 0.3;
         p.pass = pass;
         this.parts.add(p);
      }

      this.trim();
   }

   /// A spurt with his tip through her cervix (the Warden, the horse): it leaves the very tip of his head and wells out
   /// round it, filling her womb about him; a share (more the more he spills, [XrayCfg#spill]) has nowhere to go and runs
   /// straight back past his head and down his shaft, out of her while he is still cumming.
   void pulseInWomb(double into) {
      double r = this.radius(), gl = this.cfg.male.glansLength, leakShare = clamp(0.12 * this.cfg.spill, 0, 0.6);
      for (int k = 0; k < this.cfg.cum.perPulse; k++) {
         Part p = new Part();
         p.mode = UTERUS;
         p.uT = 0;
         p.r = 1.8 + Math.pow(this.rng.next(), 1.5) * 3.8;
         p.shine = this.rng.next() < 0.3;
         p.leak = this.rng.next() < leakShare;
         double side = this.rng.next() < 0.5 ? -1 : 1, along = Math.pow(this.rng.next(), 2.2) * Math.min(gl * 0.5, into);
         p.s = into + 1.5 - along;
         p.u = side * (this.prof(along, r, gl) + p.r * 0.5);
         if (p.leak) {
            p.vs = -(70 + this.rng.next() * 90);
            p.vu = side * (30 + this.rng.next() * 60);
         } else {
            p.vs = 15 + this.rng.next() * 70;
            p.vu = side * (60 + this.rng.next() * 140);
         }

         this.parts.add(p);
      }
   }

   /// How much one full finish puts out, as blob area.
   double loadArea() {
      return Math.max(1, this.cfg.cum.pulses * this.cfg.cum.perPulse * 39);
   }

   void step(double dt) {
      int n = Math.max(1, (int)Math.ceil(dt / (1.0 / 240)));
      double h = dt / n;
      for (int i = 0; i < n; i++) {
         this.substep(h);
      }
   }

   Part drip(double x, double y, double life, double r) {
      Part p = new Part();
      p.mode = DRIP;
      p.x = x;
      p.y = y;
      p.life = life;
      p.r = r;
      return p;
   }

   void substep(double h) {
      XrayCfg.Girl g = this.cfg.girl;
      XrayCfg.Male m = this.cfg.male;
      this.t += h;
      this.actionT += h;
      double om = 60, tgt = this.targetDepth();
      this.vel += (om * om * (tgt - this.depth) - 2 * om * this.vel) * h;
      this.depth = clamp(this.depth + this.vel * h, -0.4, 1.04);
      CPath path = this.path();
      double tip = this.tipS(), r = this.radius();
      double[] gr = this.gravity();
      double gx = gr[0], gy = gr[1];
      this.tipVel = this.prevTip == null ? 0 : (tip - this.prevTip) / h;
      this.prevTip = tip;
      this.insideLen = Math.max(this.insideLen, tip - path.entranceS);
      // every thrust into her flesh: at the end of each push everything around jiggles a little
      if (this.vel > 0) {
         this.pushPeak = Math.max(this.pushPeak, this.vel);
      } else if (this.pushPeak > 0.3) {
         if (tip > path.entranceS + 4) {
            this.fleshV += Math.min(this.pushPeak, 6) * 40 * Math.max(0.4, g.jiggle) * (this.cfg.deep ? 1.4 : 1);
         }

         this.pushPeak = 0;
      }

      this.fleshV += (-300 * this.flesh - 11 * this.fleshV) * h;
      this.flesh += this.fleshV * h;
      // a womb filled past what it holds: once his tip is off her cervix while pulling out, the rest drips back down
      if ("pullout".equals(this.action) && this.hole == VAG && tip < path.endS - 16) {
         double cap = this.loadArea() * 0.12, over = this.uPool - cap, spill = this.cfg.spill;
         if (over > 0 && this.rng.next() < h * 30 * spill * Math.min(1, over / cap)) {
            double rr = (1.4 + this.rng.next() * 2.2) * (1 + 0.2 * (spill - 1));
            Part p = new Part();
            p.mode = VAG;
            p.s = path.endS - 3;
            p.u = (this.rng.next() - 0.5) * 3;
            p.vs = -(25 + this.rng.next() * 35);
            p.vu = (this.rng.next() - 0.5) * 20;
            p.r = rr;
            p.shine = this.rng.next() < 0.3;
            this.parts.add(p);
            this.uPool -= rr * rr * 3;
         }
      }

      // pulling a coated shaft out leaves a residue path on her walls where it was
      if ("pullout".equals(this.action) && this.coat > 0.05) {
         if (this.residue == null) {
            this.residue = new LinkedHashMap<>();
         }

         if (this.pullMax == null) {
            this.pullMax = tip;
         }

         for (int s = (int)(Math.ceil(tip / 4) * 4); s <= this.pullMax; s += 4) {
            this.residue.putIfAbsent(s, this.t);
         }
      }

      if (this.reservoir()) {
         this.stepReservoir(h, tip, r, gx, gy);
      }

      this.popT = Math.max(0, this.popT - h);
      // pulling out a coated shaft: cum drips off the underside of the glans once it is out
      if (this.coat > 0.05 && "pullout".equals(this.action) && tip < path.entranceS + 6 && this.rng.next() < 7 * this.cfg.spill * this.coat * h) {
         Q q = path.at(tip - m.glansLength * (0.2 + this.rng.next() * 0.5));
         double u = (gx * q.nx() + gy * q.ny() >= 0 ? 1 : -1) * r * 0.85;
         this.parts.add(this.drip(q.x() + q.nx() * u, q.y() + q.ny() * u, 1.6, 1.6 + this.rng.next() * 1.6));
      }

      if ("finish".equals(this.action) && this.pulseIdx < this.cfg.cum.pulses && this.actionT >= this.cfg.cum.interval * (this.pulseIdx + 1)) {
         this.pulseIdx++;
         this.pulse();
      }

      this.throbAmt *= Math.exp(-h * 6);
      // canal walls: the active one holds the shaft, the other stays as it is
      for (int hole = 0; hole < 2; hole++) {
         Canal canal = this.canals[hole];
         CPath p = this.path(hole);
         int n = canal.sync(p, this.closedAt(hole, p.entranceS + 60));
         boolean active = hole == this.hole;
         double tight = hole == ANAL ? g.analTightness : g.tightness;
         // a tight canal hugs the shaft skin-tight, a loose one leaves a wet gap around it
         double fit = clamp(1.6 * (hole == ANAL ? 1.6 : 1) / tight - 0.6, 0.2, 4);
         for (int i = 0; i < n; i++) {
            double s = p.entranceS + i * STEP, occ = active ? this.occupancy(s, tip, r) : 0;
            if (occ > r * 0.25) {
               canal.open[i] = 1;
            }

            double closed = this.closedAt(hole, s), rest = closed + (this.restAt(hole, s) - closed) * canal.open[i];
            double target = occ > 0 ? Math.max(occ + fit, rest) : rest;
            if (active && s > tip) {   // just ahead of the tip the wall is being pushed apart, only a little where still shut
               target = Math.max(target, r * 0.5 * Math.exp((tip - s) / (canal.open[i] > 0 ? 12 : 5)));
            }

            canal.w[i] += (target - canal.w[i]) * Math.min(1, h * 70);
            canal.v[i] = 0;
            if (canal.w[i] < occ + 0.5) {
               canal.w[i] = occ + 0.5;
            }
         }
      }

      // bodies: his pelvis sits `length` behind the tip; when it reaches her she squishes and is shoved along the thrust
      double gap = path.entranceS - (tip - m.length), overlap = Math.max(0, CONTACT - gap);
      double kb = 900, cb = 2 * Math.sqrt(kb) * (1 - 0.9 * g.jiggle);
      this.bodyV += (kb * (overlap * 1.4 * this.cfg.fx.squish - this.body) - cb * this.bodyV) * h;
      this.body += this.bodyV * h;
      double kr = 320, cr = 2 * Math.sqrt(kr) * (1 - 0.9 * g.jiggle);
      this.recoilV += (kr * (overlap * 0.45 * this.cfg.fx.recoil - this.recoil) - cr * this.recoilV) * h;
      this.recoil += this.recoilV * h;
      if (gap < CONTACT && this.prevGap >= CONTACT && this.vel > 0.5) {
         Q e = path.at(path.entranceS);
         this.recoilV += this.vel * 20 * this.cfg.fx.recoil;
         this.bodyV += this.vel * 30 * this.cfg.fx.squish;
         for (int hole = 0; hole < 2; hole++) {
            Canal cn = this.canals[hole];
            for (int i = 0; i < cn.v.length; i++) {
               cn.v[i] += this.vel * (hole == this.hole ? 9 : 5) * Math.exp(-i / 40.0);
            }
         }

         if (this.cfg.fx.impacts > 0) {
            for (int sg = -1; sg <= 1; sg += 2) {
               Fx f = new Fx();
               f.x = e.x() + e.nx() * sg * (r + 22);
               f.y = e.y() + e.ny() * sg * (r + 22);
               f.dx = -e.tx();
               f.dy = -e.ty();
               f.life = f.max = 0.25;
               this.fx.add(f);
            }
         }

         if (this.cfg.fx.drops > 0) {
            for (int i = 0; i < 6; i++) {
               double sg = this.rng.next() < 0.5 ? 1 : -1, spd = 60 + this.rng.next() * 90;
               Drop d = new Drop();
               d.x = e.x() + e.nx() * sg * (r + 6);
               d.y = e.y() + e.ny() * sg * (r + 6);
               d.vx = (-e.tx() + e.nx() * sg * 0.8) * spd;
               d.vy = (-e.ty() + e.ny() * sg * 0.8) * spd;
               d.life = 1.2;
               d.r = 1.1 + this.rng.next() * 1.2;
               this.drops.add(d);
            }
         }
      }

      this.prevGap = gap;
      // cervix: deep hits shove the uterus, only once his tip is on it
      double deepNow = this.hole == VAG ? clamp((tip - (path.endS - 2)) / (this.cfg.deep ? 10 + this.anatomy().uterus.len * 0.7 : 10), 0, 1) : 0;
      this.uPushV += (220 * (deepNow - this.uPush) - 9 * this.uPushV) * h;
      this.uPush += this.uPushV * h;
      if (this.cfg.deep && this.hole == VAG && this.res == null) {   // his tip in her womb (Warden, horse): it stretches round it
         double into = tip - path.endS;
         Uterus u = this.liveUterus();
         this.resInU = into > 0 ? new double[]{Math.min(into, u.len * 0.95), this.radius() * 0.9, this.radius() * 0.85} : null;
         this.headIn = Math.max(0, Math.min(into, u.len * 0.95));
      } else {
         this.headIn = 0;
      }

      if (this.depth > 0.94 && this.vel > 1.2 && this.hitArmed) {
         this.hitArmed = false;
         this.shake = Math.max(this.shake, this.cfg.fx.shake * clamp(this.vel / 6, 0.2, 1));
         if (deepNow > 0 || this.hole == ANAL) {
            this.fleshV += clamp(this.vel, 0, 6) * 14;
            if (this.cfg.fx.impacts > 0) {
               Fx f = new Fx();
               f.deep = true;
               f.s = tip;
               f.life = f.max = 0.25;
               this.fx.add(f);
            }

            this.uPushV += clamp(this.vel, 0, 6) * (this.cfg.deep ? 4.4 : 2.2);
            if (gap > CONTACT) {   // too short to take all of him: the hit on her cervix shoves her whole body
               this.recoilV += clamp(this.vel, 0, 6) * 16 * this.cfg.fx.recoil;
            }
         }
      }

      if (this.depth < 0.85) {
         this.hitArmed = true;
      }

      this.shake *= Math.exp(-h * 14);
      for (Iterator<Fx> it = this.fx.iterator(); it.hasNext(); ) {
         Fx f = it.next();
         f.life -= h;
         if (f.life <= 0) {
            it.remove();
         }
      }

      // drips from the active opening while moving; everything falls screen-down
      if (this.cfg.fx.drops > 0 && this.rng.next() < Math.abs(this.vel) * g.wetness * 1.2 * h) {
         Q e = path.at(path.entranceS);
         double w = this.canals[this.hole].wAt(path, path.entranceS) + 5, sg = this.rng.next() < 0.5 ? 1 : -1;
         Drop d = new Drop();
         d.x = e.x() + e.nx() * w * sg - e.tx() * 4;
         d.y = e.y() + e.ny() * w * sg - e.ty() * 4;
         d.vx = -e.tx() * 15;
         d.vy = -e.ty() * 15;
         d.life = 1.6;
         d.r = 1.2 + this.rng.next() * 1.1;
         this.drops.add(d);
      }

      for (Iterator<Drop> it = this.drops.iterator(); it.hasNext(); ) {
         Drop d = it.next();
         d.vx += gx * h;
         d.vy += gy * h;
         d.x += d.vx * h;
         d.y += d.vy * h;
         d.life -= h;
         if (d.life <= 0) {
            it.remove();
         }
      }

      this.stepSparks(h);
      // the thrusts shake the liquid in her womb: a tilt that swings back and forth, ripples that die down
      double jolt = clamp(this.vel - this.lastVel, -0.6, 0.6);
      this.lastVel = this.vel;
      this.sloshV += jolt * 0.55 + (-70 * this.slosh - 3.2 * this.sloshV) * h;
      this.slosh = clamp(this.slosh + this.sloshV * h, -0.42, 0.42);
      this.ripple = Math.min(1.6, this.ripple + Math.abs(jolt) * 0.5) * Math.exp(-h * 2.6);
      if (this.seep >= 1 && this.rng.next() < h * 2.4 * this.dripRate) {   // over her lips, a drop at a time
         Q e = path.at(path.entranceS);
         double sg = this.rng.next() < 0.5 ? 1 : -1, w = this.canals[this.hole].wAt(path, path.entranceS) * 0.8;
         this.parts.add(this.drip(e.x() + e.nx() * w * sg, e.y() + e.ny() * w * sg, 1.8, 1.4 + this.rng.next() * 1.5));
      }

      this.updateParticles(tip, r, h, gx, gy);
   }

   /// Cum is a thick, sticky liquid: blobs hold together, share their motion and cling to the walls and the glans. Pulling
   /// out drags the cum near the tip along; afterwards what is near her opening oozes out while deep cum stays. Cum that
   /// reaches the womb settles into a pool there. A canal packed full squeezes the excess back out along the shaft.
   void updateParticles(double tip, double r, double h, double gx, double gy) {
      Anatomy an = this.anatomy();
      Uterus u = this.liveUterus();
      List<Part> ps = this.parts;
      CPath vagPath = an.vag;
      double vk = Math.min(0.5, 10 * h) * 0.5;
      int size = ps.size();
      for (int i = 0; i < size; i++) {
         Part a = ps.get(i);
         if (a.mode == DRIP || a.film || a.pass || a.leak) {
            continue;
         }

         for (int j = i + 1; j < size; j++) {
            Part b = ps.get(j);
            if (a.mode != b.mode || b.film || b.pass || b.leak) {
               continue;
            }

            double ds = b.s - a.s, reach = (a.r + b.r) * 1.6;
            if (ds > reach || ds < -reach) {
               continue;
            }

            double du = b.u - a.u, d2 = ds * ds + du * du;
            if (d2 > reach * reach || d2 < 1e-6) {
               continue;
            }

            double d = Math.sqrt(d2), min = (a.r + b.r) * 0.72;
            double k = d < min ? (min - d) * 0.5 / d : -(d - min) * 3 * h / d;
            a.s -= ds * k;
            a.u -= du * k;
            b.s += ds * k;
            b.u += du * k;
            double dvs = (b.vs - a.vs) * vk, dvu = (b.vu - a.vu) * vk;
            a.vs += dvs;
            a.vu += dvu;
            b.vs -= dvs;
            b.vu -= dvu;
         }
      }

      // settled globs that overlap a lot merge into one bigger one, so load after load stays cheap
      this.mergeT += h;
      if (this.mergeT > 0.25) {
         this.mergeT = 0;
         for (int i = 0; i < size; i++) {
            Part a = ps.get(i);
            if (a.dead || a.mode == DRIP || a.film || a.age < 0.8 || Math.abs(a.vs) + Math.abs(a.vu) > 12) {
               continue;
            }

            for (int j = i + 1; j < size; j++) {
               Part b = ps.get(j);
               if (b.dead || b.mode != a.mode || b.film || b.age < 0.8 || Math.abs(b.vs) + Math.abs(b.vu) > 12) {
                  continue;
               }

               double ds = b.s - a.s, du = b.u - a.u, rr = Math.hypot(a.r, b.r);
               if (rr > 6.5 || ds * ds + du * du > Math.pow((a.r + b.r) * 0.45, 2)) {
                  continue;
               }

               double wa = a.r * a.r / (rr * rr);
               a.s = lerp(b.s, a.s, wa);
               a.u = lerp(b.u, a.u, wa);
               a.r = rr;
               a.shine = a.shine || b.shine;
               b.dead = true;
            }
         }
      }

      int active = this.hole;
      boolean out = tip < this.path().entranceS + 2, uOpen = active == VAG && tip >= vagPath.endS - 12 && this.uFill < 5;
      double ahead = 0;
      Part nearest = null;
      for (Part p : ps) {
         if (p.dead) {
            continue;
         }

         p.age += h;
         if (p.mode == DRIP) {
            p.vx += gx * h + this.sloshV * 2 * h;
            p.vy += gy * h;
            p.x += p.vx * h;
            p.y += p.vy * h;
            p.life -= h;
            continue;
         }

         double drag = Math.exp(-h * 7);
         p.vs *= drag;
         p.vu *= drag;
         if (p.mode == UTERUS) {
            p.uT += h;
            p.vs += (gx * u.ax + gy * u.ay) * 0.12 * h;
            p.vu += (gx * u.px + gy * u.py) * 0.12 * h;
            if (p.leak) {   // running back past his head toward her cervix
               p.vs = Math.min(p.vs, -50);
            }

            p.s += p.vs * h;
            p.u += p.vu * h;
            double lim = u.len * 0.8, hw = this.cavityHalf(u, p.s) - p.r * 0.4;
            double along = this.headIn - p.s;
            if (this.headIn > 0 && along >= 0) {   // not through his head: round it
               double half = this.prof(along, r, this.cfg.male.glansLength) + p.r * 0.45;
               if (Math.abs(p.u) < half) {
                  double sd = p.u >= 0 ? 1 : -1;
                  p.u = sd * half;
                  p.vu = sd * Math.max(sd * p.vu, 0);
               }
            }
            if (p.s > lim) {
               p.s = lim;
               p.vs *= -0.2;
            }

            if (Math.abs(p.u) > Math.max(0.5, hw)) {
               p.u = Math.signum(p.u) * Math.max(0.5, hw);
               p.vu *= -0.2;
            }

            if (!p.leak && p.uT > 0.35 && Math.abs(p.vs) < 30) {   // settles into the pool
               this.uPool += Math.PI * p.r * p.r;
               p.dead = true;
            } else if (p.s < 0) {
               p.mode = VAG;
               p.s = vagPath.endS - 1;
               p.vs = -Math.abs(p.vs);
               if (this.headIn > 0) {   // his shaft fills her canal: it squeezes down beside it
                  p.film = true;
                  p.side = p.u >= 0 ? 1 : -1;
                  p.r = Math.min(p.r, 2.4);
                  p.vs = -(60 + this.rng.next() * 40);
               }
            }

            continue;
         }

         CPath path = p.mode == ANAL ? an.rec : vagPath;
         Canal canal = this.canals[p.mode];
         boolean here = p.mode == active;
         double w = canal.wAt(path, p.s);
         if (p.film) {   // squeezed back along the shaft, in the gap between it and the wall
            p.vs = Math.min(p.vs, p.leak ? -60 : -22);
            p.s += p.vs * h;
            p.u = p.side * Math.max(0, w - p.r * 0.5);
         } else {
            if (here && !out && this.tipVel < -5) {
               if (p.s - tip < p.r + 3 && Math.abs(p.u) < r) {
                  p.vs = lerp(p.vs, this.tipVel, Math.min(1, 25 * h));   // stuck to the glans
               } else if (p.s < tip + 30) {
                  p.vs += this.tipVel * 1.5 * h * (1 - (p.s - tip) / 30);   // and a little suction behind it
               }
            }

            if (!here || out) {   // he is out: what is near the opening oozes out, deep cum stays
               double spill = this.cfg.spill, deep = (p.mode == ANAL ? 70 : (path.endS - path.entranceS) * 0.45) * Math.min(2.2, spill);
               Q q = path.at(p.s);
               p.vs = lerp(p.vs, -16 * Math.sqrt(spill) * (1 - smooth((p.s - path.entranceS) / deep)), Math.min(1, 3 * h));
               p.vs += (gx * q.tx() + gy * q.ty()) * 0.06 * h;
            }

            p.s += p.vs * h;
            p.u += p.vu * h;
            if (here && p.s < tip + p.r * 0.6 && p.s > tip - this.cfg.male.length && Math.abs(p.u) < r) {
               p.s = tip + p.r * 0.6;
               p.vs = Math.max(p.vs, 0);
            }

            // it gathers down the middle in uneven globs, and what touches a wall clings to it
            double lim = Math.max(0, w * (0.62 + 0.11 * Math.sin(p.s * 0.29) + 0.09 * Math.sin(p.s * 0.071 + 1.3)) - p.r * 0.6);
            p.vu -= p.u * 6 * h;
            if (Math.abs(p.u) >= lim) {
               p.u = Math.signum(p.u) * lim;
               p.vu *= -0.2;
               if (!p.pass) {
                  p.vs *= Math.exp(-h * 12);
               }
            }

            if (p.mode == VAG && p.s > path.endS - p.r) {
               if (here && active == VAG && this.uFill < 5 && p.pass && Math.abs(p.u) < 6) {
                  p.mode = UTERUS;
                  p.s = 2;
                  p.vs = Math.abs(p.vs) + 40;
                  p.uT = 0;
                  continue;
               }

               p.s = path.endS - p.r;
               p.vs = -Math.abs(p.vs) * 0.1;
            }

            if (p.s > path.endS - p.r) {
               p.s = path.endS - p.r;
               p.vs = 0;
            }

            if (here && !out && p.s > tip) {
               ahead += p.r * p.r * Math.PI;
               if (nearest == null || p.s < nearest.s) {
                  nearest = p;
               }
            }
         }

         if (p.s < path.entranceS) {   // out of her opening
            Q q = path.at(p.s);
            p.x = q.x() + q.nx() * p.u;
            p.y = q.y() + q.ny() * p.u;
            p.mode = DRIP;
            p.film = false;
            p.vx = -q.tx() * 14;
            p.vy = -q.ty() * 14;
            p.life = 2.2;
         }
      }

      // packed full ahead of the shaft with nowhere to go: the glob nearest the tip squeezes back past it
      if (nearest != null && !(active == VAG && uOpen)) {
         CPath path = this.path();
         Canal canal = this.canals[active];
         double end = active == ANAL ? Math.min(path.endS, tip + 140) : path.endS, room = 0;
         for (double s = tip; s < end; s += STEP) {
            room += canal.wAt(path, s) * 1.25 * 2 * STEP;
         }

         if (ahead > room * 1.3) {
            nearest.film = true;
            nearest.side = nearest.u >= 0 ? 1 : -1;
            nearest.s = tip - 2;
            nearest.vs = -22;
            nearest.r = Math.min(nearest.r, 1.7);
         }
      }

      ps.removeIf(p -> p.dead || p.mode == DRIP && p.life <= 0);
      double inU = this.uPool;
      for (Part p : ps) {
         if (p.mode == UTERUS) {
            inU += Math.PI * p.r * p.r;
         }
      }

      this.uFill += (inU / this.loadArea() - this.uFill) * Math.min(1, h * 4);
   }

   /// The uterus frame on the end of the vaginal canal, shoved up by deep hits.
   Uterus liveUterus() {
      Uterus u = this.anatomy().uterus.copy();
      double k = this.uPush * (this.cfg.deep ? 14 : 6);
      u.ox += u.ax * k;
      u.oy += u.ay * k;
      return u;
   }

   /// How far the womb has swollen with cum: grows with every load, slower and slower.
   double uGrow() {
      return this.uFill / (1 + 0.3 * this.uFill);
   }

   /// Half-width of the cavity at a from the cervix: an inverted triangle that widens as it fills; a condom tip (or the
   /// Warden's) pushed up into it stretches it round itself.
   double cavityHalf(Uterus u, double a) {
      double top = u.len * 0.78;
      double h = lerp(1.2, u.wid * (0.2 + 0.17 * this.uGrow()), smooth(a / top));
      if (a > top) {
         h *= Math.sqrt(Math.max(0, 1 - Math.pow((a - top) / (u.len * 0.14), 2)));
      }

      double[] c = this.resInU;
      if (c != null) {
         double d = a - c[0], rr = c[1] + 1.2;
         if (Math.abs(d) < rr) {
            h = Math.max(h, Math.sqrt(rr * rr - d * d));
         }

         if (a < c[0]) {
            h = Math.max(h, c[2] + 0.8);
         }
      }

      // his head in her womb (Warden, horse): stretched round its flare, and wider the fuller he pumps her
      if (this.headIn > 0 && a <= this.headIn + 6) {
         double along = this.headIn - a, room = 3 + 9 * this.uGrow();
         h = Math.max(h, along >= 0 ? this.prof(along, this.radius(), this.cfg.male.glansLength) + room : room * (1 + along / 6));
      }

      return h;
   }

   /// Outer half-width of the pear-shaped uterus body, always a wall's thickness round the cavity.
   double uterusHalf(Uterus u, double a) {
      double wd = u.wid * (1 + 0.12 * this.uGrow()), body = lerp(6, wd * 0.52, smooth(a / (u.len * 0.6)));
      double outer = a > u.len * 0.8 ? body * Math.sqrt(Math.max(0, 1 - Math.pow((a - u.len * 0.8) / (u.len * 0.25), 2))) : body;
      return a < u.len * 0.92 ? Math.max(outer, this.cavityHalf(u, a) + 5) : outer;
   }

   // ======================================== drawing ========================================
   interface UterusRadius {
      double at(Uterus u, double a);
   }

   XrayCanvas cv;
   Graphics2D ctx;
   AffineTransform baseT, local;
   double ppu;
   CPath line;
   Uterus uu;
   double cervixOpen, cheekLift;
   private int fxCount;
   /// The condom's effect (burning up / freezing, or a fire / ice condom's own look) drawn in place of its latex, or null.
   LatexDestroy latexEffect;
   boolean latexDestroying;
   float latexSeconds;
   int latexTint;

   void draw(XrayCanvas cv) {
      this.cv = cv;
      Anatomy an = this.anatomy();
      Cam cam = this.camera();
      this.baseT = AffineTransform.getScaleInstance(cv.w / (double)BASE_W, cv.h / (double)BASE_H);
      this.ctx = cv.begin(this.baseT);
      this.local = this.baseT;
      XrayHerLayers.drawBackground(this);
      AffineTransform t = new AffineTransform(this.baseT);
      t.translate(cam.ax, cam.ay);
      if (this.shake > 0.01) {
         t.translate(this.shake * 2.5 * Math.sin(this.t * 90), this.shake * 1.6 * Math.cos(this.t * 77));
      }

      t.scale(cam.scale, cam.scale);
      t.rotate(cam.rot);
      t.translate(-cam.ex, -cam.ey);
      this.setLocal(t);
      this.ppu = Math.hypot(t.getScaleX(), t.getShearY());
      double tip = this.tipS(), r = this.radius();
      boolean vag = this.hole == VAG;
      this.line = this.path();
      this.uu = this.liveUterus();
      // the cervix parts round the tip pressing into it, or round a condom's neck going through it
      this.cervixOpen = Math.max(Math.max(0.8, this.prof(tip - (this.line.endS - 6), r, this.cfg.male.glansLength) * 0.55),
         this.reservoir() ? this.resNeck() * this.resU : 0);
      this.cheekLift = this.bodyV * 0.01;
      this.her(() -> {
         XrayHerLayers.drawSkin(this);
         XrayHerLayers.drawGlow(this);
         XrayHerLayers.drawLumen(this);
         if (vag) {
            XrayHerLayers.drawUterus(this);
         }

         XrayFluidLayers.drawBubbles(this, an);
      });
      XrayHisLayers.drawShaft(this, tip, r);
      if (this.latex()) {
         XrayHisLayers.drawCondom(this, tip, r);
      }

      this.her(() -> {
         XrayHerLayers.drawWalls(this, tip);
         if (vag) {
            XrayHerLayers.drawCervix(this);
         }

         XrayHerLayers.drawSeep(this);
         XrayFluidLayers.drawCum(this);
         XrayFluidLayers.drawSparks(this);
         if (vag) {
            XrayHerLayers.drawCrest(this);
         }
      });
      XrayFluidLayers.drawDrops(this);
      XrayFluidLayers.drawFx(this, tip, r);
      this.post();
      cv.clipOval();
      this.drawFrame();
   }

   void setLocal(AffineTransform t) {
      this.local = t;
      this.ctx.setTransform(t);
   }

   /// Everything of hers rides the recoil shove along the thrust and the thrust jiggle (pushed along her canal and
   /// squashed a little); his parts don't.
   void her(Runnable fn) {
      AffineTransform base = this.local;
      Q e = this.line.at(this.line.entranceS);
      double fl = clamp(this.flesh, -2, 2);
      AffineTransform t = new AffineTransform(base);
      t.translate(e.tx() * (this.recoil + fl * 4.5), e.ty() * (this.recoil + fl * 4.5));
      double ang = Math.atan2(e.ty(), e.tx());
      t.translate(e.x(), e.y());
      t.rotate(ang);
      t.scale(1 + fl * 0.012, 1 - fl * 0.008);
      t.rotate(-ang);
      t.translate(-e.x(), -e.y());
      this.setLocal(t);
      fn.run();
      this.setLocal(base);
   }

   double px(double units) {
      return Math.max(0.3, units * this.ppu);
   }

   int litSide(Q q) {
      double[] s = this.cam.toScreen(q.nx(), q.ny());
      return s[0] * LIGHT_X + s[1] * LIGHT_Y >= 0 ? 1 : -1;
   }

   /// The flesh colours of the canal in view: glow, deep, slit, dark.
   int[] palette() {
      XrayCfg.Girl g = this.cfg.girl;
      return this.hole == ANAL
         ? new int[]{toned(g.rectGlow, g.skin), toned(mix(g.rectSlit, g.rectGlow, 0.45), g.skin), g.rectSlit, mix(g.rectSlit, 0x4a3c40, 0.6)}
         : new int[]{toned(g.glow, g.skin), toned(g.glowDeep, g.skin), g.lumen, mix(g.lumenDeep, 0x4a3c40, 0.55)};
   }

   Layer layer(String name) {
      return this.cv.layer(name, this.local);
   }

   /// A layer for strokes the canvas draws through a blur filter: composite it with [#done].
   Layer fx() {
      return this.cv.layer("fx" + (this.fxCount++ & 1), this.local);
   }

   void composite(Layer l, double blurUnits, double alpha, Mode mode) {
      this.cv.composite(l, blurUnits > 0 ? this.px(blurUnits) : 0, alpha, mode);
   }

   void composite(Layer l, double blurUnits, double alpha) {
      this.composite(l, blurUnits, alpha, Mode.NORMAL);
   }

   void done(Layer l, double blurUnits) {
      this.composite(l, blurUnits, 1);
   }

   /// Union of discs along a path: a tube that stays connected through any bend; `off` shifts it sideways.
   Discs stamp(CPath path, double s0, double s1, DoubleUnaryOperator r, DoubleUnaryOperator off) {
      Discs p = new Discs();
      for (double s = s0; s <= s1; ) {
         double rr = r.applyAsDouble(s);
         if (rr > 0.05) {
            Q q = path.at(s);
            double o = off == null ? 0 : off.applyAsDouble(s);
            p.add(q.x() + q.nx() * o, q.y() + q.ny() * o, rr);
         }

         s += clamp(rr * 0.5, 0.25, 1.5);
      }

      return p;
   }

   Discs stamp(CPath path, double s0, double s1, DoubleUnaryOperator r) {
      return this.stamp(path, s0, s1, r, null);
   }

   Discs stampUterus(UterusRadius r) {
      Uterus u = this.uu;
      Discs p = new Discs();
      for (double a = 0; a <= u.len * 1.05; ) {
         double rr = r.at(u, a);
         if (rr > 0.05) {
            p.add(u.ox + u.ax * a, u.oy + u.ay * a, rr);
         }

         a += clamp(rr * 0.5, 0.25, 1.5);
      }

      return p;
   }

   Path2D offsetLine(CPath path, double s0, double s1, DoubleUnaryOperator f) {
      Path2D p = new Path2D.Double();
      if (s1 <= s0) {
         return p;
      }

      for (double s = s0; s <= s1; s += STEP) {
         Q q = path.at(s);
         double o = f.applyAsDouble(s);
         if (s == s0) {
            p.moveTo(q.x() + q.nx() * o, q.y() + q.ny() * o);
         } else {
            p.lineTo(q.x() + q.nx() * o, q.y() + q.ny() * o);
         }
      }

      return p;
   }

   static void fill(Graphics2D g, Paint paint, java.awt.Shape shape) {
      g.setPaint(paint);
      g.fill(shape);
   }

   static void stroke(Graphics2D g, Paint paint, double width, java.awt.Shape shape) {
      g.setPaint(paint);
      XrayCanvas.width(g, width);
      g.draw(shape);
   }

   int[] background;
   String backgroundKey;

   static final Map<String, Object[]> SKIN_TILES = new HashMap<>();

   /// A layer composited inside a clip (the canvas clip applies to its `drawImage` too): the blurred layer is cut to
   /// the clip before it goes down.
   void compositeClipped(Layer l, double blurUnits, double alpha, Discs clip) {
      int[] src = blurUnits > 0 && this.px(blurUnits) >= 0.35 ? this.cv.blurred(l.px, this.px(blurUnits)) : l.px;
      this.cv.cover(clip.d, clip.n, this.local);
      int[] out = new int[src.length];
      for (int i = 0; i < src.length; i++) {
         int a = (int)((src[i] >>> 24) * this.cv.cov[i]);
         out[i] = a << 24 | src[i] & 0xFFFFFF;
      }

      XrayCanvas.blend(out, this.cv.main.px, (float)alpha, Mode.NORMAL);
   }

   /// The reservoir as discs [x, y, r] (neck first, then the blob), with its blob centre and radius and the neck's bend.
   record ResShape(List<double[]> discs, double bx, double by, double rb, double rn, double mx, double my, Q q) {
   }

   /// Embers rising off a blaze girl's insides; frost glints twinkling inside an ice girl.
   void stepSparks(double h) {
      double speed = Math.min(4, Math.abs(this.vel));
      XrayCfg.Girl g = this.cfg.girl;
      double[] up = this.camera().toLocal(0, -1);
      String kind = this.sp.sparks();
      if ("ember".equals(kind) && this.rng.next() < (5 + 22 * speed) * h) {
         this.spawnSpark(true, 0.8 + this.rng.next() * 0.9, 0.6 + this.rng.next() * 0.9, g);
      }

      if ("frost".equals(kind) && this.rng.next() < 8 * h) {
         this.spawnSpark(false, 0.7, 1.8 + this.rng.next() * 2.4, g);
      }

      for (Spark p : this.sparks) {
         p.life -= h;
         if (p.ember) {
            p.vx += up[0] * 45 * h;
            p.vy += up[1] * 45 * h;
            p.x += p.vx * h;
            p.y += p.vy * h;
         }
      }

      this.sparks.removeIf(p -> p.life <= 0);
      if (this.sparks.size() > 160) {
         this.sparks.subList(0, this.sparks.size() - 160).clear();
      }
   }

   void spawnSpark(boolean ember, double life, double r, XrayCfg.Girl g) {
      CPath p = this.path();
      double s = lerp(p.entranceS + 4, Math.min(p.endS, p.entranceS + 200), this.rng.next());
      Q q = p.at(s);
      double w = this.canals[this.hole].wAt(p, s);
      double u = (this.rng.next() < 0.5 ? -1 : 1) * (w + 2 + this.rng.next() * g.glowSize * 0.8);
      Spark sp = new Spark();
      sp.ember = ember;
      sp.x = q.x() + q.nx() * u;
      sp.y = q.y() + q.ny() * u;
      sp.vx = (this.rng.next() - 0.5) * 16;
      sp.vy = (this.rng.next() - 0.5) * 16;
      sp.life = sp.max = life;
      sp.r = r;
      this.sparks.add(sp);
   }

   /// Screen-space finish inside the window: soft bloom, and the rim shaded like the edge of a rounded lens.
   void post() {
      double b = this.cfg.fx.bloom, kx = this.baseT.getScaleX(), ky = this.baseT.getScaleY();
      if (b > 0) {
         this.cv.bloom(Math.max(1, this.cv.w / 60.0), b);
      }

      Layer f = this.cv.layer("rim", new AffineTransform());
      stroke(f.g, new Color(70, 20, 35, 128), kx * 16, new Ellipse2D.Double((OCX - ORX) * kx, (OCY - ORY) * ky, ORX * 2 * kx, ORY * 2 * ky));
      this.cv.composite(f, Math.max(1, kx * 7), 1, Mode.NORMAL);
   }

   /// The window's outline.
   void drawFrame() {
      Graphics2D g = this.cv.main.g;
      g.setTransform(this.baseT);
      XrayCanvas.alpha(g, 1);
      stroke(g, rgb(0x120a0e), 2, new Ellipse2D.Double(OCX - ORX, OCY - ORY, ORX * 2, ORY * 2));
   }
}
