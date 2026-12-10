package com.goonercraft.networking;

import com.goonercraft.compat.PortNetGui;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BeeEntity;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * <b>Role.</b> CLIENT->SERVER request to open the bee-girl's chest GUI. Sent when
 * the player clicks "open chest" on a horny {@link BeeEntity}.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Looks up the girl by
 * UUID in {@link BaseGirlEntity#girlList}; only if she is a {@link BeeEntity} with
 * the {@code TAMED} flag set, opens GUI id 1 at her position for
 * the requesting player (the bee's inventory screen). If the flag is not set the
 * request is silently dropped — the horny flag gates access to the chest.
 */
public class BeeOpenChestPacket implements IMessage {
   boolean isValid = false;
   UUID girlUUID;
   UUID playerUUID;

   public BeeOpenChestPacket() {
   }

   public BeeOpenChestPacket(UUID girlUUID, UUID playerUUID) {
      this.girlUUID = girlUUID;
      this.playerUUID = playerUUID;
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

   public static class Handler implements IMessageHandler<BeeOpenChestPacket, IMessage> {
      public IMessage onMessage(BeeOpenChestPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid message @BeeOpenChest :(");
            return null;
         } else {
            PortSide.runOnServer(
                  () -> {
                     for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
                        if (!girl.level().isClientSide() && girl instanceof BeeEntity) {
                           BeeEntity bee = (BeeEntity)girl;
                           if ((Boolean)bee.getEntityData().get(BeeEntity.TAMED)) {
                              ServerPlayer player = (ServerPlayer)bee.level().getPlayerByUUID(packet.playerUUID);
                              if (player != null) {
                                 PortNetGui.openGui(player, 1, girl);   // by entity: the block lookup missed a flying bee
                                 return;
                              }
                           }
                        }
                     }
                  }
               );
            return null;
         }
      }

   }
}
