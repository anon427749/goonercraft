package com.goonercraft.entity;

import com.goonercraft.GalathActionListener;
import com.goonercraft.api.IGalathFinish;
import com.goonercraft.api.IGalathStart;
import com.goonercraft.compat.TargetPoint;
import com.goonercraft.networking.GalathVfxPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.networking.ResetControllerPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SpawnEnergyBallParticlesPacket2;
import com.goonercraft.util.Reference;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.util.GalathDamageSource;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.IGalathExecute;
import com.goonercraft.util.IGalathUpdate;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.TrigMath;
import com.goonercraft.util.Vector2d;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> The wild Galath's flight action state machine. Each enum
 * constant bundles a start/update/finish callback set (via
 * {@link IGalathStart}/{@link IGalathUpdate}/{@link IGalathFinish}/
 * {@link GalathActionListener}/{@link IGalathExecute}) that drives one
 * behaviour:
 * <ul>
 * <li>{@link #CHANGE_POSITION} — pick a new flight position near the target
 * (weighted by open air space), glide there, then pick the next action.</li>
 * <li>{@link #SUMMON_SKELETON} — charge the two energy balls ({@code summonTick}
 * ticks) and spawn {@link EnergyBallEntity} charges at the target from the hands
 * (mirrored by the {@code ENERGY_BALLS_MIRRORED} data key); only while fewer than 2 skeleton
 * charges exist.</li>
 * <li>{@link #ATTACK_SWORD} — lunge at the target, damage at sword-progress
 * 36/40, then back off to flight.</li>
 * <li>{@link #RAPE} — hover-then-pounce onto a grounded player; on contact
 * clears the skeleton charges and starts the rape scene
 * ({@link Action#RAPE_INTRO}, player movement locked, entity look packet).
 * The pounce path is an eased progress lerp along a parabolic flight path
 * (uses {@link RotationHelper#lerpDouble} with ease curves), with the
 * progress stored in the {@code RAPE_CHARGE_PROGRESS} data key.</li>
 * </ul>
 * <p>
 * <b>Flow.</b> {@link GalathFight#initFlightData} picks a random constant
 * whose {@code canExecuteAction} predicate passes and calls
 * {@link #executeStart(GalathEntity)}; every AI tick
 * {@link #executeUpdate(GalathEntity)} runs the movement lambda, and when it
 * reports finished, {@link #checkFinished(GalathEntity)} runs the finish
 * lambda so the next action can be chosen.
 * <p>
 * <b>Pitfalls.</b> {@code applyAttackCoolDown} constants must end with the
 * attack cooldown collapse (initFlightData switches to CHANGE_POSITION after
 * them). {@code onlyDoThisOnPlayers} actions must never be picked for mob
 * targets. The RAPE pounce MUST use progress lerps (0..1) on the segment
 * halves — this is a path interpolation, not the 40-tick dismount lerp, so
 * {@code lerpVec3dDouble} is correct here.
 */
public enum GalathFlightData {
   CHANGE_POSITION(
      galath -> {
         Level world = galath.level();
         BlockPos pos = galath.blockPosition();
         BlockPos targetPos = galath.getTargetEntity().blockPosition();
         ArrayList<BlockPos> candidates = new ArrayList<>();
         HashMap<BlockPos, Integer> weighted = new HashMap<>();
         int bestWeight = 0;
         boolean onGround = !world.isEmptyBlock(pos.below());

         for (int dx = -10; dx < 10; dx++) {
            for (int dy = -10; dy < 10; dy++) {
               for (int dz = -10; dz < 10; dz++) {
                  if (dx != 0 || dy != 0 || dz != 0) {
                     BlockPos candidatePos = targetPos.offset(dx, dy, dz);
                     if ((!onGround || pos.getY() < candidatePos.getY())
                        && world.isEmptyBlock(candidatePos)
                        && world.isEmptyBlock(candidatePos.above())
                        && world.isEmptyBlock(candidatePos.above().above())) {
                        HitResult rayTrace = world.clip(
                           new ClipContext(Vec3.atLowerCornerOf(pos), Vec3.atLowerCornerOf(candidatePos), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, galath)
                        );
                        if (rayTrace.getType() == HitResult.Type.MISS) {
                           int groundY = candidatePos.getY();

                           do {
                              groundY--;
                           } while (
                              groundY >= world.getMinY()
                                 && world.getBlockState(new BlockPos(candidatePos.getX(), groundY, candidatePos.getZ())).isAir()
                           );

                           if (!(world.getBlockState(new BlockPos(candidatePos.getX(), groundY, candidatePos.getZ())).getBlock() instanceof LiquidBlock)) {
                              candidates.add(candidatePos);
                              if (world.isEmptyBlock(candidatePos.below())
                                 && world.isEmptyBlock(candidatePos.below().below())
                                 && !(Math.sqrt(targetPos.distSqr(candidatePos)) < 5.0)
                                 && !(Math.sqrt(pos.distSqr(candidatePos)) < 3.0)) {
                                 int count = 0;

                                 for (int ox = -1; ox < 2; ox++) {
                                    for (int oz = -1; oz < 2; oz++) {
                                       for (int oy = -1; oy < 4; oy++) {
                                          if (world.isEmptyBlock(candidatePos.offset(ox, oy, oz))) {
                                             count++;
                                          }
                                       }
                                    }
                                 }

                                 if (count >= 25) {
                                    weighted.put(candidatePos, count);
                                    if (count > bestWeight) {
                                       bestWeight = count;
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }

         if (!weighted.isEmpty()) {
            ArrayList<Entry<BlockPos, Integer>> entries = new ArrayList<>(weighted.entrySet());
            // jar-verified: descending sort by weight; the deobf once replaced the
            // lambda params with the entity var (ClassCastException + no sort)
            entries.sort((entryA, entryB) -> entryB.getValue().compareTo(entryA.getValue()));
            galath.flightTargetPosition = Vec3.atLowerCornerOf(entries.get(ThreadNames.weightedRandomIndex(entries.size() - 1)).getKey());
         } else if (candidates.isEmpty()) {
            galath.flightTargetPosition = Vec3.atLowerCornerOf(
               BlockPos.containing(
                  targetPos.getX() + ThreadNames.randomSignedFloat(10.0F, true), targetPos.getY() + ThreadNames.randomSignedFloat(10.0F, false), targetPos.getZ() + ThreadNames.randomSignedFloat(10.0F, true)
               )
            );
         } else {
            galath.flightTargetPosition = Vec3.atLowerCornerOf(candidates.get(Reference.RANDOM.nextInt(candidates.size())));
         }

         galath.setAttackProgress(0);
         galath.setSwordAttackProgress(0);
         galath.setCurrentAction(Action.FLY);
         PacketHandler.networkWrapper.sendToAllTracking(new ResetControllerPacket(galath.getGirlId()), galath);
      },
      galath -> {
         Vec3 pos = galath.position();
         Vec3 targetPos = galath.flightTargetPosition;
         if (targetPos != null) {
            int attackProgress = galath.getAttackProgress();
            galath.setAttackProgress(attackProgress + 1);
            if (attackProgress == 0) {
               Vec3 delta = targetPos.subtract(pos);
               Vec3 dir = delta.normalize();
               float speed = galath.fightPhase() >= 2 ? 0.85F : 0.6F;
               galath.setDeltaMovement(dir.x * speed, (float)ThreadNames.clampDouble(delta.y * speed, -speed, speed), dir.z * speed);
            }
         }
      },
      galath -> galath.getAttackProgress() > (galath.fightPhase() >= 2 ? 15 : 23),
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         galath.setAttackProgress(0);
         galath.setSwordAttackProgress(0);
      },
      false,
      galath -> true,
      false
   ),
   SUMMON_SKELETON(
      galath -> {
         galath.setCurrentAction(Action.SUMMON_SKELETON);
         galath.summonTick = 0;
         if (!galath.chargeHint && galath.getTargetEntity() instanceof Player) {     // the first time: how to use them against her
            galath.chargeHint = true;
            BaseGirlEntity.sendMessageToTrackingPlayers(galath, net.minecraft.ChatFormatting.GRAY
               + net.minecraft.network.chat.Component.translatable("galath.boss.hint_charges").getString());
         }
         if (galath.getTargetEntity() != null) {             // where her charges will raise a guard: round him
            Vec3 at = galath.getTargetEntity().position();
            galath.attacks.circle(at, 2.0F, GalathEntity.SHADOW, 30, com.goonercraft.boss.BossAttacks.Hit.of(0.0F));
         }

         PortDataManager dataManager = galath.getDataManager();
         dataManager.set(GalathEntity.LEFT_ENERGY_BALL_ALIVE, true);
         dataManager.set(GalathEntity.RIGHT_ENERGY_BALL_ALIVE, true);
         dataManager.set(GalathEntity.ENERGY_BALLS_MIRRORED, galath.getRNG().nextBoolean());
         BaseGirlEntity.playRandomSound(galath, SoundHandler.GIRLS_GALATH_STRONGCHARGE, true);
      },
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         if (galath.summonTick == 30.0F) {
            GalathEntity.getAimYaw(galath, 0.0F);
            Vec3 pos = galath.position();
            Vec3 targetPos = galath.getTargetEntity().position();
            RandomSource random = galath.getRNG();
            if (galath.getDataManager().get(GalathEntity.ENERGY_BALLS_MIRRORED)) {
               if (galath.getDataManager().get(GalathEntity.LEFT_ENERGY_BALL_ALIVE)) {
                  Vec3 headPos = pos;
                  Vec3 headAnchor = headPos.add(VectorMath.rotateByYaw(VectorMath.MirrorXZ(GalathEntity.LEFT_ENERGY_BALL_OFFSET), 180.0F + galath.yBodyRot));
                  Vec3 aim = targetPos.subtract(headAnchor).normalize();
                  aim = new Vec3(
                     aim.x + (random.nextDouble() - 0.5) * 0.3F,
                     aim.y + (random.nextDouble() - 0.5) * 0.3F,
                     aim.z + (random.nextDouble() - 0.5) * 0.3F
                  );
                  aim = aim.normalize();
                  Vec3 headVel = new Vec3(aim.x * 0.4F, aim.y * 0.4F, aim.z * 0.4F);
                  EnergyBallEntity dragon = new EnergyBallEntity(galath.level(), galath, headVel);
                  galath.sfx(net.minecraft.sounds.SoundEvents.WITHER_SHOOT, 0.8F, 0.9F);
                  dragon.teleportTo(headAnchor.x, headAnchor.y, headAnchor.z);
                  galath.level().addFreshEntity(dragon);
               }

               if (galath.getDataManager().get(GalathEntity.RIGHT_ENERGY_BALL_ALIVE)) {
                  Vec3 backPos = pos;
                  Vec3 backAnchor = backPos.add(VectorMath.rotateByYaw(VectorMath.MirrorXZ(GalathEntity.RIGHT_ENERGY_BALL_OFFSET), 180.0F + galath.yBodyRot));
                  Vec3 aim2 = targetPos.subtract(backAnchor).normalize();
                  aim2 = new Vec3(
                     aim2.x + (random.nextDouble() - 0.5) * 0.3F,
                     aim2.y + (random.nextDouble() - 0.5) * 0.3F,
                     aim2.z + (random.nextDouble() - 0.5) * 0.3F
                  );
                  aim2 = aim2.normalize();
                  Vec3 backVel = new Vec3(aim2.x * 0.4F, aim2.y * 0.4F, aim2.z * 0.4F);
                  EnergyBallEntity dragon2 = new EnergyBallEntity(galath.level(), galath, backVel);
                  dragon2.teleportTo(backAnchor.x, backAnchor.y, backAnchor.z);
                  galath.level().addFreshEntity(dragon2);
               }
            } else {
               if (galath.getDataManager().get(GalathEntity.LEFT_ENERGY_BALL_ALIVE)) {
                  Vec3 pos9 = pos;
                  Vec3 anchor5 = pos9.add(VectorMath.rotateByYaw(GalathEntity.LEFT_ENERGY_BALL_OFFSET, 180.0F + galath.yBodyRot));
                  Vec3 aim3 = targetPos.subtract(anchor5).normalize();
                  aim3 = new Vec3(
                     aim3.x + (random.nextDouble() - 0.5) * 0.3F,
                     aim3.y + (random.nextDouble() - 0.5) * 0.3F,
                     aim3.z + (random.nextDouble() - 0.5) * 0.3F
                  );
                  aim3 = aim3.normalize();
                  Vec3 vel7 = new Vec3(aim3.x * 0.4F, aim3.y * 0.4F, aim3.z * 0.4F);
                  EnergyBallEntity dragon3 = new EnergyBallEntity(galath.level(), galath, vel7);
                  dragon3.teleportTo(anchor5.x, anchor5.y, anchor5.z);
                  galath.level().addFreshEntity(dragon3);
               }

               if (galath.getDataManager().get(GalathEntity.RIGHT_ENERGY_BALL_ALIVE)) {
                  Vec3 pos10 = pos;
                  Vec3 anchor11 = pos10.add(VectorMath.rotateByYaw(GalathEntity.RIGHT_ENERGY_BALL_OFFSET, 180.0F + galath.yBodyRot));
                  Vec3 aim4 = targetPos.subtract(anchor11).normalize();
                  aim4 = new Vec3(
                     aim4.x + (random.nextDouble() - 0.5) * 0.3F,
                     aim4.y + (random.nextDouble() - 0.5) * 0.3F,
                     aim4.z + (random.nextDouble() - 0.5) * 0.3F
                  );
                  aim4 = aim4.normalize();
                  Vec3 vel25 = new Vec3(aim4.x * 0.4F, aim4.y * 0.4F, aim4.z * 0.4F);
                  EnergyBallEntity dragon4 = new EnergyBallEntity(galath.level(), galath, vel25);
                  dragon4.teleportTo(anchor11.x, anchor11.y, anchor11.z);
                  galath.level().addFreshEntity(dragon4);
               }
            }
         }
      },
      galath -> galath.summonTick >= 45,
      galath -> {
         galath.summonTick = 0;
         galath.skeletonCooldown = 900;
         galath.openToGround = true;
      },
      false,
      galath -> galath.summonedSkeletons.isEmpty() && galath.rising.isEmpty() && galath.skeletonCooldown <= 0,
      true
   ),
   /// Her sword: she takes aim, the place she will strike is marked on the floor, she dashes there and swings. Nothing follows
   /// the target after the mark: whoever has left the circle is missed.
   ATTACK_SWORD(galath -> {
      galath.setAttackProgress(0);
      galath.setSwordAttackProgress(0);
      galath.setCurrentAction(Action.ATTACK_SWORD);
      galath.setVelocity(Vec3.ZERO);
      galath.swordFrom = null;
      galath.swordTo = null;
      BaseGirlEntity.playRandomSound(galath, SoundHandler.GIRLS_GALATH_STRONGCHARGE, true);
   }, galath -> {
      LivingEntity target = galath.getTargetEntity();
      int tick = galath.getSwordAttackTick() + 1;
      galath.setSwordAttackProgress(tick);
      galath.setVelocity(Vec3.ZERO);
      if (tick == 34) {   // her sounds from the server too: the ones on her animation's markers got skipped
         galath.sfx(net.minecraft.sounds.SoundEvents.TRIDENT_RIPTIDE_1.value(), 0.9F, 1.1F);
      } else if (tick == 46 || tick == 56) {
         galath.sfx(net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, 1.0F, tick == 46 ? 0.9F : 1.05F);
      }
      if (target == null) {
         return;
      }

      if (tick < 30) {
         galath.faceTarget(target.position());
      } else if (tick == 30) {
         Vec3 here = galath.position();
         Vec3 spot = target.position();
         Vec3 flat = new Vec3(spot.x - here.x, 0.0, spot.z - here.z).normalize();
         galath.swordFrom = here;
         galath.swordTo = new Vec3(spot.x - flat.x * 1.6, spot.y + 0.2, spot.z - flat.z * 1.6);
         HitResult wall = galath.level().clip(new ClipContext(here.add(0.0, 0.8, 0.0), galath.swordTo.add(0.0, 0.8, 0.0), ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, galath));
         if (wall.getType() != HitResult.Type.MISS) {          // no dashing through walls
            galath.swordTo = wall.getLocation().subtract(flat.scale(0.6)).add(0.0, -0.8, 0.0);
         }
         float[] damage = {galath.fightPhase() >= 3 ? 8.0F : 6.0F, galath.fightPhase() >= 3 ? 10.0F : 8.0F};
         for (int swing = 0; swing < 2; swing++) {              // the two swings: hit at 46 and 56
            galath.attacks.cone(galath.swordTo, spot.add(flat), 3.4F, swing == 0 ? 55.0F : 75.0F, GalathEntity.CHARM, swing == 0 ? 16 : 26, 1, 1,
               com.goonercraft.boss.BossAttacks.Hit.of(damage[swing]).blockable()
                  .then((p, t) -> p.push(flat.x * 0.5, 0.15, flat.z * 0.5)));
         }
      } else if (tick >= 34 && tick <= 43 && galath.swordTo != null) {
         float u = (tick - 34) / 9.0F;
         Vec3 at = galath.swordFrom.add(galath.swordTo.subtract(galath.swordFrom).scale(u * u * (3.0F - 2.0F * u)));
         galath.setPos(at.x, at.y, at.z);
      }
   }, galath -> galath.getSwordAttackTick() >= 96, galath -> {        // two seconds after her last swing she stays where she struck: hit her
      galath.setAttackProgress(0);
      galath.setSwordAttackProgress(0);
      galath.setVelocity(Vec3.ZERO);
      galath.swordFrom = null;
      galath.swordTo = null;
   }, true, galath -> true, false),
   /// Her charge (a catch: the leech scene): she flies round to the front of him, at his height, a few blocks off, and
   /// hangs there facing him while her lane shows (from her through him and on); then she shoots straight along it.
   /// If she touches him on the way she has him (her leech scene, [Action#RAPE_INTRO]); a step out of the lane and
   /// she flies past.
   RAPE(
      galath -> {
         galath.setCurrentAction(Action.RAPE_PREPARE);
         galath.sfx(net.minecraft.sounds.SoundEvents.WARDEN_SONIC_CHARGE, 0.6F, 0.85F);
         galath.pounceTick = 0;
         galath.pounceStartPos = null;
         galath.pounceAim = null;
         galath.flightTargetPosition = null;
         galath.setVelocity(Vec3.ZERO);
         galath.getDataManager().set(GalathEntity.RAPE_CHARGE_PROGRESS, 0.0F);
      },
      galath -> {
         LivingEntity target = galath.getTargetEntity();
         int tick = ++galath.pounceTick;
         if (galath.getCurrentAction() == Action.RAPE_PREPARE) {
            if (target == null) {
               return;
            }

            if (tick <= GalathFlightData.CHARGE_LOCK) {   // round to the front of him, at his height
               Vec3 spot = chargeSpot(galath, target);
               Vec3 at = galath.position().lerp(spot, tick >= GalathFlightData.CHARGE_LOCK - 4 ? 1.0 : 0.16);
               galath.setPos(at.x, at.y, at.z);
               galath.setVelocity(Vec3.ZERO);
            }

            Vec3 toHim = target.position().subtract(galath.position());
            galath.setYawRotation((float)(Math.toDegrees(Math.atan2(toHim.z, toHim.x)) - 90.0));
            if (tick == GalathFlightData.CHARGE_LOCK) {   // her lane, fixed now: through him and on
               Vec3 flat = toHim.multiply(1.0, 0.0, 1.0);
               Vec3 dir = flat.lengthSqr() < 1.0E-4 ? new Vec3(0.0, 0.0, 1.0) : flat.normalize();
               galath.pounceStartPos = galath.position();
               galath.flightTargetPosition = galath.position().add(dir.scale(flat.length() + GalathFlightData.CHARGE_OVERSHOOT));
               galath.attacks.line(galath.position(), galath.flightTargetPosition, 0.9F, GalathEntity.CHARM, GalathFlightData.CHARGE_AT - GalathFlightData.CHARGE_LOCK,
                  com.goonercraft.boss.BossAttacks.Hit.of(0.0F));
               galath.playSound(net.minecraft.sounds.SoundEvents.ENDER_DRAGON_FLAP, 1.2F, 1.4F);
            }

            if (tick >= GalathFlightData.CHARGE_AT && galath.flightTargetPosition != null) {
               galath.setCurrentAction(Action.RAPE_CHARGE);
               galath.playSound(net.minecraft.sounds.SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.0F, 0.8F);
               galath.sfx(net.minecraft.sounds.SoundEvents.ENDER_DRAGON_FLAP, 1.2F, 1.2F);
            }

            return;
         }

         Vec3 from = galath.pounceStartPos;
         Vec3 to = galath.flightTargetPosition;
         if (from == null || to == null) {
            return;
         }

         Vec3 dir = to.subtract(from).normalize();
         Vec3 next = galath.position().add(dir.scale(GalathFlightData.CHARGE_SPEED));
         if (!galath.level().noCollision(galath, galath.getBoundingBox().move(next.subtract(galath.position())))) {
            galath.flightTargetPosition = galath.position();   // into a wall: she stops there
            return;
         }

         galath.setPos(next.x, next.y, next.z);
         AABB reach = galath.getBoundingBox().inflate(0.45);
         for (Player player : galath.level().getEntitiesOfClass(Player.class, reach)) {
            if (player.isRemoved() || player.isSpectator() || BaseGirlEntity.getGirlByUUID(player.getUUID(), Boolean.valueOf(true)) != null) {
               continue;
            }

            for (WitherSkeleton skeleton : galath.summonedSkeletons) {
               Vec3 skeletonPos = skeleton.position();
               skeleton.discard();
               PacketHandler.networkWrapper
                  .sendToAllTracking(
                     new SpawnEnergyBallParticlesPacket2(skeletonPos, true),
                     new TargetPoint(skeleton.level(), skeletonPos.x, skeletonPos.y, skeletonPos.z, 50.0)
                  );
            }

            galath.summonedSkeletons.clear();
            ServerPlayer playerMP = (ServerPlayer)player;
            Vec3 spot = galath.sceneSpot(player.position());
            galath.setPos(spot.x, spot.y, spot.z);
            galath.setTargetPosition(spot);
            galath.setInteractionPlayerUUID(player.getUUID());
            galath.setAnchored(true);
            galath.setCurrentAction(Action.RAPE_INTRO);
            PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), playerMP);
            playerMP.connection.send(new ClientboundSetEntityMotionPacket(playerMP.getId(), Vec3.ZERO));
            playerMP.teleportTo((ServerLevel)galath.level(), spot.x, spot.y, spot.z, java.util.Set.of(), leechYaw(galath.getYawRotation()), GalathFlightData.LEECH_PITCH, false);   // at her, looking down
            return;
         }
      },
      galath -> {
         if (galath.getCurrentAction() == Action.RAPE_INTRO) {
            return true;
         }

         if (galath.pounceTick > GalathFlightData.CHARGE_AT + 60) {   // safety: never stuck in her charge
            return true;
         }

         Vec3 to = galath.flightTargetPosition;
         return galath.getCurrentAction() == Action.RAPE_CHARGE && to != null && galath.position().distanceTo(to) < GalathFlightData.CHARGE_SPEED;
      },
      galath -> {
         galath.flightTargetPosition = null;
         galath.pounceAim = null;
         galath.pounceStartPos = null;
         galath.pounceTick = 0;
         galath.getDataManager().set(GalathEntity.RAPE_CHARGE_PROGRESS, 0.0F);
         galath.openToGround = true;
      },
      false,
      galath -> true,
      true
   ),
   /// Magic missiles: five bolts fan out of her hand and curl in. A raised shield stops one, anything else it hits.
   MISSILES(
      galath -> {
         galath.setCurrentAction(Action.GALATH_MISSILES);
         galath.setVelocity(Vec3.ZERO);
         galath.castTick = 0;
         galath.bolts.clear();
      },
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         LivingEntity target = galath.getTargetEntity();
         if (target == null) {
            return;
         }

         int tick = ++galath.castTick;
         if (tick == 1) {                                     // the aim is fixed now: where he stands, shown on the ground
            galath.missileAim = target.position().add(0.0, target.getEyeHeight() * 0.7, 0.0);
            Vec3 floor = galath.floorUnder(target.position());
            int arrive = 22 + (int)Math.ceil(galath.position().add(0.0, 1.5, 0.0).distanceTo(galath.missileAim) / GalathFlightData.BOLT_SPEED) + 6;
            galath.attacks.circle(floor, 1.8F, GalathEntity.CHARM, arrive, com.goonercraft.boss.BossAttacks.Hit.of(galath.fightPhase() >= 3 ? 11.0F : 9.0F)
               .blockable());
         }
         Vec3 eye = galath.missileAim;
         galath.faceTarget(eye);

         if (tick >= 14 && tick <= 22 && (tick - 14) % 2 == 0) {
            int shot = (tick - 14) / 2;
            Vec3 forward = eye.subtract(galath.position()).normalize();
            Vec3 side = forward.cross(new Vec3(0.0, 1.0, 0.0)).normalize();
            Vec3 start = galath.position().add(0.0, 1.5, 0.0).add(forward.scale(0.8));
            Vec3 vel = forward.scale(0.3).add(side.scale((shot - 2) * 0.24)).add(0.0, shot % 2 == 0 ? 0.22 : -0.08, 0.0).normalize().scale(GalathFlightData.BOLT_SPEED);
            galath.bolts.add(new Vec3[]{start, vel});
            PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.BOLT, galath.getId(), start, vel), galath);
         }

         for (int i = galath.bolts.size() - 1; i >= 0; i--) {     // they curl in on the fixed aim; the circle deals the damage
            Vec3[] bolt = galath.bolts.get(i);
            Vec3 to = eye.subtract(bolt[0]).normalize();
            Vec3 vel = bolt[1].scale(0.86).add(to.scale(0.16)).normalize().scale(GalathFlightData.BOLT_SPEED);
            Vec3 moved = bolt[0].add(vel);
            HitResult wall = galath.level().clip(new ClipContext(bolt[0], moved, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, galath));
            if (wall.getType() != HitResult.Type.MISS || moved.distanceTo(eye) < 1.1) {
               galath.bolts.remove(i);
               PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.POP, galath.getId(), moved, Vec3.ZERO), galath);
            } else {
               bolt[0] = moved;
               bolt[1] = vel;
            }
         }
      },
      galath -> galath.castTick >= 74,
      galath -> {
         galath.castTick = 0;
         galath.bolts.clear();
         galath.missileAim = null;
      },
      true,
      galath -> true,
      true
   ),
   /// Hex rain: three waves of sigils burn into the floor under and around the target and are struck from the sky. The first
   /// of each wave is on the target, so standing still always gets hit; the circle closing shows when.
   SIGILS(
      galath -> {
         galath.setCurrentAction(Action.GALATH_CAST);
         galath.setVelocity(Vec3.ZERO);
         galath.castTick = 0;
         galath.sigils.clear();
      },
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         LivingEntity target = galath.getTargetEntity();
         if (target == null) {
            return;
         }

         int tick = ++galath.castTick;
         galath.faceTarget(target.position());
         if (tick == 12 || tick == 30 || tick == 48) {
            RandomSource random = galath.getRNG();
            for (int i = 0; i < 5; i++) {
               double a = random.nextDouble() * Math.PI * 2.0, r = i == 0 ? 0.0 : 2.5 + random.nextDouble() * 3.0;
               Vec3 spot = galath.floorUnder(target.position().add(Math.cos(a) * r, 0.0, Math.sin(a) * r));
               galath.sigils.add(new double[]{spot.x, spot.y, spot.z, tick + 22});
               PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.SIGIL, galath.getId(), spot, Vec3.ZERO), galath);
               galath.attacks.circle(spot, 1.4F, GalathEntity.HELLFIRE, 22, com.goonercraft.boss.BossAttacks.Hit.of(galath.fightPhase() >= 3 ? 7.0F : 6.0F));
            }
         }

         for (int i = galath.sigils.size() - 1; i >= 0; i--) {
            double[] sigil = galath.sigils.get(i);
            if (tick >= sigil[3]) {
               galath.sigils.remove(i);
               Vec3 spot = new Vec3(sigil[0], sigil[1], sigil[2]);
               PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.STRIKE, galath.getId(), spot, Vec3.ZERO), galath);
            }
         }
      },
      galath -> galath.castTick >= 78,
      galath -> {
         galath.castTick = 0;
         galath.sigils.clear();
      },
      true,
      galath -> true,
      true
   ),
   /// Blood lance: a line from her hand follows the target, locks, and a moment later the lance goes through everything on
   /// it. Step off the line, or take it on a shield.
   LANCE(
      galath -> {
         galath.setCurrentAction(Action.GALATH_LANCE);
         galath.setVelocity(Vec3.ZERO);
         galath.castTick = 0;
         galath.lanceAim = null;
      },
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         LivingEntity target = galath.getTargetEntity();
         if (target == null) {
            return;
         }

         int tick = ++galath.castTick;
         Vec3 eye = target.position().add(0.0, target.getEyeHeight() * 0.7, 0.0);
         if (galath.lanceAim == null) {
            galath.lanceAim = eye;
         }

         if (tick < 24) {
            galath.lanceAim = galath.lanceAim.add(eye.subtract(galath.lanceAim).scale(0.25));
            galath.faceTarget(galath.lanceAim);
         } else if (tick == 24) {
            PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.LOCK, galath.getId(), galath.lanceAim, Vec3.ZERO), galath);
            Vec3 from = galath.position().add(0.0, 1.5, 0.0);
            Vec3 dir = galath.lanceAim.subtract(from).normalize();
            galath.attacks.beam(from, from.add(dir.scale(30.0)), 0.6F, GalathEntity.SHADOW, 20,
               com.goonercraft.boss.BossAttacks.Hit.of(galath.fightPhase() >= 3 ? 11.0F : 9.0F).blockable()
                  .then((p, t) -> p.push(dir.x * 0.9, 0.3, dir.z * 0.9)));
         } else if (tick == 44 && galath.level() instanceof ServerLevel level) {
            Vec3 from = galath.position().add(0.0, 1.5, 0.0);
            Vec3 dir = galath.lanceAim.subtract(from).normalize();
            Vec3 to = from.add(dir.scale(30.0));
            HitResult wall = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, galath));
            if (wall.getType() != HitResult.Type.MISS) {
               to = wall.getLocation();
            }

            PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.LANCE, galath.getId(), from, to), galath);
         }
      },
      galath -> galath.castTick >= 58,
      galath -> {
         galath.castTick = 0;
         galath.lanceAim = null;
      },
      true,
      galath -> true,
      true
   ),
   /// Her open moment: she comes down worn out. Hit her and she flinches and runs from you; hurt her enough, or leave her
   /// long enough, and she takes off again. Blows land harder here.
   GROUNDED(
      galath -> {
         galath.openToGround = false;
         galath.groundStage = 0;
         galath.groundTick = 0;
         galath.groundHit = false;
         galath.groundDamage = 0.0F;
         galath.setVelocity(Vec3.ZERO);
         galath.setCurrentAction(Action.GALATH_TIRED);
         BaseGirlEntity.playRandomSound(galath, SoundHandler.GIRLS_GALATH_HMPH, true);
      },
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         galath.groundTick++;
         Vec3 here = galath.position();
         switch (galath.groundStage) {
            case 0 -> {
               double floor = galath.floorUnder(here).y;
               if (here.y - 0.3 <= floor) {
                  galath.setPos(here.x, floor, here.z);
                  galath.groundStage = 1;
                  galath.groundTick = 0;
               } else {
                  galath.setPos(here.x, here.y - 0.3, here.z);
               }
            }
            case 1 -> {
               if (galath.groundDamage >= 14.0F || galath.groundTick >= 150) {
                  galath.groundStage = 4;
                  galath.groundTick = 0;
                  galath.setCurrentAction(Action.GALATH_TAKEOFF);
               } else if (galath.groundHit) {
                  galath.groundHit = false;
                  galath.groundStage = 2;
                  galath.groundTick = 0;
                  galath.setCurrentAction(Action.GALATH_FLINCH);
               }
            }
            case 2 -> {
               if (galath.groundTick >= 10) {
                  galath.groundStage = 3;
                  galath.groundTick = 0;
                  galath.setCurrentAction(Action.RUN);
               }
            }
            case 3 -> {
               LivingEntity target = galath.getTargetEntity();
               if (target != null) {
                  Vec3 away = new Vec3(here.x - target.getX(), 0.0, here.z - target.getZ()).normalize();
                  Vec3 next = here.add(away.scale(0.26));
                  if (galath.level().isEmptyBlock(BlockPos.containing(next).above())) {
                     Vec3 floor = galath.floorUnder(next);
                     galath.setPos(next.x, floor.y, next.z);
                  }

                  galath.faceTarget(here.add(away));
               }

               if (galath.groundTick >= 30) {
                  galath.groundStage = 1;
                  galath.groundTick = 0;
                  galath.setCurrentAction(Action.GALATH_TIRED);
               }
            }
            case 4 -> {
               if (galath.groundTick > 8) {
                  galath.setPos(here.x, here.y + 0.3, here.z);
               }

               if (galath.groundTick >= 26) {
                  galath.groundStage = 5;
               }
            }
            default -> {
            }
         }
      },
      galath -> galath.groundStage >= 5,
      galath -> {
         galath.groundStage = 0;
         galath.setCurrentAction(Action.FLY);
      },
      true,
      galath -> galath.openToGround,
      true
   ),
   /// Her shield: from the second phase on, a few seconds in which only a blow from behind lands.
   SHIELD(
      galath -> {
         galath.setCurrentAction(Action.FLY);
         galath.setVelocity(Vec3.ZERO);
         galath.shieldTick = 0;
         galath.getDataManager().set(GalathEntity.SHIELD, true);
      },
      galath -> {
         galath.setVelocity(Vec3.ZERO);
         galath.shieldTick++;
      },
      galath -> galath.shieldTick >= 60,
      galath -> {
         galath.shieldTick = 0;
         galath.shieldCooldown = 800;   // 40 s: she put it up far too often
         galath.getDataManager().set(GalathEntity.SHIELD, false);
      },
      true,
      galath -> galath.fightPhase() >= 1 && galath.shieldCooldown <= 0,
      true
   );

   final IGalathUpdate updateAction;
   final IGalathStart startAction;
   final IGalathFinish finishAction;
   final GalathActionListener stopAction;
   final IGalathExecute canExecuteAction;
   public final boolean applyAttackCoolDown;
   public final boolean onlyDoThisOnPlayers;

   GalathFlightData(IGalathStart startAction, IGalathFinish finishAction, IGalathUpdate updateAction, GalathActionListener stopAction, boolean applyAttackCoolDown, IGalathExecute canExecuteAction, boolean onlyDoThisOnPlayers) {
      this.updateAction = updateAction;
      this.startAction = startAction;
      this.finishAction = finishAction;
      this.stopAction = stopAction;
      this.applyAttackCoolDown = applyAttackCoolDown;
      this.canExecuteAction = canExecuteAction;
      this.onlyDoThisOnPlayers = onlyDoThisOnPlayers;
   }

   public void executeStart(GalathEntity galath) {
      this.startAction.start(galath);
   }

   public boolean executeUpdate(GalathEntity galath) {
      return this.updateAction.update(galath);
   }

   public void checkFinished(GalathEntity galath) {
      this.finishAction.finish(galath);
   }

   public void updateFlight(GalathEntity galath) {
      this.stopAction.stop(galath);
   }

   public boolean canExecute(GalathEntity galath) {
      return this.canExecuteAction.canExecute(galath);
   }


   /// Her charge ([#RAPE]): ticks flying round to the front of him (her lane fixed then), the tick she goes, her
   /// distance in front of him, how far past him she shoots, and her speed (blocks a tick).
   static final int CHARGE_LOCK = 30;
   static final int CHARGE_AT = 52;
   static final double CHARGE_DISTANCE = 7.0;
   static final double CHARGE_OVERSHOOT = 6.0;
   static final double CHARGE_SPEED = 0.95;

   /// Where she hangs before her charge: in front of him (where he looks, flat), at his height; nearer him if a wall
   /// is in the way.
   static Vec3 chargeSpot(GalathEntity galath, LivingEntity target) {
      Vec3 look = target.getLookAngle().multiply(1.0, 0.0, 1.0);
      if (look.lengthSqr() < 1.0E-4) {
         look = galath.position().subtract(target.position()).multiply(1.0, 0.0, 1.0);
      }

      look = look.lengthSqr() < 1.0E-4 ? new Vec3(0.0, 0.0, 1.0) : look.normalize();
      for (double d = CHARGE_DISTANCE; d >= 2.5; d -= 0.5) {
         Vec3 spot = target.position().add(look.scale(d));
         if (galath.level().noCollision(galath, galath.getBoundingBox().move(spot.subtract(galath.position())))) {
            return spot;
         }
      }

      return target.position().add(look.scale(2.5)).add(0.0, 1.0, 0.0);
   }

   /// His view when her leech scene (or her cowgirl) starts: he lies on his back in front of her, facing her, looking
   /// up at her as she rides him ([#LEECH_PITCH]); his camera sits at his head on the ground
   /// (client.util.PositionData#leechCamera).
   public static float leechYaw(float galathYaw) {
      return galathYaw + 180.0F;
   }

   public static final float LEECH_PITCH = -40.0F;

   /// Her magic missiles' speed (blocks a tick; client.renderer.GalathVfx flies them the same): slow enough to be seen.
   public static final double BOLT_SPEED = 0.42;
}
