package com.goonercraft.networking;

import com.goonercraft.client.network.GalathVfxPacketClient;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.world.phys.Vec3;

/// SERVER->CLIENT: something of Galath's ranged attacks happened at a place: `kind` is one of the constants, `a` a
/// position, `b` a second one (a velocity, a beam's end). Drawn by [com.goonercraft.client.renderer.GalathVfx].
public class GalathVfxPacket implements IMessage {
   public static final int BOLT = 0, POP = 1, BLOCKED = 2, SIGIL = 3, STRIKE = 4, LOCK = 5, LANCE = 6, WARN = 7, WARN_LINE = 8;
   public int kind;
   public int girl;
   public Vec3 a = Vec3.ZERO;
   public Vec3 b = Vec3.ZERO;

   public GalathVfxPacket() {
   }

   public GalathVfxPacket(int kind, int girl, Vec3 a, Vec3 b) {
      this.kind = kind;
      this.girl = girl;
      this.a = a;
      this.b = b;
   }

   public void fromBytes(ByteBuf buf) {
      this.kind = buf.readByte();
      this.girl = buf.readInt();
      this.a = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      this.b = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
   }

   public void toBytes(ByteBuf buf) {
      buf.writeByte(this.kind);
      buf.writeInt(this.girl);
      buf.writeDouble(this.a.x);
      buf.writeDouble(this.a.y);
      buf.writeDouble(this.a.z);
      buf.writeDouble(this.b.x);
      buf.writeDouble(this.b.y);
      buf.writeDouble(this.b.z);
   }

   public static class Handler implements IMessageHandler<GalathVfxPacket, IMessage> {
      public IMessage onMessage(GalathVfxPacket packet, MessageContext ctx) {
         if (ctx.side.equals(Side.CLIENT)) {
            GalathVfxPacketClient.handle(packet);
         }

         return null;
      }
   }
}
