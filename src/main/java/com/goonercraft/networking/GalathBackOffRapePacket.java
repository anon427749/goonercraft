package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import io.netty.buffer.ByteBuf;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER input for the Galath rape scene — the player pressed
 * the "back off" key during the pounce/dash phase.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Resolves the girl
 * currently in a scene with the sending player
 * ({@link BaseGirlEntity#getGirlByUUID(playerId, true)}) and, if she is a
 * {@link GalathEntity}, calls {@code handleRapeState()} to abort the pounce and
 * transition the scene state. No girl in scene -> no-op.
 */
public class GalathBackOffRapePacket implements IMessage {
   boolean isValid = false;

   public void fromBytes(ByteBuf buf) {
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
   }

   public static class Handler implements IMessageHandler<GalathBackOffRapePacket, IMessage> {
      public IMessage onMessage(GalathBackOffRapePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side.equals(Side.SERVER)) {
            PortSide.runOnServer(() -> {
               BaseGirlEntity girl = BaseGirlEntity.getGirlByUUID(ctx.getServerHandler().player.getUUID(), Boolean.valueOf(true));
               if (girl instanceof GalathEntity) {
                  ((GalathEntity)girl).handleRapeState();
               }
            });
            return null;
         } else {
            System.out.println("received an invalid Message @GalathBackOffRape :(");
            return null;
         }
      }

   }
}
