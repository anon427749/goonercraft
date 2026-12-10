package com.goonercraft.client.network;

import com.goonercraft.entity.EnergyBallEntity;
import com.goonercraft.networking.SpawnEnergyBallParticlesPacket2;

/// Client-only half of [SpawnEnergyBallParticlesPacket2] (was its nested `PortClient`): a dedicated server never loads it.
public final class SpawnEnergyBallParticlesPacket2Client {
   public static void handle(SpawnEnergyBallParticlesPacket2 packet) {
      if (packet.isValid) {
         com.goonercraft.client.renderer.GalathVfx.rise(packet.energyPos);
      }
      // her 1.12 dragon breath bursts (EnergyBallEntity.spawnDragonBreath) are gone: GalathVfx draws her effects now
   }
}
