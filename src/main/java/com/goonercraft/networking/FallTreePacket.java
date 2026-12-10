package com.goonercraft.networking;

import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.KoboldTask;
import io.netty.buffer.ByteBuf;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.world.level.Level;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER request to fell a tree with the tribe. Sent from the
 * dragon-staff UI when the player marks a log ("cut tree").
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Validates the tribe
 * bed requirement (members may not exceed {@code beds/2}); if it holds, walks
 * down the log with {@link #findGroundPos(World, BlockPos)} to the ground block,
 * computes the connected log blocks via
 * {@link KoboldTask#findConnectedBlocks(World, BlockPos, UUID)} (which also
 * creates the {@code FALL_TREE} task) and echoes the blocks back to the client as
 * a {@link SendBlocksPacket} for marker highlighting.
 */
public class FallTreePacket implements IMessage {
   Boolean isValid = false;
   BlockPos treePos;

   public FallTreePacket() {
   }

   public FallTreePacket(BlockPos treePos) {
      this.treePos = treePos;
   }

   public void fromBytes(ByteBuf buf) {
      this.treePos = new BlockPos(buf.readInt(), buf.readInt(), buf.readInt());
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeInt(this.treePos.getX());
      buf.writeInt(this.treePos.getY());
      buf.writeInt(this.treePos.getZ());
   }

   public static class Handler implements IMessageHandler<FallTreePacket, IMessage> {
      public IMessage onMessage(FallTreePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side.equals(Side.SERVER)) {
            PortSide.runOnServer(
                  () -> {
                     ServerPlayer player = ctx.getServerHandler().player;
                     UUID tribeUuid = KoboldManager.getTribeUUID(player.getUUID());
                     if (tribeUuid == null) {
                        System.out.println("not tribe for player");
                     } else {
                        int memberCount = KoboldManager.getTribeMemberCount(tribeUuid);
                        int bedCount = (int)Math.floor(KoboldManager.getTribeBeds(tribeUuid).size() / 2.0);
                        if (memberCount > bedCount) {
                           player.sendSystemMessage(
                              Component.literal(
                                 String.format(
                                    "Ur Tribe will only work for you, if %severyone%s of them has a %sbed",
                                    ChatFormatting.RED,
                                    ChatFormatting.WHITE,
                                    ChatFormatting.RED
                                 )
                              )
                           );
                           player.sendSystemMessage(Component.literal(String.format("%s%d/%d Beds", ChatFormatting.YELLOW, bedCount, memberCount)));
                        } else {
                           Level world = player.level();
                           BlockPos groundPos = this.findGroundPos(world, packet.treePos);
                           HashSet blocks = KoboldTask.findConnectedBlocks(world, groundPos, tribeUuid);
                           PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, true), ctx.getServerHandler().player);
                        }
                     }
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid Message @FallTree :(");
            return null;
         }
      }

      /**
    * Recursively follows {@link BlockLog} blocks downwards (including diagonals)
    * to find the lowest ground block of the tree. SERVER-side helper; recursion
    * terminates because the tree has finite height.
    *
    * @return the {@link BlockPos} just above the first non-log block
    */
   BlockPos findGroundPos(Level world, BlockPos pos) {
         if (world.getBlockState(pos.offset(0, -1, 0)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(0, -1, 0));
         } else if (world.getBlockState(pos.offset(1, -1, 0)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(1, -1, 0));
         } else if (world.getBlockState(pos.offset(-1, -1, 0)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(-1, -1, 0));
         } else if (world.getBlockState(pos.offset(0, -1, 1)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(0, -1, 1));
         } else if (world.getBlockState(pos.offset(0, -1, -1)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(0, -1, -1));
         } else if (world.getBlockState(pos.offset(-1, -1, -1)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(-1, -1, -1));
         } else if (world.getBlockState(pos.offset(1, -1, 1)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(1, -1, 1));
         } else if (world.getBlockState(pos.offset(-1, -1, 1)).is(BlockTags.LOGS)) {
            return this.findGroundPos(world, pos.offset(-1, -1, 1));
         } else {
            return world.getBlockState(pos.offset(1, -1, -1)).is(BlockTags.LOGS)
               ? this.findGroundPos(world, pos.offset(1, -1, -1))
               : pos;
         }
      }

   }
}
