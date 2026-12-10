package com.goonercraft.client.network;

import com.goonercraft.networking.SelfShowPacket;
import net.minecraft.client.Minecraft;

/// Client-only half of [SelfShowPacket]: a dedicated server never loads it.
public final class SelfShowPacketClient {
   private SelfShowPacketClient() {
   }

   public static void handle(SelfShowPacket packet) {
      Minecraft.getInstance().execute(() -> com.goonercraft.client.self.RemoteSelves.on(packet));
   }
}
