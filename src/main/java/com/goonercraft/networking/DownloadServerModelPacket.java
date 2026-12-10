package com.goonercraft.networking;

import com.goonercraft.client.network.DownloadServerModelPacketClient;
import com.goonercraft.Main;
import com.goonercraft.util.ServerWhitelistManager;
import io.netty.buffer.ByteBuf;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;
import org.apache.commons.io.FileUtils;

/**
 * <b>Role.</b> Bidirectional custom-model transfer for whitelisted servers.
 * <p>
 * CLIENT->SERVER: the client sends the list of model names it still wants
 * (missing model dirs). The SERVER-side handler (scheduled on the main thread)
 * reads each model's {@code .cfg}/{@code .png}/{@code .geo.json} trio from
 * {@code goonercraft_custom_models/<name>/} and sends one SERVER->CLIENT packet per
 * file, tagging each with a {@code modelIndex} = total number of packets to
 * expect.
 * <p>
 * CLIENT-side handler: writes the received file into
 * {@code goonercraft/custom_models/<server>/<name>/} and prints download progress;
 * after the last file ({@code packetCounter} reaching {@code modelIndex}) it
 * reloads the custom-model registry
 * ({@link ServerWhitelistManager#getModelCount(boolean)}). The whole exchange is
 * gated by {@link ServerWhitelistManager#isGlobalRenderingDisabled()} — a server
 * the player did not whitelist never triggers or accepts downloads.
 * <p>
 * <b>Pitfall.</b> {@code fromBytes}/{@code toBytes} branch on the *sender's*
 * side being a client vs. a server — keep those two wire formats distinct.
 */
public class DownloadServerModelPacket implements IMessage {
   /// Largest model file a server may send (bigger ones are refused, as in the 1.21.1 port PooPooWumboDoodyCraft).
   public static final int MAX_FILE_BYTES = 1_000_000;
   boolean isValid;
   List<String> modelNames = new ArrayList<>();
   byte[] modelData;
   DownloadServerModelPacket.DownloadServerModelPacketType packetType;
   String modelName;
   int modelIndex = 0;

   public DownloadServerModelPacket() {
   }

   public DownloadServerModelPacket(List<String> modelNames) {
      this.modelNames = modelNames;
   }

   public DownloadServerModelPacket(byte[] modelData, DownloadServerModelPacket.DownloadServerModelPacketType packetType, String modelName) {
      this.modelData = modelData;
      this.packetType = packetType;
      this.modelName = modelName;
   }

   /// A model name that stays inside the models folder: printable ASCII, no path separators, no `:` and no `..`.
   public static boolean validName(String name) {
      return name != null && !name.isEmpty() && name.length() <= 64 && !name.contains("..") && name.chars().allMatch(c -> c >= 0x21 && c < 0x7F && c != '/' && c != '\\' && c != ':');
   }

   public int getModelIndex() {
      return this.modelIndex;
   }

   public void setModelIndex(int modelIndex) {
      this.modelIndex = modelIndex;
   }

   public void fromBytes(ByteBuf buf) {
      if (PortSide.isClientDist()) {
         if (ServerWhitelistManager.isGlobalRenderingDisabled()) {
            this.modelName = ByteBufUtils.readUTF8String(buf);
            this.packetType = DownloadServerModelPacket.DownloadServerModelPacketType.valueOf(ByteBufUtils.readUTF8String(buf));
            this.modelIndex = buf.readInt();
            int dataLength = buf.readInt();
            if (dataLength < 0 || dataLength > MAX_FILE_BYTES || !validName(this.modelName)) {
               return;   // refused: too big, or a name that could leave the models folder
            }

            this.modelData = new byte[dataLength];

            for (int i = 0; i < dataLength; i++) {
               this.modelData[i] = buf.readByte();
            }

            this.isValid = true;
         }
      } else {
         int nameCount = buf.readInt();

         for (int i = 0; i < nameCount; i++) {
            this.modelNames.add(ByteBufUtils.readUTF8String(buf));
         }

         this.isValid = true;
      }
   }

   public void toBytes(ByteBuf buf) {
      if (PortSide.isClientDist()) {
         buf.writeInt(this.modelNames.size());

         for (String name : this.modelNames) {
            ByteBufUtils.writeUTF8String(buf, name);
         }
      } else {
         ByteBufUtils.writeUTF8String(buf, this.modelName);
         ByteBufUtils.writeUTF8String(buf, this.packetType.toString());
         buf.writeInt(this.modelIndex);
         buf.writeInt(this.modelData.length);

         for (byte b : this.modelData) {
            buf.writeByte(b);
         }
      }
   }

   public static class Handler implements IMessageHandler<DownloadServerModelPacket, IMessage> {
      static int packetCounter = 0;

      void sendModelMessage(String message) {
         DownloadServerModelPacketClient.sendMessage(message);
      }

      void reloadServerModels() {
         DownloadServerModelPacketClient.scheduleModelCount();
      }

      public IMessage onMessage(DownloadServerModelPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid Message @DownloadServerModel :(");
            return null;
         }

         if (!ctx.side.isClient()) {
            MinecraftServer server = PortSide.server();
            server.execute(() -> {
               List requested = packet.modelNames;
               ArrayList packets = new ArrayList();

               for (String typeEnding : (java.util.Collection<String>) (requested) ) {
                  if (!validName(typeEnding)) {
                     continue;   // a client asking for a path outside the models folder
                  }

                  String serverDir = "goonercraft_custom_models/" + typeEnding;

                  for (DownloadServerModelPacket.DownloadServerModelPacketType fileType : DownloadServerModelPacket.DownloadServerModelPacketType.values()) {
                     File modelFile = new File(serverDir + "/" + typeEnding + fileType.ending);
                     if (!modelFile.exists()) {
                        System.out.println(modelFile.getAbsolutePath() + " doesnt exist lol");
                     } else {
                        byte[] fileBytes;
                        try {
                           fileBytes = FileUtils.readFileToByteArray(modelFile);
                        } catch (IOException ioEx) {
                           throw new RuntimeException(ioEx);
                        }

                        if (fileBytes != null && fileBytes.length > MAX_FILE_BYTES) {
                           System.out.println(modelFile.getAbsolutePath() + " is larger than " + MAX_FILE_BYTES + " bytes and is not sent");
                        } else if (fileBytes != null) {
                           packets.add(new DownloadServerModelPacket(fileBytes, fileType, typeEnding));
                        }
                     }
                  }
               }

               int totalPackets = packets.size();

               for (DownloadServerModelPacket chunkPacket : (java.util.Collection<DownloadServerModelPacket>) (packets) ) {
                  chunkPacket.setModelIndex(totalPackets);
                  server.execute(() -> PacketHandler.networkWrapper.sendTo(chunkPacket, ctx.getServerHandler().player));
               }
            });
            return null;
         }

         if (!ServerWhitelistManager.isGlobalRenderingDisabled()) {
            return null;
         }

         String modelName = packet.modelName;
         DownloadServerModelPacket.DownloadServerModelPacketType packetType = packet.packetType;
         byte[] modelData = packet.modelData;
         String groupPath = ServerWhitelistManager.getCurrentGroup() + "/" + modelName;
         File dirFile = new File(groupPath);
         dirFile.mkdirs();
         File modelFile = new File(groupPath + "/" + modelName + packetType.ending);

         try {
            FileOutputStream outputStream = new FileOutputStream(modelFile);
            Object suppressible = null;
            boolean completed = false;

            label106: {
               Throwable caught;
               try {
                  completed = true;
                  outputStream.write(modelData);
                  completed = false;
                  break label106;
               } catch (Throwable exception) {
                  caught = exception;
                  completed = false;
               } finally {
                  if (completed) {
                     if (outputStream != null) {
                        if (suppressible != null) {
                           try {
                              outputStream.close();
                           } catch (Throwable closeEx) {
                              ((Throwable) suppressible).addSuppressed(closeEx);
                           }
                        } else {
                           outputStream.close();
                        }
                     }
                  }
               }

               throw caught;
            }

            if (outputStream != null) {
               outputStream.close();
            }
         } catch (Throwable ioEx) {
            ioEx.printStackTrace();
         }

         int downloadedCount = 0;
         int totalTypes = DownloadServerModelPacket.DownloadServerModelPacketType.values().length;

         for (DownloadServerModelPacket.DownloadServerModelPacketType type : DownloadServerModelPacket.DownloadServerModelPacketType.values()) {
            if (new File(groupPath + "/" + modelName + type.ending).exists()) {
               downloadedCount++;
            }
         }

         if (downloadedCount == totalTypes) {
            this.sendModelMessage(
               String.format("%sSuccessfully downloaded the custom model '%s%s%s'!", ChatFormatting.GREEN, ChatFormatting.YELLOW, modelName, ChatFormatting.GREEN)
            );
         } else {
            this.sendModelMessage(
               String.format(
                  "%sdownloading custom model '%s%s%s' (%s/%s)...", ChatFormatting.GRAY, ChatFormatting.YELLOW, modelName, ChatFormatting.GRAY, downloadedCount, totalTypes
               )
            );
         }

         // guard: a stale counter from a previous (interrupted) batch would trip
         // the completion check early — restart the batch count when the server
         // starts a new one
         if (packetCounter >= packet.modelIndex) {
            packetCounter = 0;
         }

         if (++packetCounter < packet.modelIndex) {
            return null;
         }

         packetCounter = 0;
         this.reloadServerModels();
         return null;
      }

   }

   public enum DownloadServerModelPacketType {
      CFG(".cfg"),
      PNG(".png"),
      GEO(".geo.json");

      public String ending;

      DownloadServerModelPacketType(String ending) {
         this.ending = ending;
      }
   }
}
