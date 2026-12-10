package com.goonercraft.client.entity;

import com.goonercraft.entity.BeeEntityBase;
import com.goonercraft.client.gui.BeeDialogueScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/// Client-only helpers of the "families F + misc entities" group (old `@SideOnly(Side.CLIENT)` code). Only call these
/// from code paths that run on the client.
public final class PortFamilyFClient {
   private PortFamilyFClient() {
   }

   /// Old `Minecraft.getMinecraft().displayGuiScreen(new BeeDialogueScreen(entity, player))`.
   public static void openChestScreen(BeeEntityBase entity, Player player) {
      Minecraft.getInstance().gui.setScreen(new BeeDialogueScreen(entity, player));
   }

   /// Old `Minecraft.getMinecraft().world` (typed as `Level` so common callers never need `ClientLevel` to verify).
   public static Level clientLevel() {
      return Minecraft.getInstance().level;
   }

   /// Old client `I18n.format(key)`.
   public static String format(String key) {
      return I18n.get(key);
   }
}
