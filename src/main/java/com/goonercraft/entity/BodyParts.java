package com.goonercraft.entity;

import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.renderer.api.IGirlRenderer;
import com.goonercraft.util.VectorMath;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.RotationHelper;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * <b>Role.</b> Static helpers for the girl renderers that compute the world
 * offset of "custom" bones (boobs/booty/vagina/fuckhole) so render layers and
 * effects can target them. Per-renderer bone classification is cached in
 * {@code customBoneCache} to keep the parent-bone walk cheap.
 * <p>
 * <b>Pitfalls.</b> {@link #offsetBonePosition(Vec3d, Vector3f, Vec3d)} is
 * misnamed by the deobf — it does NOT add the offset; it progress-lerps the
 * position toward the skin-color vector ({@code SKIN_COLOR}/
 * {@code SKIN_COLOR_ALT}) by an eased dot-product factor (0.1 max). The
 * renderer's look vector must be refreshed via
 * {@link #updateBoneOffset(EntityLivingBase, float)} every frame before
 * {@link #getBoneWorldPosition(IGirlRenderer, GeoBone, Vec3d, Vector3f)}.
 */
/// Client rendering helper (only used by renderers).
public class BodyParts {
   public static final Vec3 SKIN_COLOR = new Vec3(0.95, 0.65, 0.85);
   public static final Vec3 SKIN_COLOR_ALT = new Vec3(0.0, 0.2, 0.3);
   public static final float ALPHA = 0.1F;
   public static final HashSet<String> CUSTOM_PART_BONES = new HashSet<String>() {
      {
         this.add("boobs");
         this.add("booty");
         this.add("vagina");
         this.add("fuckhole");
      }
   };
   protected static HashMap<IGirlRenderer, HashMap<String, Boolean>> customBoneCache = new HashMap<>();
   public static Vec3 OFFSET_VEC;

   public static boolean isCustomBone(IGirlRenderer renderer, PortBone bone) {
      HashMap<String, Boolean> cache = customBoneCache.get(renderer);
      if (cache == null) {
         cache = new HashMap<>();
         boolean custom = renderer.hasParentBone(renderer.getBlacklistedBones(), bone);
         cache.put(bone.getName(), custom);
         customBoneCache.put(renderer, cache);
         return custom;
      } else {
         Boolean cached = cache.get(bone.getName());
         if (cached == null) {
            cached = renderer.hasParentBone(renderer.getBlacklistedBones(), bone);
            cache.put(bone.getName(), cached);
            customBoneCache.put(renderer, cache);
            return cached;
         } else {
            return cached;
         }
      }
   }

   public static Vec3 getBoneWorldPosition(IGirlRenderer renderer, PortBone bone, Vec3 worldPos, Vector3f rotation) {
      return !isCustomBone(renderer, bone) ? worldPos : offsetBonePosition(worldPos, rotation, OFFSET_VEC);
   }

   public static Vec3 offsetBonePosition(Vec3 worldPos, Vector3f rotation, Vec3 offset) {
      double dot = VectorMath.dotProduct(rotation, offset);
      double fade = RotationHelper.easeInOutQuad(Math.abs(dot));
      fade *= 0.1F;
      return RotationHelper.lerpVec3dDouble(worldPos, dot > 0.0 ? SKIN_COLOR : SKIN_COLOR_ALT, fade);
   }

   public static void updateBoneOffset(LivingEntity entity, float partialTicks) {
      OFFSET_VEC = WorldUtils.getEntityLookVector(entity, partialTicks);
   }

   public static void updateCustomBones(List<PortBone> bones, HashSet<String> blacklisted, IGirlRenderer renderer) {
      if (customBoneCache.get(renderer) == null) {
         HashMap<String, Boolean> customBones = new HashMap<>();

         for (PortBone bone : bones) {
            customBones.put(bone.getName(), renderer.hasParentBone(blacklisted, bone));
         }

         customBoneCache.put(renderer, customBones);
      }
   }

}
