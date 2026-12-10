package com.goonercraft.networking;

import com.goonercraft.client.network.SetPlayerMovementPacketClient;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.client.util.HandlePlayerMovement;
import io.netty.buffer.ByteBuf;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> SERVER->CLIENT movement lock while a girl scene is active. The
 * server freezes the player (velocity zeroed, input locked via
 * {@link HandlePlayerMovement#setMovementLock}) so the player cannot walk away
 * mid-scene; on scene end the server sends {@code isSprinting=false} to unlock.
 * <p>
 * <b>Handler.</b> CLIENT-side. Locks/unlocks movement and zeroes the local
 * player's velocity; on lock also hides the horny meter HUD
 * ({@link HornyMeterHud#hideHornyMeter()}).
 */
public class SetPlayerMovementPacket implements IMessage {
   boolean isValid;
   public boolean isSprinting;

   public SetPlayerMovementPacket(boolean isSprinting) {
      this.isSprinting = isSprinting;
      this.isValid = true;
   }

   public SetPlayerMovementPacket() {
      this.isValid = false;
   }

   public void fromBytes(ByteBuf buf) {
      this.isSprinting = buf.readBoolean();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeBoolean(this.isSprinting);
      this.isValid = true;
   }

   public static class Handler implements IMessageHandler<SetPlayerMovementPacket, IMessage> {
      public IMessage onMessage(SetPlayerMovementPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.CLIENT) {
            SetPlayerMovementPacketClient.handle(packet);
            return null;
         } else {
            System.out.println("received an invalid message @SetPlayerMovement :(");
            return null;
         }
      }
   }
}
