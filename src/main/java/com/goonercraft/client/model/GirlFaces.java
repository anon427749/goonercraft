package com.goonercraft.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.entity.BaseGirlEntity;
import java.io.Reader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/// CLIENT: a girl's face while she talks ([com.goonercraft.dialogue.Dialogue] lines have a `face`): her eyes
/// controller plays `animation.<her group>.face_<face>` instead of its usual one (blinking) for a few seconds, and while
/// her line types out it flips to `face_talk` and back so her mouth moves. Girls whose animation file lacks a face just
/// keep theirs. Faces are animations of her own face bones (eyes, brows, mouths, blush - e.g. Jenny's `face_happy`,
/// `face_angry`, `face_sad`, `face_surprised`, `face_flirty`, `face_blush`, `face_tongue`, `face_talk`).
public final class GirlFaces {
   /// How long the face stays after her line has typed out.
   static final long HOLD_MS = 3500L;
   static final long FLAP_MS = 130L;
   private static final Map<Integer, Talk> TALKING = new HashMap<>();
   private static Set<String> names;

   private record Talk(String face, long typedAt, long until) {
   }

   private GirlFaces() {
   }

   /// She says something: this face (may be null: only the mouth moves) while it types (`typingMs`) and a moment after.
   public static void talk(int girlId, String face, long typingMs) {
      long now = System.currentTimeMillis();
      TALKING.put(girlId, new Talk(face == null || face.isEmpty() ? null : face, now + typingMs, now + typingMs + HOLD_MS));
   }

   /// The face animation to play instead of `animation` on her eyes controller now, or null for hers.
   public static String override(BaseGirlEntity girl, String animation) {
      Talk talk = TALKING.get(girl.getId());
      if (talk == null) {
         return null;
      }

      long now = System.currentTimeMillis();
      if (now > talk.until) {
         TALKING.remove(girl.getId());
         return null;
      }

      String group = group(animation);
      if (group == null) {
         return null;
      }

      // while it types her mouth opens and closes - in her expression (`face_<face>_talk`) when she has one
      if (now < talk.typedAt && (now / FLAP_MS) % 2 == 0) {
         String open = talk.face == null ? null : "animation." + group + ".face_" + talk.face + "_talk";
         if (open != null && exists(girl, open)) {
            return open;
         }

         if (exists(girl, "animation." + group + ".face_talk")) {
            return "animation." + group + ".face_talk";
         }
      }

      String face = talk.face == null ? null : "animation." + group + ".face_" + talk.face;
      return face != null && exists(girl, face) ? face : null;
   }

   /// Whether her own animation file (a skin's own one when she wears a skin) has this animation; when it can't be told,
   /// whether any file has it.
   @SuppressWarnings({"unchecked", "rawtypes"})
   static boolean exists(BaseGirlEntity girl, String animation) {
      try {
         if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(girl) instanceof com.geckolib.renderer.GeoEntityRenderer renderer
            && renderer.getGeoModel() instanceof GirlModelBase model) {
            Identifier file = model.getAnimationResource(girl);
            com.geckolib.cache.animation.BakedAnimations baked = com.geckolib.cache.GeckoLibResources.getBakedAnimations().cache().get(file);
            if (baked != null) {
               return baked.getAnimation(animation) != null;
            }
         }
      } catch (RuntimeException ignored) {
         // fall back to every file
      }

      return exists(animation);
   }

   /// `jenny` of `animation.jenny.fhappy`.
   static String group(String animation) {
      if (animation == null || !animation.startsWith("animation.")) {
         return null;
      }

      int dot = animation.indexOf('.', "animation.".length());
      return dot < 0 ? null : animation.substring("animation.".length(), dot);
   }

   /// Whether any animation file defines this animation (read once).
   static boolean exists(String animation) {
      if (names == null) {
         Set<String> found = new HashSet<>();
         FileToIdConverter files = new FileToIdConverter("geckolib/animations", ".json");
         for (Map.Entry<Identifier, Resource> entry : files.listMatchingResources(Minecraft.getInstance().getResourceManager()).entrySet()) {
            try (Reader reader = entry.getValue().openAsReader()) {
               JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
               if (animations != null) {
                  found.addAll(animations.keySet());
               }
            } catch (Exception ignored) {
               // not an animation file
            }
         }

         names = found;
      }

      return names.contains(animation);
   }
}
