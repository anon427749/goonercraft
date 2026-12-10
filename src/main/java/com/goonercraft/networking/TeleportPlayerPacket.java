package com.goonercraft.networking;

import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER hard teleport of a player (by UUID) to a position
 * with optional yaw/pitch. Used by scene transitions and admin-style commands;
 * the client is reset via the connection's {@code setPlayerLocation} so vanilla
 * interpolation cannot fight the teleport.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Wraps yaw/pitch,
 * sets position/angles + head rotation, zeroes motion and confirms the move to
 * the player's connection. Unknown UUID -> logs the available players and
 * returns.
 */
public class TeleportPlayerPacket implements IMessage {
   boolean isValid;
   String girlId;
   Vec3 position;
   float yaw;
   float pitch;

   public TeleportPlayerPacket() {
      this.isValid = false;
   }

   public TeleportPlayerPacket(String girlId, Vec3 position) {
      this.girlId = girlId;
      this.position = position;
      this.yaw = 0.0F;
      this.pitch = 0.0F;
      this.isValid = true;
   }

   public TeleportPlayerPacket(String girlId, Vec3 position, float yaw, float pitch) {
      this.girlId = girlId;
      this.position = position;
      this.yaw = yaw;
      this.pitch = pitch;
      this.isValid = true;
   }

   public TeleportPlayerPacket(String girlId, double x, double y, double z, float yaw, float pitch) {
      this.girlId = girlId;
      this.position = new Vec3(x, y, z);
      this.yaw = yaw;
      this.pitch = pitch;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlId = ByteBufUtils.readUTF8String(buf);
      this.position = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      this.yaw = buf.readFloat();
      this.pitch = buf.readFloat();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlId);
      buf.writeDouble(this.position.x);
      buf.writeDouble(this.position.y);
      buf.writeDouble(this.position.z);
      buf.writeFloat(this.yaw);
      buf.writeFloat(this.pitch);
      this.isValid = true;
   }

   public static class Handler implements IMessageHandler<TeleportPlayerPacket, IMessage> {
      /// Old `PlayerList.getFormattedListOfPlayers(true)`: "name (uuid), ...".
      static String portFormattedListOfPlayers() {
         StringBuilder out = new StringBuilder();
         for (ServerPlayer player : PortSide.server().getPlayerList().getPlayers()) {
            if (out.length() > 0) {
               out.append(", ");
            }

            out.append(player.getName().getString()).append(" (").append(player.getStringUUID()).append(")");
         }

         return out.toString();
      }

      public IMessage onMessage(TeleportPlayerPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(
                  () -> {
                     try {
                        System.out.println("teleporting player " + packet.girlId + " to " + packet.position);
                        ServerPlayer player = PortSide.server().getPlayerList().getPlayer(UUID.fromString(packet.girlId));
                        packet.yaw = Mth.wrapDegrees(packet.yaw);
                        packet.pitch = Mth.wrapDegrees(packet.pitch);
                        player.snapTo(packet.position.x, packet.position.y, packet.position.z, packet.yaw, packet.pitch);
                        player.setYHeadRot(packet.yaw);
                        player.setDeltaMovement(0.0, 0.0, 0.0);
                        player.connection
                           .teleport(packet.position.x, packet.position.y, packet.position.z, packet.yaw, packet.pitch);
                     } catch (Exception exception) {
                        System.out.println("couldn't find player with UUID: " + packet.girlId);
                        System.out.println("could only find the following players:");
                        System.out.println(portFormattedListOfPlayers());
                     }
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid message @TeleportPlayer :(");
            return null;
         }
      }

   }
}
