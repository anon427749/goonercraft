package com.goonercraft.client.gui.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.goonercraft.Main;
import com.goonercraft.client.ClientProxy;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/// Keys of the UI framework: J opens the window (index / quests / wardrobe), U the "You" panel ([YouScreen]).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class UiKeys {
   public static KeyMapping INDEX;
   public static KeyMapping YOU;

   private UiKeys() {
   }

   @SubscribeEvent
   public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
      INDEX = new KeyMapping("key.goonercraft.index", InputConstants.KEY_J, ClientProxy.PORT_KEY_CATEGORY);
      event.register(INDEX);
      YOU = new KeyMapping("key.goonercraft.you", InputConstants.KEY_U, ClientProxy.PORT_KEY_CATEGORY);
      event.register(YOU);
   }

   @SubscribeEvent
   public static void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      while (INDEX != null && INDEX.consumeClick()) {
         if (mc.player != null && mc.gui.screen() == null) {
            UiWindowScreen.open(-1);
         }
      }

      while (YOU != null && YOU.consumeClick()) {
         if (mc.player != null && mc.gui.screen() == null) {
            YouScreen.open();
         }
      }
   }
}
