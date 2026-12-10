package com.goonercraft.networking;

import com.goonercraft.client.network.SendBlocksPacketClient;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.client.renderer.StructureMarkerRenderer;
import io.netty.buffer.ByteBuf;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * <b>Role.</b> Tribe-block marker sync between the dragon-staff UI and the
 * server's {@link KoboldManager} state.
 * <p>
 * SERVER->CLIENT (usual direction): {@code isBreaking=true} adds the blocks to
 * {@link StructureMarkerRenderer#renderMarkers(HashSet)} (red/green/blue
 * highlight), {@code isBreaking=false} removes them ({@code setMarkers}). Used by
 * {@link FallTreePacket}, {@link MinePacket}, {@link CancelTaskPacket} and on
 * login ({@code PlayerIds}).
 * <p>
 * CLIENT->SERVER (dragon-staff clicks on a marked bed/chest): the SERVER-side
 * handler (scheduled on the main thread) resolves double-blocks (bed halves,
 * double chests) via {@link WorldUtils#getStatePos} and adds/removes them from
 * the tribe's bed/chest sets, echoing the resolved pair back to the client so
 * the markers match.
 * <p>
 * <b>Pitfall.</b> A single-block payload is the only accepted CLIENT->SERVER
 * form; multi-block payloads are ignored server-side (they are only valid as
 * SERVER->CLIENT echo batches).
 */
public class SendBlocksPacket implements IMessage {
   boolean isValid = false;
   public HashSet<BlockPos> blockPositions = new HashSet<>();
   public boolean isBreaking;

   public SendBlocksPacket() {
   }

   public SendBlocksPacket(HashSet<BlockPos> blockPositions, boolean isBreaking) {
      this.blockPositions = blockPositions;
      this.isBreaking = isBreaking;
   }

   public SendBlocksPacket(BlockPos blockPos, boolean isBreaking) {
      this.blockPositions.add(blockPos);
      this.isBreaking = isBreaking;
   }

   public void fromBytes(ByteBuf buf) {
      this.isBreaking = buf.readBoolean();
      int count = buf.readInt();

      for (int i = 0; i < count; i++) {
         this.blockPositions.add(new BlockPos(buf.readInt(), buf.readInt(), buf.readInt()));
      }

      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      buf.writeBoolean(this.isBreaking);
      buf.writeInt(this.blockPositions.size());

      for (BlockPos pos : this.blockPositions) {
         buf.writeInt(pos.getX());
         buf.writeInt(pos.getY());
         buf.writeInt(pos.getZ());
      }
   }

   public static class Handler implements IMessageHandler<SendBlocksPacket, IMessage> {
      public IMessage onMessage(SendBlocksPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid Message @SendBlocks :(");
            return null;
         }

         if (ctx.side.isClient()) {
            SendBlocksPacketClient.handle(packet);
            return null;
         } else {
            PortSide.runOnServer(
                  () -> {
                     UUID playerUuid = ctx.getServerHandler().player.getUUID();
                     UUID tribeUuid = KoboldManager.getTribeUUID(playerUuid);
                     if (tribeUuid != null) {
                        if (packet.blockPositions.size() == 1) {
                           Level world = ctx.getServerHandler().player.level();

                           for (BlockPos pos : packet.blockPositions) {
                              BlockState state = world.getBlockState(pos);
                              BlockPos pairedPos = null;
                              if (state.getBlock() instanceof BedBlock) {
                                 pairedPos = WorldUtils.getStatePos(pos, state);
                              }

                              if (state.getBlock() instanceof ChestBlock) {
                                 // 1.12 compared BlockChest.chestType (normal vs trapped); in 26.3 each chest kind is its own block
                                 Block chestType = state.getBlock();
                                 if (world.getBlockState(pos.north()).getBlock() instanceof ChestBlock
                                    && chestType.equals(world.getBlockState(pos.north()).getBlock())) {
                                    pairedPos = pos.north();
                                 }

                                 if (world.getBlockState(pos.east()).getBlock() instanceof ChestBlock
                                    && chestType.equals(world.getBlockState(pos.east()).getBlock())) {
                                    pairedPos = pos.east();
                                 }

                                 if (world.getBlockState(pos.south()).getBlock() instanceof ChestBlock
                                    && chestType.equals(world.getBlockState(pos.south()).getBlock())) {
                                    pairedPos = pos.south();
                                 }

                                 if (world.getBlockState(pos.west()).getBlock() instanceof ChestBlock
                                    && chestType.equals(world.getBlockState(pos.west()).getBlock())) {
                                    pairedPos = pos.west();
                                 }
                              }

                              if (pairedPos == null && state.getBlock() instanceof BedBlock) {
                                 return;
                              }

                              if (packet.isBreaking) {
                                 if (state.getBlock() instanceof BedBlock) {
                                    KoboldManager.addTribeBed(tribeUuid, pos);
                                    KoboldManager.addTribeBed(tribeUuid, pairedPos);
                                 } else {
                                    KoboldManager.addTribeChest(tribeUuid, pos);
                                    KoboldManager.addTribeChest(tribeUuid, pairedPos);
                                 }
                              } else if (state.getBlock() instanceof BedBlock) {
                                 // jar-verified pairing: beds are added via addTribeBed,
                                 // so removal must use removeTribeBed (was removeTribeChest)
                                 KoboldManager.removeTribeBed(tribeUuid, pos);
                                 KoboldManager.removeTribeBed(tribeUuid, pairedPos);
                              } else {
                                 KoboldManager.removeMiningTargetsFor(tribeUuid, pos);
                                 KoboldManager.removeMiningTargetsFor(tribeUuid, pairedPos);
                              }

                              HashSet blocks = new HashSet();
                              blocks.add(pos);
                              if (pairedPos != null) {
                                 blocks.add(pairedPos);
                              }

                              PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, packet.isBreaking), ctx.getServerHandler().player);
                           }
                        }
                     }
                  }
               );
            return null;
         }
      }
   }
}
