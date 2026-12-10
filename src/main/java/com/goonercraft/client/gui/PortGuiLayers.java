package com.goonercraft.client.gui;

import com.goonercraft.Main;
import com.goonercraft.compat.PortIds;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/// HUD hook for the old `RenderGameOverlayEvent`: registers an (empty) marker layer where 1.12 drew
/// `ElementType.TEXT` (after the rest of the HUD, below chat). The HUD classes (registered as instances on the game bus,
/// like before) draw from `RenderGuiLayerEvent.Post` for this layer, see [#isTextLayer].
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class PortGuiLayers {
   public static final Identifier TEXT = PortIds.of(Main.MODID, "text");
   /// 1.12 fired three `ElementType.TEXT` overlay events per frame (`Pre`, `Text`, `Post`); listeners that advanced
   /// animations per event ran that often, so they repeat their body this many times to keep the old speed.
   public static final int PORT_TEXT_EVENTS_PER_FRAME = 3;

   private PortGuiLayers() {
   }

   @SubscribeEvent
   public static void portRegisterLayers(RegisterGuiLayersEvent event) {
      event.registerBelow(VanillaGuiLayers.CHAT, TEXT, (graphics, deltaTracker) -> {
      });
   }

   public static boolean isTextLayer(RenderGuiLayerEvent event) {
      return TEXT.equals(event.getName());
   }
}
