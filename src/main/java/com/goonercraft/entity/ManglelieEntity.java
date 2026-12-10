package com.goonercraft.entity;

import com.goonercraft.client.entity.CumTrails;
import com.goonercraft.client.entity.PortFamiliesDClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.Main;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.client.model.ManglelieNpcModel;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.client.renderer.ManglelieRenderer;
import com.goonercraft.entity.ai.AvoidPlayerGoal;
import com.goonercraft.save.HivesData;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.save.CustomModelCodesData;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.renderer.DynamicTrailRenderer;
import com.goonercraft.util.TrigMath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

/**
 * <b>Role.</b> Manglelie ("Mang") — an adult imp woman (18+), Galath's
 * daughter, bound to her. Wild Mangles wander near hives; when a Galath finds one
 * (see {@link GalathEntity#rapeCumTicks()}) she adopts it and it rides her head
 * ({@link Action#RIDE_MOMMY_HEAD}). The corrupting mechanic: while the tamed
 * Galath is in the corrupt state, Mang picks a nearby mob, holds it in a
 * magical beam (arrow shot from the Galath at 28 ticks), and after ~60 ticks
 * the mob converts into a threesome scene (slow/fast/cum, shared animations
 * with the Galath).
 * <p>
 * <b>State.</b> Own data keys (do not reorder): {@code GALATH_PARTNER_UUID} (111) = Galath
 * partner UUID, {@code CORRUPTING} (112) = corrupting flag, {@code CORRUPT_ENTITY_ID} (113) = corrupt
 * target entity id (-1 none), {@code CORRUPT_START_TIME} (114) = corrupt start world time,
 * {@code SCARED} (115) = scared-flag (set by {@link AvoidPlayerGoal}).
 * {@code removeOnNextTick} = despawned flag, {@code wild} = wild flag.
 * <p>
 * <b>Flow.</b> {@link #handleCorruptInit()} seeks an unbound Galath within 15
 * blocks and runs to her; {@link #handlePartnerLook()} binds the pair
 * (Galath gets {@code setMangleliePartnerUUID}); the corrupt cycle is
 * {@link #handleCorruptStart()} (pick a valid target mob) -&gt;
 * {@link #handleCorruptTimer()} (28 ticks, then the arrow shot) -&gt;
 * {@link #handleCorruptTick()} (60 ticks total, then release) with the
 * threesome actions handled by {@link #handleThreesomeState()} and the
 * animation overrides in {@link #handleActionAnimationOverrides(Action, String, boolean, AnimationEvent)}.
 * <p>
 * <b>Pitfalls.</b> {@link #setCurrentAction(Action)} persists the cum time on
 * {@link Action#THREESOME_CUM} (server) and guards the threesome loops.
 * {@link #updateAITasks()} despawns her when the {@code removeOnNextTick} flag is set or
 * her mommy disowns her. She has her own health; her Galath and his master can't hurt her
 * ({@link #attackEntityFrom(DamageSource, float)}). The eyes controller only
 * animates while a corrupt target exists. {@link #getYawRotation()} flips
 * 180 degrees during the threesome render.
 */
public class ManglelieEntity extends BaseGirlEntity {
   public static final EntityDataAccessor<String> GALATH_PARTNER_UUID = SynchedEntityData.defineId(ManglelieEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> CORRUPTING = SynchedEntityData.defineId(ManglelieEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Integer> CORRUPT_ENTITY_ID = SynchedEntityData.defineId(ManglelieEntity.class, EntityDataSerializers.INT);
   public static final EntityDataAccessor<String> CORRUPT_START_TIME = SynchedEntityData.defineId(ManglelieEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> SCARED = SynchedEntityData.defineId(ManglelieEntity.class, EntityDataSerializers.BOOLEAN);
   private UUID galathPartnerUUID = null;
   public boolean armPoseNoTarget = true;
   public Vec3 ZERO_VECTOR = Vec3.ZERO;
   public float armPoseBlend = 0.0F;
   boolean wild = true;
   boolean despawned = false;
   boolean corrupting = false;
   public float headLookTargetYaw = 0.0F;
   public float rotationLerp = 0.0F;
   public float headLookYaw = 0.0F;
   public float headLookPitch = 0.0F;
   boolean removeOnNextTick = false;
   boolean modelCodeLoaded = false;
   public int cockStage = 2;

   public ManglelieEntity(EntityType<? extends ManglelieEntity> type, Level world) {
      super(type, world);
   }

   public ManglelieEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.MANGLELIE.get(), world);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(GALATH_PARTNER_UUID, "");
      this.entityDataManager.register(CORRUPTING, false);
      this.entityDataManager.register(CORRUPT_ENTITY_ID, -1);
      this.entityDataManager.register(CORRUPT_START_TIME, "");
      this.entityDataManager.register(SCARED, false);
   }

   @Override
   public String getDisplayNameText() {
      return "Manglelie";
   }

   @Override
   protected void initEntityAI() {
      super.initEntityAI();
      this.tasks.addTask(1, new AvoidPlayerGoal(this, 20.0F, 1.0, 1.2));
   }

   @Override
   public float getScaleFactor() {
      return 0.0F;
   }

   public void setCorrupting(boolean corrupting) {
      this.entityDataManager.set(CORRUPTING, corrupting);
   }

   public boolean isCorrupting() {
      return this.entityDataManager.get(CORRUPTING);
   }

   @Nullable
   public UUID getCorruptPlayerUUID() {
      String corruptPlayerStr = this.entityDataManager.get(GALATH_PARTNER_UUID);
      if ("".equals(corruptPlayerStr)) {
         return null;
      }

      try {
         return UUID.fromString(corruptPlayerStr);
      } catch (Exception ex) {
         ex.printStackTrace();
         return null;
      }
   }

   @Override
   public boolean shouldRenderNameTag() {
      return !this.isCorrupting();
   }

   @Nullable
   public GalathEntity getGalathPartner(boolean server) {
      UUID uuid = this.getCorruptPlayerUUID();
      if (uuid == null) {
         return null;
      }

      BaseGirlEntity girl = server ? BaseGirlEntity.getServerGirlEntity(uuid) : BaseGirlEntity.getClientGirlEntity(uuid);
      return !(girl instanceof GalathEntity) ? null : (GalathEntity)girl;
   }

   public void setGalathPartnerUUID(UUID uuid) {
      if (uuid == null) {
         this.entityDataManager.set(GALATH_PARTNER_UUID, "");
      } else {
         this.entityDataManager.set(GALATH_PARTNER_UUID, uuid.toString());
      }
   }

   @Override
   public Float getYawRotation() {
      float yaw = super.getYawRotation();
      // Same test as ManglelieNpcModel.isInThreesome (inlined: this also runs on the server, ManglelieNpcModel is a client model class).
      if (Action.isAnyAction(this, Action.THREESOME_SLOW, Action.THREESOME_FAST, Action.THREESOME_CUM)) {
         yaw += 180.0F;
      }

      return yaw;
   }

   public void markDespawned() {
      this.despawned = true;
   }

   /**
    * BOTH sides, every AI tick: dispatches the whole Mang state machine —
    * model-code load, threesome positioning, partner binding, the corrupt
    * seek/start/tick/timer/finish cycle and gravity control; removes herself
    * when the despawn flag is set.
    */
   @Override
   public void updateAITasks() {
      if (this.removeOnNextTick) {
         this.discard();
      } else {
         this.loadModelCode();
         this.handleThreesomeState();
         super.updateAITasks();
         this.handlePartnerLook();
         this.handleCorruptInit();
         this.handleCorruptEntity();
         this.handleCorruptTick();
         this.handleCorruptStart();
         this.updateCorruptGravity();
         this.handleCorruptTimer();
         this.handleGalathPartner();
         this.handleCorruptFinish();
      }
   }

   void handleCorruptFinish() {
      if (this.getCorruptPlayerUUID() != null) {
         this.wild = false;
      }

      if (!this.wild) {
         if (this.getGalathPartner(true) == null) {
            System.out.println("removed non-wild mang for lack of mommy");
            this.discard();
         }
      }
   }

   void handleGalathPartner() {
      GalathEntity galath = this.getGalathPartner(true);
      if (galath != null) {
         if (galath.getMangleliePartnerUUID() != null) {
            if (!this.getGirlId().equals(galath.getMangleliePartnerUUID())) {
               System.out.println("removed non-wild mang cuz her mommy disowned her and got another mang");
               this.discard();
            }
         }
      }
   }

   public static GalathEntity getGalathPartnerOf(BaseGirlEntity girl, boolean server) {
      return !(girl instanceof ManglelieEntity) ? null : ((ManglelieEntity)girl).getGalathPartner(server);
   }

   public long getCorruptStartTime() {
      String timeStr = this.entityDataManager.get(CORRUPT_START_TIME);
      if ("".equals(timeStr)) {
         return -1L;
      }

      try {
         return Long.parseLong(timeStr);
      } catch (Exception ex) {
         return -1L;
      }
   }

   public void setCorruptStartTime(long time) {
      this.entityDataManager.set(CORRUPT_START_TIME, Long.toString(time));
      this.corrupting = false;
   }

   /**
    * SERVER: the corrupt timer — 28 ticks after the corrupt start she fires
    * an arrow from the Galath's position (3.5 above) at the corrupt target
    * and marks the shot as done.
    */
   void handleCorruptTimer() {
      long corruptStart = this.getCorruptStartTime();
      if (corruptStart != -1L) {
         long worldTime = this.level().getGameTime();
         if (!((float)worldTime < 28.0F + (float)corruptStart)) {
            if (!this.corrupting) {
               Entity corruptEntity = this.getCorruptEntity();
               if (corruptEntity != null) {
                  GalathEntity galath = this.getGalathPartner(true);
                  if (galath != null) {
                     Arrow arrow = new Arrow(this.level(), this, new ItemStack(Items.ARROW), null);
                     Vec3 startPos = galath.getPositionVector().add(0.0, 3.5, 0.0);
                     arrow.snapTo(startPos.x, startPos.y, startPos.z);
                     Vec3 targetPos = corruptEntity.position();
                     Vec3 dir = targetPos.subtract(startPos).normalize();
                     arrow.setDeltaMovement(dir.x * 4.0, dir.y * 4.0, dir.z * 4.0);
                     BaseGirlEntity.girlPlaySound(galath, SoundEvents.ARROW_SHOOT, true);
                     this.level().addFreshEntity(arrow);
                     this.corrupting = true;
                  }
               }
            }
         }
      }
   }

   /// Old `addPotionEffect(effect)` override: this entity ignores every effect.
   @Override
   public boolean addEffect(MobEffectInstance effect, @Nullable Entity source) {
      return false;
   }

   void updateCorruptGravity() {
      boolean corrupting = this.getCorruptPlayerUUID() != null;
      this.setNoGravity(corrupting);
      this.noPhysics = corrupting;
   }

   @Override
   public boolean canBeCollidedWith() {
      return this.getCorruptPlayerUUID() == null;
   }

   /// Client only.
   @Override
   public Vec3 renderCustomModelTransform(Object mc, CustomModelEntity scene, LivingEntity entity, float partialTicks) {
      if (this.isLocallyRegistered()) {
         return super.renderCustomModelTransform(mc, scene, entity, partialTicks);
      }

      if (!this.isCorrupting()) {
         return super.renderCustomModelTransform(mc, scene, entity, partialTicks);
      }

      GalathEntity galath = this.getGalathPartner(false);
      if (galath == null) {
         return super.renderCustomModelTransform(mc, scene, entity, partialTicks);
      }

      ManglelieRenderer.renderGalathInteract(galath, partialTicks, scene);
      return ManglelieRenderer.getLookVector(galath, partialTicks);
   }

   public float getCorruptProgress(float partialTicks) {
      long corruptStart = this.getCorruptStartTime();
      if (corruptStart == -1L) {
         return 0.0F;
      }

      long worldTime = this.level().getGameTime();
      float elapsed = (float)(worldTime - corruptStart);
      return (elapsed + partialTicks) / 28.0F;
   }

   @Nullable
   public Entity getCorruptEntity() {
      int corruptId = this.entityDataManager.get(CORRUPT_ENTITY_ID);
      return corruptId == -1 ? null : this.level().getEntity(corruptId);
   }

   void setCorruptEntity(int entityId) {
      this.entityDataManager.set(CORRUPT_ENTITY_ID, entityId);
      this.setCorruptStartTime(entityId == -1 ? -1L : this.level().getGameTime());
   }

   void handleCorruptEntity() {
      Entity corruptEntity = this.getCorruptEntity();
      if (corruptEntity != null) {
         GalathEntity galath = this.getGalathPartner(true);
         if (galath == null) {
            this.setCorruptEntity(-1);
         } else if (!this.isCorrupting()) {
            this.setCorruptEntity(-1);
         } else {
            if (isGalathBlocked(corruptEntity, galath)) {
               this.setCorruptEntity(-1);
            }
         }
      }
   }

   /**
    * SERVER: valid-corrupt-target test — the target must be alive, in the
    * Galath's dimension, daylight-visible, within 15 blocks horizontally and
    * in front of the Galath's aim.
    */
   public static boolean isGalathBlocked(Entity entity, GalathEntity galath) {
      if (entity.isRemoved()) {
         return true;
      }

      if (entity.level().dimension() != galath.level().dimension()) {
         return true;
      }

      if (!com.goonercraft.MobPredicates.isValidTarget(entity)) {
         return true;
      }

      if (!com.goonercraft.MobPredicates.isDaylight(galath.level(), galath.getTargetPosition().add(0.0, galath.getEyeHeight(), 0.0), entity)) {
         return true;
      }

      Vec3 offset = entity.position().subtract(galath.getPositionVector());
      if (offset.x * offset.x + offset.z * offset.z > 225.0) {
         return true;
      }

      Float aimYaw = GalathEntity.getAimYaw(galath, 0.0F);
      float yaw = aimYaw == null ? galath.yHeadRot : aimYaw;
      Vec3 rotated = VectorMath.rotateByYaw(offset, yaw);
      return rotated.z < 0.0;
   }

   /// Old `new AxisAlignedBB(BlockPos, BlockPos)` (block corners).
   private static AABB portBox(BlockPos from, BlockPos to) {
      return new AABB(Vec3.atLowerCornerOf(from), Vec3.atLowerCornerOf(to));
   }

   /**
    * SERVER: the corrupt target selection — while corrupting with no bound
    * entity, scans for a valid mob (per {@link #isGalathBlocked(Entity, GalathEntity)})
    * within 15 blocks of the Galath and binds its entity id.
    */
   void handleCorruptStart() {
      if (this.getCorruptEntity() == null) {
         if (this.isCorrupting()) {
            GalathEntity galath = this.getGalathPartner(true);
            if (galath != null) {
               if (galath.getInteractionPlayerUUID() == null) {
                  if (galath.getCurrentAction() != Action.MASTERBATE) {
                     BlockPos center = galath.getPosition();
                     BlockPos range = new BlockPos(15, 15, 15);

                     for (Monster mob : this.level()
                        .getEntitiesOfClass(Monster.class, portBox(center.offset(range), center.subtract(range)))) {
                        if (!isGalathBlocked(mob, galath)) {
                           this.setCorruptEntity(mob.getId());
                           return;
                        }
                     }
                  }
               }
            }
         }
      }
   }

   /**
    * SERVER: releases the corrupt target 60 ticks after the start and
    * unbinds it.
    */
   void handleCorruptTick() {
      Entity corruptEntity = this.getCorruptEntity();
      if (corruptEntity != null) {
         GalathEntity galath = this.getGalathPartner(true);
         if (galath != null) {
            long corruptStart = this.getCorruptStartTime();
            if (corruptStart != -1L) {
               long worldTime = this.level().getGameTime();
               long elapsed = worldTime - this.getCorruptStartTime();
               if (!((float)elapsed < 60.0F)) {
                  this.corrupting = false;
                  this.setCorruptEntity(-1);
               }
            }
         }
      }
   }

   /**
    * SERVER: completes the adoption — binds the Galath partner UUID both
    * ways, marks her corrupting and rides the mommy's head; un-anchors the
    * Galath if she was mid-hug.
    */
   /// SERVER: her mommy (born to her, [Pregnancy]): the adoption completes on her next look ([#handlePartnerLook]).
   public void adoptBy(GalathEntity galath) {
      this.galathPartnerUUID = galath.getGirlId();
   }

   void handlePartnerLook() {
      if (this.galathPartnerUUID != null) {
         BaseGirlEntity partner = BaseGirlEntity.getServerGirlEntity(this.galathPartnerUUID);
         if (partner instanceof GalathEntity) {
            GalathEntity galath = (GalathEntity)partner;
            this.setGalathPartnerUUID(this.galathPartnerUUID);
            galath.setMangleliePartnerUUID(this.getGirlId());
            GalathOwnersData.markAsManglelieOwned(galath.getGirlId());   // born to her: she goes into the horn with her and comes back out
            this.setCorrupting(true);
            this.setCurrentAction(Action.RIDE_MOMMY_HEAD);
            this.galathPartnerUUID = null;
            if (galath.getCurrentAction() == Action.HUG_MANG) {
               galath.setAnchored(false);
               galath.setCurrentAction((Action)null);
            }
         }
      }
   }

   @Override
   public void setCurrentAction(Action action) {
      if (!this.scenes().blocks(action)) {
         if (!this.level().isClientSide() && action == Action.THREESOME_CUM) {
            GalathOwnersData.saveCumTime(this.getInteractionPlayerUUID(), this.level().getGameTime());
         }

         super.setCurrentAction(action);
      }
   }

   /**
    * SERVER: the threesome position lock — while corrupting with no threesome
    * action running, keeps her anchored on the Galath's head.
    */
   void handleThreesomeState() {
      if (this.isCorrupting() && !Action.isAnyAction(this, Action.THREESOME_SLOW, Action.THREESOME_CUM, Action.THREESOME_FAST)) {
         GalathEntity galath = this.getGalathPartner(true);
         if (galath != null) {
            if (!galath.isRemoved() && this.getGirlId().equals(galath.getMangleliePartnerUUID())) {
               this.setYawRotation(0.0F);
               this.setTargetPosition(galath.getPositionVector());
               this.setAnchored(true);
            } else {
               Main.LOGGER.warn("A dead mommy has been saved onto a mang. Deleting her and creating a new one");
               this.discard();
            }
         }
      }
   }

   @Override
   public void setYawRotation(float yaw) {
      super.setYawRotation(yaw);
   }

   /// Client only.
   @Override
   public Vec3 transformRenderOffset(Vec3 vec, float partialTicks) {
      if (!this.isCorrupting()) {
         return vec;
      }

      if (ManglelieNpcModel.isInThreesome(this)) {
         return vec;
      }

      GalathEntity galath = this.getGalathPartner(false);
      return galath == null ? vec : ManglelieRenderer.getLookVector(galath, partialTicks);
   }

   /**
    * SERVER: seeks an unbound Galath within 15 blocks and runs to her (RUN +
    * pathing); stands still when none is found.
    */
   void handleCorruptInit() {
      if (!this.isCorrupting()) {
         if (this.getCorruptPlayerUUID() == null) {
            BlockPos center = this.getPosition();
            BlockPos min = center.offset(-15, -15, -15);
            BlockPos max = center.offset(15, 15, 15);
            AABB aabb = portBox(min, max);
            List galaths = this.level().getEntitiesOfClass(GalathEntity.class, aabb);
            GalathEntity chosen = null;

            for (GalathEntity galath : (java.util.Collection<GalathEntity>) (galaths) ) {
               if (!galath.isRemoved() && galath.getMangleliePartner(true) == null && galath.onGround()) {
                  chosen = galath;
                  break;
               }
            }

            if (chosen == null) {
               if (this.getCurrentAction() == Action.RUN) {
                  this.setCurrentAction((Action)null);
                  this.getNavigator().stop();
               }
            } else if (this.getCurrentAction() != Action.RIDE_MOMMY_HEAD) {
               this.setCurrentAction(Action.RUN);
               Vec3 selfPos = this.getPositionVector();
               Vec3 partnerPos = chosen.getPositionVector();
               Vec3 delta = partnerPos.subtract(selfPos);
               float yaw = (float)TrigMath.sinDegrees(Math.atan2(delta.z, delta.x)) - 90.0F;
               this.setYawRotation(yaw);
               this.pathNavigator = this.getNavigator();
               this.pathNavigator.stop();
               this.pathNavigator.moveTo(chosen, 0.65F);
            }
         }
      }
   }

   public boolean isLookingAtGalathEntity(Entity entity, float partialTicks) {
      GalathEntity galath = this.getGalathPartner(partialTicks == 1.0F);
      if (galath == null) {
         return false;
      }

      Vec3 lookVec = com.goonercraft.util.EntityLookVectorHelper.getEntityLookVector(this, partialTicks);
      return this.isThrowBlocked(com.goonercraft.util.EntityLookVectorHelper.getEntityLookVector(entity, partialTicks).subtract(lookVec), galath, partialTicks);
   }

   public boolean isLookingAtGalathPoint(Vec3 point, float partialTicks) {
      GalathEntity galath = this.getGalathPartner(partialTicks == 1.0F);
      if (galath == null) {
         return false;
      }

      Vec3 lookVec = com.goonercraft.util.EntityLookVectorHelper.getEntityLookVector(this, partialTicks);
      return this.isThrowBlocked(point.subtract(lookVec), galath, partialTicks);
   }

   boolean isThrowBlocked(Vec3 delta, GalathEntity galath, float partialTicks) {
      Vec3 rotated = VectorMath.rotateByYaw(delta, RotationHelper.lerpFloat(galath.yHeadRotO, galath.yHeadRot, partialTicks));
      return rotated.x > 0.35;
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.level().isClientSide()) {
         this.handleParticleTick();
      }
   }

   /// Client only.
   void handleParticleTick() {
      if (PortFamiliesDClient.localPlayerTicks() % 7.0F == 0.0F) {
         if (ManglelieRenderer.isCorrupting(this)) {
            GalathEntity galath = this.getGalathPartner(false);
            if (galath != null) {
               Entity corruptTarget = this.getCorruptTarget();
               if (corruptTarget == null) {
                  this.headLookTargetYaw = 0.0F;
                  this.rotationLerp = 0.0F;
               } else {
                  Vec3 targetPos = corruptTarget.position().add(0.0, corruptTarget.getEyeHeight(), 0.0);
                  Vec3 mouthPos = galath.getPositionVector().add(galath.getCachedBoneOffset("mangPos")).add(this.getCachedBoneOffset("head"));
                  Vec3 delta = mouthPos.subtract(targetPos);
                  float yaw = (float)(TrigMath.sinDegrees(Math.atan2(delta.z, delta.x)) + 90.0);
                  Float aimYaw = GalathEntity.getAimYaw(galath, 0.0F);
                  yaw -= galath.yHeadRot;
                  if (aimYaw != null) {
                     yaw -= aimYaw;
                  }

                  this.headLookTargetYaw = Math.abs(WorldUtils.normalizeAngleDiff(0.0F, yaw)) < 80.0F ? -TrigMath.wrapDegrees(yaw) : 0.0F;
                  this.rotationLerp = this.headLookTargetYaw == 0.0F ? 0.0F : (float)ThreadNames.clampDouble(-delta.y / 2.0, -0.75, 0.75);
               }
            }
         }
      }
   }

   /**
    * SERVER: damage is forwarded to her Galath mommy (unless void damage);
    * Mang herself never takes hits.
    */
   @Override
   public boolean attackEntityFrom(DamageSource source, float amount) {
      if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
         return super.attackEntityFrom(source, amount);
      }

      // her own health now (it went to her Galath before); her Galath and her Galath's master never hurt her
      GalathEntity galath = this.getGalathPartner(true);
      net.minecraft.world.entity.Entity attacker = source.getEntity();
      if (galath != null && attacker != null && (attacker == galath || attacker.getUUID().equals(galath.getMasterUUID()))) {
         return false;
      }

      return super.attackEntityFrom(source, amount);
   }

   /// SERVER: killed (her own health now): her Galath has no daughter any more, her horn brings back none.
   @Override
   public void die(DamageSource source) {
      if (!this.level().isClientSide()) {
         GalathEntity galath = this.getGalathPartner(true);
         if (galath != null && this.getGirlId().equals(galath.getMangleliePartnerUUID())) {
            galath.setMangleliePartnerUUID(null);
            GalathOwnersData.unmarkManglelieOwned(galath.getGirlId());
         }
      }

      super.die(source);
   }

   @Nullable
   Entity getCorruptTarget() {
      Object corruptEntity = this.getCorruptEntity();
      if (corruptEntity != null) {
         return (Entity)corruptEntity;
      }

      for (Player player : this.level().players()) {
         float dist = player.distanceTo(this);
         if (!(dist > 6.0F) && (corruptEntity == null || ((Entity)corruptEntity).distanceTo(this) > dist)) {
            corruptEntity = player;
         }
      }

      return (Entity)corruptEntity;
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      UUID uuid = this.getCorruptPlayerUUID();
      nbt.putString("goonercraft:mommy", uuid == null ? "" : uuid.toString());
      nbt.putBoolean("goonercraft:iswild", this.wild);
      if (this.despawned) {
         nbt.putBoolean("goonercraft:despawned", true);
      }
   }

   /// Old `readFromNBT` override (ran after the whole 1.12 entity read, i.e. after `readEntityFromNBT`).
   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      String mommyStr = nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:mommy"), "");
      if (!"".equals(mommyStr)) {
         this.galathPartnerUUID = UUID.fromString(mommyStr);
      }

      if (nbt.getBooleanOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:despawned"), false)) {
         this.removeOnNextTick = true;
      }

      this.wild = nbt.getBooleanOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:iswild"), false);
   }

   @Override
   protected boolean supportsCustomModels() {
      return false;
   }

   @Override
   public void setCustomModelCode(String modelCode) {
      super.setCustomModelCode(modelCode);
      CustomModelCodesData.setCustomModelCode(this);
   }

   void loadModelCode() {
      if (!this.modelCodeLoaded) {
         this.setCustomModelCode(CustomModelCodesData.getCustomModelCode(this));
         this.modelCodeLoaded = true;
      }
   }

   @Nullable
   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   /// Client or server: her Galath, the other girl of the threesome (`partner_goto` in her scene file).
   @Override
   public BaseGirlEntity scenePartner(boolean server) {
      return this.getGalathPartner(server);
   }

   /// CLIENT, `hook` effects of her scene file (`data/goonercraft/scenes/manglelie/threesome.json`).
   @Override
   protected void onSceneHook(String hook) {
      if ("threesome_over".equals(hook)) {
         // the end of the cum loop: both girls back to normal, cum trails left on both
         this.cockStage = 2;
         GalathEntity galath = this.getGalathPartner(false);
         if (galath != null) {
            if (this.clientRunsScene()) {   // (server scenes: the server ends Galath's part, onServerSceneHook)
               galath.resetCameraAndPhysics();
            }

            CumTrails.spawnCummyTrails(galath);
         }

         CumTrails.spawnCummyTrails(this);
      }
   }

   /// SERVER, server scenes: `threesome_over` ends Galath's part of the threesome (her action, and her partner given
   /// back, as the partner's client did with her reset). The trails stay on the clients.
   @Override
   protected void onServerSceneHook(String hook) {
      if ("threesome_over".equals(hook)) {
         GalathEntity galath = this.getGalathPartner(true);
         if (galath != null) {
            galath.endSceneOnServer();
         }
      }
   }

   @Override
   public void reinitTasks() {
      if (this.isCorrupting()) {
         this.setCurrentAction(Action.RIDE_MOMMY_HEAD);
         this.setYawRotation(0.0F);
         this.entityDataManager.setDirty(YAW_ROTATION);
      }
   }

   /// Old `getCanSpawnHere()`.
   @Override
   public boolean checkSpawnRules(LevelAccessor level, EntitySpawnReason spawnReason) {
      if (!super.checkSpawnRules(level, spawnReason)) {
         return false;
      }

      BlockPos pos = this.getPosition();
      ArrayList positions = new ArrayList();
      positions.addAll(HivesData.hivePositions);
      positions.addAll(HivesData.flowerPositions);

      for (BlockPos hivePos : (java.util.Collection<BlockPos>) (positions) ) {
         if (Math.sqrt(pos.distSqr(hivePos)) < 700.0) {
            return false;
         }
      }

      HivesData.addHivePosition(pos, HivesData.flowerPositions);
      return true;
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      GirlAnimationController controller = event.getController();
      if (this.eyesController == controller) {
         if (this.getCorruptEntity() == null) {
            return PlayState.STOP;
         }

         this.createAnimation("animation.manglelie.angry_face", true, event);
         return PlayState.CONTINUE;
      } else if (this.movementController == controller) {
         if (this.getCurrentAction() == Action.NULL && !this.isCorrupting()) {
            if (Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ()) > 0.0) {
               if (this.entityDataManager.get(SCARED)) {
                  this.createAnimation("animation.manglelie.scared_run", true, event);
               } else {
                  this.createAnimation("animation.manglelie.walk", true, event);
               }

               this.setYRot(this.yHeadRot);
               return PlayState.CONTINUE;
            } else {
               this.createAnimation("animation.manglelie.idle", true, event);
               return PlayState.CONTINUE;
            }
         } else {
            return PlayState.STOP;
         }
      } else {
         if (this.scenes().animate(event)) {
            return PlayState.CONTINUE;
         }

         switch (this.getCurrentAction()) {
            case RUN:
               this.createAnimation("animation.manglelie.running", true, event);
               break;
            case RIDE_MOMMY_HEAD:
               this.createAnimation("animation.manglelie.sit_on_galath", true, event);
               break;
            default:
               return PlayState.STOP;
         }

         return PlayState.CONTINUE;
      }
   }

   /**
    * CLIENT: registers the controllers plus the sound listener driving the
    * threesome (pound sounds, cum trails from the {@code semenEmitter} bone,
    * black screen) — {@code cs0/1/2} select the pose variant ({@code cockStage}),
    * {@code sexui} shows the horny meter.
    */
   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      data.add(this.movementController);
      data.add(this.eyesController);
      this.actionController.registerSoundListener((GirlAnimationController.ISoundListener<ManglelieEntity>)sound -> {
         if (this.scenes().onMarker(sound.sound)) {
            return;
         }

         switch (sound.sound) {
            case "pound":
               this.playRandomSound(SoundHandler.MISC_POUNDING);
               if (this.isControlledByLocalPlayer()) {
                  HornyMeterHud.addToHornyMeter(0.02);
               }
               break;
            case "cs0":
               this.cockStage = 0;
               break;
            case "cs1":
               this.cockStage = 1;
               break;
            case "cs2":
               this.cockStage = 2;
               break;
            case "sexui":
               if (this.isControlledByLocalPlayer()) {
                  HornyMeterHud.showHornyMeter();
               }
               break;
            case "doubleSemen0":
               this.playRandomSoundAtVolume(SoundHandler.MISC_INSERTS, 6.0F);
               this.playRandomSound(SoundHandler.MISC_POUNDING);
            case "doubleSemen":
               CumTrails.registerTrail(new DynamicTrailRenderer(10, girl -> {
                  Vec3 emitterPos = girl.getBoneWorldPosition("semenEmitter");
                  Vec3 semenDir = girl.getBoneWorldPosition("semenDir");
                  return emitterPos.subtract(semenDir).normalize();
               }, girl -> girl.getCachedBoneOffset("semenEmitter").add(girl.getTargetPosition()), this, 0.3F, 0.3F));
               break;
            case "blackScreen":
               if (this.isControlledByLocalPlayer()) {
                  SceneFadeOverlay.enableInteraction();
               }
         }
      });
      data.add(this.actionController);
   }

   /**
    * Forge handler: Mang's arrows must never damage other girls — the
    * projectile impact on a {@link BaseGirlEntity} is cancelled.
    */
   public static class ArrowEvents {
      /// Old `ProjectileImpactEvent.Arrow` handler (arrows are filtered here now).
      @SubscribeEvent
      public void handleArrowHit(ProjectileImpactEvent event) {
         if (!(event.getProjectile() instanceof AbstractArrow)) {
            return;
         }

         HitResult rayTrace = event.getRayTraceResult();
         AbstractArrow arrow = (AbstractArrow)event.getProjectile();
         if (arrow.getOwner() instanceof ManglelieEntity) {
            if (rayTrace instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof BaseGirlEntity) {
               event.setCanceled(true);
            }
         }
      }

   }
}
