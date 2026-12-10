package com.goonercraft.networking;

import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * SERVER-bound packet: updates a girl's equipment/held items (used by the
 * girl inventory screens). See GirlInventoryContainer* for the UI side.
 */
public class UpdateEquipmentPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   CompoundTag equipmentNbt;

   public UpdateEquipmentPacket() {
   }

   public UpdateEquipmentPacket(UUID girlUUID, CompoundTag equipmentNbt) {
      this.girlUUID = girlUUID;
      this.equipmentNbt = equipmentNbt;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.equipmentNbt = ByteBufUtils.readTag(buf);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeTag(buf, this.equipmentNbt);
   }

   public static class Handler implements IMessageHandler<UpdateEquipmentPacket, IMessage> {
      public IMessage onMessage(UpdateEquipmentPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid message @UpdateEquipment :(");
            return null;
         } else {
            PortSide.runOnServer(() -> {
               for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
                  if (girl instanceof com.goonercraft.entity.Companion companion) {
                     companion.inventory().deserializeNBT(packet.equipmentNbt);
                  }
               }
            });
            return null;
         }
      }

   }
}
