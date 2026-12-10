package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamiliesDClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.api.IEllie;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SendGirlToSexPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.IBeddableSexGirl;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.util.SceneDebug;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Jenny NPC — the blond sword/bow girl with blowjob, boobjob, doggy and
 * paizuri scenes.
 * <p>
 * <b>Scene entry</b> (shared with Bia/Luna/Kobold): client
 * {@code doAction} sets {@code animationFollowUp} via
 * {@code ChangeDataParameterPacket} (GIRL_HAND_STATES) and sends
 * {@code KoboldStatePacket}; the server calls {@code setDismounted()}
 * ({@link #lerpingToTarget}), then {@link #updateAITasks()} lerps her to
 * {@code TARGET_POS} for ~40 ticks ({@code dismountLerpTicks} counter), anchors her
 * ({@code IS_ANCHORED}) and calls {@link #startChosenScene()} which dispatches on
 * GIRL_HAND_STATES.
 * <p>
 * <b>Payment gate:</b> without the horny potion effect
 * ({@link #yFlag}, server-side in {@link #onUpdate()}), the first scene
 * request goes through {@link Action#PAYMENT} — the girl demands emeralds
 * before starting. With the potion active, the scene starts directly.
 * <p>
 * <b>Scenes</b> are scene files ({@code data/goonercraft/scenes/jenny/*.json},
 * run by {@link GirlScenes}); her prices are in
 * {@code data/goonercraft/characters/jenny.json}. This class keeps what comes
 * before a scene (menu, payment, strip, walking to the bed and waiting for
 * the player) and a few camera moves ({@link #onSceneHook}).
 * Blowjob/boobjob play in place; doggy walks her to the nearest bed
 * ({@link IBeddableSexGirl#goToSexBed()}, {@link #zFlag} walk state) then
 * anchors and starts the doggy file's first step.
 * <p>
 * <b>Pitfall:</b> the dismount lerp at line ~157 MUST keep
 * {@code RotationHelper.lerpVec3d(pos, target, 40 - ac)} — the INT (step)
 * variant. The double variant flings the girl 40x and she vanishes (see
 * {@code RotationHelper} class doc). Also keep the {@link #waitingOnBed} snap-in logic
 * (binds the interaction player when the player is within half a block) —
 * it is what starts the standing doggy scene.
 */
public class JennyEntity extends AbstractGirlNpcEntity implements IEllie, IBeddableSexGirl {
   /** Set by {@code setDismounted()}: true while the scene-entry lerp runs (40 ticks). */
   public boolean zFlag = false;

   /** Set by {@code setDismounted()}: true while the scene-entry lerp runs. */
   public boolean lerpingToTarget = false;

   /** Snap-in state: true while waiting for the player to walk within 0.5 blocks (doggy). */
   public boolean waitingOnBed = false;
   /// SERVER: who right-clicked her while she waits on the bed ([#waitingOnBed]); that click starts the doggy scene.
   java.util.UUID bedClicker;

   /// Onto the bed and waiting there for his right-click (her doggy's `lie` and `wait`): not his scene yet.
   @Override
   public boolean preparing() {
      return this.getCurrentAction() == Action.STARTDOGGY || this.getCurrentAction() == Action.WAITDOGGY;
   }
   /// SERVER: ticks she has waited on the bed.
   int bedWaitTicks;

   /// SERVER: nobody came to the bed for a minute: she gets off it and is free again. It was her preparation, not a
   /// scene: the one she waited for was free all along and nothing is counted.
   void giveUpWaiting() {
      java.util.UUID partner = this.getInteractionPlayerUUID();
      this.waitingOnBed = false;
      this.bedWaitTicks = 0;
      this.endSceneOnServer();
      com.goonercraft.networking.ResetGirlPacket.Handler.resetGirl(this);
      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (player != null) {
         player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.bed.gave_up", this.getName()));
      }
   }

   /** SERVER-maintained flag: true while the player has the horny potion effect active. */
   // 1.12 created this key with BaseGirlEntity.class; synced keys must belong to their declaring class now.
   public static final EntityDataAccessor<Boolean> yFlag = SynchedEntityData.defineId(JennyEntity.class, EntityDataSerializers.BOOLEAN);

   /** Dismount-lerp tick counter (0..40). */
   int dismountLerpTicks = 0;

   /** Bed-walk tick counter. */
   int bedWalkTicks = 0;
   /** SERVER, walking to the bed: the yaw she faces it with there, her best distance to the spot so far and the tick
    *  she last got closer (re-path / glide when she stops getting closer). */
   float bedYaw;
   double bedBest = Double.MAX_VALUE;
   int bedProgress;
   /** Walking speed to the bed (1.12: 0.35, a dawdle). */
   static final double BED_SPEED = 0.6;

   boolean paizuriCameraPlaced = false;

   /** SERVER: the doggy scene file she walks to the bed for ("doggy" or a community pack scene based on it). */
   String bedScene = "doggy";

   public JennyEntity(EntityType<? extends JennyEntity> type, Level world) {
      super(type, world);
      this.setSize(0.49F, 1.95F);
      this.slashSwordRot = 140;
      this.stabSwordRot = 50;
      this.holdBowRot = 140;
      this.swordOffsetStab = new Vec3(0.0, -0.029999997854232782, -0.2);
   }

   public JennyEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.JENNY.get(), world);
   }

   public static JennyEntity createJenny(Level world) {
      JennyEntity jenny = new JennyEntity(world);
      jenny.isSpecialState = true;
      return jenny;
   }

   @Override
   public String getDisplayNameText() {
      return "Jenny";
   }

   @Override
   public float getScaleFactor() {
      return -0.2F;
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(yFlag, false);
   }

   @Override
   public void onArriveHome() {
      this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.newhome"));
      this.playSound(SoundHandler.GIRLS_JENNY_HAPPYOH[1]);
   }

   @Override
   public float portEyeHeight() {
      return 1.64F;
   }

   @Override
   protected SoundEvent getDeathSound() {
      return SoundHandler.randomSound(SoundHandler.GIRLS_JENNY_SIGH);
   }

   @Override
   protected SoundEvent getHurtSound(DamageSource source) {
      return null;
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      // waiting on the bed: the player who right-clicks her starts it (no more walking into her)
      Player player = this.bedClicker == null ? null : this.level().getPlayerByUUID(this.bedClicker);
      this.bedClicker = null;
      if (this.waitingOnBed && player == null && ++this.bedWaitTicks > DataSceneGirlEntity.WAIT_GIVE_UP) {
         this.giveUpWaiting();   // a minute on the bed and nobody came
         return;
      } else if (!this.waitingOnBed) {
         this.bedWaitTicks = 0;
      }

      if (this.waitingOnBed && player != null && player.position().distanceTo(this.getPositionVector()) < 6.0) {
         this.waitingOnBed = false;
         // the player who clicked (any player in her world: the Gender Fluid test bot is in no player list)
         ServerPlayer playerMP = player instanceof ServerPlayer serverPlayer ? serverPlayer : this.level().getServer().getPlayerList().getPlayer(player.getUUID());
         if (playerMP == null) {
            return;
         }

         this.entityDataManager.set(BaseGirlEntity.INTERACTION_PARTNER_UUID, playerMP.getUUID().toString());
         playerMP.teleportTo(this.getPositionVector().x, this.getPositionVector().y, this.getPositionVector().z);
         this.alignPlayerToGirl(playerMP, false);
         playerMP.moveRelative(0.0F, Vec3.ZERO);
         this.positionPlayerRelative(0.0, 0.0, 0.4, 0.0F, 60.0F);
         this.cameraOriginPos = null;
         Action start = this.scenes().nextAction(Action.WAITDOGGY);
         this.setCurrentAction(start != null ? start : Action.DOGGYSTART);
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), playerMP);
      }

      if (this.zFlag) {
         Vec3 spot = this.getTargetPosition();
         double dist = this.getPositionVector().distanceTo(spot);
         this.bedWalkTicks++;
         if (dist < this.bedBest - 0.05) {
            this.bedBest = dist;
            this.bedProgress = this.bedWalkTicks;
         }

         boolean stuck = this.bedWalkTicks - this.bedProgress > 20;
         boolean close = dist < 1.6 || stuck && dist < 4.0 || this.bedWalkTicks > 300;
         if (this.bedWalkTicks % 20 == 0) {
            SceneDebug.log(SceneDebug.SCENE_ENTRY, "Jenny bed walk t=%d dist=%.2f stuck=%s close=%s pos=%s spot=%s nav=%s", this.bedWalkTicks, dist, stuck, close,
               this.getPositionVector(), spot, this.getNavigator().isDone() ? "done" : "moving");
         }
         if (dist > 0.08 && !close) {
            if (stuck || this.getNavigator().isDone()) {   // stopped getting closer: plan the way again
               this.getNavigator().moveTo(spot.x, spot.y, spot.z, BED_SPEED);
               this.bedProgress = this.bedWalkTicks;
            }
         } else if (dist > 0.08) {
            // the last stretch (or she can't get closer): glide onto the spot through the bed's edge, turning to it
            this.getNavigator().stop();
            this.noPhysics = true;   // through the bed's edge - and no gravity, or she sinks through the floor
            this.setNoGravity(true);
            this.setDeltaMovement(Vec3.ZERO);
            Vec3 step = spot.subtract(this.getPositionVector());
            double move = Math.min(dist, this.bedWalkTicks > 300 ? dist : 0.15);
            Vec3 next = this.getPositionVector().add(step.scale(move / dist));
            this.setPos(next.x, next.y, next.z);
            float yaw = net.minecraft.util.Mth.approachDegrees(this.getYRot(), this.bedYaw, 18.0F);
            this.setYRot(yaw);
            this.setYBodyRot(yaw);
            this.setYHeadRot(yaw);
         } else {
            this.setPos(spot.x, spot.y, spot.z);
            this.setYawRotation(this.bedYaw);
            this.bedBest = Double.MAX_VALUE;
            this.zFlag = false;
            this.entityDataManager.set(BaseGirlEntity.IS_ANCHORED, true);
            this.bedWalkTicks = 0;
            this.noPhysics = true;
            this.setNoGravity(true);
            this.setDeltaMovement(0.0, 0.0, 0.0);
            this.scenes().start(this.bedScene);
         }
      }

      if (this.lerpingToTarget) {
         this.dismountLerpTicks++;
         // 1.12 compared the position with the data key itself (never equal); kept.
         if (!this.getPositionVector().equals(BaseGirlEntity.TARGET_POS) && this.dismountLerpTicks <= 40) {
            this.setYRot(this.getYawRotation());
            this.setTargetPosition(this.getFrontOffsetVector());
            this.setNoGravity(false);
            Vec3 pos = RotationHelper.lerpVec3d(this.getPositionVector(), this.getTargetPosition(), 40 - this.dismountLerpTicks);
            this.setPosition(pos.x, pos.y, pos.z);
         } else {
            this.lerpingToTarget = false;
            this.dismountLerpTicks = 0;
            Player lerpPlayer = this.level().getServer().getPlayerList().getPlayer(this.getInteractionPlayerUUID());
            if (lerpPlayer != null) {
               this.setYawRotation(lerpPlayer.getYRot() + 180.0F);
            }

            this.entityDataManager.set(BaseGirlEntity.IS_ANCHORED, true);
            this.getNavigator().stop();
            if (this.entityDataManager.get(yFlag) || this.playerOwned()) {   // (a player who is Jenny: no payment)
               this.startChosenScene();
               return;
            }

            this.setCurrentAction(Action.PAYMENT);
         }
      }
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (this.waitingOnBed && !this.level().isClientSide()) {
         // only the one she waits for (who paid) starts it: anyone else's click would have taken his scene
         if (player.getUUID().equals(this.getInteractionPlayerUUID())) {
            this.bedClicker = player.getUUID();
         }

         return true;
      }

      if (this.level().isClientSide() && this.busyFor(player)) {
         return true;   // walking to the bed for someone else, or waiting there for him
      }

      if (this.level().isClientSide() && this.getCurrentAction() != Action.NULL && player.getUUID().equals(this.getInteractionPlayerUUID())) {
         return true;   // her partner's click while she waits on the bed (the server starts the scene on it)
      }

      if (super.processInteract(player, hand)) {
         return true;
      }

      if (this.level().isClientSide() && !this.openInteractionMenu(player)) {
         this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.busy"));
      }

      return true;
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (!this.level().isClientSide()) {
         this.entityDataManager.set(yFlag, this.servesFree());
      }
   }

   /// Client only. Her scenes (scene files, prices from her character file) plus strip / dress up.
   @Override
   public boolean openInteractionMenu(Player player) {
      if (this.getInteractionPlayerUUID() == null
         && (!this.hasMaster() || this.entityDataManager.get(BaseGirlEntity.MASTER).equals(PortEntityClient.localPlayer().getUUID().toString()))
         )
       {
         boolean dressed = this.entityDataManager.get(BaseGirlEntity.OUTFIT_INDEX) == 1;
         List<SceneDefinition> scenes = this.scenes().bookable(player);
         List<String> options = new ArrayList<>(scenes.stream().map(scene -> scene.menu).toList());
         List<ItemStack> prices = new ArrayList<>(scenes.stream().map(scene -> this.scenes().service(scene).price()).map(price -> price == null ? ItemStack.EMPTY : price).toList());
         options.add(dressed ? "action.names.strip" : "action.names.dressup");
         prices.add(dressed ? new ItemStack(Items.GOLD_INGOT, 1) : ItemStack.EMPTY);
         if (this.entityDataManager.get(yFlag)) {
            BaseGirlEntity.openInventoryGui(player, this, options.toArray(String[]::new), true);
         } else {
            BaseGirlEntity.openInventoryGui(player, this, options.toArray(String[]::new), prices.toArray(ItemStack[]::new), true);
         }

         return true;
      } else {
         return false;
      }
   }

   @Override
   public void doAction(String action, UUID uuid) {
      super.doAction(action, uuid);
      SceneDefinition scene = this.scenes().byMenu(action);
      if (scene != null) {
         this.changeDataParameterFromClient("animationFollowUp", GirlScenes.name(scene));
         this.setOwner(true, uuid);
      } else if ("action.names.strip".equals(action)) {
         this.changeDataParameterFromClient("animationFollowUp", "strip");
         this.setOwner(true, uuid);
      } else if ("action.names.dressup".equals(action)) {
         this.setCurrentAction(Action.STRIP);
      }
   }

   protected void setOwner(boolean flag, UUID uuid) {
      super.triggerActionSync(flag, true, uuid);
      HandlePlayerMovement.setMovementLock(false);
   }

   @Override
   public boolean portAwaitingPartner() {
      return this.waitingOnBed;
   }

   @Override
   public boolean portWalkingToScene() {
      return this.zFlag;
   }

   /// The sides of a bed she can stand at for her bed scenes: where she stands (from the bed block's corner) and the
   /// block beside it that must be free, with the yaw she faces the bed with (1.12's four, the scenes are aligned to them).
   private static final int[] BED_YAWS = {0, 180, -90, 90};
   private static final Vec3[][] BED_SIDES = {
      {new Vec3(0.5, 0.0, -0.5), new Vec3(0.0, 0.0, -1.0)},
      {new Vec3(0.5, 0.0, 1.5), new Vec3(0.0, 0.0, 1.0)},
      {new Vec3(-0.5, 0.0, 0.5), new Vec3(-1.0, 0.0, 0.0)},
      {new Vec3(1.5, 0.0, 0.5), new Vec3(1.0, 0.0, 0.0)}
   };

   /// SERVER, a doggy service: she walks to a bed - the nearest one she can stand beside (a blocked bed no longer ends
   /// it: the next one is tried), on its side she reaches by the shortest walk.
   @Override
   public void goToSexBed() {
      String chosen = this.entityDataManager.get(BaseGirlEntity.GIRL_HAND_STATES);
      this.bedScene = "doggy".equals(this.scenes().baseName(chosen)) ? chosen : "doggy";
      List<BlockPos> beds = this.bedsNearby(22, 3);
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Jenny.goToSexBed chosen=%s bedScene=%s beds=%d", chosen, this.bedScene, beds.size());
      if (beds.isEmpty()) {
         this.playSound(SoundHandler.GIRLS_JENNY_HMPH[2]);
         this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "No bed around here? Find us one, stranger~", "No bed nearby. I'm not doing this in the grass~", "Where's the bed? Build one, hehe~"));
         return;
      }

      for (BlockPos bedPos : beds) {
         Vec3 bedVec = new Vec3(bedPos.getX(), bedPos.getY(), bedPos.getZ());
         int side = this.bedSide(bedVec);
         if (side < 0) {
            continue;
         }

         SceneDebug.log(SceneDebug.SCENE_ENTRY, "Jenny.goToSexBed: bed %s, side %d", bedPos, side);
         this.tasks.removeTask(this.wanderGoal);
         this.tasks.removeTask(this.watchClosestGirlGoal);
         Vec3 bedOffset = bedVec.add(BED_SIDES[side][0]);
         this.setAnchored(false);
         this.setYawRotation(BED_YAWS[side]);
         this.setTargetPosition(new Vec3(bedOffset.x, bedOffset.y, bedOffset.z));
         this.cameraYaw = this.getYawRotation();
         this.bedYaw = BED_YAWS[side];
         this.bedBest = Double.MAX_VALUE;
         this.bedProgress = 0;
         this.getNavigator().stop();
         this.getNavigator().moveTo(bedOffset.x, bedOffset.y, bedOffset.z, BED_SPEED);
         this.zFlag = true;
         this.bedWalkTicks = 0;
         return;
      }

      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Jenny.goToSexBed: every side of every bed nearby is blocked");
      this.playSound(SoundHandler.GIRLS_JENNY_HMPH[2]);
      this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "The bed's all boxed in! Clear me a side?~", "I can't reach the bed! Move that stuff~", "A blocked bed. Very romantic. Hehe~"));
   }

   /// The side of this bed she goes to: a free one, reached by the shortest walk (else the nearest - she glides the rest),
   /// one with headroom before one without; -1 when every side is blocked.
   private int bedSide(Vec3 bedVec) {
      int best = -1;
      double bestCost = Double.MAX_VALUE;
      for (int i = 0; i < BED_SIDES.length; i++) {
         Vec3 side = bedVec.add(BED_SIDES[i][1]);
         BlockPos feet = BlockPos.containing(side.x, side.y, side.z);
         if (!this.level().getBlockState(feet).getCollisionShape(this.level(), feet).isEmpty()) {
            continue;
         }

         Vec3 spot = bedVec.add(BED_SIDES[i][0]);
         net.minecraft.world.level.pathfinder.Path path = this.getNavigation().createPath(feet, 1);
         double cost = path != null && path.canReach() ? path.getNodeCount() : 1000.0 + this.getPositionVector().distanceTo(spot);
         if (!this.level().getBlockState(feet.above()).getCollisionShape(this.level(), feet.above()).isEmpty()) {
            cost += 500.0;   // no headroom there: only if no other side will do
         }

         if (cost < bestCost) {
            bestCost = cost;
            best = i;
         }
      }

      return best;
   }

   /// Every bed block within `radius` blocks across and `height` up and down, nearest first.
   private List<BlockPos> bedsNearby(int radius, int height) {
      List<BlockPos> beds = new ArrayList<>();
      BlockPos origin = this.blockPosition();
      for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -height, -radius), origin.offset(radius, height, radius))) {
         if (this.level().getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.BedBlock) {
            beds.add(pos.immutable());
         }
      }

      beds.sort(java.util.Comparator.comparingDouble(pos -> pos.distSqr(origin)));
      return beds;
   }

   @Override
   public void setCurrentAction(Action action) {
      if (this.scenes().blocks(action)) {
         return;
      }

      Action currentAction = this.getCurrentAction();
      super.setCurrentAction(action);
      if (currentAction == Action.STARTBLOWJOB || currentAction == Action.PAIZURI_START) {
         UUID uuid = this.getInteractionPlayerUUID();
         if (uuid != null) {
            Player player = this.level().getPlayerByUUID(uuid);
            if (player != null) {
               Vec3 offset = VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 0.2), this.getYawRotation() + 180.0F);
               PortFamiliesD.setPositionAndUpdate(player, player.getX() + offset.x, player.getY(), player.getZ() + offset.z);
            }
         }
      }
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/jenny/*.json`; the camera moves stay here.
   @Override
   protected Action getCumAction(Action action) {
      if (action == Action.SUCKBLOWJOB || action == Action.THRUSTBLOWJOB) {
         this.positionPlayerRelative(0.0, 0.0, 0.0, 0.0F, 70.0F);
      }

      return this.scenes().finishAction(action);
   }

   @Override
   protected Action getNextAction(Action action) {
      if (action == Action.PAIZURI_SLOW && this.paizuriCameraPlaced) {
         this.paizuriCameraPlaced = false;
         this.positionPlayerRelative(0.0, 0.0, 0.2F, 0.0F, 70.0F);
      }

      return this.scenes().shiftAction(action);
   }

   @Override
   public void setDismounted() {
      this.lerpingToTarget = true;
   }

   @Override
   public void reinitTasks() {
      this.wanderGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(5, this.watchClosestGirlGoal);
      this.tasks.addTask(5, this.wanderGoal);
   }

   @Override
   protected void startChosenScene() {
      String chosen = this.entityDataManager.get(BaseGirlEntity.GIRL_HAND_STATES);
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Jenny.U() chosen=%s base=%s outfit=%s remote=%s", chosen, this.scenes().baseName(chosen),
         this.entityDataManager.get(BaseGirlEntity.OUTFIT_INDEX), this.level().isClientSide());
      switch (this.scenes().baseName(chosen)) {   // a community pack scene is set up like its base scene
         case "strip":
            this.resetGirlState();
            this.setCurrentAction(Action.STRIP);
            break;
         case "blowjob":
            this.scenes().start(chosen);
            break;
         case "boobjob":
            if (this.entityDataManager.get(BaseGirlEntity.OUTFIT_INDEX) != 0) {
               this.setCurrentAction(Action.STRIP);
               return;
            }

            this.scenes().start(chosen);
            break;
         case "doggy":
            if (this.entityDataManager.get(BaseGirlEntity.OUTFIT_INDEX) != 0) {
               this.setCurrentAction(Action.STRIP);
               this.resetGirlState();
               return;
            }

            this.resetCameraAndPhysics();
            if (this.level().isClientSide()) {
               PacketHandler.networkWrapper.sendToServer(new SendGirlToSexPacket(this.getGirlId()));
            } else {
               this.resetGirlState();
               this.goToSexBed();
            }
      }

      if (this.level().isClientSide()) {
         this.changeDataParameterFromClient("animationFollowUp", "");
      } else {
         this.entityDataManager.set(BaseGirlEntity.GIRL_HAND_STATES, "");
      }
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "eyes":
            if (this.getCurrentAction() == Action.NULL && this.getCurrentAction().autoBlink) {
               this.createAnimation("animation.jenny.fhappy", true, event);
            } else {
               this.createAnimation("animation.jenny.null", true, event);
            }
            break;
         case "movement":
            if (this.getCurrentAction() != Action.NULL && this.getCurrentAction() != null) {
               this.createAnimation("animation.jenny.null", true, event);
            } else if (this.isRiding()) {
               this.createAnimation("animation.jenny.sit", true, event);
            } else if (Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ()) > 0.0) {
               switch (this.getWalkType()) {
                  case RUN:
                     this.createAnimation("animation.jenny.run", true, event);
                     break;
                  case FAST_WALK:
                     this.createAnimation("animation.jenny.fastwalk", true, event);
                     break;
                  case WALK:
                     this.createAnimation("animation.jenny.walk", true, event);
               }

               this.setYRot(this.yHeadRot);
            } else {
               this.createAnimation("animation.jenny.idle", true, event);
            }
            break;
         case "action":
            if (this.scenes().animate(event)) {
               break;
            }

            switch (this.getCurrentAction()) {
               case NULL:
                  this.createAnimation("animation.jenny.null", true, event);
                  break;
               case STRIP:
                  this.createAnimation("animation.jenny.strip", false, event);
                  break;
               case PAYMENT:
                  this.createAnimation("animation.jenny.payment", false, event);
                  break;
               case ATTACK:
                  this.createAnimation("animation.jenny.attack" + this.nextAttack, false, event);
                  break;
               case BOW:
                  this.createAnimation("animation.jenny.bowcharge", false, event);
                  break;
               case RIDE:
                  this.createAnimation("animation.jenny.ride", true, event);
                  break;
               case SIT:
                  this.createAnimation("animation.jenny.sit", true, event);
                  break;
               case THROW_PEARL:
                  this.createAnimation("animation.jenny.throwpearl", false, event);
                  break;
               case DOWNED:
                  this.createAnimation("animation.jenny.downed", true, event);
                  break;
               case WAVE:
                  this.createAnimation("animation.jenny.wave", true, event);
                  break;
               case WAVE_IDLE:
                  this.createAnimation("animation.jenny.wave_idle", true, event);
            }
      }

      return PlayState.CONTINUE;
   }

   /// Camera moves of her boobjob scene the scene file can't express (`hook` effects).
   @Override
   protected void onSceneHook(String hook) {
      switch (hook) {
         case "boobjob_camera":
            UUID uuid = PortFamiliesDClient.localPlayerId();
            Player nearest = this.level().getNearestPlayer(this.getSelf(), 2.0);
            // never the player who is her (Gender Fluid: his body is always nearest; he took his partner's place)
            if (nearest != null && uuid.equals(nearest.getUUID()) && !uuid.equals(this.playerOwner())) {
               this.cameraYaw = this.level().getPlayerByUUID(uuid).getYRot();
               if (this.clientRunsScene()) {   // (server scenes: the server picks him, onServerSceneHook)
                  this.setInteractionPlayerUUID(uuid);
               }

               if (!this.paizuriCameraPlaced) {
                  this.paizuriCameraPlaced = true;
                  this.positionPlayerRelative(-0.7, -0.6, 0.2, 60.0F, -3.0F);
               }
            }
            break;
         case "paizuri_camera":
            if (this.isControlledByLocalPlayer() && !this.paizuriCameraPlaced) {
               this.paizuriCameraPlaced = true;
               this.positionPlayerRelative(-0.7, -0.6, 0.2, 60.0F, -3.0F);
            }
            break;
         case "paizuri_cum_camera":
            if (this.isControlledByLocalPlayer() && !this.paizuriCameraPlaced) {
               this.positionPlayerRelative(-0.7, -0.6, 0.2, 60.0F, -3.0F);
            }
            break;
         case "step_sound":
            BlockState state = this.level().getBlockState(this.getPosition().subtract(new Vec3i(0, 1, 0)));
            this.playSound(state.getSoundType(this.level(), this.getPosition(), this).getStepSound());
      }
   }

   /// SERVER, server scenes: `boobjob_camera`'s state part: the player right at her (2 blocks, not the player who is
   /// her) becomes her partner, as his client made him before. The camera moves stay on his client.
   @Override
   protected void onServerSceneHook(String hook) {
      if ("boobjob_camera".equals(hook)) {
         Player nearest = this.level().getNearestPlayer(this.getSelf(), 2.0);
         if (nearest != null && !nearest.getUUID().equals(this.playerOwner())) {
            this.setInteractionPlayerUUID(nearest.getUUID());
         }
      }
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      GirlAnimationController.ISoundListener<JennyEntity> soundListener = sound -> {
         if (this.scenes().onMarker(sound.sound)) {
            return;
         }

         switch (sound.sound) {
            case "attackSound":
               this.playSound(SoundEvents.PLAYER_ATTACK_STRONG);
               break;
            case "attackDone":
               this.setCurrentAction(Action.NULL);
               if (++this.nextAttack == 3) {
                  this.nextAttack = 0;
               }
               break;
            case "becomeNude":
               if (this.isLocalPlayerNearby()) {
                  this.changeDataParameterFromClient("currentModel", this.entityDataManager.get(BaseGirlEntity.OUTFIT_INDEX) == 1 ? "0" : "1");
               }
               break;
            case "stripDone":
               if (!"boobjob".equals(this.scenes().baseName(this.entityDataManager.get(BaseGirlEntity.GIRL_HAND_STATES)))) {
                  this.resetCameraAndPhysics();
               }

               this.startChosenScene();
               break;
            case "stripMSG1":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.hihi"));
               this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_JENNY_GIGGLE));
               break;
            case "paymentMSG1":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.huh"));
               this.playSound(SoundHandler.GIRLS_JENNY_HUH[1]);
               break;
            case "paymentMSG2":
               this.playSoundAtVolume(SoundHandler.MISC_PLOB[0], 0.5F);
               String prefix = "<" + PortFamiliesDClient.localPlayerName() + "> ";
               switch (this.scenes().baseName(this.entityDataManager.get(BaseGirlEntity.GIRL_HAND_STATES))) {
                  case "strip":
                     this.broadcastChatAround(prefix + com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.showBobsandveganapls"), true);
                     return;
                  case "blowjob":
                     this.broadcastChatAround(prefix + com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.giveblowjob"), true);
                     return;
                  case "doggy":
                     this.broadcastChatAround(prefix + com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.givesex"), true);
                     return;
                  case "boobjob":
                     this.broadcastChatAround(prefix + com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.givebooba"), true);
                     return;
                  default:
                     this.broadcastChatAround(prefix + com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.giveany"), true);
                     return;
               }
            case "paymentMSG3":
               this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.line(this, "jenny.dialogue.hehe"));
               this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_JENNY_GIGGLE));
               break;
            case "sexUiOn":
               if (this.isControlledByLocalPlayer()) {
                  HornyMeterHud.showHornyMeter();
               }
               break;
            case "paymentMSG4":
               this.playSoundAtVolume(SoundHandler.MISC_PLOB[0], 0.25F);
               break;
            case "paymentDone":
               this.startChosenScene();
               break;
            case "pearl":
               PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.getGirlId()));
         }
      };
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

}
