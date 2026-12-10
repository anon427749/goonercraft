package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyAClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.geckolib.loading.math.MolangQueries;
import com.goonercraft.Main;
import com.goonercraft.api.KoboldNames;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortNetGui;
import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.ai.DoorInteractAiGoal;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.api.IEllie;
import com.goonercraft.entity.api.IKobold;
import com.goonercraft.item.DragonStaffItem;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SpawnParticlePacket;
import com.goonercraft.networking.TeleportPlayerPacket;
import com.goonercraft.potion.HornyPotion;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.KoboldTask;
import com.goonercraft.util.Reference;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.Point2D;
import com.goonercraft.util.SceneDebug;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map.Entry;
import java.util.Optional;
import com.goonercraft.scene.SceneDefinition;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4d;

/**
 * Kobold NPC — the tribe creature with oral, anal and mating scenes, plus the
 * full tribe AI (tasks, mining, combat, breeding, follow modes).
 * <p>
 * <b>Tribe system:</b> kobolds belong to {@code KoboldManager.Tribe} objects
 * keyed by tribe UUID ({@code TRIBE_ID} data parameter). The tribe leader AI,
 * task assignment and saved positions are managed by
 * {@code KoboldManager}/{@code KoboldTask}.
 * <p>
 * <b>Scene entry</b> (shared with Jenny/Bia/Luna): client {@code doAction}
 * sets {@code animationFollowUp} (GIRL_HAND_STATES) via
 * {@code ChangeDataParameterPacket} and sends {@code KoboldStatePacket}; the
 * server calls {@code setDismounted()} ({@code dismountPending}), then
 * {@link #isSitting()} lerps her to {@code TARGET_POS} for ~40 ticks
 * ({@code dismountLerpTicks} counter), anchors her and calls {@link #startChosenScene()} which dispatches
 * on GIRL_HAND_STATES: oral -> STARTBLOWJOB, anal -> KOBOLD_ANAL_START,
 * mating -> MATING_PRESS_START. Without the horny potion effect (or a
 * master match), the scene first passes through {@link Action#PAYMENT}
 * (the player pays).
 * <p>
 * <b>Pitfalls:</b>
 * <ul>
 *   <li>The dismount lerp in {@link #isSitting()} MUST use
 *       {@code RotationHelper.lerpVec3d(pos, target, 40 - aD)} (INT step
 *       variant) — the double variant flings the kobold and it vanishes.</li>
 *   <li>{@link #startChosenScene()} splits on the potion/master flags exactly as written —
 *       the payment gate is intentional, not a bug.</li>
 *   <li>Do not add {@code setDead}/removal logic to {@code onUpdate} —
 *       the girl hierarchy must never self-remove on benign tick errors.</li>
 * </ul>
 */
public class KoboldEntity extends AbstractNpcOnlyEntity implements IEllie, Container, IKobold {
   public static final EyeAndKoboldColor DEFAULT_BODY_COLOR = EyeAndKoboldColor.PURPLE;
   /// 1.12 shared this data id with a key of the former kobold player form (see [#portSizeOf]).
   public static final EntityDataAccessor<Float> KOBOLD_SIZE = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.FLOAT);
   public static final EntityDataAccessor<String> KOBOLD_NAME = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> IS_ARMED = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Boolean> IS_TRIBE_LEADER = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<String> TRIBE_NAME = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> IS_FOLLOWING_MASTER = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Boolean> IS_CHOPPING_TREE = SynchedEntityData.defineId(KoboldEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Optional<UUID>> TRIBE_ID = SynchedEntityData.defineId(KoboldEntity.class, PortEntitySetup.OPTIONAL_UUID);
   public static double pendingMaxHealth = 69.0;
   public static List<Vector4d> tribeUiMembers = new ArrayList<>();
   PortItemStackHandler inventory = new PortItemStackHandler(27);
   public String lastRenderedBodyColor = null;
   boolean menuActionChosen = false;
   int attackCooldown = 0;
   int animationTicks = 0;
   boolean dismountPending = false;
   int dismountLerpTicks = 0;
   int regenTicks = 0;
   float nearestDistance = Float.MAX_VALUE;
   static long lastHeyMasterTime = Long.MIN_VALUE;
   BlockState blockBelowState = null;
   BlockState replacedHomeBlockState = null;
   BlockPos homeWanderTarget = null;
   boolean atWorkSite = true;
   Vec3 lastStuckCheckPos = Vec3.ZERO;
   BlockPos travelTarget = null;
   BlockPos miningTargetPos = null;
   int mineBreakDelay = 0;
   int taskTimer = 0;
   int mineStartTicks = 0;
   int inventoryFullWarnCooldown = 0;
   boolean inventoryFull = false;
   BlockPos wanderTarget = null;
   int wanderIdleTicks = 0;
   int chopCountdown = 24;
   int cooldownTicks = 0;
   ItemStack saplingToPlant = null;
   public boolean colorEditedManually = false;
   int actionCooldown = -1;
   boolean blowjobRightSide = true;
   boolean blowjobSwitching = false;
   public boolean isRenderEgg = false;

   public KoboldEntity(EntityType<? extends KoboldEntity> type, Level world) {
      super(type, world);
      this.setSize(0.5F, 0.99F);
      // 1.12 applied the static pendingMaxHealth in applyEntityAttributes() for every new entity, then filled its health.
      this.getEntityAttribute(Attributes.MAX_HEALTH).setBaseValue(pendingMaxHealth);
      this.setHealth(this.getMaxHealth());
   }

   public KoboldEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.KOBOLD.get(), world);
   }

   KoboldEntity(Level world, UUID tribeId, float size) {
      this(world);
      this.entityDataManager.set(TRIBE_ID, Optional.of(tribeId));
      this.entityDataManager.set(KOBOLD_SIZE, size);
   }

   public static KoboldEntity createKobold(Level world, UUID tribeId) {
      float throwDelay = getRandomThrowDelay();
      return createKoboldWithSpeed(world, tribeId, throwDelay);
   }

   public static KoboldEntity createKoboldWithSpeed(Level world, UUID tribeId, float throwDelay) {
      pendingMaxHealth = 10.0 - throwDelay * 25.0;
      return new KoboldEntity(world, tribeId, throwDelay);
   }

   /// The model size value of a KoboldEntity ([#KOBOLD_SIZE]) or of the former kobold player form; 1.12 used one shared data id for both.
   public static float portSizeOf(BaseGirlEntity girl) {
      return girl instanceof KoboldEntity ? girl.getEntityData().get(KOBOLD_SIZE) : 0.0F;
   }

   /// Old `new BlockPos(Vec3i)`.
   static BlockPos portBlockPos(Vec3i vec) {
      return new BlockPos(vec.getX(), vec.getY(), vec.getZ());
   }

   /// Old `BlockPos.getDistance(x, y, z)`.
   static double portDistance(BlockPos pos, int x, int y, int z) {
      return Math.sqrt(pos.distSqr(new Vec3i(x, y, z)));
   }

   private static boolean portSizeVariableRegistered = false;

   /// Client only. 1.12 set the global Molang value "size" (= 0.25 - size) from the animation predicate; GeckoLib 5
   /// evaluates animations after all entities were extracted, so it is an actor variable computed per entity instead.
   static void portRegisterSizeVariable() {
      if (!portSizeVariableRegistered) {
         portSizeVariableRegistered = true;
         MolangQueries.<Object>setActorVariable("size", actor -> actor.animatable() instanceof BaseGirlEntity girl ? 0.25F - portSizeOf(girl) : 0.0);
      }
   }

   @Override
   protected String buildModelCodeDNA(StringBuilder builder) {
      appendPaddedLetter(builder, 8);
      appendPaddedLetter(builder, 3);
      appendRandomGene(builder);
      appendRandomGene(builder);
      appendPaddedNumber(builder, 2);
      appendPaddedNumber(builder, 2);
      appendPaddedNumber(builder, 1);
      appendPaddedNumber(builder, 1);
      return builder.toString();
   }

   @Override
   public ArrayList<Integer> getCustomPartIdList() {
      return new ArrayList<Integer>() {
         {
            this.add(101);
            this.add(EyeAndKoboldColor.values().length);
            this.add(EyeAndKoboldColor.values().length);
            this.add(8);
            this.add(3);
            this.add(101);
            this.add(101);
            this.add(3);
            this.add(3);
            this.add(4);
            this.add(2);
         }
      };
   }

   @Override
   public ArrayList<Integer> getBasePartIdList() {
      ArrayList parts = new ArrayList();
      parts.add(Math.round((Float)this.entityDataManager.get(KOBOLD_SIZE) * 100.0F / 0.25F));
      parts.add(EyeAndKoboldColor.indexOf(EyeAndKoboldColor.safeValueOf((String)this.entityDataManager.get(CURRENT_ACTION))));
      parts.add(EyeAndKoboldColor.indexOf(EyeAndKoboldColor.safeValueOf((Vec3i)this.entityDataManager.get(ACTION_TARGET_POS))));
      return parts;
   }

   @Override
   public void setCustomPartList(List<Integer> parts) {
      StringBuilder builder = new StringBuilder();

      for (int i = 0; i < parts.size(); i++) {
         int partId = (Integer)parts.get(i);
         switch (i) {
            case 0:
               this.entityDataManager.set(KOBOLD_SIZE, partId / 100.0F * 0.25F);
               break;
            case 1:
               String currentColor = (String)this.entityDataManager.get(CURRENT_ACTION);
               String newColor = EyeAndKoboldColor.values()[partId].toString();
               if (!newColor.equals(currentColor)) {
                  this.colorEditedManually = true;
               }

               this.entityDataManager.set(CURRENT_ACTION, newColor);
               break;
            case 2:
               this.entityDataManager.set(ACTION_TARGET_POS, portBlockPos(EyeAndKoboldColor.values()[partId].getMainColor()));
               break;
            default:
               appendPaddedNumber(builder, partId);
         }
      }

      this.entityDataManager.set(APPEARANCE_DNA, builder.toString());
      portClearColorCache();
   }

   void updateModelCodeDNA() {
      if (this.customPartsData != null) {
         String prevDna = (String)this.entityDataManager.get(APPEARANCE_DNA);
         StringBuilder builder = new StringBuilder();

         for (int i = 0; i < this.customPartsData.size(); i++) {
            Entry entry = this.customPartsData.get(i);
            int partId = (Integer)((Entry)entry.getValue()).getValue();
            switch (i) {
               case 0:
                  this.entityDataManager.set(KOBOLD_SIZE, partId / 100.0F * 0.25F);
                  break;
               case 1:
                  this.entityDataManager.set(CURRENT_ACTION, EyeAndKoboldColor.values()[partId].toString());
                  break;
               case 2:
                  this.entityDataManager.set(ACTION_TARGET_POS, portBlockPos(EyeAndKoboldColor.values()[partId].getMainColor()));
                  break;
               default:
                  appendPaddedNumber(builder, partId);
            }
         }

         this.entityDataManager.set(APPEARANCE_DNA, builder.toString());
         String newDna = (String)this.entityDataManager.get(APPEARANCE_DNA);
         if (!newDna.equals(prevDna)) {
            System.out.println("[goonercraft-pack] KoboldEntity.updateModelCodeDNA '" + prevDna + "' -> '" + newDna + "'");
         }
         portClearColorCache();
      }
   }

   @Override
   public Point2D getModelPartByIndex(int index) {
      switch (index) {
         case 0:
            return new Point2D(160, 0);
         case 1:
            return new Point2D(180, 0);
         case 2:
            return new Point2D(200, 0);
         case 3:
            return new Point2D(220, 0);
         case 4:
            return new Point2D(227, 20);
         case 5:
            return new Point2D(140, 40);
         case 6:
            return new Point2D(160, 40);
         case 7:
            return new Point2D(180, 40);
         case 8:
            return new Point2D(227, 40);
         case 9:
            return new Point2D(0, 130);
         case 10:
            return new Point2D(20, 130);
         default:
            return Point2D.ZERO;
      }
   }

   @Override
   public String getDisplayNameText() {
      return (String)this.entityDataManager.get(KOBOLD_NAME);
   }

   @Override
   public float getScaleFactor() {
      return 0.2F - (0.25F - (Float)this.entityDataManager.get(KOBOLD_SIZE));
   }

   /// Old `getEyeHeight()` override.
   @Override
   public float portEyeHeight() {
      return 0.94F;
   }

   /// Old `KoboldRenderer.clearBoneColors()` (client render colour cache; the renderer class must not load on a dedicated server).
   static void portClearColorCache() {
      if (PortSide.isClientDist()) {
         PortFamilyAClient.clearColorCache();
      }
   }

   public static float getRandomThrowDelay() {
      return (float)(Math.random() * 0.25);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      EyeAndKoboldColor color = EyeAndKoboldColor.values()[this.getRNG().nextInt(EyeAndKoboldColor.values().length)];
      this.entityDataManager.register(ACTION_TARGET_POS, portBlockPos(color.getMainColor()));
      this.entityDataManager.register(CURRENT_ACTION, DEFAULT_BODY_COLOR.name());
      this.entityDataManager.register(TRIBE_ID, Optional.empty());
      this.entityDataManager.register(KOBOLD_SIZE, 0.0F);
      this.entityDataManager.register(KOBOLD_NAME, KoboldNames.values()[this.getRNG().nextInt(KoboldNames.values().length)].toString());
      this.entityDataManager.register(IS_ARMED, false);
      this.entityDataManager.register(IS_TRIBE_LEADER, false);
      this.entityDataManager.register(TRIBE_NAME, "null");
      this.entityDataManager.register(IS_FOLLOWING_MASTER, false);
      this.entityDataManager.register(IS_CHOPPING_TREE, false);
   }

   @Override
   protected void initEntityAI() {
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(0, new FloatGoal(this));
      this.tasks.addTask(2, new TemptGoal(this, 0.4, stack -> TEMPTATION_ITEMS.contains(stack.getItem()), false));
      this.tasks.addTask(3, new DoorInteractAiGoal(this));
      this.tasks.addTask(5, this.watchClosestGirlGoal);
   }

   @Override
   protected float getJumpUpwardsMotion() {
      return 0.45F;
   }

   /// Old `applyEntityAttributes()`. MAX_HEALTH also follows the static [#pendingMaxHealth] per entity (see the constructor).
   public static AttributeSupplier.Builder createAttributes() {
      return AbstractNpcOnlyEntity.createAttributes()
         .add(Attributes.MAX_HEALTH, pendingMaxHealth)
         .add(Attributes.MOVEMENT_SPEED, 0.5)
         .add(Attributes.FOLLOW_RANGE, 30.0);
   }

   @Override
   public boolean canBePushed() {
      return true;
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (this.getInteractionPlayerUUID() != null) {
         return false;
      }

      ItemStack nameTagStack = player.getItemInHand(InteractionHand.MAIN_HAND);
      if (!nameTagStack.getItem().equals(Items.NAME_TAG)) {
         nameTagStack = player.getItemInHand(InteractionHand.OFF_HAND);
      }

      if (nameTagStack.getItem().equals(Items.NAME_TAG) && player.getUUID().toString().equals(this.entityDataManager.get(MASTER))) {
         this.entityDataManager.set(KOBOLD_NAME, nameTagStack.getHoverName().getString());
         nameTagStack.shrink(1);
         return true;
      }

      if ((Boolean)this.entityDataManager.get(IS_ARMED)) {
         return false;
      }

      if (this.getCurrentAction() == Action.SLEEP) {
         return false;
      }

      ItemStack staffStack = player.getItemInHand(InteractionHand.MAIN_HAND);
      if (staffStack.getItem() != DragonStaffItem.DRAGON_STAFF) {
         staffStack = player.getItemInHand(InteractionHand.OFF_HAND);
      }

      if (!this.hasMaster() && staffStack.getItem() == DragonStaffItem.DRAGON_STAFF) {
         if (!this.world.isClientSide()) {
            return true;
         }

         Optional tribeIdOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
         if (!tribeIdOpt.isPresent()) {
            return true;
         }

         if (!tribeUiMembers.isEmpty()) {
            return true;
         }

         this.openTribeNameScreen((UUID)tribeIdOpt.get());
         return true;
      } else {
         // her chief with the staff: sneaking opens her chest; a plain click is her menu (talking to her with the
         // staff in hand, she greets her chief; the mating press needs it)
         if (this.hasMaster() && player.isShiftKeyDown() && staffStack.getItem() == DragonStaffItem.DRAGON_STAFF && ((String)this.entityDataManager.get(MASTER)).equals(player.getUUID().toString())) {
            // jar-faithful: the mod instance is Main.instance — a deobf regression
            // passed null here and crashed NetworkRegistry.getLocalGuiContainer.
            if (player instanceof ServerPlayer serverPlayer) {
               PortNetGui.openGui(serverPlayer, 1, this);   // by entity: her block lookup missed her
            }
            return true;
         }

         if (this.world.isClientSide()) {
            if (this.hasMaster() && ((String)this.entityDataManager.get(MASTER)).equals(player.getUUID().toString())) {
               this.playRandomSounds(SoundHandler.GIRLS_KOBOLD_MASTER);
            }

            this.openInteractionMenu(player);
         } else {
            this.setInteractionPlayerUUID(player.getUUID());
            this.getNavigator().stop();
            this.setYawRotation((float)(Math.atan2(this.getZ() - player.getZ(), this.getX() - player.getX()) * (180.0 / Math.PI) + 90.0));
            this.setTargetPosition(new Vec3(this.getX(), Math.floor(this.getY()), this.getZ()));
            this.entityDataManager.set(IS_ANCHORED, true);
            this.setCurrentAction(Action.NULL);
         }

         return true;
      }
   }

   /// Client only.
   void openTribeNameScreen(UUID tribeId) {
      PortFamilyAClient.openGroupScreen(tribeId);
   }

   /// Client only.
   @Override
   public boolean openInteractionMenu(Player player) {
      // her scene files (data/goonercraft/scenes/kobold) with prices / master-only rules from her character file;
      // her master and a horny potion pay nothing
      List<SceneDefinition> scenes = this.scenes().bookable(player);
      String[] options = scenes.stream().map(scene -> scene.menu).toArray(String[]::new);
      boolean free = this.servesFree() || this.hasMaster() && player.getUUID().toString().equals(this.entityDataManager.get(MASTER));
      ItemStack[] prices = free ? null : scenes.stream().map(scene -> this.scenes().service(scene).price()).map(price -> price == null ? ItemStack.EMPTY : price).toArray(ItemStack[]::new);
      PortEntityClient.openInteraction(this, player, options, prices, false);
      return true;
   }

   /// Client only.
   @Override
   public void onInteractionMenuClosed() {
      if (this.menuActionChosen) {
         this.menuActionChosen = false;
      } else {
         this.setInteractionPlayerUUID(null);
         this.changeDataParameterFromClient("shouldbeattargetpos", "false");
      }
   }

   @Override
   public void resetCameraAndPhysics() {
      this.isRenderEgg = false;
      super.resetCameraAndPhysics();
   }

   protected void triggerActionSync(boolean flag, UUID uuid) {
      super.triggerActionSync(flag, true, uuid);
      HandlePlayerMovement.setMovementLock(false);
   }

   @Override
   public void doAction(String action, UUID uuid) {
      this.menuActionChosen = true;
      // the hand state carries the scene's first step (startChosenScene() starts it, after the payment)
      SceneDefinition scene = this.scenes().byMenu(action);
      if (scene != null) {
         this.changeDataParameterFromClient("animationFollowUp", scene.startStep().action.toString());
         this.triggerActionSync(true, uuid);
      }
   }

   @Override
   public void setDismounted() {
      this.dismountPending = true;
      this.entityDataManager.set(IS_ANCHORED, false);
   }

   @Override
   protected void clearBoneColors() {
      portClearColorCache();
   }

   boolean isSitting() {
      if (!this.dismountPending) {
         return false;
      }

      this.dismountLerpTicks++;
      this.noPhysics = false;
      this.setNoGravity(false);
      if (this.dismountLerpTicks > 40) {
         SceneDebug.log(SceneDebug.SITTING, "Kobold.isSitting: lerp done, startChosenScene() (dismountLerpTicks=%d, action=%s, handState=%s)", this.dismountLerpTicks, this.getCurrentAction(), this.entityDataManager.get(GIRL_HAND_STATES));
         this.dismountPending = false;
         this.dismountLerpTicks = 0;
         // the partner may be gone already (scene left / reset while she sat down): getPlayerByUUID(null) throws
         Player player = this.getInteractionPlayerUUID() == null ? null : this.world.getPlayerByUUID(this.getInteractionPlayerUUID());
         if (player == null) {
            this.dismountPending = false;
            return true;
         }

         this.setYawRotation(player.getYRot() + 180.0F);
         this.entityDataManager.set(IS_ANCHORED, true);
         player.noPhysics = true;
         player.setNoGravity(true);
         this.noPhysics = true;
         this.setNoGravity(true);
         this.getNavigator().stop();
         this.startChosenScene();
         return true;
      }

      this.setYRot(this.getYawRotation());
      this.setNoGravity(false);
      Vec3 pos = RotationHelper.lerpVec3d(this.position(), this.getTargetPosition(), 40 - this.dismountLerpTicks);
      this.setPosition(pos.x, pos.y, pos.z);
      this.setCurrentAction(Action.NULL);
      Optional tribeIdOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
      if (!tribeIdOpt.isPresent()) {
         return true;
      }

      Collection tasks = KoboldManager.getTribeTasks((UUID)tribeIdOpt.get());
      if (tasks == null) {
         return true;
      }

      for (KoboldTask task : (java.util.Collection<KoboldTask>) (tasks) ) {
         task.addWorker(this);
      }

      return true;
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      this.inventoryFull = false;
      Optional tribeIdOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
      if (tribeIdOpt.isPresent()) {
         KoboldTribe.handleActionCooldown(this, (UUID)tribeIdOpt.get());
         KoboldManager.triggerFastSexAction((UUID)tribeIdOpt.get());
         Player master = this.getMasterPlayer();
         if (master != null) {
            KoboldManager.assignMaster((UUID)tribeIdOpt.get(), master.getUUID());
         }
      }

      if (!this.isSitting()) {
         if (this.getInteractionPlayerUUID() == null) {
            if (!(Boolean)this.entityDataManager.get(IS_ARMED)) {
               if (this.getHealth() != this.getMaxHealth() && ++this.regenTicks >= 100) {
                  this.setHealth(this.getHealth() + 2.0F);
                  this.regenTicks = 0;
                  PacketHandler.networkWrapper.sendToAllTracking(new SpawnParticlePacket(this.getGirlId(), "heart"), this);
               }
            } else {
               this.regenTicks = 0;
            }

            if (!(Boolean)this.entityDataManager.get(IS_ANCHORED)) {
               this.setNoGravity(false);
            }

            if (tribeIdOpt.isPresent()) {
               this.attackCooldown--;
               if (this.getCurrentAction() == Action.ATTACK) {
                  this.getNavigator().stop();
                  this.setYRot(this.getYawRotation());
                  this.yHeadRot = this.getYawRotation();
                  this.animationTicks++;
                  if (22 == this.animationTicks) {
                     this.onTickEmpty();
                  }

                  if (32 == this.animationTicks) {
                     HashSet targets = KoboldManager.getTribeTargets((UUID)tribeIdOpt.get());
                     HashSet toRemove = new HashSet();

                     for (LivingEntity target : (java.util.Collection<LivingEntity>) (targets) ) {
                        if (!(target.distanceTo(this) > 2.0F)) {
                           target.hurtServer((ServerLevel)this.world, this.damageSources().mobAttack(this), 5.0F);
                           if (target.isRemoved()) {
                              toRemove.add(target);
                           }
                        }
                     }

                     for (LivingEntity target : (java.util.Collection<LivingEntity>) (toRemove) ) {
                        KoboldManager.removeCombatant((UUID)tribeIdOpt.get(), target);
                     }
                  }

                  if (84 <= this.animationTicks) {
                     this.setCurrentAction(Action.NULL);
                     this.entityDataManager.set(IS_ANCHORED, false);
                     this.animationTicks = 0;
                  }
               } else {
                  this.entityDataManager.set(IS_ARMED, KoboldTribe.handleTribeCombat(this, (UUID)tribeIdOpt.get(), false));
                  this.entityDataManager.set(IS_TRIBE_LEADER, KoboldManager.isTribeMember((UUID)tribeIdOpt.get(), this));
                  this.entityDataManager.set(IS_FOLLOWING_MASTER, this.followsMaster((UUID)tribeIdOpt.get()));
                  this.handleMasterPresence();
                  this.handleModelSync();
                  this.watchClosestGirlGoal.isWatching = this.isIdle();
               }
            }
         }
      }
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      KoboldTribe.handleTribeState(this);
      this.handleInteraction();
      this.handleIdleState();
      this.handleSleepState();
      this.updateModelCodeDNA();
   }

   void handleSleepState() {
      if (this.world.isClientSide()) {
         if (this.world.getGameTime() - 300L >= lastHeyMasterTime) {
            if (this.hasMaster()) {
               if (this.getCurrentAction() == Action.NULL) {
                  if ("".equals(this.entityDataManager.get(GIRL_HAND_STATES))) {
                     if (!(Boolean)this.entityDataManager.get(IS_FOLLOWING_MASTER)) {
                        String masterUuid = (String)this.entityDataManager.get(MASTER);
                        Player player = this.world.getNearestPlayer(this, 10.0);
                        if (player == null) {
                           this.nearestDistance = Float.MAX_VALUE;
                        } else if (player.getUUID().toString().equals(masterUuid)) {
                           float dist = this.getDistance(player);
                           if (dist < 2.0F && this.nearestDistance > 2.0F) {
                              this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_KOBOLD_HEYMASTER));
                              this.sendChatMessage("Hey master!");
                              lastHeyMasterTime = this.world.getGameTime();
                           }

                           this.nearestDistance = dist;
                        }
                     }
                  }
               }
            }
         }
      }
   }

   void handleIdleState() {
      if (this.world.isClientSide()) {
         if (this.getCurrentAction() != Action.SLEEP) {
            if ((Boolean)this.entityDataManager.get(IS_FOLLOWING_MASTER)) {
               if (this.hasMaster()) {
                  Player player = this.world.getPlayerByUUID(UUID.fromString((String)this.entityDataManager.get(MASTER)));
                  if (player != null) {
                     this.handleKoboldOwner(player);
                  }
               }
            }
         }
      }
   }

   @Override
   protected void startChosenScene() {
      String handState = (String)this.entityDataManager.get(BaseGirlEntity.GIRL_HAND_STATES);
      SceneDebug.log(SceneDebug.SCENE_ENTRY, "Kobold.U() handState=%s action=%s remote=%s potion=%s master=%s", handState, this.getCurrentAction(), this.world.isClientSide(), this.getActivePotionEffect(HornyPotion.HORNY_POTION) != null, this.hasMaster());
      boolean hasHornyPotion = this.servesFree();
      boolean isMasterNear = false;
      if (this.hasMaster()) {
         isMasterNear = ((String)this.entityDataManager.get(MASTER)).equals(this.getInteractionPlayerUUID().toString());
      }

      if (!hasHornyPotion && !isMasterNear) {
         if (handState.equals(Action.STARTBLOWJOB.toString())) {
            if (this.getCurrentAction() == Action.PAYMENT) {
               this.setCurrentAction(Action.STARTBLOWJOB);
            } else {
               this.setCurrentAction(Action.PAYMENT);
            }
         }

         if (handState.equals(Action.KOBOLD_ANAL_START.toString())) {
            if (this.getCurrentAction() == Action.PAYMENT) {
               this.setCurrentAction(Action.KOBOLD_ANAL_START);
            } else {
               this.setCurrentAction(Action.PAYMENT);
            }
         }

         if (handState.equals(Action.MATING_PRESS_START.toString())) {
            this.setCurrentAction(Action.MATING_PRESS_START);
         }
      } else {
         if (handState.equals(Action.STARTBLOWJOB.toString())) {
            this.setCurrentAction(Action.STARTBLOWJOB);
         }

         if (handState.equals(Action.KOBOLD_ANAL_START.toString())) {
            this.setCurrentAction(Action.KOBOLD_ANAL_START);
         }

         if (handState.equals(Action.MATING_PRESS_START.toString())) {
            this.setCurrentAction(Action.MATING_PRESS_START);
         }
      }
   }

   /// Her head tilts up to him while he talks to her, on both sides: only his side tilted it, the server kept sending
   /// her pitch back as 0, and her head snapped down and up every tick.
   void handleInteraction() {
      {
         UUID uuid = this.getInteractionPlayerUUID();
         if (uuid != null) {
            if ((Boolean)this.entityDataManager.get(IS_ANCHORED)) {
               if (this.getCurrentAction() == Action.NULL) {
                  Player player = this.world.getPlayerByUUID(uuid);
                  if (player != null) {
                     this.handleKoboldOwner(player);
                  }
               }
            }
         }
      }
   }

   void handleKoboldOwner(Player player) {
      Vec3 headPos = new Vec3(player.getX(), player.getY() + player.getEyeHeight(), player.getZ());
      Vec3 eyePos = new Vec3(this.getX(), this.getY() + this.getEyeHeight(), this.getZ());
      double dist = eyePos.distanceTo(headPos);
      double heightDiff = headPos.y - eyePos.y;
      float pitch = (float)(-(Math.sin(heightDiff / dist) * (180.0 / Math.PI)));
      this.setXRot(pitch);
      this.xRotO = pitch;   // no lerp from last tick's value either
   }

   void onTickEmpty() {
   }

   boolean isIdle() {
      if (this.getCurrentAction() != Action.NULL) {
         return false;
      } else {
         return Math.abs(this.getDeltaMovement().x) + Math.abs(this.getDeltaMovement().z) > 0.01 ? false : !this.isBlockedByCeiling();
      }
   }

   void handleMasterPresence() {
      Optional tribeIdOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
      if (tribeIdOpt.isPresent()) {
         UUID tribeId = (UUID)tribeIdOpt.get();
         if (!(Boolean)this.entityDataManager.get(IS_ARMED) && this.followsMaster(tribeId)) {
            if (!this.hasMaster()) {
               return;
            }

            Player master = this.getMasterPlayer();
            if (master == null) {
               return;
            }

            for (KoboldTask task : KoboldManager.getTribeTasks(tribeId)) {
               if (task.hasWorker(this)) {
                  task.addWorker(this);
                  this.setCurrentAction(Action.NULL);
                  this.entityDataManager.set(IS_ANCHORED, false);
               }
            }

            this.noPhysics = false;
            this.setNoGravity(false);
            PathNavigation navigator = this.getNavigator();
            double dist = this.position().distanceTo(master.position());
            if (dist > 2.0) {
               navigator.moveTo(master, this.getKickDistance(master, dist));
               this.tickPathVelocity();
               if (dist > 15.0) {
                  this.handlePlayerDismount(master);
               }
            }
         } else if (KoboldManager.isTribeMember(tribeId, this)) {
            KoboldTribe.handleTribeRequest(this, tribeId);
         } else {
            KoboldTribe.handleTribeJoin(this, tribeId);
         }
      }
   }

   /// SERVER: the tribe follows its chief: while the staff screen's follow mode is on, or while he holds the dragon
   /// staff (either hand).
   boolean followsMaster(UUID tribeId) {
      return KoboldManager.isTribeAlerted(tribeId) || this.masterHoldsStaff();
   }

   /// Her master is in this world and holds the dragon staff.
   boolean masterHoldsStaff() {
      Player master = this.getMasterPlayer();
      return master != null && (master.getMainHandItem().is(DragonStaffItem.DRAGON_STAFF) || master.getOffhandItem().is(DragonStaffItem.DRAGON_STAFF));
   }

   protected double getKickDistance(Player player, double dist) {
      double kickDistance;
      if (player.isSprinting()) {
         kickDistance = 0.7;
      } else {
         kickDistance = 0.35;
      }

      double extra = Math.floor(dist / 5.0) * 0.3;
      kickDistance += extra;
      if (this.isInWater()) {
         kickDistance *= 60.0;
      }

      return kickDistance;
   }

   protected void handlePlayerDismount(Player player) {
      int attempts = 0;

      BlockPos teleportPos;
      do {
         teleportPos = player.blockPosition().offset(Reference.RANDOM.nextInt(10), 0, Reference.RANDOM.nextInt(10));
      } while (++attempts < 20 && !this.randomTeleport(teleportPos.getX(), teleportPos.getY(), teleportPos.getZ(), false, (BlockState state) -> false));

      if (attempts == 20) {
         this.setPosition(player.getX(), player.getY(), player.getZ());
      }

      this.setDeltaMovement(0.0, 0.0, 0.0);
   }

   void handleNearbyPlayerTick(UUID tribeId) {
      if (!KoboldWork.canStoreInventory(this, tribeId, false)) {
         this.handleNearbyPlayer();
      }
   }

   void handleNearbyPlayer() {
      Player player = this.world.getNearestPlayer(this, 15.0);
      if (this.hasMaster() && player != null && player.distanceTo(this) < 2.0F && ((String)this.entityDataManager.get(MASTER)).equals(player.getUUID().toString())) {
         this.getNavigator().stop();
      } else {
         if (this.wanderTarget == null
            || this.getDistance(this.wanderTarget.getX(), this.wanderTarget.getY(), this.wanderTarget.getZ()) > this.getWanderRange()
            || this.wanderIdleTicks > 100) {
            int xOffset = (this.getRNG().nextBoolean() ? 1 : -1) * this.getRNG().nextInt(5);
            int zOffset = (this.getRNG().nextBoolean() ? 1 : -1) * this.getRNG().nextInt(5);
            int height = WorldUtils.getHeightAt(this.world, this.getPosition().getX() + xOffset, this.getPosition().getZ() + zOffset);
            this.wanderTarget = new BlockPos(this.getPosition().getX() + xOffset, height, this.getPosition().getZ() + zOffset);
            this.wanderIdleTicks = 0;
         }

         if (Math.sqrt(this.wanderTarget.distSqr(this.getPosition())) > 2.0) {
            this.getNavigator().moveTo(this.wanderTarget.getX(), this.wanderTarget.getY(), this.wanderTarget.getZ(), 0.35F);
            this.tickPathVelocity();
         } else {
            this.wanderIdleTicks++;
         }
      }
   }

   double getWanderRange() {
      return Math.sqrt(800.0);
   }

   /// Old `TileEntityChest.getSingleChestHandler()` (Forge `InvWrapper` over the chest's own 27 slots).
   static final class PortContainerHandler {
      final Container inv;

      PortContainerHandler(Container inv) {
         this.inv = inv;
      }

      @Nullable
      static KoboldEntity.PortContainerHandler forChestAt(Level world, BlockPos pos) {
         return world.getBlockEntity(pos) instanceof ChestBlockEntity chest ? new KoboldEntity.PortContainerHandler(chest) : null;
      }

      int getSlots() {
         return this.inv.getContainerSize();
      }

      /// Forge `InvWrapper.insertItem`: returns the remainder.
      ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
         if (stack.isEmpty()) {
            return ItemStack.EMPTY;
         }

         ItemStack inSlot = this.inv.getItem(slot);
         if (!inSlot.isEmpty()) {
            if (inSlot.getCount() >= Math.min(inSlot.getMaxStackSize(), this.inv.getMaxStackSize())) {
               return stack;
            }

            if (!ItemStack.isSameItemSameComponents(stack, inSlot) || !this.inv.canPlaceItem(slot, stack)) {
               return stack;
            }

            int space = Math.min(stack.getMaxStackSize(), this.inv.getMaxStackSize()) - inSlot.getCount();
            if (stack.getCount() <= space) {
               if (!simulate) {
                  ItemStack copy = stack.copy();
                  copy.grow(inSlot.getCount());
                  this.inv.setItem(slot, copy);
                  this.inv.setChanged();
               }

               return ItemStack.EMPTY;
            }

            stack = stack.copy();
            if (!simulate) {
               ItemStack copy = stack.split(space);
               copy.grow(inSlot.getCount());
               this.inv.setItem(slot, copy);
               this.inv.setChanged();
               return stack;
            }

            stack.shrink(space);
            return stack;
         }

         if (!this.inv.canPlaceItem(slot, stack)) {
            return stack;
         }

         int space = Math.min(stack.getMaxStackSize(), this.inv.getMaxStackSize());
         if (space < stack.getCount()) {
            stack = stack.copy();
            if (!simulate) {
               this.inv.setItem(slot, stack.split(space));
               this.inv.setChanged();
               return stack;
            }

            stack.shrink(space);
            return stack;
         }

         if (!simulate) {
            this.inv.setItem(slot, stack);
            this.inv.setChanged();
         }

         return ItemStack.EMPTY;
      }
   }

   void handleModelSync() {
      if (!this.colorEditedManually) {
         Optional tribeIdOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
         if (tribeIdOpt.isPresent()) {
            this.entityDataManager.set(CURRENT_ACTION, KoboldManager.getTribeColor((UUID)tribeIdOpt.get()).toString());
         }
      }
   }

   @Override
   public void setCurrentAction(Action action) {
      if (!this.scenes().blocks(action)) {
         if (action == Action.MATING_PRESS_CUM) {
            this.actionCooldown = 0;
         }

         super.setCurrentAction(action);
      }
   }

   @Override
   public void onDeath(DamageSource source) {
      super.onDeath(source);
      if (!this.world.isClientSide()) {
         Optional tribeOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
         if (tribeOpt.isPresent()) {
            UUID tribeId = (UUID)tribeOpt.get();
KoboldManager.setTribeLeader(tribeId, this);
            if (this.hasMaster()) {
               Player master = this.world.getPlayerByUUID(UUID.fromString((String)this.getDataManager().get(MASTER)));
               if (master != null) {
                  master.sendSystemMessage(
                     Component.literal(
                        String.format("%s%s%s has perished%s.", ChatFormatting.RED, this.getDisplayNameText(), ChatFormatting.WHITE, ChatFormatting.RED)
                     )
                  );
               }
            }
         }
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

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putFloat("body_size", this.entityDataManager.get(KOBOLD_SIZE));
      nbt.putInt("eyeColorX", this.entityDataManager.get(ACTION_TARGET_POS).getX());
      nbt.putInt("eyeColorY", this.entityDataManager.get(ACTION_TARGET_POS).getY());
      nbt.putInt("eyeColorZ", this.entityDataManager.get(ACTION_TARGET_POS).getZ());
      nbt.putString("model", this.entityDataManager.get(APPEARANCE_DNA));
      nbt.putString("name", this.entityDataManager.get(KOBOLD_NAME));
      nbt.putString("master", this.entityDataManager.get(MASTER));
      this.inventory.portSave(nbt, "inventory");
      nbt.putString("bodyColor", this.entityDataManager.get(CURRENT_ACTION));
      nbt.putBoolean("editedColorManually", this.colorEditedManually);
      Optional tribeOpt = (Optional)this.entityDataManager.get(TRIBE_ID);
      if (tribeOpt.isPresent()) {
         nbt.store("tribeId", UUIDUtil.CODEC, (UUID)tribeOpt.get());
         nbt.putBoolean("isLeader", KoboldManager.isTribeMember((UUID)tribeOpt.get(), this));
         nbt.putString("tribeName", this.entityDataManager.get(TRIBE_NAME));
      }
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      String modelCode = nbt.getStringOr("model", "");
      if (!"".equals(modelCode)) {
         this.entityDataManager.set(APPEARANCE_DNA, modelCode);
      }

      BlockPos eyeColor = new BlockPos(nbt.getIntOr("eyeColorX", 0), nbt.getIntOr("eyeColorY", 0), nbt.getIntOr("eyeColorZ", 0));
      if (!BlockPos.ZERO.equals(eyeColor)) {
         this.entityDataManager.set(ACTION_TARGET_POS, eyeColor);
      }

      this.entityDataManager.set(KOBOLD_SIZE, nbt.getFloatOr("body_size", 0.0F));
      this.entityDataManager.set(KOBOLD_NAME, nbt.getStringOr("name", ""));
      this.entityDataManager.set(MASTER, nbt.getStringOr("master", ""));
      this.inventory.portLoad(nbt, "inventory");
      String bodyColor = nbt.getStringOr("bodyColor", "");
      if (!"".equals(bodyColor)) {
         this.entityDataManager.set(CURRENT_ACTION, nbt.getStringOr("bodyColor", ""));
      }

      this.colorEditedManually = nbt.getBooleanOr("editedColorManually", false);
      // 1.12 getUniqueId never returned null (a missing id read as 00000000-0000-0000-0000-000000000000); kept.
      UUID tribeId = nbt.read("tribeId", UUIDUtil.CODEC).orElse(new UUID(0L, 0L));
      if (tribeId != null && !this.isRemoved()) {
         this.entityDataManager.set(TRIBE_ID, Optional.of(tribeId));
         if (!KoboldManager.doesTribeExist(tribeId)) {
            KoboldManager.setTribeColor(tribeId, EyeAndKoboldColor.valueOf((String)this.entityDataManager.get(CURRENT_ACTION)));
         }

         KoboldManager.addTribeMember(tribeId, this);
         if (nbt.getBooleanOr("isLeader", false)) {
            KoboldManager.isTribeMember(tribeId, this);
         }

         this.entityDataManager.set(TRIBE_NAME, nbt.getStringOr("tribeName", ""));
      }
   }

   @Override
   public boolean isBlockedByCeiling() {
      if (this.isLocallyRegistered()) {
         return false;
      }

      // 1.12 `!block.isPassable(world, pos)` = the block above blocks movement.
      return this.world.getBlockState(this.getPosition().offset(0, 1, 0)).isSolid();
   }

   @Override
   public void playSoundAtVolume(SoundEvent sound, float volume) {
      float shrink = 0.25F - (Float)this.entityDataManager.get(KOBOLD_SIZE);
      double progress = shrink / 0.25F;
      float pitch = (float)RotationHelper.lerpDouble(0.9F, 1.1F, progress);
      this.playSoundAtPosition(sound, volume, pitch);
   }

   @Override
   public void playSound(SoundEvent sound) {
      this.playSoundAtVolume(sound, 1.0F);
   }

   @Override
   protected void onSceneHook(String hook) {
      KoboldAnimations.onSceneHook(this, hook);
   }

   /// CLIENT: moves the partner to `offset` (her facing, `y` = eye height above her anchor) looking `yaw` from her facing.
   void placePartner(Vec3 offset, float yaw, float pitch) {
      if (this.isControlledByLocalPlayer()) {
         Player player = PortEntityClient.localPlayer();
         Vec3 pos = VectorMath.rotateByYaw(new Vec3(offset.x, offset.y - player.getEyeHeight(), offset.z), this.getYawRotation() + 180.0F);
         PacketHandler.networkWrapper.sendToServer(new TeleportPlayerPacket(this.getInteractionPlayerUUID().toString(), this.getTargetPosition().add(pos), this.getYawRotation() + yaw, pitch));
      }
   }

   /// Her blowjob loop: left or right, and the switch-over to the other side.
   @Override
   protected String sceneAnimation(SceneDefinition.Step step, String animation) {
      if (step.action == Action.SUCKBLOWJOB_BLINK) {
         return "animation.kobold.blowjobSlow" + (this.blowjobRightSide ? "R" : "L") + (this.blowjobSwitching ? "Switch" : "");
      }

      return animation;
   }

   void playRandomSounds(SoundEvent[] sounds) {
      this.playRandomSound(sounds, 1.0F);
   }

   void playRandomSound(SoundEvent[] sounds, float volume) {
      this.playSoundAtVolume(sounds[this.getRNG().nextInt(sounds.length)], volume);
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      return KoboldAnimations.predicate(this, event);
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      KoboldAnimations.registerControllers(this, data);
   }

   public int getSizeInventory() {
      return 27;
   }

   @Override
   public boolean isEmpty() {
      return false;
   }

   public ItemStack getStackInSlot(int slot) {
      return slot >= this.inventory.getSlots() ? ItemStack.EMPTY : this.inventory.getStackInSlot(slot);
   }

   public ItemStack decrStackSize(int slot, int amount) {
      return this.inventory.extractItem(slot, amount, false);
   }

   public ItemStack removeStackFromSlot(int slot) {
      return this.inventory.extractItem(slot, this.inventory.getStackInSlot(slot).getCount(), false);
   }

   public void setInventorySlotContents(int slot, ItemStack stack) {
      this.inventory.setStackInSlot(slot, stack);
   }

   public int getInventoryStackLimit() {
      return 64;
   }

   public void markDirty() {
   }

   public boolean isUsableByPlayer(Player player) {
      return true;
   }

   public void openInventory(Player player) {
   }

   public void closeInventory(Player player) {
   }

   public boolean isItemValidForSlot(int slot, ItemStack stack) {
      return true;
   }

   public int getField(int id) {
      return id;
   }

   public void setField(int id, int value) {
   }

   public int getFieldCount() {
      return 0;
   }

   public void clear() {
   }

   // ---- 26.3 Container (old IInventory), delegating to the 1.12 names ----

   @Override
   public int getContainerSize() {
      return this.getSizeInventory();
   }

   @Override
   public ItemStack getItem(int slot) {
      return this.getStackInSlot(slot);
   }

   @Override
   public ItemStack removeItem(int slot, int count) {
      return this.decrStackSize(slot, count);
   }

   @Override
   public ItemStack removeItemNoUpdate(int slot) {
      return this.removeStackFromSlot(slot);
   }

   @Override
   public void setItem(int slot, ItemStack itemStack) {
      this.setInventorySlotContents(slot, itemStack);
   }

   @Override
   public int getMaxStackSize() {
      return this.getInventoryStackLimit();
   }

   @Override
   public void setChanged() {
      this.markDirty();
   }

   @Override
   public boolean stillValid(Player player) {
      return this.isUsableByPlayer(player);
   }

   @Override
   public void startOpen(ContainerUser containerUser) {
      if (containerUser instanceof Player player) {
         this.openInventory(player);
      }
   }

   @Override
   public void stopOpen(ContainerUser containerUser) {
      if (containerUser instanceof Player player) {
         this.closeInventory(player);
      }
   }

   @Override
   public boolean canPlaceItem(int slot, ItemStack itemStack) {
      return this.isItemValidForSlot(slot, itemStack);
   }

   @Override
   public void clearContent() {
      this.clear();
   }
}
