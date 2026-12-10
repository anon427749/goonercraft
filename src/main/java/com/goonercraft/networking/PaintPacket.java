package com.goonercraft.networking;

import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.item.MarkerItem;
import com.goonercraft.paint.Paint;
import com.goonercraft.progress.Bond;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/// CLIENT->SERVER: the Devoted girl's name and the marker's drawing mode ([com.goonercraft.client.paint.PaintScreen]):
/// - RENAME: her name (`name`, cut to [#MAX_NAME]; empty: her own name again);
/// - BEGIN / END: drawing on her starts (her clothes come off) / is over (back on);
/// - START, CHUNK..., COMMIT: her new paint, sent in pieces (a packet holds 32 KB) and applied at COMMIT.
/// Each one checked: she is near him and Devoted to him, and for the drawing he has a marker.
public class PaintPacket implements IMessage {
   public static final int RENAME = 0, BEGIN = 1, END = 2, START = 3, CHUNK = 4, COMMIT = 5;
   public static final int MAX_NAME = 40;
   /// Ints per CHUNK.
   public static final int CHUNK_INTS = 3000;
   public int kind;
   public int girl;
   public String name = "";
   public int[] data = new int[0];

   public PaintPacket() {
   }

   public PaintPacket(int kind, int girl) {
      this.kind = kind;
      this.girl = girl;
   }

   public static PaintPacket rename(int girl, String name) {
      PaintPacket p = new PaintPacket(RENAME, girl);
      p.name = name == null ? "" : name;
      return p;
   }

   public static PaintPacket chunk(int girl, int[] data) {
      PaintPacket p = new PaintPacket(CHUNK, girl);
      p.data = data;
      return p;
   }

   /// CLIENT: her whole paint up to the server.
   public static void send(int girl, int[] paint) {
      PacketHandler.networkWrapper.sendToServer(new PaintPacket(START, girl));
      for (int from = 0; from < paint.length; from += CHUNK_INTS) {
         PacketHandler.networkWrapper.sendToServer(chunk(girl, java.util.Arrays.copyOfRange(paint, from, Math.min(paint.length, from + CHUNK_INTS))));
      }

      PacketHandler.networkWrapper.sendToServer(new PaintPacket(COMMIT, girl));
   }

   @Override
   public void fromBytes(ByteBuf buf) {
      this.kind = buf.readByte();
      this.girl = buf.readInt();
      this.name = ByteBufUtils.readUTF8String(buf);
      int n = Math.max(0, Math.min(CHUNK_INTS, buf.readInt()));
      this.data = new int[n];
      for (int i = 0; i < n; i++) {
         this.data[i] = buf.readInt();
      }
   }

   @Override
   public void toBytes(ByteBuf buf) {
      buf.writeByte(this.kind);
      buf.writeInt(this.girl);
      ByteBufUtils.writeUTF8String(buf, this.name);
      int n = Math.min(CHUNK_INTS, this.data.length);
      buf.writeInt(n);
      for (int i = 0; i < n; i++) {
         buf.writeInt(this.data[i]);
      }
   }

   /// SERVER: paint being uploaded, per player.
   static final Map<UUID, int[]> UPLOADS = new HashMap<>();
   static final Map<UUID, Integer> UPLOADED = new HashMap<>();

   public static class Handler implements IMessageHandler<PaintPacket, IMessage> {
      @Override
      public IMessage onMessage(PaintPacket packet, MessageContext ctx) {
         ServerPlayer player = ctx.getServerHandler().player;
         com.goonercraft.compat.PortSide.runOnServer(() -> handle(packet, player));
         return null;
      }
   }

   static void handle(PaintPacket packet, ServerPlayer player) {
      Entity entity = player.level().getEntity(packet.girl);
      if (!(entity instanceof BaseGirlEntity girl) || girl.distanceTo(player) > 10.0F) {
         return;
      }

      if (packet.kind == RENAME ? !com.goonercraft.entity.SlaveName.mayRename(player, girl) : Bond.level(player, girl) < Bond.MAX) {
         return;
      }

      UUID who = player.getUUID();
      switch (packet.kind) {
         case RENAME -> {
            String name = packet.name.strip();
            name = name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name;
            StringBuilder clean = new StringBuilder();
            for (char c : name.toCharArray()) {
               if (c >= ' ' && c != 127 && c != '§') {
                  clean.append(c);
               }
            }

            name = clean.toString();
            girl.setCustomNameOverride(name);
            girl.setCustomName(name.isEmpty() ? null : Component.literal(name));
         }
         case BEGIN -> {
            if (MarkerItem.has(player)) {
               girl.beginPainting(who);
            }
         }
         case END -> {
            if (who.equals(girl.painter)) {
               girl.endPainting();
            }
         }
         case START -> {
            UPLOADS.put(who, new int[Paint.MAX_INTS]);
            UPLOADED.put(who, 0);
         }
         case CHUNK -> {
            int[] buffer = UPLOADS.get(who);
            int at = UPLOADED.getOrDefault(who, 0);
            if (buffer == null || at + packet.data.length > buffer.length) {
               UPLOADS.remove(who);
               return;
            }

            System.arraycopy(packet.data, 0, buffer, at, packet.data.length);
            UPLOADED.put(who, at + packet.data.length);
         }
         case COMMIT -> {
            int[] buffer = UPLOADS.remove(who);
            int length = UPLOADED.getOrDefault(who, 0);
            UPLOADED.remove(who);
            if (buffer == null || !MarkerItem.has(player)) {
               return;
            }

            int[] paint = java.util.Arrays.copyOf(buffer, length);
            if (Paint.valid(paint)) {
               girl.setPaint(paint);
            }
         }
         default -> {
         }
      }
   }
}
