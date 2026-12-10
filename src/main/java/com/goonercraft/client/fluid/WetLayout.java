package com.goonercraft.client.fluid;

import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.CuboidGeoBone;
import com.geckolib.cache.model.cuboid.GeoCube;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/// CLIENT: where a girl model's body parts sit in her texture, for the wetness overlay ([WetMap]).
///
/// Every cube face of a GeckoLib model has its own rectangle in the texture (box UV), so a body region maps to texture
/// pixels without any ray casting. The texture space is the model's own 64 x 64 grid of model pixels ([#GRID]; the
/// girls' 4096 px textures paint 64 texels per model pixel); the overlay has [#SUB] x [#SUB] texels per model pixel
/// ([#RES]), so its edges follow the cubes while the wetness itself steps in whole model pixels.
///   - per overlay texel: the region of the cube face it belongs to ([#region]), NONE where no face of this space is;
///   - per model pixel (block): its region, and the bind pose position and normal of the face point it shows
///     ([#pos], [#nrm]), so contact spots are found by distance to a bone (her hole, her mouth) whatever the model.
/// Her body only: the player stand-in (`steve`, drawn with the skin texture) is left out; his dick has no UV layout of
/// its own and gets one wetness value ([Wetness]). Built once per baked model.
final class WetLayout {
   static final int GRID = 64;
   static final int SUB = 4;
   static final int RES = GRID * SUB;

   /// Each painted cube's rest pose (her model at rest, no animation): cube vertex -> rest position in blocks. The cum on
   /// her lives at rest positions ([WetMap#paintCum]), so it is one surface for the whole model: the stacked parts (thigh
   /// flesh over the leg) and the many small cubes of a round butt all show the same stain at the same spot.
   final java.util.IdentityHashMap<GeoCube, Matrix4f> rest = new java.util.IdentityHashMap<>();

   static final byte NONE = 0;
   static final byte HEAD = 1;
   static final byte MOUTH = 2;
   static final byte NECK = 3;
   static final byte CHEST = 4;
   static final byte HIPS = 5;
   static final byte LEGS = 6;
   static final byte ARMS = 7;
   static final byte HANDS = 8;
   /// Not painted, nor anything below it (hair, eyes, armor, accessories).
   static final byte BLOCKED = -1;

   final byte[] region = new byte[RES * RES];
   final byte[] blockRegion = new byte[GRID * GRID];
   final float[] pos = new float[GRID * GRID * 3];
   final float[] nrm = new float[GRID * GRID * 3];
   /// Bind pose pivot of every bone (model space, blocks).
   final Map<String, Vector3f> pivots = new HashMap<>();
   /// Per block: how much of it the face it shows covers (the biggest wins).
   private final float[] cover = new float[GRID * GRID];
   /// Contact weights per kind ([Wetness.Kind]), made on first use.
   final Map<Object, float[]> weights = new HashMap<>();
   /// Per block 0..1: how much sweat it takes (forehead, chest, back), made on first use.
   float[] sweat;
   boolean any;
   /// Every bone's region ([#classify]; BLOCKED for the stand-in and what isn't her skin or clothes): which cubes catch
   /// fluid ([BodyFluid]).
   final Map<String, Byte> boneRegion = new HashMap<>();
   /// Fluid anchors in their bone's own frame (origin at its pivot, its bind rotation), blocks: `mouth` (the middle of
   /// her mouth's pieces, else the front of her head low down), `nut` (the tip of the stand-in's dick: the point of its
   /// head farthest from his body), her holes (their pivot). See [BodyFluid#anchor].
   final Map<String, Vector3f> anchorLocal = new HashMap<>();
   /// The bone whose frame each anchor is in.
   final Map<String, String> anchorBone = new HashMap<>();
   /// Each bone's parent bone (by name): which bones lie under another ([BodyFluid]'s dick tracking).
   final Map<String, String> boneParent = new HashMap<>();
   static final java.util.Set<String> ANCHOR_BONES = java.util.Set.of("mouth", "head", "nut", "cock", "vagina", "asshole", "fuckhole");

   private WetLayout() {
   }

   static WetLayout build(BakedGeoModel model) {
      WetLayout layout = new WetLayout();
      for (GeoBone top : model.topLevelBones()) {
         layout.walk(top, new Matrix4f(), CHEST, !"steve".equals(top.name()));
      }

      try {
         layout.anchors(model);
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[fluid] anchors: {}", e.toString());
      }

      return layout;
   }

   private void walk(GeoBone bone, Matrix4f parent, byte inherited, boolean paint) {
      float px = bone.pivotX() / 16.0F;
      float py = bone.pivotY() / 16.0F;
      float pz = bone.pivotZ() / 16.0F;
      this.pivots.putIfAbsent(bone.name(), parent.transformPosition(new Vector3f(px, py, pz)));
      Matrix4f m = new Matrix4f(parent).translate(px, py, pz);
      if (bone.baseRotZ() != 0.0F) {
         m.rotateZ(bone.baseRotZ());
      }

      if (bone.baseRotY() != 0.0F) {
         m.rotateY(bone.baseRotY());
      }

      if (bone.baseRotX() != 0.0F) {
         m.rotateX(bone.baseRotX());
      }

      m.translate(-px, -py, -pz);
      byte region = classify(bone.name(), inherited);
      this.boneRegion.put(bone.name(), paint ? region : BLOCKED);
      if (paint && region > NONE && bone instanceof CuboidGeoBone cuboid) {
         for (GeoCube cube : cuboid.cubes) {
            Matrix4f cm = new Matrix4f(m);
            if (cube.hasRotation()) {
               float cx = (float)cube.pivot().x / 16.0F;
               float cy = (float)cube.pivot().y / 16.0F;
               float cz = (float)cube.pivot().z / 16.0F;
               cm.translate(cx, cy, cz).rotateZ((float)cube.rotation().z).rotateY((float)cube.rotation().y).rotateX((float)cube.rotation().x)
                  .translate(-cx, -cy, -cz);
            }

            this.rest.put(cube, cm);
            for (GeoQuad quad : cube.quads()) {
               if (quad != null) {
                  this.face(quad, cm, region);
               }
            }
         }
      }

      for (GeoBone child : bone.children()) {
         this.boneParent.put(child.name(), bone.name());
         this.walk(child, m, region, paint);
      }
   }

   /// Whether `bone` is `ancestor` or lies under it.
   boolean under(String bone, String ancestor) {
      for (String b = bone; b != null; b = this.boneParent.get(b)) {
         if (b.equals(ancestor)) {
            return true;
         }
      }

      return false;
   }

   /// Marks one cube face: its overlay texels and the blocks it covers most.
   private void face(GeoQuad quad, Matrix4f m, byte region) {
      GeoVertex[] vertices = quad.vertices();
      if (vertices.length != 4) {
         return;
      }

      float minU = 1.0F, minV = 1.0F, maxU = 0.0F, maxV = 0.0F;
      for (GeoVertex vertex : vertices) {
         minU = Math.min(minU, vertex.texU());
         maxU = Math.max(maxU, vertex.texU());
         minV = Math.min(minV, vertex.texV());
         maxV = Math.max(maxV, vertex.texV());
      }

      if (maxU - minU < 1.0E-6F || maxV - minV < 1.0E-6F || maxU <= 0.0F || maxV <= 0.0F || minU >= 1.0F || minV >= 1.0F) {
         return;
      }

      this.any = true;
      int x0 = Math.max(0, (int)Math.floor(minU * RES + 1.0E-3F));
      int x1 = Math.min(RES, (int)Math.ceil(maxU * RES - 1.0E-3F));
      int y0 = Math.max(0, (int)Math.floor(minV * RES + 1.0E-3F));
      int y1 = Math.min(RES, (int)Math.ceil(maxV * RES - 1.0E-3F));
      for (int y = y0; y < y1; y++) {
         for (int x = x0; x < x1; x++) {
            if (this.region[y * RES + x] == NONE) {
               this.region[y * RES + x] = region;
            }
         }
      }

      // the corners by their place in the rectangle (a mirrored face has its UVs the other way round)
      Vector3f[] corner = new Vector3f[4];
      for (GeoVertex vertex : vertices) {
         int s = vertex.texU() > (minU + maxU) * 0.5F ? 1 : 0;
         int t = vertex.texV() > (minV + maxV) * 0.5F ? 2 : 0;
         corner[s + t] = m.transformPosition(new Vector3f(vertex.posX(), vertex.posY(), vertex.posZ()));
      }

      for (Vector3f c : corner) {
         if (c == null) {
            return;
         }
      }

      Vector3f normal = m.transformDirection(new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ()));
      if (normal.lengthSquared() > 1.0E-8F) {
         normal.normalize();
      }

      int bx0 = Math.max(0, (int)Math.floor(minU * GRID));
      int bx1 = Math.min(GRID - 1, (int)Math.ceil(maxU * GRID) - 1);
      int by0 = Math.max(0, (int)Math.floor(minV * GRID));
      int by1 = Math.min(GRID - 1, (int)Math.ceil(maxV * GRID) - 1);
      for (int by = by0; by <= by1; by++) {
         for (int bx = bx0; bx <= bx1; bx++) {
            float u0 = Math.max(minU, bx / (float)GRID);
            float u1 = Math.min(maxU, (bx + 1) / (float)GRID);
            float v0 = Math.max(minV, by / (float)GRID);
            float v1 = Math.min(maxV, (by + 1) / (float)GRID);
            float area = (u1 - u0) * (v1 - v0);
            int b = by * GRID + bx;
            if (area <= this.cover[b]) {
               continue;
            }

            this.cover[b] = area;
            this.blockRegion[b] = region;
            float s = ((u0 + u1) * 0.5F - minU) / (maxU - minU);
            float t = ((v0 + v1) * 0.5F - minV) / (maxV - minV);
            for (int k = 0; k < 3; k++) {
               float top = corner[0].get(k) + (corner[1].get(k) - corner[0].get(k)) * s;
               float bottom = corner[2].get(k) + (corner[3].get(k) - corner[2].get(k)) * s;
               this.pos[b * 3 + k] = top + (bottom - top) * t;
               this.nrm[b * 3 + k] = normal.get(k);
            }
         }
      }
   }

   /// Finds [#anchorLocal] from the bind pose.
   private void anchors(BakedGeoModel model) {
      Map<String, Matrix4f> frames = new HashMap<>();
      Map<String, java.util.List<Vector3f>> points = new HashMap<>();
      for (GeoBone top : model.topLevelBones()) {
         this.anchorWalk(top, new Matrix4f(), frames, points, java.util.List.of());
      }

      for (String name : new String[]{"vagina", "asshole", "fuckhole", "cock"}) {
         if (frames.containsKey(name)) {
            // her vagina: the middle of its own cubes (her lips; some models put the bone's pivot far off them,
            // Bia's at her feet), the others at their pivot
            java.util.List<Vector3f> own = points.get(name);
            this.anchorLocal.put(name, "vagina".equals(name) && own != null && !own.isEmpty() ? center(own) : new Vector3f());
            this.anchorBone.put(name, name);
         }
      }

      java.util.List<Vector3f> mouth = points.get("mouth");
      if (frames.containsKey("mouth") && mouth != null && !mouth.isEmpty()) {
         this.anchorLocal.put("mouth", center(mouth));
         this.anchorBone.put("mouth", "mouth");
      } else if (points.get("head") != null && !points.get("head").isEmpty()) {
         // the front of her head (she faces -z), a fifth up from its bottom (points are in the head's frame already)
         Vector3f min = new Vector3f(Float.MAX_VALUE);
         Vector3f max = new Vector3f(-Float.MAX_VALUE);
         for (Vector3f p : points.get("head")) {
            min.min(p);
            max.max(p);
         }

         this.anchorLocal.put("mouth", new Vector3f((min.x + max.x) * 0.5F, min.y + (max.y - min.y) * 0.22F, min.z));
         this.anchorBone.put("mouth", "head");
      }

      java.util.List<Vector3f> nut = points.get("nut");
      Vector3f base = this.pivot("cock", "shaft");
      if (nut != null && !nut.isEmpty() && base != null) {
         // the head's points farthest from the root of his dick: their middle is the tip
         Vector3f root = frames.get("nut").transformPosition(new Vector3f(base));
         nut.sort((a, b) -> Float.compare(b.distanceSquared(root), a.distanceSquared(root)));
         this.anchorLocal.put("nut", center(nut.subList(0, Math.max(1, nut.size() / 10))));
         this.anchorBone.put("nut", "nut");
      }
   }

   /// Collects the bind pose vertices below each anchor bone, in that bone's frame (points are local to it).
   private void anchorWalk(GeoBone bone, Matrix4f parent, Map<String, Matrix4f> frames, Map<String, java.util.List<Vector3f>> points,
      java.util.List<String> open) {
      float px = bone.pivotX() / 16.0F;
      float py = bone.pivotY() / 16.0F;
      float pz = bone.pivotZ() / 16.0F;
      Matrix4f frame = new Matrix4f(parent).translate(px, py, pz);
      if (bone.baseRotZ() != 0.0F) {
         frame.rotateZ(bone.baseRotZ());
      }

      if (bone.baseRotY() != 0.0F) {
         frame.rotateY(bone.baseRotY());
      }

      if (bone.baseRotX() != 0.0F) {
         frame.rotateX(bone.baseRotX());
      }

      Matrix4f m = new Matrix4f(frame).translate(-px, -py, -pz);
      java.util.List<String> here = open;
      if (ANCHOR_BONES.contains(bone.name()) && !frames.containsKey(bone.name())) {
         frames.put(bone.name(), new Matrix4f(frame).invert());   // model -> bone frame
         points.put(bone.name(), new java.util.ArrayList<>());
         here = new java.util.ArrayList<>(open);
         here.add(bone.name());
      }

      if (!here.isEmpty() && bone instanceof CuboidGeoBone cuboid) {
         for (GeoCube cube : cuboid.cubes) {
            Matrix4f cm = new Matrix4f(m);
            if (cube.hasRotation()) {
               float cx = (float)cube.pivot().x / 16.0F;
               float cy = (float)cube.pivot().y / 16.0F;
               float cz = (float)cube.pivot().z / 16.0F;
               cm.translate(cx, cy, cz).rotateZ((float)cube.rotation().z).rotateY((float)cube.rotation().y).rotateX((float)cube.rotation().x)
                  .translate(-cx, -cy, -cz);
            }

            for (GeoQuad quad : cube.quads()) {
               if (quad == null) {
                  continue;
               }

               for (GeoVertex vertex : quad.vertices()) {
                  Vector3f q = cm.transformPosition(new Vector3f(vertex.posX(), vertex.posY(), vertex.posZ()));
                  for (String name : here) {
                     points.get(name).add(frames.get(name).transformPosition(new Vector3f(q)));
                  }
               }
            }
         }
      }

      for (GeoBone child : bone.children()) {
         this.anchorWalk(child, m, frames, points, here);
      }
   }

   private static Vector3f center(java.util.List<Vector3f> points) {
      Vector3f min = new Vector3f(Float.MAX_VALUE);
      Vector3f max = new Vector3f(-Float.MAX_VALUE);
      for (Vector3f p : points) {
         min.min(p);
         max.max(p);
      }

      return min.add(max).mul(0.5F);
   }

   /// A body bone's region by its name, else its parent's. Covers the names the girl models use (Jenny's `booty`,
   /// `cheekL`, `upperBody`, the villager woman's and the others' variations).
   static byte classify(String name, byte inherited) {
      if (inherited == BLOCKED) {
         return BLOCKED;
      }

      String n = name.toLowerCase(Locale.ROOT);
      if (n.startsWith("armor") || n.startsWith("hair") || n.contains("eye") || n.contains("iris") || n.contains("irsis") || n.contains("lash")
         || n.contains("brow") || n.startsWith("white") || n.startsWith("closed") || n.startsWith("open") || n.startsWith("blush")
         || n.startsWith("heart") || n.startsWith("cum") || n.startsWith("item") || n.startsWith("weapon") || n.startsWith("girlcam")
         || n.startsWith("customhead") || n.startsWith("customshoe") || n.contains("flower") || n.startsWith("bell") || n.startsWith("choker")
         || n.contains("ribbon") || n.startsWith("bow") || n.contains("horn") || n.contains("wing") || n.contains("halo") || n.contains("hat")
         || n.contains("glasses") || n.startsWith("sweat") || n.startsWith("tear") || n.startsWith("steve") || n.contains("condom")) {
         return BLOCKED;
      }

      if (n.startsWith("mouth") || n.contains("lip") || n.contains("tongue")) {
         return MOUTH;
      }

      if (n.equals("head") || n.startsWith("face")) {
         return HEAD;
      }

      if (n.startsWith("neck")) {
         return NECK;
      }

      if (n.contains("hand") || n.contains("finger") || n.startsWith("lowerarm") || n.contains("forearm")) {
         return HANDS;
      }

      if (n.startsWith("arm") || n.contains("ellbow") || n.contains("elbow") || n.contains("shoulder") || n.contains("upperarm")) {
         return ARMS;
      }

      if (n.contains("vagina") || n.contains("pussy") || n.contains("fuckhole") || n.contains("asshole") || n.contains("booty")
         || n.contains("butt") || n.startsWith("hip") || n.contains("cheek") || n.contains("inside") || n.contains("crotch")) {
         return HIPS;
      }

      if (n.contains("leg") || n.contains("shin") || n.contains("knee") || n.contains("thigh") || n.startsWith("curves") || n.contains("calf")
         || n.contains("foot") || n.contains("feet") || n.contains("toe") || n.contains("ankle")) {
         return LEGS;
      }

      if (n.contains("boob") || n.contains("breast") || n.contains("nipple") || n.contains("torso") || n.contains("upperbody")
         || n.contains("chest") || n.contains("midsection") || n.contains("belly") || n.contains("tummy") || n.contains("waist")) {
         return CHEST;
      }

      return inherited;
   }

   /// The bind pose position of the first of these bones the model has, or null.
   Vector3f pivot(String... names) {
      for (String name : names) {
         Vector3f pivot = this.pivots.get(name);
         if (pivot != null) {
            return pivot;
         }
      }

      return null;
   }

   /// A stable 0..1 number per block (the ragged edges of a wet patch, where the sweat beads are).
   static float hash(int block, int salt) {
      int h = block * 0x9E3779B1 + salt * 0x85EBCA6B;
      h ^= h >>> 15;
      h *= 0x2C1B3C6D;
      h ^= h >>> 12;
      h *= 0x297A2D39;
      h ^= h >>> 15;
      return (h >>> 8) / (float)(1 << 24);
   }
}
