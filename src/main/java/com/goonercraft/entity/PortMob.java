package com.goonercraft.entity;

import com.goonercraft.compat.PortSide;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/// The 1.12 mob API (PORTING_NOTES "Base entity compat API") on top of the 26.3 [PathfinderMob]: old field and method
/// names ([#world], [#width], [#tasks], `getRNG`, `setSize`, `attackEntityFrom`, `fall`, ...) as thin wrappers, so the
/// ported girl code reads as it did. [BaseGirlEntity] extends it; nothing here knows about girls.
/// It declares no synced data (the girls' data ids still start right after the vanilla mob's).
public abstract class PortMob extends PathfinderMob {

   // ---- 1.12 compat state (see PORTING_NOTES "Base entity compat API") ----
   /// Old 1.12 `world` field; always equal to `level()`.
   public Level world;
   /// Old 1.12 `width` / `height`; change them with [#setSize].
   public float width;
   public float height;
   private boolean portSizeSet = false;
   /// Old `tasks` / `targetTasks` (wrap `goalSelector` / `targetSelector`).
   public final PortTasks tasks = new PortTasks(this.goalSelector);
   public final PortTasks targetTasks = new PortTasks(this.targetSelector);
   private DamageSource portFallSource = null;
   private boolean portFallResult = false;

   protected PortMob(EntityType<? extends PathfinderMob> type, Level world) {
      super(type, world);
      this.world = world;
      this.width = this.getBbWidth();
      this.height = this.getBbHeight();
   }

   /** Overrides the vanilla velocity setter (used to lock/clear girl motion). */
   public void setVelocity(double x, double y, double z) {
      this.setDeltaMovement(x, y, z);
   }

   /** Sets the entity velocity from a vector. */
   public void setVelocity(Vec3 velocity) {
      this.setDeltaMovement(velocity);
   }

   public Vec3 getLastTickPosVector() {
      return new Vec3(this.xOld, this.yOld, this.zOld);
   }

   @Override
   public final void aiStep() {
      this.onLivingUpdate();
   }

   /// Old 1.12 `onLivingUpdate()` (26.3 `aiStep`); overrides call super.
   public void onLivingUpdate() {
      super.aiStep();
   }

   public Vec3 getPreviousPosition() {
      return new Vec3(this.xo, this.yo, this.zo);
   }

   @Override
   protected void setLevel(Level level) {
      super.setLevel(level);
      this.world = level;
   }

   /// Old `getRNG()` (`java.util.Random` → `RandomSource`; same nextInt/nextFloat/nextDouble/nextGaussian/nextBoolean).
   public RandomSource getRNG() {
      return this.getRandom();
   }

   /// Old `getPositionVector()`.
   public Vec3 getPositionVector() {
      return this.position();
   }

   /// Old `getPosition()` (block position).
   public BlockPos getPosition() {
      return this.blockPosition();
   }

   /// Old `getNavigator()`.
   public PathNavigation getNavigator() {
      return this.getNavigation();
   }

   /// Old `isRiding()`.
   public boolean isRiding() {
      return this.isPassenger();
   }

   /// Old `getRidingEntity()`.
   @Nullable
   public Entity getRidingEntity() {
      return this.getVehicle();
   }

   /// Old `dismountRidingEntity()`.
   public void dismountRidingEntity() {
      this.stopRiding();
   }

   /// Old `isDead` field.
   public boolean isDead() {
      return this.isRemoved();
   }

   /// Old `isEntityAlive()`.
   public boolean isEntityAlive() {
      return this.isAlive();
   }

   /// Old `setSize(w, h)`: changes the hitbox (and the 1.12 default eye height 0.85*h unless [#portEyeHeight] is overridden).
   public void setSize(float width, float height) {
      this.width = width;
      this.height = height;
      this.portSizeSet = true;
      this.refreshDimensions();
   }

   /// Old `getEyeHeight()` override hook (final in 26.3). Return NaN to keep the size-based default.
   public float portEyeHeight() {
      return Float.NaN;
   }

   @Override
   protected EntityDimensions getDefaultDimensions(Pose pose) {
      EntityDimensions base = this.portSizeSet ? EntityDimensions.scalable(this.width, this.height) : super.getDefaultDimensions(pose);
      float eye = this.portEyeHeight();
      return Float.isNaN(eye) ? base : base.withEyeHeight(eye);
   }

   @Override
   public void refreshDimensions() {
      super.refreshDimensions();
      if (!this.portSizeSet) {
         this.width = this.getBbWidth();
         this.height = this.getBbHeight();
      }
   }

   /// Old `getEntityAttribute(SharedMonsterAttributes.X)` → `getEntityAttribute(Attributes.X)`.
   public AttributeInstance getEntityAttribute(Holder<Attribute> attribute) {
      return this.getAttribute(attribute);
   }

   /// Old `getAttributeMap()`.
   public AttributeMap getAttributeMap() {
      return this.getAttributes();
   }

   /// Old `setPositionAndUpdate(x, y, z)`.
   public void setPositionAndUpdate(double x, double y, double z) {
      this.teleportTo(x, y, z);
   }

   /// Old `setPosition(x, y, z)`.
   public void setPosition(double x, double y, double z) {
      this.setPos(x, y, z);
   }

   /// Old `setPositionAndRotation(x, y, z, yaw, pitch)`.
   public void setPositionAndRotation(double x, double y, double z, float yaw, float pitch) {
      this.absSnapTo(x, y, z, yaw, pitch);
   }

   /// Old `setLocationAndAngles(x, y, z, yaw, pitch)`.
   public void setLocationAndAngles(double x, double y, double z, float yaw, float pitch) {
      this.snapTo(x, y, z, yaw, pitch);
   }

   /// Old `getDistance(entity)`.
   public float getDistance(Entity entity) {
      return this.distanceTo(entity);
   }

   /// Old `getDistance(x, y, z)`.
   public double getDistance(double x, double y, double z) {
      return Math.sqrt(this.distanceToSqr(x, y, z));
   }

   /// Old `getDistanceSq(entity)`.
   public double getDistanceSq(Entity entity) {
      return this.distanceToSqr(entity);
   }

   /// Old `getDistanceSq(x, y, z)`.
   public double getDistanceSq(double x, double y, double z) {
      return this.distanceToSqr(x, y, z);
   }

   /// Old `getDistanceSq(pos)` (distance to the block corner, like 1.12).
   public double getDistanceSq(BlockPos pos) {
      return this.distanceToSqr(pos.getX(), pos.getY(), pos.getZ());
   }

   /// Old `addVelocity(x, y, z)`.
   public void addVelocity(double x, double y, double z) {
      this.push(x, y, z);
   }

   /// Old `isPotionActive(potion)`.
   public boolean isPotionActive(Holder<MobEffect> effect) {
      return this.hasEffect(effect);
   }

   /// Old `getActivePotionEffect(potion)`.
   @Nullable
   public MobEffectInstance getActivePotionEffect(Holder<MobEffect> effect) {
      return this.getEffect(effect);
   }

   /// Old `setFire(seconds)`.
   public void setFire(int seconds) {
      this.igniteForSeconds(seconds);
   }

   /// Old `entity.dimension` (0 overworld, -1 nether, 1 end).
   public int portDimension() {
      return PortSide.dimensionId(this.level());
   }

   /// Old 1.12 `canBeCollidedWith()` (ray-trace pickable); 26.3 `isPickable()`.
   public boolean canBeCollidedWith() {
      return super.isPickable();
   }

   /// Old `attackEntityFrom(source, amount)` (server side only in 26.3: `hurtServer`). Overrides call super.
   public boolean attackEntityFrom(DamageSource source, float amount) {
      return this.level() instanceof ServerLevel level && super.hurtServer(level, source, amount);
   }

   /// Old `onDeath(source)` (26.3 `die`). Overrides call super.
   public void onDeath(DamageSource source) {
      super.die(source);
   }

   @Override
   public void die(DamageSource source) {
      this.onDeath(source);
   }

   /// Old `fall(distance, damageMultiplier)` (26.3 `causeFallDamage`). Overrides call super.
   public void fall(float distance, float damageMultiplier) {
      this.portFallResult = super.causeFallDamage(distance, damageMultiplier, this.portFallSource == null ? this.damageSources().fall() : this.portFallSource);
   }

   @Override
   public boolean causeFallDamage(double fallDistance, float damageModifier, DamageSource damageSource) {
      this.portFallSource = damageSource;
      this.portFallResult = false;

      try {
         this.fall((float)fallDistance, damageModifier);
         return this.portFallResult;
      } finally {
         this.portFallSource = null;
      }
   }

   /// Old 1.12 `jumpMovementFactor` (air acceleration, default 0.02); used by `getFlyingSpeed()`.
   public float jumpMovementFactor = 0.02F;

   @Override
   protected float getFlyingSpeed() {
      return this.getControllingPassenger() instanceof Player ? super.getFlyingSpeed() : this.jumpMovementFactor;
   }

   /// Old `getJumpUpwardsMotion()` (default = jump strength attribute, 0.42 like 1.12).
   protected float getJumpUpwardsMotion() {
      return (float)this.getAttributeValue(Attributes.JUMP_STRENGTH);
   }

   @Override
   protected float getJumpPower() {
      return this.getJumpUpwardsMotion() * this.getBlockJumpFactor() + this.getJumpBoostPower();
   }
}
