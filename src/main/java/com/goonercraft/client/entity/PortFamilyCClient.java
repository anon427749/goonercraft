package com.goonercraft.client.entity;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.client.gui.GesturePadScreen;
import com.goonercraft.client.renderer.GoblinRenderer;
import com.goonercraft.entity.api.IGoblin;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;

/// Client-only helpers of [GoblinEntity] and the former goblin player form (old `@SideOnly(Side.CLIENT)` code using `Minecraft`). Only
/// called from client-only code paths.
public final class PortFamilyCClient {
   private PortFamilyCClient() {
   }

   /// Old `GoblinRenderer.clearBoneColors()` (+ `clearRenderCache()` of the former player goblin renderer): clears the colour caches of the renderers.
   public static void clearRenderCache() {
      GoblinRenderer.clearBoneColors();
   }

   /// `"1"` when the local player owns the entity in first person, `"3"` otherwise (animation name suffix).
   public static String viewSuffix(@Nullable UUID owner) {
      LocalPlayer player = Minecraft.getInstance().player;
      return player != null && player.getUUID().equals(owner) && Minecraft.getInstance().options.getCameraType().isFirstPerson() ? "1" : "3";
   }

   /// Old `mc.player.closeScreen()`.
   public static void closeScreen() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null && player.containerMenu != player.inventoryMenu) {   // a server menu: tell the server
         player.closeContainer();
      } else {   // a plain screen just goes (a close sent now could shut a menu the server is opening)
         Minecraft.getInstance().gui.setScreen(null);
      }
   }

   /// Old `mc.gameSettings.thirdPersonView = view` (0 first person, 1 behind, 2 in front).
   public static void setThirdPersonView(int view) {
      Minecraft.getInstance().options.setCameraType(switch (view) {
         case 0 -> CameraType.FIRST_PERSON;
         case 1 -> CameraType.THIRD_PERSON_BACK;
         default -> CameraType.THIRD_PERSON_FRONT;
      });
   }

   /// Old `mc.gameSettings.thirdPersonView`.
   public static int thirdPersonView() {
      CameraType type = Minecraft.getInstance().options.getCameraType();
      return type == CameraType.FIRST_PERSON ? 0 : type == CameraType.THIRD_PERSON_BACK ? 1 : 2;
   }

   /// Old `mc.player.rotationYaw = yaw` (+ `rotationYawHead` when `head`) / `rotationPitch = pitch`; null keeps the value.
   public static void setLocalRotation(@Nullable Float yaw, @Nullable Float pitch, boolean head) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         if (yaw != null) {
            player.setYRot(yaw);
            if (head) {
               player.setYHeadRot(yaw);
            }
         }

         if (pitch != null) {
            player.setXRot(pitch);
         }
      }
   }

   /// Old `player.rotationPitch = pitch; player.prevRotationPitch = pitch` on the local player.
   public static void setLocalPitch(float pitch) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         player.setXRot(pitch);
         player.xRotO = pitch;
      }
   }

   /// Old `mc.player.canEntityBeSeen(entity)`.
   public static boolean canLocalPlayerSee(Entity entity) {
      LocalPlayer player = Minecraft.getInstance().player;
      return player != null && player.hasLineOfSight(entity);
   }

   /// Old `mc.currentScreen instanceof GesturePadScreen`.
   public static boolean isMenuOpen() {
      return Minecraft.getInstance().gui.screen() instanceof GesturePadScreen;
   }

   /// Opens the [GesturePadScreen] menu of the entity whose [IGoblin] owner is `owner` if it is in action `SHOULDER_IDLE`
   /// (body of the old `GoblinEntity.openGoblinPadForPlayer` and of the key handler).
   public static boolean openMenu(@Nullable UUID owner) {
      if (owner == null || isMenuOpen()) {
         return false;
      }

      BaseGirlEntity padGirl = null;
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.level().isClientSide() && girl instanceof IGoblin) {
               IGoblin goblin = (IGoblin)girl;
               if (owner.equals(goblin.getOwnerUUID())) {
                  padGirl = girl;
                  break;
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
         return false;
      }

      if (padGirl != null && padGirl.getCurrentAction() == Action.SHOULDER_IDLE) {
         Minecraft.getInstance().gui.setScreen(new GesturePadScreen(padGirl));
         return true;
      }

      return false;
   }
}
