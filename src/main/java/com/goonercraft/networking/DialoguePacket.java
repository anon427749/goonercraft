package com.goonercraft.networking;

import com.goonercraft.client.network.DialoguePacketClient;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;
import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// SERVER->CLIENT: a girl's line for the dialogue box ([com.goonercraft.dialogue.Dialogue]): who says it, the
/// text (a lang key when `translate`), the choices, the line's id (sent back with a choice); `close` = the talk is over.
public class DialoguePacket implements IMessage {
   boolean isValid;
   public int girl;
   public String name = "";
   public String text = "";
   public String line = "";
   public boolean translate;
   public boolean close;
   /// Her expression for the line (`face_<face>` of her animations), "" for none.
   public String face = "";
   /// Her voice: letters per second, blip pitch.
   public float cps = 30.0F;
   public float pitch = 1.0F;
   public List<String> choices = new ArrayList<>();

   public DialoguePacket() {
      this.isValid = false;
   }

   public static DialoguePacket of(BaseGirlEntity girl, String text, List<String> choices, String line, boolean translate) {
      DialoguePacket packet = new DialoguePacket();
      packet.isValid = true;
      packet.girl = girl.getId();
      packet.name = girl.getName().getString();
      packet.text = text;
      packet.choices = new ArrayList<>(choices);
      packet.line = line;
      packet.translate = translate;
      return packet;
   }

   public DialoguePacket withFace(String face) {
      this.face = face == null ? "" : face;
      return this;
   }

   public DialoguePacket withVoice(float cps, float pitch) {
      this.cps = cps;
      this.pitch = pitch;
      return this;
   }

   public static DialoguePacket close(BaseGirlEntity girl) {
      DialoguePacket packet = of(girl, "", List.of(), "", false);
      packet.close = true;
      return packet;
   }

   static void writeString(ByteBuf buf, String s) {
      byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
      buf.writeShort(bytes.length);
      buf.writeBytes(bytes);
   }

   static String readString(ByteBuf buf) {
      byte[] bytes = new byte[buf.readUnsignedShort()];
      buf.readBytes(bytes);
      return new String(bytes, StandardCharsets.UTF_8);
   }

   public void fromBytes(ByteBuf buf) {
      this.girl = buf.readInt();
      this.name = readString(buf);
      this.text = readString(buf);
      this.line = readString(buf);
      this.translate = buf.readBoolean();
      this.close = buf.readBoolean();
      this.face = readString(buf);
      this.cps = buf.readFloat();
      this.pitch = buf.readFloat();
      int count = buf.readByte();
      this.choices = new ArrayList<>();
      for (int i = 0; i < count; i++) {
         this.choices.add(readString(buf));
      }

      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeInt(this.girl);
      writeString(buf, this.name);
      writeString(buf, this.text);
      writeString(buf, this.line);
      buf.writeBoolean(this.translate);
      buf.writeBoolean(this.close);
      writeString(buf, this.face);
      buf.writeFloat(this.cps);
      buf.writeFloat(this.pitch);
      buf.writeByte(Math.min(4, this.choices.size()));
      for (int i = 0; i < Math.min(4, this.choices.size()); i++) {
         writeString(buf, this.choices.get(i));
      }
   }

   public static class Handler implements IMessageHandler<DialoguePacket, IMessage> {
      public IMessage onMessage(DialoguePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.CLIENT) {
            DialoguePacketClient.handle(packet);
         }

         return null;
      }
   }
}
