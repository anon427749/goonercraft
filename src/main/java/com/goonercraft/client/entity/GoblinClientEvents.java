package com.goonercraft.client.entity;

import com.goonercraft.client.ClientProxy;
import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GoblinEntity;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/// The goblin's client-only handlers (were `GoblinEntity.Events.PortClient`): drops goblins whose owner changed
/// dimension, and the G key opens the shoulder goblin's gesture pad. Registered with the client listeners.
public class GoblinClientEvents {
   // 1.12 ClientTickEvent (phase END)
   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      ArrayList goblins = new ArrayList();

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.world.isClientSide() && girl instanceof GoblinEntity) {
               GoblinEntity goblin = (GoblinEntity)girl;
               UUID uuid = goblin.getOwnerUUID();
               if (uuid != null) {
                  Player player = goblin.world.getPlayerByUUID(uuid);
                  if (player != null && PortSide.dimensionId(player.level()) != goblin.portDimension()) {
                     goblins.add(goblin);
                  }
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }

      for (GoblinEntity goblin : (java.util.Collection<GoblinEntity>) (goblins) ) {
         goblin.setOwnerUUID(null);
         goblin.setInteractionPlayerUUID(null);
         goblin.setDead();
      }
   }

   // 1.12 KeyInputEvent
   @SubscribeEvent
   public void onKeyInput(InputEvent.Key event) {
      if (!PortFamilyCClient.isMenuOpen()) {
         if (ClientProxy.keyBindings[0].consumeClick()) {
            Player player = PortEntityClient.localPlayer();
            if (player != null) {
               PortFamilyCClient.openMenu(player.getUUID());
            }
         }
      }
   }
}
