package com.goonercraft.client.network;

import net.minecraft.client.Minecraft;
import com.goonercraft.networking.SelfStatePacket;

/// Client-only half of [SelfStatePacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class SelfStatePacketClient {
   public static void handle(SelfStatePacket packet) {
      Minecraft.getInstance().execute(() -> com.goonercraft.client.self.SelfActions.onState(packet.condom, packet.onFloor, packet.look));
   }
}
