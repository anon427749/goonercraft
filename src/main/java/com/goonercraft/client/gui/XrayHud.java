package com.goonercraft.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.Main;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import java.io.Reader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/// CLIENT: the x-ray view (roadmap 5), a cut-away in the top right corner while the local player is in a penetration
/// scene. It runs the x-ray simulator live ([XraySim], ported from `tools/xray/simulator`), exactly as the Blockbench
/// workbench previews it (`tools/workbench/xray.js`): nothing pre-rendered, no frames to sync.
///
/// A scene file's `xray` block ([SceneDefinition.Xray]) picks her anatomy (`girl`), the hole, the position (which way is
/// down) and maps her steps to simulator actions. His depth is set from the scene every frame: in a loop it follows her
/// real strokes (the distance from her hole bone to the root of his dick, as a share of the stroke it makes over the last
/// [#DEPTH_WINDOW] seconds), spread over the loop's shallow..deep range of the simulator; where the bones show no
/// strokes (or `"sync": "markers"`) the thrust markers of her animation drive the simulator's own stroke curve. The start
/// pushes in over her step's animation, the finish holds him deep, and when her scene ends he pulls out.
///
/// Each girl keeps her canals per hole ([GirlState]): shut at first, opened as deep as he went, coated by her loads (one
/// load coats half the canal, two all of it, then it drips; the anal canal takes three). Five minutes without him in a
/// hole it closes up over the last minute and its loads are gone. Only a share of each shot reaches her womb, less the
/// further his tip is from her cervix; the womb holds it as a level liquid that sloshes. The Warden's load counts three
/// (light blue); a condom keeps the load, unless it tears: then it is one load in her. Her flesh follows her skin colour.
/// `X` toggles the view.
public class XrayHud {
   /// Saved: [com.goonercraft.ClientConfig#XRAY].
   public static boolean enabled() {
      return com.goonercraft.ClientConfig.XRAY.get();
   }

   /// How his depth was set last frame (for the scene test's trace).
   public static String lastSync = "";
   /// Where in a stroke loop he is deepest (the simulator's stroke: in over the first 42 %).
   private static final double DEEPEST = 0.42;
   /// Depth sync: seconds of samples that make up her stroke, and the smallest stroke (blocks) that counts as one.
   private static final double DEPTH_WINDOW = 2.5;
   private static final double MIN_STROKE = 0.02;
   public static final String[] HOLES = {"vagina", "fuckhole", "asshole", "asshole2"};
   public static final String[] DICK_ROOTS = {"shaft", "cock"};
   /// The root of Ellie's horse's dick in her model (its pack bones are prefixed `horse_`): his strokes are measured on
   /// it, not on the player's (hidden while he rides).
   public static final String[] HORSE_DICK_ROOTS = {"horse_shaft", "horse_cock2"};
   /// The picture's size: the workbench's window (96 x 166 pixels, shown pixel for pixel, scaled up).
   static final int FW = 96, FH = 166;
   /// What one load coats of her canal: both holes hold [com.goonercraft.entity.CumLeak#LIMIT] loads before it runs
   /// out of her (as in the world); the seconds the flow takes for all of it.
   static final double COAT = 1.0 / com.goonercraft.entity.CumLeak.LIMIT, COAT_ANAL = COAT, SEEP_SECONDS = 9;
   /// Left alone this long a hole is shut and empty again; closing takes the last minute.
   static final double RESET_SECONDS = 300, CLOSE_SECONDS = 60;
   static final Identifier TEXTURE = Identifier.withDefaultNamespace("dynamic/goonercraft_xray");
   /// Animation name -> marker name -> times (s), from every animation file; loaded on first use.
   private static Map<String, Map<String, List<Double>>> markers;
   /// Every girl's x-ray state, by her UUID (so it outlives her client entity being reloaded; not saved).
   static final Map<UUID, GirlState> STATES = new HashMap<>();

   /// A hole's loads, how far they coat it, and its five minute clock.
   static final class HoleState {
      int loads;
      double seep, idle;
      boolean leak;
   }

   /// A girl's simulator and her two holes' bookkeeping (the workbench's `X` and `away`).
   static final class GirlState {
      XraySim sim;
      String cfgKey;
      final HoleState[] holes = {new HoleState(), new HoleState()};
      long last;
      String sceneKey;
      String finishKey;
      double cumTime;
      int pulsesThis;
   }

   private XrayCanvas canvas;
   /// When the picture was last drawn, and for whom.
   private long drawn;
   private GirlState drawnState;
   static final long REDRAW_NANOS = 1_000_000_000L / 30;
   private net.minecraft.client.renderer.texture.DynamicTexture texture;
   private String stepKey;
   private long stepStart;
   /// The girl he is pulling out of after her scene ended; null when none.
   private GirlState pulling;
   private GirlState lastState;
   /// Depth sync samples of the current step: (seconds, distance).
   private final ArrayDeque<double[]> depthSamples = new ArrayDeque<>();
   /// When her step last changed (seconds, the depth samples' clock): samples from before it are dropped once the new
   /// step has shown a stroke of its own, so the sync carries on through slow <-> fast instead of starting over.
   private double depthStepChange = -1.0;

   public static void toggle() {
      com.goonercraft.ClientConfig.XRAY.set(!enabled());
      com.goonercraft.ClientConfig.XRAY.save();
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         mc.player.sendOverlayMessage(Component.translatable(enabled() ? "goonercraft.xray.on" : "goonercraft.xray.off"));
      }
   }

   /// Dev trailer shots: not drawn while set.
   public static boolean hiddenForCapture;

   @SubscribeEvent
   public void onRenderGameOverlay(RenderGuiLayerEvent.Post event) {
      if (hiddenForCapture) {
         return;
      }

      if (PortGuiLayers.isTextLayer(event) && enabled()) {
         this.draw(event.getGuiGraphics(), event.getPartialTick().getGameTimeDeltaPartialTick(false));
      }
   }

   void draw(GuiGraphicsExtractor g, float partialTicks) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.level == null) {
         return;
      }

      BaseGirlEntity girl = partnerGirl(mc.player.getUUID());
      SceneDefinition scene = girl == null ? null : girl.runningScene();
      SceneDefinition.Xray xray = scene == null ? null : scene.xray;
      SceneDefinition.Step step = xray == null ? null : scene.stepOf(girl.getCurrentAction());
      String simAction = step == null ? null : xray.steps.get(step.name);
      long now = System.nanoTime();
      if (simAction == null) {
         // her scene is over (or between x-ray steps): he pulls out once, then the view closes
         if (this.lastState != null && this.pulling == null && this.stepKey != null) {
            this.pulling = this.lastState;
            this.pulling.sim.setAction("pullout");
         }

         this.stepKey = null;
         if (this.pulling != null) {
            GirlState st = this.pulling;
            double dt = this.advance(st, now);
            this.bookkeeping(st, dt, false, null);
            st.sim.step(Math.max(dt, 1.0 / 240));
            st.sim.latexEffect = null;
            this.render(g, st, 0);
            XrayCfg.Actions a = st.sim.cfg.actions;
            if (st.sim.actionT > a.pullDelay + a.pullDuration + 1.2) {
               this.pulling = null;
               this.lastState = null;
            }
         }

         return;
      }

      this.pulling = null;
      String key = girl.getId() + "|" + scene.id + "|" + step.name;
      String scenePart = girl.getId() + "|" + scene.id + "|";
      if (!key.equals(this.stepKey)) {
         if (this.stepKey == null || !this.stepKey.startsWith(scenePart)) {   // another girl / scene: start over
            this.depthSamples.clear();
            this.depthStepChange = -1.0;
         } else {
            this.depthStepChange = now / 1.0E9;
         }

         this.stepKey = key;
         this.stepStart = now;
      }

      // a position named `...horse`: Ellie's horse is in her (XrayCfg#applyHorse); no condom of his fits it
      boolean horse = xray.position.endsWith(HORSE);
      // a position named `...rod`: one of the Blaze Girl's rods is in her, not him (XrayCfg#applyRod)
      boolean rod = !horse && xray.position.endsWith(ROD);
      int condom = horse || rod ? -1 : girl.getEntityData().get(BaseGirlEntity.CONDOM);
      boolean warden = !horse && !rod && (condom == BaseGirlEntity.CONDOM_WARDEN || com.goonercraft.potion.WardenForm.active(mc.player)
         || xray.position.endsWith("warden"));
      GirlState st = this.state(girl, xray, warden, horse, rod);
      this.lastState = st;
      XraySim sim = st.sim;
      double dt = this.advance(st, now);
      int hole = "anal".equals(xray.hole) ? XraySim.ANAL : XraySim.VAG;
      String position = xray.position.endsWith("warden") ? xray.position.substring(0, xray.position.length() - 6)
         : horse ? xray.position.substring(0, xray.position.length() - HORSE.length())
         : rod ? xray.position.substring(0, xray.position.length() - ROD.length()) : xray.position;
      sim.framing(hole, position);
      if (!"manual".equals(sim.action)) {
         sim.setAction("manual");
      }

      lookOf(sim.cfg.condom, girl.getEntityData().get(BaseGirlEntity.CONDOM_LOOK));
      this.condom(st, condom, scenePart, "finish".equals(simAction));
      // his depth, from the scene
      double depth = Math.max(-0.4, Math.min(sim.cfg.actions.maxDepth, this.depthFor(st, girl, xray, simAction, partialTicks, now)));
      sim.manualTarget = depth;
      sim.vel = dt > 0 ? (depth - sim.depth) / dt : 0;
      sim.depth = depth;
      this.bookkeeping(st, dt, true, simAction);
      sim.step(Math.max(dt, 1.0 / 240));
      Effect effect = latexEffect(girl);
      sim.latexEffect = effect == null ? null : effect.draw();
      sim.latexDestroying = effect != null && effect.destroying();
      sim.latexSeconds = effect == null ? 0 : effect.seconds();
      sim.latexTint = latexTint(girl);
      if (sim.latexTint == 0) {
         sim.latexTint = PLAIN_TINT;
      }

      this.render(g, st, hurtTint(girl, mc.player.hurtTime));
   }

   /// The clock of a girl's view: this frame's step (capped), and every second she was not watched runs her holes' five
   /// minutes on (he wasn't in her all that time).
   double advance(GirlState st, long now) {
      double real = st.last == 0L ? 0.0 : (now - st.last) / 1.0E9;
      st.last = now;
      if (real > 0.25) {
         for (int h = 0; h < 2; h++) {
            this.idle(st, h, real);
         }

         return 0.05;
      }

      return Math.min(real, 0.05);
   }

   /// An x-ray position ending in this ("missionaryhorse"): Ellie's horse in her ([XrayCfg#applyHorse]).
   static final String HORSE = "horse";
   /// An x-ray position ending in this ("doggyrod"): a blaze rod in her, its strokes measured on it ([#ROD_ROOTS]).
   static final String ROD = "rod";
   public static final String[] ROD_ROOTS = {"rod1"};

   /// Her state, (re)built for her anatomy, the Warden or the horse, and her skin; her canals and loads carry over.
   GirlState state(BaseGirlEntity girl, SceneDefinition.Xray xray, boolean warden, boolean horse) {
      return this.state(girl, xray, warden, horse, false);
   }

   /// ... or a blaze rod in her (`rod`).
   GirlState state(BaseGirlEntity girl, SceneDefinition.Xray xray, boolean warden, boolean horse, boolean rod) {
      GirlState st = STATES.computeIfAbsent(girl.getUUID(), u -> new GirlState());
      int skin = skin(girl, xray);
      String cfgKey = xray.girl + "|" + warden + "|" + horse + "|" + rod + "|" + skin;
      if (!cfgKey.equals(st.cfgKey)) {
         XrayCfg cfg = XrayCfg.of(xray.girl, warden, horse, rod);
         XrayCfg.Girl gc = cfg.girl;
         if (skin != gc.skin) {   // her own skin: the shades follow it
            gc.skinShade = XraySim.mix(skin, 0, 0.12);
            gc.skinDeep = XraySim.mix(skin, 0, 0.28);
            gc.skin = skin;
         }

         if (st.sim == null) {
            st.sim = new XraySim(cfg, 1);
         } else {
            st.sim.setCfg(cfg);
         }

         st.cfgKey = cfgKey;
      }

      return st;
   }

   /// Her skin colour: sampled from her texture (the simulator's presets); a scene that borrows another girl's anatomy
   /// keeps her own skin, a goblin's comes from her model code, and a born girl is tanned by her genes.
   static int skin(BaseGirlEntity girl, SceneDefinition.Xray xray) {
      int skin = XrayCfg.of(xray.girl, false).girl.skin;
      int own = com.goonercraft.client.girl.ClientGirlTypes.xraySkin(girl.sceneFolder());
      if (own >= 0) {
         skin = own;
      }

      if (girl instanceof com.goonercraft.entity.api.IGoblin) {
         try {
            net.minecraft.core.Vec3i c = com.goonercraft.client.renderer.GoblinRenderer.getSkinColor(
               com.goonercraft.entity.AbstractNpcOnlyEntity.getModelCodeParts(girl)[7]);
            skin = c.getX() << 16 | c.getY() << 8 | c.getZ();
         } catch (RuntimeException ignored) {
         }
      }

      com.goonercraft.entity.Genes genes = com.goonercraft.entity.Genes.COLOURS ? com.goonercraft.entity.Genes.of(girl) : null;
      if (genes != null && genes.tan() < 1.0F) {   // darker and warmer, as GeneTextures tans her texture
         float tan = genes.tan();
         skin = XrayCanvas.channel((skin >> 16 & 0xFF) * tan) << 16 | XrayCanvas.channel((skin >> 8 & 0xFF) * (float)Math.pow(tan, 1.25)) << 8
            | XrayCanvas.channel((skin & 0xFF) * (float)Math.pow(tan, 1.6));
      }

      return skin;
   }

   /// The condom on him this scene: its loads from earlier scenes swell the reservoir from the first stroke; torn at the
   /// finish, the reservoir pops into her; burnt up / shattered it is gone (bare). The Warden's holds nothing (bare).
   void condom(GirlState st, int condom, String scenePart, boolean finish) {
      XraySim sim = st.sim;
      String variant = condom == BaseGirlEntity.CONDOM_TORN ? "torn"
         : condom >= 0 && condom <= 4 || condom == BaseGirlEntity.CONDOM_BURNING || condom == BaseGirlEntity.CONDOM_FREEZING ? "condom" : "bare";
      boolean newScene = !scenePart.equals(st.sceneKey);
      st.sceneKey = scenePart;
      if (!finish && condom >= 0 && condom <= 4) {   // at the finish the server has already counted this load
         sim.prefill = condom;
      }

      if (newScene || !variant.equals(sim.variant)) {
         boolean keep = !newScene && "torn".equals(variant) && "condom".equals(sim.variant);   // it tears: what is in it stays, to pop
         sim.variant = variant;
         if (!keep) {
            sim.emptyCondom();
         }
      }
   }

   /// The look of his condom ([BaseGirlEntity#CONDOM_LOOK] `kind|rgb`): fire red, ice blue, its dye, or plain green.
   static void lookOf(XrayCfg.Condom c, String look) {
      String[] parts = look.split("[|]", -1);
      c.rainbow = "rainbow".equals(parts[0]);
      if ("fire".equals(parts[0])) {
         c.set(0xf0542a, 0.3, 0.6, 0x98260e);
      } else if ("ice".equals(parts[0])) {
         c.set(0xa6e6ff, 0.22, 0.6, 0x3c8cc0);
      } else if ("rainbow".equals(parts[0])) {
         c.set(0xffed00, 0.3, 0.7, 0x5a2a6e);   // the stripes go over this ([XraySim#drawCondom])
      } else if (parts.length > 1 && !parts[1].isEmpty() && !"-1".equals(parts[1])) {
         int dye;
         try {
            dye = Integer.parseInt(parts[1]) & 0xFFFFFF;
         } catch (NumberFormatException e) {
            dye = 0x62e07a;
         }

         boolean dark = XraySim.brightness(dye) < 0.2;   // a black one mostly hides what is under it, like the simulator's
         c.set(dye, dark ? 0.86 : 0.2, dark ? 0 : 0.6, XraySim.mix(dye, 0, 0.45));
      } else {
         c.set(0x62e07a, 0.16, 0.65, 0x22944a);
      }
   }

   /// His depth this frame, in the simulator's terms (0 = his tip at her opening, 1 = as deep as he goes in her).
   double depthFor(GirlState st, BaseGirlEntity girl, SceneDefinition.Xray xray, String simAction, float partialTicks, long now) {
      XrayCfg.Actions a = st.sim.cfg.actions;
      double since = (now - this.stepStart) / 1.0E9;
      Double model = xray.modelSync ? this.modelDepth(st, girl, xray) : xray.position.endsWith(ROD) ? this.rodDepth(st, girl) : null;
      if (model != null) {   // the model itself, every step: the start, his strokes, the finish and any pull out
         return "finish".equals(simAction) && model > 0.6 ? model + 0.015 * st.sim.throbAmt : model;
      }

      switch (simAction) {
         case "start": {   // in over her step's animation, on the simulator's start curve
            double p = Action.getActionLength(girl) > 0.0F ? Action.getActionTimeScale(girl, partialTicks) : Math.min(1.0, since / a.startDuration);
            lastSync = String.format(java.util.Locale.ROOT, "start p=%.2f", p);
            return a.startTo * (1 - Math.pow(1 - p, 3));
         }
         case "slow":
         case "fast": {
            XrayCfg.Stroke stroke = "slow".equals(simAction) ? a.slow : a.fast;
            Double deep = xray.depthSync ? this.depthDeep(girl, now, xray.position.endsWith(HORSE) ? HORSE_DICK_ROOTS
               : xray.position.endsWith(ROD) ? ROD_ROOTS : DICK_ROOTS) : null;
            double markerPhase = this.loopPhase(girl, xray, partialTicks);
            double d = deep != null ? deep : XraySim.strokeCurve(markerPhase, stroke.snap);
            lastSync = String.format(java.util.Locale.ROOT, "%s depth=%s markers=%.2f samples=%d", simAction,
               deep == null ? "-" : String.format(java.util.Locale.ROOT, "%.2f", deep), markerPhase, this.depthSamples.size()) + this.depthRange();
            return XraySim.lerp(stroke.shallow, stroke.deep, d);
         }
         case "finish":
            lastSync = "finish";
            return a.finishDepth + 0.012 * Math.max(0, Math.sin(2 * Math.PI * since / a.throbPeriod)) + 0.015 * st.sim.throbAmt;
         default:
            lastSync = simAction;
            return 0.5;
      }
   }

   /// The workbench's load and clock rules (`cum()` in xray.js) for the hole in use, and the other hole's clock.
   void bookkeeping(GirlState st, double dt, boolean inHer, String simAction) {
      XraySim sim = st.sim;
      HoleState hs = st.holes[sim.hole];
      if ("finish".equals(simAction)) {
         if (st.finishKey == null) {   // a new finish: another load (finish steps in a row are one)
            st.finishKey = this.stepKey;
            st.cumTime = 0;
            st.pulsesThis = 0;
         }

         st.cumTime += dt;
         int max = sim.cfg.cum.pulses;
         if (st.pulsesThis < max && st.cumTime >= sim.cfg.cum.interval * (st.pulsesThis + 1)) {
            st.pulsesThis++;
            sim.pulseIdx = st.pulsesThis;
            sim.pulse();
            if (st.pulsesThis == max) {   // the whole load is delivered
               if (sim.cfg.warden || sim.cfg.horse) {   // no condom on him: his loads (3, the horse's 6)
                  hs.loads += sim.cfg.loads;
               } else if (!sim.latex() || "torn".equals(sim.variant)) {   // bare, or the condom popped: one load in her
                  hs.loads += 1;
               }
            }
         }
      } else if (simAction != null) {
         st.finishKey = null;
      }

      // he is in her, or the clock runs: she drips less and less, and after five minutes she is back to how she was
      if (inHer) {
         hs.idle = 0;
      } else {
         this.idle(st, sim.hole, dt);
      }

      this.idle(st, 1 - sim.hole, dt);   // the other hole's clock runs too
      sim.dripRate = Math.max(0, 1 - hs.idle / RESET_SECONDS);
      double closing = closing(hs);
      double coated = Math.min(1, hs.loads * (sim.hole == XraySim.ANAL ? COAT_ANAL : COAT));
      if (hs.seep < coated && closing <= 0) {
         hs.seep = Math.min(coated, hs.seep + dt / SEEP_SECONDS);
      }

      hs.leak = hs.seep >= 1;
      sim.seep = hs.seep * (1 - closing);
   }

   static double closing(HoleState hs) {
      return Math.max(0, Math.min(1, (hs.idle - (RESET_SECONDS - CLOSE_SECONDS)) / CLOSE_SECONDS));
   }

   /// `dt` seconds without him in a hole: over the last minute it closes up and its pool fades, at five minutes it is
   /// shut and empty.
   void idle(GirlState st, int hole, double dt) {
      XraySim sim = st.sim;
      HoleState hs = st.holes[hole];
      XraySim.Canal canal = sim.canals[hole];
      boolean open = false;
      if (canal.open != null) {
         for (double v : canal.open) {
            if (v > 0) {
               open = true;
               break;
            }
         }
      }

      if (hs.loads <= 0 && hs.seep <= 0 && !open) {   // untouched: nothing to count down
         hs.idle = 0;
         return;
      }

      hs.idle += dt;
      if (hs.idle >= RESET_SECONDS) {
         if (canal.open != null) {
            java.util.Arrays.fill(canal.open, 0);
         }

         sim.parts.removeIf(p -> p.mode == hole || hole == XraySim.VAG && p.mode == XraySim.UTERUS);
         if (hole == XraySim.VAG) {
            sim.uPool = 0;
            sim.uFill = 0;
         }

         hs.loads = 0;
         hs.seep = 0;
         hs.leak = false;
         hs.idle = 0;
         return;
      }

      double closing = closing(hs);
      if (closing > 0 && canal.open != null) {
         for (int i = 0; i < canal.open.length; i++) {
            canal.open[i] = Math.min(canal.open[i], 1 - closing);
         }

         if (hole == XraySim.VAG) {
            sim.uPool *= Math.max(0, 1 - dt / Math.max(0.05, RESET_SECONDS - hs.idle));
         }
      }
   }

   /// Draws her simulator into the picture and the picture into the top right corner (about 40 % of the screen height).
   void render(GuiGraphicsExtractor g, GirlState st, int flash) {
      if (this.canvas == null) {
         double kx = FW / (double)XraySim.BASE_W, ky = FH / (double)XraySim.BASE_H;
         this.canvas = new XrayCanvas(FW, FH, XraySim.OCX * kx, XraySim.OCY * ky, XraySim.ORX * kx, XraySim.ORY * ky);
      }

      long now = System.nanoTime();
      com.mojang.blaze3d.platform.NativeImage image = this.texture == null ? null : this.texture.getPixels();
      if (image == null || now - this.drawn >= REDRAW_NANOS || st != this.drawnState) {
         // the picture is redrawn 30 times a second (a software render of a few dozen layers); the simulator runs every frame
         try {
            st.sim.draw(this.canvas);
         } catch (RuntimeException e) {
            Main.LOGGER.warn("X-ray: drawing failed", e);
            return;
         }

         this.drawn = now;
         this.drawnState = st;
         if (image == null) {
            this.texture = new net.minecraft.client.renderer.texture.DynamicTexture(() -> "goonercraft_xray", FW, FH, true);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, this.texture);
            image = this.texture.getPixels();
         }

         int[] px = this.canvas.main.px;
         for (int y = 0; y < FH; y++) {
            for (int x = 0; x < FW; x++) {
               image.setPixel(x, y, px[y * FW + x]);
            }
         }

         this.texture.upload();
      }

      float scale = g.guiHeight() * 0.4F / FH;
      float x = g.guiWidth() - FW * scale - 6.0F;
      g.pose().pushMatrix();
      g.pose().translate(x, 6.0F);
      g.pose().scale(scale, scale);
      g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, 0, 0, 0.0F, 0.0F, FW, FH, FW, FH, 0xFFFFFFFF);
      if (flash != 0) {   // the damage flash: the picture again in its colour over itself
         g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, 0, 0, 0.0F, 0.0F, FW, FH, FW, FH, flash);
      }

      g.pose().popMatrix();
   }

   /// The flash over the cut when her heat / cold hurts him (each damage tick of `CondomElements`): red in the blaze
   /// girl, frost blue in the snow girl, fading with his hurt time; 0 for none.
   static int hurtTint(BaseGirlEntity girl, int hurtTime) {
      String element = com.goonercraft.girl.GirlTypes.element(girl);
      boolean blaze = "fire".equals(element);
      if (hurtTime <= 0 || !blaze && !"ice".equals(element)) {
         return 0;
      }

      int alpha = (int)(150.0F * hurtTime / 10.0F);
      return alpha << 24 | (blaze ? 0xFF3018 : 0x9ADCFF);
   }

   /// Where in a stroke loop she is (0..1) by her thrust markers: between two markers the loop runs once, the marker
   /// itself its deepest point. No marker: one stroke per animation loop.
   double loopPhase(BaseGirlEntity girl, SceneDefinition.Xray xray, float partialTicks) {
      GirlAnimationController.PortAnimation animation = girl.actionController == null ? null : girl.actionController.getCurrentAnimation();
      if (animation == null || animation.animationLength <= 0.0) {
         return 0.0;
      }

      double length = animation.animationLength / 20.0;
      double t = (Action.getActionTick(girl, partialTicks) / 20.0) % length;
      if (t < 0.0) {
         t += length;
      }

      List<Double> thrusts = thrusts(animation.animationName, xray.thrust);
      double phase;
      if (thrusts.isEmpty()) {
         phase = t / length;
      } else {
         double previous = thrusts.get(thrusts.size() - 1) - length;
         double next = thrusts.get(0) + length;
         for (double time : thrusts) {
            if (time <= t) {
               previous = time;
            } else {
               next = time;
               break;
            }
         }

         phase = (t - previous) / Math.max(1.0E-3, next - previous);
      }

      double loop = (DEEPEST + phase) % 1.0;
      return loop < 0.0 ? loop + 1.0 : loop;
   }

   /// How deep in her stroke he is now (0 = its shallow end, 1 = its deepest), from the distance between her hole bone
   /// and the root of his dick over her last strokes; null while that shows no stroke yet.
   Double depthDeep(BaseGirlEntity girl, long now, String[] roots) {
      Vec3 hole = boneOffset(girl, HOLES);
      Vec3 root = boneOffset(girl, roots);
      if (hole == null || root == null) {
         return null;
      }

      double distance = hole.distanceTo(root);
      double t = now / 1.0E9;
      this.depthSamples.addLast(new double[]{t, distance});
      while (this.depthSamples.size() > 1 && this.depthSamples.peekFirst()[0] < t - DEPTH_WINDOW) {
         this.depthSamples.removeFirst();
      }

      // a new step (slow -> fast): keep the old samples until the new ones span a stroke (fast strokes are ~0.45 s)
      if (this.depthStepChange >= 0.0 && t - this.depthStepChange > 0.6) {
         while (this.depthSamples.size() > 1 && this.depthSamples.peekFirst()[0] < this.depthStepChange) {
            this.depthSamples.removeFirst();
         }

         this.depthStepChange = -1.0;
      }

      double min = Double.MAX_VALUE;
      double max = -Double.MAX_VALUE;
      for (double[] sample : this.depthSamples) {
         min = Math.min(min, sample[1]);
         max = Math.max(max, sample[1]);
      }

      if (max - min < MIN_STROKE) {
         return null;
      }

      return Math.max(0.0, Math.min(1.0, (max - distance) / (max - min)));
   }

   private String depthRange() {
      double min = Double.MAX_VALUE;
      double max = -Double.MAX_VALUE;
      for (double[] sample : this.depthSamples) {
         min = Math.min(min, sample[1]);
         max = Math.max(max, sample[1]);
      }

      return this.depthSamples.isEmpty() ? "" : String.format(java.util.Locale.ROOT, " range=%.3f-%.3f", min, max);
   }

   /// His dick against her body, measured on the model: `in` = the share of his length inside her (0..1, see
   /// [#share]), `along` / `off` = her hole bone on his dick (pixels from his root along it, and off its line), `tip` =
   /// his length (pixels).
   public record Reach(double in, double along, double off, double tip) {
   }

   /// Points sampled along his dick, root to tip; gaps (samples) in her that still count as one stretch of her (the
   /// hollows between her cubes); samples his tip may poke out of her and still be in her; samples from his root within
   /// which he is all the way in although his tip pokes out through her far side (the deepest thrusts).
   static final int DICK_SAMPLES = 60, GAP = 12, TIP_OUT = 6, ROOT_IN = 8;
   /// The girl whose body the view measures (`"sync": "model"`) and the bones that may be her hole; her renderer measures
   /// right after drawing her ([#afterRender]), since the bones of a model are shared by every girl of her kind.
   private static BaseGirlEntity measureGirl;
   private static List<String> measureHoles = List.of();
   private static Reach measured;
   private static long measuredAt;
   /// For the scene test's trace: which of his samples were in her (root to tip) and how many of her cubes counted.
   static String measuredPattern = "";
   /// His dick in his `cock` bone's own space (blocks): the centre of its cross section (x, y) and its tip (along -z),
   /// read once per model from the cubes of `shaft` (and all under it), or the `cock` bone's own when there is no shaft.
   private static final Map<PortBone, double[]> DICKS = new java.util.WeakHashMap<>();

   /// CLIENT, right after a girl is drawn: measures him in her if the view wants her.
   public static void afterRender(BaseGirlEntity girl) {
      if (girl == measureGirl) {
         try {
            measured = reach(girl, measureHoles);
            measuredAt = System.nanoTime();
         } catch (RuntimeException e) {
            measured = null;
         }
      }
   }

   /// How much of him is in her: points along his dick tested against every cube of her hips (the `hip` bone above her
   /// hole and all under it: her pussy, rear and cheeks, not her legs, nor a bed or a prop). Exactly what the model
   /// shows, from any side: hidden in her or not, however her hips turn while he strokes (an off-line stroke, a
   /// reverse cowgirl's roll), and nothing while he rubs on her before going in.
   static Reach reach(BaseGirlEntity girl, List<String> holes) {
      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      PortBone cock = processor == null ? null : processor.getBone("cock");
      PortBone hole = null;
      for (String name : holes) {
         if (processor != null && processor.getBone(name) != null) {
            hole = processor.getBone(name);
            break;
         }
      }

      if (cock == null || hole == null) {
         return null;
      }

      boolean pivots = !girl.isLocallyRegistered();
      org.joml.Matrix4f cm = new org.joml.Matrix4f(com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, "cock", pivots).getModelMatrix());
      double[] dick = DICKS.computeIfAbsent(cock, XrayHud::dickOf);
      if (dick[2] <= 0.0 || Math.abs(cm.determinant()) < 1.0E-12F) {   // no dick, or scaled away (hidden)
         return null;
      }

      // his dick's centre line in her model space, root to tip
      org.joml.Vector3f[] line = new org.joml.Vector3f[DICK_SAMPLES + 1];
      for (int i = 0; i <= DICK_SAMPLES; i++) {
         line[i] = cm.transformPosition(new org.joml.Vector3f((float)dick[0], (float)dick[1], (float)(-dick[2] * i / DICK_SAMPLES)));
      }

      PortBone hips = hole;
      while (hips.parent != null && !"hip".equals(hips.getName())) {
         hips = hips.parent;
      }

      if (!"hip".equals(hips.getName())) {   // no hip bone: just the hole's own parent
         hips = hole.parent == null ? hole : hole.parent;
      }

      boolean[] inside = new boolean[DICK_SAMPLES + 1];
      int cubes = 0;
      StringBuilder skipped = new StringBuilder();
      ArrayDeque<PortBone> open = new ArrayDeque<>(List.of(hips));
      org.joml.Vector3f p = new org.joml.Vector3f();
      while (!open.isEmpty()) {
         PortBone bone = open.removeFirst();
         if (bone.isHidden() || bone.getName().startsWith("armor")) {
            skipped.append(bone.getName()).append(',');
            continue;
         }

         open.addAll(bone.childBones);
         if (bone.childCubes.isEmpty()) {
            continue;
         }

         com.goonercraft.client.model.PortMatrixStack stack = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, bone.getName(), pivots);
         stack.moveBackFromPivot(bone);
         for (com.geckolib.cache.model.cuboid.GeoCube cube : bone.childCubes) {
            float[] box = box(cube);
            if (box == null) {
               continue;
            }

            stack.push();
            stack.moveToPivot(cube);
            stack.rotate(cube);
            stack.moveBackFromPivot(cube);
            org.joml.Matrix4f inverse = new org.joml.Matrix4f(stack.getModelMatrix());
            stack.pop();
            if (Math.abs(inverse.determinant()) < 1.0E-12F) {
               continue;
            }

            inverse.invert();
            cubes++;
            for (int i = 0; i <= DICK_SAMPLES; i++) {
               if (!inside[i]) {
                  inverse.transformPosition(line[i], p);
                  inside[i] = p.x >= box[0] && p.x <= box[3] && p.y >= box[1] && p.y <= box[4] && p.z >= box[2] && p.z <= box[5];
               }
            }
         }
      }

      org.joml.Matrix4f hm = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, hole.getName(), pivots).getModelMatrix();
      org.joml.Vector3f local = new org.joml.Matrix4f(cm).invert().transformPosition(new org.joml.Vector3f(hm.m30(), hm.m31(), hm.m32()));
      StringBuilder pattern = new StringBuilder();
      for (boolean b : inside) {
         pattern.append(b ? '#' : '.');
      }

      measuredPattern = pattern + " cubes=" + cubes + " hidden=" + skipped;
      return new Reach(share(inside), -local.z * 16.0, Math.hypot(local.x - dick[0], local.y - dick[1]) * 16.0, dick[2] * 16.0);
   }

   /// The share of his length in her from which of his samples (root to tip) are inside her: the stretch of her
   /// nearest his tip (small gaps bridged) counts from where it starts, if his tip ends in it, or if it runs from his
   /// root over most of him (he is all the way in, his tip through her far side). Any other stretch is him passing
   /// through a cheek beside her hole, or sliding along her before going in: not in.
   static double share(boolean[] inside) {
      int n = inside.length - 1, start = -1, end = -1;
      for (int i = 0; i <= n; ) {
         if (!inside[i]) {
            i++;
            continue;
         }

         int s = i, e = i, gap = 0, j = i + 1;
         for (; j <= n; j++) {
            if (inside[j]) {
               e = j;
               gap = 0;
            } else if (++gap > GAP) {
               break;
            }
         }

         start = s;
         end = e;
         i = e + 1;
      }

      if (start < 0) {
         return 0.0;
      }

      return n - end <= TIP_OUT || start <= ROOT_IN && end >= n * 0.6 ? 1.0 - start / (double)n : 0.0;
   }

   /// A cube's box in model space before its rotation (blocks): min x y z, max x y z; null for a flat one (a decal).
   /// GeckoLib leaves out the faces a cube has no UV for, so a cube may come with one face only: its vertices then span
   /// two axes, and the third is rebuilt from the cube's size (scaled like the other two), away from that face's normal.
   static float[] box(com.geckolib.cache.model.cuboid.GeoCube cube) {
      float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
      float[] normal = new float[3];
      for (com.geckolib.cache.model.GeoQuad quad : cube.quads()) {
         if (quad == null) {
            continue;
         }

         normal[0] += quad.normalX();
         normal[1] += quad.normalY();
         normal[2] += quad.normalZ();
         for (com.geckolib.cache.model.GeoVertex vertex : quad.vertices()) {
            b[0] = Math.min(b[0], vertex.posX());
            b[1] = Math.min(b[1], vertex.posY());
            b[2] = Math.min(b[2], vertex.posZ());
            b[3] = Math.max(b[3], vertex.posX());
            b[4] = Math.max(b[4], vertex.posY());
            b[5] = Math.max(b[5], vertex.posZ());
         }
      }

      if (b[0] > b[3]) {
         return null;
      }

      double[] size = {cube.size().x, cube.size().y, cube.size().z};
      float flat = 0.01F / 16.0F;
      double scale = -1.0;
      for (int a = 0; a < 3; a++) {   // vertices per size unit, from an axis the faces do span
         if (b[a + 3] - b[a] >= flat && size[a] > 0.0) {
            scale = (b[a + 3] - b[a]) / size[a];
            break;
         }
      }

      for (int a = 0; a < 3; a++) {
         if (b[a + 3] - b[a] >= flat) {
            continue;
         }

         if (scale <= 0.0 || size[a] * scale < flat) {
            return null;
         }

         if (normal[a] < 0.0F) {   // the face is its low side: the box goes on up
            b[a + 3] = (float)(b[a] + size[a] * scale);
         } else {
            b[a] = (float)(b[a + 3] - size[a] * scale);
         }
      }

      return b;
   }

   /// [#DICKS]: the cubes' corners relative to his `cock` pivot (blocks); the far end along -z is his tip.
   static double[] dickOf(PortBone cock) {
      PortBone shaft = null;
      for (PortBone child : cock.childBones) {
         if ("shaft".equals(child.getName())) {
            shaft = child;
         }
      }

      List<PortBone> bones = new ArrayList<>();
      if (shaft != null) {
         ArrayDeque<PortBone> open = new ArrayDeque<>(List.of(shaft));
         while (!open.isEmpty()) {
            PortBone bone = open.removeFirst();
            bones.add(bone);
            open.addAll(bone.childBones);
         }
      } else {
         bones.add(cock);
      }

      double px = cock.rotationPointX / 16.0, py = cock.rotationPointY / 16.0, pz = cock.rotationPointZ / 16.0;
      double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE, tip = 0.0;
      for (PortBone bone : bones) {
         for (com.geckolib.cache.model.cuboid.GeoCube cube : bone.childCubes) {
            for (com.geckolib.cache.model.GeoQuad quad : cube.quads()) {
               if (quad == null) {
                  continue;
               }

               for (com.geckolib.cache.model.GeoVertex vertex : quad.vertices()) {
                  minX = Math.min(minX, vertex.posX() - px);
                  maxX = Math.max(maxX, vertex.posX() - px);
                  minY = Math.min(minY, vertex.posY() - py);
                  maxY = Math.max(maxY, vertex.posY() - py);
                  tip = Math.max(tip, pz - vertex.posZ());
               }
            }
         }
      }

      return tip <= 0.0 ? new double[]{0, 0, 0} : new double[]{(minX + maxX) / 2, (minY + maxY) / 2, tip};
   }

   /// His depth from the model ([Reach]) in the simulator's terms, as the Blockbench workbench sets it: the share of his
   /// length in her put on the simulator's canal. Out of her he is drawn as far out as his tip is from her hole when he
   /// is lined up with it, else well out. Null while she hasn't been measured.
   Double modelDepth(GirlState st, BaseGirlEntity girl, SceneDefinition.Xray xray) {
      measureGirl = girl;
      measureHoles = xray.holeBones;
      Reach r = measured;
      if (r == null || System.nanoTime() - measuredAt > 500_000_000L) {   // not drawn lately (off screen): no measure
         return null;
      }

      double real = r.in() > 0.0 ? r.in() : r.off() < OUT_LINED_UP ? Math.max(-0.3, Math.min(0.0, (r.tip() - r.along()) / r.tip())) : -0.3;
      XraySim sim = st.sim;
      double open = sim.path(sim.hole).entranceS;
      double reach = sim.maxDepthS(sim.hole) - open + 20;
      lastSync = String.format(java.util.Locale.ROOT, "model in=%.2f along=%.2f off=%.2f tip=%.2f real=%.2f %s", r.in(), r.along(), r.off(), r.tip(), real,
         measuredPattern);
      return (real * sim.cfg.male.length + 20) / reach;
   }

   /// The Blaze Girl's rod (`...rod` positions): how deep it is from her rear bone to the rod's middle (its pivot), so
   /// the view follows it all the way, in, out and gone when it drops (`tools/blaze_scenes.py` puts it there: its inner
   /// end is ROD_AT pixels less that distance deep); null until both bones are known.
   Double rodDepth(GirlState st, BaseGirlEntity girl) {
      Vec3 hole = boneOffset(girl, new String[]{"asshole"});
      Vec3 rod = boneOffset(girl, ROD_ROOTS);
      if (hole == null || rod == null) {
         return null;
      }

      double deep = ROD_AT - hole.distanceTo(rod) * 16.0;
      double real = Math.max(-0.3, Math.min(1.0, deep / ROD_LENGTH));
      XraySim sim = st.sim;
      double reach = sim.maxDepthS(sim.hole) - sim.path(sim.hole).entranceS + 20;
      lastSync = String.format(java.util.Locale.ROOT, "rod deep=%.2f real=%.2f", deep, real);
      return (real * sim.cfg.male.length + 20) / reach;
   }

   /// The rod's measure: its inner end's depth is this less the distance (pixels) from her rear bone to its middle, and
   /// its length (pixels).
   static final double ROD_AT = 6.57, ROD_LENGTH = 5.2;

   /// Out of her, he counts as lined up with her hole within this many pixels of it.
   static final double OUT_LINED_UP = 1.5;

   /// Where a bone of her model is (the first of these names she has), relative to her; null until it is known.
   public static Vec3 boneOffset(BaseGirlEntity girl, String[] names) {
      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      if (processor == null) {
         return null;
      }

      for (String name : names) {
         if (processor.getBone(name) != null) {
            Vec3 offset = girl.getCachedBoneOffset(name);
            return Vec3.ZERO.equals(offset) ? null : offset;
         }
      }

      return null;
   }

   /// The plain green condom's latex colour (the effects need a colour to burn / freeze).
   static final int PLAIN_TINT = 0xD899ED88;
   /// CLIENT: each girl's running condom effect: burning up / freezing (destroying), or a fire / ice condom's own look.
   static final java.util.Map<BaseGirlEntity, Effect> EFFECTS = new java.util.WeakHashMap<>();

   /// A girl's condom effect: what it is for (her condom state and kind) and when it started.
   record Effect(LatexDestroy draw, String key, long start, boolean destroying) {
      float seconds() {
         return (net.minecraft.util.Util.getMillis() - this.start) / 1000.0F;
      }
   }

   /// Her partner's condom effect this frame: burning up / freezing and shattering, or the look of a fire / ice condom;
   /// null for none. Drawn by [XraySim] from the latex shape in place of its film.
   static Effect latexEffect(BaseGirlEntity girl) {
      int state = girl.getEntityData().get(BaseGirlEntity.CONDOM);
      String kind = girl.getEntityData().get(BaseGirlEntity.CONDOM_LOOK).split("[|]", -1)[0];
      boolean destroying = state == BaseGirlEntity.CONDOM_BURNING || state == BaseGirlEntity.CONDOM_FREEZING;
      String key = destroying ? "destroy" + state : state >= 0 && state <= 4 && ("fire".equals(kind) || "ice".equals(kind)) ? kind : null;
      if (key == null) {
         EFFECTS.remove(girl);
         return null;
      }

      Effect effect = EFFECTS.get(girl);
      if (effect == null || !effect.key().equals(key)) {
         boolean fire = destroying ? state == BaseGirlEntity.CONDOM_BURNING : "fire".equals(kind);
         effect = new Effect(new LatexDestroy(fire, girl.getId() * 31L + state), key, net.minecraft.util.Util.getMillis(), destroying);
         EFFECTS.put(girl, effect);
      }

      return effect;
   }

   /// The latex tint for her partner's condom ([BaseGirlEntity#CONDOM_LOOK]): its dye, fire red, ice blue; 0 for a
   /// plain green one, except while it burns up / freezes, when the effect needs its colour.
   static int latexTint(BaseGirlEntity girl) {
      int state = girl.getEntityData().get(BaseGirlEntity.CONDOM);
      int tint = lookTint(girl);
      return tint == 0 && (state == BaseGirlEntity.CONDOM_BURNING || state == BaseGirlEntity.CONDOM_FREEZING) ? PLAIN_TINT : tint;
   }

   static int lookTint(BaseGirlEntity girl) {
      String[] look = girl.getEntityData().get(BaseGirlEntity.CONDOM_LOOK).split("[|]", -1);
      if ("fire".equals(look[0])) {
         return 0xD8F0542A;
      }

      if ("ice".equals(look[0])) {
         return 0xD8A6E6FF;
      }

      if ("rainbow".equals(look[0])) {
         return 0xD8FFED00;
      }

      if (look.length > 1 && !look[1].isEmpty() && !"-1".equals(look[1])) {
         try {
            return 0xD8000000 | Integer.parseInt(look[1]) & 0xFFFFFF;
         } catch (NumberFormatException e) {
            return 0;
         }
      }

      return 0;
   }

   /// The girl whose scene the local player is in (client copy), preferring one whose scene has an x-ray view.
   static BaseGirlEntity partnerGirl(UUID player) {
      BaseGirlEntity found = null;
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.isRemoved() || !girl.level().isClientSide() || !player.equals(girl.getInteractionPlayerUUID())) {
               continue;
            }

            SceneDefinition scene = girl.runningScene();
            if (scene != null && scene.xray != null) {
               return girl;
            }

            if (found == null) {
               found = girl;
            }
         }
      } catch (ConcurrentModificationException ignored) {
      }

      return found;
   }

   /// The times of these markers in an animation (sorted).
   static List<Double> thrusts(String animation, List<String> names) {
      if (markers == null) {
         markers = loadMarkers();
      }

      Map<String, List<Double>> byName = markers.getOrDefault(animation, Map.of());
      List<Double> times = new ArrayList<>();
      for (String name : names) {
         times.addAll(byName.getOrDefault(name, List.of()));
      }

      times.sort(Double::compare);
      return times;
   }

   /// Every marker of every animation file (the copy in the folder named after the animation's group wins, like the
   /// scene check).
   static Map<String, Map<String, List<Double>>> loadMarkers() {
      Map<String, Map<String, List<Double>>> all = new HashMap<>();
      Set<String> fromOwnFolder = new HashSet<>();
      for (Map.Entry<Identifier, Resource> file : Minecraft.getInstance().getResourceManager()
         .listResources("geckolib/animations", id -> id.getPath().endsWith(".json")).entrySet()) {
         try (Reader reader = file.getValue().openAsReader()) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("animations")) {
               continue;
            }

            for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("animations").entrySet()) {
               JsonObject animation = entry.getValue().getAsJsonObject();
               Map<String, List<Double>> byName = new HashMap<>();
               if (animation.has("sound_effects")) {
                  for (Map.Entry<String, JsonElement> key : animation.getAsJsonObject("sound_effects").entrySet()) {
                     JsonElement value = key.getValue();
                     for (JsonElement effect : value.isJsonArray() ? value.getAsJsonArray().asList() : List.of(value)) {
                        if (effect.isJsonObject() && effect.getAsJsonObject().has("effect")) {
                           byName.computeIfAbsent(effect.getAsJsonObject().get("effect").getAsString(), k -> new ArrayList<>())
                              .add(Double.parseDouble(key.getKey()));
                        }
                     }
                  }
               }

               String[] parts = entry.getKey().split("\\.");
               boolean own = parts.length > 1 && file.getKey().getPath().contains("/" + parts[1] + "/");
               if (own || !fromOwnFolder.contains(entry.getKey())) {
                  all.put(entry.getKey(), byName);
                  if (own) {
                     fromOwnFolder.add(entry.getKey());
                  }
               }
            }
         } catch (Exception e) {
            Main.LOGGER.warn("X-ray: can't read {}: {}", file.getKey(), e.getMessage());
         }
      }

      return all;
   }
}
