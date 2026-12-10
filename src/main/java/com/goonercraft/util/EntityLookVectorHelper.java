package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> CLIENT-side look/aim vector helpers for girl renderers and item
 * aiming. Computes entity-to-player and aim direction vectors with partial-tick
 * interpolation; anchored girls aim at their {@code TARGET_POS} instead of their
 * yaw so scene animations look at the correct spot.
 * <p>
 * <b>Pitfall.</b> All lerps here use
 * {@link RotationHelper#lerpVec3dDouble} (PROGRESS lerp by partial tick) — the
 * correct choice for render interpolation.
 */
public class EntityLookVectorHelper {
   /// Packed full-bright light (block 15, sky 15), what 1.12 set with `setLightmapTextureCoords(240, 240)`.
   public static final int PORT_FULL_BRIGHT = 15728880;

   public static Vec3 getLookVectorTo(Entity entity, Player player, float partialTicks) {
      Vec3 entityPos = RotationHelper.lerpVec3dDouble(
         new Vec3(entity.xOld, entity.yOld + player.getEyeHeight(), entity.zOld),
         entity.position().add(0.0, player.getEyeHeight(), 0.0),
         partialTicks
      );
      Vec3 playerPos = RotationHelper.lerpVec3dDouble(new Vec3(player.xOld, player.yOld, player.zOld), player.position(), partialTicks);
      return entityPos.subtract(playerPos);
   }

   public static Vec3 getAimVector(Entity entity, Player player, float partialTicks) {
      Vec3 lookVec = getEntityLookVector(entity, partialTicks);
      if (player == null) {
         return lookVec;
      }

      Vec3 playerLookVec = getEntityLookVector(player, partialTicks);
      return lookVec.subtract(playerLookVec);
   }

   public static Vec3 getEntityLookVector(Entity entity, float partialTicks) {
      if (!(entity instanceof BaseGirlEntity)) {
         return getLookVectorYaw(entity, partialTicks);
      }

      BaseGirlEntity girl = (BaseGirlEntity)entity;
      return !girl.isAnchored() ? getLookVectorYaw(entity, partialTicks) : girl.getTargetPosition();
   }

   static Vec3 getLookVectorYaw(Entity entity, float partialTicks) {
      return RotationHelper.lerpVec3dDouble(new Vec3(entity.xOld, entity.yOld, entity.zOld), entity.position(), partialTicks);
   }

   /// 1.12 switched the GL lightmap to full bright here. 26.3 has no global lightmap state: renderers pass the
   /// returned packed light ([#PORT_FULL_BRIGHT]) to their vertices / submit calls instead.
   public static int setFullBrightLightmap() {
      return PORT_FULL_BRIGHT;
   }

}
