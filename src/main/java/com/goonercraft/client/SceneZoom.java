package com.goonercraft.client;

import com.goonercraft.Main;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/// CLIENT: in a scene with the camera in third person (F5), the mouse wheel moves it closer or further
/// ([com.goonercraft.mixin.PortCameraZoomMixin] scales the camera's distance); after the scene it is back to normal.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class SceneZoom {
   /// The third person camera's distance scale (1: Minecraft's 4 blocks).
   private static float scale = 1.0F;

   private SceneZoom() {
   }

   /// Whether the local player is in a scene (her partner, or the girl he is).
   static boolean inScene(Minecraft mc) {
      return mc.player != null && SexSceneKeyHandler.inScene(mc, mc.player.getUUID());
   }

   /// The camera's distance, scaled while in a scene.
   public static float distance(float vanilla) {
      return scale == 1.0F ? vanilla : vanilla * scale;
   }

   @SubscribeEvent
   public static void onScroll(InputEvent.MouseScrollingEvent event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.gui.screen() != null || mc.options.getCameraType().isFirstPerson() || !inScene(mc)) {
         return;
      }

      scale = Math.max(0.25F, Math.min(3.0F, scale * (event.getScrollDeltaY() > 0 ? 0.88F : 1.0F / 0.88F)));
      event.setCanceled(true);   // (not the hotbar)
   }

   @SubscribeEvent
   public static void onTick(ClientTickEvent.Post event) {
      if (scale != 1.0F && !inScene(Minecraft.getInstance())) {
         scale = 1.0F;
      }
   }
}
