package com.goonercraft.entity;

import static com.goonercraft.entity.KoboldEntity.*;
import com.goonercraft.block.SexFireBlock;
import com.goonercraft.compat.PortNetItemMeta;
import com.goonercraft.item.DragonStaffItem;
import com.goonercraft.item.KoboldEggItem;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.KoboldTask;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.TribeState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// A kobold as a member of her tribe (server; [com.goonercraft.util.KoboldManager] keeps the tribes): her tribe's
/// state by the time of day, home and bed, joining, following the leader, fighting the tribe's targets, asking for
/// and getting tasks, and the dragon staff holder she gathers around. `self` is the kobold.
final class KoboldTribe {
   private KoboldTribe() {
   }

   static void handleActionCooldown(KoboldEntity self, UUID tribeId) {
      if (self.actionCooldown != -1) {
         if (++self.actionCooldown >= 132) {
            self.actionCooldown = -1;
            if (self.getCurrentAction() == Action.MATING_PRESS_CUM) {
               UUID uuid = self.getInteractionPlayerUUID();
               if (uuid != null) {
                  Player player = self.world.getPlayerByUUID(uuid);
                  if (player != null) {
                     EyeAndKoboldColor color = KoboldManager.getTribeColor(tribeId);
                     ItemStack eggStack = PortNetItemMeta.set(new ItemStack(KoboldEggItem.KOBOLD_EGG_ITEM, 1), color.getWoolMeta());
                     CustomData.update(DataComponents.CUSTOM_DATA, eggStack, nbt -> {
                        nbt.putString("tribeID", tribeId.toString());
                        nbt.putString("tribeColor", color.toString());
                     });
                     player.getInventory().add(eggStack);
                  }
               }
            }
         }
      }
   }

   static void handleTribeState(KoboldEntity self) {
      if (!(Boolean)self.entityDataManager.get(IS_ARMED)) {
         if (!self.hasMaster()) {
            Optional tribeIdOpt = (Optional)self.entityDataManager.get(TRIBE_ID);
            if (tribeIdOpt.isPresent()) {
               for (Player player : self.world.players()) {
                  double dist = player.position().distanceTo(self.position());
                  double closestDist = dist;
                  if (!self.world.isClientSide()) {
                     for (KoboldEntity kobold : KoboldManager.getTribeMembersList((UUID)tribeIdOpt.get())) {
                        double koboldDist = player.position().distanceTo(kobold.position());
                        if (koboldDist < closestDist) {
                           closestDist = koboldDist;
                        }
                     }
                  }

                  if (!(closestDist > 10.0)) {
                     if (player.getItemInHand(InteractionHand.MAIN_HAND).getItem() != DragonStaffItem.DRAGON_STAFF
                        && player.getItemInHand(InteractionHand.OFF_HAND).getItem() != DragonStaffItem.DRAGON_STAFF) {
                        return;
                     }

                     PathNavigation navigator = self.getNavigator();
                     navigator.stop();
                     if (self.world.isClientSide()) {
                        self.handleKoboldOwner(player);
                     } else if (dist > 2.0) {
                        BlockPos standPos = findStandPos(self, player.blockPosition());
                        navigator.moveTo(standPos.getX(), standPos.getY(), standPos.getZ(), 0.35F);
                     }

                     return;
                  }
               }
            }
         }
      }
   }

   static void handleTribeTasksInit(KoboldEntity self, UUID tribeId, Collection<KoboldTask> tasks) {
      BlockPos homePos = KoboldManager.getTribeHomePos(tribeId);
      if (homePos == null) {
         checkTribeHome(self, tribeId);
      } else {
         if (self.tickCount % 40 == 0) {
            if (self.lastStuckCheckPos.equals(self.position())) {
               checkTribeHome(self, tribeId);
               self.travelTarget = null;
            }

            self.lastStuckCheckPos = self.position();
         }

         if (self.travelTarget == null || portDistance(self.travelTarget, (int)self.getX(), (int)self.getY(), (int)self.getZ()) < 4.0) {
            self.travelTarget = getTribeHomePos(self, tribeId);
         }

         self.getNavigator().moveTo(self.travelTarget.getX(), self.travelTarget.getY(), self.travelTarget.getZ(), 0.35F);
         self.tickPathVelocity();
         if (!(Math.sqrt(self.getPosition().distSqr(homePos)) > 5.0)) {
            self.atWorkSite = true;
            self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "Up, everyone! The fire won't feed itself!", "Up, up! Work first, songs later!", "Wake up, wake up! Lots to carry!"));
            int memberCount = KoboldManager.getTribeMemberCount(tribeId);

            for (int i = 1; i < memberCount; i++) {
               KoboldWork.findConnectedLogs(self, tribeId, tasks);
            }

            KoboldManager.setTribeHome(tribeId, (BlockPos)null);
         }
      }
   }

   static void handleTribeTasks(KoboldEntity self, UUID tribeId, Collection<KoboldTask> tasks) {
      if (tasks.isEmpty()) {
         self.atWorkSite = false;
         checkTribeHome(self, tribeId);
         self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "Nothing left here. Pack up, we move!", "This spot's picked clean. Onward!", "Done here! New spot, everyone!"));
      }
   }

   static void handleHomeRelease(KoboldEntity self, UUID tribeId) {
      if (self.hasMaster()) {
         KoboldManager.setTribeHome(tribeId, (BlockPos)null);
         handleTaskFollow(self, tribeId);
      } else {
         Collection tasks = KoboldManager.getTribeTasks(tribeId);
         if (tasks != null) {
            if (self.atWorkSite) {
               self.travelTarget = null;
               handleTribeTasks(self, tribeId, tasks);
            } else {
               handleTribeTasksInit(self, tribeId, tasks);
            }
         }
      }
   }

   static void handleHomeRequest(KoboldEntity self, UUID tribeId) {
      BlockPos homePos = KoboldManager.getTribeHomePos(tribeId);
      if (homePos != null) {
         if (self.homeWanderTarget == null) {
            self.homeWanderTarget = homePos.offset(
               (self.getRNG().nextBoolean() ? 1 : -1) * (self.getRNG().nextInt(2) + 1),
               0,
               (self.getRNG().nextBoolean() ? 1 : -1) * (self.getRNG().nextInt(2) + 1)
            );
         }

         self.getNavigator().moveTo(self.homeWanderTarget.getX(), self.homeWanderTarget.getY(), self.homeWanderTarget.getZ(), 0.35F);
         self.tickPathVelocity();
      } else {
         if (KoboldManager.isTribeMember(tribeId, self)) {
            BlockPos pos = self.getPosition().offset(1, 0, 0);
            self.blockBelowState = self.world.getBlockState(pos.offset(0, -1, 0));
            self.replacedHomeBlockState = self.world.getBlockState(pos);
            self.world.setBlockAndUpdate(pos.offset(0, -1, 0), Blocks.NETHERRACK.defaultBlockState());
            self.world.setBlockAndUpdate(pos, SexFireBlock.FIRE.defaultBlockState());
            KoboldManager.setTribeHome(tribeId, pos);
         }
      }
   }

   static void handleBedRequest(KoboldEntity self, UUID tribeId) {
      BlockPos[] bedPositions = KoboldManager.getBedForKobold(self);
      if (bedPositions != null) {
         Vec3 headVec = new Vec3(bedPositions[0].getX() + 0.5F, bedPositions[0].getY() + 0.5625, bedPositions[0].getZ() + 0.5F);
         Vec3 footVec = new Vec3(bedPositions[1].getX() + 0.5F, bedPositions[1].getY() + 0.5625, bedPositions[1].getZ() + 0.5F);
         boolean isVertical = headVec.subtract(footVec).x == 0.0;
         Vec3 midVec = RotationHelper.lerpVec3dDouble(headVec, footVec, 0.5);
         self.entityDataManager.set(IS_ANCHORED, true);
         self.setTargetPosition(midVec);
         self.setYawRotation(isVertical ? 0.0F : 90.0F);
         self.noPhysics = true;
         self.setNoGravity(true);
      } else {
         HashSet beds = KoboldManager.getTribeBeds(tribeId);
         BlockPos chosenBed = null;
         if (beds != null) {
            for (BlockPos bedPos : (java.util.Collection<BlockPos>) (beds) ) {
               BlockState state = self.world.getBlockState(bedPos);
               boolean occupied = false;
               for (Property<?> property : state.getProperties()) {
                  if (property instanceof BooleanProperty booleanProperty) {
                     occupied = state.getValue(booleanProperty);
                     break;
                  }
               }

               if (!occupied && !KoboldManager.isBedAssigned(bedPos)) {
                  if (chosenBed == null) {
                     chosenBed = bedPos;
                  } else if (self.getDistanceSq(chosenBed) > self.getDistanceSq(bedPos)) {
                     chosenBed = bedPos;
                  }
               }
            }

            if (chosenBed != null) {
               if (portDistance(chosenBed, (int)self.getX(), (int)self.getY(), (int)self.getZ()) > 2.0) {
                  if (Math.abs(chosenBed.subtract(self.getPosition()).getY()) > 4) {
                     KoboldWork.syncTribeBlocks(self, chosenBed.offset(0, 1, 0));
                  } else {
                     BlockPos standPos = findStandPos(self, chosenBed);
                     self.getNavigator().moveTo(standPos.getX(), standPos.getY(), standPos.getZ(), 0.35F);
                     if (self.getNavigator().getPath() == null) {
                        KoboldWork.syncTribeBlocks(self, chosenBed.offset(0, 1, 0));
                     }
                  }
               } else {
KoboldManager.assignBed(self, chosenBed);
                  self.setCurrentAction(Action.SLEEP);
               }
            }
         }
      }
   }

   static void handleTaskRequest(KoboldEntity self, UUID tribeId) {
      Collection tasks = KoboldManager.getTribeTasks(tribeId);
      if (tasks != null) {
         for (KoboldTask task : (java.util.Collection<KoboldTask>) (tasks) ) {
            task.addWorker(self);
         }
      }

      if (self.hasMaster()) {
         handleBedRequest(self, tribeId);
      } else {
         handleHomeRequest(self, tribeId);
      }
   }

   static void handleMemberSync(KoboldEntity self, UUID tribeId) {
      if (self.hasMaster()) {
         for (KoboldEntity kobold : KoboldManager.getTribeMembersList(tribeId)) {
            KoboldManager.setTribeLeader(kobold);
            if (kobold.getInteractionPlayerUUID() == null) {
               kobold.noPhysics = false;
               kobold.setNoGravity(false);
               kobold.getDataManager().set(IS_ANCHORED, false);
               kobold.setCurrentAction(Action.NULL);
            }
         }
      }
   }

   static void handleTaskAssign(KoboldEntity self, UUID tribeId) {
      Collection tasks = KoboldManager.getTribeTasks(tribeId);
      if (tasks != null) {
         for (KoboldTask task : (java.util.Collection<KoboldTask>) (tasks) ) {
            task.releaseWorkers();
         }
      }
   }

   static void handleTribeRequest(KoboldEntity self, UUID tribeId) {
      if (!isTribeTaskDone(self, tribeId)) {
         if (!self.hasMaster() && KoboldManager.hasAssignedMaster(tribeId)) {
            self.getNavigator().stop();
            self.travelTarget = null;
         } else {
            TribeState currentState = KoboldManager.getTribeState(tribeId);
            TribeState newState = getTribeStateForTime(self);
            if (currentState != newState) {
KoboldManager.setTribeState(tribeId, newState);
               switch (newState) {
                  case REST:
                     handleTaskAssign(self, tribeId);
                     KoboldManager.setTribeHome(tribeId, (BlockPos)null);
                     self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "Rest now. Warm your tails.", "Work's done. Everyone to the fire.", "Rest, everyone. Sing if you like."));
                     break;
                  case ACTIVE:
                     teleportToHome(self, tribeId);
                     handleMemberSync(self, tribeId);
               }
            }

            switch (newState) {
               case REST:
                  handleTaskRequest(self, tribeId);
                  break;
               case ACTIVE:
                  self.homeWanderTarget = null;
                  handleHomeRelease(self, tribeId);
            }
         }
      }
   }

   static void teleportToHome(KoboldEntity self, UUID tribeId) {
      BlockPos homePos = KoboldManager.getTribeHomePos(tribeId);
      if (homePos != null) {
         if (self.replacedHomeBlockState != null) {
            self.world.setBlockAndUpdate(homePos, self.replacedHomeBlockState);
         }

         if (self.blockBelowState != null) {
            self.world.setBlockAndUpdate(homePos.offset(0, -1, 0), self.blockBelowState);
         }
      }
   }

   static void checkTribeHome(KoboldEntity self, UUID tribeId) {
      int attempts = 0;

      BlockPos homePos;
      do {
         attempts++;
         homePos = self.getPosition();
         homePos = homePos.offset(
            (50 + self.getRNG().nextInt(50)) * (self.getRNG().nextBoolean() ? 1 : -1),
            0,
            (50 + self.getRNG().nextInt(50)) * (self.getRNG().nextBoolean() ? 1 : -1)
         );
         homePos = new BlockPos(homePos.getX(), WorldUtils.getHeightAt(self.world, homePos.getX(), homePos.getZ()), homePos.getZ());
      } while ((homePos.getY() <= 0 || !self.getNavigator().isStableDestination(homePos)) && attempts < 100);

      KoboldManager.setTribeHome(tribeId, homePos);
   }

   static BlockPos findStandPos(KoboldEntity self, BlockPos pos) {
      BlockPos standPos = self.getPosition();
      BlockPos delta = pos.subtract(standPos);
      if (Math.abs(delta.getX()) + Math.abs(delta.getZ()) < 20) {
         return pos;
      }

      double minAxis = Math.min(Math.abs(delta.getX()), Math.abs(delta.getZ()));
      double maxAxis = Math.max(Math.abs(delta.getX()), Math.abs(delta.getZ()));
      double ratio = minAxis / (maxAxis + minAxis);
      int xOffset = (int)((delta.getX() > 0 ? 1 : -1) * 20 * (minAxis == Math.abs(delta.getX()) ? ratio : 1.0 - ratio));
      int zOffset = (int)((delta.getZ() > 0 ? 1 : -1) * 20 * (minAxis == Math.abs(delta.getZ()) ? ratio : 1.0 - ratio));
      BlockPos candidate = self.getPosition().offset(xOffset, 0, zOffset);
      return new BlockPos(candidate.getX(), WorldUtils.getHeightAt(self.world, candidate.getX(), candidate.getZ()) + 1, candidate.getZ());
   }

   static BlockPos getTribeHomePos(KoboldEntity self, UUID tribeId) {
      BlockPos homePos = KoboldManager.getTribeHomePos(tribeId);
      return homePos == null ? BlockPos.ZERO : findStandPos(self, homePos);
   }

   static void handleTaskFollow(KoboldEntity self, UUID tribeId) {
      if (self.getInteractionPlayerUUID() == null) {
         Collection tasks = KoboldManager.getTribeTasks(tribeId);
         if (tasks != null) {
            KoboldTask assignedTask = null;

            for (KoboldTask task : (java.util.Collection<KoboldTask>) (tasks) ) {
               if (task.hasWorker(self)) {
                  assignedTask = task;
                  break;
               }
            }

            if (assignedTask == null) {
               for (KoboldTask task : (java.util.Collection<KoboldTask>) (tasks) ) {
                  if (!self.hasMaster() || KoboldWork.assignTaskToKobold(self, tribeId, task)) {
                     if (!KoboldWork.canAssignTask(self, task)) {
                        self.inventoryFull = true;
                     } else if (task.addWorker(self)) {
                        assignedTask = task;
                        self.miningTargetPos = null;
                        if (task.getTaskType() == KoboldTask.TaskType.FALL_TREE) {
                           self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "I'll take this tree!", "This tree is mine!", "I've got this one!"));
                        } else {
                           self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "I'll go dig. Shiny things down there.", "Digging! Something shiny is calling.", "Down I go. I'll count what I find."));
                           KoboldWork.syncTribeBlocks(self, task.getTargetPos());
                           self.world.setBlockAndUpdate(task.getTargetPos(), Blocks.AIR.defaultBlockState());
                        }
                        break;
                     }
                  }
               }
            }

            if (assignedTask == null) {
               self.handleNearbyPlayerTick(tribeId);
            } else {
               if (assignedTask.getTaskType() == KoboldTask.TaskType.FALL_TREE) {
                  KoboldWork.startMiningTask(self, tribeId, assignedTask.getTargetPos(), assignedTask);
               }

               if (assignedTask.getTaskType() == KoboldTask.TaskType.MINE) {
                  handleTribeTasks(self, tribeId, tasks);
               }
            }
         }
      }
   }

   static void handleHomeTeleport(KoboldEntity self, UUID tribeId) {
      BlockPos homePos = KoboldManager.getTribeHomePos(tribeId);
      if (homePos == null) {
         self.travelTarget = null;
         handleTaskFollow(self, tribeId);
      } else {
         KoboldEntity leader = KoboldManager.getTribeLeader(tribeId);
         if (KoboldManager.hasAssignedMaster(tribeId)) {
            self.getNavigator().stop();
            self.travelTarget = null;
         } else if (leader == null) {
            System.out.println("leader of tribe " + tribeId + " is null");
         } else {
            if (leader.getDistance(self) > 20.0F) {
               self.setPosition(leader.getX(), leader.getY(), leader.getZ());
               self.travelTarget = null;
            }

            if (self.tickCount % 40 == 0) {
               if (self.lastStuckCheckPos.equals(self.position())) {
                  self.travelTarget = getTribeHomePos(self, tribeId);
               }

               self.lastStuckCheckPos = self.position();
            }

            if (self.travelTarget == null || portDistance(self.travelTarget, (int)self.getX(), (int)self.getY(), (int)self.getZ()) < 4.0) {
               self.travelTarget = getTribeHomePos(self, tribeId);
            }

            self.getNavigator().moveTo(self.travelTarget.getX(), self.travelTarget.getY(), self.travelTarget.getZ(), 0.35F);
            self.tickPathVelocity();
         }
      }
   }

   static void handleTribeJoin(KoboldEntity self, UUID tribeId) {
      if (!isTribeTaskDone(self, tribeId)) {
         TribeState state = KoboldManager.getTribeState(tribeId);
         switch (state) {
            case REST:
               handleTaskRequest(self, tribeId);
               break;
            case ACTIVE:
               self.homeWanderTarget = null;
               handleHomeTeleport(self, tribeId);
         }
      }
   }

   static boolean handleTribeCombat(KoboldEntity self, UUID tribeId, boolean isLeader) {
      HashSet targets = KoboldManager.getTribeTargets(tribeId);
      KoboldEntity leader = KoboldManager.getTribeLeader(tribeId);
      if (leader == null) {
         return false;
      }

      for (KoboldEntity kobold : self.world
         .getEntitiesOfClass(
            KoboldEntity.class,
            new AABB(
               leader.getX() - 30.0,
               leader.getY() - 30.0,
               leader.getZ() - 30.0,
               leader.getX() + 30.0,
               leader.getY() + 30.0,
               leader.getZ() + 30.0
            )
         )) {
         if (self.hasLineOfSight(kobold) && (!kobold.hasMaster() || !self.hasMaster())) {
            Optional tribeOpt = (Optional)kobold.getDataManager().get(TRIBE_ID);
            if (!tribeOpt.isPresent()) {
               targets.add(kobold);
            } else if (!((UUID)tribeOpt.get()).equals(tribeId)) {
               targets.add(kobold);
            }
         }
      }

      LivingEntity closestTarget = null;
      ArrayList deadTargets = new ArrayList();

      for (LivingEntity target : (java.util.Collection<LivingEntity>) (targets) ) {
         if (target.isRemoved()) {
            deadTargets.add(target);
         } else if (!(leader.getDistance(target) > 30.0F) && (closestTarget == null || self.getDistance(closestTarget) > self.getDistance(target))) {
            closestTarget = target;
         }
      }

      for (LivingEntity target : (java.util.Collection<LivingEntity>) (deadTargets) ) {
         KoboldManager.removeCombatant(tribeId, target);
      }

      if (closestTarget == null) {
         return false;
      }

      if (!isLeader) {
         return true;
      }

      if (self.getCurrentAction() != Action.ATTACK) {
         self.entityDataManager.set(IS_ANCHORED, false);
         self.setCurrentAction(Action.NULL);
      }

      BlockPos standPos = findStandPos(self, closestTarget.blockPosition());
      self.getNavigator().moveTo(standPos.getX(), standPos.getY(), standPos.getZ(), 0.7);
      self.tickPathVelocity();
      if (self.getDistance(closestTarget) > 1.5F) {
         return true;
      }

      if (self.attackCooldown > 0) {
         return true;
      }

      float yaw = (float)(Math.atan2(self.getZ() - closestTarget.getZ(), self.getX() - closestTarget.getX()) * (180.0 / Math.PI) + 90.0);
      self.setYawRotation(yaw);
      self.setCurrentAction(Action.ATTACK);
      self.attackCooldown = 84;
      return true;
   }

   static boolean isTribeTaskDone(KoboldEntity self, UUID tribeId) {
      return handleTribeCombat(self, tribeId, true);
   }

   static TribeState getTribeStateForTime(KoboldEntity self) {
      long time = self.world.getOverworldClockTime();
      return time < 12000L ? TribeState.ACTIVE : TribeState.REST;
   }
}
