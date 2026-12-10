package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.LunaEntity;
import com.goonercraft.item.LunaRodItem;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER request to make the cat-girl Luna cast her fishing
 * rod. Sent from the interaction menu ("go fishing") after the player hands her a
 * {@link LunaRodItem}.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Finds the
 * {@link LunaEntity} by UUID and calls
 * {@link LunaRodItem#castFishingRod(World, LunaEntity, EnumHand)} with the rod
 * she is holding — spawning the {@code LunaHookEntity} bobber (SERVER side; the
 * entity spawn itself syncs to clients).
 */
public class CatActivateFishingPacket implements IMessage {
   boolean isValid = false;
   UUID catUUID;

   public CatActivateFishingPacket() {
   }

   public CatActivateFishingPacket(UUID catUUID) {
      this.catUUID = catUUID;
   }

   public void fromBytes(ByteBuf buf) {
      this.catUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.catUUID.toString());
   }

   public static class Handler implements IMessageHandler<CatActivateFishingPacket, IMessage> {
      public IMessage onMessage(CatActivateFishingPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.catUUID)) {
                  if (!girl.level().isClientSide() && girl instanceof LunaEntity) {
                     LunaEntity luna = (LunaEntity)girl;
                     ItemStack stack = luna.fishingRod;
                     LunaRodItem rodItem = (LunaRodItem)stack.getItem();
                     rodItem.castFishingRod(ctx.getServerHandler().player.level(), luna, InteractionHand.MAIN_HAND);
                  }
               }
            });
            return null;
         } else {
            System.out.println("received an invalid message @CatActivateFishing :(");
            return null;
         }
      }

   }
}
