package com.goonercraft.client.gui;

import com.goonercraft.Main;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/// CLIENT: while her menu ([GirlInventoryScreen]) is open his HUD steps aside - no hotbar, hearts, food, armor or
/// experience under it - so her dialogue box can sit at the bottom of the screen. Chat and the action bar stay.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class GirlMenuHud {
   private GirlMenuHud() {
   }

   @SubscribeEvent
   public static void hideUnderMenu(RenderGuiLayerEvent.Pre event) {
      if (!(Minecraft.getInstance().gui.screen() instanceof GirlInventoryScreen)) {
         return;
      }

      if (!VanillaGuiLayers.CHAT.equals(event.getName()) && !VanillaGuiLayers.OVERLAY_MESSAGE.equals(event.getName())
         && !VanillaGuiLayers.TITLE.equals(event.getName()) && !PortGuiLayers.TEXT.equals(event.getName())) {
         event.setCanceled(true);
      }
   }
}
