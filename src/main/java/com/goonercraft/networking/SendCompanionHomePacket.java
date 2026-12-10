package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.KoboldEggProjectileEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.util.Reference;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER "send my girl home" command from the interaction
 * menu. Sends the girl home via an ender-pearl-style teleport.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread — a 3-phase state
 * machine on the girl:
 * <ol>
 * <li>{@code Action != THROW_PEARL}: start phase — set
 *     {@code THROW_PEARL}, face her {@code homePos}, anchor her.</li>
 * <li>no active pearl yet: spawn the {@link KoboldEggProjectileEntity} aimed at
 *     {@code homePos}.</li>
 * <li>pearl exists: burst PORTAL particles, snap her to {@code homePos},
 *     un-anchor, {@code Action.NULL} and {@code goHome()}.</li>
 * </ol>
 * Re-sending the packet advances the machine; the girl must be a bed-scene
 * capable girl ({@link IBeddableSexGirl} style flow) for a clean home return.
 */
public class SendCompanionHomePacket implements IMessage {
   boolean isValid;
   UUID girlUUID;

   public SendCompanionHomePacket() {
   }

   public SendCompanionHomePacket(UUID girlUUID) {
      this.girlUUID = girlUUID;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
   }

   public static class Handler implements IMessageHandler<SendCompanionHomePacket, IMessage> {
      public IMessage onMessage(SendCompanionHomePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(
                  () -> {
                     for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
                        if (!girl.level().isClientSide()) {
                           if (girl.getCurrentAction() != Action.THROW_PEARL) {
                              girl.setCurrentAction(Action.THROW_PEARL);
                              girl.setYawRotation(
                                 (float)Math.atan2(girl.getZ() - girl.homePos.z, girl.getX() - girl.homePos.x)
                                       * (float) (180.0 / Math.PI)
                                    + 90.0F
                              );
                              girl.setTargetPosition(girl.position());
                              girl.getEntityData().set(BaseGirlEntity.IS_ANCHORED, true);
                              girl.activeEnderPearl = null;
                           } else if (girl.activeEnderPearl == null) {
                              float distance = (float)girl.position().distanceTo(girl.homePos);
                              girl.activeEnderPearl = new KoboldEggProjectileEntity(girl.level(), girl);
                              girl.activeEnderPearl
                                 .shoot(
                                    girl.homePos.x - girl.getX(),
                                    girl.homePos.y - girl.getY(),
                                    girl.homePos.z - girl.getZ(),
                                    Math.min(4.0F, distance * 0.1F),
                                    0.0F
                                 );
                              girl.level().addFreshEntity(girl.activeEnderPearl);
                           } else {
                              ServerLevel worldServer = (ServerLevel)girl.level();

                              for (int i = 0; i < 32; i++) {
                                 worldServer.sendParticles(
                                    ParticleTypes.PORTAL,
                                    false,
                                    false,
                                    girl.getX(),
                                    girl.getY() + Reference.RANDOM.nextDouble() * 2.0,
                                    girl.getZ(),
                                    32,
                                    0.2,
                                    0.2,
                                    0.2,
                                    Reference.RANDOM.nextGaussian()
                                 );
                              }

                              girl.setPos(girl.homePos.x, girl.homePos.y, girl.homePos.z);
                              girl.activeEnderPearl = null;
                              girl.setCurrentAction(Action.NULL);
                              girl.getEntityData().set(BaseGirlEntity.IS_ANCHORED, false);
                              girl.goHome();
                           }
                        }
                     }
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid message @SendCompanionHome :(");
            return null;
         }
      }

   }
}
