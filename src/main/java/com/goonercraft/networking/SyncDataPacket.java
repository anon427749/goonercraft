package com.goonercraft.networking;

import com.goonercraft.character.CharacterDefinitions;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;
import com.goonercraft.scene.SceneDefinitions;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;

/// SERVER->CLIENT: data-pack definitions the client needs (id -> json text), sent on join and `/reload`
/// ([SceneDefinitions#onDatapackSync]): one packet per kind, [#SCENES] or [#CHARACTERS]. The client replaces its set.
public class SyncDataPacket implements IMessage {
   public static final String SCENES = "scenes";
   public static final String CHARACTERS = "characters";
   boolean isValid;
   String kind;
   Map<Identifier, String> sources;

   public SyncDataPacket(String kind, Map<Identifier, String> sources) {
      this.kind = kind;
      this.sources = sources;
      this.isValid = true;
   }

   public SyncDataPacket() {
      this.isValid = false;
   }

   public void fromBytes(ByteBuf buf) {
      try {
         this.kind = readString(buf);
         int count = buf.readInt();
         this.sources = new LinkedHashMap<>();
         for (int i = 0; i < count; i++) {
            Identifier id = Identifier.parse(readString(buf));
            this.sources.put(id, readString(buf));
         }

         this.isValid = true;
      } catch (RuntimeException exception) {
         this.isValid = false;
      }
   }

   public void toBytes(ByteBuf buf) {
      writeString(buf, this.kind);
      buf.writeInt(this.sources.size());
      for (Map.Entry<Identifier, String> entry : this.sources.entrySet()) {
         writeString(buf, entry.getKey().toString());
         writeString(buf, entry.getValue());
      }
   }

   static String readString(ByteBuf buf) {
      byte[] bytes = new byte[buf.readInt()];
      buf.readBytes(bytes);
      return new String(bytes, StandardCharsets.UTF_8);
   }

   static void writeString(ByteBuf buf, String text) {
      byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
      buf.writeInt(bytes.length);
      buf.writeBytes(bytes);
   }

   public static class Handler implements IMessageHandler<SyncDataPacket, IMessage> {
      public IMessage onMessage(SyncDataPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.CLIENT) {
            if (CHARACTERS.equals(packet.kind)) {
               CharacterDefinitions.replace(packet.sources);
            } else {
               SceneDefinitions.replace(packet.sources);
            }

            // characters are sent last: check everything once both sets are in
            if (CHARACTERS.equals(packet.kind)) {
               com.goonercraft.client.ClientSceneCheck.logProblems();
            }
         } else {
            System.out.println("received an invalid message @SyncData :(");
         }

         return null;
      }
   }
}
