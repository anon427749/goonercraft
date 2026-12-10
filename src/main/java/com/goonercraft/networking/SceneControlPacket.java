package com.goonercraft.networking;

import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.scene.ServerScenes;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/// Server scenes ([ServerScenes]), both ways.
///  - CLIENT -> SERVER: her partner's keys during a step the server runs: Shift ([ServerScenes#SHIFT]), finish
///    ([ServerScenes#FINISH]) and right click ([ServerScenes#USE]) with the step he saw (`action`: a request for a step
///    that has moved on is dropped), and whether he holds "faster" now ([ServerScenes#FAST], `flag`: `if_jumping`
///    markers, the jump pose). The server checks that he steers her ([ServerScenes#steers]) and that the step allows it.
///  - SERVER -> CLIENT: the server's setting on join ([ServerScenes#MODE], `flag`), and the end of her scene to the
///    partner's client ([ServerScenes#END]: its local leftovers, meter and camera; nothing is sent back).
public class SceneControlPacket implements IMessage {
   boolean isValid;
   int kind;
   UUID girl;
   String action;
   boolean flag;

   public SceneControlPacket() {
      this.isValid = false;
   }

   public SceneControlPacket(int kind, UUID girl, String action, boolean flag) {
      this.kind = kind;
      this.girl = girl;
      this.action = action == null ? "" : action;
      this.flag = flag;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.kind = buf.readByte();
      String id = ByteBufUtils.readUTF8String(buf);
      this.girl = id.isEmpty() ? null : UUID.fromString(id);
      this.action = ByteBufUtils.readUTF8String(buf);
      this.flag = buf.readBoolean();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeByte(this.kind);
      ByteBufUtils.writeUTF8String(buf, this.girl == null ? "" : this.girl.toString());
      ByteBufUtils.writeUTF8String(buf, this.action);
      buf.writeBoolean(this.flag);
   }

   public static class Handler implements IMessageHandler<SceneControlPacket, IMessage> {
      public IMessage onMessage(SceneControlPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            return null;
         }

         if (ctx.side == Side.SERVER) {
            ServerPlayer sender = ctx.getServerHandler().player;
            PortSide.runOnServer(() -> {
               BaseGirlEntity girl = packet.girl == null ? null : BaseGirlEntity.getServerGirlEntity(packet.girl);
               if (girl != null && ServerScenes.ENABLED) {
                  girl.scenes().onInput(sender, packet.kind, packet.action, packet.flag);
               }
            });
         } else if (packet.kind == ServerScenes.MODE) {
            ServerScenes.remote = packet.flag;
         } else if (packet.kind == ServerScenes.END) {
            BaseGirlEntity girl = BaseGirlEntity.getClientGirlEntity(packet.girl);
            if (girl != null) {
               girl.scenes().onServerEnd();
            }
         }

         return null;
      }
   }
}
