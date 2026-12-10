package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamiliesEClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.api.IEllie;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.potion.HornyPotion;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.LootTableHandler;
import com.goonercraft.scene.SceneDefinition;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> The Ellie NPC (implements {@link IEllie}) — a tall girl with a
 * couch/bed sit-down state machine (sitdown/sitdownidle), a hug
 * (hug/hugselected/hugidle) dialogue phase and three scenes: cowgirl,
 * missionary (both on a bed) and the carried "Face fuck" (carry intro/slow/
 * fast/cum).
 * <p>
 * <b>Scene entry.</b> {@link #setDismounted()} (invoked by
 * {@link KoboldStatePacket.Handler#sendState} — see the packet) binds the
 * interaction player, faces her by {@code playerYaw - 180}, and starts
 * {@link Action#CARRY_INTRO} anchored. {@link #doAction(String, UUID)} is the
 * client-side scene chooser: it sets {@link Action#HUGSELECTED} and writes the
 * chosen scene into {@code GIRL_HAND_STATES} via
 * {@code changeDataParameterFromClient("animationFollowUp", ...)}; once the
 * hug dialogue finishes, the server-side {@link #startChosenScene()} dispatches on that value
 * ({@code "Missionary"} -&gt; {@link Action#MISSIONARY_START}, {@code "cowgirl"}
 * -&gt; {@link Action#COWGIRLSTART}) and positions the player.
 * <p>
 * <b>Bed flow.</b> After the scene, {@code handleSitUpTimer} walks her off the
 * bed to a random sit pose (see {@link #getRandomSitPose()}), anchors her and
 * enters {@link Action#SITDOWN}; {@code handleSitDownTimer} (110 ticks) leads
 * to {@link Action#SITDOWNIDLE} where {@link #handleSitIdle()} waits for a
 * nearby player. The horny potion route ({@link #handleHornyPotion()}) makes
 * her dash to the player and start the hug chain instead.
 * <p>
 * <b>Pitfalls.</b> {@link #setCurrentAction(Action)} refuses re-entry into
 * loop phases while the cum animation plays and arms the carry timer
 * ({@code carryIntroTimer} = 0) on {@link Action#CARRY_INTRO}. The sit-state timers are
 * obfuscated counters: {@code yFlag} (hugidle, 150), {@code sitDownTimer} (sitdown,
 * 109), {@code sitUpDelay} (sit-up, 79) and {@code zFlag} (dash, 16) — reset them all
 * in {@link #resetSitState()}. {@link #startChosenScene()} must only run after the hug
 * dialogue; {@code GIRL_HAND_STATES} carries the scene choice from the
 * client packet.
 */
public class EllieEntity extends AbstractGirlNpcEntity implements IEllie {
   int carryIntroTimer = -1;
   boolean reopenMenuPending = false;
   boolean firstSitDone = false;
   int sceneStartDelay = -1;
   /// Both sides: who right-clicked her while she sits on the bed for a normal scene (SITDOWNIDLE); his click starts
   /// it ([#handleSitIdle], [#handleSitTransition]), walking into her no longer does.
   UUID sitClicker;
   int yFlag = -1;
   int sitDownTimer = -1;
   int sitUpDelay = -1;
   boolean sitUpActive = false;
   Object[] sitPose;
   /// Ticks she has been walking to her sit pose (she gives up after 10 s).
   int sitWalkTicks;
   int zFlag = -1;
   /// SERVER: the horse of the `ellie_horse_sex` scene ([#startHorseScene]), its rider still on it, drawn by no client
   /// while the scene runs.
   UUID horsePartner;
   /// SERVER: who rode that horse into the scene (put back on it afterwards, [#tickHorsePartner]).
   UUID horseRider;
   /// SERVER: her horse scene was picked and she is on her way to a bed / waiting there for her rider.
   boolean horseRequested;
   /// Her easter-egg scene file name (`data/goonercraft/scenes/ellie/ellie_horse_sex.json`): offered on its own,
   /// instead of her usual menu, while the interacting player rides a saddled horse ([#processInteract]). Her model holds
   /// the pack's horse (bone `horse`), drawn only in this scene, in the coat of the horse her partner rides.
   public static final String HORSE_SCENE = "ellie_horse_sex";
   /// Blocks from her (sitting on her bed) within which her rider's right-click starts the horse scene: a horse can't
   /// get as close as a player on foot.
   static final double HORSE_REACH = 4.5;
   /// SERVER: ticks she has sat on her bed waiting for her rider, and how long she waits.
   int horseWaitTicks;
   static final int HORSE_WAIT = 20 * 60;
   /// SERVER: the rider who right-clicked her while she waits on her bed ([#waitingForRider]); his click starts it.
   UUID horseClicker;
   /// SERVER, her walk to the bed for the horse scene (Jenny's: the bed side she reaches by the shortest walk, a new
   /// path whenever she stops getting closer, the last stretch glided onto the spot): walking, the yaw she sits with
   /// there, her best distance so far, the tick she last got closer and the ticks she has walked.
   boolean horseWalking;
   float horseBedYaw;
   double horseBedBest = Double.MAX_VALUE;
   int horseBedProgress, horseBedTicks;
   static final double HORSE_BED_SPEED = 0.6;

   public EllieEntity(EntityType<? extends EllieEntity> type, Level world) {
      super(type, world);
      this.slashSwordRot = -85;
      this.stabSwordRot = -175;
      this.holdBowRot = -85;
      this.swordOffsetStab = new Vec3(-0.1, 0.05, 0.0);
   }

   public EllieEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.ELLIE.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return AbstractGirlNpcEntity.createAttributes();
   }

   @Override
   public void onArriveHome() {
      this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.arrivehome"));
      this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_HUH[0], 6.0F);
   }

   @Override
   public String getDisplayNameText() {
      return "Ellie";
   }

   @Override
   protected ResourceKey<LootTable> portLootTable() {
      return LootTableHandler.ELLIE_TABLE;
   }

   boolean isBedBlocked() {
      // level() instead of the old `world` field: this also runs while the entity is being constructed (eye height),
      // so unloaded positions count as air instead of loading their chunk.
      Level level = this.level();
      if (this.isLocallyRegistered() || level == null) {
         return false;
      }

      BlockPos pos = this.getPosition().offset(0, 2, 0);
      return level.isLoaded(pos) && !level.getBlockState(pos).isAir();
   }

   /// Old `getEyeHeight()` override (re-evaluated every tick, see [#portRefreshEyeHeight]).
   @Override
   public float portEyeHeight() {
      return this.isBedBlocked() ? 1.53F : 1.9F;
   }

   /// 1.12 asked `getEyeHeight()` every time; 26.3 caches the eye height in the dimensions, so refresh it on change.
   private void portRefreshEyeHeight() {
      if (this.portEyeHeight() != this.getEyeHeight()) {
         this.refreshDimensions();
      }
   }

   @Override
   public float getScaleFactor() {
      return 0.4F;
   }

   /**
    * SERVER: the dismount/scene-entry hook called by {@link KoboldStatePacket}
    * when the player's carry request is accepted. Binds the interaction
    * player, faces her toward him (player yaw - 180) and starts the
    * {@link Action#CARRY_INTRO} scene anchored; falls back to
    * {@link #resetSitState()} when no player is bound.
    */
   @Override
   public void setDismounted() {
      UUID uuid = this.getInteractionPlayerUUID();
      if (uuid == null) {
         this.resetSitState();
      } else {
         Player player = this.world.getPlayerByUUID(uuid);
         if (player == null) {
            this.resetSitState();
         } else {
            float yaw = player.getYRot() - 180.0F;
            this.setYawRotation(yaw);
            this.scenes().start("carry");
            this.setAnchored(true);
         }
      }
   }

   @Override
   public boolean shouldRenderNameTag() {
      return this.getCurrentAction() != Action.CARRY_INTRO;
   }

   /**
    * CLIENT: the interaction-menu gate. With the sex flag ({@code dressUp}, after
    * the horny potion's hug) offers cowgirl/missionary, free; otherwise opens the
    * dress-up strip menu when already nude, or, dressed, all her scenes: "Face fuck",
    * and cowgirl and missionary greyed out, since (as in 1.12) she only does those
    * when she is horny ({@link #needsHorny}).
    */
   public boolean canJoinPlayer(Player player, boolean dressUp) {
      this.hornyMenu = dressUp;
      if (dressUp) {
         this.openSceneMenu(player, this.scenes().bookable(player).stream()
            .filter(scene -> !"carry".equals(this.scenes().baseName(GirlScenes.name(scene))) && !HORSE_SCENE.equals(GirlScenes.name(scene))).toList(), false, true);
         return true;
      } else if ((Integer)this.entityDataManager.get(OUTFIT_INDEX) == 0) {
         openInventoryGui(player, this, new String[]{"action.names.dressup"}, true);
         return true;
      } else {
         this.openSceneMenu(player, this.scenes().bookable(player).stream().filter(scene -> !HORSE_SCENE.equals(GirlScenes.name(scene))).toList(), true);
         return true;
      }
   }

   @Override
   public void goHome() {
      super.goHome();
      this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.stopfollowme"));
      this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_SIGH[1], 6.0F);
   }

   /**
    * CLIENT: scene chooser. Delegates to the NPC defaults (follow/equipment/
    * home), then for the scene actions sets {@link Action#HUGSELECTED} and
    * writes the follow-up choice into {@code GIRL_HAND_STATES} via the
    * {@code animationFollowUp} data-parameter packet; {@code Face fuck}
    * instead triggers the carry sync through {@link #triggerActionSync(boolean, boolean, UUID)}.
    * {@link #startChosenScene()} reads the stored choice server-side.
    */
   @Override
   public void doAction(String action, UUID uuid) {
      super.doAction(action, uuid);
      SceneDefinition scene = this.scenes().byMenu(action);
      if (scene != null) {
         if ("carry".equals(this.scenes().baseName(GirlScenes.name(scene)))) {
            this.triggerActionSync(true, true, uuid);
            HandlePlayerMovement.setMovementLock(false);
         } else if (HORSE_SCENE.equals(GirlScenes.name(scene))) {
            // no hug (it pulls his view into her arms, off his horse): she goes straight to a bed ([#handleHorseRequest])
            this.changeDataParameterFromClient("animationFollowUp", HORSE_SCENE);
         } else {
            if (this.getInteractionPlayerUUID() == null) {   // picked from her plain menu, not after the potion's hug: he is her partner now
               this.setInteractionPlayerUUID(uuid);
            }

            this.setCurrentAction(Action.HUGSELECTED);
            this.changeDataParameterFromClient("animationFollowUp", GirlScenes.name(scene));
         }

         return;
      }

      switch (action) {
         case "action.names.dressup":
         case "action.names.strip":
            this.setCurrentAction(Action.STRIP);
            this.changeDataParameterFromClient("animationFollowUp", "");
      }
   }

   @Override
   protected void alignPlayerToGirl(ServerPlayer playerMP, boolean force) {
   }

   /**
    * Guards the state machine: refuses re-entry into loop phases while the
    * corresponding cum animation plays, arms the carry timer ({@code carryIntroTimer} = 0)
    * on {@link Action#CARRY_INTRO}, and records the sit-up delay ({@code sitUpDelay} =
    * 79) when {@link Action#HUGSELECTED} is set SERVER-side.
    */
   @Override
   public void setCurrentAction(Action action) {
      Action currentAction = this.getCurrentAction();
      if (action == Action.HUGSELECTED && !this.world.isClientSide()) {
         this.sitUpDelay = 79;
      }

      if (!this.scenes().blocks(action)) {
         if (action == Action.CARRY_INTRO) {
            this.carryIntroTimer = 0;
         }

         super.setCurrentAction(action);
      }
   }

   /**
    * CLIENT: per-tick scene UI hooks — reopens the sex menu when the
    * {@code reopenMenuPending} one-shot flag is set (hug dialogue done) and shows the horny
    * meter during the carry loop.
    */
   @Override
   public void onUpdate() {
      super.onUpdate();
      this.portRefreshEyeHeight();
      // 1.12: client-only override (@SideOnly); the extra logic only runs on the client.
      if (this.level().isClientSide()) {
         if (this.reopenMenuPending) {
            this.canJoinPlayer(PortEntityClient.localPlayer(), true);
            this.reopenMenuPending = false;
         }

         this.handleSitIdle();
         this.sayHorseWalk();
         this.showHornyMeter();
      }
   }

   void showHornyMeter() {
      if (!HornyMeterHud.isHornyMeterVisible()) {
         if (this.getCurrentAction() == Action.CARRY_SLOW) {
            HornyMeterHud.showHornyMeter();
         }
      }
   }

   /**
    * Ticks the carry-intro timer ({@code carryIntroTimer}, 110 ticks): when it expires,
    * repositions the interacting player in front of Ellie so the carry scene
    * can start.
    */
   void handleSitTimer() {
      if (this.carryIntroTimer != -1) {
         if (++this.carryIntroTimer >= 110) {
            this.carryIntroTimer = -1;
            if (this.getCurrentAction() == Action.CARRY_INTRO) {
               UUID uuid = this.getInteractionPlayerUUID();
               if (uuid != null) {
                  Player player = this.world.getPlayerByUUID(uuid);
                  if (player != null) {
                     float yaw = this.getYawRotation();
                     Vec3 pos = this.getTargetPosition().add(VectorMath.rotateByYaw(new Vec3(0.0, 2.5625F - player.getEyeHeight(), -0.3125), 180.0F + yaw));
                     player.teleportTo(pos.x, pos.y, pos.z);
                  }
               }
            }
         }
      }
   }

   void handleSitIdle() {
      if (HORSE_SCENE.equals(this.entityDataManager.get(GIRL_HAND_STATES))) {
         return;   // her horse scene starts on her rider's right-click ([#processInteract]), not on walking up
      }

      if (this.getCurrentAction() == Action.SITDOWNIDLE) {
         Player player = this.sitClicker == null ? null : this.world.getPlayerByUUID(this.sitClicker);
         if (player != null) {
            if (this.getDistance(player) <= 6.0F) {
               if (PortEntityClient.isLocalPlayer(player.getUUID())) {
                  SceneFadeOverlay.enableInteraction();
               }
            }
         }
      }
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      this.setFirstSit();
      this.handleHorseRequest();
      this.tickHorseBedWalk();
      this.tickHorsePartner();
      this.handleHornyPotion();
      this.handleSitUpFinish();
      this.handleSitUpTimer();
      this.handleSitDownTimer();
      this.handleHugTimer();
      this.handleSitTransition();
      this.handleStandTimer();
   }

   void setFirstSit() {
      if (!this.firstSitDone) {
         this.firstSitDone = true;
         this.noPhysics = false;
         this.setNoGravity(false);
      }
   }

   /**
    * SERVER: the scene dispatcher — reads the scene choice the client stored
    * in {@code GIRL_HAND_STATES} (the {@code animationFollowUp} packet) and
    * starts {@link Action#MISSIONARY_START} or {@link Action#COWGIRLSTART},
    * stripping her and locking the interacting player into position.
    */
   @Override
   protected void startChosenScene() {
      String handState = (String)this.entityDataManager.get(GIRL_HAND_STATES);
      String base = this.scenes().baseName(handState);   // a community pack scene sets up like its base scene
      if (HORSE_SCENE.equals(handState)) {
         this.startHorseScene();
         return;
      }

      if ("missionary".equals(base)) {
         this.entityDataManager.set(OUTFIT_INDEX, 0);
         this.scenes().start(handState);
         UUID uuid = this.getInteractionPlayerUUID();
         if (uuid == null) {
            return;
         }

         Player player = this.world.getPlayerByUUID(uuid);
         if (player == null) {
            this.resetCameraAndPhysics();
            return;
         }

         player.setNoGravity(true);
         player.noPhysics = true;
         Vec3 pos = this.getTargetPosition();
         player.setYRot(this.getYawRotation());
         Vec3 offset = VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 0.1), player.getYRot());
         pos = pos.add(offset);
         player.teleportTo(pos.x, pos.y, pos.z);
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
      }

      if ("cowgirl".equals(base)) {
         this.entityDataManager.set(OUTFIT_INDEX, 0);
         this.scenes().start(handState);
         UUID uuid = this.getInteractionPlayerUUID();
         if (uuid == null) {
            return;
         }

         Player player = this.world.getPlayerByUUID(uuid);
         if (player == null) {
            this.resetCameraAndPhysics();
            return;
         }

         player.setNoGravity(true);
         player.noPhysics = true;
         Vec3 pos = this.getTargetPosition();
         player.setYRot(this.getYawRotation() + 180.0F);
         Vec3 offset = VectorMath.rotateByYaw(new Vec3(0.0, 1.0 - player.getEyeHeight(), -1.8125), player.getYRot());
         pos = pos.add(offset);
         player.teleportTo(pos.x, pos.y, pos.z);
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
      }
   }

   /// SERVER, `ellie_horse_sex`: her missionary on the bed, but her rider stays on his horse. That horse is frozen and
   /// every client skips drawing it ([com.goonercraft.client.renderer.SceneHorse]); her model's own horse plays the scene
   /// instead, in its coat, with the rider on its back. Off his horse by now: she keeps waiting.
   void startHorseScene() {
      UUID uuid = this.getInteractionPlayerUUID();
      Player player = uuid == null ? null : this.world.getPlayerByUUID(uuid);
      if (!(player instanceof ServerPlayer rider) || !ridingSaddledHorse(rider)) {
         this.setInteractionPlayerUUID(null);
         return;
      }

      this.horseRequested = false;
      this.entityDataManager.set(GIRL_HAND_STATES, "");
      this.entityDataManager.set(OUTFIT_INDEX, 0);
      this.scenes().start(HORSE_SCENE);
      // It stays where he rode up (his client moves the horse he sits on) and still, his controls being held. No NoAI: that
      // flag is saved with the horse and stayed on when the game closed mid-scene.
      AbstractHorse horse = (AbstractHorse)rider.getVehicle();
      this.horsePartner = horse.getUUID();
      this.horseRider = rider.getUUID();
      horse.setDeltaMovement(Vec3.ZERO);
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), rider);   // his view: SceneCamera
   }

   /// SERVER: once her horse scene is over, however it ended (its last step, or he left it), her rider sits on his horse
   /// again (the scene's reset puts him on his feet).
   void tickHorsePartner() {
      if (this.horsePartner == null || this.isHorseScene() && this.getInteractionPlayerUUID() != null) {
         return;
      }

      if (this.level() instanceof net.minecraft.server.level.ServerLevel serverLevel
         && serverLevel.getEntity(this.horsePartner) instanceof AbstractHorse horse) {
         Player rider = this.horseRider == null ? null : this.world.getPlayerByUUID(this.horseRider);
         if (rider != null && rider.getVehicle() != horse && rider.distanceTo(horse) < 8.0F) {
            rider.startRiding(horse);
         }
      }

      this.horsePartner = null;
      this.horseRider = null;
   }

   /// Whether her horse scene is playing (both sides: from her synced scene and step).
   public boolean isHorseScene() {
      return isHorseScene(this.runningScene());
   }

   /// Whether `scene` is Ellie's horse scene (its finish is the horse's: no load of her partner's, more of it).
   public static boolean isHorseScene(SceneDefinition scene) {
      return scene != null && "ellie".equals(scene.girl) && HORSE_SCENE.equals(GirlScenes.name(scene));
   }

   void handleStandTimer() {
      if (--this.sceneStartDelay == 0) {
         this.startChosenScene();
      }
   }

   void handleSitTransition() {
      if (this.horseRequested) {
         this.handleHorseWait();
         return;
      }

      if (this.getCurrentAction() == Action.SITDOWNIDLE && this.sceneStartDelay < 0) {
         Player player = this.sitClicker == null ? null : this.world.getPlayerByUUID(this.sitClicker);
         if (player != null) {
            this.sitClicker = null;
            if (this.getDistance(player) <= 6.0F) {
               this.sceneStartDelay = 20;
               this.setInteractionPlayerUUID(player.getUUID());
            }
         }
      }
   }

   /// Her way to the bed for her rider is a walk into a scene (others can't book her, she talks, [#WALKING_TO_SCENE]).
   @Override
   public boolean portWalkingToScene() {
      return this.horseRequested;
   }

   /// CLIENT: whether she was seen leading the way to the bed for her horse scene (her line is said once as it starts).
   boolean horseWalkSeen;

   /// CLIENT: "follow me, darling" as she sets off for the bed with her rider (her chat is let through from then on).
   void sayHorseWalk() {
      boolean walking = this.entityDataManager.get(WALKING_TO_SCENE) && HORSE_SCENE.equals(this.entityDataManager.get(GIRL_HAND_STATES));
      if (walking && !this.horseWalkSeen && this.isLocalPlayerNearby()) {
         this.sendChatMessage(PortFamiliesEClient.format("ellie.dialogue.followmedarling"));
         this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_GIGGLE[3], 6.0F);
      }

      this.horseWalkSeen = walking;
   }

   /// SERVER: her horse scene was picked ([#doAction]): she leads the way to a bed as before her other bed scenes (the
   /// sit-up walk, [#handleSitUpTimer]; no bed near: she says so and the request is dropped, [#resetSitState]).
   void handleHorseRequest() {
      if (this.horseRequested || !HORSE_SCENE.equals(this.entityDataManager.get(GIRL_HAND_STATES))
         || this.getCurrentAction() != Action.NULL || this.sitUpActive || this.getInteractionPlayerUUID() != null) {
         return;
      }

      this.horseRequested = true;
      if (!this.goToHorseBed()) {
         this.sendGirlChatMessage("no bed in sight...");
         this.world.playSound(null, this.getPosition(), SoundHandler.GIRLS_ELLIE_SIGH[0], SoundSource.NEUTRAL, 6.0F, 1.0F);
         this.resetSitState();
      }
   }

   /// Where she sits on a bed's edge, from the bed block's corner (1.12's sit poses): the spot, the block beside the
   /// bed that must be free, the block the other way that must be bed; and the yaw she sits with.
   static final Vec3[][] SIT_SIDES = {
      {new Vec3(0.5, 0.0, -0.18), new Vec3(0.0, 0.0, -1.0), new Vec3(0.0, 0.0, 1.0)},
      {new Vec3(0.5, 0.0, 1.18), new Vec3(0.0, 0.0, 1.0), new Vec3(0.0, 0.0, -1.0)},
      {new Vec3(-0.18, 0.0, 0.5), new Vec3(-1.0, 0.0, 0.0), new Vec3(1.0, 0.0, 0.0)},
      {new Vec3(1.18, 0.0, 0.5), new Vec3(1.0, 0.0, 0.0), new Vec3(-1.0, 0.0, 0.0)}
   };
   static final int[] SIT_YAWS = {0, 180, -90, 90};

   /// SERVER, horse scene: she sets off for the nearest bed she can sit on (a blocked one is passed over for the next),
   /// on its side she reaches by the shortest walk. False: no bed near.
   boolean goToHorseBed() {
      BlockPos origin = this.blockPosition();
      List<BlockPos> beds = new java.util.ArrayList<>();
      for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-22, -3, -22), origin.offset(22, 3, 22))) {
         if (this.world.getBlockState(pos).getBlock() instanceof BedBlock) {
            beds.add(pos.immutable());
         }
      }

      beds.sort(java.util.Comparator.comparingDouble(pos -> pos.distSqr(origin)));
      for (BlockPos bed : beds) {
         Vec3 corner = new Vec3(bed.getX(), bed.getY(), bed.getZ());
         int side = this.horseBedSide(corner);
         if (side < 0) {
            continue;
         }

         Vec3 spot = corner.add(SIT_SIDES[side][0]);
         this.entityDataManager.set(IS_ANCHORED, false);
         this.setCurrentAction(Action.NULL);
         this.noPhysics = false;
         this.setNoGravity(false);
         this.setTargetPosition(spot);
         this.horseBedYaw = SIT_YAWS[side];
         this.horseBedBest = Double.MAX_VALUE;
         this.horseBedProgress = 0;
         this.horseBedTicks = 0;
         this.getNavigator().stop();
         this.getNavigator().moveTo(spot.x, spot.y, spot.z, HORSE_BED_SPEED);
         this.horseWalking = true;
         return true;
      }

      return false;
   }

   /// The side of this bed she sits on: a free one beside the bed, reached by the shortest walk (else the nearest: she
   /// glides the rest), one with headroom before one without; -1 when every side is blocked.
   int horseBedSide(Vec3 corner) {
      int best = -1;
      double bestCost = Double.MAX_VALUE;
      for (int i = 0; i < SIT_SIDES.length; i++) {
         Vec3 free = corner.add(SIT_SIDES[i][1]);
         Vec3 head = corner.add(SIT_SIDES[i][2]);
         BlockPos feet = BlockPos.containing(free.x, free.y, free.z);
         if (!this.world.getBlockState(feet).getCollisionShape(this.world, feet).isEmpty()
            || !(this.world.getBlockState(BlockPos.containing(head.x, head.y, head.z)).getBlock() instanceof BedBlock)) {
            continue;
         }

         Vec3 spot = corner.add(SIT_SIDES[i][0]);
         net.minecraft.world.level.pathfinder.Path path = this.getNavigation().createPath(feet, 1);
         double cost = path != null && path.canReach() ? path.getNodeCount() : 1000.0 + this.position().distanceTo(spot);
         if (!this.world.getBlockState(feet.above()).getCollisionShape(this.world, feet.above()).isEmpty()) {
            cost += 500.0;   // no headroom there: only if no other side will do
         }

         if (cost < bestCost) {
            bestCost = cost;
            best = i;
         }
      }

      return best;
   }

   /// SERVER: her walk to the bed (Jenny's): a new path whenever she stops getting closer; once close (or stuck near
   /// it, or after 15 s) she glides onto the spot through the bed's edge, turning to sit; there she sits down
   /// ([Action#SITDOWN], then [Action#SITDOWNIDLE]) and waits for her rider's right-click ([#handleHorseWait]).
   void tickHorseBedWalk() {
      if (!this.horseWalking) {
         return;
      }

      Vec3 spot = this.getTargetPosition();
      double dist = this.position().distanceTo(spot);
      this.horseBedTicks++;
      if (dist < this.horseBedBest - 0.05) {
         this.horseBedBest = dist;
         this.horseBedProgress = this.horseBedTicks;
      }

      boolean stuck = this.horseBedTicks - this.horseBedProgress > 20;
      boolean close = dist < 1.6 || stuck && dist < 4.0 || this.horseBedTicks > 300;
      if (dist > 0.08 && !close) {
         if (stuck || this.getNavigator().isDone()) {   // stopped getting closer: plan the way again
            this.getNavigator().moveTo(spot.x, spot.y, spot.z, HORSE_BED_SPEED);
            this.horseBedProgress = this.horseBedTicks;
         }
      } else if (dist > 0.08) {
         this.getNavigator().stop();
         this.noPhysics = true;   // through the bed's edge, and no gravity, or she sinks through the floor
         this.setNoGravity(true);
         this.setDeltaMovement(Vec3.ZERO);
         double move = Math.min(dist, this.horseBedTicks > 300 ? dist : 0.15);
         Vec3 next = this.position().add(spot.subtract(this.position()).scale(move / dist));
         this.setPos(next.x, next.y, next.z);
         float yaw = net.minecraft.util.Mth.approachDegrees(this.getYRot(), this.horseBedYaw, 18.0F);
         this.setYRot(yaw);
         this.setYBodyRot(yaw);
         this.setYHeadRot(yaw);
      } else {
         this.horseWalking = false;
         this.setPos(spot.x, spot.y, spot.z);
         this.setYawRotation(this.horseBedYaw);
         this.entityDataManager.set(IS_ANCHORED, true);
         this.noPhysics = true;
         this.setNoGravity(true);
         this.setDeltaMovement(Vec3.ZERO);
         this.setCurrentAction(Action.SITDOWN);
         this.sitDownTimer = 109;
         this.horseWaitTicks = 0;
      }
   }

   /// Both sides: sitting on her bed for the horse scene, nobody's yet: only her rider's right-click starts it.
   public boolean waitingForRider() {
      return HORSE_SCENE.equals(this.entityDataManager.get(GIRL_HAND_STATES)) && this.getCurrentAction() == Action.SITDOWNIDLE
         && this.getInteractionPlayerUUID() == null;
   }

   @Override
   public boolean portAwaitingPartner() {
      return this.waitingForRider();
   }

   /// SERVER, horse scene: sitting on her bed she waits (as Jenny on hers) until a rider on a saddled horse
   /// right-clicks her ([#processInteract]). Nobody within a minute: she gets up and is
   /// free again.
   void handleHorseWait() {
      Player clicker = this.horseClicker == null ? null : this.world.getPlayerByUUID(this.horseClicker);
      this.horseClicker = null;
      if (!this.waitingForRider() || this.sceneStartDelay >= 0) {
         return;
      }

      if (clicker != null && ridingSaddledHorse(clicker) && clicker.distanceTo(this) <= HORSE_REACH) {
         this.horseWaitTicks = 0;
         this.sceneStartDelay = 20;
         this.setInteractionPlayerUUID(clicker.getUUID());
         return;
      }

      if (++this.horseWaitTicks > HORSE_WAIT) {
         for (Player player : this.world.players()) {
            if (player.distanceTo(this) < 16.0F) {
               player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.bed.gave_up", this.getName()));
            }
         }

         this.horseWaitTicks = 0;
         this.resetSitState();
      }
   }

   void handleHugTimer() {
      if (--this.yFlag == 0) {
         this.setCurrentAction(Action.HUGIDLE);
      }
   }

   void handleSitDownTimer() {
      if (--this.sitDownTimer == 0) {
         this.setCurrentAction(Action.SITDOWNIDLE);
      }
   }

   /**
    * SERVER: the sit-up state machine. When the sit-up delay ({@code sitUpDelay}, 79
    * ticks) expires or the {@code sitUpActive} one-shot is armed, un-anchors Ellie,
    * walks her to a random bed sit pose ({@link #getRandomSitPose()}), then
    * anchors her and starts {@link Action#SITDOWN} (110 ticks via
    * {@code sitDownTimer}) which flows into {@link Action#SITDOWNIDLE}.
    */
   void handleSitUpTimer() {
      if (--this.sitUpDelay == 0 || this.sitUpActive) {
         this.sitUpActive = true;
         this.entityDataManager.set(IS_ANCHORED, false);
         this.setCurrentAction(Action.NULL);
         this.noPhysics = false;
         this.setNoGravity(false);
         if (this.sitPose == null) {
            this.sitPose = this.getRandomSitPose();
         }

         if (this.sitPose == null) {
            this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "No bed in sight, honey...", "Not on the cold ground, dear. Find me a bed.", "A bed, honey. Mommy doesn't do floors~"));
            this.world.playSound(null, this.getPosition(), SoundHandler.GIRLS_ELLIE_SIGH[0], SoundSource.NEUTRAL, 6.0F, 1.0F);
            this.resetGirlState();
            this.resetSitState();
         } else {
            Player player = this.interactionPlayer();
            if (player != null) {
               player.setNoGravity(false);
               player.noPhysics = false;
            }

            Vec3 sitPos = (Vec3)this.sitPose[0];
            int yaw = (Integer)this.sitPose[1];
            double distance = sitPos.distanceTo(this.getPositionVector());
            // her path can end short of the spot beside the bed (it sits against the bed's edge): close enough once
            // the path is done within 2 blocks (sitting snaps her there), else she would ask for the same path forever
            boolean arrived = distance <= 1.0 || distance <= 2.0 && this.getNavigation().isDone() && this.sitWalkTicks > 10;
            if (!arrived && ++this.sitWalkTicks > 200) {   // 10 s and still not there: give up like with no bed at all
               this.sitWalkTicks = 0;
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "No bed in sight, honey...", "Not on the cold ground, dear. Find me a bed.", "A bed, honey. Mommy doesn't do floors~"));
               this.resetGirlState();
               this.resetSitState();
               return;
            }

            if (!arrived) {
               this.getNavigator().moveTo(sitPos.x, sitPos.y, sitPos.z, 0.35F);
               this.tickPathVelocity();
            } else {
               this.sitWalkTicks = 0;
               this.setTargetPosition(sitPos);
               this.setYawRotation(yaw);
               this.setCurrentAction(Action.SITDOWN);
               this.entityDataManager.set(IS_ANCHORED, true);
               this.sitDownTimer = 109;
               this.noPhysics = true;
               this.setNoGravity(true);
               this.sitUpActive = false;
               this.sitPose = null;
            }
         }
      }
   }

   @Override
   public void reinitTasks() {
      super.reinitTasks();
      this.yFlag = -1;
   }

   /**
    * SERVER: scans the beds around Ellie (expanding radius) and picks the
    * nearest bed side with free space to sit on. Returns a
    * {@code {position, yaw}} pair or null when no usable bed exists within
    * range.
    */
   Object[] getRandomSitPose() {
      int bestIndex = -1;
      int attempts = 0;
      Vec3[][] offsets = new Vec3[][]{
         {new Vec3(0.5, 0.0, -0.18), new Vec3(0.0, 0.0, -1.0), new Vec3(0.0, 0.0, 1.0)},
         {new Vec3(0.5, 0.0, 1.18), new Vec3(0.0, 0.0, 1.0), new Vec3(0.0, 0.0, -1.0)},
         {new Vec3(-0.18, 0.0, 0.5), new Vec3(-1.0, 0.0, 0.0), new Vec3(1.0, 0.0, 0.0)},
         {new Vec3(1.18, 0.0, 0.5), new Vec3(1.0, 0.0, 0.0), new Vec3(-1.0, 0.0, 0.0)}
      };
      int[] yaws = new int[]{0, 180, -90, 90};

      Vec3 bedVec;
      do {
         BlockPos bedPos = this.findNearestBed(this.getPosition(), ++attempts);
         if (bedPos == null) {
            return null;
         }

         bedVec = new Vec3(bedPos.getX(), bedPos.getY(), bedPos.getZ());

         for (int i = 0; i < offsets.length; i++) {
            Vec3 offsetVec = bedVec.add(offsets[i][1]);
            BlockState state = this.world.getBlockState(BlockPos.containing(offsetVec.x, offsetVec.y, offsetVec.z));
            Vec3 headVec = bedVec.add(offsets[i][2]);
            Block headBlock = this.world.getBlockState(BlockPos.containing(headVec.x, headVec.y, headVec.z)).getBlock();
            // 1.12 Blocks.AIR / Blocks.BED: any air block / any bed.
            if (state.isAir() && headBlock instanceof BedBlock) {
               if (bestIndex == -1) {
                  bestIndex = i;
               } else {
                  double bestDist = this.getPosition()
                     .distToLowCornerSqr(
                        bedVec.add(offsets[bestIndex][0]).x,
                        bedVec.add(offsets[bestIndex][0]).y,
                        bedVec.add(offsets[bestIndex][0]).z
                     );
                  double dist = this.getPosition()
                     .distToLowCornerSqr(
                        bedVec.add(offsets[i][0]).x,
                        bedVec.add(offsets[i][0]).y,
                        bedVec.add(offsets[i][0]).z
                     );
                  if (dist < bestDist) {
                     bestIndex = i;
                  }
               }
            }
         }
      } while (bestIndex == -1);

      Vec3 sitOffset = bedVec.add(offsets[bestIndex][0]);
      return new Object[]{sitOffset, yaws[bestIndex]};
   }

   /**
    * SERVER: the horny-potion route — when Ellie is dosed she locks onto the
    * nearest player, anchors herself, starts the dash ({@link Action#DASH},
    * {@code zFlag} = 16) and removes her wander/watch AI so nothing
    * interrupts the approach.
    */
   void handleHornyPotion() {
      if (this.getActivePotionEffect(HornyPotion.HORNY_POTION) != null) {
         Player player = this.world.getNearestPlayer(this, 10.0);
         if (player != null) {
            this.removeEffect(HornyPotion.HORNY_POTION);
            this.setInteractionPlayerUUID(player.getUUID());
            float yaw = (float)(Math.atan2(this.getZ() - player.getZ(), this.getX() - player.getX()) * (180.0 / Math.PI));
            this.setYawRotation(yaw);
            this.setTargetPosition(this.getPositionVector());
            this.entityDataManager.set(IS_ANCHORED, true);
            this.setCurrentAction(Action.DASH);
            this.zFlag = 16;
            this.setNoGravity(true);
            this.noPhysics = true;
            PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
            this.tasks.removeTask(this.wanderGoal);
            this.tasks.removeTask(this.watchClosestGirlGoal);
         }
      }
   }

   /**
    * SERVER: completes the dash ({@code zFlag} countdown, 16 ticks) by
    * anchoring Ellie in front of the interacting player and starting the hug
    * ({@link Action#HUG}, {@code yFlag} = 150).
    */
   void handleSitUpFinish() {
      if (--this.zFlag == 0) {
         UUID uuid = this.getInteractionPlayerUUID();
         if (uuid == null) {
            this.resetSitState();
         } else {
            Player player = this.world.getPlayerByUUID(uuid);
            if (player == null) {
               this.resetSitState();
            } else {
               player.setNoGravity(true);
               player.noPhysics = true;
               Vec3 backVec = VectorMath.rotateByYaw(new Vec3(0.0, 0.0, -0.5), player.getYRot());
               Vec3 sitPos = backVec.add(player.position());
               this.setTargetPosition(sitPos);
               this.setYawRotation(player.getYRot());
               this.setCurrentAction(Action.HUG);
               this.yFlag = 150;
            }
         }
      }
   }

   /**
    * SERVER: full sit-state teardown — un-anchors, resets the action to
    * {@link Action#NULL}, unbinds the interaction player and re-enables
    * physics. Resets every sit timer ({@code sitUpActive}, {@code yFlag}, {@code zFlag},
    * {@code sitUpDelay}, {@code sitPose}).
    */
   void resetSitState() {
      if (this.horseRequested) {   // no bed for the horse scene: the request is dropped, he stays on his horse
         this.horseRequested = false;
         this.entityDataManager.set(GIRL_HAND_STATES, "");
      }

      this.horseWalking = false;
      this.horseClicker = null;

      this.sitWalkTicks = 0;
      this.entityDataManager.set(IS_ANCHORED, false);
      this.setCurrentAction(Action.NULL);
      this.setInteractionPlayerUUID(null);
      this.noPhysics = false;
      this.setNoGravity(false);
      this.sitUpActive = false;
      this.yFlag = -1;
      this.zFlag = -1;
      this.sitUpDelay = -1;
      this.sitPose = null;
   }

   /**
    * CLIENT: interaction gate — refuses interaction while Ellie is already in
    * a scene (bound to a player or the caller is in one), otherwise opens
    * {@link #canJoinPlayer(EntityPlayer, boolean)}; riding a saddled horse
    * instead offers only the horse scene ({@link #HORSE_SCENE}).
    */
   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (this.waitingForRider()) {   // on her bed for the horse scene: a rider's right-click starts it ([#handleHorseWait])
         if (ridingSaddledHorse(player) && player.distanceTo(this) <= HORSE_REACH) {
            if (this.world.isClientSide()) {
               SceneFadeOverlay.enableInteraction();
            } else {
               this.horseClicker = player.getUUID();
            }
         }

         return true;
      }

      if (this.getCurrentAction() == Action.SITDOWNIDLE && !HORSE_SCENE.equals(this.entityDataManager.get(GIRL_HAND_STATES))) {
         if (hand == InteractionHand.MAIN_HAND && player.distanceTo(this) <= 6.0F) {
            this.sitClicker = player.getUUID();   // sitting on the bed waiting: his right-click starts it
         }

         return true;
      }

      if (getActiveSceneInfo(player) != null) {
         return false;
      }

      if (this.getInteractionPlayerUUID() != null) {
         return false;
      }

      if (this.world.isClientSide()) {
         SceneDefinition horseScene = ridingSaddledHorse(player) ? this.scenes().named(HORSE_SCENE) : null;
         if (horseScene != null && this.scenes().allowed(horseScene, player)) {
            this.openSceneMenu(player, List.of(horseScene), false);
         } else {
            this.canJoinPlayer(player, false);
         }
      }

      return true;
   }

   /// Whether `player` is riding a saddled horse, donkey, mule or undead horse (not a llama or camel: her model's horse
   /// is drawn in the mount's own texture, and only these share the horse's texture layout).
   public static boolean ridingSaddledHorse(Player player) {
      return isHorse(player.getVehicle()) && ((AbstractHorse)player.getVehicle()).isSaddled();
   }

   public static boolean isHorse(net.minecraft.world.entity.Entity entity) {
      return entity instanceof net.minecraft.world.entity.animal.equine.Horse || entity instanceof net.minecraft.world.entity.animal.equine.Donkey
         || entity instanceof net.minecraft.world.entity.animal.equine.Mule || entity instanceof net.minecraft.world.entity.animal.equine.SkeletonHorse
         || entity instanceof net.minecraft.world.entity.animal.equine.ZombieHorse;
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/ellie/*.json` (carry, cowgirl, missionary).
   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   /// CLIENT: whether her open menu is the one after the horny potion's hug ([#canJoinPlayer]).
   boolean hornyMenu;

   /// CLIENT: whether menu action `action` waits for her to be horny: cowgirl and missionary, outside the menu after
   /// the horny potion's hug (shown greyed out, `GirlInventoryScreen.blocked`).
   public boolean needsHorny(String action) {
      SceneDefinition scene = this.scenes().byMenu(action);
      return !this.hornyMenu && scene != null && !"carry".equals(this.scenes().baseName(GirlScenes.name(scene)))
         && !HORSE_SCENE.equals(GirlScenes.name(scene));
   }

   void openSceneMenu(Player player, List<SceneDefinition> scenes, boolean dressUp) {
      this.openSceneMenu(player, scenes, dressUp, false);
   }

   /// CLIENT: a menu of these scenes, with their prices from her character file if any (none when `free`: horny, she
   /// asks for nothing).
   void openSceneMenu(Player player, List<SceneDefinition> scenes, boolean dressUp, boolean free) {
      String[] options = scenes.stream().map(scene -> scene.menu).toArray(String[]::new);
      ItemStack[] prices = scenes.stream().map(scene -> free ? null : this.scenes().service(scene).price()).map(price -> price == null ? ItemStack.EMPTY : price).toArray(ItemStack[]::new);
      if (java.util.Arrays.stream(prices).allMatch(ItemStack::isEmpty)) {
         openInventoryGui(player, this, options, dressUp);
      } else {
         openInventoryGui(player, this, options, prices, dressUp);
      }
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "eyes":
            if (this.getCurrentAction() == Action.NULL && this.getCurrentAction().autoBlink) {
               this.createAnimation("animation.ellie.eyes", true, event);
            } else {
               this.createAnimation("animation.ellie.null", true, event);
            }
            break;
         case "movement":
            if (this.getCurrentAction() != Action.NULL) {
               this.createAnimation("animation.ellie.null", true, event);
            } else {
               double moved = Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ());
               if (moved == 0.0) {
                  this.createAnimation(this.isBedBlocked() ? "animation.ellie.crouchidle" : "animation.ellie.idle", true, event);
               } else if (this.isBedBlocked()) {
                  this.createAnimation("animation.ellie.crouchwalk", true, event);
               } else {
                  switch (this.getWalkType()) {
                     case RUN:
                        this.createAnimation("animation.ellie.run", true, event);
                        return PlayState.CONTINUE;
                     case FAST_WALK:
                        this.createAnimation("animation.ellie.fastwalk", true, event);
                        return PlayState.CONTINUE;
                     case WALK:
                        this.createAnimation("animation.ellie.walk", true, event);
                  }
               }
            }
            break;
         case "action":
            if (this.scenes().animate(event)) {
               break;
            }

            switch (this.getCurrentAction()) {
               case NULL:
                  this.createAnimation("animation.ellie.null", true, event);
                  break;
               case STRIP:
                  this.createAnimation("animation.ellie.strip", false, event);
                  break;
               case DASH:
                  this.createAnimation("animation.ellie.dash", false, event);
                  break;
               case HUG:
                  this.createAnimation("animation.ellie.hug", false, event);
                  break;
               case HUGIDLE:
                  this.createAnimation("animation.ellie.hugidle", true, event);
                  break;
               case HUGSELECTED:
                  this.createAnimation("animation.ellie.hugselected", false, event);
                  break;
               case SITDOWN:
                  this.createAnimation("animation.ellie.sitdown", false, event);
                  break;
               case SITDOWNIDLE:
                  this.createAnimation("animation.ellie.sitdownidle", true, event);
                  break;
               case ATTACK:
                  this.createAnimation("animation.ellie.attack" + this.nextAttack, false, event);
                  break;
               case BOW:
                  this.createAnimation("animation.ellie.bowcharge", false, event);
                  break;
               case RIDE:
                  this.createAnimation("animation.ellie.ride", true, event);
                  break;
               case SIT:
                  this.createAnimation("animation.ellie.sit", true, event);
                  break;
               case THROW_PEARL:
                  this.createAnimation("animation.ellie.throwpearl", false, event);
                  break;
               case DOWNED:
                  this.createAnimation("animation.ellie.downed", true, event);
                  break;
            }
      }

      return PlayState.CONTINUE;
   }

   /**
    * CLIENT: registers the controllers plus the sound listener that advances
    * the hug dialogue, carry, cowgirl and missionary scenes. Key transitions:
    * {@code hugDone} reopens the scene menu, {@code stripDone} exits the
    * strip, {@code cowgirlStartDone}/{@code missionary_startDone} -&gt; slow
    * loops, jump on the fast-done keyframes keeps the fast loop,
    * {@code carry_slowDone} re-rolls the variant suffix, and
    * {@code missionary_cumDone}/{@code cowgirlcumDone}/{@code carry_cumDone}
    * -&gt; {@code resetCameraAndPhysics()}.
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
            case "becomeNude":
               if (this.isLocalPlayerNearby()) {
                  this.changeDataParameterFromClient("currentModel", this.entityDataManager.get(OUTFIT_INDEX) == 1 ? "0" : "1");
               }
               break;
            case "stripDone":
               this.setCurrentAction((Action)null);
               this.resetCameraAndPhysics();
               this.startChosenScene();
               break;
            case "hugMSG2":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.hugtext1"));
               this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_HMPH[3], 6.0F);
               break;
            case "hugMSG3":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.hugtext2"));
               this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_HUH[1], 1.0F);
               break;
            case "hugMSG4":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.mommyhorny"));
               this.playRandomSoundAtVolume(SoundHandler.GIRLS_ELLIE_MOMMYHORNY, 0.5F);
               break;
            case "hugMSG5":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.whattodo"));
               this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_HUH[1], 6.0F);
               break;
            case "hugDone":
               if (this.isControlledByLocalPlayer()) {
                  this.canJoinPlayer(PortEntityClient.localPlayer(), true);
               }
               break;
            case "hugselectedMSG1":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.iknow"));
               this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_HMPH[3], 6.0F);
               break;
            case "hugselectedMSG2":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.followbed"));
               this.playSoundAtVolume(SoundHandler.GIRLS_ELLIE_GIGGLE[3], 6.0F);
               if (this.isControlledByLocalPlayer()) {
                  HandlePlayerMovement.setMovementLock(true);
               }
               break;
            case "sitdownMSG1":
               this.playRandomSoundAtVolume(SoundHandler.GIRLS_ELLIE_COMETOMOMMY, 0.5F);
               if (this.isLocalPlayerNearby()) {
                  this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "ellie.dialogue.cometomommy"));
               }
               break;
            case "attackSound":
               this.playSound(SoundEvents.PLAYER_ATTACK_STRONG);
               break;
            case "attackDone":
               this.setCurrentAction(Action.NULL);
               if (++this.nextAttack == 3) {
                  this.nextAttack = 0;
               }
               break;
            case "pearl":
               PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.getGirlId()));
               break;
         }
      };
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

}
