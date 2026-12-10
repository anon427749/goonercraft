package com.goonercraft.util;

import com.goonercraft.Main;
import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.EyeAndKoboldColor;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.entity.ai.NearestAttackableGirlGoal;
import com.goonercraft.entity.Action;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendBlocksPacket;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.jspecify.annotations.Nullable;

/**
 * <b>Role.</b> The kobold tribe system — all tribe state lives here:
 * tribes keyed by UUID ({@link KoboldManager.Tribe}), each holding members,
 * leader, color, state ({@link TribeState}), tasks ({@link KoboldTask}),
 * combatants, beds/chests, saved positions and the follow-mode flag. Used by
 * {@link KoboldEntity} AI and the dragon-staff
 * networking packets (Mine/FallTree/Claim/GetTribeUiValues/...).
 * <p>
 * <b>Persistence.</b> {@link com.goonercraft.save.TribesData} serializes all
 * tribes (members, saved positions, beds, chests, tasks with mining targets)
 * into the "tribes" world data and also reacts to block place/break (bed/chest
 * tracking) and hostile spawns (girl-targeting AI). {@link #clearAll} on world
 * close.
 * <p>
 * <b>Pitfalls.</b> Many lookups print "tribe not found" and return neutral
 * values — that is the intended fallback, not an error path to fix. Task
 * removal releases workers (gravity/clip/anchor restored) and re-sends the
 * block markers. The bed-count check (members <= beds/2) gates all work
 * commands.
 */
public class KoboldManager {
   static final int TRIBE_SPAWN_RADIUS = 4;
   private static final HashMap<UUID, KoboldManager.Tribe> TRIBES = new HashMap<>();
   static final Vec3[] SPAWN_OFFSETS = new Vec3[]{
      new Vec3(0.0, 0.0, 0.0), new Vec3(0.5, 0.0, 0.0), new Vec3(-0.5, 0.0, 0.0), new Vec3(0.0, 0.0, 0.5), new Vec3(0.0, 0.0, -0.5)
   };
   static HashMap<KoboldEntity, BlockPos[]> assignedBeds = new HashMap<>();

   public static void clearAll() {
      TRIBES.clear();
      assignedBeds.clear();
   }

   public static void spawnKoboldAt(Level world, Vec3 pos) {
      portSpawnGroup(world, world, pos);
   }

   /// Body of [#spawnKoboldAt]. The entities are created in `world` and added through `addTo`, which is the world-generation
   /// region when this runs from chunk generation (26.3 must not add entities to the live level from there).
   public static void portSpawnGroup(LevelAccessor addTo, Level world, Vec3 pos) {
      UUID tribeId = UUID.randomUUID();
      float[] speeds = new float[4];
      speeds[0] = 0.25F;

      for (int i = 1; i < speeds.length; i++) {
         speeds[i] = KoboldEntity.getRandomThrowDelay();
      }

      ArrayList kobolds = new ArrayList();

      for (float speed : speeds) {
         KoboldEntity kobold = KoboldEntity.createKoboldWithSpeed(world, tribeId, speed);
         kobolds.add(kobold);
      }

      EyeAndKoboldColor color = EyeAndKoboldColor.values()[Reference.RANDOM.nextInt(EyeAndKoboldColor.values().length)];
      KoboldManager.Tribe tribe = new KoboldManager.Tribe(tribeId, color, (KoboldEntity)kobolds.get(0), kobolds);
      TRIBES.put(tribeId, tribe);
      int i2 = 0;

      for (KoboldEntity kobold2 : (java.util.Collection<KoboldEntity>) (kobolds) ) {
         kobold2.setPos(pos.x + SPAWN_OFFSETS[i2].x, pos.y, pos.z + SPAWN_OFFSETS[i2].z);
         addTo.addFreshEntity(kobold2);
         i2++;
      }
   }

   public static boolean doesTribeExist(UUID tribeId) {
      return TRIBES.get(tribeId) != null;
   }

   public static void assignMaster(UUID tribeId, UUID playerUuid) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe != null) {
         tribe.setMasterPlayerUUID(playerUuid);
      }
   }

   public static void setTribeColor(UUID tribeId, EyeAndKoboldColor color) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe != null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " does already exist lol");
      } else {
         TRIBES.put(tribeId, new KoboldManager.Tribe(tribeId, color));
      }
   }

   public static boolean isBedAssigned(BlockPos bedPos) {
      for (Entry entry : assignedBeds.entrySet()) {
         BlockPos[] bedPair = (BlockPos[])entry.getValue();
         if (bedPair[0].equals(bedPos)) {
            return true;
         }

         if (bedPair[1].equals(bedPos)) {
            return true;
         }
      }

      return false;
   }

   public static BlockPos[] getBedForKobold(KoboldEntity kobold) {
      return assignedBeds.get(kobold);
   }

   public static void assignBed(KoboldEntity kobold, BlockPos bedPos) {
      Level world = kobold.level();
      BlockPos headPos = null;
      if (world.getBlockState(bedPos.north()).getBlock() instanceof BedBlock) {
         headPos = bedPos.north();
      }

      if (world.getBlockState(bedPos.east()).getBlock() instanceof BedBlock) {
         headPos = bedPos.east();
      }

      if (world.getBlockState(bedPos.south()).getBlock() instanceof BedBlock) {
         headPos = bedPos.south();
      }

      if (world.getBlockState(bedPos.west()).getBlock() instanceof BedBlock) {
         headPos = bedPos.west();
      }

      if (headPos == null) {
         System.out.println("bed @" + bedPos.toString() + " apparently doesn't have another half.. wtf");
      } else {
         assignedBeds.put(kobold, new BlockPos[]{bedPos, headPos});
      }
   }

   public static void setTribeLeader(KoboldEntity kobold) {
      assignedBeds.remove(kobold);
   }

   public static void setLeaderKobold(UUID tribeId, KoboldEntity kobold) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.leaderKobold = kobold;
      }
   }

   public static void addTribeMember(UUID tribeId, KoboldEntity kobold) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.addMember(kobold);
         TRIBES.replace(tribeId, tribe);
         kobold.getEntityData().set(KoboldEntity.TRIBE_ID, Optional.of(tribeId));
         if (!kobold.colorEditedManually) {
            kobold.getEntityData().set(KoboldEntity.CURRENT_ACTION, tribe.tribeColor.toString());
         }
      }
   }

   public static void triggerFastSexAction(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         KoboldEntity leader = tribe.leaderKobold;
         if (leader == null || leader.isRemoved()) {
            tribe.leaderKobold = tribe.getLeaderKobold();
         }
      }
   }

   public static void setTribeLeader(UUID tribeId, KoboldEntity kobold) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.setLeaderKobold(kobold);
         tribe.savePosition(kobold.getGirlId());
         if (tribe.leaderKobold != null && tribe.leaderKobold.getId() == kobold.getId()) {
            KoboldEntity oldLeader = tribe.getLeaderKobold();
            if (oldLeader != null) {
               tribe.leaderKobold = oldLeader;
            }
         }

         for (KoboldTask task : tribe.tasks) {
            task.addWorker(kobold);
         }

         if (!tribe.members.isEmpty()) {
            TRIBES.replace(tribeId, tribe);
         } else if (kobold.hasMaster()) {
            Player master = kobold.getMasterPlayer();
            if (master != null) {
               HashSet blocks = new HashSet();
               blocks.addAll(tribe.tribeBeds);
               blocks.addAll(tribe.tribeChests);

               for (KoboldTask task2 : tribe.tasks) {
                  blocks.addAll(task2.miningTargets);
               }

               PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, false), (ServerPlayer)master);
               master.sendSystemMessage(
                  Component.literal(
                     String.format(
                        "your %stribe %shas been %swiped out%s.", ChatFormatting.RED, ChatFormatting.WHITE, ChatFormatting.RED, ChatFormatting.WHITE
                     )
                  )
               );
            }
         }
      }
   }

   @Nullable
   public static KoboldEntity getTribeLeader(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return null;
      } else {
         return tribe.leaderKobold;
      }
   }

   public static boolean isTribeMember(UUID tribeId, KoboldEntity kobold) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return false;
      } else {
         return tribe.leaderKobold == null ? false : tribe.leaderKobold.getId() == kobold.getId();
      }
   }

   public static EyeAndKoboldColor getTribeColor(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return KoboldEntity.DEFAULT_BODY_COLOR;
      } else {
         return tribe.tribeColor;
      }
   }

   public static HashSet<BlockPos> getTribeBeds(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return new HashSet<>();
      } else {
         // jar-verified: the deobf once returned the chest set here (and vice versa
         // in getTribeChests), crossing the whole bed/chest bookkeeping
         return tribe.tribeBeds;
      }
   }

   public static void addTribeChest(UUID tribeId, BlockPos pos) {
      if (pos != null) {
         KoboldManager.Tribe tribe = TRIBES.get(tribeId);
         if (tribe == null) {
            System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         } else {
            tribe.tribeChests.add(pos);
         }
      }
   }

   public static void removeTribeChest(UUID tribeId, BlockPos pos) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.tribeChests.remove(pos);
      }
   }

   public static HashSet<BlockPos> getTribeChests(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return null;
      } else {
         return tribe.tribeChests;
      }
   }

   public static void addTribeBed(UUID tribeId, BlockPos pos) {
      if (pos != null) {
         KoboldManager.Tribe tribe = TRIBES.get(tribeId);
         if (tribe == null) {
            System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         } else {
            tribe.tribeBeds.add(pos);
         }
      }
   }

   public static void removeTribeBed(UUID tribeId, BlockPos pos) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.tribeBeds.remove(pos);
      }
   }

   public static HashSet<BlockPos> removeTaskAndGetBlocks(UUID tribeId, KoboldTask task) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return new HashSet<>();
      } else if (task != null) {
         tribe.removeTask(task);
         return task.miningTargets;
      } else {
         return new HashSet<>();
      }
   }

   public static HashSet<BlockPos> removeMiningTargetsFor(UUID tribeId, BlockPos pos) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return new HashSet<>();
      }

      KoboldTask taskToRemove = null;

      for (KoboldTask task : tribe.tasks) {
         if (task.miningTargets.contains(pos)) {
            taskToRemove = task;
            break;
         }
      }

      return removeTaskAndGetBlocks(tribeId, taskToRemove);
   }

   public static void addTask(UUID tribeId, KoboldTask task) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.addTask(task);
      }
   }

   public static void removeTaskForKobold(UUID tribeId, KoboldEntity kobold) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         KoboldTask taskToRemove = null;

         for (KoboldTask task : tribe.tasks) {
            if (task.hasWorker(kobold)) {
               taskToRemove = task;
            }
         }

         if (taskToRemove == null) {
            System.out.println("task of worker " + kobold.getGirlId() + " not found uwu");
         } else {
            tribe.removeTask(taskToRemove);
         }
      }
   }

   @Nullable
   public static Collection<KoboldTask> getTribeTasks(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return null;
      } else {
         return tribe.tasks;
      }
   }

   public static TribeState getTribeState(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return TribeState.REST;
      } else {
         return tribe.getState();
      }
   }

   public static void setTribeState(UUID tribeId, TribeState state) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.setState(state);
      }
   }

   public static int getTribeMemberCount(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return 0;
      } else {
         return tribe.getTribeId();
      }
   }

   public static List<KoboldEntity> getTribeMembersList(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return new ArrayList<>();
      } else {
         return tribe.members;
      }
   }

   public static void setTribeHome(UUID tribeId, BlockPos pos) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.setTribeHome(pos);
      }
   }

   @Nullable
   public static BlockPos getTribeHomePos(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return null;
      } else {
         return tribe.getTribeHome();
      }
   }

   public static HashSet<LivingEntity> getTribeTargets(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return new HashSet<>();
      } else {
         return tribe.getCombatants();
      }
   }

   public static void addCombatant(UUID tribeId, LivingEntity entity) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.addCombatant(entity);
      }
   }

   public static void removeCombatant(UUID tribeId, LivingEntity entity) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.removeCombatant(entity);
      }
   }

   public static boolean hasAssignedMaster(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return false;
      }

      for (KoboldEntity member : tribe.members) {
         if (member.getInteractionPlayerUUID() != null) {
            return true;
         }
      }

      return false;
   }

   public static boolean isTribeAlerted(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return false;
      } else {
         return tribe.followModeEnabled;
      }
   }

   public static void setTribeFollowMode(UUID tribeId, boolean enabled) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         tribe.followModeEnabled = enabled;
      }
   }

   @Nullable
   public static UUID getTribeUUID(UUID playerUuid) {
      if (playerUuid == null) {
         return null;
      }

      for (Entry entry : TRIBES.entrySet()) {
         KoboldManager.Tribe tribe = (KoboldManager.Tribe)entry.getValue();
         if ((tribe.getSavedPositions().size() != 0 || tribe.getTribeId() != 0) && playerUuid.equals(((KoboldManager.Tribe)entry.getValue()).getMasterPlayerUUID())) {
            return (UUID)entry.getKey();
         }
      }

      return null;
   }

   @Nullable
   public static UUID findTribeIdWith(UUID masterUuid) {
      KoboldManager.Tribe tribe = TRIBES.get(masterUuid);
      if (tribe == null) {
         System.out.println("tribe of UUID " + masterUuid.toString() + " not found uwu");
         return null;
      }

      List members = tribe.members;
      if (members.isEmpty()) {
         return null;
      }

      KoboldEntity firstMember = (KoboldEntity)members.get(0);
      if (!firstMember.hasMaster()) {
         return null;
      }

      String masterStr = (String)((KoboldEntity)members.get(0)).getEntityData().get(BaseGirlEntity.MASTER);
      return UUID.fromString(masterStr);
   }

   public static HashSet<BlockPos> getAllTribeBlocks(UUID tribeId) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      HashSet blocks = new HashSet();
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return blocks;
      }

      for (KoboldTask task : tribe.tasks) {
         blocks.addAll(task.miningTargets);
      }

      blocks.addAll(tribe.tribeBeds);
      blocks.addAll(tribe.tribeChests);
      return blocks;
   }

   public static HashMap<UUID, BlockPos> getTribeSavedPositions(UUID tribeId, Level world) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
         return new HashMap<>();
      }

      HashMap savedPositions = tribe.savedMemberPositions;
      ArrayList staleMemberIds = new ArrayList();

      for (Entry entry : (java.util.Set<Entry>) savedPositions.entrySet()) {
         BlockPos pos = (BlockPos)entry.getValue();
         UUID memberUuid = (UUID)entry.getKey();
         if (world.hasChunksAt(pos.offset(-5, -5, -5), pos.offset(5, 5, 5))) {
            AABB aabb = new AABB(Vec3.atLowerCornerOf(pos.subtract(new Vec3i(-3, -3, -3))), Vec3.atLowerCornerOf(pos.offset(3, 3, 3)));
            List koboldsNearby = world.getEntitiesOfClass(KoboldEntity.class, aabb);
            boolean hasKobold = false;

            for (KoboldEntity kobold : (java.util.Collection<KoboldEntity>) (koboldsNearby) ) {
               if (memberUuid.equals(kobold.getGirlId())) {
                  hasKobold = true;
                  break;
               }
            }

            if (!hasKobold) {
               staleMemberIds.add(memberUuid);
            }
         }
      }

      tribe.savedMemberPositions = savedPositions;
      return savedPositions;
   }

   public static void setTribeHomeForMember(UUID tribeId, UUID memberUuid, BlockPos homePos) {
      KoboldManager.Tribe tribe = TRIBES.get(tribeId);
      if (tribe == null) {
         System.out.println("tribe of UUID " + tribeId.toString() + " not found uwu");
      } else {
         KoboldManager.setTribeHome(memberUuid, homePos);
      }
   }

   /**
 * <b>Role.</b> A single tribe's mutable state inside {@link KoboldManager}:
 * master player, leader kobold, members, color, {@link TribeState}, tasks,
 * combatants (hostile mobs the tribe is fighting), registered beds/chests and
 * saved member positions. Methods are only called through {@link KoboldManager}
 * statics.
 * <p>
 * <b>Pitfalls.</b> {@link #getTribeId()} counts *distinct girl UUIDs* (members +
 * saved positions) — it is the value used by the bed-count gate, not the member
 * list size. {@link #removeTask} restores every worker's physics and re-sends
 * the removed mining targets as un-highlight markers. {@link #addMember} drops
 * stale entries with the same girl id (a kobold re-joining after a reload).
 */
public static class Tribe {
      UUID masterPlayerUUID;
      KoboldEntity leaderKobold;
      List<KoboldEntity> members;
      EyeAndKoboldColor tribeColor;
      TribeState state = TribeState.REST;
      BlockPos tribeHome = null;
      Collection<KoboldTask> tasks = new ArrayList<>();
      HashSet<LivingEntity> combatants = new HashSet<>();
      HashSet<BlockPos> tribeBeds = new HashSet<>();
      HashSet<BlockPos> tribeChests = new HashSet<>();
      HashMap<UUID, BlockPos> savedMemberPositions = new HashMap<>();
      boolean followModeEnabled = false;

      public Tribe(UUID tribeUUID, EyeAndKoboldColor tribeColor, KoboldEntity leaderKobold, List<KoboldEntity> members) {
         this.tribeColor = tribeColor;
         this.leaderKobold = leaderKobold;
         this.members = members;
      }

      public Tribe(UUID tribeUUID, EyeAndKoboldColor tribeColor) {
         this.tribeColor = tribeColor;
         this.members = new ArrayList<>();
      }

      public void setMasterPlayerUUID(UUID uuid) {
         this.masterPlayerUUID = uuid;
      }

      public UUID getMasterPlayerUUID() {
         return this.masterPlayerUUID;
      }

      public void removeTask(KoboldTask task) {
         if (this.tasks.contains(task)) {
            for (KoboldEntity worker : task.workers) {
               worker.setCurrentAction(Action.NULL);
               worker.setNoGravity(false);
               worker.noPhysics = false;
               worker.getEntityData().set(BaseGirlEntity.IS_ANCHORED, false);
            }

            this.tasks.remove(task);
            if (!task.miningTargets.isEmpty() && this.masterPlayerUUID != null) {
               ServerPlayer master = PortSide.server() == null ? null : PortSide.server().getPlayerList().getPlayer(this.masterPlayerUUID);
               if (master != null) {
                  PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(task.miningTargets, false), master);
               }
            }
         }
      }

      public HashMap<UUID, BlockPos> getSavedPositions() {
         return this.savedMemberPositions;
      }

      public void setTribeHomePos(UUID memberUuid, BlockPos pos) {
         this.savedMemberPositions.put(memberUuid, pos);
      }

      public void savePosition(UUID memberUuid) {
         this.savedMemberPositions.remove(memberUuid);
      }

      public void removeCombatant(LivingEntity entity) {
         this.combatants.remove(entity);
      }

      public void addCombatant(LivingEntity entity) {
         this.combatants.add(entity);
      }

      public HashSet<LivingEntity> getCombatants() {
         return this.combatants;
      }

      public int getTribeId() {
         HashSet distinctIds = new HashSet();

         for (KoboldEntity member : this.members) {
            distinctIds.add(member.getGirlId());
         }

         for (Entry entry : this.savedMemberPositions.entrySet()) {
            distinctIds.add(entry.getKey());
         }

         return distinctIds.size();
      }

      public BlockPos getTribeHome() {
         return this.tribeHome;
      }

      public void setTribeHome(BlockPos pos) {
         this.tribeHome = pos;
      }

      public void addTask(KoboldTask task) {
         this.tasks.add(task);
      }

      public TribeState getState() {
         return this.state;
      }

      public void setState(TribeState state) {
         this.state = state;
      }

      public void addMember(KoboldEntity kobold) {
         if (!this.members.contains(kobold)) {
            UUID girlId = kobold.getGirlId();
            ArrayList staleMembers = new ArrayList();

            for (KoboldEntity member : this.members) {
               if (member.getGirlId().equals(girlId)) {
                  staleMembers.add(member);
               }
            }

            for (KoboldEntity stale : (java.util.Collection<KoboldEntity>) (staleMembers) ) {
               Main.LOGGER.warn(String.format("Removed old entry of kobold called %s with UUID %s owned by %s", stale.getDisplayNameText(), stale.getGirlId(), this.masterPlayerUUID));
               this.setLeaderKobold(stale);
            }

            this.members.add(kobold);
         }
      }

      public void setLeaderKobold(KoboldEntity kobold) {
         this.members.remove(kobold);
      }

      KoboldEntity getLeaderKobold() {
         KoboldEntity fastest = null;

         for (KoboldEntity member : this.members) {
            if (!member.isRemoved()) {
               if (fastest == null) {
                  fastest = member;
               } else {
                  float fastestSpeed = (Float)fastest.getEntityData().get(KoboldEntity.KOBOLD_SIZE);
                  float memberSpeed = (Float)member.getEntityData().get(KoboldEntity.KOBOLD_SIZE);
                  if (memberSpeed < fastestSpeed) {
                     fastest = member;
                  }
               }
            }
         }

         return fastest;
      }

   }

   /**
 * <b>Role.</b> Tribe block/combat events for {@link KoboldManager}: blocks
 * players from sleeping in assigned kobold beds, tracks bed/chest placement and
 * breaking against the tribe sets (with marker echoes to the master), and gives
 * zombies/skeletons/spiders a girl-targeting AI goal. The tribes are saved by
 * {@link com.goonercraft.save.TribesData} ({@link KoboldManager#readSaved} /
 * {@link KoboldManager#writeSaved}).
 */
public static class TribeEvents {
      @SubscribeEvent
      public void onPlayerSleepInBed(CanPlayerSleepEvent event) {
         if (KoboldManager.isBedAssigned(event.getPos())) {
            event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
         }
      }

      @SubscribeEvent
      public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
         BlockPos pos = event.getPos();
         BlockState state = event.getState();
         LevelAccessor world = event.getLevel();
         if (!world.isClientSide()) {
            if (state.getBlock() instanceof ChestBlock) {
               // 1.12 compared BlockChest.chestType (normal / trapped): those are separate blocks, so compare the blocks
               Block chestType = world.getBlockState(pos).getBlock();
               BlockPos pairedPos = null;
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

               if (pairedPos != null) {
                  for (Entry entry : KoboldManager.TRIBES.entrySet()) {
                     KoboldManager.Tribe tribe = (KoboldManager.Tribe)entry.getValue();
                     if (tribe.tribeBeds.contains(pairedPos)) {
                        tribe.tribeBeds.add(pos);
                        UUID masterUuid = KoboldManager.findTribeIdWith((UUID)entry.getKey());
                        if (masterUuid != null) {
                           ServerPlayer master = (ServerPlayer)world.getPlayerByUUID(masterUuid);
                           if (master != null) {
                              PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(pos, true), master);
                           }
                        }
                     }
                  }
               }
            }
         }
      }

      @SubscribeEvent
      public void onEntityJoinWorld(EntityJoinLevelEvent event) {
         Entity entity = event.getEntity();
         if (entity instanceof Zombie) {
            Zombie zombie = (Zombie)entity;
            zombie.targetSelector.addGoal(3, new NearestAttackableGirlGoal(zombie, true, false));
         }

         if (entity instanceof AbstractSkeleton) {
            AbstractSkeleton skeleton = (AbstractSkeleton)entity;
            skeleton.targetSelector.addGoal(3, new NearestAttackableGirlGoal(skeleton, true, false));
         }

         if (entity instanceof Spider) {
            Spider spider = (Spider)entity;
            spider.targetSelector.addGoal(3, new NearestAttackableGirlGoal(spider, true, true));
         }
      }

      @SubscribeEvent
      public void onBlockBreak(BreakBlockEvent event) {
         BlockPos pos = event.getPos();
         LevelAccessor world = event.getLevel();
         if (!world.isClientSide()) {
            BlockState state = world.getBlockState(pos);
            Block block = state.getBlock();
            if (block instanceof ChestBlock) {
               for (Entry entry : KoboldManager.TRIBES.entrySet()) {
                  KoboldManager.Tribe tribe = (KoboldManager.Tribe)entry.getValue();
                  if (tribe.tribeBeds.contains(pos)) {
                     tribe.tribeBeds.remove(pos);
                     UUID masterUuid = KoboldManager.findTribeIdWith((UUID)entry.getKey());
                     if (masterUuid != null) {
                        ServerPlayer master = (ServerPlayer)world.getPlayerByUUID(masterUuid);
                        if (master != null) {
                           PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(pos, false), master);
                        }
                     }
                  }
               }
            }

            if (block instanceof BedBlock) {
               for (Entry entry2 : KoboldManager.TRIBES.entrySet()) {
                  KoboldManager.Tribe tribe2 = (KoboldManager.Tribe)entry2.getValue();
                  if (tribe2.tribeChests.contains(pos)) {
                     BlockPos pairedPos = WorldUtils.getStatePos(pos, state);
                     tribe2.tribeChests.remove(pos);
                     tribe2.tribeChests.remove(pairedPos);
                     UUID masterUuid2 = KoboldManager.findTribeIdWith((UUID)entry2.getKey());
                     if (masterUuid2 != null) {
                        ServerPlayer master2 = (ServerPlayer)world.getPlayerByUUID(masterUuid2);
                        if (master2 != null) {
                           HashSet blocks = new HashSet();
                           blocks.add(pos);
                           blocks.add(pairedPos);
                           PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, false), master2);
                        }
                     }
                  }
               }
            }
         }
      }

   }

   /// The saved tribes (`data/goonercraft/tribes.dat`, [com.goonercraft.save.TribesData]). The layout is string-indexed
   /// (`tribeId0`, `<tribeId>member0pos`, `<tribeId>0taskKind`, ...): read and write must stay in lockstep;
   /// [#readNBTValue] consumes (empties) keys as it reads, so a re-read of the same compound returns nothing.
      static String readNBTValue(String key, CompoundTag nbt) {
         String value = nbt.getStringOr(key, "");
         nbt.putString(key, "");
         return value;
      }

      public static void readSaved(CompoundTag nbt) {
         int i = 0;

         label73:
         while (true) {
            String tribeIdStr = readNBTValue("tribeId" + i, nbt);
            if ("".equals(tribeIdStr)) {
               return;
            }

            UUID tribeUuid = UUID.fromString(tribeIdStr);
            EyeAndKoboldColor color = EyeAndKoboldColor.valueOf(readNBTValue("tribeColor" + i, nbt));
            KoboldManager.setTribeColor(tribeUuid, color);
            String masterStr = readNBTValue("tribeMaster" + i, nbt);
            if (!"".equals(masterStr)) {
               KoboldManager.assignMaster(tribeUuid, UUID.fromString(masterStr));
            }

            int i2 = 0;

            while (true) {
               String memberPosStr = readNBTValue(tribeUuid.toString() + "member" + i2 + "pos", nbt);
               if ("".equals(memberPosStr)) {
                  break;
               }

               String memberIdStr = readNBTValue(tribeUuid.toString() + "member" + i2 + "id", nbt);
               if ("".equals(memberIdStr)) {
                  break;
               }

               String[] parts = memberPosStr.split("\\|");
               BlockPos pos = new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
               UUID memberUuid = UUID.fromString(memberIdStr);
               KoboldManager.setTribeHomeForMember(tribeUuid, memberUuid, pos);
               i2++;
            }

            int i3 = 0;

            while (true) {
               String bedStr = readNBTValue(tribeUuid.toString() + "bed" + i3, nbt);
               if ("".equals(bedStr)) {
                  int i4 = 0;

                  while (true) {
                     String chestStr = readNBTValue(tribeUuid.toString() + "chest" + i4, nbt);
                     if ("".equals(chestStr)) {
                        int i5 = 0;

                        while (true) {
                           String taskKind = readNBTValue(tribeUuid.toString() + i5 + "taskKind", nbt);
                           if ("".equals(taskKind)) {
                              i++;
                              continue label73;
                           }

                           String facingStr = readNBTValue(tribeUuid.toString() + i5 + "facing", nbt);
                           Direction facing = Direction.NORTH;
                           if (!"".equals(facingStr)) {
                              facing = Direction.byName(facingStr);
                           }

                           String taskPosStr = readNBTValue(tribeUuid.toString() + i5 + "pos", nbt);
                           String[] taskParts = taskPosStr.split("\\|");
                           BlockPos taskPos = new BlockPos(Integer.parseInt(taskParts[0]), Integer.parseInt(taskParts[1]), Integer.parseInt(taskParts[2]));
                           HashSet targetBlocks = new HashSet();
                           int i6 = 0;

                           while (true) {
                              String blockStr = readNBTValue(tribeUuid.toString() + i5 + "block" + i6, nbt);
                              if ("".equals(blockStr)) {
                                 KoboldManager.addTask(tribeUuid, new KoboldTask(taskPos, KoboldTask.TaskType.valueOf(taskKind), targetBlocks, facing));
                                 i5++;
                                 break;
                              }

                              String[] blockParts = blockStr.split("\\|");
                              BlockPos blockPos = new BlockPos(Integer.parseInt(blockParts[0]), Integer.parseInt(blockParts[1]), Integer.parseInt(blockParts[2]));
                              targetBlocks.add(blockPos);
                              i6++;
                           }
                        }
                     }

                     String[] chestParts = chestStr.split("\\|");
                     BlockPos chestPos = new BlockPos(Integer.parseInt(chestParts[0]), Integer.parseInt(chestParts[1]), Integer.parseInt(chestParts[2]));
                     KoboldManager.addTribeChest(tribeUuid, chestPos);
                     i4++;
                  }
               }

               String[] bedParts = bedStr.split("\\|");
               BlockPos bedPos2 = new BlockPos(Integer.parseInt(bedParts[0]), Integer.parseInt(bedParts[1]), Integer.parseInt(bedParts[2]));
               KoboldManager.addTribeBed(tribeUuid, bedPos2);
               i3++;
            }
         }
      }

      public static void writeSaved(CompoundTag nbt) {
         int i = 0;

         for (Entry entry : KoboldManager.TRIBES.entrySet()) {
            KoboldManager.Tribe tribe = (KoboldManager.Tribe)entry.getValue();
            UUID tribeUuid = (UUID)entry.getKey();
            UUID masterUuid = tribe.getMasterPlayerUUID();
            nbt.putString("tribeId" + i, tribeUuid.toString());
            nbt.putString("tribeColor" + i, tribe.tribeColor.toString());
            if (masterUuid != null) {
               nbt.putString("tribeMaster" + i, masterUuid.toString());
            }

            int i2 = 0;
            HashSet seenMemberIds = new HashSet();

            for (KoboldEntity member : tribe.members) {
               if (!member.isRemoved()) {
                  BlockPos memberPos = member.blockPosition();
                  UUID memberUuid = member.getGirlId();
                  nbt.putString(
                     tribeUuid.toString() + "member" + i2 + "pos", memberPos.getX() + "|" + memberPos.getY() + "|" + memberPos.getZ()
                  );
                  nbt.putString(tribeUuid.toString() + "member" + i2 + "id", memberUuid.toString());
                  seenMemberIds.add(memberUuid);
                  i2++;
               }
            }

            for (Entry entry2 : tribe.savedMemberPositions.entrySet()) {
               UUID memberUuid2 = (UUID)entry2.getKey();
               BlockPos savedPos = (BlockPos)entry2.getValue();
               if (!seenMemberIds.contains(memberUuid2)) {
                  nbt.putString(
                     tribeUuid.toString() + "member" + i2 + "pos", savedPos.getX() + "|" + savedPos.getY() + "|" + savedPos.getZ()
                  );
                  nbt.putString(tribeUuid.toString() + "member" + i2 + "id", memberUuid2.toString());
                  seenMemberIds.add(memberUuid2);
                  i2++;
               }
            }

            int i3 = 0;

            // jar-verified: the deobf wrote chests under "bed" keys and beds under
            // "chest" keys (crossed); the original writes the addTribeBed set as
            // "bed" and the addTribeChest set as "chest"
            for (BlockPos bedPos : tribe.tribeBeds) {
               nbt.putString(tribeUuid.toString() + "bed" + i3, bedPos.getX() + "|" + bedPos.getY() + "|" + bedPos.getZ());
               i3++;
            }

            int i4 = 0;

            for (BlockPos chestPos : tribe.tribeChests) {
               nbt.putString(tribeUuid.toString() + "chest" + i4, chestPos.getX() + "|" + chestPos.getY() + "|" + chestPos.getZ());
               i4++;
            }

            int i5 = 0;

            for (KoboldTask task : tribe.tasks) {
               nbt.putString(tribeUuid.toString() + i5 + "taskKind", task.taskType.toString());
               nbt.putString(tribeUuid.toString() + i5 + "pos", task.targetPos.getX() + "|" + task.targetPos.getY() + "|" + task.targetPos.getZ());
               nbt.putString(tribeUuid.toString() + i5 + "facing", task.facing.getName());
               int i6 = 0;

               for (BlockPos targetPos : task.miningTargets) {
                  nbt.putString(
                     tribeUuid.toString() + i5 + "block" + i6, targetPos.getX() + "|" + targetPos.getY() + "|" + targetPos.getZ()
                  );
                  i6++;
               }

               i5++;
            }

            i++;
         }

      }
}
