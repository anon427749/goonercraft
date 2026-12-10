package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyFClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.networking.KoboldStatePacket;
import com.goonercraft.networking.MakeRichWishPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UploadInventoryToServerPacket2;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.scene.SceneDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> Allie — the summoned lamp genie girl (from the Allies Lamp item,
 * {@link AllieEntity#LAMP_ITEM} key 111). Not a world-spawned NPC: she is
 * summoned for the lamp holder, grants wishes, and despawns when idle
 * ({@link #updateAITasks()} removes her on {@link Action#NULL}). Scenes:
 * deepthroat and reverse cowgirl, plus the make-me-rich wish.
 * <p>
 * <b>Scene flow.</b> The summon intro ({@code summonDone} -&gt;
 * {@link Action#SUMMON_WAIT}) opens the interaction menu; the choice is
 * stored in {@code GIRL_HAND_STATES} by the {@code animationFollowUp} packet
 * path and {@code deepthroat_prepareDone} dispatches it (reverse cowgirl
 * or deepthroat + {@link KoboldStatePacket} to lock the player in). Scene end
 * via {@code cowgirl_cumDone}/{@code deepthroat_cumDone} -&gt;
 * {@code resetCameraAndPhysics()} + inventory upload
 * ({@link UploadInventoryToServerPacket2}).
 * <p>
 * <b>Pitfalls.</b> {@link #updateAITasks()} despawns her whenever the action
 * returns to {@link Action#NULL} — any scene teardown must happen before that
 * or she vanishes mid-flow. {@code LAMP_SCALE} is a despawn animation
 * (1.0 -&gt; 0 triggers the upload and locks movement, {@code -69} = done).
 * {@link #setCurrentAction(Action)} fires {@link #handleAllieOwner()} on
 * {@link Action#REVERSE_COWGIRL_START} (server). Her scenes (steps, markers,
 * loop variants) are in {@code data/goonercraft/scenes/allie/*.json}.
 */
public class AllieEntity extends BaseGirlEntity {
   public static final int LAMP_RANGE = 300;
   public static final int LAMP_SLOTS = 8;
   public static final Vec3 LAMP_OFFSET = new Vec3(0.5, 1.0, 0.0);
   public float LAMP_SCALE = 1.0F;
   public boolean isLampActive = false;
   public static final EntityDataAccessor<ItemStack> LAMP_ITEM = SynchedEntityData.defineId(AllieEntity.class, EntityDataSerializers.ITEM_STACK);
   boolean isDefaultState = true;
   boolean stateFlag2 = false;

   public AllieEntity(EntityType<? extends AllieEntity> type, Level world) {
      super(type, world);
      this.setSize((float)LAMP_OFFSET.x, (float)LAMP_OFFSET.y);
   }

   public AllieEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.ALLIE.get(), world);
   }

   public AllieEntity(Level world, ItemStack lampItem) {
      this(world);
      this.entityDataManager.set(LAMP_ITEM, lampItem);
   }

   @Override
   public String getDisplayNameText() {
      return "Allie";
   }

   @Override
   public float getScaleFactor() {
      return 1.0F;
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 30.0);   // a genie: more than mortal (a player has 20)
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(LAMP_ITEM, ItemStack.EMPTY);
   }

   public boolean hasLampItem() {
      CustomData nbt = this.entityDataManager.get(LAMP_ITEM).get(DataComponents.CUSTOM_DATA);
      return nbt == null ? true : com.goonercraft.compat.OldModId.upgradeKeys(nbt.copyTag()).getIntOr("goonercraftRubs", 1) <= 1;   // her first time out of this lamp (upgradeKeys: lamps from before the rename)
   }

   public int wishesLeft() {
      return com.goonercraft.item.AlliesLampItem.wishesLeft(this.portItemTag());
   }

   private boolean wishSpent;

   /// SERVER: a wish was granted (rich or a scene): one of the lamp's 3 goes. Finds her lamp by her UUID in her
   /// summoner's inventory, so it counts even if he swapped hands meanwhile.
   private void spendWish() {
      this.wishSpent = true;
      UUID uuid = this.getInteractionPlayerUUID();
      Player player = uuid == null ? null : this.level().getPlayerByUUID(uuid);
      if (player == null) {
         return;
      }

      for (ItemStack stack : player.getInventory()) {
         if (stack.getItem() instanceof com.goonercraft.item.AlliesLampItem
            && this.getUUID().equals(com.goonercraft.compat.OldModId.upgradeKeys(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag())
               .read("goonercraftAllieId", net.minecraft.core.UUIDUtil.CODEC).orElse(null))) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack,
               tag -> com.goonercraft.compat.OldModId.upgradeKeys(tag).putInt(com.goonercraft.item.AlliesLampItem.WISHES_KEY, tag.getIntOr(com.goonercraft.item.AlliesLampItem.WISHES_KEY, 0) + 1));
            this.entityDataManager.set(LAMP_ITEM, stack.copy());
            return;
         }
      }
   }

   /**
    * SERVER: lifecycle guard — Allie only exists while summoned: she removes
    * herself when idle (NULL action) or when her interaction player leaves
    * the world.
    */
   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (this.getCurrentAction() == Action.NULL) {
         this.discard();
      }

      Action now = this.getCurrentAction();
      if (!this.wishSpent && (now == Action.RICH_FIRST_TIME || now == Action.RICH_NORMAL
         || now == Action.ALLIE_PREPARE_FIRST_TIME || now == Action.ALLIE_PREPARE_NORMAL)) {
         this.spendWish();
      }

      UUID uuid = this.getInteractionPlayerUUID();
      if (uuid != null) {
         Player player = this.level().getPlayerByUUID(uuid);
         if (player == null) {
            this.discard();
         }
      }
   }

   /// Client only.
   @Override
   public void onInteractionMenuClosed() {
      if (!this.stateFlag2) {
         this.isLampActive = true;
      }
   }

   /**
    * CLIENT: per-tick — drives the despawn animation (LAMP_SCALE shrinking,
    * uploads the inventory and locks movement at 0), opens the interaction
    * menu once when {@code isLampActive} is set, fires the portal-puff
    * particles and the one-shot spawn burst.
    */
   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.LAMP_SCALE != 1.0F && this.LAMP_SCALE != -69.0F && this.LAMP_SCALE <= 0.0F) {
         if (this.isControlledByLocalPlayer()) {
            PacketHandler.networkWrapper.sendToServer(new UploadInventoryToServerPacket2(this.getGirlId()));
            HandlePlayerMovement.setMovementLock(true);
         }

         this.LAMP_SCALE = -69.0F;
      }

      if (this.level().isClientSide()) {
         if (this.isLampActive) {
            this.openInteraction();
         }

         if (this.isDefaultState) {
            this.resetToDefaultState();
         }

         this.spawnRandomParticles();
      }
   }

   void spawnRandomParticles() {
      if (this.tickCount % 10 == 0) {
         int i = this.getRNG().nextInt(8);
         Vec3 offset = this.getCachedBoneOffset("tail" + i).add(this.getPositionVector());
         this.level()
            .addParticle(
               ParticleTypes.PORTAL,
               offset.x,
               offset.y,
               offset.z,
               this.getRNG().nextGaussian() * 0.01F,
               this.getRNG().nextGaussian() * 0.01F,
               this.getRNG().nextGaussian() * 0.01F
            );
      }
   }

   /// Client only.
   void resetToDefaultState() {
      this.isDefaultState = false;
      WorldUtils.spawnParticles(this.level(), ParticleTypes.PORTAL, this.getPositionVector(), 300, 0.75, 1.5);
   }

   /// Client only.
   void openInteraction() {
      this.openInteractionMenu(PortEntityClient.localPlayer());
      this.isLampActive = false;
   }

   /**
    * CLIENT: opens the interaction menu (once per activation) offering the
    * deepthroat, reverse-cowgirl and make-me-rich actions.
    */
   @Override
   public boolean openInteractionMenu(Player player) {
      this.stateFlag2 = false;
      // her wishes (rich and her scenes) are free while the lamp has some left; after that a genie works for gold
      // (allie.json prices) and the rich wish is gone. Talking is always free.
      List<com.goonercraft.scene.SceneDefinition> scenes = this.scenes().bookable(player);
      List<String> options = new ArrayList<>(scenes.stream().map(scene -> scene.menu).toList());
      if (this.wishesLeft() > 0) {
         options.add(0, "action.names.makemerichallie");
         openInventoryGui(player, this, options.toArray(String[]::new), false);
      } else {
         openInventoryGui(player, this, options.toArray(String[]::new), this.servicePrices(scenes), false);
      }

      return true;
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/allie/*.json` (deepthroat, reverse_cowgirl).
   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   /// CLIENT, `hook` of her scene files: the wish is used up - her lamp inventory goes back to the server (which
   /// takes her away). With server scenes the server does it itself ([#onServerSceneHook]).
   @Override
   protected void onSceneHook(String hook) {
      if ("give_back_inventory".equals(hook) && this.clientRunsScene()) {
         PacketHandler.networkWrapper.sendToServer(new UploadInventoryToServerPacket2(this.getGirlId()));
      }
   }

   /// SERVER, server scenes: `give_back_inventory` - what [UploadInventoryToServerPacket2] did: she is gone.
   @Override
   protected void onServerSceneHook(String hook) {
      if ("give_back_inventory".equals(hook)) {
         this.discard();
      }
   }

   /**
    * Guards the state machine: refuses re-entry into loop phases while the
    * cum animation plays and repositions the interacting player onto her
    * target position when the reverse-cowgirl starts (SERVER).
    */
   @Override
   public void setCurrentAction(Action action) {
      if (!this.scenes().blocks(action)) {
         if (!this.level().isClientSide() && action == Action.REVERSE_COWGIRL_START) {
            this.handleAllieOwner();
         }

         super.setCurrentAction(action);
      }
   }

   void handleAllieOwner() {
      Player player = this.getPlayerEntity();
      if (player != null) {
         Vec3 targetPos = this.getTargetPosition();
         player.teleportTo(targetPos.x, targetPos.y, targetPos.z);
      }
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "eyes":
            if (this.getCurrentAction() != Action.NULL || !this.getCurrentAction().autoBlink) {
               this.createAnimation("animation.allie.null", true, event);
            }
            break;
         case "movement":
            this.createAnimation("animation.allie.tail", true, event);
            break;
         case "action":
            if (this.scenes().animate(event)) {
               break;
            }

            switch (this.getCurrentAction()) {
               case SUMMON:
                  this.createAnimation("animation.allie.summon", false, event);
                  break;
               case SUMMON_NORMAL:
                  this.createAnimation("animation.allie.summon_normal", false, event);
                  break;
               case SUMMON_NORMAL_WAIT:
                  this.createAnimation("animation.allie.summon_normal_wait", true, event);
                  break;
               case SUMMON_WAIT:
                  this.createAnimation("animation.allie.summon_wait", true, event);
                  break;
               case ALLIE_PREPARE_FIRST_TIME:
                  this.createAnimation("animation.allie.deepthroat_prepare", false, event);
                  break;
               case ALLIE_PREPARE_NORMAL:
                  this.createAnimation("animation.allie.deepthroat_normal_prepare", false, event);
                  break;
               case RICH_FIRST_TIME:
                  this.createAnimation("animation.allie.rich", false, event);
                  break;
               case RICH_NORMAL:
                  this.createAnimation("animation.allie.rich_normal", false, event);
                  break;
               case SUMMON_SAND:
                  this.createAnimation("animation.allie.summon_sand", false, event);
                  break;
               default:
            }
      }

      return PlayState.CONTINUE;
   }

   /**
    * CLIENT: registers the controllers plus the sound listener driving the
    * summon dialogue, wish and the deepthroat/reverse-cowgirl scenes.
    * {@code deepthroat_prepareDone} dispatches the stored scene choice
    * ({@code GIRL_HAND_STATES}); {@code cowgirlSlowDone}/{@code cowgirlFastDone}
    * re-roll the loop variant counters; jump on {@code fastSwitch} toggles
    * the fast-continues variant; {@code cowgirl_cumDone}/
    * {@code deepthroat_cumDone} -&gt; {@code resetCameraAndPhysics()} +
    * inventory upload; {@code disappear} starts the despawn scale.
    */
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
            case "summonMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon1"));
               this.playSoundAtVolume(SoundHandler.GIRLS_ALLIE_SCAWY[0], 0.5F);
               break;
            case "summonMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon2"));
               this.playSound(SoundHandler.GIRLS_ALLIE_GIGGLE[this.getRNG().nextInt(4)]);
               break;
            case "summonMSG3":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon3"));
               break;
            case "summonMSG4":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon4"));
               this.playSound(SoundHandler.GIRLS_ALLIE_LIGHTBREATHING[2]);
               break;
            case "summonMSG5":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon5"));
               this.playSound(SoundHandler.GIRLS_ALLIE_HMPH[4]);
               break;
            case "summonMSG6":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon6"));
               this.playSound(SoundHandler.GIRLS_ALLIE_GIGGLE[3]);
               break;
            case "summonMSG7":
               this.sendChatMessage(PortFamilyFClient.format("allie.dialogue.summon7"));
               break;
            case "summonMSG8":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.summon8"));
               this.playRandomSound(SoundHandler.GIRLS_ALLIE_HUH);
               if (this.isControlledByLocalPlayer()) {
                  this.openInteractionMenu(this.interactionPlayer());
               }
               break;
            case "summonDone":
               this.setCurrentAction(Action.SUMMON_WAIT);
               break;
            case "deepthroat_prepareMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.hihi"));
               this.playRandomSound(SoundHandler.GIRLS_ALLIE_GIGGLE);
               break;
            case "deepthroat_prepareMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.boys"));
               this.playSound(SoundHandler.GIRLS_ALLIE_SIGH[0]);
               break;
            case "scream":
               this.playRandomSound(SoundHandler.MISC_SCREAM);
               break;
            case "blackscreen":
               if (this.isControlledByLocalPlayer()) {
                  SceneFadeOverlay.enableInteraction();
               }
               break;
            case "deepthroat_prepareDone":
               if (this.isControlledByLocalPlayer()) {
                  String chosen = this.entityDataManager.get(GIRL_HAND_STATES);   // her scene or a community pack variant of it
                  String base = this.scenes().baseName(chosen);
                  if ("reverse_cowgirl".equals(base)) {
                     this.setXRot(30.0F);
                     this.scenes().start(chosen);
                  } else {
                     this.scenes().start("deepthroat".equals(base) ? chosen : "deepthroat");
                     PacketHandler.networkWrapper.sendToServer(new KoboldStatePacket(this.getGirlId(), this.getInteractionPlayerUUID(), false, true));
                     this.cameraYaw = this.getYRot() + 180.0F;
                     this.positionPlayerRelative(0.0, 0.0, 1.35F, 0.0F, 30.0F);
                     HornyMeterHud.resetHornyMeter();
                  }
               }
               break;
            case "summon_normalMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.sup"));
               this.playSound(SoundHandler.GIRLS_ALLIE_GIGGLE[this.getRNG().nextInt(4)]);
               break;
            case "summon_normalMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.youhave"));
               break;
            case "summon_normalMSG3":
               switch (this.wishesLeft()) {
                  case 3 -> this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.3wishes"));
                  case 2 -> this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.2wishes"));
                  case 1 -> this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.1wish"));
                  default -> this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.nowishes"));
               }

               this.playSound(SoundHandler.GIRLS_ALLIE_HMPH[4]);
               break;
            case "summon_normalMSG4":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.so"));
               break;
            case "summon_normalMSG5":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.tellme"));
               this.playRandomSound(SoundHandler.GIRLS_ALLIE_HUH);
               break;
            case "summon_normalDone":
               this.setCurrentAction(Action.SUMMON_NORMAL_WAIT);
               if (this.isControlledByLocalPlayer()) {
                  this.openInteractionMenu(PortEntityClient.localPlayer());
               }
               break;
            case "deepthroat_normal_prepareMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.alright"));
               this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_ALLIE_GIGGLE));
               break;
            case "rich_MSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.wishgranted"));
               this.playSound(SoundHandler.randomSound(SoundHandler.MISC_PLOB));
               if (this.isControlledByLocalPlayer()) {
                  PacketHandler.networkWrapper.sendToServer(new MakeRichWishPacket(this.getPositionVector()));
               }
               break;
            case "disappear":
               this.LAMP_SCALE = 0.99F;
               break;
            case "summon_sandMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "allie.dialogue.nooo"));
               this.playSound(SoundHandler.GIRLS_ALLIE_SCAWY[2]);
               break;
            case "summon_sandMSG2":
               if (this.isLocalPlayerNearby()) {
                  this.broadcastChatAround(PortFamilyFClient.format("allie.dialogue.phobia"), true);
               }
               break;
         }
      };
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

   /// Custom data of the item this entity was created from (old `getTagCompound()`; empty when there is none).
   private CompoundTag portItemTag() {
      CustomData data = this.entityDataManager.get(LAMP_ITEM).get(DataComponents.CUSTOM_DATA);
      return data == null ? new CompoundTag() : data.copyTag();
   }

   @Override
   public void doAction(String action, UUID uuid) {
      this.stateFlag2 = true;
      if ("action.names.makemerichallie".equals(action)) {
         this.setCurrentAction(this.hasLampItem() ? Action.RICH_FIRST_TIME : Action.RICH_NORMAL);
      } else {
         SceneDefinition scene = this.scenes().byMenu(action);
         this.changeDataParameterFromClient("animationFollowUp", scene == null ? "deepthroat" : GirlScenes.name(scene));
         this.setCurrentAction(this.hasLampItem() ? Action.ALLIE_PREPARE_FIRST_TIME : Action.ALLIE_PREPARE_NORMAL);
      }
   }

}
