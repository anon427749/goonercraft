package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.JennyEntity;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER "start a scene with this girl" request. Sent from
 * the interaction menu when the player picks an action; binds the player to the
 * girl as her interaction partner.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. For Jenny
 * additionally sets her {@code waitingOnBed} flag (scene-ready). Sets the girl's
 * interaction-player UUID — the data-manager sync then makes the girl follow
 * that player; the actual scene entry is triggered by the follow-up packets
 * ({@code KoboldStatePacket}/{@code ChangeDataParameterPacket} flow).
 */
public class SetPlayerForGirlPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   UUID playerUUID;

   public SetPlayerForGirlPacket() {
      this.isValid = false;
   }

   public SetPlayerForGirlPacket(UUID girlUUID, UUID playerUUID) {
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

   public static class Handler implements IMessageHandler<SetPlayerForGirlPacket, IMessage> {
      public IMessage onMessage(SetPlayerForGirlPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
                  PlayerList playerList = PortSide.server().getPlayerList();

                  try {
                     if (girl.level().getPlayerByUUID(packet.playerUUID) == null) {   // any player in her world (the test bot is in no list)
                        playerList.getPlayer(packet.playerUUID).getName();
                     }
                  } catch (NullPointerException exception) {
                     System.out.println("couldn't find player with UUID: " + packet.playerUUID);
                     System.out.println("could only find players with thsese UUID's:");

                     for (ServerPlayer player : playerList.getPlayers()) {
                        System.out.println(player.getName().getString() + " " + player.getUUID());
                     }
                     continue;
                  }

                  assign(girl, packet.playerUUID);
               }
            });
            return null;
         } else {
            System.out.println("received an invalid message @SetPlayerForGirl :(");
            return null;
         }
      }

      /// She lies ready (`await_partner`): this player is her partner now (Jenny waits on her bed for his click). Also run
      /// by the server itself when it runs her scene ([com.goonercraft.scene.ServerScenes]).
      public static void assign(BaseGirlEntity girl, UUID player) {
         if (girl instanceof JennyEntity) {
            ((JennyEntity)girl).waitingOnBed = true;
         }

         girl.setInteractionPlayerUUID(player);
      }
   }
}
