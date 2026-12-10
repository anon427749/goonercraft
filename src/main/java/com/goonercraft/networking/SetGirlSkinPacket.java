package com.goonercraft.networking;

import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.reskin.GirlSkins;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/// CLIENT -> SERVER: the player tells their bonded girl which skin to wear ("" = her own look), from her skin picker
/// ([com.goonercraft.client.gui.SkinPickerScreen]). The server checks that she is theirs and near, and that
/// the player has unlocked that skin for her type ([GirlSkins]); then it is stored on her ([BaseGirlEntity#SKIN]).
public class SetGirlSkinPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   String pack;

   public SetGirlSkinPacket() {
      this.isValid = false;
   }

   public SetGirlSkinPacket(UUID girlUUID, String pack) {
      this.girlUUID = girlUUID;
      this.pack = pack;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.pack = ByteBufUtils.readUTF8String(buf);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.pack);
   }

   public static class Handler implements IMessageHandler<SetGirlSkinPacket, IMessage> {
      public IMessage onMessage(SetGirlSkinPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               ServerPlayer player = ctx.getServerHandler().player;
               BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(packet.girlUUID);
               if (girl == null || girl.distanceTo(player) > 16.0F) {
                  return;
               }

               // the girl wand (creative): any pack on any girl; else whoever may open her equipment (the Skins button
               // sits there), her master or the player she bonds with (com.goonercraft.entity.BondLock), only skins he owns
               boolean wand = player.isCreative() && (player.getMainHandItem().getItem() == com.goonercraft.item.NpcEditorWandItem.EDITOR_WAND
                  || player.getOffhandItem().getItem() == com.goonercraft.item.NpcEditorWandItem.EDITOR_WAND);
               if (!wand && !player.getUUID().equals(girl.getMasterUUID()) && !player.getUUID().equals(com.goonercraft.entity.BondLock.with(girl))
                     && !(com.goonercraft.entity.BondLock.with(girl) == null && com.goonercraft.progress.Bond.allows(player, girl, "action.names.equipment"))) {
                  return;
               }

               if (!wand && !packet.pack.isEmpty() && GirlSkins.fitting(player, girl).stream().noneMatch(skin -> skin.pack().equals(packet.pack))) {
                  return;
               }

               girl.getEntityData().set(BaseGirlEntity.SKIN, packet.pack);
            });
         } else {
            System.out.println("received an invalid message @SetGirlSkin :(");
         }

         return null;
      }
   }
}
