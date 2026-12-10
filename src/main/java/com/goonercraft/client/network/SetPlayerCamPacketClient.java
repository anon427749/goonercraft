package com.goonercraft.client.network;

import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import com.goonercraft.networking.SetPlayerCamPacket;

/// Client-only half of [SetPlayerCamPacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class SetPlayerCamPacketClient {
   public static void handle(SetPlayerCamPacket packet) {
      Minecraft minecraft = Minecraft.getInstance();
      minecraft.execute(() -> {
         // 1.12 thirdPersonView 0/1/2 = first person / third person back / third person front
         CameraType[] cameraTypes = CameraType.values();
         if (packet.camMode >= 0 && packet.camMode < cameraTypes.length) {
            minecraft.options.setCameraType(cameraTypes[packet.camMode]);
         }

         LocalPlayer player = minecraft.player;
         player.setYRot(packet.camY);
         player.yRotO = packet.camY;
         player.yHeadRotO = packet.camY;
         player.yHeadRot = packet.camY;
         player.yBodyRot = packet.camY;
         player.setXRot(packet.camX);
         player.xRotO = packet.camX;
      });
   }
}
