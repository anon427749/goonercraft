package com.goonercraft.client.util;

import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Developer debug overlay window (obfuscated-era leftover, largely dormant).
 */
/// Was a (never shown) Swing `JFrame` used only as an event listener; shows the [DebugWindow2] dialog once.
/// 26.3: waits until the start-up loading overlay is gone, otherwise the title screen would replace the dialog.
public class DebugWindow {
   public boolean isVisible = false;

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Pre event) {
      if (!this.isVisible && Minecraft.getInstance().gui.overlay() == null) {
         this.isVisible = true;
         DebugWindow2.showDebugWindow();
      }
   }

}
