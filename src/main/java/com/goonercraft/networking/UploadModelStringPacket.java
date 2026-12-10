package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER upload of a custom model code (+ optional part-id
 * list) for a girl, from the clothing editor / {@code /setmodelcode} command.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. The code/part list
 * is stored on the entity ({@code setCustomModelCode}/{@code setCustomPartList}).
 * <p>
 * <b>Validation.</b> {@link #isValidModelCode(BaseGirlEntity, List)} rejects a
 * part-id list unless every id is strictly smaller than the girl's current ids —
 * part ids encode nested "hide parent, show child" choices, so a non-decreasing
 * list would be a no-op or a rollback.
 */
public class UploadModelStringPacket implements IMessage {
   boolean isValid = false;
   String modelCode;
   List<Integer> partIds = new ArrayList<>();
   UUID girlUUID;

   public UploadModelStringPacket() {
   }

   public UploadModelStringPacket(String modelCode, UUID girlUUID) {
      this.modelCode = modelCode;
      this.girlUUID = girlUUID;
   }

   public UploadModelStringPacket(String modelCode, UUID girlUUID, List<Integer> partIds) {
      this.modelCode = modelCode;
      this.girlUUID = girlUUID;
      this.partIds = partIds;
   }

   public void fromBytes(ByteBuf buf) {
      this.modelCode = ByteBufUtils.readUTF8String(buf);
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      int count = buf.readInt();

      for (int i = 0; i < count; i++) {
         this.partIds.add(buf.readInt());
      }

      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.modelCode);
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      buf.writeInt(this.partIds.size());

      for (int partId : this.partIds) {
         buf.writeInt(partId);
      }
   }

   public static class Handler implements IMessageHandler<UploadModelStringPacket, IMessage> {
      public IMessage onMessage(UploadModelStringPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            System.out.println("[goonercraft-pack] UploadModelString recv girl=" + packet.girlUUID
               + " partIds=" + packet.partIds + " modelCode='" + packet.modelCode + "'");
            PortSide.runOnServer(() -> {
               BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(packet.girlUUID);
               if (girl == null) {
                  System.out.println("[goonercraft-pack] girl NOT FOUND on server: " + packet.girlUUID);
                  return;
               }
               System.out.println("[goonercraft-pack] girl found: " + girl.getClass().getSimpleName()
                  + " dnaBefore='" + girl.getCustomPartListCode() + "'");

               if (packet.partIds.size() > 0) {
                  boolean valid = this.isValidModelCode(girl, packet.partIds);
                  System.out.println("[goonercraft-pack] validation=" + valid + " (currentIds=" + girl.getCustomPartIdList() + ", sent=" + packet.partIds + ")");
                  if (valid) {
                     girl.setCustomPartList(packet.partIds);
                     System.out.println("[goonercraft-pack] DNA after setCustomPartList='" + girl.getCustomPartListCode() + "'");
                  }
               }

               girl.setCustomModelCode(packet.modelCode);
            });
            return null;
         } else {
            System.out.println("received an invalid message @UploadModelString :(");
            return null;
         }
      }

      /**
    * True if every part id in {@code partIds} is strictly smaller than the
    * corresponding current id of the girl. SERVER-side validation for the custom
    * part list; a mismatched list size is invalid.
    */
   boolean isValidModelCode(BaseGirlEntity girl, List<Integer> partIds) {
         ArrayList currentIds = girl.getCustomPartIdList();

         try {
            for (int i = 0; i < currentIds.size(); i++) {
               if ((Integer)currentIds.get(i) <= (Integer)partIds.get(i)) {
                  return false;
               }
            }

            return true;
         } catch (IndexOutOfBoundsException exception) {
            return false;
         }
      }

   }
}
