package com.goonercraft.entity;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.PlayState;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.Reference;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * <b>Role.</b> The kobold egg — the hatchable egg item's placed entity
 * (KoboldNPC reproduction). Sits for 12000 ticks (with escalating wiggle
 * animations) then hatches into a new {@link KoboldEntity} joined to the
 * tribe ({@link KoboldManager}); any damage also kills it.
 * <p>
 * <b>State.</b> Data keys 115 ({@code EGG_COLOR}) and 116 ({@code EGG_TYPE},
 * the age counter — server-incremented each tick). {@code tribeId} persists
 * the tribe binding. The hatch animation is registered on the shared static
 * controller.
 */
public class KoboldEggEntity extends LivingEntity implements GeoEntity {
   static final int HATCH_TIME = 12000;
   private final AnimatableInstanceCache factory = GeckoLibUtil.createInstanceCache(this);
   public UUID tribeId = null;
   static GirlAnimationController<KoboldEggEntity> animationController;
   public static final EntityDataAccessor<String> EGG_COLOR = SynchedEntityData.defineId(KoboldEggEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Integer> EGG_TYPE = SynchedEntityData.defineId(KoboldEggEntity.class, EntityDataSerializers.INT);
   /// Old `setSize(0.5F, 0.5F)`.
   private static final EntityDimensions PORT_SIZE = EntityDimensions.scalable(0.5F, 0.5F);

   public KoboldEggEntity(EntityType<? extends KoboldEggEntity> type, Level world) {
      super(type, world);
      this.refreshDimensions();
   }

   public KoboldEggEntity(Level world) {
      this(GoonerCraftEntities.KoboldEggEntity.get(), world);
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
      builder.define(EGG_COLOR, KoboldEntity.DEFAULT_BODY_COLOR.toString());
      builder.define(EGG_TYPE, 0);
   }

   /**
    * SERVER/CLIENT: ages the egg; at 12000 ticks {@link #spawnHatchExplosion()}
    * hatches it. The age counter only advances on the SERVER (the client
    * reads the synced value for the wiggle animations).
    */
   @Override
   public void tick() {
      super.tick();
      int eggType = this.getEntityData().get(EGG_TYPE);
      if (eggType >= 12000) {
         this.spawnHatchExplosion();
      }

      if (!this.level().isClientSide()) {
         this.getEntityData().set(EGG_TYPE, eggType + 1);
      }
   }

   public boolean canTrampleMod(Level world, Block block, BlockPos pos, float fallDistance) {
      return false;
   }

   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      boolean damaged = super.hurtServer(level, source, amount);
      if (!damaged) {
         return false;
      }

      this.discard();
      return true;
   }

   /**
    * SERVER: the hatch — spawns the explosion particles, creates the kobold
    * (tribe id minted if needed), joins it to the tribe, copies the tribe
    * master/name bindings and removes the egg. {@link #hatchEgg(KoboldEntity)}
    * notifies the master.
    */
   void spawnHatchExplosion() {
      for (int i = 0; i < 30; i++) {
         float vx = (Reference.RANDOM.nextBoolean() ? 1 : -1) * Reference.RANDOM.nextFloat();
         float vy = (Reference.RANDOM.nextBoolean() ? 1 : -1) * Reference.RANDOM.nextFloat();
         float vz = (Reference.RANDOM.nextBoolean() ? 1 : -1) * Reference.RANDOM.nextFloat();
         this.level().addParticle(ParticleTypes.POOF, 0.5 + this.getX(), 0.5 + this.getY(), 0.5 + this.getZ(), vx, vy, vz);
      }

      if (!this.level().isClientSide()) {
         if (this.tribeId == null) {
            this.tribeId = UUID.randomUUID();
         }

         KoboldEntity kobold = KoboldEntity.createKobold(this.level(), this.tribeId);
         KoboldManager.addTribeMember(this.tribeId, kobold);
         UUID masterId = KoboldManager.findTribeIdWith(this.tribeId);
         if (masterId != null) {
            kobold.getDataManager().set(BaseGirlEntity.MASTER, masterId.toString());
         }

         List members = KoboldManager.getTribeMembersList(this.tribeId);
         String masterName = null;

         for (KoboldEntity memberKobold : (java.util.Collection<KoboldEntity>) (members) ) {
            String name = (String)memberKobold.getDataManager().get(KoboldEntity.TRIBE_NAME);
            if (!"".equals(name)) {
               masterName = name;
               break;
            }
         }

         if (masterName != null) {
            kobold.getDataManager().set(KoboldEntity.TRIBE_NAME, masterName);
         }

         kobold.setPosition(0.5 + this.getX(), this.getY(), 0.5 + this.getZ());
         this.level().addFreshEntity(kobold);
         this.hatchEgg(kobold);
         this.level().playSound(null, this.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.5F, 1.0F);
         this.discard();
      }
   }

   /**
    * SERVER: announces the new tribe member to the kobold's master (colored
    * chat + hit/level-up sounds).
    */
   void hatchEgg(KoboldEntity kobold) {
      Player player = kobold.getMasterPlayer();
      if (player != null) {
         ServerPlayer playerMP = (ServerPlayer)player;
         EyeAndKoboldColor color = KoboldManager.getTribeColor(this.tribeId);
         player.sendSystemMessage(
            Component.literal(
               String.format(
                  "%s%s %shas become a %snew tribe member%s!",
                  color.getTextColor(),
                  kobold.getDisplayNameText(),
                  ChatFormatting.WHITE,
                  ChatFormatting.RED,
                  ChatFormatting.WHITE
               )
            )
         );
         playerMP.connection.send(portSound(SoundEvents.ARROW_HIT_PLAYER, player));
         playerMP.connection.send(portSound(SoundEvents.FIREWORK_ROCKET_TWINKLE_FAR, player));
      }
   }

   /// Old `SPacketSoundEffect(sound, NEUTRAL, player.posX, player.posY, player.posZ, 1, 1)`.
   private static ClientboundSoundPacket portSound(SoundEvent sound, Player player) {
      return new ClientboundSoundPacket(
         BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.NEUTRAL, player.getX(), player.getY(), player.getZ(), 1.0F, 1.0F, player.getRandom().nextLong()
      );
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      animationController = new GirlAnimationController<>(this, "controller", 5.0F, this::animationPredicate);
      data.add(animationController);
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
   protected void addAdditionalSaveData(ValueOutput nbt) {
      if (this.tribeId != null) {
         nbt.putString("tribeID", this.tribeId.toString());
      }

      nbt.putString("egg_color", this.getEntityData().get(EGG_COLOR));
      nbt.putInt("eggAge", this.getEntityData().get(EGG_TYPE));
      super.addAdditionalSaveData(nbt);
   }

   @Override
   protected void readAdditionalSaveData(ValueInput nbt) {
      super.readAdditionalSaveData(nbt);
      String tribeIdStr = nbt.getStringOr("tribeID", "");
      if (!"".equals(tribeIdStr)) {
         this.tribeId = UUID.fromString(tribeIdStr);
      }

      this.getEntityData().set(EGG_COLOR, nbt.getStringOr("egg_color", ""));
      this.getEntityData().set(EGG_TYPE, nbt.getIntOr("eggAge", 0));
   }

   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      int eggType = this.getEntityData().get(EGG_TYPE);
      if (12000 - eggType < 20) {
         event.getController().setAnimation(RawAnimation.begin().thenLoop("animation.model.hatch"));
         return PlayState.CONTINUE;
      } else {
         float progress = eggType / 12000.0F;
         if (progress > 0.98) {
            event.getController().setAnimation(RawAnimation.begin().thenLoop("animation.model.veryfast"));
            return PlayState.CONTINUE;
         } else if (progress > 0.85) {
            event.getController().setAnimation(RawAnimation.begin().thenLoop("animation.model.fast"));
            return PlayState.CONTINUE;
         } else if (progress > 0.75) {
            event.getController().setAnimation(RawAnimation.begin().thenLoop("animation.model.medium"));
            return PlayState.CONTINUE;
         } else if (progress > 0.5) {
            event.getController().setAnimation(RawAnimation.begin().thenLoop("animation.model.slow"));
            return PlayState.CONTINUE;
         } else {
            return PlayState.CONTINUE;
         }
      }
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
