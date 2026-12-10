package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.EyeAndKoboldColor;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.util.KoboldManager;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.players.PlayerList;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER request to claim (form) a kobold tribe. Sent from
 * the dragon-staff UI when a player who found an unclaimed tribe enters a name.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. For every kobold of
 * the tribe that has no master yet it writes {@code MASTER} (player UUID) and the
 * tribe name ({@code TRIBE_NAME}) into the data manager; then it announces the tribe
 * formation in chat to all players and enables follow mode +
 * {@link KoboldManager#assignMaster}. {@code CURRENT_ACTION} of the leader
 * (parsed as {@link EyeAndKoboldColor}) determines the chat color.
 * <p>
 * <b>Ordering.</b> Must be sent only for a tribe that exists on the server
 * (i.e. after the tribe was spawned and synced); the handler no-ops on unknown
 * tribes because {@link KoboldManager} lookups return empty data.
 */
public class ClaimTribePacket implements IMessage {
   boolean isValid = false;
   UUID girlUUID;
   UUID playerUUID;
   String tribeName;

   public ClaimTribePacket() {
   }

   public ClaimTribePacket(UUID girlUUID, UUID playerUUID, String tribeName) {
      this.girlUUID = girlUUID;
      this.playerUUID = playerUUID;
      this.tribeName = tribeName;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.playerUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.tribeName = ByteBufUtils.readUTF8String(buf);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.playerUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.tribeName);
   }

   public static class Handler implements IMessageHandler<ClaimTribePacket, IMessage> {
      public IMessage onMessage(ClaimTribePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(
                  () -> {
                     List members = KoboldManager.getTribeMembersList(packet.girlUUID);
                     EyeAndKoboldColor color = null;

                     for (KoboldEntity kobold : (java.util.Collection<KoboldEntity>) (members) ) {
                        if (!kobold.hasMaster()) {
                           SynchedEntityData dataManager = kobold.getEntityData();
                           dataManager.set(BaseGirlEntity.MASTER, packet.playerUUID.toString());
                           dataManager.set(KoboldEntity.TRIBE_NAME, packet.tribeName);
                           color = EyeAndKoboldColor.valueOf((String)dataManager.get(KoboldEntity.CURRENT_ACTION));
                        }
                     }

                     if (color != null) {
                        PlayerList playerList = PortSide.server().getPlayerList();
                        String playerName = ctx.getServerHandler().player.getName().getString();

                        for (ServerPlayer player : playerList.getPlayers()) {
                           player.sendSystemMessage(
                              Component.literal(
                                 String.format("%s formed the " + color.getTextColor() + "%s " + ChatFormatting.WHITE + "Tribe", playerName, packet.tribeName)
                              )
                           );
                        }

                        KoboldManager.setTribeFollowMode(packet.girlUUID, true);
                        KoboldManager.assignMaster(packet.girlUUID, ctx.getServerHandler().player.getUUID());
                     }
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid message @ClaimTribe :(");
            return null;
         }
      }

   }
}
