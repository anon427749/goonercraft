package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.potion.HornyPotion;
import com.goonercraft.util.Reference;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.util.LootTableHandler;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

/// The slime girl: a wild girl who hops around (procedural jump animation, no AI tasks) and catches players herself
/// ([#tickCatching]): doggy or blowjob (`data/goonercraft/scenes/slime`). Her pregnancy is every girl's ([Pregnancy],
/// character file `babies`): her belly grows, a day later her daughter stands next to her.
///
/// `slimeState` drives the idle jump cycle (IDLE / JUMP_START / JUMP_AIR / JUMP_END); she hops every ~100 ticks
/// toward `TARGET_YAW` (at the player she chases, else random). `fall` is a no-op on purpose.
public class SlimeEntity extends BaseGirlEntity {
   /// A wild girl like the snow girl ([SnowGirlEntity#tickCatching]): she catches you herself, now and then when you are
   /// close and soon while the horny potion is on her, hops after you and picks one of her scenes ([#CATCH_SCENES]);
   /// then she leaves you alone a while and the potion is used up.
   static final int CATCH_COOLDOWN = 6000;
   static final float CALM_CATCH_CHANCE = 1.0F / 18000.0F;
   static final double CALM_RANGE = 6.0;
   static final double HORNY_RANGE = 16.0;
   static final java.util.List<String> CATCH_SCENES = java.util.List.of("doggy", "blowjob");
   int catchCooldown = 1200;
   /// The player she goes after (null: nobody), and for how long.
   java.util.UUID chasing;
   int chaseTicks;

   @Override
   protected boolean wantsPartner() {
      return this.chasing != null;
   }
   SlimeEntity.SlimeEntityState slimeState = SlimeEntity.SlimeEntityState.IDLE;
   public static final EntityDataAccessor<Float> TARGET_YAW = SynchedEntityData.defineId(SlimeEntity.class, EntityDataSerializers.FLOAT);
   int jumpTicks = 0;
   boolean wasOnGround = true;
   boolean isJumping = false;

   public SlimeEntity(EntityType<? extends SlimeEntity> type, Level world) {
      super(type, world);
   }

   public SlimeEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.SLIME.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 16.0);   // a slime: softer than a person (a player has 20)
   }

   @Override
   public String getDisplayNameText() {
      return "Slime";
   }

   @Override
   public float getScaleFactor() {
      return 1.6F;
   }

   @Override
   public void setCurrentAction(Action action) {
      if (!this.scenes().blocks(action)) {
         super.setCurrentAction(action);
      }
   }

   /// Client only (1.12 @SideOnly).
   @Override
   public boolean shouldRenderNameTag() {
      return false;
   }

   @Override
   protected void initEntityAI() {
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.getDataManager().register(TARGET_YAW, 0.0F);
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/slime/*.json` (blowjob, doggy); her catch starts them.
   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected float getJumpUpwardsMotion() {
      return 0.9F;
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.noPhysics = false;
      this.setNoGravity(false);
   }

   @Override
   protected ResourceKey<LootTable> portLootTable() {
      return LootTableHandler.SLIME_TABLE;
   }

   @Override
   public void reinitTasks() {
      this.entityDataManager.set(OUTFIT_INDEX, 1);
   }

   /**
    * SERVER, every AI tick: the horny-potion trigger — when dosed and idle
    * she removes the potion, starts the undress (if dressed) and arms the
    * pregnancy progress at 2.
    */
   @Override
   public void updateAITasks() {
      super.updateAITasks();
      this.tickCatching();
   }

   /// SERVER: the wild girl's catch (the snow girl's rules): pick a player, hop after him (undressing on the way), and
   /// when she is on him, lock him in one of her scenes at random.
   void tickCatching() {
      Player locked = this.getInteractionPlayerUUID() == null ? null : this.world.getPlayerByUUID(this.getInteractionPlayerUUID());
      if (locked != null && this.getCurrentAction() == Action.WAITDOGGY) {
         this.setCurrentAction(this.scenes().nextAction(Action.WAITDOGGY));   // she waited on her slime bed: he is there
         return;
      }

      boolean horny = this.isPotionActive(HornyPotion.HORNY_POTION);
      Action action = this.getCurrentAction();
      if (this.getInteractionPlayerUUID() != null || action != Action.NULL && action != Action.UNDRESS) {
         this.chasing = null;   // in a scene
         return;
      }

      if (this.catchCooldown > 0 && !horny) {
         this.catchCooldown--;
         return;
      }

      if (this.chasing == null) {
         Player near = this.world.getNearestPlayer(this, horny ? HORNY_RANGE : CALM_RANGE);
         if (near != null && (horny || this.random.nextFloat() < CALM_CATCH_CHANCE) && WildCatch.claim(near, this)) {
            this.chasing = near.getUUID();
            this.chaseTicks = 0;
            if (this.entityDataManager.get(OUTFIT_INDEX) == 1) {
               this.setCurrentAction(Action.UNDRESS);   // her dress off first (the hops go on after)
            }
         }

         return;
      }

      Player player = this.world.getPlayerByUUID(this.chasing);
      if (player == null || player.distanceTo(this) > 24.0F || ++this.chaseTicks > 1200 || !WildCatch.claim(player, this)) {
         this.chasing = null;
         return;
      }

      if (action != Action.NULL || player.distanceTo(this) > 1.3F || !this.onGround() || !player.onGround()) {
         return;   // her hops aim at him ([#hopYaw])
      }

      java.util.List<String> scenes = new java.util.ArrayList<>();
      for (String name : CATCH_SCENES) {
         if (this.scenes().named(name) != null) {
            scenes.add(name);
         }
      }

      this.chasing = null;
      if (scenes.isEmpty()) {
         return;
      }

      WildCatch.release(player, this);
      this.lockPartner(player);
      this.scenes().start(this.scenes().pick(scenes.get(this.random.nextInt(scenes.size()))));   // or a community pack variant
      this.catchCooldown = CATCH_COOLDOWN;
      if (horny) {
         this.removeEffect(HornyPotion.HORNY_POTION);   // used up: no scene after scene
      }
   }

   @Override
   public boolean wildGirl() {
      return true;
   }

   @Override
   public java.util.List<String> creativeScenes() {
      return CATCH_SCENES;
   }

   /// SERVER: a creative player testing her: caught on the spot (her dress off, as her hops do on the way).
   @Override
   public void startCreativeScene(ServerPlayer player, String name) {
      if (this.scenes().named(name) == null) {
         return;
      }

      this.chasing = null;
      if (this.entityDataManager.get(OUTFIT_INDEX) == 1) {
         this.entityDataManager.set(OUTFIT_INDEX, 0);
      }

      WildCatch.release(player, this);
      this.lockPartner(player);
      this.scenes().start(this.scenes().pick(name));
      this.catchCooldown = CATCH_COOLDOWN;
   }

   /// SERVER: her and him held in place for a scene, him just in front of her.
   void lockPartner(Player player) {
      this.setTargetPosition(this.getPositionVector());
      this.setYawRotation(this.getYRot());
      this.entityDataManager.set(IS_ANCHORED, true);
      this.setNoGravity(true);
      this.noPhysics = true;
      player.setNoGravity(true);
      player.noPhysics = true;
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
      this.setInteractionPlayerUUID(player.getUUID());
      player.setYRot(this.getYawRotation());
      Vec3 offset = VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 0.65F), this.getYawRotation());
      player.setPos(this.getX() + offset.x, this.getY(), this.getZ() + offset.z);
   }

   /**
    * BOTH sides: pregnancy particles (hearts every 10 ticks once pregnant),
    * the jump-state machine while idle, and CLIENT-side interaction
    * positioning + horny-level particles.
    */
   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.getCurrentAction() == Action.NULL) {
         this.handleJumpState();
      }

      if (this.world.isClientSide()) {
         this.handlePlayerInteraction();
      }
   }

   /// Client only (1.12 @SideOnly).
   void handlePlayerInteraction() {
      if (this.getInteractionPlayerUUID() != null) {
         Player player = PortEntityClient.localPlayer();
         if (this.getInteractionPlayerUUID().equals(player.getUUID())) {
            Vec3 pos = this.getPositionVector();
            Vec3 offset = VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 0.65F), this.getYawRotation());
            pos = pos.add(offset);
            player.setPos(pos.x, pos.y, pos.z);
            player.setDeltaMovement(0.0, 0.0, 0.0);
         }
      }
   }

   /**
    * The procedural jump machine. CLIENT: cycles the jump animation states on
    * takeoff/landing and locks yaw to {@code TARGET_YAW}. SERVER: every ~50
    * ticks performs the hop (stop, face target, launch). {@code TARGET_YAW} aims at the player she chases.
    */
   void handleJumpState() {
      if (this.world.isClientSide()) {
         if (this.jumpTicks == 90.0) {
            this.slimeState = SlimeEntity.SlimeEntityState.JUMP_START;
         }

         if (!this.wasOnGround && this.onGround()) {
            this.slimeState = SlimeEntity.SlimeEntityState.JUMP_END;
            this.jumpTicks = 0;
         }

         float targetYaw = (Float)this.entityDataManager.get(TARGET_YAW);
         this.setYRot(targetYaw);
         this.yHeadRot = targetYaw;
         this.yBodyRot = targetYaw;
      } else {
         if (this.jumpTicks == 85.0) {
            this.entityDataManager.set(TARGET_YAW, this.hopYaw());
         }

         if (this.jumpTicks == 100.0) {
            this.stopMovement();
         }

      }

      if (this.onGround()) {
         this.jumpTicks++;
      }

      this.wasOnGround = this.onGround();
   }

   /**
    * SERVER: ends one hop — zeroes motion, jumps, rotates to the target yaw
    * and launches toward it at 0.7 blocks/tick. Resets the hop counter.
    */
   void stopMovement() {
      this.setDeltaMovement(0.0, 0.0, 0.0);
      this.jumpFromGround();
      float targetYaw = (Float)this.entityDataManager.get(TARGET_YAW);
      this.setYRot(targetYaw);
      this.yRotO = targetYaw;
      float speed = 0.7F;
      Player target = this.chasing == null ? null : this.world.getPlayerByUUID(this.chasing);
      if (target != null && target.distanceTo(this) < 4.0F) {
         speed = Math.max(0.12F, 0.7F * (target.distanceTo(this) - 0.8F) / 4.0F);   // close to him: short hops, she lands on him
      }

      Vec3 vec = new Vec3(0.0, 0.0, speed);
      vec = VectorMath.rotateByYaw(vec, targetYaw);
      this.setDeltaMovement(vec.x, this.getDeltaMovement().y, vec.z);
      this.jumpTicks = 0;
   }

   /**
    * SERVER: the hop's yaw: at the player she chases (unless he is in a scene), else random.
    */
   float hopYaw() {
      if (this.chasing == null) {
         return this.getRandomAngle();
      } else {
         Player player = this.world.getPlayerByUUID(this.chasing);
         if (player == null) {
            return this.getRandomAngle();
         } else {
            return getActiveSceneInfo(player) != null
               ? this.getRandomAngle()
               : (float)Math.atan2(this.getZ() - player.getZ(), this.getX() - player.getX()) * (float) (180.0 / Math.PI) + 90.0F;
         }
      }
   }

   float getRandomAngle() {
      return Reference.RANDOM.nextFloat() * 360.0F;
   }

   @Override
   public void fall(float distance, float multiplier) {
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "eyes":
            if (this.getCurrentAction() != Action.NULL && this.getCurrentAction().autoBlink) {
               this.createAnimation("animation.slime.fhappy", true, event);
            } else {
               this.createAnimation("animation.slime.null", true, event);
            }
            break;
         case "action":
            if (this.getCurrentAction() == Action.NULL) {
               this.createAnimation(this.slimeState.animationId, true, event);
            } else if (!this.scenes().animate(event)) {
               switch (this.getCurrentAction()) {
                  case UNDRESS:
                     this.createAnimation("animation.slime.undress", false, event);
                     break;
                  case DRESS:
                     this.createAnimation("animation.slime.dress", false, event);
                     break;
                  case STRIP:
                     this.createAnimation("animation.slime.strip", false, event);
               }
            }
      }

      return PlayState.CONTINUE;
   }

   /**
    * CLIENT: registers the controllers plus the sound listener driving the
    * pregnancy undress/dress, the jump cycle and the blowjob/doggy scenes.
    * Scene end: {@code bjcDone}/{@code doggyCumDone} -&gt;
    * {@code resetCameraAndPhysics()} and pregnancy start
    * ({@code pregnant = 2400}); {@code undress} -&gt; nude + NULL action.
    */
   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      GirlAnimationController.ISoundListener<BaseGirlEntity> soundListener = sound -> {
         if (this.scenes().onMarker(sound.sound)) {
            return;
         }

         switch (sound.sound) {
            case "undress":
               if (this.isLocalPlayerNearby()) {
                  this.changeDataParameterFromClient("currentModel", "0");
                  this.setCurrentAction(Action.NULL);
               }
               break;
            case "dress":
               if (this.isLocalPlayerNearby()) {
                  this.entityDataManager.set(OUTFIT_INDEX, 1);
                  this.setCurrentAction((Action)null);
                  this.resetCameraAndPhysics();
               }
               break;
            case "becomeNude":
               this.entityDataManager.set(OUTFIT_INDEX, 0);
               break;
            case "jumpStart":
               this.playSound(SoundEvents.SLIME_JUMP);
               break;
            case "jumpStartDone":
               this.slimeState = SlimeEntity.SlimeEntityState.JUMP_AIR;
               break;
            case "jumpEndSound":
               this.playSound(SoundEvents.SLIME_SQUISH);
               break;
            case "jumpEndDone":
               this.slimeState = SlimeEntity.SlimeEntityState.IDLE;
         }
      };
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.eyesController);
   }

   enum SlimeEntityState {
      IDLE("animation.slime.idle"),
      JUMP_START("animation.slime.jumpstart"),
      JUMP_AIR("animation.slime.jumpair"),
      JUMP_END("animation.slime.jumpend");

      String animationId;

      public String getAnimationId() {
         return this.animationId;
      }

      SlimeEntityState(String animationId) {
         this.animationId = animationId;
      }
   }
}
