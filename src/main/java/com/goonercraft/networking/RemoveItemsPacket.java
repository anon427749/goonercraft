package com.goonercraft.networking;

import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER inventory cleanup — removes one stack of the given
 * item type from the target player's inventory. Used when a girl gives/takes
 * items and the client-side inventory preview must stay in sync with the server.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Finds the player by
 * the "girl UUID" field (which holds the paying player's UUID) and
 * shrinks the first matching stack by the sent count.
 */
public class RemoveItemsPacket implements IMessage {
   boolean isValid = false;
   UUID girlUUID;
   ItemStack itemStack;

   public RemoveItemsPacket() {
   }

   public RemoveItemsPacket(UUID girlUUID, ItemStack itemStack) {
      this.girlUUID = girlUUID;
      this.itemStack = itemStack;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.itemStack = ByteBufUtils.readItemStack(buf);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeItemStack(buf, this.itemStack);
   }

   public static class Handler implements IMessageHandler<RemoveItemsPacket, IMessage> {
      public IMessage onMessage(RemoveItemsPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               net.minecraft.server.level.ServerPlayer target = PortSide.server().getPlayerList().getPlayer(packet.girlUUID);
               if (target == null) {
                  return;
               }

               Inventory inventory = target.getInventory();

               for (int i = 0; i < inventory.getContainerSize(); i++) {
                  ItemStack stack = inventory.getItem(i);
                  if (stack.getItem().equals(packet.itemStack.getItem())) {
                     stack.shrink(packet.itemStack.getCount());
                     break;
                  }
               }
            });
            return null;
         } else {
            System.out.println("recieved an unvalid message @RemoveItems :(");
            return null;
         }
      }

   }
}
