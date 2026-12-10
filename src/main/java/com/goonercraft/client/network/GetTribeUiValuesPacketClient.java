package com.goonercraft.client.network;

import com.goonercraft.client.gui.StructureCommandScreen;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.networking.GetTribeUiValuesPacket;

/// Client-only half of [GetTribeUiValuesPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class GetTribeUiValuesPacketClient {
   public static void handle(GetTribeUiValuesPacket packet) {
      StructureCommandScreen.isErasing = packet.isValid;
      KoboldEntity.tribeUiMembers = packet.tribeMembers;
   }
}
