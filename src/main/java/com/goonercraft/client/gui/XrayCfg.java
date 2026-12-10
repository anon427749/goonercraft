package com.goonercraft.client.gui;

import com.goonercraft.client.girl.ClientGirlTypes;

/// CLIENT: the settings of the live x-ray ([XraySim]): a port of `DEFAULT_CFG`, `WARDEN`, `PRESETS`, `SPECIES`,
/// `POSITIONS` and `CONDOMS` of the x-ray simulator (`tools/xray/simulator/index.html`), so the game draws exactly what the
/// Blockbench workbench previews (`tools/workbench/xray.js`). Lengths are canal units (the window is [XraySim#SPAN] of
/// them high for every girl), colours `0xRRGGBB`.
final class XrayCfg {
   static final class Girl {
      int skin = 0xf7e8e3, skinShade = 0xe9cbc5, skinDeep = 0xd3a5a2, gap = 0x5e3c42;
      int glow = 0xee93a5, glowDeep = 0xd0607c, lumen = 0xa32b4b, lumenDeep = 0x6c1530, cervix = 0xa3264a;
      int rectGlow = 0xdfa4b2, rectSlit = 0x8c3a57, labia = 0xf3b0bb, anus = 0x9e4862;
      double canalLength = 170, vagAngle = -62, vagCurve = 16, restRadius = 1.4, glowSize = 20, foldSize = 0.6, foldSpacing = 9;
      double tightness = 1, jiggle = 0.65, wetness = 0.8, uterusSize = 50, uterus = 0.85, septum = 14, jelly = 0;
      String species = "human";
      double analX = 74, analY = 6, rectumLength = 420, rectumRest = 1.4, analTightness = 1.6, analDepth = 160;
   }

   static final class Male {
      int skin = 0xefd6cd, shade = 0xd6afa5, dark = 0xb98a83, glans = 0xe9aeab, vein = 0xa97f95;
      double radius = 19, glansLength = 30, length = 174, veins = 1, throb = 0.07;
      boolean creature;
      /// A blaze rod, not him ([XrayCfg#applyRod]): a straight banded rod with a blunt end, glowing.
      boolean rod;
   }

   static final class Condom {
      int color = 0x62e07a, line = 0x22944a;
      double alpha = 0.16, tint = 0.65;
      /// A rainbow condom: the flag's stripes along the film ([XraySim#drawCondom]).
      boolean rainbow;

      Condom set(int color, double alpha, double tint, int line) {
         this.color = color;
         this.alpha = alpha;
         this.tint = tint;
         this.line = line;
         return this;
      }
   }

   static final class Cum {
      int fill = 0xffffff, shade = 0xe4dbe6, line = 0xcdb5c0;
      int pulses = 4, perPulse = 18;
      double interval = 0.6;
   }

   static final class Fx {
      double motionLines = 1, impacts = 1, drops = 1, shake = 0.6, squish = 1, recoil = 1, bloom = 0.22;
   }

   /// A stroke loop: shallowest and deepest depth, seconds per stroke, how hard it snaps in.
   static final class Stroke {
      double shallow, deep, period, snap;

      Stroke(double shallow, double deep, double period, double snap) {
         this.shallow = shallow;
         this.deep = deep;
         this.period = period;
         this.snap = snap;
      }
   }

   static final class Actions {
      double startDuration = 1.4, startTo = 0.45;
      Stroke slow = new Stroke(0.25, 0.75, 1.1, 1.4);
      Stroke fast = new Stroke(0.45, 1.04, 0.45, 1.9);
      double finishDepth = 1.0, throbPeriod = 0.5;
      double pullDelay = 0.35, pullDuration = 1.8, pullTo = -0.35;
      /// The deepest he is drawn ([XrayHud] clamps the scene's depth to it).
      double maxDepth = 1.04;
   }

   /// What a species changes inside her: ridged walls, a pattern through her flesh, a glow from within, a womb crest,
   /// particles, the colour of her drips (-1 = none).
   record Species(double ridges, String skin, int drip, int crest, int inner, double innerGlow, String sparks) {
   }

   static Species species(String name) {
      return switch (name) {
         case "reptile" -> new Species(1, "scales", -1, -1, -1, 0, null);
         case "insect" -> new Species(0.45, "honeycomb", 0xffc531, -1, -1, 0, null);
         case "demon" -> new Species(0, null, -1, 0xff3d9a, 0xff1f4f, 0.7, null);
         case "blaze" -> new Species(0, "embers", -1, -1, 0xff7a10, 0.85, "ember");
         case "ice" -> new Species(0, "frost", -1, -1, -1, 0, "frost");
         default -> new Species(0, null, -1, -1, -1, 0, null);
      };
   }

   /// Which way is down for her in a position: tilt (degrees) and whether her back is down.
   static double tilt(String position) {
      return switch (position) {
         case "standing" -> 12;
         case "missionary" -> -6;
         case "cowgirl" -> 16;
         default -> 0;
      };
   }

   static boolean flipY(String position) {
      return "missionary".equals(position) || "cowgirl".equals(position);
   }

   final Girl girl = new Girl();
   final Male male = new Male();
   final Condom condom = new Condom();
   final Cum cum = new Cum();
   final Fx fx = new Fx();
   final Actions actions = new Actions();
   boolean warden;
   /// Ellie's horse ([#applyHorse]).
   boolean horse;
   /// He goes on through her cervix into her womb (the Warden, the horse): her canal runs on into it, her womb stretches
   /// round his tip and his deep hits shove it, this far into it ([#wombReach], drawn at most [#wombCap], womb lengths).
   boolean deep;
   double wombReach = 0.45, wombCap = 0.75;
   /// Loads one finish of his leaves in her (the x-ray's count, [XrayHud]).
   int loads = 1;
   /// How much of it will not stay in her (1: as usual): with his tip in her womb a share runs back past his head and out
   /// while he cums, and pulling out lets her overfull womb and canal spill and drip this much faster.
   double spill = 1;

   /// A girl's preset (her anatomy and the skin sampled from her texture), with the Warden over it when `warden`.
   /// `name`: a girl id or asset folder (her preset by [ClientGirlTypes#xrayPreset]: the Enderwoman borrows Jenny's), or a
   /// preset name. The presets are the simulator's `PRESETS`, by girl id.
   static XrayCfg of(String name, boolean warden) {
      return of(name, warden, false);
   }

   /// ... and with Ellie's horse over it when `horse` ([#applyHorse]).
   static XrayCfg of(String name, boolean warden, boolean horse) {
      XrayCfg c = new XrayCfg();
      Girl g = c.girl;
      switch (ClientGirlTypes.xrayPreset(name)) {
         case "jenny" -> skin(g, 0xf8caa7, 0xe3ab86, 0xc88c68);   // human, 1.95 tall: the reference
         case "ellie" -> {   // tall, mature and curvy: long, roomy and very wet
            skin(g, 0xffe5d1, 0xf3cdb6, 0xdcae97);
            g.labia = 0xf2a9b5;
            canal(g, 222, -58, 20, 2.2, 0.9, 10, 0.7, 0.8, 0.95, 60, 16, 82, 1.6, 1.4, 165);
            c.fx.squish = 1.3;
            c.fx.recoil = 1.2;
         }
         case "bia" -> {   // shorter, brown skin: short and snug, very tight behind
            skin(g, 0x926240, 0x7a4f32, 0x5e3a24);
            g.gap = 0x2e1a12;
            g.labia = 0xc97f7f;
            g.anus = 0x6e2f3c;
            g.glow = 0xe9899b;
            g.glowDeep = 0xc4566f;
            canal(g, 148, -64, 14, 1, 0.8, 8, 1.45, 0.6, 0.7, 46, 13, 70, 1, 2.1, 150);
         }
         case "luna" -> {   // cat girl, pale cream: average depth, tight and strongly ribbed
            skin(g, 0xfeebdb, 0xf1d6c9, 0xddb3a6);
            g.glow = 0xf39fb0;
            g.glowDeep = 0xd96b88;
            g.labia = 0xf6b3bf;
            canal(g, 128, -62, 18, 0.7, 1.8, 6.5, 1.9, 0.7, 0.85, 40, 12, 72, 1.2, 1.8, 158);
         }
         case "allie" -> {   // cyan genie: deep, soft and stretchy, glowing
            skin(g, 0xb4eef7, 0x88d8ea, 0x5fbad6);
            g.gap = 0x173748;
            flesh(g, 0xf093c4, 0xc95b9c, 0x7e2466, 0x4d1241, 0x8a296f, 0xd6a3d6, 0x7b3478, 0xe9a7dc, 0x7a3b86);
            canal(g, 192, -60, 18, 1.7, 0.5, 10, 0.85, 0.75, 0.9, 54, 15, 78, 1.5, 1.4, 165);
            g.glowSize = 28;
         }
         case "bee" -> {   // tiny yellow bee: short, very tight, dripping wet (honey)
            g.species = "insect";
            skin(g, 0xfbe08e, 0xf0c768, 0xd4a347);
            g.gap = 0x3a2414;
            g.glow = 0xf59a8a;
            g.glowDeep = 0xd9646a;
            g.labia = 0xf4a98f;
            g.anus = 0x94505a;
            canal(g, 134, -66, 12, 0.9, 1.2, 7, 1.75, 0.55, 1, 44, 12, 64, 0.9, 2.3, 140);
         }
         case "kobold" -> {   // small purple kobold: short, tight and ridged, scaly
            g.species = "reptile";
            skin(g, 0xe3c6ec, 0xcba6d8, 0xa985bd);
            g.gap = 0x2c1a35;
            g.glow = 0xf08fb5;
            g.glowDeep = 0xcc5a8e;
            g.rectGlow = 0xe2a6c8;
            g.rectSlit = 0x86386c;
            g.labia = 0xefa6cc;
            g.anus = 0x8d4a83;
            canal(g, 140, -64, 14, 1, 2.4, 7, 1.6, 0.6, 0.8, 46, 12, 66, 1, 2, 150);
         }
         case "goblin" -> {   // smallest, sage green: shallowest and tightest, bouncy
            skin(g, 0xcfe0b4, 0xafc690, 0x8ea56f);
            g.gap = 0x25301c;
            g.labia = 0xdc9aa3;
            g.anus = 0x86505a;
            canal(g, 124, -66, 10, 0.8, 1, 7, 2, 0.8, 0.75, 42, 11, 62, 0.9, 2.4, 132);
            c.fx.squish = 1.3;
            c.fx.recoil = 1.4;
         }
         case "galath" -> {   // tall succubus, pale lavender with a crimson inside: deepest and loosest
            galath(g);
            c.fx.squish = 1.2;
         }
         case "amalyth" -> {   // Galath's build, the lavender skin of her texture
            galath(g);
            skin(g, 0xa898de, 0x8472c4, 0x6a5aa8);
            c.fx.squish = 1.2;
         }
         case "manglelie" -> {   // small, corrupted violet: short and tight
            g.species = "demon";
            skin(g, 0xece8f0, 0xd3cbdc, 0xb0a6c0);
            g.gap = 0x221a2c;
            flesh(g, 0xcf8fdc, 0x9d58b8, 0x5d2478, 0x391449, 0x62267c, 0xc99ad8, 0x64307c, 0xd9a3e3, 0x6f3a86);
            canal(g, 136, -64, 14, 0.9, 0.9, 8, 1.8, 0.7, 0.9, 44, 12, 64, 1, 2.2, 140);
            g.glowSize = 24;
         }
         case "slime" -> {   // lime jelly: see-through gel with bubbles, extra wobble; loose and stretchy
            g.species = "slime";
            skin(g, 0xd6f2b8, 0xb2dc90, 0x86c06a);
            g.gap = 0x22301d;
            flesh(g, 0x88cf6a, 0x4f9b3c, 0x2f6b2b, 0x1c4418, 0x3a7a30, 0xa2d78c, 0x3d7735, 0xa8dc8a, 0x4c8a3f);
            g.jelly = 1;
            g.jiggle = 0.85;
            g.uterus = 0.7;
            g.canalLength = 180;
            g.restRadius = 2.4;
            g.foldSize = 0.3;
            g.tightness = 0.55;
            g.wetness = 1;
            g.rectumRest = 2.2;
            g.analTightness = 0.9;
            c.fx.squish = 1.6;
            c.fx.recoil = 1.6;
         }
         case "blaze_girl" -> {   // tall nether girl, warm tan skin: hot inside, embers; average depth, snug
            g.species = "blaze";
            skin(g, 0xd49668, 0xb87a52, 0x93583a);
            g.gap = 0x2a120a;
            flesh(g, 0xff9466, 0xe2492c, 0x9c1c12, 0x5e0a06, 0xa8201a, 0xf39a70, 0x8a2a18, 0xef8d70, 0x8a3a26);
            canal(g, 190, -60, 18, 1.6, 1, 9, 1, 0.75, 0.85, 54, 15, 78, 1.4, 1.6, 160);
            g.glowSize = 24;
         }
         case "snow_girl" -> {   // small snow girl, icy white skin: cool lavender inside with frost; short and tight
            g.species = "ice";
            skin(g, 0xeef3fa, 0xd3ddeb, 0xaab9d2);
            g.gap = 0x1a2233;
            flesh(g, 0xdcb2ea, 0xb07ccf, 0x6a2f86, 0x3f1656, 0x7a3796, 0xd3b8e6, 0x6b3a88, 0xe2bfe9, 0x7b4d95);
            canal(g, 146, -64, 14, 1, 1, 8, 1.5, 0.6, 0.75, 46, 12, 68, 1, 2, 148);
         }
         case "amber" -> {   // the freckled archer, warm peach skin: Jenny's height, athletic and snug, quite wet
            skin(g, 0xffbf91, 0xf0a77a, 0xd48a60);
            g.labia = 0xf2a0a6;
            canal(g, 160, -62, 16, 1.2, 1.1, 9, 1.25, 0.7, 0.85, 50, 14, 74, 1.2, 1.8, 155);
         }
         case "elliot" -> {   // Ellie's brother, pale like her: only his ass (his scenes are anal), snug and deep, no womb
            skin(g, 0xffe5d1, 0xf3cdb6, 0xdcae97);
            g.anus = 0xb0566c;
            g.rectGlow = 0xeaa2b0;
            g.rectSlit = 0x8e3a52;
            canal(g, 160, -62, 16, 1.2, 1, 9, 1.2, 0.7, 0.6, 50, 14, 74, 1.1, 1.9, 170);
            g.uterus = 0;
         }
         case "villager_woman" -> skin(g, 0xe2b18e, 0xcc9672, 0xb07a58);   // Jenny's build, her texture's skin
         default -> {
         }
      }

      if (warden) {
         c.applyWarden();
      } else if (horse) {
         c.applyHorse();
      }

      return c;
   }

   /// ... and a blaze rod in her instead of him when `rod` ([#applyRod]).
   static XrayCfg of(String name, boolean warden, boolean horse, boolean rod) {
      XrayCfg c = of(name, warden, horse);
      if (rod) {
         c.applyRod();
      }

      return c;
   }

   /// A blaze rod her telekinesis works in her (the Blaze Girl's rod scene): straight and blunt, golden with darker
   /// bands, glowing hot; no veins, no throb, no load of its own.
   void applyRod() {
      Male m = this.male;
      m.rod = true;
      m.skin = 0xffd84a;
      m.shade = 0xf0a020;
      m.dark = 0x8a4a06;
      m.glans = 0xfff2a0;
      m.vein = 0xc0600c;
      m.radius = 15;
      m.glansLength = 6;
      m.length = 230;
      m.veins = 0;
      m.throb = 0;
      this.cum.pulses = 1;
      this.cum.perPulse = 1;
      this.fx.bloom = 0.6;
      this.fx.impacts = 1.2;
      this.actions.slow = new Stroke(0.2, 0.8, 1.1, 1.4);
      this.actions.fast = new Stroke(0.35, 1.0, 0.5, 1.9);
   }

   static void galath(Girl g) {
      g.species = "demon";
      skin(g, 0xefe4ee, 0xd8c6d8, 0xb7a0bb);
      g.gap = 0x241523;
      flesh(g, 0xec7a8c, 0xc2364f, 0x7d0f2a, 0x4a0618, 0x8a1430, 0xdc94a6, 0x7a1f3a, 0xe79aae, 0x7a2c44);
      canal(g, 220, -58, 22, 2.4, 1, 11, 0.6, 0.8, 1, 60, 16, 84, 2.4, 1, 175);
      g.glowSize = 30;
   }

   static void skin(Girl g, int skin, int shade, int deep) {
      g.skin = skin;
      g.skinShade = shade;
      g.skinDeep = deep;
   }

   static void flesh(Girl g, int glow, int glowDeep, int lumen, int lumenDeep, int cervix, int rectGlow, int rectSlit, int labia, int anus) {
      g.glow = glow;
      g.glowDeep = glowDeep;
      g.lumen = lumen;
      g.lumenDeep = lumenDeep;
      g.cervix = cervix;
      g.rectGlow = rectGlow;
      g.rectSlit = rectSlit;
      g.labia = labia;
      g.anus = anus;
   }

   static void canal(Girl g, double length, double angle, double curve, double rest, double fold, double foldSpacing, double tightness,
      double jiggle, double wetness, double uterusSize, double septum, double analX, double rectumRest, double analTightness, double analDepth) {
      g.canalLength = length;
      g.vagAngle = angle;
      g.vagCurve = curve;
      g.restRadius = rest;
      g.foldSize = fold;
      g.foldSpacing = foldSpacing;
      g.tightness = tightness;
      g.jiggle = jiggle;
      g.wetness = wetness;
      g.uterusSize = uterusSize;
      g.septum = septum;
      g.analX = analX;
      g.rectumRest = rectumRest;
      g.analTightness = analTightness;
      g.analDepth = analDepth;
   }

   /// The Warden form: a dark teal shaft with a glowing cyan tip, longer and thicker; rougher, and three loads of glowing
   /// light blue cum per finish (8 pulses of 27). Her canal grips him tighter. No condom fits him.
   void applyWarden() {
      Male m = this.male;
      m.skin = 0x123f4b;
      m.shade = 0x0b2c35;
      m.dark = 0x061a20;
      m.glans = 0x3fe6f0;
      m.vein = 0x3ff4ff;
      m.radius = 27;
      m.glansLength = 36;
      m.length = 236;
      m.veins = 1.6;
      m.throb = 0.12;
      this.cum.fill = 0x9ff8ff;
      this.cum.shade = 0x3fd2ea;
      this.cum.line = 0x1aa6c8;
      this.cum.pulses = 8;
      this.cum.interval = 0.45;
      this.cum.perPulse = 27;
      this.fx.shake = 1.2;
      this.fx.bloom = 0.55;
      this.fx.impacts = 1.5;
      this.actions.slow = new Stroke(0.2, 0.85, 1.0, 1.9);
      this.actions.fast = new Stroke(0.35, 1.12, 0.42, 2.8);
      this.girl.tightness *= 1.8;
      this.warden = true;
      this.deep = true;
      this.loads = 3;
   }

   /// Ellie's horse ([com.goonercraft.entity.EllieEntity#HORSE_SCENE]): a horse's shaft, mottled near black with a pink
   /// grey flared head ([Male#creature]), half again thicker and twice as long as a man's. He goes deep through her
   /// cervix and far into her womb on every hard stroke, and finishes in twelve big pulses, six loads that swell her womb
   /// and run back out of her. Her canal grips him hard; no condom fits him.
   void applyHorse() {
      Male m = this.male;
      m.skin = 0x4a3c40;
      m.shade = 0x342a2d;
      m.dark = 0x1d1618;
      m.glans = 0xa07e84;
      m.vein = 0x6a4f55;
      m.radius = 30;
      m.glansLength = 46;
      m.length = 360;
      m.veins = 0.7;
      m.throb = 0.15;
      m.creature = true;
      this.cum.pulses = 12;
      this.cum.interval = 0.38;
      this.cum.perPulse = 36;
      this.fx.shake = 1.5;
      this.fx.impacts = 1.8;
      this.fx.squish *= 1.5;
      this.fx.recoil *= 1.4;
      this.actions.slow = new Stroke(0.3, 1.22, 1.15, 2.2);
      this.actions.fast = new Stroke(0.5, 1.32, 0.5, 3.0);
      this.actions.finishDepth = 1.3;
      this.actions.maxDepth = 1.34;
      this.girl.tightness *= 2.2;
      this.horse = true;
      this.deep = true;
      this.wombReach = 0.8;
      this.wombCap = 1.0;
      this.loads = 6;
      this.spill = 3;
   }
}
