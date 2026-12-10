package com.goonercraft.networking;

import com.goonercraft.Main;
import com.goonercraft.util.ServerWhitelistManager;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map.Entry;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * Placeholder/unknown packet registered for both sides. Kept for wire
 * compatibility with the original jar's channel; no behavior.
 */
public class UnknownPacket implements IMessage {
   boolean isValid = false;
   HashMap<String, Float> modelScales = new HashMap<>();

   public UnknownPacket() {
   }

   public UnknownPacket(HashMap<String, Float> b) {
      this.modelScales = b;
   }

   public void fromBytes(ByteBuf buf) {
      if (!(PortSide.isClientDist())) {
         this.isValid = true;
      } else if (ServerWhitelistManager.isGlobalRenderingDisabled()) {
         int count;
         try {
            count = buf.readInt();
         } catch (IndexOutOfBoundsException exception) {
            this.isValid = true;
            return;
         }

         for (int i = 0; i < count; i++) {
            this.modelScales.put(ByteBufUtils.readUTF8String(buf), buf.readFloat());
         }

         this.isValid = true;
      }
   }

   public void toBytes(ByteBuf buf) {
      if (!(PortSide.isClientDist())) {
         buf.writeInt(this.modelScales.size());

         for (Entry entry : this.modelScales.entrySet()) {
            ByteBufUtils.writeUTF8String(buf, (String)entry.getKey());
            buf.writeFloat((Float)entry.getValue());
         }
      }
   }

   public static class Handler implements IMessageHandler<UnknownPacket, IMessage> {
      public IMessage onMessage(UnknownPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid Message @RequestServerModelAvailability :(");
            return null;
         }

         if (ctx.side.isClient()) {
            if (!ServerWhitelistManager.isGlobalRenderingDisabled()) {
               return null;
            }

            ArrayList enabledModels = new ArrayList();

            for (Entry entry : packet.modelScales.entrySet()) {
               String modelName = (String)entry.getKey();
               if (!ServerWhitelistManager.isModelDisabled(modelName)) {
                  enabledModels.add(modelName);
               } else {
                  float zOffset = ServerWhitelistManager.getModelZOffset(modelName);
                  float scale = (Float)entry.getValue();
                  if (scale > zOffset) {
                     enabledModels.add(modelName);
                  }
               }
            }

            return new DownloadServerModelPacket(enabledModels);
         } else {
            PortSide.runOnServer(() -> PacketHandler.networkWrapper.sendTo(new UnknownPacket(ServerWhitelistManager.getModelScales()), ctx.getServerHandler().player));
            return null;
         }
      }

   }
}
