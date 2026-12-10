package com.goonercraft.client.item;

import com.goonercraft.client.gui.StructureCommandScreen;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.GetTribeUiValuesPacket;
import net.minecraft.client.Minecraft;

/// Client-only half of [DragonStaffItem] (was its nested `PortClient`): a dedicated server never loads it.
public final class DragonStaffClient {
   private DragonStaffClient() {
   }

   public static void portOpenScreen() {
      Minecraft.getInstance().gui.setScreen(new StructureCommandScreen());
      PacketHandler.networkWrapper.sendToServer(new GetTribeUiValuesPacket());
   }
}
