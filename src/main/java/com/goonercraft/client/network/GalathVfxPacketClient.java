package com.goonercraft.client.network;

import com.goonercraft.networking.GalathVfxPacket;

/// Client-only half of [GalathVfxPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class GalathVfxPacketClient {
   public static void handle(GalathVfxPacket packet) {
      com.goonercraft.client.renderer.GalathVfx.onPacket(packet.kind, packet.girl, packet.a, packet.b);
   }
}
