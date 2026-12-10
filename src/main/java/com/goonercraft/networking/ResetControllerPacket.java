package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * <b>Role.</b> Two-way animation-controller reset for a girl.
 * <p>
 * CLIENT->SERVER: the interacting player leaves a scene / disconnects; the
 * SERVER-side handler resets the girl's action tick counters and forwards the
 * packet to every *other* player within 100 blocks so their client-side
 * animation controller is reset too (the girl's client animation must restart
 * identically for all observers).
 * <p>
 * CLIENT-side handler: calls
 * {@link BaseGirlEntity#resetAnimationControllerTicks()} on the local client
 * entity to restart her animation cycle.
 */
public class ResetControllerPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;

   public ResetControllerPacket() {
      this.isValid = false;
   }

   public ResetControllerPacket(UUID girlUUID) {
      this.girlUUID = girlUUID;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
   }

   public static class Handler implements IMessageHandler<ResetControllerPacket, IMessage> {
      public IMessage onMessage(ResetControllerPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid message @ResetController :(");
            return null;
         }

         if (ctx.side.isServer()) {
            BaseGirlEntity serverGirl = BaseGirlEntity.getServerGirlEntity(packet.girlUUID);
            if (serverGirl == null) {
               return null;
            }

            UUID playerUuid = ctx.getServerHandler().player.getUUID();
            serverGirl.resetActionTicks();

            for (ServerPlayer otherPlayer : PortSide.server().getPlayerList().getPlayers()) {
               if (!playerUuid.equals(otherPlayer.getUUID()) && otherPlayer.distanceTo(serverGirl) < 100.0F) {
                  PacketHandler.networkWrapper.sendTo(new ResetControllerPacket(packet.girlUUID), otherPlayer);
               }
            }

            return null;
         } else {
            BaseGirlEntity clientGirl = BaseGirlEntity.getClientGirlEntity(packet.girlUUID);
            if (clientGirl != null) {
               clientGirl.resetAnimationControllerTicks();
               clientGirl.resetActionTicks();
            }

            return null;
         }
      }

   }
}
