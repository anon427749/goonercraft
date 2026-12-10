package com.goonercraft.networking;

import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.KoboldTask;
import io.netty.buffer.ByteBuf;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.world.level.Level;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> CLIENT->SERVER "mine this area" command from the dragon-staff UI.
 * Sent when the player selects a block and a facing; the tribe kobolds dig a
 * 30-block corridor through it.
 * <p>
 * <b>Handler.</b> SERVER-side, scheduled on the main thread. Validates the bed
 * requirement (see {@link FallTreePacket}); computes the 30x3 tunnel blocks with
 * {@link #getMineableBlocks(BlockPos, EnumFacing)}, rejects the request if any of
 * them is unbreakable (bedrock), then registers a {@code MINE} {@link KoboldTask}
 * and echoes the target blocks to the client as a
 * {@link SendBlocksPacket} (markers).
 */
public class MinePacket implements IMessage {
   boolean isValid = false;
   BlockPos targetPos;
   Direction facing;

   public MinePacket() {
   }

   public MinePacket(BlockPos targetPos, Direction facing) {
      this.targetPos = targetPos;
      this.facing = facing;
   }

   public void fromBytes(ByteBuf buf) {
      this.targetPos = new BlockPos(buf.readInt(), buf.readInt(), buf.readInt());
      this.facing = Direction.byName(ByteBufUtils.readUTF8String(buf));
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeInt(this.targetPos.getX());
      buf.writeInt(this.targetPos.getY());
      buf.writeInt(this.targetPos.getZ());
      ByteBufUtils.writeUTF8String(buf, this.facing.getName());
   }

   public static class Handler implements IMessageHandler<MinePacket, IMessage> {
      public IMessage onMessage(MinePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side.equals(Side.SERVER)) {
            PortSide.runOnServer(
                  () -> {
                     ServerPlayer player = ctx.getServerHandler().player;
                     UUID tribeUuid = KoboldManager.getTribeUUID(player.getUUID());
                     if (tribeUuid != null) {
                        int memberCount = KoboldManager.getTribeMemberCount(tribeUuid);
                        int bedCount = (int)Math.floor(KoboldManager.getTribeBeds(tribeUuid).size() / 2.0);
                        if (memberCount > bedCount) {
                           player.sendSystemMessage(
                              Component.literal(
                                 String.format(
                                    "sUr Tribe will only work for you, if %severyone%s of them has a %sbed",
                                    ChatFormatting.RED,
                                    ChatFormatting.WHITE,
                                    ChatFormatting.RED
                                 )
                              )
                           );
                           player.sendSystemMessage(Component.literal(String.format("%s%d/%d Beds", ChatFormatting.YELLOW, bedCount, memberCount)));
                        } else {
                           HashSet blocks = this.getMineableBlocks(packet.targetPos, packet.facing);
                           Level world = ctx.getServerHandler().player.level();

                           for (BlockPos pos : (java.util.Collection<BlockPos>) (blocks) ) {
                              BlockState state = world.getBlockState(pos);
                              if (state.getDestroySpeed(world, pos) < 0.0F) {
                                 player.sendOverlayMessage(Component.literal("This area contains Bedrock and cannot be mined"));
                                 return;
                              }
                           }

                           KoboldTask task = new KoboldTask(packet.targetPos, KoboldTask.TaskType.MINE, blocks, packet.facing);
                           KoboldManager.addTask(tribeUuid, task);
                           PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, true), ctx.getServerHandler().player);
                        }
                     }
                  }
               );
            return null;
         } else {
            System.out.println("received an invalid Message @Mine :(");
            return null;
         }
      }

      /**
    * Computes the 3-block-high, 30-block-long tunnel cross-section starting at
    * {@code startPos} extending along {@code facing}. SERVER-side helper for the mine
    * command.
    *
    * @return all {@link BlockPos} that the kobolds will have to break
    */
   HashSet<BlockPos> getMineableBlocks(BlockPos startPos, Direction facing) {
         HashSet positions = new HashSet();
         BlockPos pos = startPos;

         for (int i = 0; i < 30; i++) {
            positions.add(pos.subtract(this.getNextBlock(facing)));
            positions.add(pos.subtract(this.getNextBlock(facing)).above());
            positions.add(pos.subtract(this.getNextBlock(facing)).above().above());
            positions.add(pos);
            positions.add(pos.above());
            positions.add(pos.above().above());
            positions.add(pos.offset(this.getNextBlock(facing)));
            positions.add(pos.offset(this.getNextBlock(facing)).above());
            positions.add(pos.offset(this.getNextBlock(facing)).above().above());
            pos = pos.offset(facing.getUnitVec3i());
         }

         return positions;
      }

      /**
    * Lateral offset of the tunnel cross-section: the vector perpendicular to the
    * facing direction (rotated 90 degrees in the horizontal plane).
    */
   BlockPos getNextBlock(Direction facing) {
         Vec3i dirVec = facing.getUnitVec3i();
         return new BlockPos(dirVec.getZ(), dirVec.getY(), -dirVec.getX());
      }

   }
}
