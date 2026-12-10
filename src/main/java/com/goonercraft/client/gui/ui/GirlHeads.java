package com.goonercraft.client.gui.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.goonercraft.Main;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.compat.PortGeo;
import com.goonercraft.entity.BaseGirlEntity;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// CLIENT: a girl's face as a small square icon (map tab list and markers), made from her own model and texture. The
/// square is the front of her `head` bone's own head cube; on it go the front faces of the bones under the head that sit
/// on that face (eyes, brows, mouth, nose, bangs), front most last, clipped to the square. Left out: bones named like
/// headwear or extras ([#SKIP]: hats, caps, helmets, blush, the heart), cubes that stick out above the head or lie
/// mostly off the face ([#ON_FACE]), cubes far in front of it, and cubes turned more than [#MAX_TURN] degrees (lashes).
///
/// Her spare expressions sit just behind the face in the model, so the default one in front wins. A girl whose face is
/// set by a face animation that always plays (Amalyth's `face_normal` layer) gets its first frame applied to the face
/// bones first (moves and hides; turns are ignored). Made once per kind of girl; a kind without a usable model gets a
/// coloured square with her initial.
public final class GirlHeads {
   private static final Logger LOGGER = LoggerFactory.getLogger("goonercraft heads");
   /// Pixels of the made icon (drawn smaller or larger as needed).
   static final int SIZE = 32;
   static final float MAX_TURN = 20.0F;
   /// Bones under the head (with everything under them) never drawn: headwear and extras that aren't her face.
   static final String[] SKIP = {"hat", "helm", "cap", "hood", "crown", "blush", "heart", "cum", "tear", "sweat"};
   /// Part of a cube that has to lie on the face square for it to count as part of the face.
   static final float ON_FACE = 0.6F;
   private static final Map<String, Optional<Identifier>> FACES = new HashMap<>();

   private record Face(float z, float x, float y, float w, float h, float u, float v, float us, float vs) {
   }

   /// A bone in the face animation's first frame: its move (null: none) and whether it is scaled away.
   private record Pose(float[] move, boolean hidden) {
   }

   /// The head cube's front (model units).
   private record Square(float x0, float y0, float x1, float y1, float z) {
   }

   private GirlHeads() {
   }

   /// Draws her face at `x`, `y`, `size` px square (a square in `fallback` with her initial if she has none).
   public static void draw(GuiGraphicsExtractor g, String type, String name, int x, int y, int size, int fallback) {
      Identifier face = face(type);
      if (face != null) {
         g.blit(RenderPipelines.GUI_TEXTURED, face, x, y, 0.0F, 0.0F, size, size, SIZE, SIZE, SIZE, SIZE);
         return;
      }

      g.fill(x, y, x + size, y + size, fallback);
      if (size >= 8 && name != null && !name.isEmpty()) {
         UiDraw.centeredText(g, name.substring(0, 1), x + size / 2 + 1, y + (size - 8) / 2, UiTheme.OUTLINE);
      }
   }

   /// Her face texture, made the first time (null when it can't be made).
   public static Identifier face(String type) {
      return FACES.computeIfAbsent(type, GirlHeads::make).orElse(null);
   }

   private static Optional<Identifier> make(String type) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return Optional.empty();
      }

      try {
         Identifier id = type.contains(":") ? Identifier.parse(type) : Identifier.fromNamespaceAndPath(Main.MODID, type);
         Entity entity = BuiltInRegistries.ENTITY_TYPE.getOptional(id).map(t -> t.create(mc.level, EntitySpawnReason.LOAD)).orElse(null);
         if (!(entity instanceof BaseGirlEntity girl)) {
            return Optional.empty();
         }

         // only asked for her model and texture: never registered or added to the level
         @SuppressWarnings("unchecked")
         GirlModelBase<BaseGirlEntity> model = (GirlModelBase<BaseGirlEntity>)girl.getGeoModel();
         if (model == null) {
            return Optional.empty();
         }

         Identifier texture = model.getTextureLocation(girl);
         Identifier geo = PortGeo.model(model.getModelLocation(girl).toString());
         Identifier geoFile = Identifier.fromNamespaceAndPath(geo.getNamespace(), "geckolib/models/" + geo.getPath() + ".geo.json");
         Identifier animation = PortGeo.animation(model.getAnimationFileLocation(girl).toString());
         Identifier animationFile = Identifier.fromNamespaceAndPath(animation.getNamespace(),
            "geckolib/animations/" + animation.getPath() + ".animation.json");
         NativeImage image = render(geoFile, texture, facePose(animationFile));
         if (image == null) {
            return Optional.empty();
         }

         String name = "head_" + id.getPath();
         Identifier location = Identifier.fromNamespaceAndPath(Main.MODID, "dynamic/" + name);
         mc.getTextureManager().register(location, new DynamicTexture(() -> name, image));
         return Optional.of(location);
      } catch (Exception e) {
         LOGGER.warn("Couldn't make the face icon of {}", type, e);
         return Optional.empty();
      }
   }

   /// The first frame of her `face_normal` animation, bone by bone (empty when she has none).
   private static Map<String, Pose> facePose(Identifier file) {
      Map<String, Pose> poses = new HashMap<>();
      Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(file);
      if (resource.isEmpty()) {
         return poses;
      }

      try (Reader reader = new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8)) {
         JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
         JsonObject face = null;
         for (Map.Entry<String, JsonElement> entry : animations.entrySet()) {
            if (entry.getKey().endsWith(".face_normal")) {
               face = entry.getValue().getAsJsonObject();
               if (!entry.getKey().startsWith("animation.shared.")) {
                  break;   // her own over the shared one
               }
            }
         }

         if (face == null || !face.has("bones")) {
            return poses;
         }

         for (Map.Entry<String, JsonElement> entry : face.getAsJsonObject("bones").entrySet()) {
            JsonObject bone = entry.getValue().getAsJsonObject();
            float[] move = bone.has("position") ? firstFrame(bone.get("position")) : null;
            float[] scale = bone.has("scale") ? firstFrame(bone.get("scale")) : null;
            boolean hidden = scale != null && (Math.abs(scale[0]) < 1.0E-4F || Math.abs(scale[1]) < 1.0E-4F || Math.abs(scale[2]) < 1.0E-4F);
            poses.put(entry.getKey(), new Pose(move, hidden));
         }
      } catch (Exception e) {
         LOGGER.warn("Couldn't read the face animation {}", file, e);
      }

      return poses;
   }

   /// A channel's value at its first keyframe (a plain vector, `{"vector": ...}` or keyframes by time); molang reads 0.
   private static float[] firstFrame(JsonElement channel) {
      JsonElement value = channel;
      if (channel.isJsonObject()) {
         JsonObject object = channel.getAsJsonObject();
         if (object.has("vector")) {
            value = object.get("vector");
         } else {
            String first = null;
            for (String key : object.keySet()) {
               if (first == null || number(key) < number(first)) {
                  first = key;
               }
            }

            if (first == null) {
               return null;
            }

            value = object.get(first);
            if (value.isJsonObject()) {
               JsonObject key = value.getAsJsonObject();
               value = key.has("vector") ? key.get("vector") : key.has("post") ? key.get("post") : key.get("pre");
               if (value != null && value.isJsonObject() && value.getAsJsonObject().has("vector")) {
                  value = value.getAsJsonObject().get("vector");
               }
            }
         }
      }

      if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() < 3) {
         return null;
      }

      JsonArray array = value.getAsJsonArray();
      return new float[]{number(array.get(0)), number(array.get(1)), number(array.get(2))};
   }

   private static float number(JsonElement element) {
      try {
         return element.getAsFloat();
      } catch (Exception e) {
         return 0.0F;
      }
   }

   private static float number(String text) {
      try {
         return Float.parseFloat(text);
      } catch (NumberFormatException e) {
         return 0.0F;
      }
   }

   /// Draws the face square onto a [#SIZE] square.
   private static NativeImage render(Identifier geoFile, Identifier textureFile, Map<String, Pose> poses) throws Exception {
      Minecraft mc = Minecraft.getInstance();
      JsonObject geometry;
      try (Reader reader = new InputStreamReader(mc.getResourceManager().getResource(geoFile).orElseThrow().open(), StandardCharsets.UTF_8)) {
         geometry = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
      }

      JsonObject description = geometry.getAsJsonObject("description");
      float textureWidth = description.has("texture_width") ? description.get("texture_width").getAsFloat() : 64.0F;
      float textureHeight = description.has("texture_height") ? description.get("texture_height").getAsFloat() : 64.0F;
      Map<String, List<JsonObject>> children = new HashMap<>();
      JsonObject head = null;
      for (JsonElement element : geometry.getAsJsonArray("bones")) {
         JsonObject bone = element.getAsJsonObject();
         String parent = bone.has("parent") ? bone.get("parent").getAsString() : "";
         children.computeIfAbsent(parent, k -> new ArrayList<>()).add(bone);
         if (head == null && bone.get("name").getAsString().equalsIgnoreCase("head")) {
            head = bone;
         }
      }

      if (head == null || !head.has("cubes") || head.getAsJsonArray("cubes").isEmpty()) {
         return null;
      }

      // the square: the head cube's front, made square around its middle
      JsonObject cube = head.getAsJsonArray("cubes").get(0).getAsJsonObject();
      float[] origin = floats(cube.getAsJsonArray("origin"));
      float[] size = floats(cube.getAsJsonArray("size"));
      Square square = new Square(origin[0], origin[1], origin[0] + size[0], origin[1] + size[1], origin[2]);
      List<Face> faces = new ArrayList<>();
      collect(head, children, poses, square, new float[3], true, faces);
      faces.sort((a, b) -> Float.compare(b.z, a.z));   // back first
      float side = Math.max(size[0], size[1]);
      float left = origin[0] + size[0] / 2.0F + side / 2.0F;   // the viewer's left is the model's +x
      float top = origin[1] + size[1] / 2.0F + side / 2.0F;

      NativeImage texture;
      try (InputStream in = mc.getResourceManager().getResource(textureFile).orElseThrow().open()) {
         texture = NativeImage.read(in);
      }

      NativeImage out = new NativeImage(SIZE, SIZE, true);
      try {
         float scaleU = texture.getWidth() / textureWidth;
         float scaleV = texture.getHeight() / textureHeight;
         for (Face face : faces) {
            for (int py = 0; py < SIZE; py++) {
               float wy = top - (py + 0.5F) * side / SIZE;
               if (wy < face.y || wy >= face.y + face.h) {
                  continue;
               }

               float tv = (face.y + face.h - wy) / face.h;
               for (int px = 0; px < SIZE; px++) {
                  float wx = left - (px + 0.5F) * side / SIZE;
                  if (wx < face.x || wx >= face.x + face.w) {
                     continue;
                  }

                  float tu = (face.x + face.w - wx) / face.w;
                  int u = Math.clamp((int)Math.floor((face.u + tu * face.us) * scaleU), 0, texture.getWidth() - 1);
                  int v = Math.clamp((int)Math.floor((face.v + tv * face.vs) * scaleV), 0, texture.getHeight() - 1);
                  int colour = texture.getPixel(u, v);
                  if ((colour >>> 24) >= 128) {
                     out.setPixel(px, py, colour | 0xFF000000);
                  }
               }
            }
         }
      } finally {
         texture.close();
      }

      return out;
   }

   /// The front (north) faces on the face square of a bone's cubes and of all bones below it. `move` is the face
   /// animation's move summed down the bones (an animation's x runs against the model's).
   private static void collect(JsonObject bone, Map<String, List<JsonObject>> children, Map<String, Pose> poses, Square square, float[] move,
      boolean isHead, List<Face> faces) {
      String name = bone.get("name").getAsString();
      if (!isHead) {
         String lower = name.toLowerCase(Locale.ROOT);
         for (String skip : SKIP) {
            if (lower.contains(skip)) {
               return;
            }
         }

         Pose pose = poses.get(name);
         if (pose != null && pose.hidden) {
            return;
         }

         if (pose != null && pose.move != null) {
            move = new float[]{move[0] - pose.move[0], move[1] + pose.move[1], move[2] + pose.move[2]};
         }
      }

      if (bone.has("cubes")) {
         boolean first = isHead;
         for (JsonElement element : bone.getAsJsonArray("cubes")) {
            JsonObject cube = element.getAsJsonObject();
            boolean headCube = first;
            first = false;
            if (cube.has("rotation")) {
               float[] turn = floats(cube.getAsJsonArray("rotation"));
               if (Math.max(Math.abs(turn[0]), Math.max(Math.abs(turn[1]), Math.abs(turn[2]))) > MAX_TURN) {
                  continue;
               }
            }

            float[] origin = floats(cube.getAsJsonArray("origin"));
            float[] size = floats(cube.getAsJsonArray("size"));
            float x = origin[0] + move[0];
            float y = origin[1] + move[1];
            float z = origin[2] + move[2];
            float w = size[0];
            float h = size[1];
            if (w <= 0.0F || h <= 0.0F) {
               continue;
            }

            if (!headCube) {
               float onX = Math.max(0.0F, Math.min(x + w, square.x1) - Math.max(x, square.x0));
               float onY = Math.max(0.0F, Math.min(y + h, square.y1) - Math.max(y, square.y0));
               boolean onFace = onX * onY >= ON_FACE * w * h;
               boolean above = y + h > square.y1 + 0.25F;   // hats and caps
               boolean before = z < square.z - 1.0F;        // visors, things held up
               if (!onFace || above || before) {
                  continue;
               }
            }

            JsonElement uv = cube.get("uv");
            float u;
            float v;
            float us;
            float vs;
            if (uv == null) {
               continue;
            } else if (uv.isJsonArray()) {   // box uv: the front sits right of the side, below the top
               float[] at = floats(uv.getAsJsonArray());
               u = at[0] + size[2];
               v = at[1] + size[2];
               us = size[0];
               vs = size[1];
            } else if (uv.getAsJsonObject().has("north")) {
               JsonObject north = uv.getAsJsonObject().getAsJsonObject("north");
               float[] at = floats(north.getAsJsonArray("uv"));
               float[] span = north.has("uv_size") ? floats(north.getAsJsonArray("uv_size")) : new float[]{size[0], size[1]};
               u = at[0];
               v = at[1];
               us = span[0];
               vs = span[1];
            } else {
               continue;
            }

            faces.add(new Face(z, x, y, w, h, u, v, us, vs));
         }
      }

      for (JsonObject child : children.getOrDefault(name, List.of())) {
         collect(child, children, poses, square, move, false, faces);
      }
   }

   private static float[] floats(JsonArray array) {
      float[] values = new float[array.size()];
      for (int i = 0; i < values.length; i++) {
         values[i] = array.get(i).getAsFloat();
      }

      return values;
   }
}
