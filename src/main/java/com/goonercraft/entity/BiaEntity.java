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
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.api.IEllie;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SendGirlToSexPacket;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.SceneDebug;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.LootTableHandler;
import com.goonercraft.util.IBeddableSexGirl;
import com.goonercraft.scene.SceneDefinition;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4d;

/**
 * Bia NPC — the catgirl with talk, headpat, strip, and bed scenes
 * (anal + prone doggy).
 * <p>
 * <b>Scene entry</b> (shared with Jenny/Luna/Kobold): client {@code doAction}
 * sets {@code animationFollowUp} (GIRL_HAND_STATES) via
 * {@code ChangeDataParameterPacket} and sends {@code KoboldStatePacket}; the
 * server calls {@code setDismounted()} ({@link #yFlag}), then
 * {@link #updateAITasks()} lerps her to {@code TARGET_POS} for ~40 ticks
 * ({@code dismountLerpTicks} counter), anchors her and calls {@link #startChosenScene()} which dispatches
 * on GIRL_HAND_STATES: talk -> TALK_HORNY dialogue, then the scene picked from her menu;
 * strip -> STRIP animation.
 * <p>
 * <b>Bed scenes</b> (anal/doggy): {@link #startChosenScene()} sends
 * {@code SendGirlToSexPacket} -&gt; {@link #goToSexBed()} walks her to the
 * nearest bed ({@link #walkingToBed}/{@code zFlag} walk state), anchors her, and
 * {@link #handleAnalState()} runs the scene pickup: when the player stands
 * within 1 block, a <b>jar-verified 22-tick countdown</b> ({@link #scenePickupCountdown})
 * runs before the scene action (ANAL_START / PRONE_DOGGY_INTRO) begins.
 * <p>
 * <b>Pitfall:</b> {@link #handleAnalState()} MUST assign {@code scenePickupCountdown = 22} on
 * first contact — the original static field was {@code j = 22} on
 * {@code BaseGirlEntity}. A deobf regression set {@code scenePickupCountdown = -1} instead,
 * which permanently stalled every Bia bed scene at ANAL_WAIT/SITDOWNIDLE.
 * The former player-form twin ({@code BiaPlayerEntity.handleBiaAnalState},
 * deleted 2026-11) kept the correct {@code ar = 22}.
 */
public class BiaEntity extends AbstractGirlNpcEntity implements IEllie, IBeddableSexGirl {
   /** Set by {@code setDismounted()}: true while the scene-entry lerp runs (40 ticks). */
   public boolean yFlag = false;

   /** Dismount-lerp tick counter (0..40). */
   int dismountLerpTicks = 0;

   /** Bed-walk state: true while walking to the bed (re-path at 60/120). */
   boolean walkingToBed = false;

   /** Bed-walk tick counter. */
   int zFlag = 0;

   /** One-shot no-gravity cleanup guard. */
   boolean gravityResetPending = true;

   /**
    * Scene-pickup countdown for {@code handleAnalState()}: -1 = waiting for
    * first player contact, 22 = counting down to the scene action, 0 = start.
    * <b>Must be set to 22 on first contact</b> (jar-verified; the original
    * static field was {@code j = 22}).
    */
   int scenePickupCountdown = -1;
   /// Both sides: who right-clicked her while she waits on the bed (ANAL_WAIT, SITDOWNIDLE); his click starts the
   /// scene ([#handleAnalState]), walking into her no longer does.
   UUID waitClicker;

   /** Set while a bed scene transition is in flight (suppresses the camera reset). */
   boolean bedTransitionPending = false;
   final int[] bedSideYaws = new int[]{0, 180, -90, 90};
   final Vec3[][] bedSideOffsets = new Vec3[][]{
      {new Vec3(0.5, 0.0, -0.5), new Vec3(0.0, 0.0, -1.0)},
      {new Vec3(0.5, 0.0, 1.5), new Vec3(0.0, 0.0, 1.0)},
      {new Vec3(-0.5, 0.0, 0.5), new Vec3(-1.0, 0.0, 0.0)},
      {new Vec3(1.5, 0.0, 0.5), new Vec3(1.0, 0.0, 0.0)}
   };

   public BiaEntity(EntityType<? extends BiaEntity> type, Level world) {
      super(type, world);
      this.setSize(0.49F, 1.65F);
      this.slashSwordRot = 140;
      this.stabSwordRot = 50;
      this.holdBowRot = 140;
      this.swordOffsetStab = new Vec3(0.0, -0.029999997854232782, -0.2);
   }

   public BiaEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.BIA.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return AbstractGirlNpcEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 16.0);   // a sheep girl: a little frailer than a person (a player has 20)
   }

   @Override
   public String getDisplayNameText() {
      return "Bia";
   }

   @Override
   public float getScaleFactor() {
      return -0.2F;
   }

   @Override
   public void onArriveHome() {
      this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.newhome"));
      this.playRandomSound(SoundHandler.GIRLS_BIA_BREATH);
   }

   @Override
   public void setDismounted() {
      this.yFlag = true;
   }

   @Override
   public void setCurrentAction(Action action) {
      Action currentAction = this.getCurrentAction();
      if (currentAction == Action.ANAL_CUM || currentAction == Action.PRONE_DOGGY_CUM) {
         this.entityDataManager.set(GIRL_HAND_STATES, "");
      }

      if (!this.scenes().blocks(action)) {
         super.setCurrentAction(action);
      }
   }

   @Override
   protected ResourceKey<LootTable> portLootTable() {
      return LootTableHandler.BIA_TABLE;
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (this.gravityResetPending) {
         this.setNoGravity(false);
         this.noPhysics = false;
         this.gravityResetPending = false;
      }

      if (this.yFlag) {
         this.dismountLerpTicks++;
         if (!this.getPositionVector().equals(this.getTargetPosition()) && this.dismountLerpTicks <= 40) {
            this.setYRot(this.getYawRotation());

            try {
               TARGET_POS.equals(null);
            } catch (NullPointerException ex) {
               this.setTargetPosition(this.getFrontOffsetVector());
            }

            this.setNoGravity(false);
            Vec3 pos = RotationHelper.lerpVec3d(this.getPositionVector(), this.getTargetPosition(), 40 - this.dismountLerpTicks);
            this.setPosition(pos.x, pos.y, pos.z);
         } else {
            this.yFlag = false;
            this.dismountLerpTicks = 0;
            Player lerpPlayer = this.world.getServer().getPlayerList().getPlayer(this.getInteractionPlayerUUID());
            if (lerpPlayer != null) {
               this.setYawRotation(lerpPlayer.getYRot() + 180.0F);
            }

            this.entityDataManager.set(IS_ANCHORED, true);
            this.getNavigator().stop();
            this.startChosenScene();
         }
      }

      if (this.walkingToBed) {
         if (!(this.getPositionVector().distanceTo(this.getTargetPosition()) < 0.6) && this.zFlag <= 200 && !this.bedUnreachable(this.zFlag)) {
            this.zFlag++;
            if (this.zFlag == 60 || this.zFlag == 120) {
               this.getNavigator().stop();
               this.getNavigator().moveTo(this.getTargetPosition().x, this.getTargetPosition().y, this.getTargetPosition().z, 0.35);
            }
         } else {
            this.walkingToBed = false;
            this.entityDataManager.set(IS_ANCHORED, true);
            this.zFlag = 0;
            this.noPhysics = true;
            this.setNoGravity(true);
            this.setDeltaMovement(0.0, 0.0, 0.0);
            String chosen = this.entityDataManager.get(GIRL_HAND_STATES);
            String base = this.scenes().baseName(chosen);   // a community pack scene walks like its base scene
            if ("anal".equals(base)) {
               this.scenes().start(chosen);
               this.setOutfitIndex(0);
            } else {
               this.scenes().start("doggy".equals(base) ? chosen : "doggy");
            }
         }
      }
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (this.getCurrentAction() == Action.ANAL_WAIT || this.getCurrentAction() == Action.SITDOWNIDLE) {
         if (hand == InteractionHand.MAIN_HAND && player.distanceTo(this) <= 6.0F) {
            this.waitClicker = player.getUUID();   // waiting on the bed: his right-click starts it
         }

         return true;
      }

      if (super.processInteract(player, hand)) {
         return true;
      }

      ItemStack stack = player.getItemInHand(hand);
      boolean isNameTag = stack.getItem() == Items.NAME_TAG;
      if (isNameTag) {
         stack.interactLivingEntity(player, this, hand);
         return true;
      }

      if (this.world.isClientSide() && !this.openInteractionMenu(player)) {
         this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.busy"));
      }

      return true;
   }

   /// Client only (uses the local player like 1.12).
   @Override
   public boolean openInteractionMenu(Player player) {
      if (this.getInteractionPlayerUUID() == null
         && (!this.hasMaster() || ((String)this.entityDataManager.get(MASTER)).equals(PortEntityClient.localPlayer().getUUID().toString()))) {
         // strip / dress, her scenes (their prices from her character file), head pat; talking is the menu's own Talk row
         java.util.List<com.goonercraft.scene.SceneDefinition> scenes = this.scenes().bookable(player);
         java.util.List<String> options = new java.util.ArrayList<>();
         java.util.List<ItemStack> prices = new java.util.ArrayList<>();
         options.add(this.entityDataManager.get(OUTFIT_INDEX) == 1 ? "action.names.strip" : "action.names.dressup");
         prices.add(ItemStack.EMPTY);
         ItemStack[] scenePrices = this.servicePrices(scenes);
         for (int i = 0; i < scenes.size(); i++) {
            options.add(scenes.get(i).menu);
            prices.add(scenePrices[i]);
         }
         options.add("action.names.headpat");
         prices.add(ItemStack.EMPTY);
         openInventoryGui(player, this, options.toArray(String[]::new), prices.toArray(ItemStack[]::new), true);
         return true;
      } else {
         return false;
      }
   }

   /// CLIENT: the scene he picked from her menu, started once her horny talk is over (`talk_hornyDone`).
   String pendingScene;

   /// CLIENT: her scene menu after the talk (scene files `data/goonercraft/scenes/bia/*.json`).
   void openBiaInventory(Player player) {
      java.util.List<com.goonercraft.scene.SceneDefinition> scenes = this.scenes().bookable(player);
      openInventoryGui(player, this, scenes.stream().map(scene -> scene.menu).toArray(String[]::new), this.servicePrices(scenes), false);
   }

   @Override
   public void onInteractionMenuClosed() {
      if (this.isAnchored() && !this.bedTransitionPending) {
         this.resetCameraAndPhysics();
      }

      this.bedTransitionPending = false;
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.world.isClientSide() && this.isControlledByLocalPlayer() && this.getCurrentAction() == Action.PRONE_DOGGY_INTRO && !SceneFadeOverlay.isBeeScreenVisible()) {
         HornyMeterHud.showHornyMeter();
      }

      this.handleAnalState();
   }

   @Override
   protected void resetLocalPlayerClientState() {
      super.resetLocalPlayerClientState();
      this.scenePickupCountdown = -1;
   }

   void handleAnalState() {
      Action action = this.getCurrentAction();
      if (action != Action.ANAL_WAIT && action != Action.SITDOWNIDLE) {
         this.waitClicker = null;
      }

      if (action == Action.ANAL_WAIT || action == Action.SITDOWNIDLE) {
         // the player who right-clicked her (not whoever walks into her), still near
         Player player = this.waitClicker == null ? null : this.world.getPlayerByUUID(this.waitClicker);
         if (player != null) {
            if (player.distanceTo(this) <= 6.0F) {
               if (this.scenePickupCountdown == -1) {
                  SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.handleAnalState action=%s ac==-1 (world remote=%s)", action, this.world.isClientSide());
                  if (this.world.isClientSide()) {
                     SceneFadeOverlay.enableInteraction();
                     HandlePlayerMovement.setMovementLock(false);
                  } else {
                     this.setInteractionPlayerUUID(player.getUUID());
                  }

                  // jar-faithful countdown: BaseGirlEntity's static j == 22 ticks
                  this.scenePickupCountdown = 22;
                  SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.handleAnalState: ac set to 22");
               } else if (--this.scenePickupCountdown <= 0) {
                  this.scenePickupCountdown = -1;
                  this.waitClicker = null;
                  SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.handleAnalState: countdown done, starting scene action=%s (remote=%s)", action, this.world.isClientSide());
                  player.noPhysics = true;
                  player.setNoGravity(true);
                  if (action == Action.ANAL_WAIT) {
                     if (!this.world.isClientSide()) {
                        this.setCurrentAction(this.scenes().nextAction(Action.ANAL_WAIT));
                        Vec3 pos = this.getTargetPosition().add(VectorMath.rotateByYaw(-0.3, -1.0, -0.5, this.getYawRotation()));
                        player.teleportTo(pos.x, pos.y, pos.z);
                     } else if (this.isControlledByLocalPlayer()) {
                        HornyMeterHud.showHornyMeter();
                     }
                  } else {
                     float yaw = this.getYawRotation();
                     player.setYRot(yaw);
                     player.setXRot(60.0F);
                     if (!this.world.isClientSide()) {
                        this.setOutfitIndex(0);
                        this.setCurrentAction(this.scenes().nextAction(Action.SITDOWNIDLE));
                        Vec3 targetPos = this.getTargetPosition();
                        Vec3 followPos = targetPos.add(VectorMath.rotateByYaw(0.0, 0.0, 1.0, yaw));
                        this.setTargetPosition(followPos);
                        Vec3 playerPos = targetPos.add(VectorMath.rotateByYaw(0.0, 1.1875 - player.getEyeHeight(), 0.5, yaw));
                        player.teleportTo(playerPos.x, playerPos.y, playerPos.z);
                        this.setAnchored(true);
                     }
                  }
               } else if (this.scenePickupCountdown % 5 == 0) {
                  SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.handleAnalState: counting down scenePickupCountdown=%d", this.scenePickupCountdown);
               }
            }
         }
      }
   }

   @Override
   public void reinitTasks() {
      this.wanderGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(5, this.watchClosestGirlGoal);
      this.tasks.addTask(5, this.wanderGoal);
   }

   @Override
   public void doAction(String action, UUID uuid) {
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.doAction %s player=%s (remote=%s)", action, uuid, this.world.isClientSide());
      super.doAction(action, uuid);
      SceneDefinition scene = this.scenes().byMenu(action);
      if (scene != null) {   // picked from her menu: her horny talk first, then this scene ([#pendingScene])
         this.pendingScene = GirlScenes.name(scene);
         this.setInteractionPlayerUUID(PortEntityClient.localPlayer().getUUID());
         this.changeDataParameterFromClient("playerSheHasSexWith", PortEntityClient.localPlayer().getUUID().toString());
         this.changeDataParameterFromClient("animationFollowUp", "talkHorny");
         this.triggerAnalAction(uuid);
         return;
      }

      switch (action) {
         case "action.names.fun":   // her horny talk, then her scene menu (it was "Talk", the same as the menu's own Talk row)
         case "action.names.talk":
            this.setInteractionPlayerUUID(PortEntityClient.localPlayer().getUUID());
            this.changeDataParameterFromClient("playerSheHasSexWith", PortEntityClient.localPlayer().getUUID().toString());
            this.changeDataParameterFromClient("animationFollowUp", "talkHorny");
            this.triggerAnalAction(uuid);
            break;
         case "action.names.headpat":
            this.setInteractionPlayerUUID(PortEntityClient.localPlayer().getUUID());
            this.changeDataParameterFromClient("playerSheHasSexWith", PortEntityClient.localPlayer().getUUID().toString());
            this.changeDataParameterFromClient("animationFollowUp", "Headpat");
            this.triggerAnalAction(uuid);
            break;
         case "action.names.dressup":
         case "action.names.strip":
            this.setCurrentAction(Action.STRIP);
      }
   }

   @Override
   public void onDeath(DamageSource source) {
      super.onDeath(source);
      if (!this.world.isClientSide()) {
         // 1.12 `new ItemStack(Blocks.WOOL, n, 12)` = brown wool; an empty stack (n = 0) dropped nothing.
         ItemStack drop = new ItemStack(Blocks.WOOL.pick(DyeColor.BROWN), this.getRNG().nextInt(4));
         if (!drop.isEmpty()) {
            ItemEntity item = new ItemEntity(
               this.world,
               this.getX(),
               this.getY(),
               this.getZ(),
               drop
            );
            this.world.addFreshEntity(item);
         }
      }
   }

   void triggerAnalAction(UUID uuid) {
      this.triggerActionSync(true, true, uuid);
      HandlePlayerMovement.setMovementLock(false);
   }

   Vector4d getBedVector() {
      BlockPos bedPos = null;
      int attempts = 0;

      while (!this.isValidBed(bedPos)) {
         bedPos = this.findNearestBed(this.getPosition(), attempts);
         if (++attempts == 50) {
            break;
         }
      }

      if (bedPos != null && attempts != 50) {
         this.tasks.removeTask(this.wanderGoal);
         this.tasks.removeTask(this.watchClosestGirlGoal);
         Vec3 bedVec = new Vec3(bedPos.getX(), bedPos.getY(), bedPos.getZ());
         int bestIndex = -1;

         for (int i = 0; i < this.bedSideOffsets.length; i++) {
            Vec3 offsetPos = bedVec.add(this.bedSideOffsets[i][1]);
            Vec3 offsetNeg = bedVec.subtract(this.bedSideOffsets[i][1]);
            // 1.12 Blocks.AIR: any air block.
            boolean air = this.world.getBlockState(BlockPos.containing(offsetPos.x, offsetPos.y, offsetPos.z)).isAir();
            if (air && WorldUtils.canPlaceStructure(this.world, BlockPos.containing(offsetNeg))) {
               if (bestIndex == -1) {
                  bestIndex = i;
               } else {
                  double bestDist = this.getPosition()
                     .distToLowCornerSqr(
                        bedVec.add(this.bedSideOffsets[bestIndex][0]).x,
                        bedVec.add(this.bedSideOffsets[bestIndex][0]).y,
                        bedVec.add(this.bedSideOffsets[bestIndex][0]).z
                     );
                  double dist = this.getPosition()
                     .distToLowCornerSqr(
                        bedVec.add(this.bedSideOffsets[i][0]).x,
                        bedVec.add(this.bedSideOffsets[i][0]).y,
                        bedVec.add(this.bedSideOffsets[i][0]).z
                     );
                  if (dist < bestDist) {
                     bestIndex = i;
                  }
               }
            }
         }

         if (bestIndex == -1) {
            this.playSound(SoundHandler.GIRLS_BIA_BREATH[2]);
            this.sendChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "No bed. I looked. I counted. None.", "Um. There's no bed here. Baa.", "No bed nearby. Could you, um. Make one?"));
            return null;
         } else {
            Vec3 bedOffset = bedVec.add(this.bedSideOffsets[bestIndex][0]);
            return new Vector4d(bedOffset.x, bedOffset.y, bedOffset.z, this.bedSideYaws[bestIndex]);
         }
      } else {
         this.playSound(SoundHandler.GIRLS_BIA_BREATH[2]);
         this.sendChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "No bed. I looked. I counted. None.", "Um. There's no bed here. Baa.", "No bed nearby. Could you, um. Make one?"));
         return null;
      }
   }

   boolean isValidBed(BlockPos pos) {
      if (pos == null) {
         return false;
      } else if (WorldUtils.canPlaceStructure(this.world, pos.north()) && this.world.isEmptyBlock(pos.south())) {
         return true;
      } else if (WorldUtils.canPlaceStructure(this.world, pos.east()) && this.world.isEmptyBlock(pos.west())) {
         return true;
      } else {
         return WorldUtils.canPlaceStructure(this.world, pos.south()) && this.world.isEmptyBlock(pos.north())
            ? true
            : WorldUtils.canPlaceStructure(this.world, pos.west()) && this.world.isEmptyBlock(pos.east());
      }
   }

   Vector4d findNearestBedVector() {
      BlockPos bedPos = this.getNearestBed(this.getPosition());
      if (bedPos == null) {
         this.playSound(SoundHandler.GIRLS_BIA_BREATH[2]);
         this.sendChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "No bed. I looked. I counted. None.", "Um. There's no bed here. Baa.", "No bed nearby. Could you, um. Make one?"));
         return null;
      }

      this.tasks.removeTask(this.wanderGoal);
      this.tasks.removeTask(this.watchClosestGirlGoal);
      Vec3 bedVec = new Vec3(bedPos.getX(), bedPos.getY(), bedPos.getZ());
      int bestIndex = -1;

      for (int i = 0; i < this.bedSideOffsets.length; i++) {
         Vec3 offsetPos = bedVec.add(this.bedSideOffsets[i][1]);
         // 1.12 Blocks.AIR: any air block.
         if (this.world.getBlockState(BlockPos.containing(offsetPos.x, offsetPos.y, offsetPos.z)).isAir()) {
            if (bestIndex == -1) {
               bestIndex = i;
            } else {
               double bestDist = this.getPosition()
                  .distToLowCornerSqr(
                     bedVec.add(this.bedSideOffsets[bestIndex][0]).x,
                     bedVec.add(this.bedSideOffsets[bestIndex][0]).y,
                     bedVec.add(this.bedSideOffsets[bestIndex][0]).z
                  );
               double dist = this.getPosition()
                  .distToLowCornerSqr(
                     bedVec.add(this.bedSideOffsets[i][0]).x,
                     bedVec.add(this.bedSideOffsets[i][0]).y,
                     bedVec.add(this.bedSideOffsets[i][0]).z
                  );
               if (dist < bestDist) {
                  bestIndex = i;
               }
            }
         }
      }

      if (bestIndex == -1) {
         this.playSound(SoundHandler.GIRLS_BIA_BREATH[2]);
         this.sendChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "The bed's blocked. I can't get to it. Baa.", "Something's in the way of the bed. Um.", "I can't reach the bed. Move things?"));
         return null;
      } else {
         Vec3 bedOffset = bedVec.add(this.bedSideOffsets[bestIndex][0]);
         return new Vector4d(bedOffset.x, bedOffset.y, bedOffset.z, this.bedSideYaws[bestIndex]);
      }
   }

   /// Old `I18n.format(key)` on a path that also runs on the server: 1.12 `sendChatMessage` only printed on the
   /// client, so the key is only translated there.
   private String portFormat(String key) {
      return this.world.isClientSide() ? PortFamiliesEClient.format(key) : key;
   }

   @Override
   public boolean portWalkingToScene() {
      return this.walkingToBed;
   }

   @Override
   public void goToSexBed() {
      String stateStr = (String)this.entityDataManager.get(GIRL_HAND_STATES);
      Vector4d bedVec4 = "anal".equals(this.scenes().baseName(stateStr)) ? this.findNearestBedVector() : this.getBedVector();
      if (bedVec4 != null) {
         Vec3 pos = new Vec3(bedVec4.x, bedVec4.y, bedVec4.z);
         this.setYawRotation((float)bedVec4.w);
         this.setTargetPosition(pos);
         this.cameraYaw = this.getYawRotation();
         this.getNavigator().stop();
         this.getNavigator().moveTo(pos.x, pos.y, pos.z, 0.35);
         this.walkingToBed = true;
         this.zFlag = 0;
      }
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/bia/*.json` (anal, doggy).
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
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.U() handState=%s action=%s remote=%s", this.entityDataManager.get(GIRL_HAND_STATES), this.getCurrentAction(), this.world.isClientSide());
      switch (this.scenes().baseName((String)this.entityDataManager.get(GIRL_HAND_STATES))) {
         case "talkHorny":
            this.setCurrentAction(Action.TALK_HORNY);
            break;
         case "Headpat":
            this.setCurrentAction(Action.HEAD_PAT);
            break;
         case "doggy":
         case "anal":
            this.resetCameraAndPhysics();
            PacketHandler.networkWrapper.sendToServer(new SendGirlToSexPacket(this.getGirlId()));
            return;
      }

      if (this.world.isClientSide()) {
         this.changeDataParameterFromClient("animationFollowUp", "");
      } else {
         this.entityDataManager.set(GIRL_HAND_STATES, "");
      }
   }

   @Override
   public float getLeftArmAngle() {
      return 35.0F;
   }

   @Override
   public float getRightArmAngle() {
      return 140.0F;
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "eyes":
            if (this.getCurrentAction() == Action.NULL && this.getCurrentAction().autoBlink) {
               this.createAnimation("animation.bia.fhappy", true, event);
            } else {
               this.createAnimation("animation.bia.null", true, event);
            }
            break;
         case "movement":
            if (this.getCurrentAction() != Action.NULL) {
               this.createAnimation("animation.bia.null", true, event);
            } else if (this.isRiding()) {
               this.createAnimation("animation.bia.sit", true, event);
            } else if (Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ()) > 0.0) {
               switch (this.getWalkType()) {
                  case RUN:
                     this.createAnimation("animation.bia.run", true, event);
                     break;
                  case FAST_WALK:
                     this.createAnimation("animation.bia.fastwalk", true, event);
                     break;
                  case WALK:
                     this.createAnimation("animation.bia.walk", true, event);
               }

               this.setYRot(this.yHeadRot);
            } else {
               this.createAnimation("animation.bia.idle", true, event);
            }
            break;
         case "action":
            if (this.scenes().animate(event)) {
               break;
            }

            switch (this.getCurrentAction()) {
               case NULL:
                  this.createAnimation("animation.bia.null", true, event);
                  break;
               case STRIP:
                  this.createAnimation("animation.bia.strip", false, event);
                  break;
               case ATTACK:
                  this.createAnimation("animation.bia.attack" + this.nextAttack, false, event);
                  break;
               case BOW:
                  this.createAnimation("animation.bia.bowcharge", false, event);
                  break;
               case RIDE:
                  this.createAnimation("animation.bia.ride", true, event);
                  break;
               case SIT:
                  this.createAnimation("animation.bia.sit", true, event);
                  break;
               case THROW_PEARL:
                  this.createAnimation("animation.bia.throwpearl", false, event);
                  break;
               case DOWNED:
                  this.createAnimation("animation.bia.downed", true, event);
                  break;
               case TALK_HORNY:
                  this.createAnimation("animation.bia.talk_horny2", true, event);
                  break;
               case TALK_IDLE:
                  this.createAnimation("animation.bia.talk_idle2", true, event);
                  break;
               case TALK_RESPONSE:
                  this.createAnimation("animation.bia.talk_response", true, event);
                  break;
               case HEAD_PAT:
                  this.createAnimation("animation.bia.headpat", false, event);
                  break;
               case WAVE_IDLE:
                  this.createAnimation("animation.bia.wave_idle", true, event);
                  break;
               case WAVE:
                  this.createAnimation("animation.bia.wave", true, event);
            }
      }

      return PlayState.CONTINUE;
   }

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
            case "attackDone":
               this.setCurrentAction(Action.NULL);
               if (++this.nextAttack == 3) {
                  this.nextAttack = 0;
               }
               break;
            case "becomeNude":
               if (this.isLocalPlayerNearby()) {
                  this.changeDataParameterFromClient("currentModel", this.entityDataManager.get(OUTFIT_INDEX) == 1 ? "0" : "1");
               }
               break;
            case "stripDone":
               this.resetCameraAndPhysics();
               this.startChosenScene();
               break;
            case "stripMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.hihi"));
               this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_BIA_GIGGLE));
               break;
            case "sexUiOn":
               if (this.isControlledByLocalPlayer()) {
                  HornyMeterHud.showHornyMeter();
               }
               break;
            case "pearl":
               PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.getGirlId()));
               break;
            case "talk_hornyMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.heya"));
               this.playRandomSound(SoundHandler.GIRLS_BIA_HEY);
               break;
            case "talk_hornyMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.horny"));
               this.playSound(SoundHandler.GIRLS_BIA_GIGGLE[2]);
               break;
            case "talk_hornyMSG3":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.so"));
               this.playSound(SoundHandler.GIRLS_BIA_BREATH[0]);
               break;
            case "talk_hornyMSG4":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.fun"));
               this.playSound(SoundHandler.GIRLS_BIA_HUH[0]);
               break;
            case "talk_hornyDone":
               SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.sound talk_hornyDone (remote=%s, controlled=%s)", this.world.isClientSide(), this.isControlledByLocalPlayer());
               this.setCurrentAction(Action.TALK_IDLE);
               if (this.isControlledByLocalPlayer() && this.pendingScene != null) {   // the scene he picked: her answer, then the bed
                  this.changeDataParameterFromClient("animationFollowUp", this.pendingScene);
                  this.setCurrentAction(Action.TALK_RESPONSE);
                  this.bedTransitionPending = true;
                  this.pendingScene = null;
               } else if (this.isControlledByLocalPlayer()) {
                  this.openBiaInventory(PortEntityClient.localPlayer());
               }
               break;
            case "talk_responseMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.huh"));
               this.playSound(SoundHandler.GIRLS_BIA_HUH[2]);
               break;
            case "talk_responseMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.iuhm"));
               this.playSound(SoundHandler.GIRLS_BIA_BREATH[1]);
               break;
            case "talk_responseMSG3":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.yes"));
               this.playSound(SoundHandler.GIRLS_BIA_GIGGLE[0]);
               break;
            case "talk_responseDone":
               SceneDebug.log(SceneDebug.SCENE_ENTRY, "Bia.sound talk_responseDone (remote=%s, controlled=%s, handState=%s)", this.world.isClientSide(), this.isControlledByLocalPlayer(), this.entityDataManager.get(GIRL_HAND_STATES));
               if (this.isControlledByLocalPlayer()) {
                  this.resetGirlState();
               }

               this.startChosenScene();
               break;
            case "headpatMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.headpats"));
               this.playSound(SoundHandler.GIRLS_BIA_BREATH[0]);
               break;
            case "headpatMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.hmm"));
               this.playSound(SoundHandler.GIRLS_BIA_MMM[0]);
               break;
            case "headpatMSG3":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.huh2"));
               this.playSound(SoundHandler.GIRLS_BIA_HUH[0]);
               break;
            case "headpatMSG4":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "bia.dialogue.thankyou"));
               this.playSound(SoundHandler.GIRLS_BIA_GIGGLE[1]);
               break;
            case "headpatDone":
               this.resetCameraAndPhysics();
               break;
         }
      };
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

}
