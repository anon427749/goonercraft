package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.character.CharacterDefinition;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.SceneDefinitions;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.VectorMath;
import java.util.List;
import java.util.UUID;
import net.minecraft.locale.Language;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/// A girl whose scenes come from data files ([SceneDefinition], `data/<ns>/scenes/<her entity id>/*.json`) instead
/// of Java: her menu lists those scenes, a choice locks the partner in front of her and runs the scene's steps -
/// animations, Shift / finish keys, markers with sounds, faces and dialogue. A new girl of this kind needs only her
/// model, animations, the scene files, a character file (name, scale, animation group, prices -
/// [CharacterDefinition]) and a small subclass for her AI.
///
/// Flow: menu (client) -> `playerSheHasSexWith` + `animationFollowUp` = scene id (server) -> [#startRequestedScene]
/// (anchor her, lock the partner, undress, first step) -> steps -> the `end` marker frees the partner -> back to
/// [Action#NULL], dressed again.
///
/// Her own animations: `animation.<group>.idle / walk / null / blink`, faces `animation.<group>.face_<name>`.
public abstract class DataSceneGirlEntity extends BaseGirlEntity {
   /// The running scene's id ("" = none). Synced so the client knows which definition its markers belong to.
   public static final EntityDataAccessor<String> SCENE = SynchedEntityData.defineId(DataSceneGirlEntity.class, EntityDataSerializers.STRING);

   /// SERVER: her outfit before the scene undressed her.
   int outfitBefore = -1;
   /// SERVER: the partner of the running scene (for [#onSceneEnded]; the interaction player is cleared first).
   UUID scenePartner;
   /// SERVER, a `partner_walks` scene: the partner still walks free (not placed yet); ticks since his screen went black.
   boolean partnerFree;
   int fadeTicks = -1;
   /// SERVER: her waiting partner right-clicked her (a `partner_walks` scene starts its `then` step on it).
   boolean walkClicked;
   /// Where a gliding partner started (`partner_walks` "glide"): position, yaw, pitch.
   Vec3 glideFrom;
   float glideYaw;
   float glidePitch;
   /// Ticks from the black-out to placing him (the transition overlay covers his screen by then).
   static final int FADE_PLACE = 24;   // the transition wipe (SceneFadeOverlay) covers the screen about 1.2 s in, like runOnMainThread

   protected DataSceneGirlEntity(EntityType<? extends DataSceneGirlEntity> type, Level world) {
      super(type, world);
   }

   /// Her character file (`data/<ns>/characters/<her entity id>.json`), or null.
   public CharacterDefinition character() {
      return this.scenes().character();
   }

   /// The animation file group: `snow` for `animation.snow.*` (character file, default her entity id path).
   protected String animationGroup() {
      CharacterDefinition character = this.character();
      return character != null ? character.animationGroup : this.sceneFolder();
   }

   /// Her animation file's folder is her animation group (`snow`, `blaze`, `ender`, `villager`).
   @Override
   public String animationFolder() {
      return this.animationGroup();
   }

   /// Her name from the character file (a lang key, or the name itself).
   @Override
   public String getDisplayNameText() {
      CharacterDefinition character = this.character();
      return character == null ? this.sceneFolder() : Language.getInstance().getOrDefault(character.name);
   }

   @Override
   public float getScaleFactor() {
      CharacterDefinition character = this.character();
      return character == null ? 1.0F : character.scale;
   }

   /// The rules of one of her scenes (price, unlock); free and open without a character file.
   public CharacterDefinition.Service service(SceneDefinition scene) {
      return this.scenes().service(scene);
   }

   /// What this scene costs her partner: the character file's price (null = free). A girl may change it (the married
   /// villager woman charges double); her menu shows and takes this price.
   public ItemStack scenePrice(SceneDefinition scene) {
      return this.service(scene).price();
   }

   /// A line her menu shows above her scenes (e.g. "Married"), or null.
   public String menuNote() {
      return null;
   }

   /// Her texture variant: `textures/entity/<folder>/<folder>_<variant>.png` instead of `<folder>.png` ("" = none).
   public String textureVariant() {
      return "";
   }

   /// Her scenes this player may book (reputation / unlocks of the character file).
   public List<SceneDefinition> scenesFor(Player player) {
      return this.scenes().bookable(player);
   }

   /// CLIENT: the scene file girl whose scene the local player is in, or null.
   public static DataSceneGirlEntity localScene() {
      Player local = com.goonercraft.client.entity.PortEntityClient.localPlayer();
      if (local == null) {
         return null;
      }

      UUID me = local.getUUID();
      try {
         for (BaseGirlEntity girl : getGirlEntityList(true)) {
            if (girl instanceof DataSceneGirlEntity data && !girl.isRemoved() && girl.level().isClientSide() && me.equals(girl.getInteractionPlayerUUID())
               && girl.getCurrentAction() != Action.NULL) {
               return data;
            }
         }
      } catch (java.util.ConcurrentModificationException ignored) {
      }

      return null;
   }

   /// CLIENT: the step the local player's scene is on, or null.
   public static SceneDefinition.Step localStep() {
      DataSceneGirlEntity girl = localScene();
      return girl == null ? null : girl.scenes().step();
   }

   /// CLIENT: the partner's right click during a scene: the step's `use` jump, if it has one. True if it was used.
   /// A step the server runs only asks the server ([com.goonercraft.scene.ServerScenes]).
   public static boolean useLocal() {
      DataSceneGirlEntity girl = localScene();
      Action current = girl == null ? null : girl.getCurrentAction();
      Action next = girl == null ? null : girl.scenes().useAction(current);
      if (next == null) {
         return false;
      }

      if (com.goonercraft.scene.ServerScenes.serverDrives(girl)) {
         girl.scenes().request(com.goonercraft.scene.ServerScenes.USE, current);
         return true;
      }

      girl.setCurrentAction(next);
      return true;
   }

   /// CLIENT: every marker of her animations as it fires (before the scene handles it).
   protected void onAnyMarker(String marker) {
   }

   /// Markers no scene step handles (e.g. footsteps of her walk animation).
   protected void onOtherMarker(String marker) {
   }

   /// SERVER: a scene of hers is over (its `end` marker freed the partner); `partner` may be offline by now.
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
   }

   /// SERVER, each tick while a scene is requested: false while she still gets ready for it where she stands (e.g. walks
   /// to a bed first); the scene starts on the first tick that returns true. A girl that gives the scene up clears
   /// the request (`GIRL_HAND_STATES`) and the interaction player herself.
   protected boolean readyForScene(SceneDefinition scene, ServerPlayer partner) {
      return true;
   }

   /// SERVER: her facing for the scene (degrees): towards the partner, unless her code knows better (a bed's side).
   protected float sceneYaw(SceneDefinition scene, Player partner) {
      return (float)(Mth.atan2(partner.getZ() - this.getZ(), partner.getX() - this.getX()) * (180.0 / Math.PI)) - 90.0F;
   }

   /// Where the partner stands during this scene: her position + the scene's `partner_pose`, turned by her yaw.
   Vec3 partnerPosition(SceneDefinition scene) {
      double[] pose = scene.partnerPose;
      return this.getPositionVector().add(VectorMath.rotateByYaw(new Vec3(pose[0], pose[1], pose[2]), this.getYawRotation()));
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(SCENE, "");
   }

   /// The running scene (named when it started), or null.
   public SceneDefinition scene() {
      return SceneDefinitions.get(this.entityDataManager.get(SCENE));
   }

   @Override
   public SceneDefinition runningScene() {
      return this.scene();
   }

   /// The running step, or null when no scene step is playing.
   public SceneDefinition.Step step() {
      SceneDefinition scene = this.scene();
      return scene == null ? null : scene.stepOf(this.getCurrentAction());
   }

   @Override
   public void setCurrentAction(Action action) {
      if (!this.scenes().blocks(action)) {
         super.setCurrentAction(action);
      }
   }

   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   /// Right-click: her menu of the scenes this player may book, with their prices (client); the server only consumes
   /// the click. The menu takes the price when an option is picked (or the horny potion pays).
   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (!this.level().isClientSide() && this.partnerFree && this.scenePartner != null && this.scenePartner.equals(player.getUUID())) {
         this.walkClicked = true;   // she waits for him (on the bed): his right-click starts it ([#tickWalkingPartner])
      }

      if (this.level().isClientSide() && this.getCurrentAction() == Action.NULL && !this.busyFor(player)) {
         List<SceneDefinition> scenes = this.scenesFor(player);
         if (!scenes.isEmpty()) {
            String[] options = scenes.stream().map(scene -> scene.menu).toArray(String[]::new);
            ItemStack[] prices = scenes.stream().map(this::scenePrice).toArray(ItemStack[]::new);
            openInventoryGui(player, this, options, prices, this instanceof Companion);   // a companion: Jenny's gear panel and buttons
         }
      }

      return true;
   }

   /// Client, from the menu: ask the server for the scene with this player ([#startRequestedScene]).
   @Override
   public void doAction(String action, UUID uuid) {
      for (SceneDefinition scene : this.scenes().all()) {
         if (action.equals(scene.menu)) {
            HandlePlayerMovement.setMovementLock(false);
            this.changeDataParameterFromClient("playerSheHasSexWith", uuid.toString());
            this.changeDataParameterFromClient("animationFollowUp", scene.id.toString());
            return;
         }
      }
   }

   /// SERVER: ticks the running step has run (reset when the step changes).
   int stepTicks;
   Action stepSeen;

   /// SERVER: counts the step's ticks and undresses her at the scene's `undress_at` moment.
   void tickStep() {
      Action now = this.getCurrentAction();
      if (now != this.stepSeen) {
         this.stepSeen = now;
         this.stepTicks = 0;
      } else {
         this.stepTicks++;
      }

      SceneDefinition scene = this.scene();
      if (scene == null || scene.undressStep == null || !scene.undress) {
         return;
      }

      SceneDefinition.Step step = scene.stepOf(now);
      if (step != null && step.name.equals(scene.undressStep) && this.stepTicks == Math.round(scene.undressSeconds * 20.0F)
         && this.entityDataManager.get(OUTFIT_INDEX) != 0) {
         this.outfitBefore = this.entityDataManager.get(OUTFIT_INDEX);
         this.entityDataManager.set(OUTFIT_INDEX, 0);
      }
   }

   /// SERVER: true while her own code walks her somewhere in a scene step (the scene leaves her navigation alone).
   protected boolean walkingInScene() {
      return false;
   }

   /// SERVER: ticks she has waited on the bed for her partner, and how long she waits before she gives up.
   int waitTicks;
   static final int WAIT_GIVE_UP = 20 * 60;

   /// SERVER: he never came to the bed: she gets off it and is free again. Only her preparation was cut short: no scene
   /// happened (no thank-you, no bond, nothing counted), he was free all along.
   void giveUpWaiting() {
      UUID partner = this.scenePartner;
      this.waitTicks = 0;
      this.partnerFree = false;
      this.scenePartner = null;
      this.entityDataManager.set(SCENE, "");   // ended here, so [#updateAITasks] doesn't run her scene's end
      this.getEntityData().set(GIRL_HAND_STATES, "");
      this.endSceneOnServer();
      com.goonercraft.networking.ResetGirlPacket.Handler.resetGirl(this);
      if (this.dressAfterScene() && (this.outfitBefore >= 0 || this.entityDataManager.get(OUTFIT_INDEX) == 0)) {
         this.entityDataManager.set(OUTFIT_INDEX, this.outfitBefore > 0 ? this.outfitBefore : 1);
         this.outfitBefore = -1;
      }

      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (player != null) {
         player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.bed.gave_up", this.getName()));
      }
   }

   /// SERVER, a `partner_walks` scene: once the partner right-clicks her during the `wait` step, the scene goes to `then`
   /// (its first marker blacks his screen out); [#FADE_PLACE] ticks later he is placed and `then`'s `next` step starts.
   void tickWalkingPartner() {
      SceneDefinition scene = this.scene();
      if (!this.partnerFree || scene == null || scene.walkWait == null) {
         this.waitTicks = 0;
         return;
      }

      SceneDefinition.Step waiting = scene.stepOf(this.getCurrentAction());
      if (this.fadeTicks < 0 && waiting != null && waiting.name.equals(scene.walkWait)) {
         if (++this.waitTicks > WAIT_GIVE_UP) {   // a minute and he never came: she gets off the bed
            this.giveUpWaiting();
            return;
         }
      } else {
         this.waitTicks = 0;
      }

      Player player = this.scenePartner == null ? null : this.level().getPlayerByUUID(this.scenePartner);
      if (!(player instanceof ServerPlayer serverPlayer)) {
         return;
      }

      SceneDefinition.Step step = scene.stepOf(this.getCurrentAction());
      if (this.fadeTicks < 0) {
         boolean clicked = this.walkClicked;
         this.walkClicked = false;
         if (step != null && step.name.equals(scene.walkWait) && clicked && player.distanceTo(this) < 6.0F) {
            this.fadeTicks = 0;
            this.setCurrentAction(scene.steps.get(scene.walkThen).action);
            if (scene.walkGlide != null) {   // no black screen: he is slid into place, his controls off
               com.goonercraft.Main.LOGGER.info("[scene] glide start: girl {} yaw {} player {}", this.getPositionVector(),
                  this.getYawRotation(), player.position());
               this.glideFrom = player.position();
               this.glideYaw = player.getYRot();
               this.glidePitch = player.getXRot();
               player.setNoGravity(true);
               player.noPhysics = true;
               PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), serverPlayer);
            }
         }

         return;
      }

      ++this.fadeTicks;
      if (scene.walkGlide != null && this.glideFrom != null) {
         float f = Math.min(1.0F, this.fadeTicks / (float)Math.max(1, scene.walkGlideTicks));
         float e = f * f * (3.0F - 2.0F * f);
         double[] g = scene.walkGlide;
         Vec3 to = this.getPositionVector().add(VectorMath.rotateByYaw(new Vec3(g[0], g[1], g[2]), this.getYawRotation()));
         Vec3 at = this.glideFrom.lerp(to, e);
         float yaw = this.glideYaw + Mth.wrapDegrees(this.getYawRotation() + (float)g[3] - this.glideYaw) * e;
         float pitch = Mth.lerp(e, this.glidePitch, scene.partnerPitch);
         serverPlayer.teleportTo((net.minecraft.server.level.ServerLevel)this.level(), at.x, at.y, at.z, java.util.Set.of(), yaw, pitch, false);
      }

      if (this.fadeTicks >= (scene.walkGlide != null ? scene.walkGlideTicks : FADE_PLACE)) {
         this.glideFrom = null;
         this.partnerFree = false;
         this.fadeTicks = -1;
         this.placePartner(scene, serverPlayer);
         SceneDefinition.Step then = scene.steps.get(scene.walkThen);
         if (then.next != null) {
            this.setCurrentAction(scene.steps.get(then.next).action);
         }
      }
   }

   /// SERVER: starts the scene the menu asked for - anchors her facing the partner, locks the partner at the scene's
   /// `partner_pose` (default `partner_offset` blocks in front of her), undresses her if the scene says so and plays
   /// the first step.
   void startRequestedScene() {
      String request = this.entityDataManager.get(GIRL_HAND_STATES);
      SceneDefinition scene = request.isEmpty() ? null : SceneDefinitions.get(request);
      if (scene == null || !scene.girl.equals(this.sceneFolder())) {
         return;
      }

      UUID partner = this.getInteractionPlayerUUID();
      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (player instanceof ServerPlayer waiting && this.getCurrentAction() == Action.NULL && this.scenes().allowed(scene, waiting)
         && !this.readyForScene(scene, waiting)) {
         return;   // she walks somewhere first (the request stays until she is there)
      }

      this.entityDataManager.set(GIRL_HAND_STATES, "");
      if (!(player instanceof ServerPlayer serverPlayer) || this.getCurrentAction() != Action.NULL) {
         return;
      }

      if (!this.scenes().allowed(scene, serverPlayer)) {
         this.setInteractionPlayerUUID(null);
         return;
      }

      float yaw = this.sceneYaw(scene, player);
      this.getNavigation().stop();
      this.setDeltaMovement(0.0, 0.0, 0.0);
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      this.yHeadRot = yaw;
      this.setTargetPosition(this.getPositionVector());
      this.setYawRotation(yaw);
      this.entityDataManager.set(IS_ANCHORED, true);
      this.setNoGravity(true);
      this.noPhysics = true;
      this.scenePartner = partner;
      if (scene.walkWait != null) {   // he walks up to her himself: placed later, behind a black screen ([#tickWalkingPartner])
         this.partnerFree = true;
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), serverPlayer);   // free to walk up to her
         this.fadeTicks = -1;
         this.beginScene(scene);
         return;
      }

      this.placePartner(scene, serverPlayer);
      this.beginScene(scene);
   }

   /// SERVER: locks the partner at the scene's `partner_pose` with the scene camera.
   void placePartner(SceneDefinition scene, ServerPlayer serverPlayer) {
      Player player = serverPlayer;
      player.setNoGravity(true);
      player.noPhysics = true;
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), serverPlayer);
      // the camera like every girl's: placed and turned on his client too (setYRot alone never reached it), looking
      // at her from the scene's `partner_pose` (its 5th number is the pitch)
      Vec3 pos = this.partnerPosition(scene);
      com.goonercraft.Main.LOGGER.info("[scene] place partner: girl {} yaw {} -> partner {} yaw {} (player was {})",
         this.getPositionVector(), this.getYawRotation(), pos, this.getYawRotation() + (float)scene.partnerPose[3], serverPlayer.position());
      this.cameraYaw = this.getYawRotation();
      serverPlayer.teleportTo((net.minecraft.server.level.ServerLevel)this.level(), pos.x, pos.y, pos.z, java.util.Set.of(),
         this.getYawRotation() + (float)scene.partnerPose[3], scene.partnerPitch, false);
   }

   void beginScene(SceneDefinition scene) {
      this.stepTicks = 0;
      this.stepSeen = null;
      if (scene.undress && scene.undressStep == null) {
         this.outfitBefore = this.entityDataManager.get(OUTFIT_INDEX);
         this.entityDataManager.set(OUTFIT_INDEX, 0);
      }

      this.entityDataManager.set(SCENE, scene.id.toString());
      this.setCurrentAction(scene.startStep().action);
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      this.startRequestedScene();
      if (this.getCurrentAction() != Action.NULL) {
         if (!this.walkingInScene()) {
            this.getNavigation().stop();
         }

         this.tickWalkingPartner();
         this.tickStep();
      }

      // the scene is over once she is back to NULL and her partner released: dressed again, scene cleared
      if (this.getCurrentAction() == Action.NULL && this.getInteractionPlayerUUID() == null && !this.entityDataManager.get(SCENE).isEmpty()) {
         SceneDefinition ended = this.scene();
         this.entityDataManager.set(SCENE, "");
         if (ended != null) {
            this.onSceneEnded(ended, this.scenePartner);
         }

         this.scenePartner = null;
         if (this.dressAfterScene() && (this.outfitBefore >= 0 || this.entityDataManager.get(OUTFIT_INDEX) == 0)) {
            this.entityDataManager.set(OUTFIT_INDEX, this.outfitBefore > 0 ? this.outfitBefore : 1);
            this.outfitBefore = -1;
         }
      }
   }

   /// Whether she dresses again when a scene ends (the snow girl stays naked: her pregnant belly shows through clothes).
   protected boolean dressAfterScene() {
      return true;
   }

   @Override
   public boolean preparing() {
      SceneDefinition scene = this.scene();
      return scene != null && this.preparing(scene);
   }

   /// Her steps before her partner joins a `partner_walks` scene (getting onto the bed, waiting there): he is free to
   /// walk up to her then, not pinned behind her (it isn't his scene yet).
   boolean preparing(SceneDefinition scene) {
      if (scene.walkWait == null) {
         return false;
      }

      SceneDefinition.Step step = this.step();
      for (int i = 0; step != null && i < 12; i++) {
         if (step.name.equals(scene.walkWait)) {
            return true;
         }

         step = step.next == null ? null : scene.steps.get(step.next);
      }

      return false;
   }

   /// Keeps the local partner in place during a scene.
   @Override
   public void onUpdate() {
      super.onUpdate();
      SceneDefinition scene = this.scene();
      if (scene != null) {
         this.cameraYaw = this.getYawRotation();   // her `camera` / `place_partner` markers turn and move him relative to her
      }

      // (not while a `place_partner` marker has moved him: cameraOriginPos is set then, and cleared at the end)
      if (this.level().isClientSide() && scene != null && this.step() != null && this.isControlledByLocalPlayer() && this.cameraOriginPos == null
         && !this.preparing(scene)) {
         Player player = PortEntityClient.localPlayer();
         Vec3 pos = this.partnerPosition(scene);
         player.setPos(pos.x, pos.y, pos.z);
         player.setDeltaMovement(0.0, 0.0, 0.0);
      }
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      Action action = this.getCurrentAction();
      SceneDefinition.Step step = this.step();
      String group = "animation." + this.animationGroup() + ".";
      switch (event.getController().getName()) {
         case "eyes":
            String face = step == null ? null : this.scenes().face;
            this.createAnimation(face == null ? group + "blink" : group + "face_" + face, true, event);
            break;
         case "movement":
            if (action != Action.NULL) {
               this.createAnimation(group + "null", true, event);
            } else if (Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ()) > 0.0) {
               this.createAnimation(group + "walk", true, event);
            } else {
               this.createAnimation(group + "idle", true, event);
            }
            break;
         case "action":
            if (!this.scenes().animate(event)) {
               this.createAnimation(group + "null", true, event);
            }
      }

      return PlayState.CONTINUE;
   }

   /// CLIENT: a marker of one of her animations - the running scene's, else her own ([#onOtherMarker]).
   void onMarker(String raw) {
      this.onAnyMarker(raw);
      if (!this.scenes().onMarker(raw)) {
         SceneDefinition scene = this.scene();
         this.onOtherMarker(scene == null ? raw : scene.stripPrefix(raw));
      }
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      GirlAnimationController.ISoundListener<BaseGirlEntity> soundListener = sound -> this.onMarker(sound.sound);
      this.actionController.registerSoundListener(soundListener);
      this.movementController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }
}
