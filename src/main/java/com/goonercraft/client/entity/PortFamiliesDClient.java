package com.goonercraft.client.entity;

import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;

/// Client-only helpers of the "families D" entities (old `@SideOnly(Side.CLIENT)` / `Minecraft.getMinecraft()` code).
/// Only call it from code paths that run on the client; [PortFamiliesD#format] is the side-safe variant of [#format].
public final class PortFamiliesDClient {
   private PortFamiliesDClient() {
   }

   /// Old `I18n.format(key, new Object[0])`.
   public static String format(String key) {
      return I18n.get(key);
   }

   /// A scene line in one of its wordings: the key itself or one of its `.v1`..`.v9` variants, at random - or, when he
   /// is close to her (`lover`: bond 3+), one of her `.lover1`..`.lover9` ones if she has any.
   public static String variant(String key, boolean lover) {
      java.util.List<String> keys = new java.util.ArrayList<>();
      if (lover) {
         for (int i = 1; i <= 9 && net.minecraft.locale.Language.getInstance().has(key + ".lover" + i); i++) {
            keys.add(key + ".lover" + i);
         }
      }

      if (keys.isEmpty()) {
         keys.add(key);
         for (int i = 1; i <= 9 && net.minecraft.locale.Language.getInstance().has(key + ".v" + i); i++) {
            keys.add(key + ".v" + i);
         }
      }

      return I18n.get(keys.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(keys.size())));
   }

   /// Old `Minecraft.getMinecraft().player.getName()`.
   public static String localPlayerName() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player == null ? "" : player.getName().getString();
   }

   /// Old `Minecraft.getMinecraft().player.getPersistentID()`.
   public static UUID localPlayerId() {
      return Minecraft.getInstance().player.getUUID();
   }

   /// Old `Minecraft.getMinecraft().gameSettings.thirdPersonView = 2`.
   public static void thirdPersonFront() {
      Minecraft.getInstance().options.setCameraType(CameraType.THIRD_PERSON_FRONT);
   }

   /// Old `Minecraft.getMinecraft().player.ticksExisted`.
   public static int localPlayerTicks() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player == null ? 0 : player.tickCount;
   }
}
