package com.goonercraft.networking;

import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.potion.HornyPotion;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/// CLIENT -> SERVER: the player picked a paid service while under the horny potion ([HornyPotion]). The server checks
/// the potion and the distance, uses the potion up and makes the girl's next scene free
/// ([BaseGirlEntity#grantFreeService]) - her PAYMENT step is skipped and no items were taken. Also sent for a girl he is
/// devoted to (`byBond`): her services are free for him then.
public class UseHornyPotionPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   /// Not the potion: he is devoted to her, so her services are free ([com.goonercraft.progress.Bond#price]).
   boolean byBond;

   public UseHornyPotionPacket() {
      this.isValid = false;
   }

   public UseHornyPotionPacket(UUID girlUUID) {
      this(girlUUID, false);
   }

   public UseHornyPotionPacket(UUID girlUUID, boolean byBond) {
      this.girlUUID = girlUUID;
      this.byBond = byBond;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.byBond = buf.readBoolean();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      buf.writeBoolean(this.byBond);
   }

   public static class Handler implements IMessageHandler<UseHornyPotionPacket, IMessage> {
      public IMessage onMessage(UseHornyPotionPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               ServerPlayer player = ctx.getServerHandler().player;
               BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(packet.girlUUID);
               if (girl == null || girl.distanceTo(player) > 8.0F) {
                  return;
               }

               if (packet.byBond) {
                  if (com.goonercraft.progress.Bond.level(player, girl) >= com.goonercraft.progress.Bond.MAX) {
                     girl.grantFreeService();
                  }

                  return;
               }

               if (!player.hasEffect(HornyPotion.HORNY_POTION)) {
                  return;
               }

               player.removeEffect(HornyPotion.HORNY_POTION);
               girl.grantFreeService();
               player.sendSystemMessage(Component.translatable("goonercraft.potion.free_service", girl.getName()));
            });
         } else {
            System.out.println("received an invalid message @UseHornyPotion :(");
         }

         return null;
      }
   }
}
