package com.goonercraft.client.paint;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.goonercraft.Main;
import com.goonercraft.client.renderer.PortGeoBuffer;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.paint.Paint;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/// CLIENT: the marker paint on the girls ([Paint]) as they are drawn, and the drawing mode's session.
///
/// Her renderer calls [#attach] before her model (her paint texture laid over the quads drawn with her texture),
/// [#quad] for every quad (her faces learned for [PaintMap], and while she is being drawn on, where each one is in the
/// world for the mouse: [#pick]) and [#end] after it.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class PaintClient {
   private static final Map<BaseGirlEntity, PaintMap> MAPS = new WeakHashMap<>();
   /// The drawing session, null when nobody draws.
   static Session session;

   // the girl being drawn this frame
   private static BaseGirlEntity current;
   private static PaintMap currentMap;
   private static Identifier currentBody;
   /// While she is dressed: the faces of her dressed model that are bare skin (only those take her paint); null when
   /// every face does (nude, or being drawn on).
   private static Map<com.geckolib.cache.model.GeoQuad, SkinFaces.Mask> currentSkin;
   /// [#skinFaces] when her outfit uses her nude model: every face is skin.
   private static final Map<com.geckolib.cache.model.GeoQuad, SkinFaces.Mask> ALL_SKIN = new java.util.HashMap<>();
   private static final Matrix4f POSE = new Matrix4f();
   private static double camX, camY, camZ;

   /// One face of hers in the world (its four corners) and at rest (four corners and its normal), for the mouse.
   record PickFace(float[] world, float[] rest, float[] normal) {
   }

   /// A spot on her: where at rest and the surface normal there.
   public record Hit(float[] rest, float[] normal, double distance, Vec3 world, Vec3 worldNormal, double scale) {
      Hit with(float[] normal) {
         return new Hit(this.rest, normal, this.distance, this.world, this.worldNormal, this.scale);
      }
   }

   /// The drawing mode on one girl: the ops as they are being changed, the tool, the camera around her.
   static final class Session {
      final BaseGirlEntity girl;
      final List<Paint.Op> ops;
      int version;
      List<PickFace> building = new ArrayList<>();
      List<PickFace> faces = new ArrayList<>();
      /// The orbit camera: around her middle, turned (degrees) and this far (blocks).
      float yaw;
      float pitch = 8.0F;
      float distance = 1.6F;
      /// How high on her the camera looks (blocks over her feet), moved with W S or a middle drag.
      float height;
      /// Her pose while she is drawn on ([#POSES]): "own" is whatever she does.
      String pose = "stand";
      /// Her animations' name stem (`animation.jenny.`), from her solo scene; null: she has no poses.
      final String stem;

      /// Her body's turn when drawing began (kept: [#onFrame]).
      final float facing;
      /// What the pen would put down where the mouse is (a stamp, or the brush's ring), drawn on her as a preview; its
      /// layer (on her map's faces), and the preview it shows now.
      Paint.Op preview;
      PaintMap previewMap;
      Paint.Op previewShown;

      Session(BaseGirlEntity girl) {
         this.girl = girl;
         this.facing = girl.yBodyRot;
         this.ops = new ArrayList<>(Paint.decode(girl.getPaint()));
         this.yaw = girl.yBodyRot + 180.0F;
         this.pose = "stand";
         String stem = null;
         try {
            var solo = girl.scenes().named("solo");
            var start = solo == null ? null : solo.steps.get("start");
            if (start != null && start.animation != null && start.animation.endsWith("solo_start")) {
               stem = start.animation.substring(0, start.animation.length() - "solo_start".length());
            }
         } catch (RuntimeException ignored) {
         }

         this.stem = stem;
         if (stem == null) {
            this.pose = "own";
         }

         this.resetView();
      }

      String[] poses() {
         return this.stem == null ? new String[]{"own"} : POSES;
      }

      void setPose(String pose) {
         this.pose = java.util.Arrays.asList(this.poses()).contains(pose) ? pose : this.poses()[0];
         this.resetView();
      }

      /// The pose's animation, null for her own.
      String poseAnimation() {
         return this.stem == null || "own".equals(this.pose) ? null : this.stem + "paint_" + this.pose;
      }

      void resetView() {
         float h = this.girl.getBbHeight();
         this.height = h * switch (this.pose) {
            case "sit", "fours" -> 0.3F;
            case "lie" -> 0.16F;
            case "bent" -> 0.42F;
            case "kneel" -> 0.4F;
            default -> 0.55F;
         };
         this.distance = Math.max(1.2F, h * 1.0F);
      }

      void lift(float by) {
         float h = this.girl.getBbHeight();
         this.height = Math.max(-0.2F, Math.min(h * 1.1F, this.height + by));
      }

      Vec3 target() {
         return this.girl.position().add(0.0, this.height, 0.0);
      }

      Vec3 eye() {
         return this.target().subtract(forward(this.yaw, this.pitch).scale(this.distance));
      }
   }

   /// The poses she can hold while drawn on (each girl's `paint_<pose>` animation, tools/girl_poses.py).
   static final String[] POSES = {"stand", "sit", "lie", "bent", "fours", "kneel"};

   static {
      BaseGirlEntity.POSE_OVERRIDE = girl -> session != null && session.girl == girl ? session.poseAnimation() : null;
   }

   private PaintClient() {
   }

   static Vec3 forward(float yaw, float pitch) {
      double y = Math.toRadians(yaw);
      double p = Math.toRadians(pitch);
      return new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
   }

   // ------------------------------------------------------------------------------------------------ her renderer

   /// Before her model: her paint texture over the parts drawn with her texture `body`. Render thread; never throws.
   public static void attach(PortGeoBuffer buffer, BaseGirlEntity girl, Identifier body, PoseStack poseStack) {
      current = null;
      currentMap = null;
      currentSkin = null;
      try {
         Session s = session != null && session.girl == girl ? session : null;
         int[] synced = s == null ? devPaint.getOrDefault(girl, girl.getPaint()) : null;
         PaintMap map = MAPS.get(girl);
         if (s == null && synced.length == 0 && map == null) {
            return;   // nothing on her, never was
         }

         if (map == null) {
            map = new PaintMap();
            MAPS.put(girl, map);
         }

         if (s != null) {
            if (map.source != s || map.rebuildVersion != s.version) {
               map.setOps(s.ops, s);
               map.rebuildVersion = s.version;
            }
         } else if (map.sourceArray != synced && !java.util.Arrays.equals(map.sourceArray, synced)) {
            map.setOps(Paint.decode(synced), synced);
            map.sourceArray = synced;
         } else {
            map.sourceArray = synced;
         }

         current = girl;
         currentMap = map;
         currentBody = body;
         POSE.set(poseStack.last().pose());
         Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
         camX = camera.x;
         camY = camera.y;
         camZ = camera.z;
         if (s != null) {
            s.building = new ArrayList<>();
         }

         // on her skin: dressed, only where her outfit leaves it bare (SkinFaces), never on the clothes
         boolean shows = s != null || girl.getOutfitIndex() == 0;
         if (!shows) {
            currentSkin = skinFaces(girl, body);
            if (currentSkin == ALL_SKIN) {   // this outfit is her nude model
               currentSkin = null;
               shows = true;
            } else {
               shows = currentSkin != null && !currentSkin.isEmpty();
            }
         }

         Identifier texture = map.upload();
         if (shows && texture != null && body != null) {
            buffer.overlayPaint(body, texture);
         }

         if (s != null && body != null && !map.faces.isEmpty()) {   // the pen's preview over it
            if (s.previewMap == null) {
               s.previewMap = new PaintMap(map);
            }

            if (s.preview != s.previewShown) {
               s.previewMap.preview(s.preview);
               s.previewShown = s.preview;
            }

            Identifier preview = s.previewMap.upload();
            if (preview != null) {
               buffer.overlayPaint(body, preview);
            }
         }
      } catch (RuntimeException e) {
         Main.LOGGER.warn("[paint] attach: {}", e.toString());
         current = null;
      }
   }

   /// Each quad of hers as it is drawn (`model`: the model matrix it is drawn with): learned for her paint, placed in
   /// the world for the mouse while she is drawn on. Returns its corners' places in her paint atlas (u v per corner,
   /// for [PortGeoBuffer#paintUv]), null if she has no paint or it isn't placed yet.
   public static float[] quad(BaseGirlEntity girl, PortGeoBuffer buffer, GeoCube cube, GeoQuad quad, Matrix4f model, double vOffset) {
      if (girl != current || currentMap == null || currentBody == null || !currentBody.equals(buffer.boundTexture())) {
         return null;
      }

      SkinFaces.Mask mask = currentSkin == null ? SkinFaces.ALL : currentSkin.get(quad);
      if (mask == null) {
         return null;   // her clothes
      }

      boolean learn = !currentMap.knows(quad);
      boolean pick = session != null && session.girl == girl;
      if (!learn && !pick) {
         return currentMap.atlasUv(quad);
      }

      try {
         Matrix4f rest = com.goonercraft.client.fluid.Wetness.restOf(girl, cube);
         if (rest == null) {
            return null;
         }

         GeoVertex[] vertices = quad.vertices();
         if (vertices.length < 4) {
            return null;
         }

         float[] restAt = new float[12];
         Vector3f r = new Vector3f();
         for (int i = 0; i < 4; i++) {
            rest.transformPosition(vertices[i].posX(), vertices[i].posY(), vertices[i].posZ(), r);
            restAt[i * 3] = r.x;
            restAt[i * 3 + 1] = r.y;
            restAt[i * 3 + 2] = r.z;
         }

         Vector3f n = rest.transformDirection(new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ()));
         float[] normal = PaintMap.norm(new float[]{n.x, n.y, n.z});
         if (learn) {
            currentMap.learn(quad, restAt, normal, mask);
         }

         if (pick) {
            float[] world = new float[12];
            Vector4f p = new Vector4f();
            for (int i = 0; i < 4; i++) {
               p.set(vertices[i].posX(), vertices[i].posY(), vertices[i].posZ(), 1.0F);
               model.transform(p);
               POSE.transform(p);
               world[i * 3] = (float)(p.x + camX);
               world[i * 3 + 1] = (float)(p.y + camY);
               world[i * 3 + 2] = (float)(p.z + camZ);
            }

            session.building.add(new PickFace(world, restAt, normal));
         }

         return currentMap.atlasUv(quad);
      } catch (RuntimeException e) {
         Main.LOGGER.warn("[paint] quad: {}", e.toString());
         return null;
      }
   }

   /// Her dressed model's bare skin faces, null if her models can't be compared (then nothing shows while dressed).
   @SuppressWarnings({"unchecked", "rawtypes"})
   private static Map<com.geckolib.cache.model.GeoQuad, SkinFaces.Mask> skinFaces(BaseGirlEntity girl, Identifier body) {
      if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(girl) instanceof com.goonercraft.client.renderer.GirlRenderer<?> renderer)
         || !(renderer.getGeoModel() instanceof com.goonercraft.client.model.GirlModel<?> model)) {
         return null;
      }

      com.geckolib.cache.model.BakedGeoModel dressed = ((com.goonercraft.client.model.GirlModel)model).portCurrentBakedModel(girl);
      com.geckolib.cache.model.BakedGeoModel nude = ((com.goonercraft.client.model.GirlModel)model).portNudeBakedModel(girl);
      if (dressed == null || nude == null) {
         return null;
      }

      return dressed == nude ? ALL_SKIN : SkinFaces.of(dressed, nude, body);
   }

   /// After her model.
   public static void end(BaseGirlEntity girl) {
      if (girl == current && session != null && session.girl == girl) {
         session.faces = session.building;
      }

      current = null;
      currentMap = null;
   }

   // ------------------------------------------------------------------------------------------------ the session

   /// The spot on her under the ray (world), null if it misses her.
   static Hit pick(Vec3 from, Vec3 dir) {
      if (session == null) {
         return null;
      }

      Hit best = null;
      for (PickFace f : session.faces) {
         for (int[] tri : new int[][]{{0, 1, 2}, {0, 2, 3}}) {
            double[] hit = triangle(from, dir, f.world, tri[0], tri[1], tri[2]);
            if (hit != null && (best == null || hit[0] < best.distance())) {
               double u = hit[1];
               double v = hit[2];
               float[] rest = new float[3];
               for (int k = 0; k < 3; k++) {
                  rest[k] = (float)(f.rest[tri[0] * 3 + k] * (1 - u - v) + f.rest[tri[1] * 3 + k] * u + f.rest[tri[2] * 3 + k] * v);
               }

               float[] w = f.world;
               Vec3 a = new Vec3(w[0], w[1], w[2]);
               Vec3 e1 = new Vec3(w[3], w[4], w[5]).subtract(a);
               Vec3 e3 = new Vec3(w[9], w[10], w[11]).subtract(a);
               Vec3 wn = e1.cross(e3).normalize();
               if (wn.dot(dir) > 0.0) {
                  wn = wn.scale(-1.0);   // towards the camera
               }

               double restLen = Math.sqrt(Math.pow(f.rest[3] - f.rest[0], 2) + Math.pow(f.rest[4] - f.rest[1], 2) + Math.pow(f.rest[5] - f.rest[2], 2));
               double scale = restLen < 1.0E-6 ? 1.0 : e1.length() / restLen;
               best = new Hit(rest, f.normal, hit[0], from.add(dir.scale(hit[0])), wn, scale);
            }
         }
      }

      PaintMap map = best == null ? null : MAPS.get(session.girl);
      return map == null ? best : best.with(map.smoothNormal(best.rest(), best.normal(), 0.09F));
   }

   /// Möller–Trumbore: {distance, u, v} or null.
   private static double[] triangle(Vec3 o, Vec3 d, float[] w, int a, int b, int c) {
      double ax = w[a * 3], ay = w[a * 3 + 1], az = w[a * 3 + 2];
      double e1x = w[b * 3] - ax, e1y = w[b * 3 + 1] - ay, e1z = w[b * 3 + 2] - az;
      double e2x = w[c * 3] - ax, e2y = w[c * 3 + 1] - ay, e2z = w[c * 3 + 2] - az;
      double px = d.y * e2z - d.z * e2y, py = d.z * e2x - d.x * e2z, pz = d.x * e2y - d.y * e2x;
      double det = e1x * px + e1y * py + e1z * pz;
      if (Math.abs(det) < 1.0E-12) {
         return null;
      }

      double inv = 1.0 / det;
      double tx = o.x - ax, ty = o.y - ay, tz = o.z - az;
      double u = (tx * px + ty * py + tz * pz) * inv;
      if (u < 0.0 || u > 1.0) {
         return null;
      }

      double qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x;
      double v = (d.x * qx + d.y * qy + d.z * qz) * inv;
      if (v < 0.0 || u + v > 1.0) {
         return null;
      }

      double t = (e2x * qx + e2y * qy + e2z * qz) * inv;
      return t > 1.0E-4 ? new double[]{t, u, v} : null;
   }

   /// The ray from the session's camera through a point of the screen (0..1 across and down).
   static Vec3[] ray(double sx, double sy) {
      Minecraft mc = Minecraft.getInstance();
      Vec3 eye = session.eye();
      Vec3 fwd = forward(session.yaw, session.pitch);
      double y = Math.toRadians(session.yaw);
      Vec3 right = new Vec3(-Math.cos(y), 0.0, -Math.sin(y));
      Vec3 up = right.cross(fwd).normalize();
      double fov = Math.toRadians(mc.options.fov().get());
      double tan = Math.tan(fov / 2.0);
      double aspect = (double)mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
      double nx = sx * 2.0 - 1.0;
      double ny = 1.0 - sy * 2.0;
      Vec3 dir = fwd.add(right.scale(nx * tan * aspect)).add(up.scale(ny * tan)).normalize();
      return new Vec3[]{eye, dir};
   }

   /// The camera while drawing (eye, yaw, pitch), null otherwise ([com.goonercraft.mixin.PortCameraMixin]).
   public static Object[] camera() {
      Session s = session;
      if (s == null || s.girl.isRemoved()) {
         return null;
      }

      return new Object[]{s.eye(), s.yaw, s.pitch};
   }

   /// Whether the drawing mode is on (no hand drawn, her paint from the session).
   public static boolean active() {
      return session != null;
   }

   private static boolean hudWasHidden;

   static void begin(BaseGirlEntity girl) {
      session = new Session(girl);
      girl.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, 0);   // nude here at once (the server undresses her too)
      var hud = Minecraft.getInstance().gui.hud;
      hudWasHidden = hud.isHidden();
      if (!hudWasHidden) {
         hud.toggle();   // no hotbar or crosshair over her while drawing (like F1)
      }
   }

   static void stop() {
      if (session != null && session.previewMap != null) {
         session.previewMap.close();
      }

      if (session != null) {
         PaintMap map = MAPS.get(session.girl);
         if (map != null) {
            map.sourceArray = null;   // her synced paint again (saved or not)
         }
      }

      if (session != null) {
         var hud = Minecraft.getInstance().gui.hud;
         if (hud.isHidden() != hudWasHidden) {
            hud.toggle();
         }
      }

      session = null;
   }

   /// The session's ops changed: painted again.
   static void changed() {
      if (session != null) {
         session.version++;
      }
   }

   /// A new op (or one growing) painted at once without starting over.
   static void paintLive(Paint.Op op, int from, int to) {
      if (session == null) {
         return;
      }

      PaintMap map = MAPS.get(session.girl);
      if (map == null || map.rebuild) {
         return;
      }

      if (op.type == Paint.STAMP) {
         map.apply(op);
      } else {
         for (int p = Math.max(0, from); p <= to; p++) {
            map.segment(op, p == 0 ? 0 : p - 1, p);
         }

         map.composite(op);
         map.any = true;
      }
   }

   /// Dev: paint on a girl's client copy only (tests), as if synced.
   public static void devSet(BaseGirlEntity girl, int[] paint) {
      PaintMap map = MAPS.get(girl);
      if (map == null) {
         map = new PaintMap();
         MAPS.put(girl, map);
      }

      map.setOps(Paint.decode(paint), paint);
      map.sourceArray = paint;
      devPaint.put(girl, paint);
   }

   static final Map<BaseGirlEntity, int[]> devPaint = new WeakHashMap<>();

   /// Every frame while drawing: she faces the way she did when it began, her head too (no turning to look at him).
   @SubscribeEvent
   public static void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
      Session s = session;
      if (s == null) {
         return;
      }

      BaseGirlEntity g = s.girl;
      g.yBodyRot = g.yBodyRotO = s.facing;
      g.setYRot(s.facing);
      g.yRotO = s.facing;
      g.setYHeadRot(s.facing);
      g.yHeadRotO = s.facing;
      g.setXRot(0.0F);
      g.xRotO = 0.0F;
      if (g.getOutfitIndex() != 0) {
         g.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, 0);
      }
   }

   @SubscribeEvent
   public static void onRenderHand(RenderHandEvent event) {
      if (session != null) {
         event.setCanceled(true);
      }
   }

   @SubscribeEvent
   public static void onTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (session != null && (session.girl.isRemoved() || mc.player == null || !(mc.gui.screen() instanceof PaintScreen))) {
         stop();
      }

      if (mc.level == null) {
         for (PaintMap map : MAPS.values()) {
            map.close();
         }

         MAPS.clear();
      } else if (mc.level.getGameTime() % 200 == 0) {
         MAPS.entrySet().removeIf(e -> {
            boolean gone = e.getKey().isRemoved();
            if (gone) {
               e.getValue().close();
            }

            return gone;
         });
      }
   }
}
