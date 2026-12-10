package com.goonercraft.entity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> The "luna hook" — Luna's fishing-rod bobber entity
 * ({@link LunaEntity#fishingHook}). Vanilla fishing-fight simulation: flies from the
 * rod, hooks entities or the ground, bobs in water, rolls loot
 * ({@link LootTableList#GAMEPLAY_FISHING}) and hands the catch to Luna.
 * <p>
 * <b>State.</b> Data keys 111 ({@code CAUGHT_ENTITY_ID}, entity id + 1,
 * 0 = none) and 110 ({@code OWNER_UUID} = Luna's girl id). {@code hookState}
 * cycles FLYING -&gt; HOOKED_IN_ENTITY/BOBBING; {@code caughtEntity} is
 * mirrored from the data key via {@link #notifyDataManagerChange(DataParameter)}.
 * <p>
 * <b>Pitfalls.</b> {@link #canCatch()} always returns false — the catch check
 * runs from {@link #checkCatch()} in the FLYING state instead. The hook
 * despawns 1200 ticks after being hooked. NBT is intentionally empty
 * ({@code writeEntityToNBT}/{@code readEntityFromNBT} no-ops) — the hook
 * never persists. {@link #getCatchResult()} resolves the catch outcome on the
 * SERVER (entity -&gt; 5/3, lure -&gt; 1, hooked -&gt; 2) and is the link back
 * into Luna's catch UI.
 */
public class LunaHookEntity extends Entity {
   public static final int MAX_HOOK_RANGE = 15;
   private static final EntityDataAccessor<Integer> CAUGHT_ENTITY_ID = SynchedEntityData.defineId(LunaHookEntity.class, EntityDataSerializers.INT);
   private static final EntityDataAccessor<Optional<UUID>> OWNER_UUID = SynchedEntityData.defineId(LunaHookEntity.class, PortEntitySetup.OPTIONAL_UUID);
   /// Old `setSize(0.25F, 0.25F)` (1.12 only set it on the server-side constructor; used on both sides now).
   private static final EntityDimensions PORT_SIZE = EntityDimensions.scalable(0.25F, 0.25F);
   private boolean isHooked;
   private int despawnTimer;
   private int waterBobCounter;
   public int lureTimer;
   private int catchDelay;
   private int bobMotion;
   private float bobAngle;
   public Entity caughtEntity;
   private LunaHookEntity.SexEntityState hookState = LunaHookEntity.SexEntityState.FLYING;
   private int phase;
   private int fishingLevel;
   public static LunaEntity ownerLuna = null;
   /// Old `ignoreFrustumCheck` (read by the renderer).
   public boolean ignoreFrustumCheck;

   public LunaHookEntity(EntityType<? extends LunaHookEntity> type, Level world) {
      super(type, world);
   }

   public LunaHookEntity(Level world, LunaEntity luna, double height) {
      this(GoonerCraftEntities.LunaHookEntity.get(), world);
      this.setOwnerLuna(luna);
      this.positionLunaAbove(height);
   }

   public LunaHookEntity(Level world) {
      this(GoonerCraftEntities.LunaHookEntity.get(), world);
   }

   private void setOwnerLuna(LunaEntity luna) {
      this.refreshDimensions();
      this.ignoreFrustumCheck = true;
      luna.fishingHook = this;
   }

   @Override
   public EntityDimensions getDimensions(Pose pose) {
      return PORT_SIZE;
   }

   @Override
   protected void defineSynchedData(SynchedEntityData.Builder builder) {
      builder.define(CAUGHT_ENTITY_ID, 0);
      // 1.12 read the static owner here (also on a remote client, where it is not set); empty when unknown.
      builder.define(OWNER_UUID, ownerLuna == null ? Optional.empty() : Optional.of(ownerLuna.getGirlId()));
   }

   /// Old `getRenderBoundingBox()` (used by the renderer's culling box).
   public AABB getRenderBoundingBox() {
      return this.getBoundingBox().inflate(10.0);
   }

   LunaEntity getOwnerLunaInternal() {
      Optional<UUID> uuidOpt = this.getEntityData().get(OWNER_UUID);
      if (!uuidOpt.isPresent()) {
         return null;
      } else {
         BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(uuidOpt.get());
         if (girl == null) {
            return null;
         } else {
            return !(girl instanceof LunaEntity) ? null : (LunaEntity)girl;
         }
      }
   }

   public LunaEntity getOwnerLuna() {
      Optional<UUID> uuidOpt = this.getEntityData().get(OWNER_UUID);
      if (!uuidOpt.isPresent()) {
         return null;
      }

      BaseGirlEntity girl = BaseGirlEntity.getClientGirlEntity(uuidOpt.get());
      return !(girl instanceof LunaEntity) ? null : (LunaEntity)girl;
   }

   public void setFishingLevel(int level) {
      this.fishingLevel = level;
   }

   public void setPhase(int phase) {
      this.phase = phase;
   }

   /// Old `onEntityUpdate()`.
   @Override
   public void baseTick() {
      super.baseTick();
      if (!this.level().isClientSide()) {
         if ((this.caughtEntity != null || this.onGround()) && this.lureTimer == 0) {
            this.getOwnerLunaInternal().addCaughtItem();
         }
      }
   }

   public void positionLunaAbove(double height) {
      LunaEntity luna = this.getOwnerLunaInternal();
      if (luna != null) {
         BlockPos anchorPos = luna.fishingSpot;
         float dist = (float)Math.sqrt(luna.position().distanceToSqr(anchorPos.getX(), anchorPos.getY(), anchorPos.getZ()));
         float angle = -22.5F + 45.0F * (dist / 7.0F);
         float yaw = luna.getYawRotation();
         float cosYaw = Mth.cos(-yaw * (float) (Math.PI / 180.0) - (float) Math.PI);
         float sinYaw = Mth.sin(-yaw * (float) (Math.PI / 180.0) - (float) Math.PI);
         float cosTilt = -Mth.cos(-angle * (float) (Math.PI / 180.0));
         float sinTilt = Mth.sin(-angle * (float) (Math.PI / 180.0));
         double interpX = luna.xo + (luna.getX() - luna.xo) - sinYaw * 0.3;
         double interpY = luna.yo + (luna.getY() - luna.yo) + luna.getEyeHeight();
         double interpZ = luna.zo + (luna.getZ() - luna.zo) - cosYaw * 0.3;
         this.snapTo(interpX, interpY, interpZ, yaw, angle);
         double motionX = height * -sinYaw;
         double motionY = height * Mth.clamp(-(sinTilt / cosTilt), -5.0F, 5.0F);
         double motionZ = height * -cosYaw;
         float speed = (float)Math.sqrt(motionX * motionX + motionY * motionY + motionZ * motionZ);
         motionX = motionX * (0.6 / speed + 0.5 + this.random.nextGaussian() * 0.0045);
         motionY = motionY * (0.6 / speed + 0.5 + this.random.nextGaussian() * 0.0045);
         motionZ = motionZ * (0.6 / speed + 0.5 + this.random.nextGaussian() * 0.0045);
         this.setDeltaMovement(motionX, motionY, motionZ);
         float horizontalSpeed = (float)Math.sqrt(motionX * motionX + motionZ * motionZ);
         this.setYRot((float)(Mth.atan2(motionX, motionZ) * (180.0 / Math.PI)));
         this.setXRot((float)(Mth.atan2(motionY, horizontalSpeed) * (180.0 / Math.PI)));
         this.yRotO = this.getYRot();
         this.xRotO = this.getXRot();
      }
   }

   /// Old `notifyDataManagerChange(key)`.
   @Override
   public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
      if (CAUGHT_ENTITY_ID.equals(key)) {
         int caughtId = this.getEntityData().get(CAUGHT_ENTITY_ID);
         this.caughtEntity = caughtId > 0 ? this.level().getEntity(caughtId - 1) : null;
      }

      super.onSyncedDataUpdated(key);
   }

   /// Old client `isInRangeToRenderDist`.
   @Override
   public boolean shouldRenderAtSqrDistance(double dist) {
      return dist < 4096.0;
   }

   /// Old empty client `setPositionAndRotationDirect`: position updates from the server are ignored.
   @Override
   protected InterpolationHandler createInterpolationHandler() {
      return new InterpolationHandler.NoOpInterpolationHandler() {
         @Override
         public boolean interpolateTo(@Nullable PositionPath position, float yRot, float xRot, boolean hasRotation) {
            return true;
         }
      };
   }

   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      return false;
   }

   /**
    * SERVER: the fishing flight/bob simulation — flies while FLYING (catch
    * checks, water bob transition, hook despawn timer), rides the caught
    * entity when HOOKED_IN_ENTITY, and bobs + spawns loot when BOBBING.
    */
   @Override
   public void tick() {
      super.tick();
      if (this.getOwnerLunaInternal() == null) {
         this.discard();
      } else if (this.level().isClientSide() || !this.canCatch()) {
         if (this.isHooked) {
            this.despawnTimer++;
            if (this.despawnTimer >= 1200) {
               this.discard();
               return;
            }
         }

         float liquidHeight = 0.0F;
         BlockPos pos = this.blockPosition();
         FluidState state = this.level().getFluidState(pos);
         if (state.is(FluidTags.WATER)) {
            liquidHeight = state.getHeight(this.level(), pos);
         }

         Vec3 motion = this.getDeltaMovement();
         if (this.hookState == LunaHookEntity.SexEntityState.FLYING) {
            if (this.caughtEntity != null) {
               this.setDeltaMovement(Vec3.ZERO);
               this.hookState = LunaHookEntity.SexEntityState.HOOKED_IN_ENTITY;
               return;
            }

            if (liquidHeight > 0.0F) {
               this.setDeltaMovement(motion.x * 0.3, motion.y * 0.2, motion.z * 0.3);
               this.hookState = LunaHookEntity.SexEntityState.BOBBING;
               return;
            }

            if (!this.level().isClientSide()) {
               this.checkCatch();
            }

            if (!this.isHooked && !this.onGround() && !this.horizontalCollision) {
               this.waterBobCounter++;
            } else {
               this.waterBobCounter = 0;
               this.setDeltaMovement(Vec3.ZERO);
            }
         } else {
            if (this.hookState == LunaHookEntity.SexEntityState.HOOKED_IN_ENTITY) {
               if (this.caughtEntity != null) {
                  if (this.caughtEntity.isRemoved()) {
                     this.caughtEntity = null;
                     this.hookState = LunaHookEntity.SexEntityState.FLYING;
                  } else {
                     double height = this.caughtEntity.getBbHeight();
                     this.setPos(this.caughtEntity.getX(), this.caughtEntity.getBoundingBox().minY + height * 0.8, this.caughtEntity.getZ());
                  }
               }

               return;
            }

            if (this.hookState == LunaHookEntity.SexEntityState.BOBBING) {
               motion = this.getDeltaMovement();
               double deltaY = this.getY() + motion.y - pos.getY() - liquidHeight;
               if (Math.abs(deltaY) < 0.01) {
                  deltaY += Math.signum(deltaY) * 0.1;
               }

               this.setDeltaMovement(motion.x * 0.9, motion.y - deltaY * this.random.nextFloat() * 0.2, motion.z * 0.9);
               if (!this.level().isClientSide() && liquidHeight > 0.0F) {
                  this.spawnLootBlocks(pos);
               }
            }
         }

         if (!state.is(FluidTags.WATER)) {
            this.setDeltaMovement(this.getDeltaMovement().add(0.0, -0.03, 0.0));
         }

         this.move(MoverType.SELF, this.getDeltaMovement());
         this.updateVelocity();
         this.setDeltaMovement(this.getDeltaMovement().scale(0.92));
         this.setPos(this.getX(), this.getY(), this.getZ());
      }
   }

   private boolean canCatch() {
      return false;
   }

   private void updateVelocity() {
      Vec3 motion = this.getDeltaMovement();
      float horizontalSpeed = (float)Math.sqrt(motion.x * motion.x + motion.z * motion.z);
      float rotationYaw = (float)(Mth.atan2(motion.x, motion.z) * (180.0 / Math.PI));
      float rotationPitch = (float)(Mth.atan2(motion.y, horizontalSpeed) * (180.0 / Math.PI));

      while (rotationPitch - this.xRotO < -180.0F) {
         this.xRotO -= 360.0F;
      }

      while (rotationPitch - this.xRotO >= 180.0F) {
         this.xRotO += 360.0F;
      }

      while (rotationYaw - this.yRotO < -180.0F) {
         this.yRotO -= 360.0F;
      }

      while (rotationYaw - this.yRotO >= 180.0F) {
         this.yRotO += 360.0F;
      }

      this.setXRot(this.xRotO + (rotationPitch - this.xRotO) * 0.2F);
      this.setYRot(this.yRotO + (rotationYaw - this.yRotO) * 0.2F);
   }

   /**
    * SERVER: ray-traces the hook's motion and locks onto the nearest
    * collidable entity (or the ground) ahead of it.
    */
   private void checkCatch() {
      Vec3 motion = this.getDeltaMovement();
      Vec3 start = new Vec3(this.getX(), this.getY(), this.getZ());
      Vec3 end = new Vec3(this.getX() + motion.x, this.getY() + motion.y, this.getZ() + motion.z);
      HitResult rayTrace = this.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
      if (rayTrace.getType() == HitResult.Type.MISS) {
         rayTrace = null;
      }

      start = new Vec3(this.getX(), this.getY(), this.getZ());
      end = new Vec3(this.getX() + motion.x, this.getY() + motion.y, this.getZ() + motion.z);
      if (rayTrace != null) {
         end = rayTrace.getLocation();
      }

      Entity target = null;
      List<Entity> entities = this.level().getEntities(this, this.getBoundingBox().expandTowards(motion).inflate(1.0));
      double closestDist = 0.0;

      for (Entity entity : entities) {
         if (this.isCollidableEntity(entity) && (entity != this.getOwnerLunaInternal() || this.waterBobCounter >= 5)) {
            AABB aabb = entity.getBoundingBox().inflate(0.3F);
            Optional<Vec3> entityRayTrace = aabb.clip(start, end);
            if (entityRayTrace.isPresent()) {
               double distSq = start.distanceToSqr(entityRayTrace.get());
               if (distSq < closestDist || closestDist == 0.0) {
                  target = entity;
                  closestDist = distSq;
               }
            }
         }
      }

      if (target != null) {
         this.caughtEntity = target;
         this.bindTargetEntity();
      } else if (rayTrace instanceof BlockHitResult) {
         this.isHooked = true;
      }
   }

   private void bindTargetEntity() {
      this.getEntityData().set(CAUGHT_ENTITY_ID, this.caughtEntity.getId() + 1);
   }

   /**
    * SERVER: the bobbing fight — lure timer, bubble/wake particles, splash
    * sounds and the randomized catch-delay chain (scaled by the fishing
    * level). Vanilla bobber mechanics, adapted for Luna.
    */
   private void spawnLootBlocks(BlockPos centerPos) {
      ServerLevel worldServer = (ServerLevel)this.level();
      int lootCount = 1;
      BlockPos pos = centerPos.above();
      if (this.random.nextFloat() < 0.25F && this.level().isRainingAt(pos)) {
         lootCount++;
      }

      if (this.random.nextFloat() < 0.5F && !this.level().canSeeSky(pos)) {
         lootCount--;
      }

      float width = this.getBbWidth();
      if (this.lureTimer > 0) {
         this.lureTimer--;
         if (this.lureTimer <= 0) {
            this.catchDelay = 0;
            this.bobMotion = 0;
         } else {
            Vec3 motion = this.getDeltaMovement();
            this.setDeltaMovement(motion.x, motion.y - 0.2 * this.random.nextFloat() * this.random.nextFloat(), motion.z);
         }
      } else if (this.bobMotion > 0) {
         this.bobMotion -= lootCount;
         if (this.bobMotion > 0) {
            this.bobAngle = (float)(this.bobAngle + this.random.nextGaussian() * 4.0);
            float angle = this.bobAngle * (float) (Math.PI / 180.0);
            float sinAngle = Mth.sin(angle);
            float cosAngle = Mth.cos(angle);
            double x = this.getX() + sinAngle * this.bobMotion * 0.1F;
            double y = Mth.floor(this.getBoundingBox().minY) + 1.0F;
            double z = this.getZ() + cosAngle * this.bobMotion * 0.1F;
            FluidState state = worldServer.getFluidState(BlockPos.containing(x, y - 1.0, z));
            if (state.is(FluidTags.WATER)) {
               if (this.random.nextFloat() < 0.15F) {
                  worldServer.sendParticles(ParticleTypes.BUBBLE, x, y - 0.1F, z, 1, sinAngle, 0.1, cosAngle, 0.0);
               }

               float xVel = sinAngle * 0.04F;
               float zVel = cosAngle * 0.04F;
               worldServer.sendParticles(ParticleTypes.FISHING, x, y, z, 0, zVel, 0.01, -xVel, 1.0);
               worldServer.sendParticles(ParticleTypes.FISHING, x, y, z, 0, -zVel, 0.01, xVel, 1.0);
            }
         } else {
            Vec3 motion = this.getDeltaMovement();
            this.setDeltaMovement(motion.x, -0.4F * Mth.nextFloat(this.random, 0.6F, 1.0F), motion.z);
            this.playSound(SoundEvents.FISHING_BOBBER_SPLASH, 0.25F, 1.0F + (this.random.nextFloat() - this.random.nextFloat()) * 0.4F);
            double y = this.getBoundingBox().minY + 0.5;
            worldServer.sendParticles(ParticleTypes.BUBBLE, this.getX(), y, this.getZ(), (int)(1.0F + width * 20.0F), width, 0.0, width, 0.2F);
            worldServer.sendParticles(ParticleTypes.FISHING, this.getX(), y, this.getZ(), (int)(1.0F + width * 20.0F), width, 0.0, width, 0.2F);
            this.lureTimer = Mth.nextInt(this.random, 20, 40);
         }
      } else if (this.catchDelay > 0) {
         this.catchDelay -= lootCount;
         float radius = 0.15F;
         if (this.catchDelay < 20) {
            radius = (float)(0.15F + (20 - this.catchDelay) * 0.05);
         } else if (this.catchDelay < 40) {
            radius = (float)(0.15F + (40 - this.catchDelay) * 0.02);
         } else if (this.catchDelay < 60) {
            radius = (float)(0.15F + (60 - this.catchDelay) * 0.01);
         }

         if (this.random.nextFloat() < radius) {
            float angle = Mth.nextFloat(this.random, 0.0F, 360.0F) * (float) (Math.PI / 180.0);
            float spread = Mth.nextFloat(this.random, 25.0F, 60.0F);
            double x = this.getX() + Mth.sin(angle) * spread * 0.1F;
            double y = Mth.floor(this.getBoundingBox().minY) + 1.0F;
            double z = this.getZ() + Mth.cos(angle) * spread * 0.1F;
            FluidState state = worldServer.getFluidState(new BlockPos((int)x, (int)y - 1, (int)z));
            if (state.is(FluidTags.WATER)) {
               worldServer.sendParticles(ParticleTypes.SPLASH, x, y, z, 2 + this.random.nextInt(2), 0.1F, 0.0, 0.1F, 0.0);
            }
         }

         if (this.catchDelay <= 0) {
            this.bobAngle = Mth.nextFloat(this.random, 0.0F, 360.0F);
            this.bobMotion = Mth.nextInt(this.random, 20, 80);
         }
      } else {
         this.catchDelay = Mth.nextInt(this.random, 100, 600);
         this.catchDelay = this.catchDelay - this.fishingLevel * 20 * 5;
      }
   }

   protected boolean isCollidableEntity(Entity entity) {
      return entity.isPickable() || entity instanceof ItemEntity;
   }

   @Override
   protected void addAdditionalSaveData(ValueOutput nbt) {
   }

   @Override
   protected void readAdditionalSaveData(ValueInput nbt) {
   }

   /// 1.12 overrode `readFromNBT` / `writeToNBT` with no-ops (returning no data): the hook is never saved.
   @Override
   public boolean shouldBeSaved() {
      return false;
   }

   /**
    * SERVER: resolves the catch — converts the caught entity into its result
    * code (entity item 3 / entity 5 via {@link #handleCatch()}), rolls a
    * fishing loot table into Luna's held stack ({@code lureTimer = 9999}) or
    * reports the hooked state (2). 0 = nothing.
    */
   public int getCatchResult() {
      if (!this.level().isClientSide() && this.getOwnerLunaInternal() != null) {
         int result = 0;
         if (this.caughtEntity != null) {
            this.handleCatch();
            this.level().broadcastEntityEvent(this, (byte)31);
            result = this.caughtEntity instanceof ItemEntity ? 3 : 5;
         } else if (this.lureTimer > 0) {
            ServerLevel level = (ServerLevel)this.level();
            // 1.12 used an empty loot context; 26.3's fishing parameter set requires an origin and a tool.
            LootParams lootBuilder = new LootParams.Builder(level)
               .withParameter(LootContextParams.ORIGIN, this.position())
               .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
               .withParameter(LootContextParams.THIS_ENTITY, this)
               .create(LootContextParamSets.FISHING);
            LootTable table = level.getServer().reloadableRegistries().getLootTable(BuiltInLootTables.FISHING);

            for (ItemStack stack : table.getRandomItems(lootBuilder)) {
               LunaEntity luna = this.getOwnerLunaInternal();
               luna.setHeldItemStack(stack);
            }

            this.lureTimer = 9999;
            result = 1;
         }

         if (this.isHooked) {
            result = 2;
         }

         return result;
      } else {
         return 0;
      }
   }

   protected void handleCatch() {
      LunaEntity luna = this.getOwnerLunaInternal();
      if (luna != null) {
         double dx = luna.getX() - this.getX();
         double dy = luna.getY() - this.getY();
         double dz = luna.getZ() - this.getZ();
         this.caughtEntity.setDeltaMovement(this.caughtEntity.getDeltaMovement().add(dx * 0.1, dy * 0.1, dz * 0.1));
      }
   }

   /// Old `canTriggerWalking()`.
   @Override
   protected Entity.MovementEmission getMovementEmission() {
      return Entity.MovementEmission.NONE;
   }

   enum SexEntityState {
      FLYING,
      HOOKED_IN_ENTITY,
      BOBBING;
   }
}
