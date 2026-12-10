package com.goonercraft.networking;

import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import com.goonercraft.dialogue.Dialogue;
import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.server.level.ServerPlayer;

/// CLIENT->SERVER: he picked choice `index` of a girl's line in the dialogue box ([Dialogue#choose]).
public class DialogueChoicePacket implements IMessage {
   boolean isValid;
   int girl;
   String line = "";
   int index;

   public DialogueChoicePacket() {
      this.isValid = false;
   }

   public DialogueChoicePacket(int girl, String line, int index) {
      this.girl = girl;
      this.line = line;
      this.index = index;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girl = buf.readInt();
      this.line = DialoguePacket.readString(buf);
      this.index = buf.readByte();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeInt(this.girl);
      DialoguePacket.writeString(buf, this.line);
      buf.writeByte(this.index);
   }

   /// Index for "he closed her menu" and "... while she waited for his answer".
   public static final int CLOSED = -4;
   public static final int LEFT = -3;
   /// Index for her menu's "Ask about..." (the topic box).
   public static final int ASK = -5;
   /// Index for "he picked a scene she does only with a condom on him, and he wears none" ([Dialogue#wantsCondom]).
   public static final int CONDOM = -6;

   public static class Handler implements IMessageHandler<DialogueChoicePacket, IMessage> {
      public IMessage onMessage(DialogueChoicePacket packet, MessageContext ctx) {
         if (!packet.isValid || ctx.side != Side.SERVER) {
            return null;
         }

         PortSide.runOnServer(() -> {
            ServerPlayer player = ctx.getServerHandler().player;
            if (player.level().getEntity(packet.girl) instanceof BaseGirlEntity girl && girl.distanceToSqr(player) < 16.0 * 16.0) {
               if (packet.index == CLOSED || packet.index == LEFT) {   // he closed her menu (in the middle of a talk: LEFT)
                  girl.stopAttending(player);
                  if (packet.index == LEFT) {   // her question was up: she minds, and asks again next talk
                     Dialogue.leftHanging(player, girl);
                  }

                  return;
               }

               if (com.goonercraft.entity.BondLock.blocks(girl, player)) {   // she is getting close to someone else
                  return;
               }

               girl.attend(player);
               if (packet.index == CONDOM && packet.line.isEmpty()) {   // she says no, in her box
                  Dialogue.wantsCondom(player, girl);
               } else if (packet.index == ASK && packet.line.isEmpty()) {   // her menu's "Ask about..."
                  Dialogue.ask(player, girl);
                  com.goonercraft.progress.Bond.talked(player, girl);
               } else if (packet.index < 0 && packet.line.isEmpty()) {   // her menu's "Talk"
                  Dialogue.talk(player, girl);
                  com.goonercraft.progress.Bond.talked(player, girl);
               } else {
                  Dialogue.choose(player, girl, packet.line, packet.index);
               }
            }
         });
         return null;
      }
   }
}
