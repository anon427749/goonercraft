package com.goonercraft.client.entity;

import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.client.gui.TribeNameScreen;
import com.goonercraft.client.renderer.KoboldRenderer;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/// Client-only helpers of [KoboldEntity] and the former kobold player form (old `@SideOnly(Side.CLIENT)` code). Only called from client paths.
public final class PortFamilyAClient {
   private PortFamilyAClient() {
   }

   /// Old `Minecraft.getMinecraft().displayGuiScreen(new TribeNameScreen(uuid))`.
   public static void openGroupScreen(UUID tribeId) {
      Minecraft.getInstance().gui.setScreen(new TribeNameScreen(tribeId));
   }

   /// Old `KoboldRenderer.clearBoneColors()`.
   public static void clearColorCache() {
      KoboldRenderer.clearBoneColors();
   }

   /// Old `Minecraft.getMinecraft().world != null`.
   public static boolean hasClientLevel() {
      return Minecraft.getInstance().level != null;
   }

   /// Old `@SubscribeEvent ClientTickEvent` handler of [com.goonercraft.entity.KoboldEvents] (1.12 fired it for both tick phases).
   public static void registerClientTick(com.goonercraft.entity.KoboldEvents handler) {
      NeoForge.EVENT_BUS.addListener((ClientTickEvent.Pre event) -> handler.onClientTick());
      NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> handler.onClientTick());
   }
}
