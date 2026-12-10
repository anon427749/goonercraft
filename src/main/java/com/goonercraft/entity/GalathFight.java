package com.goonercraft.entity;

import static com.goonercraft.entity.GalathEntity.*;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SpawnEnergyBallParticlesPacket2;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.SuccubusDamageSource;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.VectorMath;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// Galath as the wild boss (server, some client looks): her fight tick (phases, scripted and random flight attacks,
/// targets, summoned wither skeletons rising and their cleanup), the knockout and stand up, the energy balls and
/// sword particles. Her state stays in [GalathEntity]; the attack moves themselves are in `boss.BossAttacks`.
final class GalathFight {
   private GalathFight() {
   }

   static void resetSwordFlags(GalathEntity galath) {
      if (galath.getCurrentAction() != Action.ATTACK_SWORD) {
         galath.renderSword = false;
         galath.swordParticles = false;
      }
   }

   /// Old `EnumParticleTypes.DRAGON_BREATH` (a power particle option in 26.3).
   static PowerParticleOption portDragonBreath() {
      return PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F);
   }

   /**
    * CLIENT: tracks the energy-ball attack — spawns dragon-breath particles
    * along the weapon bone while the sword is drawn ({@code swordParticles}).
    */
   static void spawnSwordParticles(GalathEntity galath) {
      if (galath.level().isClientSide()) {
         if (galath.swordParticles) {
            Vec3 pos = galath.getPositionVector();
            Vec3 startPos = galath.getCachedBoneOffset("weaponStart").add(pos);
            Vec3 endPos = galath.getCachedBoneOffset("weaponEnd").add(pos);
            float step = 0.1F;
            RandomSource random = galath.getRNG();

            for (float t = 0.0F; t < 1.0F; t += step) {
               Vec3 lerped = RotationHelper.lerpVec3dDouble(startPos, endPos, t);

               for (int i = 0; i < 3; i++) {
                  galath.level()
                     .addParticle(
                        portDragonBreath(),
                        lerped.x + random.nextDouble() * 0.25 * (random.nextBoolean() ? 1 : -1),
                        lerped.y + random.nextDouble() * 0.25 * (random.nextBoolean() ? 1 : -1),
                        lerped.z + random.nextDouble() * 0.25 * (random.nextBoolean() ? 1 : -1),
                        0.0,
                        0.0,
                        0.0
                     );
               }
            }

            for (int i = 0; i < 3; i++) {
               galath.level()
                  .addParticle(
                     portDragonBreath(),
                     endPos.x + random.nextDouble() * 0.25 * (random.nextBoolean() ? 1 : -1) * (random.nextBoolean() ? 1 : -1),
                     endPos.y + random.nextDouble() * 0.25 * (random.nextBoolean() ? 1 : -1),
                     endPos.z + random.nextDouble() * 0.25 * (random.nextBoolean() ? 1 : -1),
                     0.0,
                     0.0,
                     0.0
                  );
            }
         }
      }
   }

   /**
    * SERVER: places the two energy-ball hitbox parts at the summoning hands
    * while the summon action is charging ({@code summonTick} in [9, 30]); both parts
    * are inactive outside that window.
    */
   static void resetEnergyBalls(GalathEntity galath) {
      galath.energyBallHitboxLeft.isActive = false;
      galath.energyBallHitboxRight.isActive = false;
      if (!(galath.summonTick < 9.0F)) {
         if (!(galath.summonTick > 30.0F)) {
            galath.energyBallHitboxLeft.isActive = true;
            galath.energyBallHitboxRight.isActive = true;
            boolean reset = galath.entityDataManager.get(ENERGY_BALLS_MIRRORED);
            Vec3 pos = galath.getPositionVector();
            Vec3 tempPos;
            Vec3 tempOffset;
            if (reset) {
               tempPos = pos;
               tempOffset = VectorMath.MirrorXZ(LEFT_ENERGY_BALL_OFFSET);
            } else {
               tempPos = pos;
               tempOffset = LEFT_ENERGY_BALL_OFFSET;
            }

            Vec3 leftPos = tempPos.add(VectorMath.rotateByYaw(tempOffset, 180.0F + galath.yBodyRot));
            Vec3 rightPos = galath.getPositionVector();
            if (reset) {
               tempPos = rightPos;
               tempOffset = VectorMath.MirrorXZ(RIGHT_ENERGY_BALL_OFFSET);
            } else {
               tempPos = rightPos;
               tempOffset = RIGHT_ENERGY_BALL_OFFSET;
            }

            Vec3 mirrorRightPos = tempPos.add(VectorMath.rotateByYaw(tempOffset, 180.0F + galath.yBodyRot));
            galath.energyBallHitboxLeft.snapTo(leftPos.x, leftPos.y, leftPos.z, galath.yBodyRot, 0.0F);
            galath.energyBallHitboxRight.snapTo(mirrorRightPos.x, mirrorRightPos.y, mirrorRightPos.z, galath.yBodyRot, 0.0F);
            galath.energyBallHitboxLeft.tick();
            galath.energyBallHitboxRight.tick();
         }
      }
   }

   static void tickSummonCounter(GalathEntity galath) {
      if (galath.getCurrentAction() != Action.SUMMON_SKELETON) {
         galath.summonTick = 0;
      } else {
         if (galath.summonTick++ > 45) {
            galath.summonTick = 0;
         }
      }
   }

   static boolean openSpot(GalathEntity galath, BlockPos pos) {
      for (int x = -2; x <= 2; x++) {
         for (int z = -2; z <= 2; z++) {
            for (int y = 0; y < 3; y++) {
               if (!galath.level().isEmptyBlock(pos.offset(x, y, z))) {
                  return false;
               }
            }

            if (Math.abs(x) <= 1 && Math.abs(z) <= 1 && galath.level().isEmptyBlock(pos.offset(x, -1, z))) {
               return false;
            }
         }
      }

      return true;
   }

   static void tickWildAI(GalathEntity galath) {
      galath.bossBar.setVisible(true);
      tickFlightCombat(galath);
      tickRapeCumKill(galath);
      tickRising(galath);
      tickFight(galath);
      GalathCompanion.tickIdleWander(galath);
   }

   static void tickFight(GalathEntity galath) {
      if (galath.shieldCooldown > 0) {
         galath.shieldCooldown--;
      }

      if (galath.skeletonCooldown > 0) {
         galath.skeletonCooldown--;
      }

      galath.stagger = Math.max(0.0F, galath.stagger - 0.04F);
      int phase = galath.fightPhase();
      if (phase != galath.scriptPhase) {   // a new phase starts its script from the top, and says so
         if (phase > galath.scriptPhase && galath.scriptPhase >= 0 && galath.getTargetEntity() != null) {
            BaseGirlEntity.sendMessageToTrackingPlayers(galath, ChatFormatting.LIGHT_PURPLE + net.minecraft.network.chat.Component.translatable("galath.boss.phase" + (phase + 1)).getString());
            galath.attacks.shake(galath.position(), 24.0F, 0.15F, 14);
            galath.level().playSound(null, galath.getX(), galath.getY(), galath.getZ(), net.minecraft.sounds.SoundEvents.WITHER_AMBIENT, galath.getSoundSource(), 2.0F, 1.4F);
         }
         galath.scriptPhase = phase;
         galath.scriptIndex = 0;
      }

      galath.bossBar.setOverlay(BossEvent.BossBarOverlay.NOTCHED_6);
      galath.bossBar.setColor(galath.entityDataManager.get(KNOCKED_DOWN) ? BossEvent.BossBarColor.YELLOW
         : phase == 2 ? BossEvent.BossBarColor.RED : phase == 1 ? BossEvent.BossBarColor.PINK : BossEvent.BossBarColor.PURPLE);
   }

   /// A blow from in front of her while her shield is up.
   static boolean shieldStops(GalathEntity galath, DamageSource source) {
      if (!galath.entityDataManager.get(SHIELD) || source.getEntity() == null) {
         return false;
      }

      Vec3 to = source.getEntity().position().subtract(galath.position()).normalize();
      Vec3 facing = Vec3.directionFromRotation(0.0F, galath.yBodyRot);
      return to.dot(facing) > 0.0;
   }

   static void tickRising(GalathEntity galath) {
      java.util.Iterator<java.util.Map.Entry<WitherSkeleton, Double>> it = galath.rising.entrySet().iterator();
      while (it.hasNext()) {
         java.util.Map.Entry<WitherSkeleton, Double> entry = it.next();
         WitherSkeleton skeleton = entry.getKey();
         if (skeleton.isRemoved()) {
            it.remove();
         } else if (skeleton.getY() >= entry.getValue()) {
            skeleton.setPos(skeleton.getX(), entry.getValue(), skeleton.getZ());
            skeleton.setNoAi(false);
            skeleton.noPhysics = false;
            skeleton.setNoGravity(false);
            it.remove();
         } else {
            skeleton.setPos(skeleton.getX(), skeleton.getY() + 0.2, skeleton.getZ());
         }
      }
   }

   static void clearStaleTarget(GalathEntity galath) {
      if (galath.hasMaster()) {
         if (galath.getTargetEntity() == null) {
            int attackProgress = galath.entityDataManager.get(TARGET_ENTITY_ID);
            if (attackProgress != -1) {
               if (galath.flightAction != null) {
                  galath.flightAction.updateFlight(galath);
               }

               galath.flightAction = null;
               galath.setCurrentAction(Action.NULL);
            }
         }
      }
   }

   /**
    * SERVER: the tamed rape/corrupt scenes' shared tick — targets the
    * nearest player or mob in a radius (7 tamed / 20 wild), picks flight
    * actions (see {@link #initFlightData(galath)}), keeps the energy-ball
    * hitboxes synced and watches the flight target validity.
    */
   static void tickFlightCombat(GalathEntity galath) {
      if (!Action.isAnyAction(galath, Action.MASTERBATE, Action.HUG_MANG)) {
         if (galath.getInteractionPlayerUUID() == null) {
            clearStaleTarget(galath);
            acquireTarget(galath);
            tickFlightAction(galath);
            checkFlightFinished(galath);
            updateRepositionNoClip(galath);
            tickKnockoutFlight(galath);
            freezeWhileKnockedOut(galath);
            handleKnockout(galath);
            tickStandUp(galath);
            pruneDeadSkeletons(galath);
            spawnSkeletonParticles(galath);
            discardSkeletonsWhileKnockedDown(galath);
            discardFarSkeletons(galath);
         }
      }
   }

   static void tickRapeCumKill(GalathEntity galath) {
      if (!galath.hasMaster()) {
         Action action = galath.getCurrentAction();
         if (action != Action.RAPE_CUM) {
            galath.rapeCumTicks = 0;
         } else {
            Player player = galath.getPlayerEntity();
            if (player == null) {
               galath.rapeCumTicks = 0;
            } else if (++galath.rapeCumTicks == 15) {
               portHurt(player, new SuccubusDamageSource(galath), 2.1474836E9F);
               galath.releaseVictim(player);
            }
         }
      }
   }

   static void discardSkeletonsWhileKnockedDown(GalathEntity galath) {
      if (galath.entityDataManager.get(KNOCKED_DOWN)) {
         for (WitherSkeleton skeleton : galath.summonedSkeletons) {
            if (!skeleton.isRemoved()) {
               PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(skeleton.position(), true), galath);
               skeleton.discard();
            }
         }

         galath.summonedSkeletons.clear();
      }
   }

   static void discardFarSkeletons(GalathEntity galath) {
      LivingEntity target = galath.getTargetEntity();
      if (target != null) {
         for (WitherSkeleton skeleton : galath.summonedSkeletons) {
            if (!skeleton.isRemoved() && !(target.distanceTo(skeleton) < 15.0F)) {
               PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(skeleton.position(), true), galath);
               skeleton.discard();
            }
         }
      }
   }

   static boolean hasFlightTarget(GalathEntity galath) {
      LivingEntity target = galath.getTargetEntity();
      if (target == null) {
         return false;
      } else if (target.isRemoved()) {
         return false;
      } else if (target.level().dimension() != galath.level().dimension()) {
         return false;
      } else {
         float dist = galath.getDistance(target);
         float maxDist = galath.hasMaster() ? 16.0F : 30.0F;
         if (dist > maxDist) {
            return false;
         } else if (!(target instanceof Player)) {
            return true;
         } else {
            Player player = (Player)target;
            if (BaseGirlEntity.getActiveSceneInfo(player.getUUID()) != null) {
               return false;
            } else {
               return player.isCreative() ? false : !player.isSpectator();
            }
         }
      }
   }

   static void dropTarget(GalathEntity galath) {
      if (galath.getTargetEntity() != null) {
         galath.setTargetEntity(null);
         if (galath.flightAction != null) {
            galath.flightAction.updateFlight(galath);
         }

         galath.flightAction = null;
         if (!galath.entityDataManager.get(KNOCKED_DOWN)) {
            galath.setCurrentAction(Action.NULL);
         }
      }
   }

   static Monster getMobInBox(GalathEntity galath, AABB aabb) {
      List mobs = galath.level().getEntitiesOfClass(Monster.class, aabb);
      if (mobs.isEmpty()) {
         return null;
      }

      ArrayList validMobs = new ArrayList();

      for (Monster mob : (java.util.Collection<Monster>) (mobs) ) {
         if (com.goonercraft.MobPredicates.isValidTarget(mob)) {
            validMobs.add(mob);
         }
      }

      Vec3 eyePos = galath.getPositionVector().add(0.0, galath.getEyeHeight(), 0.0);

      for (Monster mob : (java.util.Collection<Monster>) (validMobs) ) {
         if (com.goonercraft.MobPredicates.isDaylight(galath.level(), eyePos, mob)) {
            return mob;
         }
      }

      return null;
   }

   static Player getPlayerInBox(GalathEntity galath, AABB aabb) {
      List players = galath.level()
         .getEntitiesOfClass(Player.class, aabb, player -> !player.isCreative() && !player.isSpectator());
      return players.isEmpty() ? null : (Player)players.get(0);
   }

   /**
    * SERVER: acquires a flight target — the nearest player (wild) or mob
    * (tamed) within the search box, and switches to CHANGE_POSITION to
    * approach it. See {@link #getPlayerInBox(galath, AxisAlignedBB)} /
    * {@link #getMobInBox(galath, AxisAlignedBB)}.
    */
   static void acquireTarget(GalathEntity galath) {
      if (!hasFlightTarget(galath)) {
         if (galath.getInteractionPlayerUUID() == null) {
            boolean hasMaster = galath.hasMaster();
            float offset = hasMaster ? 7.0F : 20.0F;
            Vec3 box = new Vec3(offset, offset, offset);
            Vec3 pos = galath.getPositionVector();
            Vec3 min = pos.subtract(box);
            Vec3 max = pos.add(box);
            AABB aabb = new AABB(
               min.x, min.y, min.z, max.x, max.y, max.z
            );
            Object target = hasMaster ? getMobInBox(galath, aabb) : getPlayerInBox(galath, aabb);
            if (target == null) {
               dropTarget(galath);
            } else {
               galath.setTargetEntity((LivingEntity)target);
               BaseGirlEntity.girlPlaySound(galath, SoundHandler.GIRLS_GALATH_DIALOG[1], true);
               if (galath.flightAction != null) {
                  galath.flightAction.updateFlight(galath);
               }

               galath.flightAction = GalathFlightData.CHANGE_POSITION;
               galath.flightAction.executeStart(galath);
            }
         }
      }
   }

   /// Bound: his fight is hers ([CompanionAssist]): the mob that hurt him, or that he hit, is her target now (her tamed
   /// flight combat takes it from there), unless she is busy with one already.
   static void assist(GalathEntity galath, LivingEntity target) {
      if (galath.getInteractionPlayerUUID() != null || galath.getTargetEntity() == target
         || hasFlightTarget(galath) && galath.getTargetEntity().isAlive()) {
         return;
      }

      galath.setTargetEntity(target);
      if (galath.flightAction != null) {
         galath.flightAction.updateFlight(galath);
      }

      galath.flightAction = GalathFlightData.CHANGE_POSITION;
      galath.flightAction.executeStart(galath);
   }

   static void clearFlightAction(GalathEntity galath) {
      galath.flightAction = null;
   }

   static boolean canInitFlight(GalathEntity galath, GalathFlightData flightData) {
      return flightData.onlyDoThisOnPlayers && !(galath.getTargetEntity() instanceof Player) ? false : flightData.canExecute(galath);
   }

   /// The next attack of her script that can happen now.
   static GalathFlightData nextScripted(GalathEntity galath) {
      GalathFlightData[] script = SCRIPT[galath.fightPhase()];
      for (int i = 0; i < script.length; i++) {
         GalathFlightData next = script[galath.scriptIndex++ % script.length];
         if (canInitFlight(galath, next)) {
            return next;
         }
      }

      return GalathFlightData.CHANGE_POSITION;
   }

   /**
    * SERVER: selects and starts the next flight action — if a scene player is
    * bound the current action stops; otherwise a random executable
    * {@link GalathFlightData} action is started (with the attack cooldown
    * collapsing into CHANGE_POSITION when it applies).
    */
   static void initFlightData(GalathEntity galath) {
      if (!galath.entityDataManager.get(KNOCKED_DOWN)) {
         GalathFlightData flightData = galath.flightAction;
         if (galath.getInteractionPlayerUUID() != null) {
            if (flightData != null) {
               flightData.updateFlight(galath);
            }

            galath.flightAction = null;
         } else if (flightData != null && flightData.applyAttackCoolDown) {
            flightData.updateFlight(galath);
            galath.flightAction = GalathFlightData.CHANGE_POSITION;
            galath.flightAction.executeStart(galath);
         } else {
            GalathFlightData[] values = GalathFlightData.values();

            GalathFlightData chosen;
            if (!galath.hasMaster()) {
               chosen = nextScripted(galath);
            } else {
               do {
                  chosen = values[galath.getRNG().nextInt(values.length)];
               } while (!canInitFlight(galath, chosen));
            }

            galath.flightAction = chosen;
            if (flightData != null) {
               flightData.updateFlight(galath);
            }

            galath.flightAction.executeStart(galath);
         }
      }
   }

   static void tickFlightAction(GalathEntity galath) {
      if (galath.getTargetEntity() == null) {
         clearFlightAction(galath);
      } else if (galath.flightAction == null) {
         initFlightData(galath);
      } else {
         if (galath.flightAction.executeUpdate(galath)) {
            initFlightData(galath);
         }
      }
   }

   static void checkFlightFinished(GalathEntity galath) {
      if (galath.flightAction != null) {
         galath.flightAction.checkFinished(galath);
      }
   }

   static void updateRepositionNoClip(GalathEntity galath) {
      if (galath.flightAction == GalathFlightData.CHANGE_POSITION) {
         int progress = galath.getAttackProgress();
         galath.noPhysics = progress == 0;
         if (!galath.level().isEmptyBlock(galath.getPosition())) {
            galath.noPhysics = true;
         }
      }
   }

   static void tickKnockoutFlight(GalathEntity galath) {
      if (galath.getCurrentAction() == Action.KNOCK_OUT_FLY) {
         BlockPos pos = galath.getPosition();
         galath.noPhysics = false;
         galath.setAnchored(false);
         Vec3 free = galath.nudgeFree();   // flung into the ground or a wall: just out of it (at most 2 blocks)
         if (free != galath.position()) {
            galath.setPos(free.x, free.y, free.z);
         }

         if (!(galath.level().getBlockState(pos).getBlock() instanceof LiquidBlock)) {
            if (galath.onGround()) {
               galath.setTargetPosition(galath.position());
               galath.setDeltaMovement(Vec3.ZERO);
               galath.setCurrentAction(Action.KNOCK_OUT_GROUND);
            }
         } else {
            BlockPos surfacePos = pos;

            while (galath.level().getBlockState(surfacePos.above()).getBlock() instanceof LiquidBlock) {
               surfacePos = surfacePos.above();
            }

            for (int x = -1; x < 2; x++) {
               for (int z = -1; z < 2; z++) {
                  galath.level().setBlockAndUpdate(surfacePos.offset(x, 0, z), Blocks.OBSIDIAN.defaultBlockState());
               }
            }

            surfacePos = surfacePos.above();
            galath.setPositionAndUpdate(surfacePos.getX(), surfacePos.getY(), surfacePos.getZ());
            galath.setTargetPosition(Vec3.atLowerCornerOf(surfacePos));
            PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(Vec3.atLowerCornerOf(surfacePos), true), galath);
            ((ServerLevel)galath.level())
               .getChunkSource()
               .sendToTrackingPlayers(
                  galath,
                  new ClientboundSoundPacket(
                     BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.LAVA_EXTINGUISH),
                     SoundSource.AMBIENT,
                     galath.getX(),
                     galath.getY(),
                     galath.getZ(),
                     1.0F,
                     1.0F,
                     galath.getRNG().nextLong()
                  )
               );
            galath.setCurrentAction(Action.KNOCK_OUT_GROUND);
         }
      }
   }

   static void freezeWhileKnockedOut(GalathEntity galath) {
      Action action = galath.getCurrentAction();
      if (action == Action.KNOCK_OUT_GROUND || action == Action.KNOCK_OUT_STAND_UP) {
         Vec3 motion = galath.getDeltaMovement();
         galath.setDeltaMovement(0.0, galath.entityDataManager.get(DEFEATED) ? 0.0 : motion.y, 0.0);
      }
   }

   static void handleKnockout(GalathEntity galath) {
      if (galath.getCurrentAction() == Action.KNOCK_OUT_GROUND) {
         if (!galath.entityDataManager.get(DEFEATED)) {
            if (!(++galath.knockedOutTicks < galath.knockTicks)) {
               galath.setCurrentAction(Action.KNOCK_OUT_STAND_UP);
               galath.standUpTicks = 0;
               galath.knockedOutTicks = 0;
               galath.knockTicks = 50;
            }
         }
      }
   }

   static void tickStandUp(GalathEntity galath) {
      if (galath.getCurrentAction() == Action.KNOCK_OUT_STAND_UP) {
         galath.standUpTicks++;
         if (galath.standUpTicks == 20.0 && !galath.level().isClientSide()) {      // the burst as she rises: shown first, then it throws him back
            Vec3 pos = galath.getPositionVector();
            galath.attacks.ring(pos, 0.0F, 2.5F, 2.5F, SHADOW, 19, com.goonercraft.boss.BossAttacks.Hit.of(3.0F).then((p, t) -> {
               Vec3 dir = p.position().subtract(t.a).multiply(1.0, 0.0, 1.0).normalize();
               p.setDeltaMovement(dir.x, 0.8, dir.z);
               if (p instanceof ServerPlayer playerMP) {
                  playerMP.connection.send(new ClientboundSetEntityMotionPacket(playerMP));
               }
            }));
         }
         if (galath.standUpTicks == 39.0) {
            galath.setNoGravity(true);
            galath.setVelocity(0.0, 0.6F, 0.0);
            galath.paralyzedTold = false;
         }

         if (!(galath.standUpTicks < 58.0)) {
            galath.setVelocity(Vec3.ZERO);
            galath.entityDataManager.set(KNOCKED_DOWN, false);
            galath.standUpTicks = 0;
            galath.setNoGravity(true);
            galath.setCurrentAction(Action.FLY);   // up in the air again (the stand-up looped: burst, jump, fall, again)
         }
      }
   }

   static void pruneDeadSkeletons(GalathEntity galath) {
      ArrayList deadSkeletons = new ArrayList();

      for (WitherSkeleton skeleton : galath.summonedSkeletons) {
         if (skeleton.isRemoved()) {
            deadSkeletons.add(skeleton);
         }
      }

      for (WitherSkeleton skeleton : (java.util.Collection<WitherSkeleton>) (deadSkeletons) ) {
         galath.summonedSkeletons.remove(skeleton);
      }
   }

   static void spawnSkeletonParticles(GalathEntity galath) {
      for (WitherSkeleton skeleton : galath.summonedSkeletons) {
         if (!skeleton.isRemoved() && skeleton.tickCount % 10 == 0) {
            ((ServerLevel)galath.level())
               .getChunkSource()
               .sendToTrackingPlayers(
                  skeleton,
                  new ClientboundLevelParticlesPacket(
                     portDragonBreath(),
                     false,
                     false,
                     (float)skeleton.getX(),
                     (float)skeleton.getY(),
                     (float)skeleton.getZ(),
                     0.2F * ThreadNames.randomSign(),
                     skeleton.getEyeHeight() / 2.0F,
                     0.2F * ThreadNames.randomSign(),
                     0.0F,
                     5
                  )
               );
         }
      }
   }
}
