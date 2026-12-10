package com.goonercraft.networking;

import com.goonercraft.client.network.SelfStatePacketClient;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;
import io.netty.buffer.ByteBuf;

/// SERVER->CLIENT: the worn condom during the player's solo action ([SelfActionPacket]): its loads (-1 none,
/// [#TORN] torn, [com.goonercraft.entity.BaseGirlEntity#CONDOM_WARDEN] the Warden condom), its look (`kind|rgb`,
/// [com.goonercraft.item.CondomItem#look]) and whether this load went onto the floor (no condom, or it tore).
public class SelfStatePacket implements IMessage {
   public static final int TORN = 10;
   boolean isValid;
   public int condom;
   public boolean onFloor;
   public String look = "|-1";

   public SelfStatePacket(int condom, boolean onFloor, String look) {
      this.condom = condom;
      this.onFloor = onFloor;
      this.look = look;
      this.isValid = true;
   }

   public SelfStatePacket() {
      this.isValid = false;
   }

   public void fromBytes(ByteBuf buf) {
      this.condom = buf.readInt();
      this.onFloor = buf.readBoolean();
      byte[] look = new byte[buf.readUnsignedShort()];
      buf.readBytes(look);
      this.look = new String(look, java.nio.charset.StandardCharsets.UTF_8);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeInt(this.condom);
      buf.writeBoolean(this.onFloor);
      byte[] look = this.look.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      buf.writeShort(look.length);
      buf.writeBytes(look);
   }

   public static class Handler implements IMessageHandler<SelfStatePacket, IMessage> {
      public IMessage onMessage(SelfStatePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.CLIENT) {
            SelfStatePacketClient.handle(packet);
         }

         return null;
      }
   }
}
