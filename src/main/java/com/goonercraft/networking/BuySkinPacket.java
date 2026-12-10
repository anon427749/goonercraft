package com.goonercraft.networking;

import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.Side;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.VillagerWomanEntity;
import com.goonercraft.reskin.SkinShop;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/// CLIENT -> SERVER: the player buys a skin from a villager woman's trade panel. The server checks the woman (a
/// villager woman within 8 blocks), works out the price itself ([SkinShop#price]: the tier, halved while her
/// after-service discount runs), takes the emeralds from any stacks and puts the skin in the player's wardrobe. The packs live in the player's own folder, so
/// the pack id and its tier come from their client.
public class BuySkinPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   String pack;
   String fits;
   int tier;

   public BuySkinPacket() {
      this.isValid = false;
   }

   public BuySkinPacket(UUID girlUUID, String pack, String fits, int tier) {
      this.girlUUID = girlUUID;
      this.pack = pack;
      this.fits = fits;
      this.tier = tier;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.pack = ByteBufUtils.readUTF8String(buf);
      this.fits = ByteBufUtils.readUTF8String(buf);
      this.tier = buf.readInt();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.pack);
      ByteBufUtils.writeUTF8String(buf, this.fits);
      buf.writeInt(this.tier);
   }

   /// Takes `count` emeralds from any of the player's stacks; false (nothing taken) if they have fewer.
   static boolean pay(ServerPlayer player, int count) {
      Inventory inventory = player.getInventory();
      if (player.getAbilities().instabuild) {
         return true;
      }

      if (inventory.countItem(Items.EMERALD) < count) {
         return false;
      }

      int left = count;
      for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
         ItemStack stack = inventory.getItem(i);
         if (stack.is(Items.EMERALD)) {
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
         }
      }

      return true;
   }

   public static class Handler implements IMessageHandler<BuySkinPacket, IMessage> {
      public IMessage onMessage(BuySkinPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               ServerPlayer player = ctx.getServerHandler().player;
               BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(packet.girlUUID);
               if (!(girl instanceof VillagerWomanEntity woman) || woman.distanceTo(player) > 8.0F || packet.pack.isEmpty()) {
                  return;
               }

               String id = com.goonercraft.reskin.GirlSkins.unlockId(packet.fits, packet.pack);
               if (com.goonercraft.progress.PlayerProgress.of(player).isUnlocked(id)) {
                  player.sendOverlayMessage(Component.translatable("goonercraft.skin.already"));
                  return;
               }

               int price = SkinShop.price(packet.tier, woman.skinDiscount());
               if (!pay(player, price)) {
                  player.sendSystemMessage(Component.translatable("goonercraft.skin.too_poor", price));
                  return;
               }

               // No item: the skin goes straight into the player's wardrobe, worn through a bonded girl's Skins tab.
               com.goonercraft.progress.PlayerProgress.update(player, progress -> progress.unlock(id));

               player.level().playSound(null, woman.getX(), woman.getY(), woman.getZ(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1.0F, 1.3F);
               player.sendSystemMessage(Component.translatable("goonercraft.skin.bought", com.goonercraft.reskin.SkinShop.displayName(packet.pack), price));
            });
         } else {
            System.out.println("received an invalid message @BuySkin :(");
         }

         return null;
      }
   }
}
