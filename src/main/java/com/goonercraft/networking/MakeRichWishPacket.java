package com.goonercraft.networking;

import com.goonercraft.util.Reference;
import io.netty.buffer.ByteBuf;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER wish item from the Allies lamp's third use —
 * spawns diamonds, emeralds and gold ingots at the requested position.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Spawns three
 * {@link EntityItem}s (1-2 of each, via {@link Reference#RANDOM}) at
 * {@code wishPos} in the sender's world. Trusted client input — the position is
 * whatever the client sent; the handler does not re-validate distance or
 * ownership.
 */
public class MakeRichWishPacket implements IMessage {
   boolean isValid;
   Vec3 wishPos;

   public MakeRichWishPacket() {
   }

   public MakeRichWishPacket(Vec3 wishPos) {
      this.wishPos = wishPos;
   }

   public void fromBytes(ByteBuf buf) {
      this.wishPos = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeDouble(this.wishPos.x);
      buf.writeDouble(this.wishPos.y);
      buf.writeDouble(this.wishPos.z);
   }

   public static class Handler implements IMessageHandler<MakeRichWishPacket, IMessage> {
      public IMessage onMessage(MakeRichWishPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(
                  () -> {
                     Level world = ctx.getServerHandler().player.level();
                     ItemEntity diamondItem = new ItemEntity(
                        world,
                        packet.wishPos.x,
                        packet.wishPos.y,
                        packet.wishPos.z,
                        new ItemStack(Items.DIAMOND, Reference.RANDOM.nextInt(2) + 1)
                     );
                     ItemEntity goldItem = new ItemEntity(
                        world,
                        packet.wishPos.x,
                        packet.wishPos.y,
                        packet.wishPos.z,
                        new ItemStack(Items.EMERALD, Reference.RANDOM.nextInt(2) + 1)
                     );
                     ItemEntity emeraldItem = new ItemEntity(
                        world,
                        packet.wishPos.x,
                        packet.wishPos.y,
                        packet.wishPos.z,
                        new ItemStack(Items.GOLD_INGOT, Reference.RANDOM.nextInt(2) + 1)
                     );
                     world.addFreshEntity(diamondItem);
                     world.addFreshEntity(goldItem);
                     world.addFreshEntity(emeraldItem);
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid message @MakeRichWish :(");
            return null;
         }
      }

   }
}
