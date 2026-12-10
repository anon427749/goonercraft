package com.goonercraft.client.util;

import java.lang.reflect.Field;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;

/// Client-only helpers for the util group. Only call these from code that already runs on the physical client
/// (guarded with `PortSide.isClientDist()` or inside client-only classes), so this class is never loaded on a
/// dedicated server.
public final class PortUtilClient {
   private static Field moveVectorField;

   private PortUtilClient() {
   }

   public static void setClipboard(String text) {
      Minecraft.getInstance().keyboardHandler.setClipboard(text);
   }

   /// Old `Minecraft.getMinecraft().player.getPersistentID().equals(uuid)`.
   public static boolean isLocalPlayer(UUID uuid) {
      Minecraft minecraft = Minecraft.getInstance();
      return minecraft.player != null && minecraft.player.getUUID().equals(uuid);
   }

   /// Old `Minecraft.getMinecraft().player.sendMessage(...)`.
   public static void sendLocalMessage(Component message) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         minecraft.player.sendSystemMessage(message);
      }
   }

   /// Old `movementInput.moveForward = movementInput.moveStrafe = 0` (the move vector is protected in 26.3).
   public static void clearMoveVector(ClientInput input) {
      try {
         if (moveVectorField == null) {
            Field field = ClientInput.class.getDeclaredField("moveVector");
            field.setAccessible(true);
            moveVectorField = field;
         }

         moveVectorField.set(input, Vec2.ZERO);
      } catch (ReflectiveOperationException | RuntimeException exception) {
         // leave the vector; the key presses were already cleared
      }
   }
}
