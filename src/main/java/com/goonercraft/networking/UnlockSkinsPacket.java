package com.goonercraft.networking;

import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/// CLIENT -> SERVER, the `/skins` test command ([com.goonercraft.client.SkinCommands]): unlocks these skins for the
/// player (`skin:<girls>:<pack>` ids, [com.goonercraft.reskin.GirlSkins#unlockId]: the packs are in his own reskin
/// folder, which only his client can list), or with `clear` locks every skin of his again. Operators and creative
/// players only.
public class UnlockSkinsPacket implements IMessage {
   static final int MAX = 2000;
   boolean isValid;
   boolean clear;
   final List<String> ids = new ArrayList<>();

   public UnlockSkinsPacket() {
      this.isValid = false;
   }

   public UnlockSkinsPacket(boolean clear, List<String> ids) {
      this.clear = clear;
      this.ids.addAll(ids.subList(0, Math.min(MAX, ids.size())));
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.clear = buf.readBoolean();
      int n = Math.min(MAX, ByteBufUtils.readVarInt(buf, 5));
      for (int i = 0; i < n; i++) {
         this.ids.add(ByteBufUtils.readUTF8String(buf));
      }

      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeBoolean(this.clear);
      ByteBufUtils.writeVarInt(buf, this.ids.size(), 5);
      for (String id : this.ids) {
         ByteBufUtils.writeUTF8String(buf, id);
      }
   }

   public static class Handler implements IMessageHandler<UnlockSkinsPacket, IMessage> {
      public IMessage onMessage(UnlockSkinsPacket packet, MessageContext ctx) {
         if (!packet.isValid || ctx.side != Side.SERVER) {
            return null;
         }

         PortSide.runOnServer(() -> {
            ServerPlayer player = ctx.getServerHandler().player;
            if (!player.isCreative() && !player.permissions().hasPermission(new net.minecraft.server.permissions.Permission.HasCommandLevel(net.minecraft.server.permissions.PermissionLevel.byId(2)))) {
               player.sendSystemMessage(Component.translatable("goonercraft.skins.denied"));
               return;
            }

            if (packet.clear) {
               com.goonercraft.progress.PlayerProgress.update(player, progress -> progress.lock(id -> id.startsWith("skin:")));
               player.sendSystemMessage(Component.translatable("goonercraft.skins.cleared"));
               return;
            }

            int count = 0;
            for (String id : packet.ids) {
               if (id.startsWith("skin:") && id.length() < 300) {
                  com.goonercraft.progress.PlayerProgress.update(player, progress -> progress.unlock(id));
                  count++;
               }
            }

            player.sendSystemMessage(Component.translatable("goonercraft.skins.unlocked", count));
         });
         return null;
      }
   }
}
