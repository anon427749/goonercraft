package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamiliesDClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.api.IEllie;
import com.goonercraft.item.LunaRodItem;
import com.goonercraft.networking.CatActivateFishingPacket;
import com.goonercraft.networking.CatEatingDonePacket;
import com.goonercraft.networking.CatThrowAwayItemPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.SendChatMessagePacket;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SendGirlToSexPacket;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.SceneDebug;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.IBeddableSexGirl;
import java.util.HashSet;
import com.goonercraft.scene.SceneDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Luna NPC — the catgirl who fishes, eats, and has touch-boobs and sitting
 * cowgirl scenes.
 * <p>
 * <b>Scene entry</b> (shared with Jenny/Bia/Kobold): client {@code doAction}
 * sets {@code animationFollowUp} (GIRL_HAND_STATES) via
 * {@code ChangeDataParameterPacket} and sends {@code KoboldStatePacket}; the
 * server calls {@code setDismounted()} ({@link #lerpingToTarget}), then
 * {@link #updateAITasks()} lerps her to {@code TARGET_POS} for ~40 ticks
 * ({@code dismountLerpTicks} counter), anchors her and calls {@link #startChosenScene()}:
 * touch_boobs -> PAYMENT (fish!) -> TOUCH_BOOBS_INTRO; sex ->
 * PAYMENT -> {@code SendGirlToSexPacket} + full {@code ResetGirlPacket}
 * (jar-faithful order) -&gt; {@link #goToSexBed()} walks her to the nearest
 * bed ({@link #walkingToBed}/{@code bedWalkTicks}), anchors, enters {@link Action#WAIT_CAT},
 * and {@link #handleNearbyPlayer()} starts COWGIRL_SITTING_INTRO once the
 * player stands within 1.25 blocks (25-tick counter {@code playerNearbyTicks}).
 * <p>
 * <b>Idle behavior:</b> without a master/interaction she periodically fishes
 * (finds water via {@link #findFishingSpot()}, casts her rod, may eat the
 * catch; {@link #fishingHook} is the hook entity, {@link #hookRemovalTime} schedules its removal).
 * <p>
 * <b>Pitfalls:</b>
 * <ul>
 *   <li>The dismount/bed lerps MUST use
 *       {@code RotationHelper.lerpVec3d(pos, target, 40 - counter)} (INT
 *       step variant) — the double variant flings her and she vanishes.</li>
 *   <li>{@link #readEntityFromNBT} forcing {@code setNoGravity(false)} on
 *       load is an invented (non-jar) band-aid; keep only if the float-on-
 *       reload symptom reappears.</li>
 *   <li>Data-parameter IDs 118-121 on this hierarchy are explicit — never
 *       renumber (see {@code BaseGirlEntity} class doc).</li>
 * </ul>
 */
public class LunaEntity extends AbstractGirlNpcEntity implements IEllie, IBeddableSexGirl {
   public ItemStack fishingRod = new ItemStack(LunaRodItem.LUNA_ROD);
   public static final EntityDataAccessor<Float> yFlag = SynchedEntityData.defineId(LunaEntity.class, EntityDataSerializers.FLOAT);
   public static final EntityDataAccessor<ItemStack> ROD_SLOT_ITEM = SynchedEntityData.defineId(LunaEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<Boolean> IS_ROD_CAST = SynchedEntityData.defineId(LunaEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<ItemStack> CAUGHT_ITEM = SynchedEntityData.defineId(LunaEntity.class, EntityDataSerializers.ITEM_STACK);
   @Nullable
   public LunaHookEntity fishingHook;
   public float caughtItemScale = 1.0F;
   public float zFlag = 0.0F;
   int fishingIdleTimer = 8000;
   public boolean lerpingToTarget = false;
   int dismountLerpTicks = 0;
   boolean walkingToBed = false;
   int bedWalkTicks = 0;
   int playerNearbyTicks = 0;
   /// Both sides: who right-clicked her while she waits (WAIT_CAT); his click starts the scene
   /// ([#handleNearbyPlayer]), walking into her no longer does.
   UUID waitClicker;
   public BlockPos fishingSpot;
   int fishingSpotDepth = 0;
   int fishingSpotSwitchCounter = 0;
   long hookRemovalTime = 0L;
   boolean inBedScene = false;
   Path fishingPath = null;
   int fishingRounds = 0;
   HashSet<BlockPos> usedFishingSpots = new HashSet<>();
   boolean playIdle2 = false;

   public LunaEntity(EntityType<? extends LunaEntity> type, Level world) {
      super(type, world);
      this.slashSwordRot = 230;
      this.stabSwordRot = 150;
      this.holdBowRot = 320;
      this.swordOffsetStab = new Vec3(0.0, -0.05999999718368053, 0.10000001192092894);
      if (this.inventory.getStackInSlot(0) == ItemStack.EMPTY) {
         this.inventory.setStackInSlot(0, new ItemStack(Items.IRON_AXE));
      }

      if (this.inventory.getStackInSlot(6) == ItemStack.EMPTY) {
         this.inventory.setStackInSlot(6, new ItemStack(Items.FISHING_ROD));
      }
   }

   public LunaEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.LUNA.get(), world);
   }

   @Override
   public String getDisplayNameText() {
      return "Luna";
   }

   /// Her animations are the cat's (`animations/cat/`).
   @Override
   public String animationFolder() {
      return "cat";
   }

   /// Her voice for a marker key (`"GIGGLE"`, `"MOAN"`, ...), only the keys her own switch below actually uses.
   /// Luna's own answer is always non-null. A Luna-rig daughter (e.g. `JennyChildEntity`) overrides this to return
   /// her mother's array where the mother has one, `super.voice(key)` (Luna's) where she has some voice but not
   /// that key, or null for every key when her mother has none at all (no borrowed voice, per the user: no voice
   /// means no voice) - [#playVoice]/[#playVoiceAt] below silently skip a null answer instead of crashing on it.
   protected SoundEvent[] voice(String key) {
      return switch (key) {
         case "CUTENYA" -> SoundHandler.GIRLS_LUNA_CUTENYA;
         case "GIGGLE" -> SoundHandler.GIRLS_LUNA_GIGGLE;
         case "HAPPYOH" -> SoundHandler.GIRLS_LUNA_HAPPYOH;
         case "HMPH" -> SoundHandler.GIRLS_LUNA_HMPH;
         case "HORNINYA" -> SoundHandler.GIRLS_LUNA_HORNINYA;
         case "HUH" -> SoundHandler.GIRLS_LUNA_HUH;
         case "LIGHTBREATHING" -> SoundHandler.GIRLS_LUNA_LIGHTBREATHING;
         case "MMM" -> SoundHandler.GIRLS_LUNA_MMM;
         case "MOAN" -> SoundHandler.GIRLS_LUNA_MOAN;
         case "OUU" -> SoundHandler.GIRLS_LUNA_OUU;
         case "OWO" -> SoundHandler.GIRLS_LUNA_OWO;
         case "SINGING" -> SoundHandler.GIRLS_LUNA_SINGING;
         default -> throw new IllegalArgumentException("unknown voice key " + key);
      };
   }

   /// Plays a random sound of [#voice](key), or nothing if she has none for it.
   private void playVoice(String key) {
      SoundEvent[] sounds = this.voice(key);
      if (sounds != null) {
         this.playRandomSound(sounds);
      }
   }

   /// Plays [#voice](key)`[index]`, or nothing if she has none for it (or not that many variants).
   private void playVoiceAt(String key, int index) {
      SoundEvent[] sounds = this.voice(key);
      if (sounds != null && index < sounds.length) {
         this.playSound(sounds[index]);
      }
   }

   /// Plays a non repeating variant of [#voice]`("MOAN")`, or nothing if she has no moan at all.
   private void playMoanVariant() {
      SoundEvent[] sounds = this.voice("MOAN");
      if (sounds != null) {
         this.playSound(SoundHandler.randomSound(sounds));
      }
   }

   @Override
   public float getScaleFactor() {
      return -0.2F;
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(yFlag, 0.0F);
      this.entityDataManager.register(ROD_SLOT_ITEM, ItemStack.EMPTY);
      this.entityDataManager.register(IS_ROD_CAST, false);
      this.entityDataManager.register(CAUGHT_ITEM, ItemStack.EMPTY);
   }

   @Override
   public void onArriveHome() {
      this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.newhome"));
      this.playVoice("OWO");
   }

   @Override
   public void setCurrentAction(Action action) {
      if (this.getCurrentAction() != Action.COWGIRL_SITTING_CUM || action != Action.COWGIRL_SITTING_SLOW && action != Action.COWGIRL_SITTING_FAST) {
         if (this.getCurrentAction() != Action.TOUCH_BOOBS_CUM || action != Action.TOUCH_BOOBS_FAST && action != Action.TOUCH_BOOBS_SLOW) {
            super.setCurrentAction(action);
         }
      }
   }

   @Override
   public void setDismounted() {
      this.lerpingToTarget = true;
   }

   @Override
   public float portEyeHeight() {
      return 1.34F;
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (Action.WAIT_CAT.equals(this.getCurrentAction())) {
         if (hand == InteractionHand.MAIN_HAND && player.distanceTo(this) <= 6.0F) {
            this.waitClicker = player.getUUID();   // waiting for him: his right-click starts it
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

      if (this.level().isClientSide() && !this.openInteractionMenu(player)) {
         this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.busy"));
      }

      return true;
   }

   /// A headpat, then her scenes (`data/goonercraft/scenes/luna/*.json`, fish prices in her character file).
   @Override
   public boolean openInteractionMenu(Player player) {
      List<SceneDefinition> scenes = this.scenes().bookable(player);
      List<String> options = new ArrayList<>(scenes.stream().map(scene -> scene.menu).toList());
      List<ItemStack> rewards = new ArrayList<>(scenes.stream().map(scene -> this.scenes().service(scene).price()).toList());
      options.add(0, "action.names.headpat");   // first: head pat, then her scenes (touch boobs, sex)
      rewards.add(0, null);
      onPlayerApproach(player, this, options.toArray(String[]::new), rewards.toArray(ItemStack[]::new));
      return true;
   }

   /// Client only.
   protected static void onPlayerApproach(Player player, BaseGirlEntity girl, String[] options, ItemStack[] rewards) {
      BaseGirlEntity.openInventoryGui(player, girl, options, rewards, true);
   }

   public void setHeldItemStack(ItemStack stack) {
      this.entityDataManager.set(CAUGHT_ITEM, stack);
   }

   @Override
   public void reinitTasks() {
      this.wanderGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(5, this.watchClosestGirlGoal);
      this.tasks.addTask(5, this.wanderGoal);
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (!this.hasMaster()) {
         this.getEntityAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(1.0);
      } else {
         this.getEntityAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.5);
      }

      // `inBedScene` (on the way to / in a bed scene) was never cleared in the original, so she stopped fishing for good after
      // her first bed scene - clear it once the scene is over (back to NULL, free, nobody with her)
      if (this.inBedScene && !this.walkingToBed && this.getCurrentAction() == Action.NULL && !this.isAnchored() && this.getInteractionPlayerUUID() == null) {
         this.inBedScene = false;
      }

      this.handleFishingPath();
      this.handleFishingIdle();
      this.entityDataManager.set(IS_ROD_CAST, this.fishingHook != null && this.entityDataManager.get(CAUGHT_ITEM).isEmpty());
      if (this.hookRemovalTime == this.level().getGameTime() && this.fishingHook != null) {
         this.fishingHook.discard();
         this.fishingHook = null;
      }

      if (this.walkingToBed) {
         double dist = this.getTargetPosition().distanceTo(this.getPositionVector());
         if (!(dist < 0.5) && this.bedWalkTicks <= 200 && !this.bedUnreachable(this.bedWalkTicks)) {
            if (++this.bedWalkTicks == 60 || this.bedWalkTicks == 120) {
               SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna: walking to bed bedWalkTicks=%d dist=%.2f", this.bedWalkTicks, dist);
               this.getNavigator().stop();
               this.getNavigator().moveTo(this.getTargetPosition().x, this.getTargetPosition().y, this.getTargetPosition().z, 0.2);
            }
         } else {
            SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna: arrived at bed, WAIT_CAT (dist=%.2f bedWalkTicks=%d)", dist, this.bedWalkTicks);
            this.walkingToBed = false;
            this.bedWalkTicks = 0;
            this.entityDataManager.set(IS_ANCHORED, true);
            this.noPhysics = true;
            this.setNoGravity(true);
            this.setDeltaMovement(0.0, 0.0, 0.0);
            String chosen = this.entityDataManager.get(GIRL_HAND_STATES);   // a community pack scene goes to bed like sex
            this.scenes().start("sex".equals(this.scenes().baseName(chosen)) ? chosen : "sex");
         }
      }

      if (this.lerpingToTarget) {
         this.dismountLerpTicks++;
         if (!this.getPositionVector().equals(this.getTargetPosition()) && this.dismountLerpTicks <= 40) {
            this.setYRot(this.getYawRotation());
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

            this.entityDataManager.set(IS_ANCHORED, true);
            this.getNavigator().stop();
            this.startChosenScene();
         }
      }

      this.syncHeldItem();
      this.entityDataManager.set(ROD_SLOT_ITEM, this.inventory.getStackInSlot(6));
   }

   void syncHeldItem() {
      ItemStack heldItem = this.fishingRod;
      ItemStack syncedItem = this.entityDataManager.get(ROD_SLOT_ITEM);
      if (!syncedItem.isEmpty()) {
         ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(syncedItem);
         EnchantmentHelper.setEnchantments(heldItem, enchantments);
      }
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (Action.WAIT_CAT.equals(this.getCurrentAction())) {
         this.handleNearbyPlayer();
      } else {
         this.playerNearbyTicks = 0;
         this.waitClicker = null;
      }
   }

   void handleNearbyPlayer() {
      // the player who right-clicked her (not whoever walks into her), still near
      Player player = this.waitClicker == null ? null : this.level().getPlayerByUUID(this.waitClicker);
      if (player != null) {
         if (player.distanceTo(this) <= 6.0F) {
            if (this.playerNearbyTicks % 10 == 0) {
               SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna.handleNearbyPlayer remote=%s playerNearbyTicks=%d playerDist=%.2f", this.level().isClientSide(), this.playerNearbyTicks, player.distanceTo(this));
            }
            if (this.level().isClientSide()) {
               this.setFishingLevelFor(player, this.playerNearbyTicks);
            } else if (this.playerNearbyTicks == 25) {
               SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna.handleNearbyPlayer SERVER: ab==25 -> COWGIRL_SITTING_INTRO");
               this.setInteractionPlayerUUID(player.getUUID());
               player.moveRelative(0.0F, Vec3.ZERO);
               PortFamiliesD.setPositionAndUpdate(player, this.getPositionVector().x, this.getPositionVector().y, this.getPositionVector().z);
               this.setCurrentAction(this.scenes().nextAction(Action.WAIT_CAT));
               player.setYHeadRot(this.getYawRotation() + 180.0F);
               player.setYRot(this.getYawRotation() + 180.0F);
               player.yRotO = this.getYawRotation() + 180.0F;
               this.cameraYaw = this.getYawRotation() + 180.0F;
               this.positionPlayerRelative(0.0, -0.075F, -0.7109375, 0.0F, 0.0F);
               this.entityDataManager.set(OUTFIT_INDEX, 0);
            }

            this.playerNearbyTicks++;
         }
      }
   }

   /// Client only.
   void setFishingLevelFor(Player player, int level) {
      if (level == 0) {
         Player localPlayer = PortEntityClient.localPlayer();
         if (player.getUUID().equals(localPlayer.getUUID())) {
            SceneFadeOverlay.enableInteraction();
            localPlayer.setDeltaMovement(0.0, 0.0, 0.0);
            HandlePlayerMovement.setMovementLock(false);
         }
      }

      if (level == 25) {
         Player localPlayer = PortEntityClient.localPlayer();
         if (player.getUUID().equals(localPlayer.getUUID())) {
            PortFamiliesDClient.thirdPersonFront();
         }
      }
   }

   @Override
   public boolean portWalkingToScene() {
      return this.walkingToBed;
   }

   @Override
   public void goToSexBed() {
      this.entityDataManager.set(IS_ANCHORED, false);
      this.setCurrentAction(Action.NULL);
      this.inBedScene = true;
      BlockPos bedPos = this.getNearestBed(this.getPosition());
      if (bedPos == null) {
         this.playVoice("GIGGLE");
         PacketHandler.networkWrapper
            .sendToAllAround(
               new SendChatMessagePacket(
                  "<" + this.getDisplayNameText() + "> " + com.goonercraft.entity.GirlVoice.pick(this, "No bed nearby. Mrr. I already ate the fish, though.", "No bed, landlubber. Fish is eaten. No refunds.", "Mrr. No bed here. The fish was good, though."), this.portDimension(), this.getGirlId()
               ),
               this.getTargetNetworkPoint()
            );
      } else {
         Vec3 bedVec = new Vec3(bedPos.getX(), bedPos.getY(), bedPos.getZ());
         int[] yaws = new int[]{0, 180, -90, 90};
         Vec3[][] offsets = new Vec3[][]{
            {new Vec3(0.5, 0.0, -0.5), new Vec3(0.0, 0.0, -1.0)},
            {new Vec3(0.5, 0.0, 1.5), new Vec3(0.0, 0.0, 1.0)},
            {new Vec3(-0.5, 0.0, 0.5), new Vec3(-1.0, 0.0, 0.0)},
            {new Vec3(1.5, 0.0, 0.5), new Vec3(1.0, 0.0, 0.0)}
         };
         int bestIndex = -1;

         for (int i = 0; i < offsets.length; i++) {
            Vec3 offsetVec = bedVec.add(offsets[i][1]);
            if (this.level().getBlockState(BlockPos.containing(offsetVec.x, offsetVec.y, offsetVec.z)).getBlock()
               == Blocks.AIR) {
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

         if (bestIndex == -1) {
            this.playVoice("GIGGLE");
            this.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(this, "Bed's boxed in. Fish is eaten. Mrr, no refunds.", "Can't reach the bed. Clear a side, landlubber.", "Mrr. Bed's blocked. The fish stays eaten."));
            return;
         }

         Vec3 bedOffset = bedVec.add(offsets[bestIndex][0]);
         this.setYawRotation(yaws[bestIndex]);
         this.setTargetPosition(new Vec3(bedOffset.x, bedOffset.y, bedOffset.z));
         this.cameraYaw = this.getYawRotation();
         this.getNavigator().stop();
         this.getNavigator().moveTo(bedOffset.x, bedOffset.y, bedOffset.z, 0.2);
         this.walkingToBed = true;
         this.bedWalkTicks = 0;
      }
   }

   public void dropHeldItem() {
      ItemEntity item = new ItemEntity(this.level(), this.getX(), this.getY(), this.getZ(), this.entityDataManager.get(CAUGHT_ITEM));
      Vec3 throwVec = VectorMath.rotateByYaw(new Vec3(0.0, 0.2F + Math.random() * 0.1F, -0.2F + Math.random() * -0.1F), this.getYRot());
      item.setDeltaMovement(throwVec.x, throwVec.y, throwVec.z);
      this.level().addFreshEntity(item);
      this.entityDataManager.set(CAUGHT_ITEM, ItemStack.EMPTY);
   }

   public void clearFishingState() {
      this.fishingSpot = null;
      this.fishingSpotDepth = 0;
      this.fishingSpotSwitchCounter = 0;
      this.entityDataManager.set(IS_ANCHORED, false);
      this.entityDataManager.set(CAUGHT_ITEM, ItemStack.EMPTY);
      this.setSilent(false);
      this.setCurrentAction(Action.NULL);
      if (this.fishingHook != null) {
         this.fishingHook.discard();
         this.fishingHook = null;
      }

      if (this.getInteractionPlayerUUID() == null) {
         this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
         this.tasks.addTask(5, this.watchClosestGirlGoal);
         if (!this.hasMaster()) {
            this.wanderGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
            this.tasks.addTask(5, this.wanderGoal);
         }
      }
   }

   public void onFishingTick() {
      this.clearFishingState();
      if (++this.fishingRounds >= 3) {
         this.fishingRounds = 0;
         this.fishingIdleTimer = 0;
      }
   }

   void handleFishingIdle() {
      if (!this.hasMaster() && this.getInteractionPlayerUUID() == null && !this.inBedScene) {
         if (!(++this.fishingIdleTimer < 1200.0F)) {
            if (this.fishingHook != null && this.fishingHook.lureTimer == 15) {
               ((LunaRodItem)this.fishingRod.getItem()).castFishingRod(this.level(), this, InteractionHand.MAIN_HAND);
               this.hookRemovalTime = this.level().getGameTime() + 20L;
               ItemStack heldItem = this.entityDataManager.get(CAUGHT_ITEM);
               if (!heldItem.isEmpty()) {
                  if (heldItem.has(DataComponents.FOOD)) {
                     this.setCurrentAction(Action.FISHING_EAT);
                  } else {
                     this.setCurrentAction(Action.FISHING_THROW_AWAY);
                  }
               }
            }

            if (!this.getCurrentAction().toString().toLowerCase().contains("fishing")) {
               this.findFishingSpot();
               this.handleFishingMove();
            }

            if (this.fishingSpot != null && this.fishingPath == null && this.getNavigator().getPath() == null && !this.isInWater() && this.onGround()) {
               this.level()
                  .clip(
                     new ClipContext(
                        this.getPositionVector().add(0.0, this.getEyeHeight(), 0.0),
                        new Vec3(this.fishingSpot.getX(), this.fishingSpot.getY(), this.fishingSpot.getZ()),
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.ANY,
                        this
                     )
                  );
               this.setSilent(true);
               if (this.wanderGoal != null) {
                  this.tasks.removeTask(this.wanderGoal);
                  this.wanderGoal = null;
               }

               if (this.watchClosestGirlGoal != null) {
                  this.tasks.removeTask(this.watchClosestGirlGoal);
                  this.watchClosestGirlGoal = null;
               }

               if (this.getCurrentAction() == Action.NULL) {
                  this.setCurrentAction(Action.FISHING_START);
                  this.setTargetPosition(this.getPositionVector());
                  this.entityDataManager.set(IS_ANCHORED, true);
                  this.setYawRotation(
                     (float)Math.atan2(this.getZ() - this.fishingSpot.getZ(), this.getX() - this.fishingSpot.getX()) * (float) (180.0 / Math.PI)
                        + 90.0F
                  );
               }
            } else {
               this.fishingPath = this.getNavigator().getPath();
            }
         }
      } else {
         if (this.entityDataManager.get(IS_ROD_CAST)) {
            this.clearFishingState();
         }
      }
   }

   public void addCaughtItem() {
      this.usedFishingSpots.add(this.fishingSpot);
      this.clearFishingState();
   }

   void handleFishingMove() {
      if (this.fishingSpot != null) {
         PathNavigation navigator = this.getNavigator();
         navigator.moveTo(this.fishingSpot.getX(), this.fishingSpot.getY(), this.fishingSpot.getZ(), 0.35F);
         Path path = navigator.getPath();
         if (path != null) {
            if (path.getNodeCount() > path.getNextNodeIndex() + 1) {
               Node nextPoint = path.getNode(path.getNextNodeIndex() + 1);
               Node finalPoint = path.getNode(path.getNodeCount() - 1);
               Vec3 finalVec = new Vec3(finalPoint.x, finalPoint.y, finalPoint.z);
               BlockPos pos = new BlockPos(nextPoint.x, nextPoint.y, nextPoint.z);
               if (this.getPositionVector().distanceTo(finalVec) < 0.75) {
                  navigator.stop();
                  this.setPosition(finalVec.x, finalVec.y, finalVec.z);
               }

               if (this.level().getBlockState(pos.offset(0, 1, 0)).getBlock() == Blocks.WATER) {
                  navigator.stop();
               }

               if (this.level().getBlockState(pos).getBlock() == Blocks.WATER) {
                  navigator.stop();
               }

               if (this.level().getBlockState(pos.offset(0, -1, 0)).getBlock() == Blocks.WATER) {
                  navigator.stop();
               }
            }
         }
      }
   }

   void findFishingSpot() {
      int attempts = 0;
      BlockPos spot = null;
      int bestDepth = 0;
      // 1.12 SWAMPLAND and MUTATED_SWAMPLAND are both SWAMP now; STONE_BEACH is STONY_SHORE.
      HashSet<Biome> biomes = PortFamiliesD.biomes(
         this.level(), Biomes.RIVER, Biomes.OCEAN, Biomes.DEEP_OCEAN, Biomes.BEACH, Biomes.STONY_SHORE, Biomes.SWAMP
      );

      while (++attempts < 50) {
         BlockPos candidate = this.findNearestStructureBlock(
            this.getPosition(),
            attempts + 1,
            Blocks.WATER,
            60,
            10,
            biomes
         );
         if (candidate == null) {
            break;
         }

         while (this.level().getBlockState(candidate.offset(0, 1, 0)).getBlock() == Blocks.WATER) {
            candidate = candidate.offset(0, 1, 0);
         }

         int depth = 1;

         for (BlockPos probe = candidate; this.level().getBlockState(probe.offset(0, -1, 0)).getBlock() == Blocks.WATER; depth++) {
            probe = probe.offset(0, -1, 0);
         }

         if (!this.usedFishingSpots.contains(candidate)) {
            if (spot == null) {
               spot = candidate;
               bestDepth = depth;
            } else if (depth > bestDepth) {
               spot = candidate;
               bestDepth = depth;
               if (bestDepth >= 6) {
                  break;
               }
            }
         }
      }

      if (spot != null) {
         if (this.fishingSpot == null || this.fishingSpotDepth < bestDepth) {
            this.fishingSpot = spot;
            this.fishingSpotDepth = bestDepth;
         }

         if (this.fishingSpot.equals(spot)) {
            this.fishingSpotSwitchCounter = 0;
         } else if (++this.fishingSpotSwitchCounter > 20) {
            this.fishingSpot = spot;
            this.fishingSpotDepth = bestDepth;
         }
      }
   }

   void handleFishingPath() {
      Path path = this.getNavigator().getPath();
      if (path != null) {
         Node finalPoint = path.getEndNode();
         Node targetPoint = new Node(
            ThreadNames.roundToInt(this.getX()), ThreadNames.roundToInt(this.getY()), ThreadNames.roundToInt(this.getZ())
         );
         if (finalPoint != null) {
            this.entityDataManager.set(yFlag, finalPoint.distanceTo(targetPoint));
         }
      }
   }

   @Override
   public void doAction(String action, UUID uuid) {
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna.doAction %s player=%s (remote=%s)", action, uuid, this.level().isClientSide());
      super.doAction(action, uuid);
      SceneDefinition scene = this.scenes().byMenu(action);
      String chosen = scene == null ? "" : GirlScenes.name(scene);   // her scene or a community pack variant of it
      String base = this.scenes().baseName(chosen);
      if ("action.names.touchboobs".equals(action) || "touch_boobs".equals(base)) {
         this.setInteractionPlayerUUID(uuid);
         this.triggerActionSync(true, true, uuid);
         this.changeDataParameterFromClient("animationFollowUp", scene == null ? "touch_boobs" : chosen);
         this.changeDataParameterFromClient("currentModel", "0");
         HandlePlayerMovement.setMovementLock(false);
      }

      if ("action.names.sex".equals(action) || "sex".equals(base)) {
         this.setInteractionPlayerUUID(uuid);
         this.triggerActionSync(true, true, uuid);
         this.changeDataParameterFromClient("animationFollowUp", scene == null ? "sex" : chosen);
         HandlePlayerMovement.setMovementLock(false);
      }

      if ("action.names.headpat".equals(action)) {
         this.setInteractionPlayerUUID(uuid);
         this.triggerActionSync(true, true, uuid);
         HandlePlayerMovement.setMovementLock(false);
         this.changeDataParameterFromClient("animationFollowUp", "headpat");
      }
   }

   /// Scene steps and markers are in `data/goonercraft/scenes/luna/*.json` (sex, touch_boobs).
   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   /// Where the partner sits in her sitting-cowgirl loops (`hook` effects of `sex.json`).
   @Override
   protected void onSceneHook(String hook) {
      if (!this.isControlledByLocalPlayer()) {
         return;
      }

      Vec3 offset = switch (hook) {
         case "partner_to_slow" -> new Vec3(0.0, -0.075F, -0.7109375);
         case "partner_to_fast" -> new Vec3(0.0, -0.160625, -0.9925);
         default -> null;
      };
      if (offset != null) {
         Vec3 rotated = VectorMath.rotateByYaw(offset, this.getYawRotation() + 180.0F);
         PortEntityClient.localPlayer().setPos(this.getTargetPosition().x + rotated.x, this.getTargetPosition().y + rotated.y, this.getTargetPosition().z + rotated.z);
      }
   }

   @Override
   protected void startChosenScene() {
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna.U() handState=%s action=%s remote=%s", this.entityDataManager.get(GIRL_HAND_STATES), this.getCurrentAction(), this.level().isClientSide());
      String chosen = this.entityDataManager.get(GIRL_HAND_STATES);
      switch (this.scenes().baseName(chosen)) {
         case "touch_boobs":
            if (this.getCurrentAction() != Action.PAYMENT && !this.servesFree()) {
               this.setCurrentAction(Action.PAYMENT);
               return;
            }

            this.scenes().start(chosen);
            break;
         case "sex":
            // paid by a horny potion: no PAYMENT step, straight to the bed
            if (this.getCurrentAction() != Action.PAYMENT && !this.servesFree()) {
               this.setCurrentAction(Action.PAYMENT);
            } else {
               PacketHandler.networkWrapper.sendToServer(new SendGirlToSexPacket(this.getGirlId()));
               PacketHandler.networkWrapper.sendToServer(new ResetGirlPacket(this.getGirlId()));
            }

            return;
         case "headpat":
            this.setCurrentAction(Action.HEAD_PAT);
      }

      if (this.level().isClientSide()) {
         this.changeDataParameterFromClient("animationFollowUp", "");
      } else {
         this.entityDataManager.set(GIRL_HAND_STATES, "");
      }
   }

   @Override
   protected void playHurtSound(DamageSource source) {
      this.playVoice("OUU");
   }

   @Nullable
   @Override
   protected SoundEvent getDeathSound() {
      if (this.getRNG().nextFloat() * 100.0F > 95.0F) {
         return SoundHandler.GIRLS_ALLIE_SCAWY[2];
      }

      SoundEvent[] sounds = this.voice("OUU");
      return sounds == null ? null : sounds[12];
   }

   /// Old `applyEntityAttributes()`.
   public static AttributeSupplier.Builder createAttributes() {
      return AbstractGirlNpcEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 16.0)   // a cat girl: a little frailer than a person (a player has 20)
         .add(Attributes.MOVEMENT_SPEED, 1.0);
   }

   @Override
   protected float getJumpUpwardsMotion() {
      return this.isInWater() ? 1.0F : 0.5F;
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      switch (event.getController().getName()) {
         case "eyes":
            if (this.getCurrentAction() != Action.NULL) {
               this.createAnimation("animation.cat.null", true, event);
            } else {
               this.createAnimation("animation.cat.blink", true, event);
            }
            break;
         case "movement":
            if (this.getCurrentAction() != Action.NULL) {
               this.createAnimation("animation.cat.null", true, event);
            } else if (this.isRiding()) {
               this.createAnimation("animation.cat.sit", true, event);
            } else if (Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ()) > 0.0) {
               if (this.onGround() && Math.abs(Math.abs(this.yo) - Math.abs(this.getY())) < 0.1F) {
                  this.createAnimation(this.entityDataManager.get(yFlag) < 3.0F ? "animation.cat.walk" : "animation.cat.run", true, event);
               } else {
                  this.createAnimation("animation.cat.fly", true, event);
               }

               this.setYRot(this.yHeadRot);
            } else {
               this.createAnimation("animation.cat.idle" + (this.playIdle2 ? "2" : ""), true, event);
            }
            break;
         case "action":
            if (this.scenes().animate(event)) {
               break;
            }

            switch (this.getCurrentAction()) {
               case NULL:
                  this.createAnimation("animation.cat.null", true, event);
                  break;
               case ATTACK:
                  this.createAnimation("animation.cat.attack" + this.nextAttack, false, event);
                  break;
               case RIDE:
               case SIT:
                  this.createAnimation("animation.cat.sit", true, event);
                  break;
               case BOW:
                  this.createAnimation("animation.cat.bowcharge", false, event);
                  break;
               case THROW_PEARL:
                  this.createAnimation("animation.cat.throwpearl", true, event);
                  break;
               case DOWNED:
                  this.createAnimation("animation.cat.downed", true, event);
                  break;
               case FISHING_START:
                  this.createAnimation("animation.cat.start_fishing", false, event);
                  break;
               case FISHING_IDLE:
                  this.createAnimation("animation.cat.idle_fishing", true, event);
                  break;
               case FISHING_EAT:
                  this.createAnimation("animation.cat.eat_fishing", false, event);
                  break;
               case FISHING_THROW_AWAY:
                  this.createAnimation("animation.cat.throw_away", false, event);
                  break;
               case PAYMENT:
                  this.createAnimation("animation.cat.payment", false, event);
                  break;
               case HEAD_PAT:
                  this.createAnimation("animation.cat.head_pat", true, event);
            }
      }

      return PlayState.CONTINUE;
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      GirlAnimationController.ISoundListener<LunaEntity> soundListener = sound -> {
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
            case "idleDone":
               this.playIdle2 = this.getRNG().nextInt(10) == 0;
               break;
            case "idle2Done":
               this.playIdle2 = false;
               break;
            case "pearl":
               PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.getGirlId()));
               break;
            case "start_fishingDone":
               if (this.isLocalPlayerNearby()) {
                  this.setCurrentAction(Action.FISHING_IDLE);
               }
               break;
            case "rod_shoot":
               if (this.isLocalPlayerNearby()) {
                  PacketHandler.networkWrapper.sendToServer(new CatActivateFishingPacket(this.getGirlId()));
               }
               break;
            case "eat":
               this.playSoundAtPosition(
                  SoundHandler.randomSound(SoundHandler.MISC_EAT),
                  0.5F + 0.5F * this.random.nextInt(2),
                  (this.random.nextFloat() - this.random.nextFloat()) * 0.2F + 1.0F
               );
               this.caughtItemScale -= 0.33333334F;
               break;
            case "eatPay":
               this.playSoundAtPosition(
                  SoundHandler.randomSound(SoundHandler.MISC_EAT),
                  0.5F + 0.5F * this.random.nextInt(2),
                  (this.random.nextFloat() - this.random.nextFloat()) * 0.2F + 1.0F
               );
               this.scaleFactor -= 0.33333334F;
               break;
            case "burp":
               this.playSoundAtPosition(SoundEvents.PLAYER_BURP, 0.5F, this.random.nextFloat() * 0.1F + 0.9F);
               break;
            case "eatingDone":
               if (this.isLocalPlayerNearby()) {
                  PacketHandler.networkWrapper.sendToServer(new CatEatingDonePacket(this.getGirlId()));
                  this.setCurrentAction(Action.NULL);
               }

               this.caughtItemScale = 1.0F;
               this.zFlag = 0.0F;
               break;
            case "throw_away":
               if (this.isLocalPlayerNearby()) {
                  PacketHandler.networkWrapper.sendToServer(new CatThrowAwayItemPacket(this.getGirlId()));
               }

               this.caughtItemScale = 1.0F;
               this.zFlag = 0.0F;
               break;
            case "renderItem":
               this.zFlag = 1.0F;
               break;
            case "paymentMSG1":
               this.sendChatMessageToPlayer(this.getInteractionPlayerUUID(), com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.payfish"));
               this.playSound(SoundHandler.MISC_PLOB[0]);
               break;
            case "paymentMSG2":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.payhuh"));
               this.playVoice("HUH");
               break;
            case "paymentMSG3":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.payfair"));
               int[] soundIds = new int[]{1, 7, 10, 11};
               int soundId = soundIds[this.getRNG().nextInt(soundIds.length)];
               this.playVoiceAt("CUTENYA", soundId);
               break;
            case "paymentMSG4":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.payaye"));
               this.playVoice("OWO");
               break;
            case "paymentDone":
               SceneDebug.log(SceneDebug.SCENE_ENTRY, "Luna.sound paymentDone (remote=%s, action=%s, nearby=%s)", this.level().isClientSide(), this.getCurrentAction(), this.isLocalPlayerNearby());
               if (this.isLocalPlayerNearby()) {
                  this.startChosenScene();
               }

               this.scaleFactor = 1.0F;
               break;
            case "breath":
            case "rod_breath":
               this.playVoice("LIGHTBREATHING");
               break;
            case "happyOh":
               this.playVoice("HAPPYOH");
               break;
            case "cutenya3":
               this.playVoiceAt("CUTENYA", 3);
               break;
            case "cutenya2":
               this.playVoiceAt("CUTENYA", 2);
               break;
            case "huh":
               this.playVoice("HUH");
               break;
            case "hmph":
               this.playVoice("HMPH");
               break;
            case "hehe":
            case "giggle":
               this.playVoice("GIGGLE");
               break;
            case "singing":
               this.playVoice("SINGING");
               break;
            case "touch":
               this.playRandomSound(SoundHandler.MISC_TOUCH);
               break;
            case "jump":
               this.playSoundAtVolume(SoundHandler.MISC_JUMP[0], 0.2F);
               break;
            case "horninya":
               this.playVoice("HORNINYA");
               break;
            case "horninya2":
               this.playVoiceAt("HORNINYA", 1);
               this.playSoundAtVolume(SoundHandler.MISC_CUMINFLATION[0], 5.0F);
               break;
            case "moan":
               this.playMoanVariant();
               break;
            case "resetGirl":
               if (this.isLocalPlayerNearby()) {
                  this.resetCameraAndPhysics();
               }
               break;
            case "pounding":
               this.playSound(SoundHandler.randomSound(SoundHandler.MISC_POUNDING));
               break;
            case "headpatMSG1":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.pathuh"));
               this.playVoice("HUH");
               break;
            case "headpatMSG2":
               this.playVoice("MMM");
               break;
            case "headpatMSG3":
               this.sendChatMessage(com.goonercraft.entity.GirlVoice.line(this, "luna.dialogue.patpurr"));
               this.playVoiceAt("HORNINYA", 0);
         }
      };
      this.movementController.transitionLengthTicks = 10.0;
      this.actionController.registerSoundListener(soundListener);
      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.setNoGravity(false);
   }

   public static class CreeperEvents {
      @SubscribeEvent
      public void onEntityJoinWorld(EntityJoinLevelEvent event) {
         Entity entity = event.getEntity();
         if (entity instanceof Creeper) {
            Creeper creeper = (Creeper)entity;
            creeper.goalSelector.addGoal(3, new AvoidEntityGoal<>(creeper, LunaEntity.class, 6.0F, 1.0, 1.2));
         }
      }
   }
}
