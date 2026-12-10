package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyFClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.ai.GirlGotoGoal;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.potion.HornyPotion;
import com.mojang.serialization.Codec;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SpellParticleOption;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomFlyingGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> The Bee NPC — a flying girl with a citizen sex scene
 * (start/slow/fast/cum) and a taming/chest mechanic: once tamed
 * ({@link #TAMED}) she takes a chest ({@link BeeEntityBase#HAS_CHEST}) as a 27-slot inventory and opens
 * the bee dialogue/chest GUIs; wild bees get horny over time
 * ({@code hornyTimer}, 4800 ticks) and approach the nearest player to start
 * the scene by themselves.
 * <p>
 * <b>State.</b> {@code TAMED} is decided by a coin flip after a scene (see
 * {@link #doParticleStuff()}); {@code eggState} is a particle-cycle counter;
 * {@code hornyTimer} counts up while unbounded (0 = freshly interested).
 * <p>
 * <b>Scene flow.</b> {@link #handleBeeIdle()} (server, AI tick) drives the
 * wild approach: at 4800 ticks she locks the nearest non-owner player within
 * 1.5 blocks into the scene (anchor + {@link Action#CITIZEN_START}).
 * Progression and end run in the sound listener
 * ({@code sex_startDone}/{@code sex_fastDone} -&gt;
 * {@link Action#CITIZEN_SLOW}, jump keeps fast, {@code sex_cumDone} -&gt;
 * {@code resetCameraAndPhysics()}).
 * <p>
 * <b>Taming.</b> Tamed + no chest + holding a chest -&gt; she takes it; a tamed
 * bee's right-click opens the dialogue (chest button enabled once she has one).
 */
public class BeeEntity extends BeeEntityBase {
   public float hornyTimer = 3200.0F;
   int eggState = 0;
   static final float timerO = 4800.0F;
   static final float timerQ = 10.0F;
   /// Tamed (1.12 `c4.K`, NBT `isTamed`): set by the coin flip after a scene; a tamed bee takes a chest and opens her
   /// dialogue. The port had merged it with [BeeEntityBase#HAS_CHEST] (same decompiled name), which made a chest
   /// impossible to give and the dialogue open for every bee with a chest only.
   public static final EntityDataAccessor<Boolean> TAMED = SynchedEntityData.defineId(BeeEntity.class, EntityDataSerializers.BOOLEAN);
   /// Her tamed menu: the chest (greyed until she has one), then her scene; follow / home sit on the left.
   public static final String CHEST_ACTION = "action.names.beechest";
   /// SERVER: the player of her last scene, told after the coin flip whether she took to him.
   UUID lastPartner;

   public BeeEntity(EntityType<? extends BeeEntity> type, Level world) {
      super(type, world);
      this.moveControl = new FlyingMoveControl<>(this, 10, false);
      this.setSize(0.3F, 1.5F);
   }

   public BeeEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.BEE.get(), world);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(TAMED, false);
   }

   @Override
   public String getDisplayNameText() {
      return "Bee";
   }

   @Override
   public float getScaleFactor() {
      return -0.1F;
   }

   @Override
   protected PathNavigation createNavigation(Level world) {
      FlyingPathNavigation navigator = new FlyingPathNavigation(this, world);
      navigator.setCanOpenDoors(false);
      navigator.setCanFloat(true);
      navigator.getNodeEvaluator().setCanPassDoors(true);
      this.pathNavigator = navigator;
      return navigator;
   }

   /// Old `applyEntityAttributes()` (1.12 did not call super here).
   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(Attributes.KNOCKBACK_RESISTANCE)
         .add(Attributes.ARMOR)
         .add(Attributes.ARMOR_TOUGHNESS)
         .add(Attributes.FOLLOW_RANGE, 16.0)
         .add(Attributes.FLYING_SPEED, 0.4F)
         .add(Attributes.MAX_HEALTH, 12.0)
         .add(Attributes.MOVEMENT_SPEED, 0.2F);
   }

   @Override
   protected void initEntityAI() {
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(0, new GirlGotoGoal(this));
      this.tasks.addTask(1, new PanicGoal(this, 1.25));
      this.tasks.addTask(1, new FloatGoal(this));
      this.tasks.addTask(2, this.watchClosestGirlGoal);
      this.tasks.addTask(3, new WaterAvoidingRandomFlyingGoal(this, 1.0));
   }

   /**
    * SERVER, every AI tick: removes a stale horny potion, ticks the wild
    * approach ({@link #handleBeeIdle()}), latches the cum-flag for the
    * particle cycle, spawns particles and applies the flight ceiling.
    */
   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (this.isPotionActive(HornyPotion.HORNY_POTION) && this.hornyTimer < 4800.0F && this.getInteractionPlayerUUID() == null) {
         this.removeEffect(HornyPotion.HORNY_POTION);
         this.hornyTimer = 6.9420184E7F;
      }

      this.handleBeeIdle();
      if (this.getCurrentAction().equals(Action.CITIZEN_CUM)) {
         this.eggState = Math.max(1, this.eggState);
      }

      this.doParticleStuff();
      this.rayTraceFlower();
   }

   @Override
   public void setCurrentAction(Action action) {
      if (this.getCurrentAction() != Action.CITIZEN_CUM || action != Action.CITIZEN_FAST && action != Action.COWGIRLSLOW) {
         super.setCurrentAction(action);
      }
   }

   /**
    * SERVER: the wild-bee horny timer — counts up while unbounded and
    * masterless; at 4800 ticks she approaches the nearest free player and,
    * within 1.5 blocks, locks them into the citizen scene (anchor + yaw +
    * {@link Action#CITIZEN_START}).
    */
   @Override
   protected boolean wantsPartner() {
      return this.getInteractionPlayerUUID() == null && !this.hasMaster() && !this.isTamed() && this.hornyTimer >= 4800.0F;
   }

   void handleBeeIdle() {
      if (this.getInteractionPlayerUUID() == null) {
         if (!this.hasMaster() && !this.isTamed()) {   // a tamed bee waits until he asks (her menu)
            this.hornyTimer++;
            if (!(this.hornyTimer < 4800.0F)) {
               Player player = this.level().getNearestPlayer(this, 10.0);
               if (player != null) {
                  if (WildCatch.claim(player, this)) {   // in no scene, and no other wild girl going for him
                     if (player.distanceTo(this) < 1.5F) {
                        this.catchPlayer((ServerPlayer)player, "sex");
                     } else {
                        this.pathNavigator.stop();
                        this.pathNavigator.moveTo(player, 1.0);
                     }
                  }
               }
            }
         }
      }
   }

   /**
    * SERVER: ray-traces straight down and cancels upward motion once more
    * than 3 blocks above ground — the bee's flight ceiling.
    */
   void rayTraceFlower() {
      BlockHitResult rayTrace = this.level()
         .clip(new ClipContext(this.getPositionVector(), new Vec3(this.getX(), 0.0, this.getZ()), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this));
      if (rayTrace.getType() != HitResult.Type.MISS) {
         BlockPos pos = rayTrace.getBlockPos();
         double height = this.getY() - pos.getY();
         Vec3 motion = this.getDeltaMovement();
         if (height > 3.0 && motion.y > 0.0) {
            this.setDeltaMovement(motion.x, 0.0, motion.z);
         }
      }
   }

   /// Old `SPacketParticles(type, true, x, y + 0.3, z, 0.2, 0.3, 0.2, 0.25, count)` sent to every player within 15 blocks.
   private void portSendParticles(ParticleOptions particle, int count) {
      ClientboundLevelParticlesPacket packet = new ClientboundLevelParticlesPacket(
         particle, true, false, (float)this.getX(), (float)this.getY() + 0.3F, (float)this.getZ(), 0.2F, 0.3F, 0.2F, 0.25F, count
      );

      for (Player player : this.level().players()) {
         if (player.distanceTo(this) < 15.0F && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.connection.send(packet);
         }
      }
   }

   /**
    * SERVER: the post-cum particle cycle ({@code eggState}) — heart/anger
    * particles around the bee, then a coin-flip (at tick 200) that sets
    * {@code TAMED} and drives the "accepted/rejected" particle outcome.
    */
   void doParticleStuff() {
      if (this.eggState != 0) {
         this.eggState++;
         if ((Boolean)this.entityDataManager.get(TAMED)) {
            if (this.eggState < 40) {
               this.portSendParticles(ParticleTypes.HEART, 1);
            } else {
               this.eggState = 0;
            }
         } else if (this.eggState < 200) {
            // waits for the coin flip (the white potion swirl that was here is gone)
         } else if (this.eggState == 200) {
            this.entityDataManager.set(TAMED, this.getRNG().nextBoolean());
            if (this.lastPartner != null && this.level().getPlayerByUUID(this.lastPartner) instanceof ServerPlayer partner) {
               partner.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                  this.entityDataManager.get(TAMED) ? "goonercraft.bee.tamed" : "goonercraft.bee.not_tamed"));
            }
         } else if (this.eggState < 250) {
            this.portSendParticles(this.entityDataManager.get(TAMED) ? ParticleTypes.HEART : ParticleTypes.ANGRY_VILLAGER, 3);
         } else {
            this.eggState = 0;
         }
      }
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      Vec3 motion = this.getDeltaMovement();
      if (this.hornyTimer < 4800.0F && !this.onGround() && motion.y < 0.0) {
         this.setDeltaMovement(motion.x, motion.y * 0.4, motion.z);
      }
   }

   @Override
   public void fall(float distance, float multiplier) {
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if ((Boolean)this.entityDataManager.get(TAMED)
         && !(Boolean)this.entityDataManager.get(HAS_CHEST)
         && player.getItemInHand(hand).is(Items.CHEST)) {
         this.entityDataManager.set(HAS_CHEST, true);
         player.getItemInHand(hand).shrink(1);
         return super.processInteract(player, hand);
      }

      if (this.level().isClientSide() && this.isTamed() && hand == InteractionHand.MAIN_HAND && this.getInteractionPlayerUUID() == null
         && this.getCurrentAction() == Action.NULL) {
         this.openInteractionMenu(player);
      }

      return super.processInteract(player, hand);
   }

   public boolean isTamed() {
      return this.entityDataManager.get(TAMED);
   }

   /// CLIENT: her tamed menu, like a companion's: the chest and her scene on the right (free, she wants it too),
   /// follow me / go home / set home on the left; no gear, she wears none.
   @Override
   public boolean openInteractionMenu(Player player) {
      java.util.List<String> options = new java.util.ArrayList<>();
      options.add(CHEST_ACTION);
      for (String scene : this.creativeScenes()) {
         if (this.scenes().named(scene) != null) {
            options.add(CREATIVE_SCENE + scene);
         }
      }

      openInventoryGui(player, this, options.toArray(String[]::new), null, true);
      return true;
   }

   /// CLIENT: her scene from the tamed menu goes the way a creative test does (she catches him on the spot).
   @Override
   public boolean creativeAction(String action, Player player) {
      if (this.isTamed() && action.startsWith(CREATIVE_SCENE) && this.creativeScenes().contains(action.substring(CREATIVE_SCENE.length()))) {
         this.changeDataParameterFromClient("creativeScene", action.substring(CREATIVE_SCENE.length()));
         return true;
      }

      return super.creativeAction(action, player);
   }

   /// SERVER: she has him: him held in front of her, her scene started.
   void catchPlayer(ServerPlayer player, String scene) {
      WildCatch.release(player, this);
      this.hornyTimer = 0.0F;
      this.lastPartner = player.getUUID();
      this.setInteractionPlayerUUID(player.getUUID());
      this.entityDataManager.set(IS_ANCHORED, true);
      this.setTargetPosition(this.getFrontOffsetVector());
      this.setYawRotation(player.getYRot() - 180.0F);
      this.pathNavigator.stop();
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), player);
      this.scenes().start(this.scenes().pick(scene));   // or a community pack variant
      Vec3 vec = this.getVectorTowardPlayer(0.2);
      player.teleportTo(vec.x, vec.y, vec.z);
   }

   /// Wild while untamed and masterless (a tamed bee has her own menu).
   @Override
   public boolean wildGirl() {
      return !this.entityDataManager.get(TAMED) && !this.hasMaster();
   }

   @Override
   public java.util.List<String> creativeScenes() {
      return java.util.List.of("sex");
   }

   /// SERVER: a creative player testing her: caught on the spot.
   @Override
   public void startCreativeScene(ServerPlayer player, String name) {
      if (this.scenes().named(name) != null) {
         this.catchPlayer(player, name);
      }
   }

   /// CLIENT, from her tamed menu (the left buttons and the chest).
   @Override
   public void doAction(String action, UUID uuid) {
      Player player = PortFamilyFClient.clientLevel().getPlayerByUUID(uuid);
      switch (action) {
         case CHEST_ACTION -> {
            if (this.entityDataManager.get(HAS_CHEST)) {
               PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.BeeOpenChestPacket(this.getGirlId(), uuid));
            }
         }
         case "action.names.followme" -> {
            this.changeDataParameterFromClient("master", uuid.toString());
            if (player != null) {
               player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("bee.dialogue.exited"));
            }
         }
         case "action.names.stopfollowme" -> {
            this.goHome();
            if (player != null) {
               player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("bee.dialogue.sad"));
            }
         }
         case "action.names.gohome" -> {
            this.goHome();
            PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.getGirlId()));
         }
         case "action.names.setnewhome" -> {
            PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.SetNewHomePacket(this.getGirlId(), this.position()));
            if (player != null) {
               player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("bee.dialogue.home"));
            }
         }
         default -> {
         }
      }
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/bee/sex.json`.
   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   @Override
   protected void startChosenScene() {
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putBoolean("isTamed", (Boolean)this.entityDataManager.get(TAMED));
      nbt.putBoolean("hasChest", (Boolean)this.entityDataManager.get(HAS_CHEST));
      this.inventory.portSave(nbt, "inventory");
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      nbt.read("isTamed", Codec.BOOL).ifPresent(tamed -> this.entityDataManager.set(TAMED, tamed));
      this.entityDataManager.set(HAS_CHEST, nbt.getBooleanOr("hasChest", false));
      this.inventory.portLoad(nbt, "inventory");
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "movement":
            if (this.getCurrentAction() != Action.NULL) {
               this.createAnimation("animation.bee.null", true, event);
            } else {
               this.createAnimation("animation.bee." + (this.entityDataManager.get(HAS_CHEST) ? "idle_has_chest" : "idle"), true, event);
            }
            break;
         case "action":
            if (this.scenes().animate(event)) {
               break;
            }

            switch (this.getCurrentAction()) {
               case THROW_PEARL:
                  this.createAnimation("animation.bee.throw_pearl", true, event);
                  break;
               default:
            }
      }

      return PlayState.CONTINUE;
   }

   /// CLIENT: registers the controllers; her scene's markers are run by her scene file, the pearl throw stays here.
   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      GirlAnimationController.ISoundListener soundListener = sound -> {
         if (this.scenes().onMarker(sound.sound)) {
            return;
         }

         switch (sound.sound) {
            case "pearl":
               if (this.isLocalPlayerNearby() && this.getCurrentAction() == Action.THROW_PEARL) {
                  PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.getGirlId()));
               }
               break;
         }
      };
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

}
