package com.goonercraft.genderfluid;

import com.goonercraft.client.genderfluid.GenderFluidClient;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/// Everything of the Gender Fluid potion that goes over the network ([GenderFluid]), one kind per message:
///  - OPEN_PICKER (server -> his client): he drank it, show the girl picker.
///  - CHOOSE (client -> server): the girl he picked (`text`).
///  - INVITE (client -> server): the other player picked scene `text` (its menu key) in the menu of girl `girl`.
///  - ASK (server -> the girl player's client): `name` (`player`) asks for scene `text` with her body `girl`.
///  - ANSWER (client -> server): her yes (`flag`) or no to `player`'s invite.
///  - RESULT (server -> the asking player's client): yes or no (`flag`) from `name`; on yes his client starts scene `text`
///    with girl `girl` the way her menu does.
public class GenderFluidPacket implements IMessage {
   public static final int OPEN_PICKER = 0, CHOOSE = 1, INVITE = 2, ASK = 3, ANSWER = 4, RESULT = 5, LEAVE = 6, STRIP = 7, SOLO = 8;
   public int kind;
   public int girl;
   public String text = "";
   public String name = "";
   public UUID player = new UUID(0L, 0L);
   public boolean flag;
   boolean isValid;

   public GenderFluidPacket() {
      this.isValid = false;
   }

   public GenderFluidPacket(int kind) {
      this.kind = kind;
      this.isValid = true;
   }

   static GenderFluidPacket openPicker() {
      return new GenderFluidPacket(OPEN_PICKER);
   }

   public static GenderFluidPacket choose(String girl) {
      GenderFluidPacket packet = new GenderFluidPacket(CHOOSE);
      packet.text = girl;
      return packet;
   }

   public static GenderFluidPacket invite(int girl, String menu) {
      GenderFluidPacket packet = new GenderFluidPacket(INVITE);
      packet.girl = girl;
      packet.text = menu;
      return packet;
   }

   static GenderFluidPacket ask(int girl, UUID from, String name, String menu, boolean bot) {
      GenderFluidPacket packet = new GenderFluidPacket(ASK);
      packet.flag = bot;
      packet.girl = girl;
      packet.player = from;
      packet.name = name;
      packet.text = menu;
      return packet;
   }

   public static GenderFluidPacket answer(UUID from, boolean yes) {
      GenderFluidPacket packet = new GenderFluidPacket(ANSWER);
      packet.player = from;
      packet.flag = yes;
      return packet;
   }

   static GenderFluidPacket result(int girl, String menu, boolean yes, String name) {
      GenderFluidPacket packet = new GenderFluidPacket(RESULT);
      packet.girl = girl;
      packet.text = menu;
      packet.flag = yes;
      packet.name = name;
      return packet;
   }

   @Override
   public void fromBytes(ByteBuf buf) {
      this.kind = buf.readByte();
      this.girl = buf.readInt();
      this.text = ByteBufUtils.readUTF8String(buf);
      this.name = ByteBufUtils.readUTF8String(buf);
      this.player = new UUID(buf.readLong(), buf.readLong());
      this.flag = buf.readBoolean();
      this.isValid = true;
   }

   @Override
   public void toBytes(ByteBuf buf) {
      buf.writeByte(this.kind);
      buf.writeInt(this.girl);
      ByteBufUtils.writeUTF8String(buf, this.text);
      ByteBufUtils.writeUTF8String(buf, this.name);
      buf.writeLong(this.player.getMostSignificantBits());
      buf.writeLong(this.player.getLeastSignificantBits());
      buf.writeBoolean(this.flag);
   }

   public static class Handler implements IMessageHandler<GenderFluidPacket, IMessage> {
      @Override
      public IMessage onMessage(GenderFluidPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            return null;
         }

         if (ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               ServerPlayer player = ctx.getServerHandler().player;
               switch (packet.kind) {
                  case CHOOSE -> GenderFluid.chose(player, packet.text);
                  case INVITE -> GenderFluid.invite(player, packet.girl, packet.text);
                  case ANSWER -> GenderFluid.answer(player, packet.player, packet.flag);
                  case LEAVE -> GenderFluid.leave(player);
                  case STRIP -> GenderFluid.strip(player);
                  case SOLO -> GenderFluid.solo(player);
                  default -> {
                  }
               }
            });
         } else {
            GenderFluidClient.handle(packet);
         }

         return null;
      }
   }
}
