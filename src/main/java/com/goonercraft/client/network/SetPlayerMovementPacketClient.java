package com.goonercraft.client.network;

import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.client.util.HandlePlayerMovement;
import net.minecraft.client.Minecraft;
import com.goonercraft.networking.SetPlayerMovementPacket;

/// Client-only half of [SetPlayerMovementPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class SetPlayerMovementPacketClient {
   public static void handle(SetPlayerMovementPacket packet) {
      HandlePlayerMovement.setMovementLock(packet.isSprinting);
      if (packet.isSprinting) {
         com.goonercraft.client.gui.EscapeMinigameHud.closeIfOpen();
      }

      try {
         Minecraft.getInstance().player.setDeltaMovement(0.0, 0.0, 0.0);
      } catch (Exception exception) {
      }

      if (packet.isSprinting) {
         HornyMeterHud.hideHornyMeter();
      }
   }
}
