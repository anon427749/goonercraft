package com.goonercraft.networking;

import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import com.goonercraft.item.CondomItem;
import com.goonercraft.item.DickSlot;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/// CLIENT->SERVER: a step of the player's solo action ([com.goonercraft.client.self.SelfActions]). [#START] answers
/// with the worn condom ([SelfStatePacket]); [#CUM] is the finish: a load into the condom in his dick slot (one more,
/// or it tears at 3-4 like in scenes - torn, it is gone and the load lands on the floor), else onto the floor.
public class SelfActionPacket implements IMessage {
   public static final byte START = 0;
   public static final byte CUM = 1;
   /// Only asks for the worn condom (the own-dick view in normal play keeps it up to date).
   public static final byte QUERY = 2;
   boolean isValid;
   byte action;

   public SelfActionPacket(byte action) {
      this.action = action;
      this.isValid = true;
   }

   public SelfActionPacket() {
      this.isValid = false;
   }

   public void fromBytes(ByteBuf buf) {
      this.action = buf.readByte();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeByte(this.action);
   }

   /// SERVER: tells the player what he wears in the dick slot now (his own dick's condom / Warden look).
   public static void sendState(ServerPlayer player) {
      ItemStack worn = DickSlot.worn(player);
      boolean warden = com.goonercraft.item.WardenCondomItem.is(worn);
      boolean condom = DickSlot.fits(worn) && !warden;
      String look = condom ? CondomItem.look(worn) : "|-1";
      int shown = warden ? com.goonercraft.entity.BaseGirlEntity.CONDOM_WARDEN : condom ? CondomItem.fills(worn) : -1;
      PacketHandler.networkWrapper.sendTo(new SelfStatePacket(shown, false, look), player);
   }

   public static class Handler implements IMessageHandler<SelfActionPacket, IMessage> {
      public IMessage onMessage(SelfActionPacket packet, MessageContext ctx) {
         if (!packet.isValid || ctx.side != Side.SERVER) {
            System.out.println("received an invalid message @SelfAction :(");
            return null;
         }

         PortSide.runOnServer(() -> {
            ServerPlayer player = ctx.getServerHandler().player;
            ItemStack worn = DickSlot.worn(player);
            boolean warden = com.goonercraft.item.WardenCondomItem.is(worn);
            boolean condom = DickSlot.fits(worn) && !warden;   // the Warden one holds nothing: his dick is the Warden's
            int fills = condom ? CondomItem.fills(worn) : -1;
            String look = condom ? CondomItem.look(worn) : "|-1";
            int shown = warden ? com.goonercraft.entity.BaseGirlEntity.CONDOM_WARDEN : fills;
            if (packet.action == START || packet.action == QUERY) {
               PacketHandler.networkWrapper.sendTo(new SelfStatePacket(shown, false, look), player);
               return;
            }

            if (!condom) {
               PacketHandler.networkWrapper.sendTo(new SelfStatePacket(shown, true, look), player);
            } else if (CondomItem.tears(fills, player.getRandom().nextFloat())) {
               DickSlot.wear(player, ItemStack.EMPTY);
               player.sendOverlayMessage(Component.translatable("goonercraft.condom.torn"));
               PacketHandler.networkWrapper.sendTo(new SelfStatePacket(SelfStatePacket.TORN, true, look), player);
            } else {
               DickSlot.wear(player, CondomItem.withFills(fills + 1, CondomItem.look(worn)));
               player.sendOverlayMessage(Component.translatable("goonercraft.condom.full", fills + 1));
               PacketHandler.networkWrapper.sendTo(new SelfStatePacket(fills + 1, false, look), player);
            }
         });
         return null;
      }
   }
}
