package com.goonercraft.networking;

import com.goonercraft.client.network.BossFxPacketClient;
import com.goonercraft.boss.Telegraph;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.world.phys.Vec3;

/// SERVER->CLIENT: the bosses' shared effects, drawn by [com.goonercraft.client.renderer.BossFxRenderer]:
/// - TELEGRAPH: an attack's shape and timing ([Telegraph]), its warning drawn on the ground until it hits;
/// - CANCEL: a telegraph that will not hit after all (she was staggered), faded out at once;
/// - SHAKE: the camera shakes near `at` (radius, strength, ticks);
/// - SPARK: hit sparks at `at` (`colour`): a hit that landed, or a clank when she ignores damage.
public class BossFxPacket implements IMessage {
   public static final int TELEGRAPH = 0, CANCEL = 1, SHAKE = 2, SPARK = 3, RIDE = 4;
   /// RIDE effects (`ticks`): her boost, her ridden teleport (`at`: where she left), her ridden breath's fire leaving
   /// her mouth, its blast where it lands (`at`).
   public static final int RIDE_BOOST = 0, RIDE_BLINK = 1, RIDE_BREATH = 2, RIDE_BLAST = 3;
   public int kind;
   public Telegraph telegraph;
   public int id;
   public Vec3 at = Vec3.ZERO;
   public float radius;
   public float strength;
   public int ticks;
   public int colour;

   public BossFxPacket() {
   }

   public static BossFxPacket telegraph(Telegraph telegraph) {
      BossFxPacket p = new BossFxPacket();
      p.kind = TELEGRAPH;
      p.telegraph = telegraph;
      return p;
   }

   public static BossFxPacket cancel(int id) {
      BossFxPacket p = new BossFxPacket();
      p.kind = CANCEL;
      p.id = id;
      return p;
   }

   public static BossFxPacket shake(Vec3 at, float radius, float strength, int ticks) {
      BossFxPacket p = new BossFxPacket();
      p.kind = SHAKE;
      p.at = at;
      p.radius = radius;
      p.strength = strength;
      p.ticks = ticks;
      return p;
   }

   /// One of Amalyth's ridden moves' effects ([#RIDE_BOOST]...), drawn on her (entity id `girl`) or at `at`.
   public static BossFxPacket ride(int girl, int effect, Vec3 at) {
      BossFxPacket p = new BossFxPacket();
      p.kind = RIDE;
      p.id = girl;
      p.ticks = effect;
      p.at = at;
      return p;
   }

   public static BossFxPacket spark(Vec3 at, int colour, int count) {
      BossFxPacket p = new BossFxPacket();
      p.kind = SPARK;
      p.at = at;
      p.colour = colour;
      p.ticks = count;
      return p;
   }

   public void fromBytes(ByteBuf buf) {
      this.kind = buf.readByte();
      if (this.kind == TELEGRAPH) {
         this.telegraph = Telegraph.read(buf);
         return;
      }
      this.id = buf.readInt();
      this.at = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      this.radius = buf.readFloat();
      this.strength = buf.readFloat();
      this.ticks = buf.readShort();
      this.colour = buf.readInt();
   }

   public void toBytes(ByteBuf buf) {
      buf.writeByte(this.kind);
      if (this.kind == TELEGRAPH) {
         this.telegraph.write(buf);
         return;
      }
      buf.writeInt(this.id);
      buf.writeDouble(this.at.x);
      buf.writeDouble(this.at.y);
      buf.writeDouble(this.at.z);
      buf.writeFloat(this.radius);
      buf.writeFloat(this.strength);
      buf.writeShort(this.ticks);
      buf.writeInt(this.colour);
   }

   public static class Handler implements IMessageHandler<BossFxPacket, IMessage> {
      public IMessage onMessage(BossFxPacket packet, MessageContext ctx) {
         if (ctx.side.equals(Side.CLIENT)) {
            BossFxPacketClient.handle(packet);
         }

         return null;
      }
   }
}
