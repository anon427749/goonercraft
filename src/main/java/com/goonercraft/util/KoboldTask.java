package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.entity.Action;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * <b>Role.</b> A single tribe work order (MINE / FALL_TREE): target position,
 * facing, the set of blocks to break and the kobolds assigned as workers. Created
 * by {@link MinePacket}/{@link FallTreePacket} and executed by the kobold AI;
 * persisted by {@link com.goonercraft.save.TribesData}.
 * <p>
 * <b>Capacity.</b> {@code TaskType} caps workers (FALL_TREE: 1, MINE: 3);
 * {@link #addWorker} and {@link #isFull} must agree on that cap.
 * <p>
 * <b>Pitfalls.</b> {@link #releaseWorkers} restores physics + anchor flags and
 * only skips kobolds that are themselves in an interaction. The static
 * {@link #findConnectedBlocks} flood-fills logs both horizontally and one level
 * up and registers the FALL_TREE task itself — callers must not double-register.
 */
public class KoboldTask {
   BlockPos targetPos;
   KoboldTask.TaskType taskType;
   HashSet<BlockPos> miningTargets;
   List<KoboldEntity> workers = new ArrayList<>();
   Direction facing = Direction.NORTH;

   public KoboldTask(BlockPos targetPos, KoboldTask.TaskType taskType, HashSet<BlockPos> miningTargets) {
      this.targetPos = targetPos;
      this.taskType = taskType;
      this.miningTargets = miningTargets;
   }

   public KoboldTask(BlockPos targetPos, KoboldTask.TaskType taskType, HashSet<BlockPos> miningTargets, Direction facing) {
      this.targetPos = targetPos;
      this.taskType = taskType;
      this.miningTargets = miningTargets;
      this.facing = facing;
   }

   public Direction getFacing() {
      return this.facing;
   }

   public BlockPos getTargetPos() {
      return this.targetPos;
   }

   public KoboldTask.TaskType getTaskType() {
      return this.taskType;
   }

   public HashSet<BlockPos> getMiningTargets() {
      return this.miningTargets;
   }

   public void addMiningTarget(BlockPos pos) {
      this.miningTargets.add(pos);
   }

   public void addMiningTargets(HashSet<BlockPos> targets) {
      this.miningTargets.addAll(targets);
   }

   public void removeMiningTarget(BlockPos pos) {
      this.miningTargets.remove(pos);
   }

   public void setMiningTargets(HashSet<BlockPos> targets) {
      if (!targets.isEmpty()) {
         this.miningTargets.removeAll(targets);
      }
   }

   public boolean isMiningTarget(BlockPos pos) {
      return this.miningTargets.contains(pos);
   }

   public boolean addWorker(KoboldEntity kobold) {
      if (this.taskType.targetPos <= this.workers.size()) {
         return false;
      }

      this.workers.add(kobold);
      return true;
   }

   public List<KoboldEntity> getWorkers() {
      return this.workers;
   }

   public void releaseWorkers() {
      for (KoboldEntity worker : this.workers) {
         if (worker.getInteractionPlayerUUID() == null) {
            worker.setNoGravity(false);
            worker.noPhysics = false;
            worker.setCurrentAction(Action.NULL);
            worker.getEntityData().set(BaseGirlEntity.IS_ANCHORED, false);
         }
      }

      this.workers.clear();
   }

   public void removeWorker(KoboldEntity kobold) {
      this.workers.remove(kobold);
   }

   public boolean isFull() {
      return this.taskType.targetPos <= this.workers.size();
   }

   public boolean hasWorker(KoboldEntity kobold) {
      return this.workers.contains(kobold);
   }

   public static HashSet<BlockPos> findConnectedBlocks(Level world, BlockPos startPos, UUID tribeUuid) {
      BlockPos groundPos = startPos;

      while (!isAboveMineable(world, groundPos)) {
         // jar-faithful intent: walk down to the ground; the original jar had
         // `startPos.down()` here (never advances) -> infinite loop on floating
         // logs / air below the tree
         groundPos = groundPos.below();
      }

      BlockPos topPos = startPos;

      while (!isMineable(world, topPos)) {
         topPos = topPos.above();
      }

      HashSet blocks = new HashSet();
      int height = topPos.getY() - groundPos.getY();

      for (int i = 0; i <= height; i++) {
         blocks.add(groundPos.offset(0, i, 0));
      }

      HashSet logs = findConnectedLogs(world, groundPos);
      HashSet leafBlocks = new HashSet();

      for (BlockPos log : (java.util.Collection<BlockPos>) (logs) ) {
         if (log.getX() == groundPos.getX() && log.getZ() == groundPos.getZ()) {
            leafBlocks.add(log);
         }
      }

      for (BlockPos log2 : (java.util.Collection<BlockPos>) (leafBlocks) ) {
         logs.remove(log2);
      }

      blocks.addAll(logs);
      HashSet overlapping = new HashSet();

      for (BlockPos block : (java.util.Collection<BlockPos>) (blocks) ) {
         for (KoboldTask task : KoboldManager.getTribeTasks(tribeUuid)) {
            HashSet taskTargets = task.getMiningTargets();
            if (taskTargets.contains(block)) {
               overlapping.add(block);
               break;
            }
         }
      }

      blocks.removeAll(overlapping);
      KoboldTask fallTask = new KoboldTask(groundPos, KoboldTask.TaskType.FALL_TREE, blocks);
      KoboldManager.addTask(tribeUuid, fallTask);
      return blocks;
   }

   static boolean isMineable(Level world, BlockPos pos) {
      BlockState blockAbove = world.getBlockState(pos.above());
      return !blockAbove.is(BlockTags.LOGS);
   }

   static boolean isAboveMineable(Level world, BlockPos pos) {
      BlockState stateBelow = world.getBlockState(pos.below());
      // 1.12 also tested `state instanceof BlockLog`, which a block state never is
      return !stateBelow.isAir();
   }

   static HashSet<BlockPos> findConnectedLogs(Level world, BlockPos pos) {
      return findMineableBlocks(world, pos, new HashSet<>());
   }

   static HashSet<BlockPos> findMineableBlocks(Level world, BlockPos pos, HashSet<BlockPos> visited) {
      if (visited.contains(pos)) {
         return new HashSet<>();
      }

      visited.add(pos);
      if (world.getBlockState(pos.offset(1, 0, 0)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(1, 0, 0), visited));
      }

      if (world.getBlockState(pos.offset(-1, 0, 0)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(-1, 0, 0), visited));
      }

      if (world.getBlockState(pos.offset(0, 0, 1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(0, 0, 1), visited));
      }

      if (world.getBlockState(pos.offset(0, 0, -1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(0, 0, -1), visited));
      }

      if (world.getBlockState(pos.offset(1, 0, 1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(1, 0, 1), visited));
      }

      if (world.getBlockState(pos.offset(-1, 0, -1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(-1, 0, -1), visited));
      }

      if (world.getBlockState(pos.offset(-1, 0, 1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(-1, 0, 1), visited));
      }

      if (world.getBlockState(pos.offset(1, 0, -1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(1, 0, -1), visited));
      }

      if (world.getBlockState(pos.offset(0, 1, 0)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(0, 1, 0), visited));
      }

      if (world.getBlockState(pos.offset(1, 1, 0)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(1, 1, 0), visited));
      }

      if (world.getBlockState(pos.offset(-1, 1, 0)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(-1, 1, 0), visited));
      }

      if (world.getBlockState(pos.offset(0, 1, 1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(0, 1, 1), visited));
      }

      if (world.getBlockState(pos.offset(0, 1, -1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(0, 1, -1), visited));
      }

      if (world.getBlockState(pos.offset(1, 1, 1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(1, 1, 1), visited));
      }

      if (world.getBlockState(pos.offset(-1, 1, -1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(-1, 1, -1), visited));
      }

      if (world.getBlockState(pos.offset(-1, 1, 1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(-1, 1, 1), visited));
      }

      if (world.getBlockState(pos.offset(1, 1, -1)).is(BlockTags.LOGS)) {
         visited.addAll(findMineableBlocks(world, pos.offset(1, 1, -1), visited));
      }

      return visited;
   }

   public enum TaskType {
      FALL_TREE(1),
      MINE(3);

      int targetPos;

      TaskType(int id) {
         this.targetPos = id;
      }
   }
}
