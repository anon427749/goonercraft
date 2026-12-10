package com.goonercraft.networking;

import com.goonercraft.client.network.SpawnEnergyBallParticlesPacket2Client;
import com.goonercraft.entity.EnergyBallEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.world.phys.Vec3;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> SERVER->CLIENT dragon breath-effect trigger for
 * {@link EnergyBallEntity} — spawns a targeted or randomized dragon-breath particle
 * burst at a world position.
 * <p>
 * <b>Handler.</b> CLIENT-side. {@code isValid=true} ->
 * {@link EnergyBallEntity#spawnDragonBreath(Vec3d)}, otherwise
 * {@link EnergyBallEntity#spawnDragonBreathRandom(Vec3d)}.
 */
public class SpawnEnergyBallParticlesPacket2 implements IMessage {
   public Vec3 energyPos;
   public boolean isValid;
   boolean isLeftSide = false;

   public SpawnEnergyBallParticlesPacket2() {
   }

   public SpawnEnergyBallParticlesPacket2(Vec3 energyPos, boolean isValid) {
      this.energyPos = energyPos;
      this.isValid = isValid;
   }

   public void fromBytes(ByteBuf buf) {
      this.energyPos = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      this.isValid = buf.readBoolean();
      this.isLeftSide = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeDouble(this.energyPos.x);
      buf.writeDouble(this.energyPos.y);
      buf.writeDouble(this.energyPos.z);
      buf.writeBoolean(this.isValid);
   }

   public static class Handler implements IMessageHandler<SpawnEnergyBallParticlesPacket2, IMessage> {
      public IMessage onMessage(SpawnEnergyBallParticlesPacket2 packet, MessageContext ctx) {
         if (packet.isLeftSide && ctx.side.equals(Side.CLIENT)) {
            SpawnEnergyBallParticlesPacket2Client.handle(packet);
            return null;
         } else {
            System.out.println("received an invalid message @SpawnEnergyBallParticles :(");
            return null;
         }
      }
   }
}
