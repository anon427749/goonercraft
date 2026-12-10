package com.goonercraft.entity;

import static com.goonercraft.entity.KoboldEntity.*;
import com.goonercraft.Main;
import com.goonercraft.compat.TargetPoint;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.ResetControllerPacket;
import com.goonercraft.networking.SendBlocksPacket;
import com.goonercraft.networking.SpawnParticlePacket;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.KoboldTask;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/// A kobold doing her tribe's tasks (server): walking to a task, mining and chopping (connected logs, task blocks in
/// order), the items she picks up and stores in the tribe chest, and the inventory checks behind it. `self` is the
/// kobold.
final class KoboldWork {
   private KoboldWork() {
   }

   @Nullable
   static BlockPos findTaskBlock(KoboldEntity self, List<BlockPos> blocks, int index, Direction facing, BlockPos targetPos) {
      if (blocks.isEmpty()) {
         return null;
      }

      ArrayList extraBlocks = new ArrayList();
      ArrayList sideBlocks = new ArrayList();
      ArrayList rowBlocks = new ArrayList();
      int dir = facing != Direction.SOUTH && facing != Direction.WEST ? 1 : -1;
      if (facing.getAxis() == Direction.Axis.Z) {
         BlockPos rowAnchor = new BlockPos(targetPos.getX(), targetPos.getY(), ((BlockPos)blocks.get(0)).getZ());
         rowBlocks.add(rowAnchor);
         rowBlocks.add(rowAnchor.above());
         rowBlocks.add(rowAnchor.above().above());
         rowBlocks.add(rowAnchor.west());
         rowBlocks.add(rowAnchor.west().above());
         rowBlocks.add(rowAnchor.west().above().above());
         rowBlocks.add(rowAnchor.east());
         rowBlocks.add(rowAnchor.east().above());
         rowBlocks.add(rowAnchor.east().above().above());
         if (index == 0) {
            for (BlockPos rowPos : (java.util.Collection<BlockPos>) (rowBlocks) ) {
               sideBlocks.add(rowPos.east(2));
               sideBlocks.add(rowPos.east(-2));
            }

            for (BlockPos blockPos : blocks) {
               if (!sideBlocks.contains(blockPos)) {
                  extraBlocks.add(blockPos);
               }
            }
         } else {
            for (BlockPos rowPos : (java.util.Collection<BlockPos>) (rowBlocks) ) {
               sideBlocks.add(rowPos.east(dir * 2 * index));
            }

            for (BlockPos sidePos : (java.util.Collection<BlockPos>) (sideBlocks) ) {
               if (blocks.contains(sidePos)) {
                  extraBlocks.add(sidePos);
               }
            }
         }
      }

      if (facing.getAxis() == Direction.Axis.X) {
         BlockPos colAnchor = new BlockPos(((BlockPos)blocks.get(0)).getX(), targetPos.getY(), targetPos.getZ());
         rowBlocks.add(colAnchor);
         rowBlocks.add(colAnchor.above());
         rowBlocks.add(colAnchor.above().above());
         rowBlocks.add(colAnchor.north());
         rowBlocks.add(colAnchor.north().above());
         rowBlocks.add(colAnchor.north().above().above());
         rowBlocks.add(colAnchor.south());
         rowBlocks.add(colAnchor.south().above());
         rowBlocks.add(colAnchor.south().above().above());
         if (index == 0) {
            for (BlockPos colPos : (java.util.Collection<BlockPos>) (rowBlocks) ) {
               sideBlocks.add(colPos.south(2));
               sideBlocks.add(colPos.south(-2));
            }

            for (BlockPos blockPos : blocks) {
               if (!sideBlocks.contains(blockPos)) {
                  extraBlocks.add(blockPos);
               }
            }
         } else {
            for (BlockPos colPos : (java.util.Collection<BlockPos>) (rowBlocks) ) {
               sideBlocks.add(colPos.south(dir * 2 * index));
            }

            for (BlockPos sidePos : (java.util.Collection<BlockPos>) (sideBlocks) ) {
               if (blocks.contains(sidePos)) {
                  extraBlocks.add(sidePos);
               }
            }
         }
      }

      return extraBlocks.isEmpty() ? null : (BlockPos)extraBlocks.get(self.getRNG().nextInt(extraBlocks.size()));
   }

   static BlockPos executeMiningTask(KoboldEntity self, KoboldTask task, UUID tribeId) {
      HashSet miningTargets = task.getMiningTargets();
      Direction facing = task.getFacing();
      ArrayList row = new ArrayList();
      Integer maxZ = null;
      if (miningTargets.isEmpty()) {
         return null;
      }

      for (BlockPos target : (java.util.Collection<BlockPos>) (miningTargets) ) {
         switch (facing) {
            case NORTH:
               if (maxZ == null || target.getZ() >= maxZ) {
                  maxZ = target.getZ();
                  row.add(target);
               }
               break;
            case SOUTH:
               if (maxZ == null || target.getZ() <= maxZ) {
                  maxZ = target.getZ();
                  row.add(target);
               }
               break;
            case EAST:
               if (maxZ == null || target.getX() <= maxZ) {
                  maxZ = target.getX();
                  row.add(target);
               }
               break;
            case WEST:
               if (maxZ == null || target.getX() >= maxZ) {
                  maxZ = target.getX();
                  row.add(target);
               }
         }
      }

      ArrayList column = new ArrayList();

      for (BlockPos pos : (java.util.Collection<BlockPos>) (row) ) {
         if ((facing == Direction.NORTH || facing == Direction.SOUTH) && pos.getZ() == maxZ) {
            column.add(pos);
         }

         if ((facing == Direction.EAST || facing == Direction.WEST) && pos.getX() == maxZ) {
            column.add(pos);
         }
      }

      if (column.isEmpty()) {
         return null;
      }

      ArrayList positions = new ArrayList();
      Direction taskFacing = task.getFacing();
      BlockPos targetPos = task.getTargetPos();
      BlockPos minePos;
      if (taskFacing.getAxis() == Direction.Axis.Z) {
         minePos = new BlockPos(targetPos.getX(), targetPos.getY(), ((BlockPos)column.get(0)).getZ());
         if (taskFacing == Direction.NORTH) {
            minePos = minePos.north();
         } else {
            minePos = minePos.south();
         }

         positions.add(minePos.below());
         positions.add(minePos.below().east());
         positions.add(minePos.below().west());
         positions.add(minePos);
         positions.add(minePos.above());
         positions.add(minePos.above().above());
         positions.add(minePos.above().above().above());
         positions.add(minePos.west());
         positions.add(minePos.west().above());
         positions.add(minePos.west().above().above());
         positions.add(minePos.west().above().above().above());
         positions.add(minePos.west().west());
         positions.add(minePos.west().west().above());
         positions.add(minePos.west().west().above().above());
         positions.add(minePos.east());
         positions.add(minePos.east().above());
         positions.add(minePos.east().above().above());
         positions.add(minePos.east().above().above().above());
         positions.add(minePos.east().east());
         positions.add(minePos.east().east().above());
         positions.add(minePos.east().east().above().above());
      } else {
         minePos = new BlockPos(((BlockPos)column.get(0)).getX(), targetPos.getY(), targetPos.getZ());
         if (taskFacing == Direction.EAST) {
            minePos = minePos.east();
         } else {
            minePos = minePos.west();
         }

         positions.add(minePos.below());
         positions.add(minePos.below().north());
         positions.add(minePos.below().south());
         positions.add(minePos);
         positions.add(minePos.above());
         positions.add(minePos.above().above());
         positions.add(minePos.above().above().above());
         positions.add(minePos.south());
         positions.add(minePos.south().above());
         positions.add(minePos.south().above().above());
         positions.add(minePos.south().above().above().above());
         positions.add(minePos.south().south());
         positions.add(minePos.south().south().above());
         positions.add(minePos.south().south().above().above());
         positions.add(minePos.north());
         positions.add(minePos.north().above());
         positions.add(minePos.north().above().above());
         positions.add(minePos.north().above().above().above());
         positions.add(minePos.north().north());
         positions.add(minePos.north().north().above());
         positions.add(minePos.north().north().above().above());
      }

      HashSet liquidBlocks = new HashSet();

      for (BlockPos pos : (java.util.Collection<BlockPos>) (positions) ) {
         if (self.world.getBlockState(pos).liquid()) {
            self.world.setBlock(pos, Blocks.COBBLESTONE.defaultBlockState(), 2);
            if (column.contains(pos)) {
               liquidBlocks.add(pos);
            }
         }
      }

      if (!liquidBlocks.isEmpty()) {
         task.addMiningTargets(liquidBlocks);
         Player master = self.getMasterPlayer();
         if (master != null) {
            PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(liquidBlocks, true), (ServerPlayer)master);
         }
      }

      positions.clear();
      positions.add(minePos.below());
      if (taskFacing.getAxis() == Direction.Axis.Z) {
         positions.add(minePos.below().west());
         positions.add(minePos.below().east());
      } else {
         positions.add(minePos.below().north());
         positions.add(minePos.below().south());
      }

      for (BlockPos pos : (java.util.Collection<BlockPos>) (positions) ) {
         if (!self.world.getBlockState(pos).isSolid()) {
            self.world.setBlockAndUpdate(pos, Blocks.COBBLESTONE.defaultBlockState());
         }
      }

      HashSet airBlocks = new HashSet();

      for (BlockPos pos : (java.util.Collection<BlockPos>) (column) ) {
         if (self.world.getBlockState(pos).isAir()) {
            airBlocks.add(pos);
         }
      }

      if (!airBlocks.isEmpty()) {
         column.removeAll(airBlocks);
         task.setMiningTargets(airBlocks);
         UUID tribeUuid = KoboldManager.findTribeIdWith(tribeId);
         if (tribeUuid != null) {
            Player player = self.world.getPlayerByUUID(tribeUuid);
            if (player != null) {
               PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(airBlocks, false), (ServerPlayer)player);
            }
         }
      }

      if (column.isEmpty()) {
         return executeMiningTask(self, task, tribeId);
      }

      BlockPos workerMinePos = null;
      List workers = task.getWorkers();

      for (int i = 0; i < workers.size(); i++) {
         if (((KoboldEntity)workers.get(i)).getId() == self.getId()) {
            if (i == 0) {
               workerMinePos = findTaskBlock(self, column, -1, task.getFacing(), task.getTargetPos());
               if (workerMinePos == null) {
                  workerMinePos = findTaskBlock(self, column, 0, task.getFacing(), task.getTargetPos());
                  if (workerMinePos == null) {
                     workerMinePos = findTaskBlock(self, column, 1, task.getFacing(), task.getTargetPos());
                  }
               }
               break;
            }

            if (i == 1) {
               workerMinePos = findTaskBlock(self, column, 1, task.getFacing(), task.getTargetPos());
               if (workerMinePos == null) {
                  workerMinePos = findTaskBlock(self, column, 0, task.getFacing(), task.getTargetPos());
                  if (workerMinePos == null) {
                     workerMinePos = findTaskBlock(self, column, -1, task.getFacing(), task.getTargetPos());
                  }
               }
               break;
            }

            if (i == 2) {
               workerMinePos = findTaskBlock(self, column, 0, task.getFacing(), task.getTargetPos());
               if (workerMinePos == null) {
                  workerMinePos = findTaskBlock(self, column, 1, task.getFacing(), task.getTargetPos());
                  if (workerMinePos == null) {
                     workerMinePos = findTaskBlock(self, column, -1, task.getFacing(), task.getTargetPos());
                  }
               }
               break;
            }
         }
      }

      return workerMinePos;
   }

   static void handleTaskNavigation(KoboldEntity self, UUID tribeId, KoboldTask task) {
      PathNavigation navigator = self.getNavigator();
      if (self.miningTargetPos != null && task.getMiningTargets().contains(self.miningTargetPos)) {
         BlockState blockState = self.world.getBlockState(self.miningTargetPos);
         if (!canInsertItem(self, portDroppedItem(self, blockState, self.miningTargetPos))) {
            self.inventoryFull = true;
            canStoreInventory(self, tribeId, true);
         } else if (self.getDeltaMovement().x == 0.0
            && self.getDeltaMovement().z == 0.0
            && self.onGround()
            && !(self.getDistance(self.miningTargetPos.getX(), self.miningTargetPos.getY(), self.miningTargetPos.getZ()) > 3.0)
            && ++self.mineStartTicks >= 10) {
            navigator.stop();
            self.mineStartTicks = 0;
            self.setCurrentAction(Action.MINE);
            self.yHeadRot = (float)(
               Math.atan2(self.getZ() - self.miningTargetPos.getZ(), self.getX() - self.miningTargetPos.getX()) * (180.0 / Math.PI) + 90.0
            );
            self.setYRot(self.yHeadRot);
            self.entityDataManager.set(IS_CHOPPING_TREE, false);
         } else {
            BlockPos standPos = self.miningTargetPos.offset(task.getFacing().getOpposite().getUnitVec3i());
            navigator.moveTo(standPos.getX(), standPos.getY(), standPos.getZ(), 0.35F);
         }
      } else {
         self.miningTargetPos = executeMiningTask(self, task, tribeId);
         if (self.miningTargetPos == null) {
            boolean noTargets = task.getMiningTargets().isEmpty();
            HashSet blocks = KoboldManager.removeTaskAndGetBlocks(tribeId, task);
            UUID tribeUuid = KoboldManager.findTribeIdWith(tribeId);
            if (tribeUuid != null) {
               Player player = self.world.getPlayerByUUID(tribeUuid);
               if (player != null) {
                  if (!noTargets) {
                     player.sendSystemMessage(Component.literal(String.format("<%s> %s", self.getDisplayNameText(), com.goonercraft.entity.GirlVoice.pick(self, "Can't dig here, sir. The rock won't let me.", "This rock is too stubborn, sir. Even for me.", "No digging here, sir. I tried. Hmph."))));
                  }

                  PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, false), (ServerPlayer)player);
               }
            }
         } else {
            if (Math.abs(self.getPosition().getY() - task.getTargetPos().getY()) > 3) {
               BlockPos targetPos = task.getTargetPos().offset(task.getFacing().getOpposite().getUnitVec3i());
               self.world.setBlockAndUpdate(targetPos, Blocks.AIR.defaultBlockState());
               syncTribeBlocks(self, targetPos);
            }

            BlockPos standPos = self.miningTargetPos.offset(task.getFacing().getOpposite().getUnitVec3i());
            navigator.moveTo(standPos.getX(), standPos.getY(), standPos.getZ(), 0.35F);
         }
      }
   }

   static void handleTaskState(KoboldEntity self, UUID tribeId, KoboldTask task) {
      if (self.getCurrentAction() != Action.MINE) {
         handleTaskNavigation(self, tribeId, task);
      } else {
         self.taskTimer--;
         self.mineBreakDelay--;
         if (self.mineBreakDelay == 0) {
            BlockState fallingState = self.world.getBlockState(self.miningTargetPos.above());
            if (!(fallingState.getBlock() instanceof FallingBlock)) {
               task.removeMiningTarget(self.miningTargetPos);
               Player master = self.getMasterPlayer();
               if (master != null) {
                  PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(self.miningTargetPos, false), (ServerPlayer)master);
               }
            }

            BlockState blockState = self.world.getBlockState(self.miningTargetPos);
            canExtractItem(self, portDroppedItem(self, blockState, self.miningTargetPos));
            self.world.destroyBlock(self.miningTargetPos, false);
         }

         if (self.taskTimer <= 0) {
            self.taskTimer = 100;
            self.mineBreakDelay = 24;
            self.setCurrentAction(Action.NULL);
         }
      }
   }

   /// Old `new ItemStack(block.getItemDropped(state, rand, 0), 1, block.damageDropped(state))`: one item of the block's
   /// drops (26.3 drops come from loot tables).
   static ItemStack portDroppedItem(KoboldEntity self, BlockState state, BlockPos pos) {
      if (self.world instanceof ServerLevel level) {
         List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos));
         if (!drops.isEmpty()) {
            return drops.get(0).copyWithCount(1);
         }
      }

      return ItemStack.EMPTY;
   }

   static void syncTribeBlocks(KoboldEntity self, BlockPos pos) {
      PacketHandler.networkWrapper
         .sendToAllTracking(
            new SpawnParticlePacket(self.getGirlId(), "portal", 30),
            new TargetPoint(self.world, self.getX(), self.getY(), self.getZ(), 30.0)
         );
      self.setPosition(0.5F + pos.getX(), pos.getY(), 0.5F + pos.getZ());
      PacketHandler.networkWrapper
         .sendToAllTracking(
            new SpawnParticlePacket(self.getGirlId(), "portal", 30),
            new TargetPoint(self.world, self.getX(), self.getY(), self.getZ(), 30.0)
         );
   }

   /// [BaseGirlEntity#findBlocksInRadius] searching for log blocks (1.12 passed BlockLog.class; no biome filter).
   static List<BlockPos> portFindLogs(KoboldEntity self, BlockPos center, int maxRadius, int height) {
      int radius = 1;
      byte step = -1;
      BlockPos base = center;
      ArrayList<BlockPos> found = new ArrayList<>();

      while (radius < maxRadius) {
         for (int pass = 0; pass < 2; pass++) {
            step *= -1;

            for (int i = 0; i < radius; i++) {
               base = base.offset(0, 0, step);

               for (int yOffset = -height; yOffset < height + 1; yOffset++) {
                  if (portIsLog(self.world.getBlockState(base.offset(0, yOffset, step)))) {
                     found.add(base.offset(0, yOffset, step));
                  }
               }
            }

            for (int j = 0; j < radius; j++) {
               base = base.offset(step, 0, 0);

               for (int zOffset = -height; zOffset < height + 1; zOffset++) {
                  if (portIsLog(self.world.getBlockState(base.offset(step, zOffset, 0)))) {
                     found.add(base.offset(step, zOffset, 0));
                  }
               }
            }

            radius++;
         }
      }

      return found;
   }

   /// 1.12 instanceof BlockLog (logs are separate blocks now; the log tag is the closest match).
   static boolean portIsLog(BlockState state) {
      return state.is(BlockTags.LOGS);
   }

   static void findConnectedLogs(KoboldEntity self, UUID tribeId, Collection<KoboldTask> tasks) {
      List logs = portFindLogs(self, self.getPosition(), 30, 4);
      BlockPos connectedLog = null;

      for (BlockPos logPos : (java.util.Collection<BlockPos>) (logs) ) {
         BlockState blockBelow = self.world.getBlockState(logPos.below());
         if (!portIsLog(blockBelow) && !blockBelow.isAir()) {
            boolean connected = false;

            for (KoboldTask task : tasks) {
               if (task.isMiningTarget(logPos)) {
                  connected = true;
                  break;
               }
            }

            if (!connected) {
               connectedLog = logPos;
               break;
            }
         }
      }

      if (connectedLog != null) {
         KoboldTask.findConnectedBlocks(self.world, connectedLog, tribeId);
         self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "Big tree here! Who's got an axe?", "Tree! Somebody fell this tree!", "Good tree here! Axes, everyone!"));
      }
   }

   static boolean isTribeChestOpen(KoboldEntity self, UUID tribeId, boolean checkOpen) {
      HashSet chests = KoboldManager.getTribeChests(tribeId);
      if (chests == null) {
         return false;
      }

      BlockPos chosenChest = null;

      for (BlockPos chestPos : (java.util.Collection<BlockPos>) (chests) ) {
         KoboldEntity.PortContainerHandler chestHandler = KoboldEntity.PortContainerHandler.forChestAt(self.world, chestPos);
         if (chestHandler == null) {
            continue;
         }

         boolean canStore = false;

         for (int i = 0; i < self.inventory.getSlots(); i++) {
            ItemStack stack = self.inventory.getStackInSlot(i);
            if (!stack.isEmpty()) {
               for (int slot = 0; slot < chestHandler.getSlots(); slot++) {
                  ItemStack remaining = chestHandler.insertItem(slot, stack, true);
                  if (remaining.getCount() != stack.getCount()) {
                     canStore = true;
                     break;
                  }
               }

               if (canStore) {
                  break;
               }
            }
         }

         if (canStore) {
            if (chosenChest == null) {
               chosenChest = chestPos;
            } else if (self.getDistanceSq(chosenChest) > self.getDistanceSq(chestPos)) {
               chosenChest = chestPos;
            }
         }
      }

      if (chosenChest == null) {
         return false;
      }

      if (!(self.getDistance(chosenChest.getX(), chosenChest.getY(), chosenChest.getZ()) < 2.0)) {
         if (Math.abs(chosenChest.getY() - self.getPosition().getY()) > 4) {
            if (!checkOpen) {
               return false;
            }

            syncTribeBlocks(self, chosenChest);
         } else {
            PathNavigation navigator = self.getNavigator();
            BlockPos standPos = KoboldTribe.findStandPos(self, chosenChest);
            navigator.moveTo(standPos.getX(), standPos.getY(), standPos.getZ(), 0.35F);
            if (navigator.getPath() == null) {
               if (!checkOpen) {
                  return false;
               }

               syncTribeBlocks(self, chosenChest);
            }
         }

         return true;
      } else {
         KoboldEntity.PortContainerHandler chestHandler = KoboldEntity.PortContainerHandler.forChestAt(self.world, chosenChest);
         if (chestHandler == null) {
            return false;
         }

         for (int i = 0; i < self.inventory.getSlots(); i++) {
            ItemStack stack = self.inventory.getStackInSlot(i);
            if (!stack.isEmpty()) {
               for (int slot = 0; slot < chestHandler.getSlots(); slot++) {
                  ItemStack remaining = chestHandler.insertItem(slot, stack, false);
                  if (remaining.getCount() <= 0) {
                     self.inventory.setStackInSlot(i, ItemStack.EMPTY);
                     break;
                  }

                  self.inventory.setStackInSlot(i, remaining);
                  stack = remaining;
               }
            }
         }

         self.world.playSound(null, chosenChest, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 1.0F, 1.0F);
         return true;
      }
   }

   static boolean canStoreInventory(KoboldEntity self, UUID tribeId, boolean checkOpen) {
      if (hasInventoryItems(self)) {
         return false;
      }

      if (isTribeChestOpen(self, tribeId, checkOpen)) {
         self.inventoryFullWarnCooldown = 0;
         return true;
      }

      if (--self.inventoryFullWarnCooldown < 0 && self.inventoryFull) {
         self.inventoryFullWarnCooldown = 300;
         Player master = self.world.getPlayerByUUID(UUID.fromString((String)self.entityDataManager.get(MASTER)));
         EyeAndKoboldColor tribeColor = EyeAndKoboldColor.valueOf((String)self.entityDataManager.get(CURRENT_ACTION));
         if (master != null) {
            master.sendSystemMessage(
               Component.literal(
                  tribeColor.getTextColor()
                     + self.getDisplayNameText()
                     + "s "
                     + ChatFormatting.WHITE
                     + "inventory is full and there are either no chests to put her items in or said chests are full as well"
               )
            );
         }

         return false;
      } else {
         return false;
      }
   }

   static void mineBlockAt(KoboldEntity self, BlockPos pos, UUID tribeId) {
      BlockPos bestBlock = null;
      ArrayList neighbors = new ArrayList();
      if (self.world.getBlockState(pos.north().below()).isCollisionShapeFullBlock(self.world, pos.north().below())
         && !self.world.getBlockState(pos.north()).isSolidRender()) {
         neighbors.add(pos.north());
      }

      if (self.world.getBlockState(pos.east().below()).isCollisionShapeFullBlock(self.world, pos.east().below())
         && !self.world.getBlockState(pos.east()).isSolidRender()) {
         neighbors.add(pos.east());
      }

      if (self.world.getBlockState(pos.south().below()).isCollisionShapeFullBlock(self.world, pos.south().below())
         && !self.world.getBlockState(pos.south()).isSolidRender()) {
         neighbors.add(pos.south());
      }

      if (self.world.getBlockState(pos.west().below()).isCollisionShapeFullBlock(self.world, pos.west().below())
         && !self.world.getBlockState(pos.west()).isSolidRender()) {
         neighbors.add(pos.west());
      }

      for (BlockPos neighbor : (java.util.Collection<BlockPos>) (neighbors) ) {
         if (bestBlock == null) {
            bestBlock = neighbor;
         } else {
            double bestDist = new Vec3(bestBlock.getX() + 0.5F, bestBlock.getY(), bestBlock.getZ() + 0.5F).distanceTo(self.position());
            double dist = new Vec3(neighbor.getX() + 0.5F, neighbor.getY(), neighbor.getZ() + 0.5F).distanceTo(self.position());
            if (dist < bestDist) {
               bestBlock = neighbor;
            }
         }
      }

      if (bestBlock == null) {
         KoboldManager.setLeaderKobold(tribeId, self);
         Player master = self.getMasterPlayer();
         if (master != null) {
            master.sendOverlayMessage(Component.literal("Your kobolds can't fell this tree, it starts underground"));
         }
      } else if (!(portDistance(self.getPosition(), bestBlock.getX(), bestBlock.getY(), bestBlock.getZ()) > 1.0)) {
         float yaw = 0.0F;
         if (bestBlock.subtract(pos).equals(new BlockPos(0, 0, -1))) {
            yaw = 0.0F;
         }

         if (bestBlock.subtract(pos).equals(new BlockPos(1, 0, 0))) {
            yaw = 90.0F;
         }

         if (bestBlock.subtract(pos).equals(new BlockPos(0, 0, 1))) {
            yaw = 180.0F;
         }

         if (bestBlock.subtract(pos).equals(new BlockPos(-1, 0, 0))) {
            yaw = -90.0F;
         }

         self.setTargetPosition(new Vec3(bestBlock.getX() + 0.5, bestBlock.getY(), bestBlock.getZ() + 0.5));
         self.setYawRotation(yaw);
         self.entityDataManager.set(IS_ANCHORED, true);
         self.entityDataManager.set(IS_CHOPPING_TREE, true);
         self.setCurrentAction(Action.MINE);
         self.world.destroyBlock(bestBlock.above(), false);
      } else if (Math.abs(self.getPosition().getY() - bestBlock.getY()) > 4) {
         syncTribeBlocks(self, bestBlock);
      } else {
         BlockPos standPos = KoboldTribe.findStandPos(self, bestBlock);
         self.getNavigator().moveTo(standPos.getX() + 0.5, standPos.getY(), standPos.getZ() + 0.5, 0.35);
         self.tickPathVelocity();
      }
   }

   /// The 1.12 sapling metadata (0 oak, 1 spruce, 2 birch, 3 jungle, 4 acacia, 5 dark oak) of a sapling stack.
   static int portSaplingMeta(ItemStack stack) {
      Item item = stack.getItem();
      if (item == Items.SPRUCE_SAPLING) {
         return 1;
      } else if (item == Items.BIRCH_SAPLING) {
         return 2;
      } else if (item == Items.JUNGLE_SAPLING) {
         return 3;
      } else if (item == Items.ACACIA_SAPLING) {
         return 4;
      } else {
         return item == Items.DARK_OAK_SAPLING ? 5 : 0;
      }
   }

   static ItemStack getBlockItem(KoboldEntity self, BlockPos pos) {
      ItemStack stack;
      try {
         stack = self.world.getBlockState(pos).getCloneItemStack(self.world, pos, false);
      } catch (IllegalArgumentException ex) {
         Main.LOGGER
            .error(
               "Couldn't turn a wooden block into an item to get its meta data. As a result the kobold is just gonna plant a oak saplinig instead. If you see self message, pls tell trol about it and send her the following stacktrace. Do you maybe remember what block the kobold just removed? Stacktrace follwing:"
            );
         Main.LOGGER.warn("block in question: " + self.world.getBlockState(pos).getBlock().getDescriptionId());
         Main.LOGGER.error(ex.getMessage());
         return new ItemStack(Blocks.OAK_SAPLING, 1);
      }

      // 1.12: log (id 17) metadata 1/2/3 and log2 (id 162) metadata 0/1 selected the sapling variant (default oak).
      Item blockId = stack.getItem();
      if (blockId == Items.SPRUCE_LOG) {
         return new ItemStack(Blocks.SPRUCE_SAPLING, 1);
      } else if (blockId == Items.BIRCH_LOG) {
         return new ItemStack(Blocks.BIRCH_SAPLING, 1);
      } else if (blockId == Items.JUNGLE_LOG) {
         return new ItemStack(Blocks.JUNGLE_SAPLING, 1);
      } else if (blockId == Items.ACACIA_LOG) {
         return new ItemStack(Blocks.ACACIA_SAPLING, 1);
      } else {
         return blockId == Items.DARK_OAK_LOG ? new ItemStack(Blocks.DARK_OAK_SAPLING, 1) : new ItemStack(Blocks.OAK_SAPLING, 1);
      }
   }

   static void startMiningTask(KoboldEntity self, UUID tribeId, BlockPos pos, KoboldTask task) {
      if (self.getCurrentAction() != Action.MINE) {
         mineBlockAt(self, pos, tribeId);
      } else {
         self.cooldownTicks--;
         if (self.cooldownTicks <= 0) {
            if (self.cooldownTicks == 0) {
               PacketHandler.networkWrapper.sendToAllAround(new ResetControllerPacket(self.getGirlId()), self.getTargetNetworkPoint());
            }

            if (self.world.getBlockState(pos).isAir()) {
               navigateToTask(self, tribeId, task, pos);
            } else {
               self.chopCountdown--;
               if (self.chopCountdown < 0) {
                  self.chopCountdown = 24;
                  self.cooldownTicks = 78;
                  HashSet targets = new HashSet();
                  Player master = self.getMasterPlayer();

                  for (BlockPos target : task.getMiningTargets()) {
                     if (!self.world.getBlockState(target).isAir()) {
                        if (target.getX() != pos.getX() || target.getZ() != pos.getZ()) {
                           try {
                              ItemStack dropStack = self.world
                                 .getBlockState(target)
                                 .getCloneItemStack(self.world, pos, false);
                              if (dropStack.getItem() != Items.AIR) {
                                 canExtractItem(self, dropStack);
                              }
                           } catch (IllegalArgumentException ex) {
                              Main.LOGGER
                                 .error(
                                    "Couldn't get an item out of the block that a kobold just destroyed when falling a tree. As a result, the block wasn't added into the kobolds inventory. If you see self message, pls tell trol about it and send her the following stacktrace. Do you maybe remember what block the kobold just removed? Stacktrace follwing:"
                                 );
                              Main.LOGGER.warn("block in question: " + self.world.getBlockState(target).getBlock().getDescriptionId());
                              Main.LOGGER.error(ex.getMessage());
                           }

                           self.saplingToPlant = getBlockItem(self, target);
                           self.world.destroyBlock(target, false);
                           task.removeMiningTarget(target);
                           task.setMiningTargets(targets);
                           targets.add(target);
                           if (master != null) {
                              PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(targets, false), (ServerPlayer)master);
                           }

                           return;
                        }
                     } else {
                        targets.add(target);
                     }
                  }

                  try {
                     ItemStack dropStack = self.world
                        .getBlockState(pos)
                        .getCloneItemStack(self.world, pos, false);
                     if (dropStack.getItem() != Items.AIR) {
                        canExtractItem(self, dropStack);
                     }
                  } catch (IllegalArgumentException ex) {
                     Main.LOGGER
                        .error(
                           "Couldn't get an item out of the block that a kobold just destroyed when falling a tree. As a result, the block wasn't added into the kobolds inventory. If you see self message, pls tell trol about it and send her the following stacktrace. Do you maybe remember what block the kobold just removed? Stacktrace follwing:"
                        );
                     Main.LOGGER.warn("block in question: " + self.world.getBlockState(pos).getBlock().getDescriptionId());
                     Main.LOGGER.error(ex.getMessage());
                  }

                  self.saplingToPlant = getBlockItem(self, pos);
                  self.world.destroyBlock(pos, false);
                  int logCount = 0;

                  for (BlockPos target : task.getMiningTargets()) {
                     if (portIsLog(self.world.getBlockState(target))) {
                        logCount++;
                     }
                  }

                  HashSet trunkBlocks = new HashSet();

                  for (int i = 0; i < logCount; i++) {
                     trunkBlocks.add(pos.offset(0, i, 0));
                  }

                  HashSet otherBlocks = new HashSet();

                  for (BlockPos target : task.getMiningTargets()) {
                     if (!trunkBlocks.contains(target)) {
                        otherBlocks.add(target);
                     }
                  }

                  if (!otherBlocks.isEmpty() && master != null) {
                     PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(otherBlocks, false), (ServerPlayer)master);
                  }

                  int height = 1;

                  while (true) {
                     BlockPos logPos = pos.offset(0, height, 0);
                     BlockState logState = self.world.getBlockState(logPos);
                     if (portIsLog(self.world.getBlockState(logPos))) {
                        self.world.destroyBlock(logPos, false);
                        // 1.12 spawned the falling block with fallTime 1 (skipping its own block check); fall() spawns it.
                        FallingBlockEntity.fall(self.world, logPos, logState);
                     }

                     if (!task.getMiningTargets().contains(logPos)) {
                        return;
                     }

                     height++;
                  }
               }
            }
         }
      }
   }

   static void navigateToTask(KoboldEntity self, UUID tribeId, KoboldTask task, BlockPos pos) {
      if (self.saplingToPlant == null) {
         self.chopCountdown = 24;
         self.cooldownTicks = 0;
         self.setCurrentAction(Action.NULL);
         self.entityDataManager.set(IS_ANCHORED, false);
         Player master = self.getMasterPlayer();
         HashSet blocks = task.getMiningTargets();
         if (master != null && !blocks.isEmpty()) {
            PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, false), (ServerPlayer)master);
         }

         KoboldManager.setLeaderKobold(tribeId, self);
      } else {
         // 1.12 placed `Blocks.SAPLING` with the stack's metadata (sapling variant); the variants are separate blocks now.
         BlockState sapling = Block.byItem(self.saplingToPlant.getItem()).defaultBlockState();
         switch (portSaplingMeta(self.saplingToPlant)) {
            case 3:
            case 5:
               self.world.setBlockAndUpdate(pos, sapling);
               self.world.setBlockAndUpdate(pos.north(), sapling);
               self.world.setBlockAndUpdate(pos.west(), sapling);
               self.world.setBlockAndUpdate(pos.north().west(), sapling);
               break;
            default:
               self.world.setBlockAndUpdate(pos, sapling);
         }

         self.chopCountdown = 24;
         self.cooldownTicks = 0;
         self.saplingToPlant = null;
         self.setCurrentAction(Action.NULL);
         self.setAnchored(false);
         Player master = self.getMasterPlayer();
         HashSet blocks = task.getMiningTargets();
         if (master != null && !blocks.isEmpty()) {
            PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, false), (ServerPlayer)master);
         }

         KoboldManager.setLeaderKobold(tribeId, self);
      }
   }

   static boolean assignTaskToKobold(KoboldEntity self, UUID tribeId, KoboldTask task) {
      List members = KoboldManager.getTribeMembersList(tribeId);
      Collection tasks = KoboldManager.getTribeTasks(tribeId);
      KoboldEntity closestKobold = null;
      Vec3 taskPos = new Vec3(task.getTargetPos().getX(), task.getTargetPos().getY(), task.getTargetPos().getZ());

      for (KoboldEntity kobold : (java.util.Collection<KoboldEntity>) (members) ) {
         boolean taskAssigned = false;

         for (KoboldTask workerTask : (java.util.Collection<KoboldTask>) (tasks) ) {
            if (workerTask.hasWorker(kobold)) {
               taskAssigned = true;
               break;
            }
         }

         if (!taskAssigned && kobold.getInteractionPlayerUUID() == null) {
            if (closestKobold == null) {
               closestKobold = kobold;
            } else if (closestKobold.position().distanceTo(taskPos) > kobold.position().distanceTo(taskPos)) {
               closestKobold = kobold;
            }
         }
      }

      return self.equals(closestKobold);
   }

   static boolean canInsertItemStack(KoboldEntity self, PortItemStackHandler handler, ItemStack stack, boolean simulate, boolean extract) {
      for (int slot = 0; slot < handler.getSlots(); slot++) {
         ItemStack existing = handler.getStackInSlot(slot);
         if (existing.getItem() == stack.getItem() && ItemStack.isSameItemSameComponents(existing, stack)) {
            int maxStack = existing.getMaxStackSize();
            if (maxStack > stack.getCount() + existing.getCount()) {
               if (!simulate) {
                  existing.setCount(existing.getCount() + stack.getCount());
               }

               return true;
            }

            int space = maxStack - existing.getCount();
            existing.setCount(maxStack);
            stack.setCount(stack.getCount() - space);
         }
      }

      for (int slot = 0; slot < handler.getSlots(); slot++) {
         ItemStack slotStack = handler.getStackInSlot(slot);
         if (slotStack.getItem() == Items.AIR) {
            if (!simulate) {
               handler.setStackInSlot(slot, stack);
            }

            return true;
         }
      }

      if (simulate) {
         return false;
      }

      if (!extract) {
         return false;
      }

      ItemEntity itemEntity = new ItemEntity(self.world, self.getX(), self.getY(), self.getZ(), stack, 0.0, 0.0, 0.0);
      self.world.addFreshEntity(itemEntity);
      return false;
   }

   static boolean canExtractItem(KoboldEntity self, ItemStack stack) {
      return canInsertItemStack(self, self.inventory, stack, false, true);
   }

   static boolean canStoreItems(KoboldEntity self, List<ItemStack> stacks) {
      PortItemStackHandler simulated = new PortItemStackHandler(self.inventory.getSlots());

      for (int slot = 0; slot < simulated.getSlots(); slot++) {
         simulated.setStackInSlot(slot, self.inventory.getStackInSlot(slot));
      }

      for (ItemStack stack : stacks) {
         if (!canInsertItemStack(self, simulated, stack, true, false)) {
            return false;
         }
      }

      return true;
   }

   static boolean canInsertItem(KoboldEntity self, ItemStack stack) {
      return canInsertItemStack(self, self.inventory, stack, true, false);
   }

   static boolean canAssignTask(KoboldEntity self, KoboldTask task) {
      ArrayList drops = new ArrayList();

      for (BlockPos target : task.getMiningTargets()) {
         try {
            BlockState state = self.world.getBlockState(target);
            ItemStack drop = state.getCloneItemStack(self.world, target, false);
            drops.add(drop);
         } catch (IllegalArgumentException ex) {
         }
      }

      return canStoreItems(self, drops);
   }

   static boolean hasInventoryItems(KoboldEntity self) {
      for (int slot = 0; slot < self.inventory.getSlots(); slot++) {
         if (!self.inventory.getStackInSlot(slot).isEmpty()) {
            return false;
         }
      }

      return true;
   }
}
