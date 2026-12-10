package com.goonercraft.client.item;

import com.goonercraft.Main;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/// Client-only half of [AlliesLampItem] (was its nested `PortClient`): a dedicated server never loads it.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class AlliesLampClient {
   private AlliesLampClient() {
   }

   /// Old `onPre(RenderGameOverlayEvent.Pre)`: hides the HUD while the item is in use.
   @SubscribeEvent
   public static void onPre(RenderGuiLayerEvent.Pre event) {
      if (Minecraft.getInstance().player == null) {
         return;
      }

      CompoundTag entityData = Minecraft.getInstance().player.getPersistentData();
      if (entityData.getBooleanOr("goonercraftAllieInUse", false)) {
         event.setCanceled(true);
      }
   }

   public static boolean portLocalInUse() {
      Player player = Minecraft.getInstance().player;
      return player != null && player.getPersistentData().getBooleanOr("goonercraftAllieInUse", false);
   }
}
