package com.goonercraft.entity;

import static com.goonercraft.entity.GalathEntity.*;
import com.goonercraft.Main;
import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.PathUtils;
import com.goonercraft.util.TrigMath;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// Galath tamed (she has a master: the coin's owner): riding and boosting, following him or Manglelie, wandering,
/// hugging Manglelie, the morning blowjob, the coin given and bound, the master's right-click menu, and the ends of
/// the rape / corrupt scenes she has with him.
final class GalathCompanion {
   private GalathCompanion() {
   }

   static void handleTamedCorruptCum(GalathEntity galath) {
      if (!galath.level().isClientSide()) {
         if (galath.getCurrentAction() == Action.CORRUPT_CUM) {
            if (galath.actionTicks() >= 30) {
               galath.setAnchored(false);
               galath.setCurrentAction(Action.NULL);
               Player player = galath.getPlayerEntity();
               galath.setInteractionPlayerUUID(null);
               if (player != null) {
                  player.teleportTo(player.getX(), Math.ceil(player.getY()) + 1.0, player.getZ());
                  PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), (ServerPlayer)player);
               }
            }
         }
      }
   }

   /**
    * SERVER: ends the rape scene — 28 ticks into RAPE_CUM she un-anchors,
    * resets to NULL and releases the player (positioned on solid ground with
    * movement restored).
    */
   static void handleRapeCum(GalathEntity galath) {
      if (!galath.level().isClientSide()) {
         if (galath.getCurrentAction() == Action.RAPE_CUM) {
            if (galath.actionTicks() >= 28) {
               galath.setAnchored(false);
               galath.setCurrentAction(Action.NULL);
               Player player = galath.getPlayerEntity();
               galath.setInteractionPlayerUUID(null);
               if (player != null) {
                  player.teleportTo(player.getX(), Math.ceil(player.getY()) + 1.0, player.getZ());
                  PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), (ServerPlayer)player);
               }
            }
         }
      }
   }

   /**
    * SERVER: tamed per-tick systems — soft fall damping, riding-player yaw
    * sync, the carry camera pitch, the boost impulse, wing/effect flags, and
    * the rape/corrupt scene enders ({@link #handleRapeCum(galath)},
    * {@link #handleTamedCorruptCum(galath)}).
    */
   static void tickTamed(GalathEntity galath) {
      Vec3 motion = galath.getDeltaMovement();
      if (!galath.isInWater() && !galath.isNoGravity() && motion.y < 0.0 && galath.getCurrentAction() != Action.MASTERBATE) {
         galath.setDeltaMovement(motion.x, motion.y * 0.4F, motion.z);
      }

      syncRiderYaw(galath);
      galath.updateFlightTilt();
      lookAtMaster(galath);
      tickBoost(galath);
      galath.updateNudeState();
      handleTamedCorruptCum(galath);
      handleRapeCum(galath);
      if (galath.getTargetEntity() == null) {
         galath.renderSword = false;
      }
   }

   static void updateRiddenGravity(GalathEntity galath) {
      if (!galath.level().isClientSide()) {   // the server's flag reaches the client as entity data
         galath.setNoGravity(galath.getRidingPlayer() != null || galath.companionFlying || galath.getTargetEntity() != null);
      }
   }

   /// SERVER, every tick while he rides her: she flies as Amalyth does ([RiddenFlight]: where he looks, WASD, Ctrl
   /// faster, momentum), her body turning after his look; her boost (Space, her flight HUD's charges) kicks her along
   /// his look on the beat of its big wing stroke.
   static void tickBoost(GalathEntity galath) {
      if (galath.level().isClientSide()) {
         return;
      }

      galath.boostGap = Math.max(0, galath.boostGap - 1);
      if (!(galath.getRidingPlayer() instanceof net.minecraft.server.level.ServerPlayer rider)) {
         galath.boosts = GalathEntity.BOOSTS;
         galath.boostRegen = 0;
         galath.jumpWas = true;   // the Space that may still be down when he gets on is no boost
         if (galath.entityDataManager.get(GalathEntity.RIDE_HUD) != 0) {
            galath.entityDataManager.set(GalathEntity.RIDE_HUD, 0);
         }

         return;
      }

      net.minecraft.world.entity.player.Input input = rider.getLastClientInput();
      if (galath.boosts < GalathEntity.BOOSTS && ++galath.boostRegen >= GalathEntity.BOOST_REGEN) {
         galath.boostRegen = 0;
         galath.boosts++;
      }

      Vec3 look = rider.getViewVector(1.0F).normalize();
      Vec3 velocity = galath.getDeltaMovement();
      if (input.jump() && !galath.jumpWas && galath.boosts > 0 && galath.boostGap == 0) {   // as Amalyth's: the kick at once
         galath.boosts--;
         galath.boostGap = GalathEntity.BOOST_GAP;
         velocity = RiddenFlight.boost(velocity, input, look, rider.getYRot());
         if (galath.getCurrentAction() == Action.BOOST) {   // boosting again mid-boost: her wing stroke starts over
            galath.resetActionTicks();
            com.goonercraft.networking.PacketHandler.networkWrapper.sendToAllTracking(
               new com.goonercraft.networking.ResetControllerPacket(galath.getGirlId()), galath);
         } else {
            galath.setCurrentAction(Action.BOOST);
         }

         galath.boostFx();
      }

      galath.jumpWas = input.jump();
      int regen = galath.boosts >= GalathEntity.BOOSTS ? 31 : galath.boostRegen * 31 / GalathEntity.BOOST_REGEN;
      int hud = 1 << 8 | galath.boosts | regen << 3;
      if (galath.entityDataManager.get(GalathEntity.RIDE_HUD) != hud) {
         galath.entityDataManager.set(GalathEntity.RIDE_HUD, hud);
      }

      float yaw = net.minecraft.util.Mth.approachDegrees(galath.getYRot(), rider.getYRot(), RiddenFlight.TURN_RATE);
      galath.setYRot(yaw);
      galath.yBodyRot = yaw;
      galath.yHeadRot = yaw;
      velocity = RiddenFlight.steer(velocity, rider.getLastClientInput(), look, rider.getYRot(), galath.tickCount, galath.onGround());
      galath.setDeltaMovement(velocity);
      galath.syncMotion();
      galath.fallDistance = 0.0;
      rider.fallDistance = 0.0;
   }

   static boolean isFlyingIdle(GalathEntity galath) {
      Vec3 motion = galath.getDeltaMovement();
      return galath.getCurrentAction() != Action.NULL ? false : !(Math.abs(motion.x) + Math.abs(motion.z) > 0.01);
   }

   static boolean isFlightBlocked(GalathEntity galath, BlockPos pos) {
      if (galath.flightAction == null) {
         return true;
      }

      BlockPos selfPos = galath.getPosition();
      int dist = Math.abs(pos.getX() - selfPos.getX()) + Math.abs(pos.getX() - selfPos.getX());
      return dist > 16;
   }

   static boolean followManglelieOwner(GalathEntity galath) {
      UUID ownerUuid = GalathOwnersData.getManglelieOwnerOf(galath);
      if (ownerUuid == null) {
         return false;
      }

      Player owner = galath.level().getPlayerByUUID(ownerUuid);
      if (owner == null) {
         return false;
      }

      BlockPos ownerPos = owner.blockPosition();
      if (!isFlightBlocked(galath, ownerPos)) {
         return false;
      }

      if (galath.flightAction != null) {
         galath.flightAction.updateFlight(galath);
         galath.flightAction = null;
      }

      float dist = galath.getDistance(owner);
      PathNavigation navigator = galath.getNavigator();
      if (dist < 4.0F) {
         navigator.stop();
         return false;
      }

      if (dist > 16.0F) {
         navigator.stop();
         galath.handlePlayerRide(owner);
         return true;
      }

      if (PathUtils.getPathEnd(galath.pathToOwner).distSqr(ownerPos) > 16.0) {
         if (!galath.onGround()) {
            return true;
         }

         galath.pathToOwner = getPathToPlayer(galath, owner, ownerPos);
         if (galath.pathToOwner == null) {
            galath.handlePlayerRide(owner);
         } else {
            navigator.moveTo(galath.pathToOwner, 1.0);
         }
      }

      if (galath.pathToOwner != null && !galath.pathToOwner.isDone()) {
         boolean sprinting = owner.isSprinting() || galath.getDistance(owner) > 7.0F;
         double speed = sprinting ? 0.55F : 0.5;
         double extra = Math.floor(dist / 5.0F) * 0.2;
         speed += extra;
         if (galath.isInWater()) {
            speed *= 60.0;
         }

         navigator.setSpeedModifier(speed);
         galath.entityDataManager.set(FOLLOW_SPRINTING, sprinting);
         galath.setCurrentAction((Action)null);
         return true;
      } else {
         return false;
      }
   }

   static void tickWithManglelie(GalathEntity galath) {
      if (!followManglelieOwner(galath)) {
         galath.entityDataManager.set(FOLLOW_SPRINTING, false);
         GalathFight.tickFlightCombat(galath);
      }
   }

   static void handleManglelieOwned(GalathEntity galath) {
      if (GalathOwnersData.isManglelieOwned(GalathOwnersData.getManglelieOwnerOf(galath))) {
         boolean canLick = galath.canStartPussyLicking();
         if (canLick) {
            Main.LOGGER.warn("mommy thinks she got no daughter but she actually does have one. Failsafe called. Hopefully its fixed");
         }
      }
   }

   /// How often her horn calls her while she is busy with herself.
   static final float BUSY_CHANCE = 0.1F;
   /// How long she keeps at it before she takes him (her old 8 s).
   static final int BUSY_TICKS = 160;

   /// SERVER: called by her horn mid masturbation (her `masterbate` scene, its own marker fades his screen): after
   /// [#BUSY_TICKS] she takes him there and rides him (her cowgirl, as from her menu). Far off, riding or gone: she
   /// just stops.
   static void tickSummonedBusy(GalathEntity galath) {
      if (galath.getCurrentAction() != Action.MASTERBATE || galath.actionTicks() < BUSY_TICKS) {
         return;
      }

      Player master = galath.getMasterPlayer();
      if (!(master instanceof ServerPlayer player) || player.isRemoved() || player.isPassenger() || player.distanceTo(galath) > 24.0F
         || galath.getInteractionPlayerUUID() != null) {
         galath.setCurrentAction((Action)null);
         return;
      }

      Vec3 spot = player.position();
      galath.setPos(spot.x, spot.y, spot.z);
      galath.setTargetPosition(spot);
      galath.setYawRotation(player.getYRot() + 180.0F);
      galath.setInteractionPlayerUUID(player.getUUID());
      galath.setAnchored(true);
      galath.setCurrentAction(Action.RAPE_INTRO);
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), player);
      player.teleportTo((net.minecraft.server.level.ServerLevel)galath.level(), spot.x, spot.y, spot.z, java.util.Set.of(),
         GalathFlightData.leechYaw(player.getYRot() + 180.0F), GalathFlightData.LEECH_PITCH, false);   // at her, looking up
   }

   static void tickOwnedAI(GalathEntity galath) {
      galath.bossBar.setVisible(false);
      tickSummonedBusy(galath);
      if (!GalathOwnersData.isOwnerNearby(galath)) {
         GalathOwnersData.updateMangleliePartner(galath);
      } else if (galath.getRidingPlayer() != null) {
         clearFlightData(galath);
      } else {
         handleManglelieOwned(galath);
         if (galath.getMangleliePartnerUUID() == null) {
            tickWithoutManglelie(galath);
         } else {
            tickWithManglelie(galath);
         }
      }
   }

   static void handleGalathPlayer(GalathEntity galath, Player player) {
      Vec3 headPos = new Vec3(player.getX(), player.getY() + player.getEyeHeight(), player.getZ());
      Vec3 eyePos = new Vec3(galath.getX(), galath.getY() + galath.getEyeHeight(), galath.getZ());
      double dist = eyePos.distanceTo(headPos);
      double heightDiff = headPos.y - eyePos.y;
      galath.setXRot((float)(-(Math.sin(heightDiff / dist) * (180.0 / Math.PI))));
   }

   static void lookAtMaster(GalathEntity galath) {
      if (galath.level().isClientSide()) {
         if (galath.getRidingPlayer() == null) {
            Player master = galath.getMasterPlayer();
            if (master != null) {
               handleGalathPlayer(galath, master);
            }
         }
      }
   }

   static double getFlightRange(GalathEntity galath) {
      return Math.sqrt(1800.0);
   }

   static BlockPos getManglelieOwnerPos(GalathEntity galath) {
      UUID ownerUuid = GalathOwnersData.getManglelieOwnerOf(galath);
      if (ownerUuid == null) {
         return BlockPos.ZERO;
      }

      Player owner = galath.level().getPlayerByUUID(ownerUuid);
      return owner == null ? BlockPos.ZERO : owner.blockPosition();
   }

   static void tickWander(GalathEntity galath) {
      Action action = galath.getCurrentAction();
      if (action != Action.RUN) {
         if (action != Action.HUG_MANG) {
            if (!galath.isAnchored() && action != Action.MASTERBATE) {
               Player player = galath.level().getNearestPlayer(galath, 15.0);
               if (galath.hasMaster() && player != null && player.distanceTo(galath) < 2.0F && player.getUUID().equals(galath.getMasterUUID())) {
                  galath.getNavigator().stop();
               } else {
                  if (galath.wanderTarget == null
                     || galath.getDistance(galath.wanderTarget.getX(), galath.wanderTarget.getY(), galath.wanderTarget.getZ()) > getFlightRange(galath)
                     || galath.wanderIdleTicks > 175) {
                     int xOffset = (galath.getRNG().nextBoolean() ? 1 : -1) * galath.getRNG().nextInt(10);
                     int zOffset = (galath.getRNG().nextBoolean() ? 1 : -1) * galath.getRNG().nextInt(10);
                     // a wild Galath near her throne wanders inside her arena (story/GalathArena)
                     BlockPos arena = com.goonercraft.story.GalathArena.home(galath);
                     BlockPos base = arena != null ? arena.above(1) : galath.getPosition();
                     int height = galath.level().dimension() == Level.NETHER
                        ? (arena != null ? base.getY() + galath.getRNG().nextInt(4) : (int)Math.ceil(galath.getY()))
                        : WorldUtils.getHeightAt(galath.level(), base.getX() + xOffset, base.getZ() + zOffset);
                     galath.wanderTarget = new BlockPos(base.getX() + xOffset, height, base.getZ() + zOffset);
                     galath.wanderIdleTicks = 0;
                  }

                  if (Math.sqrt(galath.wanderTarget.distSqr(galath.getPosition())) > 2.0) {
                     galath.getNavigator().moveTo(galath.wanderTarget.getX(), galath.wanderTarget.getY(), galath.wanderTarget.getZ(), 0.35F);
                     galath.tickPathVelocity();
                  } else {
                     galath.wanderIdleTicks++;
                  }
               }
            } else {
               galath.getNavigator().stop();
            }
         }
      }
   }

   static void seekManglelieToHug(GalathEntity galath) {
      if (galath.onGround()) {
         if (galath.getMangleliePartnerUUID() == null) {
            if (galath.getCurrentAction() != Action.HUG_MANG) {
               if (!GalathOwnersData.isManglelieOwned(GalathOwnersData.getManglelieOwnerId(galath.getGirlId()))) {
                  BlockPos center = galath.getPosition();
                  BlockPos min = center.offset(-15, -15, -15);
                  BlockPos max = center.offset(15, 15, 15);
                  AABB aabb = new AABB(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
                  List manglelies = galath.level().getEntitiesOfClass(ManglelieEntity.class, aabb);
                  ManglelieEntity chosen = null;

                  for (ManglelieEntity manglelie : (java.util.Collection<ManglelieEntity>) (manglelies) ) {
                     if (!manglelie.isRemoved() && manglelie.getGalathPartner(true) == null) {
                        chosen = manglelie;
                        break;
                     }
                  }

                  if (chosen == null) {
                     if (galath.getCurrentAction() == Action.RUN) {
                        galath.setCurrentAction((Action)null);
                        galath.getNavigator().stop();
                     }
                  } else {
                     galath.pathNavigator = galath.getNavigator();
                     if (chosen.getDistance(galath) <= 3.65F) {
                        galath.pathNavigator.stop();
                        startHug(galath, chosen);
                     } else {
                        Vec3 selfPos = galath.getPositionVector();
                        Vec3 partnerPos = chosen.getPositionVector();
                        Vec3 delta = partnerPos.subtract(selfPos);
                        float yaw = (float)TrigMath.sinDegrees(Math.atan2(delta.z, delta.x)) - 90.0F;
                        galath.setYawRotation(yaw);
                        galath.pathNavigator.stop();
                        galath.pathNavigator.moveTo(chosen, 0.65F);
                        galath.setCurrentAction(Action.RUN);
                     }
                  }
               }
            }
         }
      }
   }

   static void clearFlightData(GalathEntity galath) {
      galath.wanderTarget = null;
      galath.wanderIdleTicks = 0;
      if (galath.flightAction != null) {
         galath.flightAction.updateFlight(galath);
         galath.flightAction = null;
      }
   }

   static void tickWithoutManglelie(GalathEntity galath) {
      seekManglelieToHug(galath);
      if (galath.getTargetEntity() == null && galath.tickCount % 10 == 0 && (galath.getCurrentAction() == Action.NULL || galath.getCurrentAction() == Action.FLY)) {
         GalathFight.acquireTarget(galath);   // a hostile mob near: she goes for it (her attacks spare players while bound)
      }

      if (galath.getTargetEntity() != null) {
         galath.companionFlying = false;
         GalathFight.tickFlightCombat(galath);
         return;
      }

      if (!tickFollow(galath)) {
         tickWander(galath);
      }
   }

   /// Her companion's distances (blocks): how far she strolls round him on foot, how far she lets him get before she
   /// walks after him, when she flies instead, how far she drifts round him in the air and how high, when she catches up
   /// by teleporting, how fast he has to go for her to fly along; and times (ticks): how long he has to be slow before
   /// she lands, between her strolls round him.
   static final double STROLL_RADIUS = 4.5;
   static final double CATCH_UP = 7.0;
   static final double FLY_DISTANCE = 14.0;
   static final double FLY_RADIUS = 3.2;
   static final double FLY_UP = 1.6;
   static final double FOLLOW_TELEPORT = 40.0;
   static final double FAST = 0.25;
   static final int LAND_AFTER = 40;
   /// Ticks she stays on the ground after landing before his speed alone sends her up again, and how many ticks in a
   /// row he has to be fast first.
   static final int TAKEOFF_AFTER_LANDING = 80;
   static final int FAST_FOR = 20;
   static final int STROLL_EVERY = 90;

   /// SERVER: bound and free, she is his companion. On foot she keeps to his area: walks after him when he gets away,
   /// strolls about near him when he stays. She takes off when he goes fast (sprinting, flying, falling), gets far, or
   /// is where she can't walk (over a cliff, across water), and flies along loosely round him, drifting from side to
   /// side; once he is slow on the ground again a while she lands near him. Busy (a scene, a hug, rising out of her
   /// summon circle) she is left to it. False when her master isn't here: she wanders as before.
   static boolean tickFollow(GalathEntity galath) {
      Player master = galath.getMasterPlayer();
      Action action = galath.getCurrentAction();
      if (master == null) {
         galath.companionFlying = false;
         return false;
      }

      if (master.isSpectator() || galath.isAnchored() || galath.getInteractionPlayerUUID() != null || action != Action.NULL && action != Action.FLY) {
         galath.companionFlying = false;   // busy: a scene, a hug, running to Manglelie (her own path), rising out of her circle
         if (action == Action.GALATH_RISE) {
            galath.getNavigator().stop();   // she rises where her circle is
         }

         return true;
      }

      double dist = galath.distanceTo(master);
      if (dist > FOLLOW_TELEPORT) {
         galath.handlePlayerRide(master);
         galath.followStill = 0;
         return true;
      }

      Vec3 masterMotion = galath.followLast == null ? Vec3.ZERO : master.position().subtract(galath.followLast);
      galath.followLast = master.position();
      galath.followSpeed += (masterMotion.length() - galath.followSpeed) * 0.15;   // smoothed: his moves reach the server unevenly
      double masterSpeed = galath.followSpeed;
      galath.followStill = masterSpeed < 0.2 && master.onGround() ? galath.followStill + 1 : 0;
      if (!galath.companionFlying) {
         galath.groundTicks++;
         galath.fastTicks = masterSpeed > FAST ? galath.fastTicks + 1 : 0;
         boolean unreachable = dist > CATCH_UP && galath.onGround() && galath.tickCount % 20 == 0 && !canWalkTo(galath, master);
         boolean above = !master.onGround() && dist > CATCH_UP + 2.0 && master.getY() > galath.getY() + 3.0;
         // just landed she stays down a while unless he is really gone; else he has to keep going fast (a second
         // of sprinting), not a few quick steps
         boolean settled = galath.groundTicks > TAKEOFF_AFTER_LANDING;
         if (dist > FLY_DISTANCE || unreachable || settled && (galath.fastTicks > FAST_FOR || above)) {
            takeOff(galath);
         } else {
            walkAround(galath, master, dist);
            return true;
         }
      }

      if (galath.followStill > LAND_AFTER && dist < FLY_DISTANCE) {   // he is slow on the ground again: down near him
         Vec3 away = galath.position().subtract(master.position()).multiply(1.0, 0.0, 1.0);
         Vec3 near = master.position().add(away.lengthSqr() < 1.0E-4 ? new Vec3(2.5, 0.0, 0.0) : away.normalize().scale(2.5));
         Vec3 ground = galath.sceneSpot(near);
         if (galath.onGround()) {   // feet on the ground: only now she stands (no snapping to her standing pose mid air)
            galath.companionFlying = false;
            galath.setNoGravity(false);
            galath.setDeltaMovement(Vec3.ZERO);
            galath.setCurrentAction(Action.NULL);
            galath.strollTicks = 0;
            galath.groundTicks = 0;
            galath.fastTicks = 0;
            return true;
         }

         // a slow glide down onto the spot: over it, she sinks the last blocks gently
         Vec3 to = ground.subtract(galath.position());
         double flat = Math.sqrt(to.x * to.x + to.z * to.z);
         Vec3 aim = flat > 1.0 ? ground.add(0.0, Math.min(2.0, flat * 0.5), 0.0) : ground.add(0.0, -0.5, 0.0);
         flyTo(galath, aim, master, flat > 1.0 ? 0.45 : 0.12);
         return true;
      }

      // in the air with him: she circles him slowly all the way round (fixed in the world, so his turning doesn't send
      // her racing round behind him), now nearer, now further, higher and lower; often in front of him, where he can
      // reach her
      galath.orbit += 0.0105 + 0.006 * Math.sin(galath.tickCount * 0.011);   // about a turn every half minute
      double radius = FLY_RADIUS + 1.1 * Math.sin(galath.tickCount * 0.019);
      Vec3 around = new Vec3(Math.cos(galath.orbit), 0.0, Math.sin(galath.orbit)).scale(radius);
      Vec3 lead = masterMotion.multiply(1.0, 0.0, 1.0).scale(6.0);   // fast, she keeps up level with him, a little ahead
      Vec3 spot = master.position().add(around).add(lead).add(0.0, FLY_UP + 0.6 * Math.sin(galath.tickCount * 0.037), 0.0);
      spot = clearSpot(galath, spot, master.position().add(0.0, FLY_UP, 0.0));
      flyTo(galath, spot, master, Math.max(0.45, masterSpeed * 1.35));
      return true;
   }

   /// On foot: after him when he got away, else a stroll to a spot near him now and then; she looks at him in between.
   static void walkAround(GalathEntity galath, Player master, double dist) {
      PathNavigation navigator = galath.getNavigator();
      if (dist > CATCH_UP) {
         boolean far = dist > CATCH_UP + 2.0;
         navigator.moveTo(master, far ? 0.7 : 0.55);
         galath.entityDataManager.set(FOLLOW_SPRINTING, far);
         galath.strollTicks = 0;
         return;
      }

      galath.entityDataManager.set(FOLLOW_SPRINTING, false);
      if (++galath.strollTicks >= STROLL_EVERY + galath.getRNG().nextInt(60)) {
         galath.strollTicks = 0;
         double a = galath.getRNG().nextDouble() * Math.PI * 2.0, r = 2.0 + galath.getRNG().nextDouble() * (STROLL_RADIUS - 2.0);
         navigator.moveTo(master.getX() + Math.cos(a) * r, master.getY(), master.getZ() + Math.sin(a) * r, 0.3);
      }

      if (navigator.isDone()) {
         faceTowards(galath, master.position());
      }
   }

   /// Whether she finds a walkable path that ends near him.
   static boolean canWalkTo(GalathEntity galath, Player master) {
      Path path = galath.getNavigator().createPath(master, 1);
      return path != null && path.canReach();
   }

   static void takeOff(GalathEntity galath) {
      galath.companionFlying = true;
      galath.getNavigator().stop();
      galath.setNoGravity(true);
      galath.setCurrentAction(Action.FLY);
      galath.playSound(SoundHandler.MISC_FLAP[0]);
      galath.setDeltaMovement(galath.getDeltaMovement().add(0.0, 0.45, 0.0));   // a beat of her wings to take off
      galath.followStill = 0;
   }

   /// Flies her towards `spot` with momentum, no faster than `keepUp` (and what catching up needs).
   static void flyTo(GalathEntity galath, Vec3 spot, Player master, double keepUp) {
      if (galath.getCurrentAction() == Action.NULL) {   // still in the air from his ride: her hover pose
         galath.setCurrentAction(Action.FLY);
      }

      galath.setNoGravity(true);
      Vec3 to = spot.subtract(galath.position());
      double maxSpeed = Math.min(2.6, keepUp + to.length() * 0.06);
      Vec3 velocity = galath.getDeltaMovement().scale(0.84).add(to.normalize().scale(Math.min(to.length(), 2.0) * 0.06));
      if (to.length() < 0.6) {
         velocity = velocity.scale(0.85).add(0.0, Math.sin(galath.tickCount * 0.12) * 0.006, 0.0);   // hovering there, bobbing
      }

      if (velocity.length() > maxSpeed) {
         velocity = velocity.normalize().scale(maxSpeed);
      }

      galath.setDeltaMovement(velocity);
      galath.syncMotion();
      galath.fallDistance = 0.0;
      Vec3 flat = new Vec3(velocity.x, 0.0, velocity.z);
      faceTowards(galath, flat.length() > 0.12 ? galath.position().add(flat) : master.position());   // where she flies, else him
   }

   /// `spot`, or (in a wall or in the ground) the nearest room for her between it and `fallback`.
   static Vec3 clearSpot(GalathEntity galath, Vec3 spot, Vec3 fallback) {
      for (int i = 0; i <= 4; i++) {
         Vec3 at = spot.add(fallback.subtract(spot).scale(i / 4.0));
         for (double up = 0.0; up <= 2.0; up += 1.0) {
            Vec3 tried = at.add(0.0, up, 0.0);
            if (galath.level().noCollision(galath, galath.getBoundingBox().move(tried.subtract(galath.position())))) {
               return tried;
            }
         }
      }

      return fallback;
   }

   static void faceTowards(GalathEntity galath, Vec3 at) {
      float want = (float)(net.minecraft.util.Mth.atan2(at.z - galath.getZ(), at.x - galath.getX()) * (180.0 / Math.PI)) - 90.0F;
      float yaw = net.minecraft.util.Mth.approachDegrees(galath.getYRot(), want, 12.0F);
      galath.setYRot(yaw);
      galath.yBodyRot = yaw;
      galath.yHeadRot = yaw;
   }

   @Nullable
   static Path getPathToPlayer(GalathEntity galath, Player player, BlockPos pos) {
      PathNavigation navigator = galath.getNavigator();
      return navigator.createPath(player, 0);
   }

   /// Old `attemptTeleport(x, y, z)`.
   static boolean portAttemptTeleport(GalathEntity galath, double x, double y, double z) {
      return galath.randomTeleport(x, y, z, false, state -> false);
   }

   static void tickIdleWander(GalathEntity galath) {
      if (galath.getTargetEntity() != null) {
         galath.wanderTarget = null;
         galath.wanderIdleTicks = 0;
      } else if (!galath.entityDataManager.get(DEFEATED)) {
         if (!galath.entityDataManager.get(KNOCKED_DOWN)) {
            tickWander(galath);
         }
      }
   }

   /**
    * SERVER: the coin grant — swaps the player's main hand for the
    * {@link GalathCoinItem}, unbinds the scene, binds her to the player as
    * master and explains the coin mechanic in chat.
    */
   static void giveCoinAndBind(GalathEntity galath) {
      Player player = galath.getPlayerEntity();
      if (player != null) {
         ItemStack stack = player.getMainHandItem();
         player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(GalathCoinItem.GALATH_COIN));
         if (!stack.isEmpty()) {
            player.getInventory().add(stack);
         }

         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), (ServerPlayer)player);
         galath.setInteractionPlayerUUID(null);
         galath.setTargetEntity(null);
         player.sendSystemMessage(
            Component.literal(
               ChatFormatting.GRAY
                  + "Defeating a succubus makes her accept the victor as her master, granting him a coin to which her soul is bound. Using the coin summons her, offering services on demand. If her master uses the coin on her or goes too far, she returns to the coin"
            )
         );
         GalathOwnersData.updateMangleliePartner(galath);
         GalathOwnersData.clearLost(player.getUUID());   // a new horn, a new Galath in it
         com.goonercraft.save.NpcNamesData.addAllie(player.getUUID(), NpcType.GALATH, SlaveName.of(player));   // her name from now on, each time the horn calls her
         player.teleportTo(player.getX(), Math.ceil(player.getY()) + 1.0, player.getZ());
         if (player instanceof ServerPlayer server) {
            com.goonercraft.story.Story.set(server, com.goonercraft.story.Story.GALATH_BOUND);
            int toFriend = com.goonercraft.progress.Bond.THRESHOLDS[2] - com.goonercraft.progress.Bond.points(server, galath);
            if (toFriend > 0) {   // bound boss girls start at bond level 2
               com.goonercraft.progress.Bond.add(server, galath, toFriend);
            }

            if (!com.goonercraft.dialogue.Dialogue.hasLines(galath)) {   // no talk of hers to do it in: right away
               com.goonercraft.story.Story.set(server, com.goonercraft.story.Story.EYES_AWAKENED);
            }
         }
      }
   }

   /// SERVER: she hugs her Manglelie and takes her up (her hug, then the Manglelie on her head): a wild one she found,
   /// or one just born to her (Pregnancy#bearManglelie).
   public static void startHug(GalathEntity galath, ManglelieEntity manglelie) {
      galath.setCurrentAction(Action.HUG_MANG);
      galath.setDeltaMovement(0.0, 0.0, 0.0);
      galath.setTargetPosition(galath.getPositionVector());
      galath.setAnchored(true);
      galath.setMangleliePartnerUUID(manglelie.getGirlId());
      manglelie.setGalathPartnerUUID(galath.getGirlId());
      manglelie.setCurrentAction(Action.RIDE_MOMMY_HEAD);
      GalathOwnersData.markAsManglelieOwned(galath.getGirlId());
   }

   static void endHugManglelie(GalathEntity galath) {
      galath.setAnchored(false);
      ManglelieEntity manglelie = galath.getMangleliePartner(true);
      if (manglelie != null) {
         manglelie.setCorrupting(true);
      }
   }

   /**
    * SERVER: the morning-blowjob teardown — resets the bound player and the
    * girl after MORNING_BLOWJOB_CUM.
    */
   static void endMorningBlowjob(GalathEntity galath) {
      Player player = galath.getPlayerEntity();
      if (player != null) {
         ResetGirlPacket.Handler.resetGirls((ServerPlayer)player);
      }

      ResetGirlPacket.Handler.resetGirl(galath);
   }

   /**
    * SERVER: tamed interaction — only the master may interact; the action
    * menu depends on held items (no coin) and context: ride while airborne,
    * cowgirl/anal (+ threesome with a Manglelie) on the ground.
    */
   static boolean processMasterInteract(GalathEntity galath, Player player, InteractionHand hand) {
      if (!player.getUUID().equals(galath.getMasterUUID())) {
         return false;
      }

      if (Action.isAnyAction(galath, Action.HUG_MANG, Action.RUN, Action.GALATH_SUMMON, Action.GALATH_RISE, Action.GALATH_DE_SUMMON, Action.MASTERBATE)) {
         return false;
      }

      if (!GalathCoinItem.GALATH_COIN.equals(player.getItemInHand(InteractionHand.OFF_HAND).getItem())
         && !GalathCoinItem.GALATH_COIN.equals(player.getItemInHand(InteractionHand.MAIN_HAND).getItem())) {
         galath.playRandomSound(SoundHandler.GIRLS_GALATH_HUH);
         String[] options;
         String clothes = galath.getEntityData().get(GalathEntity.STRIPPED) ? "dress" : "strip";
         if (!player.onGround()) {
            options = new String[]{"ride", clothes};
         } else {
            // the threesome shows always; her menu greys it out until she has her Manglelie
            options = new String[]{"cowgirl", "anal", "threesome", "ride", clothes};
         }

         if (galath.level().isClientSide()) {
            openInventoryGui(player, galath.getSelf(), options, false);
         }

         return true;
      } else {
         return false;
      }
   }

   /// CLIENT: ridden, her body turns after his look at her ridden turn rate (the server turns her in [#tickBoost]), so
   /// she banks on the difference instead of snapping round with his head.
   static void syncRiderYaw(GalathEntity galath) {
      Player rider = galath.getRidingPlayer();
      if (rider != null && galath.level().isClientSide()) {
         float yaw = net.minecraft.util.Mth.approachDegrees(galath.yBodyRot, rider.yHeadRot, RiddenFlight.TURN_RATE);
         galath.yBodyRot = yaw;
         galath.setYRot(yaw);
         galath.yHeadRot = yaw;
      }
   }
}
