package com.goonercraft.client.network;

import com.goonercraft.networking.BossFxPacket;

/// Client-only half of [BossFxPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class BossFxPacketClient {
   public static void handle(BossFxPacket p) {
      com.goonercraft.client.renderer.BossFxRenderer.onPacket(p.kind, p.telegraph, p.id, p.at, p.radius, p.strength, p.ticks, p.colour);
   }
}
