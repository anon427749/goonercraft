package com.goonercraft.client.network;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import com.goonercraft.networking.SendChatMessagePacket;

/// Client-only half of [SendChatMessagePacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class SendChatMessagePacketClient {
   public static void handle(SendChatMessagePacket packet) {
      // what she says in a scene goes into chat (her dialogue box is for talking in her menu)
      com.goonercraft.client.entity.PortEntityClient.chat(Component.literal(packet.message));   // through the chat listener: ChatPop hears it
   }
}
