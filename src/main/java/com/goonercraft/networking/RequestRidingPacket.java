package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.save.GalathOwnersData;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER request to ride the player's owned Galath
 * (controlled flight).
 * <p>
 * <b>Handler.</b> SERVER-side. Looks up the girl owned by the sender
 * ({@link GalathOwnersData#getOwnerOf(EntityPlayer)}) and, if she exists, mounts the
 * player on her, switches her to {@link Action#CONTROLLED_FLIGHT}, sets the
 * interaction player and gives her an upward velocity.
 * <p>
 * <b>Pitfall — side effects.</b> The girl is removed from her chunk
 * ({@code world.getChunk(...).removeEntity(girl)}) so she is not ticked/render-
 * synced as a normal entity while being ridden. Do not remove that line: the
 * riding player is the authority for her position; keeping her in the chunk
 * causes a desync loop where the server snaps her back to the chunk position.
 * There is no reverse packet — dismounting restores her via the normal
 * entity/chunk re-add path.
 */
public class RequestRidingPacket implements IMessage {
   boolean isValid = false;

   public void fromBytes(ByteBuf buf) {
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
   }

   public static class Handler implements IMessageHandler<RequestRidingPacket, IMessage> {
      public IMessage onMessage(RequestRidingPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side.equals(Side.SERVER)) {
            ServerPlayer player = ctx.getServerHandler().player;
            UUID ownerUuid = GalathOwnersData.getOwnerOf(player);
            BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(ownerUuid);
            if (girl == null) {
               return null;
            }

            player.startRiding(girl, true, true);
            girl.setCurrentAction(Action.CONTROLLED_FLIGHT);
            girl.setInteractionPlayer(player);
            girl.setDeltaMovement(girl.getDeltaMovement().x, 0.25, girl.getDeltaMovement().z);
            // 1.12 also removed the girl from its chunk's entity list here (world.getChunk(pos).removeEntity); 26.3 has no
            // per-chunk entity lists, so that step is gone.
            return null;
         } else {
            System.out.println("received an invalid message @RequestRiding :(");
            return null;
         }
      }

   }
}
