package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyBClient;
import com.goonercraft.Main;
import com.goonercraft.client.gui.GalathFlightHud;
import com.goonercraft.compat.PortSide;
import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.SetPlayerCamPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.networking.SpawnEnergyBallParticlesPacket;
import com.goonercraft.save.HivesData;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.util.ThreadNames;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;

/**
 * Event handlers for the Galath fight/taming lifecycle: replaces wither
 * skeleton/blaze spawns near hives with wild Galaths
 * ({@code canSpawn}), jump = flight boost while riding ({@code onKeyInput}),
 * unmount resets ({@code onMount}), death is intercepted — wild girls
 * enter the knockout + "corrupt her" broadcast, tamed girls de-summon to
 * the coin ({@code onLivingDeath}), player respawn mid-scene resets the
 * girl ({@code onRespawn}), the SUMMON_SKELETON energy balls are rendered
 * as growing dragons ({@code onRenderWorldLast}), and waking up with a
 * tamed Galath spawns the morning-blowjob scene when the bed has free
 * space ({@code onWake}, see {@link #spawnStructure(World, BlockPos, EnumFacing)}).
 */
public class GalathEvents {
   public GalathEvents() {
      // The 1.12 @SideOnly(CLIENT) handlers of this class (key input, world rendering) live in PortFamilyBClient.
      if (PortSide.isClientDist()) {
         PortFamilyBClient.portRegisterHandlers();
      }
   }

   boolean hasRidingPlayer(GalathEntity galath) {
      return galath.getRidingPlayer() != null;
   }

   /// Old `LivingSpawnEvent.CheckSpawn`: a fortress's wither skeleton or blaze spawn far from any Galath became a wild
   /// Galath. Off: she lives in her arena now (story/GalathArena), one per world.
   static final boolean FORTRESS_SPAWNS = false;

   @SubscribeEvent(priority = EventPriority.LOWEST)
   public void canSpawn(MobSpawnEvent.PositionCheck event) {
      if (!FORTRESS_SPAWNS) {
         return;
      }

      MobSpawnEvent.PositionCheck.Result result = event.getResult();
      if (result != MobSpawnEvent.PositionCheck.Result.FAIL) {
         if (event.getSpawner() == null) {
            Entity entity = event.getEntity();
            if (entity instanceof WitherSkeleton || entity instanceof Blaze) {
               BlockPos pos = entity.blockPosition();
               Level world = entity.level();
               if (GalathEntity.isNearHive(pos, world)) {
                  event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
                  HivesData.addHivePosition(pos, HivesData.hivePositions);
                  GalathEntity galath = new GalathEntity(world);
                  galath.setPositionAndUpdate(pos.getX(), pos.getY(), pos.getZ());
                  world.addFreshEntity(galath);
               }
            }
         }
      }
   }

   /// Key in a player's persistent data: he got off a flying girl and his next landing doesn't hurt.
   static final String SAFE_DROP = "goonercraft:safe_drop";

   /// SERVER: he just got off a girl in the air (Galath, Amalyth): the fall to the ground costs him nothing.
   public static void safeDrop(Player player) {
      player.getPersistentData().putBoolean(SAFE_DROP, true);
   }

   @SubscribeEvent
   public void onFall(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
      if (event.getEntity() instanceof Player player && player.getPersistentData().getBooleanOr(SAFE_DROP, false)) {
         player.getPersistentData().remove(SAFE_DROP);
         event.setDamageMultiplier(0.0F);
      }
   }

   @SubscribeEvent
   public void onMount(EntityMountEvent event) {
      if (!event.isMounting()) {
         Entity entity = event.getEntityBeingMounted();
         if (entity instanceof GalathEntity) {
            if (entity.level().isClientSide()) {
               GalathFlightHud.startFadeOut();
            } else {
               ((GalathEntity)entity).resetInteractionState();
            }
         }
      }
   }

   @SubscribeEvent(priority = EventPriority.HIGH)
   public void onLivingDeath(LivingDeathEvent event) {
      Entity entity = event.getEntity();
      if (entity instanceof ServerPlayer victim) {   // dying in her grip: she lets go, or he respawns locked in a scene
         for (GalathEntity holder : victim.level().getEntitiesOfClass(GalathEntity.class, victim.getBoundingBox().inflate(32.0))) {
            if (victim.getUUID().equals(holder.getInteractionPlayerUUID())) {
               holder.releaseVictim(victim);
            }
         }
      }

      if (entity instanceof GalathEntity) {
         if (!event.getSource().is(DamageTypes.FELL_OUT_OF_WORLD)) {
            GalathEntity galath = (GalathEntity)entity;
            if (!galath.returnedToCoin) {
               if (!entity.level().isClientSide()) {
                  if (!galath.hasMaster()) {
                     // 1.12 passed `getCombatTracker().getFighter()`, i.e. the entity itself.
                     galath.sendTrackingMessage(galath);
                  } else {
                     // killed: she fades out as into her horn, but she is gone for good (her horn is empty now)
                     GalathOwnersData.markLost(galath.getMasterUUID());
                     if (galath.getMasterPlayer() instanceof ServerPlayer master) {
                        master.sendSystemMessage(net.minecraft.network.chat.Component.translatable("galath.horn.died").withStyle(net.minecraft.ChatFormatting.RED));
                     }

                     GalathCoinItem.sendBack(galath);   // her desummon plays out, then she is gone (GalathEntity#tickReturn)
                     PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket(galath.getGirlId(), GalathOwnersData.getManglelieOwnerOf(galath)), galath);
                     galath.returnedToCoin = true;
                  }

                  galath.setHealth(1.0F);
                  event.setCanceled(true);
               }
            }
         }
      }
   }

   @SubscribeEvent
   public void onRespawn(PlayerRespawnEvent event) {
      ServerPlayer player = (ServerPlayer)event.getEntity();
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), player);
      BaseGirlEntity girl = BaseGirlEntity.getGirlByUUID(player.getUUID(), Boolean.valueOf(true));
      if (girl instanceof GalathEntity) {
         GalathEntity galath = (GalathEntity)girl;
         galath.setTargetEntity(null);
         ResetGirlPacket.Handler.resetGirl(girl);
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), player);
         girl.setCurrentAction((Action)null);
         if (galath.flightAction != null) {
            galath.flightAction.updateFlight(galath);
            galath.flightAction = null;
         }
      }
   }

      /**
    * SERVER: checks the bed-side space requirement for the morning blowjob —
    * the block south/east/north/west of the bed head (and one above) must be
    * free of solid blocks, else the scene cannot spawn.
    */
   boolean spawnStructure(Level world, BlockPos pos, Direction facing) {
      if (facing == Direction.NORTH) {
         pos = pos.west();
         if (this.isValidFlightBlock(world, pos)) {
            return false;
         } else if (this.isValidFlightBlock(world, pos.above())) {
            return false;
         } else {
            return this.isValidFlightBlock(world, pos.south()) ? false : !this.isValidFlightBlock(world, pos.south().above());
         }
      } else if (facing == Direction.WEST) {
         pos = pos.south();
         if (this.isValidFlightBlock(world, pos)) {
            return false;
         } else if (this.isValidFlightBlock(world, pos.above())) {
            return false;
         } else {
            return this.isValidFlightBlock(world, pos.east()) ? false : !this.isValidFlightBlock(world, pos.east().above());
         }
      } else if (facing == Direction.SOUTH) {
         pos = pos.east();
         if (this.isValidFlightBlock(world, pos)) {
            return false;
         } else if (this.isValidFlightBlock(world, pos.above())) {
            return false;
         } else {
            return this.isValidFlightBlock(world, pos.north()) ? false : !this.isValidFlightBlock(world, pos.north().above());
         }
      } else if (facing == Direction.EAST) {
         pos = pos.north();
         if (this.isValidFlightBlock(world, pos)) {
            return false;
         } else if (this.isValidFlightBlock(world, pos.above())) {
            return false;
         } else {
            return this.isValidFlightBlock(world, pos.west()) ? false : !this.isValidFlightBlock(world, pos.west().above());
         }
      } else {
         Main.LOGGER.error("Weird bed orientation, when checking for space next to bed, on galaths morning blowjob animation: " + facing.getName());
         return false;
      }
   }

   boolean isValidFlightBlock(Level world, BlockPos pos) {
      Block block = world.getBlockState(pos).getBlock();

      for (Class blockClass : GalathEntity.NON_SOLID_BLOCK_CLASSES) {
         if (blockClass.isInstance(block)) {
            return false;
         }
      }

      return true;
   }

   /// Her morning visit: one night in five ([#MORNING_CHANCE]) that he lies down with her horn on him, her Galath and
   /// her Manglelie his (in the horn, or out and near him), they come to his bed: from the horn he hears them come
   /// out as he falls asleep, and when he wakes their scene starts. Players waiting for it, by id.
   static final float MORNING_CHANCE = 0.2F;
   static final java.util.Set<java.util.UUID> MORNING = new java.util.HashSet<>();
   /// Dev: his next night brings it for sure.
   public static final java.util.Set<java.util.UUID> MORNING_FORCE = new java.util.HashSet<>();
   /// Players to lay into the scene's spot on the next tick (waking up stands him beside the bed first): {spot, yaw}.
   static final java.util.Map<java.util.UUID, Object[]> MORNING_PLACE = new java.util.HashMap<>();

   @SubscribeEvent(priority = EventPriority.LOWEST)
   public void onTrySleep(net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent event) {
      if (!(event.getEntity() instanceof ServerPlayer player) || event.getProblem() != null) {
         return;
      }

      MORNING.remove(player.getUUID());
      // her horn anywhere on him (by item: his horn carries data, a stack compare missed it)
      boolean horn = player.getInventory().contains(stack -> stack.getItem() == GalathCoinItem.GALATH_COIN);
      if (!horn || !GalathOwnersData.hasOwner(player.getUUID()) || !GalathOwnersData.isManglelieOwned(player.getUUID())) {
         return;
      }

      BaseGirlEntity out = BaseGirlEntity.getServerGirlEntity(GalathOwnersData.getOwnerOf(player));
      if (out != null && (out.level() != player.level() || out.distanceTo(player) > 16.0F)) {
         return;   // out, but somewhere else
      }

      if (!MORNING_FORCE.remove(player.getUUID()) && player.getRandom().nextFloat() >= MORNING_CHANCE) {
         return;
      }

      MORNING.add(player.getUUID());
      if (out == null) {   // from her horn: he hears them come out
         player.level().playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.RESPAWN_ANCHOR_CHARGE,
            net.minecraft.sounds.SoundSource.NEUTRAL, 0.7F, 0.7F);
         player.level().playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.BEACON_ACTIVATE,
            net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 1.2F);
      }
   }

   /// SERVER: lays a waking player into her morning scene's spot one tick after he woke (see [#MORNING_PLACE]).
   @SubscribeEvent
   public void onMorningTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
      if (MORNING_PLACE.isEmpty()) {
         return;
      }

      for (java.util.Map.Entry<java.util.UUID, Object[]> entry : new java.util.ArrayList<>(MORNING_PLACE.entrySet())) {
         MORNING_PLACE.remove(entry.getKey());
         ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
         if (player != null) {
            Vec3 spot = (Vec3)entry.getValue()[0];
            float yaw = (Float)entry.getValue()[1];
            player.teleportTo(spot.x, spot.y, spot.z);
            PacketHandler.networkWrapper.sendTo(new SetPlayerCamPacket(-10.0F, yaw + 180.0F + 5.0F, 0), player);
         }
      }
   }

   @SubscribeEvent
   public void onWake(PlayerWakeUpEvent event) {
      Player player = event.getEntity();
      if (!player.level().isClientSide()) {
         if (MORNING.remove(player.getUUID()) && GalathOwnersData.isManglelieOwned(player.getUUID())) {
            Vec3 pos = player.position();
            BlockPos blockPos = BlockPos.containing(pos);
            Direction facing = player.level().getBlockState(blockPos).getValue(HorizontalDirectionalBlock.FACING);
            if (!this.spawnStructure(player.level(), blockPos, facing)) {
               player.sendSystemMessage(
                  Component.literal(
                     String.format(
                        "%sFor Galath and Manglelie to %swake you up with a blowjob%s, you have to provide enough space to the %sright side%s of your bed. This includes the %stop and bottom half%s of the bed.",
                        ChatFormatting.GRAY,
                        ChatFormatting.DARK_RED,
                        ChatFormatting.GRAY,
                        ChatFormatting.DARK_RED,
                        ChatFormatting.GRAY,
                        ChatFormatting.DARK_RED,
                        ChatFormatting.GRAY
                     )
                  )
               );
            } else {
               float yaw;
               switch (player.level().getBlockState(blockPos).getValue(HorizontalDirectionalBlock.FACING)) {
                  case NORTH:
                     yaw = 180.0F;
                     break;
                  case EAST:
                     yaw = -90.0F;
                     break;
                  case WEST:
                     yaw = 90.0F;
                     break;
                  default:
                     yaw = 0.0F;
               }

               Vec3 spawnPos = new Vec3(blockPos.getX() + 0.5, blockPos.getY(), blockPos.getZ() + 0.5);
               UUID ownerUuid = GalathOwnersData.getOwnerOf(player);
               if (ownerUuid != null) {
                  GalathOwnersData.updateMangleliePartner((GalathEntity)BaseGirlEntity.getServerGirlEntity(ownerUuid));
               }

               GalathEntity galath = new GalathEntity(player.level(), player, pos, true);
               galath.setPositionAndUpdate(pos.x, pos.y, pos.z);
               player.level().addFreshEntity(galath);
               GalathOwnersData.grantOwnership(player, galath);
               GalathOwnersData.restorePregnancy(player.getUUID(), galath);
               galath.canStartPussyLicking();
               galath.setTargetPosition(spawnPos);
               galath.setYawRotation(yaw);
               galath.setAnchored(true);
               galath.setInteractionPlayerUUID(player.getUUID());
               galath.scenes().start(galath.morningBlowjobScene());
               PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
               // on the next tick (waking stands him up beside the bed first); half a second later he was seen standing
               // up, then pulled back down into the bed
               MORNING_PLACE.put(player.getUUID(), new Object[]{spawnPos, yaw});
            }
         }
      }
   }

}
