package com.goonercraft.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.client.model.PortMatrixStack;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * <b>Role.</b> An invisible marker entity used as the render/placement anchor
 * for custom models: the scene-position reference ({@link #modelCode} = girl
 * UUID, {@link #modelData} = model DNA) and the item-preview mode
 * ({@link #isItemModel} + {@link #boneType}) for the inventory/wardrobe
 * screens. It is what {@link BaseGirlEntity#renderCustomModelTransform} and
 * the girl renderers use to position scene models.
 * <p>
 * <b>State.</b> Data keys 101 ({@code modelCode}) and 102 ({@code modelData}),
 * both strings. Tiny (0.1 x 0.1), non-collidable, never pushed, and only
 * damageable by out-of-world damage. No controllers are registered
 * (geckolib is driven from the referenced girl instead).
 */
public class CustomModelEntity extends LivingEntity implements GeoEntity {
   static final float DESPAWN_DISTANCE = 11000.0F;
   public static final EntityDataAccessor<String> modelCode = SynchedEntityData.defineId(CustomModelEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> modelData = SynchedEntityData.defineId(CustomModelEntity.class, EntityDataSerializers.STRING);
   AnimatableInstanceCache factory = GeckoLibUtil.createInstanceCache(this);
   public boolean isItemModel = false;
   /// Client only (render transform of the part; set by the renderer before use).
   @Nullable
   public PortMatrixStack matrixStack = null;
   public BoneType boneType = null;
   /// Old `width = height = 0.1F`.
   private static final EntityDimensions PORT_SIZE = EntityDimensions.scalable(0.1F, 0.1F);

   public CustomModelEntity(EntityType<? extends CustomModelEntity> type, Level world) {
      super(type, world);
      this.refreshDimensions();
   }

   public CustomModelEntity(Level world) {
      this(GoonerCraftEntities.CustomModelEntity.get(), world);
   }

   public CustomModelEntity(Level world, UUID uuid, String modelDataStr) {
      this(world);
      this.getEntityData().set(modelCode, uuid.toString());
      this.getEntityData().set(modelData, modelDataStr);
   }

   /**
    * Factory for the item-preview variant: links the scene entity to a girl
    * UUID and marks it as a model-bone preview ({@code isItemModel},
    * {@code boneType}) so the renderer shows only the named bone.
    */
   public static CustomModelEntity createSceneEntity(Level world, UUID uuid, BoneType boneType) {
      CustomModelEntity scene = new CustomModelEntity(world);
      scene.getEntityData().set(modelCode, uuid.toString());
      scene.isItemModel = true;
      scene.boneType = boneType;
      return scene;
   }

   public static AttributeSupplier.Builder createAttributes() {
      return LivingEntity.createLivingAttributes();
   }

   @Override
   protected EntityDimensions getDefaultDimensions(Pose pose) {
      return PORT_SIZE;
   }

   @Override
   protected void defineSynchedData(SynchedEntityData.Builder builder) {
      super.defineSynchedData(builder);
      builder.define(modelCode, "");
      builder.define(modelData, "");
   }

   /// Old `getRenderBoundingBox()` (used by the renderer's culling box). 1.12's `Vec3i(0.5, 0.5, 0.5)` floored to zero.
   public AABB getRenderBoundingBox() {
      BlockPos pos = this.blockPosition();
      return new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ());
   }

   /// Old client `isInRangeToRender3d` / `isInRangeToRenderDist`.
   @Override
   public boolean shouldRenderAtSqrDistance(double dist) {
      return dist < 11000.0;
   }

   @Nullable
   public UUID getGirlIdFromCode() {
      String code = this.getEntityData().get(modelCode);
      return "".equals(code) ? null : UUID.fromString(code);
   }

   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      return !source.is(DamageTypes.FELL_OUT_OF_WORLD) ? false : super.hurtServer(level, source, amount);
   }

   @Nullable
   public String getModelCode() {
      String data = this.getEntityData().get(modelData);
      return "".equals(data) ? null : data;
   }

   /// Old `canBePushed()`.
   @Override
   public boolean isPushable() {
      return false;
   }

   /// Old `canBeCollidedWith()`.
   @Override
   public boolean isPickable() {
      return false;
   }

   @Override
   public void die(DamageSource source) {
      super.die(source);
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.factory;
   }

   /// Old GeckoLib 3 `getFactory()`.
   public AnimatableInstanceCache getFactory() {
      return this.factory;
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
   }

   /// Old `getItemStackFromSlot` (no equipment).
   @Override
   public ItemStack getItemBySlot(EquipmentSlot slot) {
      return ItemStack.EMPTY;
   }

   /// Old `setItemStackToSlot` (ignored).
   @Override
   public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
   }

   /// Old `getPrimaryHand()`.
   @Override
   public HumanoidArm getMainArm() {
      return HumanoidArm.LEFT;
   }

}
