package com.goonercraft.client.network;

import com.goonercraft.client.renderer.StructureMarkerRenderer;
import com.goonercraft.networking.SendBlocksPacket;

/// Client-only half of [SendBlocksPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class SendBlocksPacketClient {
   public static void handle(SendBlocksPacket packet) {
      if (packet.isBreaking) {
         StructureMarkerRenderer.renderMarkers(packet.blockPositions);
      } else {
         StructureMarkerRenderer.setMarkers(packet.blockPositions);
      }
   }
}
