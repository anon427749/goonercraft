package com.goonercraft.client.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/// Keeps the client-only distributor out of classes that load on a dedicated server
/// (`compat.SimpleNetworkWrapper#sendToServer` is only called on a client).
public final class ClientPayloads {
   private ClientPayloads() {
   }

   public static void sendToServer(CustomPacketPayload payload) {
      ClientPacketDistributor.sendToServer(payload);
   }
}
