package com.goonercraft.client.network;

import com.goonercraft.util.ServerWhitelistManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/// Client-only half of [DownloadServerModelPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class DownloadServerModelPacketClient {
   public static void sendMessage(String message) {
      Minecraft.getInstance().player.sendSystemMessage(Component.literal(message));
   }

   public static void scheduleModelCount() {
      Minecraft.getInstance().execute(() -> ServerWhitelistManager.getModelCount(true));
   }
}
