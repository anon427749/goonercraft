package com.goonercraft.networking;

import com.goonercraft.entity.EyeAndKoboldColor;
import com.goonercraft.item.KoboldEggItem;
import com.goonercraft.util.KoboldManager;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import com.goonercraft.compat.PortNetItemMeta;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER "give me a tribe egg" request from the dragon-staff
 * UI. Gives the player a {@link KoboldEggItem} dyed in the tribe color and tagged
 * with the tribe UUID, so hatching it produces a kobold of *their* tribe.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. No-op if the sender
 * has no tribe. The egg carries {@code tribeID} NBT which
 * {@link KoboldEggItem} reads when placing the egg entity.
 */
public class SendEggPacket implements IMessage {
   boolean isValid;

   public void fromBytes(ByteBuf buf) {
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
   }

   public static class Handler implements IMessageHandler<SendEggPacket, IMessage> {
      public IMessage onMessage(SendEggPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side.equals(Side.SERVER)) {
            PortSide.runOnServer(() -> {
               ServerPlayer player = ctx.getServerHandler().player;
               UUID tribeUuid = KoboldManager.getTribeUUID(player.getUUID());
               if (tribeUuid != null) {
                  EyeAndKoboldColor color = KoboldManager.getTribeColor(tribeUuid);
                  ItemStack stack = PortNetItemMeta.set(new ItemStack(KoboldEggItem.KOBOLD_EGG_ITEM, 1), color.getWoolMeta());
                  CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString("tribeID", tribeUuid.toString()));
                  player.getInventory().add(stack);
               }
            });
            return null;
         } else {
            System.out.println("received an invalid Message @SendEgg :(");
            return null;
         }
      }

   }
}
