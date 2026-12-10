package com.goonercraft.networking;

import com.goonercraft.compat.PortNetGui;
import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER request to open a girl's interaction GUI (id 0).
 * Sent when the player interacts with a girl (e.g. Jenny).
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Finds the girl by
 * UUID in the global girl list and opens GUI id 0 at her position for the
 * requesting player. The client-side {@code GuiHandler} maps id 0 to the girl
 * interaction screen.
 */
public class PlayerActionPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   UUID playerUUID;

   public PlayerActionPacket() {
   }

   public PlayerActionPacket(UUID girlUUID, UUID playerUUID) {
      this.girlUUID = girlUUID;
      this.playerUUID = playerUUID;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.playerUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.playerUUID.toString());
   }

   public static class Handler implements IMessageHandler<PlayerActionPacket, IMessage> {
      public IMessage onMessage(PlayerActionPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(
                  () -> {
                     // the one nearest to him (a copy with the same id, from a structure or an old save, never gets the menu)
                     BaseGirlEntity nearest = null;
                     ServerPlayer player = null;
                     for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList()) {
                        if (!girl.level().isClientSide() && !girl.isRemoved() && girl.getGirlId().equals(packet.girlUUID)
                           && girl.level().getPlayerByUUID(packet.playerUUID) instanceof ServerPlayer him
                           && (nearest == null || girl.distanceToSqr(him) < nearest.distanceToSqr(him))) {
                           nearest = girl;
                           player = him;
                        }
                     }

                     if (nearest != null) {
                        PortNetGui.openGui(player, 0, nearest);
                     }
                  }
               );
            return null;
         } else {
            return null;
         }
      }

   }
}
