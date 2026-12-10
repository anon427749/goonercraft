package com.goonercraft.networking;

import com.goonercraft.entity.AllieEntity;
import com.goonercraft.entity.Action;
import io.netty.buffer.ByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER "summon my Allie" request from the Allies lamp's
 * first use. Spawns an {@link AllieEntity} two blocks in front of the player,
 * facing away from him.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Creates the Allie
 * from the player's held item, sets her as the player's interaction partner,
 * disables gravity/clip (she hovers while being summoned) and picks her summon
 * action: {@code SUMMON_SAND} if standing on sand, {@code SUMMON} if she holds a
 * lamp, otherwise {@code SUMMON_NORMAL}.
 */
public class SummonAlliePacket implements IMessage {
   boolean isValid = false;

   public void fromBytes(ByteBuf buf) {
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
   }

   public static class Handler implements IMessageHandler<SummonAlliePacket, IMessage> {
      public IMessage onMessage(SummonAlliePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(
                  () -> {
                     ServerPlayer player = ctx.getServerHandler().player;
                     Vec3 spawnPos = player.position()
                        .add(-Math.sin(player.getYHeadRot() * (Math.PI / 180.0)) * 2.0, 0.0, Math.cos(player.getYHeadRot() * (Math.PI / 180.0)) * 2.0);
                     AllieEntity allie = new AllieEntity(player.level(), player.getMainHandItem());
                     allie.setInteractionPlayerUUID(player.getUUID());
                     allie.absSnapTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYHeadRot() + 180.0F, player.getXRot());
                     allie.setTargetPosition(allie.position());
                     allie.setYawRotation(player.getYHeadRot() + 180.0F);
                     allie.setNoGravity(true);
                     allie.noPhysics = true;
                     player.level().addFreshEntity(allie);
                     BlockPos blockPos = allie.blockPosition().offset(0, -1, 0);
                     if (allie.level().getBlockState(blockPos).getBlock().equals(Blocks.SAND)) {
                        allie.setCurrentAction(Action.SUMMON_SAND);
                     } else {
                        allie.setCurrentAction(allie.hasLampItem() ? Action.SUMMON : Action.SUMMON_NORMAL);
                     }
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid message @SummonAllie :(");
            return null;
         }
      }

   }
}
