package com.goonercraft.client.fluid;

import com.geckolib.cache.model.BakedGeoModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.renderer.GeneTextures;
import com.goonercraft.client.renderer.PortGeoBuffer;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

/// CLIENT: wet skin and sweat on the girls, and a wet dick on the player stand-in. Client side only, nothing saved,
/// no packets: it follows the scene state every client already has (her running scene, its step, how long it moves).
///   - Contact: while a scene moves (a looping step; faster steps count double), the places it uses get wetter, by
///     distance to the bone of the place in her bind pose: her hole (vaginal / anal), her mouth (oral), her hands
///     (hand), her chest (paizuri), her thighs (thighjob). The finish adds a lot at once. The stand-in's dick gets wet
///     in oral and penetration scenes.
///   - Sweat: the longer and faster a scene runs, the more sweat: glossy beads on her forehead, chest and back, her
///     skin there a little wet.
///   - Drying: everything dries slowly (half in about 45 s), sweat fades once she rests.
/// Drawn by [#attach]: [PortGeoBuffer] draws her body (and the stand-in) a second time with the [WetMap] texture, see
/// [com.goonercraft.client.renderer.PortRenderTypes#wet].
public final class Wetness {
   /// What a scene touches.
   enum Kind { VAGINAL, ANAL, ORAL, HANDS, CHEST, THIGHS }

   /// Ticks between texture updates (only uploaded when the look changed).
   static final int UPDATE_TICKS = 4;
   /// Wetness per tick of a slowly moving scene at a contact spot (full after ~8 s).
   static final float CONTACT_RATE = 0.012F;
   static final float FINISH_RATE = 0.04F;
   static final float DICK_RATE = 0.02F;
   /// Ticks between drying steps of the cum on her ([WetMap#dryCum]).
   static final int CUM_DRY_TICKS = 20;
   /// Drying per tick: half in about 45 s, then the last of it.
   static final float DRY = 0.99923F;
   static final float DRY_MINUS = 0.00015F;
   /// Exertion (seconds of slow motion) before she sweats, and for full sweat.
   static final float SWEAT_START = 6.0F;
   static final float SWEAT_FULL = 35.0F;
   /// Wet skin and sweat on the girls themselves: off (the owner, 2026-11-20: it read as plastic, and no sweat beads).
   /// Only the stand-in's dick gets wet; her overlay still carries the cum stains.
   static final boolean GIRL_SKIN = false;

   private static final Map<BaseGirlEntity, State> STATES = new WeakHashMap<>();
   private static final Map<BakedGeoModel, WetLayout> LAYOUTS = new WeakHashMap<>();
   /// Her texture → its opaque texels at overlay resolution (made in the background; null while being made).
   private static final Map<Identifier, byte[]> MASKS = new HashMap<>();
   private static final Set<Identifier> MASKING = new HashSet<>();
   private static int ticks;
   /// Dev / screenshots: when set, every girl's wetness and sweat are held at these values (null = off).
   public static float[] testHold;

   private Wetness() {
   }

   /// One girl's wetness.
   static final class State {
      BakedGeoModel model;
      WetMap body;
      /// The stand-in's dick, one value for all of it (its cubes have no texture layout: [PortGeoBuffer#overlayFlagged]).
      float dick;
      private DickTexture dickTexture;
      /// Seconds of motion (slow = 1 per second, fast = 2), fading while she rests.
      float exertion;

      float sweat() {
         return Math.max(0.0F, Math.min(1.0F, (this.exertion - SWEAT_START) / (SWEAT_FULL - SWEAT_START)));
      }

      void close() {
         if (this.body != null) {
            this.body.close();
         }

         if (this.dickTexture != null) {
            this.dickTexture.close();
            this.dickTexture = null;
         }
      }

      /// The dick's sheen texture (one pixel of wetness) as last updated, null while dry.
      Identifier dickId;

      /// Client tick: the dick's texture follows its wetness.
      void updateDick() {
         if (this.dick < 0.04F) {
            this.dickId = null;
            return;
         }

         if (this.dickTexture == null) {
            this.dickTexture = new DickTexture();
         }

         this.dickId = this.dickTexture.show(this.dick);
      }
   }

   /// Every client tick ([com.goonercraft.client.entity.CumTrails#onClientTick]).
   public static void tick() {
      ticks++;
      List<BaseGirlEntity> girls;
      try {
         girls = new ArrayList<>(BaseGirlEntity.getGirlEntityList(true));
      } catch (ConcurrentModificationException e) {
         return;
      }

      for (Iterator<Map.Entry<BaseGirlEntity, State>> it = STATES.entrySet().iterator(); it.hasNext(); ) {
         Map.Entry<BaseGirlEntity, State> entry = it.next();
         if (entry.getKey().isRemoved()) {
            entry.getValue().close();
            it.remove();
         }
      }

      for (BaseGirlEntity girl : girls) {
         if (girl.isRemoved() || !girl.level().isClientSide()) {
            continue;
         }

         try {
            tick(girl);
         } catch (RuntimeException e) {
            com.goonercraft.Main.LOGGER.warn("[wetness] {}: {}", girl.getName().getString(), e.toString());
         }
      }
   }

   private static void tick(BaseGirlEntity girl) {
      SceneDefinition scene = girl.runningScene();
      SceneDefinition.Step step = scene == null ? null : scene.stepOf(girl.getCurrentAction());
      float motion = motion(step);
      State state = STATES.get(girl);
      if (state == null) {
         if (motion <= 0.0F && testHold == null) {
            return;   // nothing to dry: start with her first scene
         }

         state = new State();
         STATES.put(girl, state);
      }

      if (!layouts(girl, state)) {
         return;
      }

      if (testHold == null && motion <= 0.0F && !state.body.visible && !state.body.anyCum && state.dick <= 0.0F && state.exertion < 0.5F
         && distanceToCamera(girl) > 64.0) {
         return;   // dry and far away: nothing to do
      }

      // drying first, contact on top: a spot in use stays wet
      state.body.dry(DRY, DRY_MINUS);
      state.dick = Math.max(0.0F, state.dick * DRY - DRY_MINUS);

      if (motion > 0.0F) {
         state.exertion = Math.min(SWEAT_FULL * 1.5F, state.exertion + motion / 20.0F);
         Set<Kind> kinds = kinds(scene);
         float rate = CONTACT_RATE * motion + (step.last ? FINISH_RATE : 0.0F);
         for (Kind kind : kinds) {
            float[] weights = weights(state.body.layout, kind);
            if (weights != null && GIRL_SKIN) {
               state.body.add(weights, rate);
            }
         }

         if (kinds.contains(Kind.VAGINAL) || kinds.contains(Kind.ANAL) || kinds.contains(Kind.ORAL)) {
            state.dick = Math.min(1.0F, state.dick + DICK_RATE * motion + (step.last ? FINISH_RATE : 0.0F));
         }
      } else {
         state.exertion *= 0.9985F;
      }

      if (testHold != null) {
         java.util.Arrays.fill(state.body.wet, 0.0F);
         for (Kind kind : Kind.values()) {
            if (testHold.length > 2 && testHold[2] > 0.0F || scene != null && kinds(scene).contains(kind)) {
               float[] weights = weights(state.body.layout, kind);
               if (weights != null) {
                  state.body.add(weights, testHold[0]);
               }
            }
         }

         state.dick = testHold[0];

         state.exertion = SWEAT_START + (SWEAT_FULL - SWEAT_START) * testHold[1];
      }

      if ((ticks + girl.getId()) % CUM_DRY_TICKS == 0) {
         state.body.dryCum();
      }

      // far away: the look is updated less often, very far not at all (budget)
      double distance = distanceToCamera(girl);
      int every = distance < 24.0 ? UPDATE_TICKS : distance < 48.0 ? UPDATE_TICKS * 4 : -1;
      if (every > 0 && distance < 24.0 && Goo.has(girl)) {
         every = 1;   // her goo moves: it is painted in (and goes up at most every CUM_UPLOAD_MS) every tick
      }

      if (every > 0 && (ticks + girl.getId()) % every == 0) {
         Goo.paintLive(girl, state.body);
         state.body.update(GIRL_SKIN ? state.sweat() : 0.0F, mask(girl, state.body));
         state.updateDick();
      }
   }

   /// How much the scene moves now: 0 still, 1 a slow loop, 2 a fast one.
   static float motion(SceneDefinition.Step step) {
      if (step == null) {
         return 0.0F;
      }

      String name = step.name.toLowerCase(Locale.ROOT);
      if (name.contains("fast") || name.contains("hard") || name.contains("rough") || name.contains("quick")) {
         return 2.0F;
      }

      if (step.last) {
         return 1.0F;
      }

      if (name.contains("intro") || name.contains("start") || name.contains("wait") || name.contains("undress") || name.contains("strip")
         || name.contains("idle") || name.contains("walk")) {
         return 0.0F;
      }

      return step.loop || name.contains("slow") ? 1.0F : 0.3F;
   }

   /// What a scene touches: its own flags, then words in its id and menu name.
   static Set<Kind> kinds(SceneDefinition scene) {
      Set<Kind> kinds = EnumSet.noneOf(Kind.class);
      if (scene == null) {
         return kinds;
      }

      if (scene.vaginal) {
         kinds.add(Kind.VAGINAL);
      }

      if (scene.anal) {
         kinds.add(Kind.ANAL);
      }

      String words = (scene.id.getPath() + " " + scene.menu + " " + scene.base).toLowerCase(Locale.ROOT);
      if (words.contains("blowjob") || words.contains("deepthroat") || words.contains("oral") || words.contains("suck") || words.contains("sixtynine")
         || words.contains("lick") || words.contains("throat") || words.contains("facefuck") || words.contains("bj")) {
         kinds.add(Kind.ORAL);
      }

      if (words.contains("handjob") || words.contains("stroke") || words.contains("jerk")) {
         kinds.add(Kind.HANDS);
      }

      if (words.contains("paizuri") || words.contains("boobjob") || words.contains("titjob") || words.contains("titfuck")) {
         kinds.add(Kind.CHEST);
      }

      if (words.contains("thigh")) {
         kinds.add(Kind.THIGHS);
      }

      return kinds;
   }

   /// Her layouts (built on the first need, per baked model); false while her model isn't known yet.
   private static boolean layouts(BaseGirlEntity girl, State state) {
      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      BakedGeoModel model = processor == null ? null : processor.portBakedModel();
      if (model == null) {
         return state.body != null;
      }

      if (model != state.model) {
         WetLayout layout = LAYOUTS.computeIfAbsent(model, m -> WetLayout.build(m));
         WetMap body = new WetMap(layout);
         if (state.body != null) {
            System.arraycopy(state.body.wet, 0, body.wet, 0, body.wet.length);   // same texture space: an outfit change keeps it
            state.body.close();
         }

         state.body = body;
         state.model = model;
      }

      return true;
   }

   private static double distanceToCamera(BaseGirlEntity girl) {
      Minecraft mc = Minecraft.getInstance();
      try {
         return mc.gameRenderer.mainCamera().position().distanceTo(girl.position());
      } catch (RuntimeException e) {
         return 0.0;
      }
   }

   /// RENDER: the rest pose matrix of a cube of hers being drawn ([WetLayout#rest]), null when she has no cum on her
   /// (nothing to look up) or the cube isn't part of her body layout. Her renderer turns each vertex into
   /// [#restCoords] for the wet pass.
   public static org.joml.Matrix4f restMatrix(BaseGirlEntity girl, com.geckolib.cache.model.cuboid.GeoCube cube) {
      State state = STATES.get(girl);
      if (state == null || state.body == null || !state.body.anyCum) {
         return null;
      }

      WetLayout layout = layoutOf(girl);
      return layout == null ? null : layout.rest.get(cube);
   }

   /// RENDER: the cube's rest pose matrix (baked vertex -> her rest pose, blocks) whatever is on her, null while her
   /// model isn't known (the marker paint lives at rest positions too: [com.goonercraft.client.paint.PaintMap]).
   public static org.joml.Matrix4f restOf(BaseGirlEntity girl, com.geckolib.cache.model.cuboid.GeoCube cube) {
      WetLayout layout = layoutOf(girl);
      return layout == null ? null : layout.rest.get(cube);
   }

   /// RENDER: a cube vertex (`x`, `y`, `z`, as baked) through its [#restMatrix], as 0..1 coordinates in her cum grid
   /// ([WetMap#GX]...), into `out`.
   public static org.joml.Vector3f restCoords(org.joml.Matrix4f rest, float x, float y, float z, org.joml.Vector3f out) {
      rest.transformPosition(x, y, z, out);
      out.x = (out.x - WetMap.MIN_X) / (WetMap.GX * WetMap.CELL);
      out.y = (out.y - WetMap.MIN_Y) / (WetMap.GY * WetMap.CELL);
      out.z = (out.z - WetMap.MIN_Z) / (WetMap.GZ * WetMap.CELL);
      return out;
   }

   /// Her wetness overlay if she has one (never makes one).
   /// The cum coating's look: pixel matched (true) or smooth and glossy; every girl's overlay goes up again.
   public static void setPixelCum(boolean pixel) {
      WetMap.pixelStyle = pixel;
      for (State state : STATES.values()) {
         if (state.body != null) {
            state.body.cumVersion++;
         }
      }
   }

   /// Dev: her cum grid's total, cells over 0.1 and the highest (fluid tests).
   public static String cumStats(BaseGirlEntity girl) {
      WetMap map = peekMap(girl);
      if (map == null) {
         return "no map";
      }

      double sum = 0.0;
      int cells = 0;
      float max = 0.0F;
      for (float c : map.cum) {
         sum += c;
         cells += c > 0.1F ? 1 : 0;
         max = Math.max(max, c);
      }

      return String.format(java.util.Locale.ROOT, "cum %.1f cells %d max %.2f goo %d spheres drawn %d", sum, cells, max, Goo.count(), GooRenderer.lastCount);
   }

   static WetMap peekMap(BaseGirlEntity girl) {
      State state = STATES.get(girl);
      return state == null ? null : state.body;
   }

   /// The most cum in a box of her rest space (blocks, [WetLayout#rest]); 0 without any. Her face, for the blush: a
   /// face part drawn level with her face hides the cum under it (AmberModel).
   public static float cumIn(BaseGirlEntity girl, float x0, float y0, float z0, float x1, float y1, float z1) {
      WetMap map = peekMap(girl);
      if (map == null || !map.anyCum) {
         return 0.0F;
      }

      float most = 0.0F;
      for (float z = z0; z <= z1; z += WetMap.CELL) {
         for (float y = y0; y <= y1; y += WetMap.CELL) {
            for (float x = x0; x <= x1; x += WetMap.CELL) {
               int i = map.cellAt(x, y, z);
               if (i >= 0) {
                  most = Math.max(most, map.cum[i]);
               }
            }
         }
      }

      return most;
   }

   /// Whether she has cum on her (her capture keeps her pose every frame then).
   static boolean hasCum(BaseGirlEntity girl) {
      WetMap map = peekMap(girl);
      return map != null && map.anyCum;
   }

   /// Her layout (by her current baked model), null while her model isn't known.
   static WetLayout layoutOf(BaseGirlEntity girl) {
      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      BakedGeoModel model = processor == null ? null : processor.portBakedModel();
      return model == null ? null : LAYOUTS.computeIfAbsent(model, m -> WetLayout.build(m));
   }

   /// Her wetness overlay, made when she has none yet (cum landing on her before any scene); null while her model
   /// isn't known.
   static WetMap mapOf(BaseGirlEntity girl) {
      State state = STATES.get(girl);
      if (state == null) {
         state = new State();
         STATES.put(girl, state);
      }

      return layouts(girl, state) ? state.body : null;
   }

   // =====================================================================================================
   // Where it gets wet
   // =====================================================================================================

   /// Per model pixel 0..1: how much this contact wets it (ragged at the edge), null when the model has no such spot.
   static float[] weights(WetLayout layout, Kind kind) {
      return layout.weights.computeIfAbsent(kind, k -> {
         float[] w = new float[WetLayout.GRID * WetLayout.GRID];
         boolean found = switch (kind) {
            case VAGINAL -> spot(layout, w, layout.pivot("vagina", "fuckhole", "pussy"), 4.0F, WetLayout.HIPS, WetLayout.LEGS);
            case ANAL -> spot(layout, w, layout.pivot("asshole", "asshole2", "fuckhole", "vagina"), 3.5F, WetLayout.HIPS, WetLayout.LEGS);
            case ORAL -> spot(layout, w, layout.pivot("mouth", "lips"), 2.5F, WetLayout.HEAD, WetLayout.MOUTH, WetLayout.NECK)
               | whole(layout, w, WetLayout.MOUTH, 1.0F);
            case HANDS -> whole(layout, w, WetLayout.HANDS, 1.0F);
            case CHEST -> spot(layout, w, layout.pivot("boobs", "bra", "breasts", "chest"), 4.5F, WetLayout.CHEST);
            case THIGHS -> spot(layout, w, layout.pivot("vagina", "fuckhole", "hip", "hips"), 6.0F, WetLayout.LEGS);
         };
         return found ? w : null;
      });
   }

   /// Model pixels of these regions within `radius` model pixels of `center`: 1 at the center, falling off to 0 at
   /// the radius, with a stable per pixel jitter so the edge is ragged (pixel style).
   private static boolean spot(WetLayout layout, float[] w, Vector3f center, float radius, byte... regions) {
      if (center == null) {
         return false;
      }

      float r = radius / 16.0F;
      for (int b = 0; b < w.length; b++) {
         if (!in(layout.blockRegion[b], regions)) {
            continue;
         }

         float dx = layout.pos[b * 3] - center.x;
         float dy = layout.pos[b * 3 + 1] - center.y;
         float dz = layout.pos[b * 3 + 2] - center.z;
         float d = (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
         float value = (1.0F - d / r) * 1.5F + (WetLayout.hash(b, 3) - 0.5F) * 0.6F;
         w[b] = Math.max(w[b], Math.max(0.0F, Math.min(1.0F, value)));
      }

      return true;
   }

   private static boolean whole(WetLayout layout, float[] w, byte region, float value) {
      boolean any = false;
      for (int b = 0; b < w.length; b++) {
         if (layout.blockRegion[b] == region) {
            w[b] = Math.max(w[b], value * (0.8F + 0.2F * WetLayout.hash(b, 4)));
            any = true;
         }
      }

      return any;
   }

   private static boolean in(byte region, byte[] regions) {
      for (byte r : regions) {
         if (r == region) {
            return true;
         }
      }

      return false;
   }

   /// Where sweat beads (per model pixel, 0..1): her forehead (the upper part of her face's front), her neck a little,
   /// her chest and back.
   static void sweatMap(WetLayout layout) {
      if (layout.sweat != null) {
         return;
      }

      float[] sweat = new float[WetLayout.GRID * WetLayout.GRID];
      Vector3f head = layout.pivot("head");
      Vector3f mouth = layout.pivot("mouth");
      Vector3f front = head != null && mouth != null ? new Vector3f(mouth).sub(head).setComponent(1, 0.0F) : new Vector3f(0.0F, 0.0F, -1.0F);
      if (front.lengthSquared() < 1.0E-6F) {
         front.set(0.0F, 0.0F, -1.0F);
      }

      front.normalize();
      float minY = Float.MAX_VALUE;
      float maxY = -Float.MAX_VALUE;
      for (int b = 0; b < sweat.length; b++) {
         if (layout.blockRegion[b] == WetLayout.HEAD && facing(layout, b, front) > 0.5F) {
            minY = Math.min(minY, layout.pos[b * 3 + 1]);
            maxY = Math.max(maxY, layout.pos[b * 3 + 1]);
         }
      }

      for (int b = 0; b < sweat.length; b++) {
         byte region = layout.blockRegion[b];
         if (region == WetLayout.HEAD) {
            boolean forehead = facing(layout, b, front) > 0.5F && layout.pos[b * 3 + 1] > minY + (maxY - minY) * 0.6F;
            sweat[b] = forehead ? 1.0F : 0.0F;
         } else if (region == WetLayout.CHEST) {
            sweat[b] = 1.0F;
         } else if (region == WetLayout.NECK) {
            sweat[b] = 0.6F;
         }
      }

      layout.sweat = sweat;
   }

   private static float facing(WetLayout layout, int b, Vector3f front) {
      return layout.nrm[b * 3] * front.x + layout.nrm[b * 3 + 1] * front.y + layout.nrm[b * 3 + 2] * front.z;
   }

   // =====================================================================================================
   // Her texture's see-through texels
   // =====================================================================================================

   /// Her body texture's opaque texels at overlay resolution (the overlay must not draw where her texture is
   /// see-through: a dark pixel would hang in the air there); null while not known yet.
   private static byte[] mask(BaseGirlEntity girl, WetMap body) {
      sweatMap(body.layout);
      Identifier texture = Wetness.lastBodyTexture.get(girl);
      if (texture == null) {
         return null;
      }

      if (MASKS.containsKey(texture)) {
         return MASKS.get(texture);
      }

      if (MASKING.add(texture)) {
         Identifier base = GeneTextures.baseOf(texture);
         Minecraft mc = Minecraft.getInstance();
         // a texture made in game (a dynamic one): its pixels now, on this thread
         if (mc.getTextureManager().getTexture(texture) instanceof DynamicTexture dynamic && dynamic.getPixels() != null
            && mc.getResourceManager().getResource(base).isEmpty()) {
            com.mojang.blaze3d.platform.NativeImage pixels = dynamic.getPixels();
            int width = pixels.getWidth();
            int height = pixels.getHeight();
            int[] argb = new int[width * height];
            for (int y = 0; y < height; y++) {
               for (int x = 0; x < width; x++) {
                  argb[y * width + x] = pixels.getPixel(x, y);
               }
            }

            MASKS.put(texture, opaque(argb, width, height));
            MASKING.remove(texture);
            return MASKS.get(texture);
         }

         net.minecraft.util.Util.backgroundExecutor().execute(() -> {
            byte[] mask;
            try (InputStream stream = mc.getResourceManager().getResource(base).orElseThrow().open()) {
               BufferedImage image = ImageIO.read(stream);
               int width = image.getWidth();
               int height = image.getHeight();
               mask = opaque(image.getRGB(0, 0, width, height, null, 0, width), width, height);
            } catch (Exception e) {
               mask = null;   // unknown: no overlay for this texture rather than one with hanging pixels
            }

            byte[] made = mask;
            mc.execute(() -> {
               MASKS.put(texture, made);
               MASKING.remove(texture);
            });
         });
      }

      return null;
   }

   /// Per overlay texel: 0 where her texture is see-through (an opaque texel needs its center and four points around
   /// it opaque: a texel straddling a see-through edge stays dry), 1 opaque, 2 opaque skin (warm, mid saturated: only
   /// skin sweats; her hair on the head cube and her clothes don't).
   private static byte[] opaque(int[] argb, int width, int height) {
      int res = WetLayout.RES;
      byte[] mask = new byte[res * res];
      float[] offsets = {0.5F, 0.2F, 0.8F};
      for (int y = 0; y < res; y++) {
         for (int x = 0; x < res; x++) {
            boolean opaque = true;
            for (int k = 0; k < 5 && opaque; k++) {
               float fx = k == 0 ? 0.5F : offsets[1 + (k - 1) % 2];
               float fy = k == 0 ? 0.5F : offsets[1 + (k - 1) / 2];
               int sx = Math.min(width - 1, (int)((x + fx) * width / res));
               int sy = Math.min(height - 1, (int)((y + fy) * height / res));
               opaque = (argb[sy * width + sx] >>> 24) >= 200;
            }

            if (opaque) {
               int c = argb[Math.min(height - 1, (int)((y + 0.5F) * height / res)) * width + Math.min(width - 1, (int)((x + 0.5F) * width / res))];
               mask[y * res + x] = skin(c) ? (byte)2 : (byte)1;
            }
         }
      }

      return mask;
   }

   /// A skin colour: warm (red over green over blue), not too dark, mid saturated.
   static boolean skin(int argb) {
      int r = argb >> 16 & 0xFF;
      int g = argb >> 8 & 0xFF;
      int b = argb & 0xFF;
      int max = Math.max(r, Math.max(g, b));
      int min = Math.min(r, Math.min(g, b));
      float saturation = max == 0 ? 0.0F : (max - min) / (float)max;
      return r >= g && g >= b && r > 90 && r - b > 25 && saturation > 0.12F && saturation < 0.62F;
   }

   /// The dick's sheen: a 2 x 2 texture of one wetness value (R), opaque mask (B).
   private static final class DickTexture {
      private static int made;
      private final NativeImage image = new NativeImage(2, 2, true);
      private final DynamicTexture texture;
      private final Identifier id;
      private int shown = -1;

      DickTexture() {
         String name = String.format(Locale.ROOT, "wetdick%d", made++);
         this.id = Identifier.fromNamespaceAndPath("goonercraft", "dynamic/" + name);
         this.texture = new DynamicTexture(() -> name, this.image);
         Minecraft.getInstance().getTextureManager().register(this.id, this.texture);
      }

      Identifier show(float wet) {
         int value = Math.round(Math.min(1.0F, wet) * 255.0F);
         if (value != this.shown) {
            this.shown = value;
            this.image.fillRect(0, 0, 2, 2, 0xFF000000 | value << 16);   // R wet, no sweat, no cum
            this.texture.upload();
         }

         return this.id;
      }

      void close() {
         Minecraft.getInstance().getTextureManager().release(this.id);
      }
   }

   // =====================================================================================================
   // Drawing
   // =====================================================================================================

   /// The body texture each girl was last drawn with (the mask is made for it).
   private static final Map<BaseGirlEntity, Identifier> lastBodyTexture = new WeakHashMap<>();

   /// Before her model is drawn: lays her wetness over the parts drawn with her texture `body` and the stand-in's over
   /// those drawn with `skin` ([PortGeoBuffer#overlay]). Render thread; never throws.
   public static void attach(PortGeoBuffer buffer, BaseGirlEntity girl, Identifier body, Identifier skin, boolean condom) {
      try {
         if (body != null) {
            lastBodyTexture.put(girl, body);
         }

         State state = STATES.get(girl);
         if (state == null || state.body == null) {
            return;
         }

         byte[] mask = MASKS.get(body);
         Identifier wet = state.body.id();
         if (wet != null && mask != null && body != null) {
            buffer.overlay(body, wet);
         }

         Identifier dick = condom ? null : state.dickId;   // a condom keeps him dry
         if (dick != null && skin != null && !skin.equals(body)) {
            buffer.overlayFlagged(skin, dick);
         }
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[wetness] attach: {}", e.toString());
      }
   }

   /// Dev: one line per wet girl (how wet, sweat level, whether drawn).
   public static String describe() {
      StringBuilder out = new StringBuilder();
      for (Map.Entry<BaseGirlEntity, State> entry : STATES.entrySet()) {
         State state = entry.getValue();
         float max = 0.0F;
         int wetPixels = 0;
         if (state.body != null) {
            for (float w : state.body.wet) {
               max = Math.max(max, w);
               wetPixels += w >= 0.2F ? 1 : 0;
            }
         }

         out.append(String.format(Locale.ROOT, "%s: wet px %d max %.2f sweat %.2f exertion %.1f body %s dick %s mask %s; ",
            entry.getKey().getName().getString(), wetPixels, max, state.sweat(), state.exertion,
            state.body == null ? "-" : state.body.id(), String.format(Locale.ROOT, "%.2f", state.dick),
            MASKS.get(lastBodyTexture.get(entry.getKey())) != null));
      }

      return out.length() == 0 ? "no wet girls" : out.toString();
   }
}
