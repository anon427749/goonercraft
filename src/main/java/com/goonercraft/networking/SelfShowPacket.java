package com.goonercraft.networking;

import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/// What other players see of a player's own body ([com.goonercraft.client.self.SelfActions] is local to his client):
/// his dick out in normal play, his solo, and its fluids and sounds. His client sends it (CLIENT->SERVER), the server
/// passes it on with his entity id to everyone tracking him (SERVER->CLIENT), who draw his stand-in
/// ([com.goonercraft.client.self.RemoteSelves]). The last [#STATE] is kept, so a player who comes near later sees it too.
public class SelfShowPacket implements IMessage {
   /// What he shows: `mode` ([#NONE] / [#DICK] / [#SOLO]), the stand-in's pose, the worn condom and its look.
   public static final byte STATE = 0;
   /// Something that happens once: [#SPURT] (`a b c` direction, `d` speed, `e` strength), [#DRIBBLE] (`e` strength),
   /// [#PRECUM] (`e` volume scale), [#SOUND] (`text` name, `d` volume, `e` pitch).
   public static final byte FX = 1;
   public static final byte NONE = 0;
   public static final byte DICK = 1;
   public static final byte SOLO = 2;
   public static final byte SPURT = 0;
   public static final byte DRIBBLE = 1;
   public static final byte PRECUM = 2;
   public static final byte SOUND = 3;
   /// SERVER: the last state of each player who shows something.
   static final Map<UUID, SelfShowPacket> STATES = new ConcurrentHashMap<>();
   boolean isValid;
   public int player;
   public byte kind;
   /// [#STATE]: the mode; [#FX]: which.
   public byte what;
   public int condom = -1;
   public float a;
   public float b;
   public float c;
   public float d;
   public float e;
   /// [#STATE]: `pose|look`; [#SOUND]: the sound's name.
   public String text = "";

   public SelfShowPacket() {
      this.isValid = false;
   }

   private SelfShowPacket(byte kind, byte what) {
      this.kind = kind;
      this.what = what;
      this.isValid = true;
   }

   public static SelfShowPacket state(byte mode, String pose, int condom, String look) {
      SelfShowPacket packet = new SelfShowPacket(STATE, mode);
      packet.condom = condom;
      packet.text = pose + "|" + (look == null ? "|-1" : look);
      return packet;
   }

   public static SelfShowPacket fx(byte what, float a, float b, float c, float d, float e, String text) {
      SelfShowPacket packet = new SelfShowPacket(FX, what);
      packet.a = a;
      packet.b = b;
      packet.c = c;
      packet.d = d;
      packet.e = e;
      packet.text = text == null ? "" : text;
      return packet;
   }

   /// [#STATE]: the pose (`text` before the first `|`).
   public String pose() {
      int bar = this.text.indexOf('|');
      return bar < 0 ? this.text : this.text.substring(0, bar);
   }

   /// [#STATE]: the condom's look (`text` after the first `|`).
   public String look() {
      int bar = this.text.indexOf('|');
      return bar < 0 ? "|-1" : this.text.substring(bar + 1);
   }

   private SelfShowPacket copyFor(int player) {
      SelfShowPacket copy = new SelfShowPacket(this.kind, this.what);
      copy.player = player;
      copy.condom = this.condom;
      copy.a = this.a;
      copy.b = this.b;
      copy.c = this.c;
      copy.d = this.d;
      copy.e = this.e;
      copy.text = this.text;
      return copy;
   }

   public void fromBytes(ByteBuf buf) {
      this.player = buf.readInt();
      this.kind = buf.readByte();
      this.what = buf.readByte();
      this.condom = buf.readInt();
      this.a = buf.readFloat();
      this.b = buf.readFloat();
      this.c = buf.readFloat();
      this.d = buf.readFloat();
      this.e = buf.readFloat();
      int length = buf.readUnsignedShort();
      if (length > 512) {
         this.isValid = false;
         return;
      }

      byte[] text = new byte[length];
      buf.readBytes(text);
      this.text = new String(text, StandardCharsets.UTF_8);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeInt(this.player);
      buf.writeByte(this.kind);
      buf.writeByte(this.what);
      buf.writeInt(this.condom);
      buf.writeFloat(this.a);
      buf.writeFloat(this.b);
      buf.writeFloat(this.c);
      buf.writeFloat(this.d);
      buf.writeFloat(this.e);
      byte[] text = this.text.getBytes(StandardCharsets.UTF_8);
      buf.writeShort(Math.min(text.length, 512));
      buf.writeBytes(text, 0, Math.min(text.length, 512));
   }

   public static class Handler implements IMessageHandler<SelfShowPacket, IMessage> {
      public IMessage onMessage(SelfShowPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            return null;
         }

         if (ctx.side == Side.CLIENT) {
            com.goonercraft.client.network.SelfShowPacketClient.handle(packet);
            return null;
         }

         PortSide.runOnServer(() -> {
            ServerPlayer player = ctx.getServerHandler().player;
            SelfShowPacket out = packet.copyFor(player.getId());
            if (packet.kind == STATE) {
               if (packet.what == NONE) {
                  STATES.remove(player.getUUID());
               } else {
                  STATES.put(player.getUUID(), out);
               }
            }

            PacketHandler.networkWrapper.sendToAllTracking(out, player);
         });
         return null;
      }
   }

   /// SERVER: a player who comes near one who shows something gets his state; a player who leaves shows nothing.
   @EventBusSubscriber(modid = com.goonercraft.Main.MODID)
   public static final class Events {
      private Events() {
      }

      @SubscribeEvent
      public static void onStartTracking(PlayerEvent.StartTracking event) {
         Entity target = event.getTarget();
         SelfShowPacket state = target instanceof ServerPlayer shown ? STATES.get(shown.getUUID()) : null;
         if (state != null && event.getEntity() instanceof ServerPlayer tracker) {
            PacketHandler.networkWrapper.sendTo(state.copyFor(target.getId()), tracker);
         }
      }

      @SubscribeEvent
      public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
         if (event.getEntity() instanceof ServerPlayer player && STATES.remove(player.getUUID()) != null) {
            PacketHandler.networkWrapper.sendToAllTracking(state(NONE, "idle", -1, null).copyFor(player.getId()), player);
         }
      }
   }
}
