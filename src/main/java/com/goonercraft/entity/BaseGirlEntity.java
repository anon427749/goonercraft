package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.ServerScenes;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.TargetPoint;
import com.goonercraft.entity.ai.DoorInteractAiGoal;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.KoboldStatePacket;
import com.goonercraft.networking.ResetControllerPacket;
import com.goonercraft.networking.TeleportPlayerPacket;
import com.goonercraft.networking.ChangeDataParameterPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.util.Point2D;
import com.goonercraft.util.Reference;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.GirlRegistry;
import com.goonercraft.util.SceneDebug;
import com.goonercraft.util.LootTableHandler;
import com.goonercraft.util.GirlIndex;
import com.goonercraft.client.util.HandlePlayerMovement;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map.Entry;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

/**
 * Base class for every GoonerCraft girl — NPCs (Jenny, Bia, Luna, Ellie, Slime,
 * Bee, Goblin, Allie, Kobold, Galath, Manglelie) and the data-driven girls.
 * <p>
 * <b>Shared state</b> lives in the vanilla {@link EntityDataManager}. The
 * {@link Action} keys below use <b>explicit serializer IDs 99..110</b>
 * (created via {@code getSerializer().createKey(...)}) so the same keys are
 * compatible across the whole girl hierarchy — including
 * {@link AbstractNpcOnlyEntity}'s keys 119..121. <b>Never renumber these
 * IDs</b>: they are baked into the built jar and into worlds saved by it.
 * <p>
 * <b>Key semantics</b> (all synced to the client automatically):
 * <ul>
 *   <li>{@link #GIRL_ID} — persistent girl UUID, minted on first access.</li>
 *   <li>{@link #CUR_ACTION} — the current {@link Action}, advanced by
 *       {@link #setCurrentAction(Action)} (client writes route via
 *       {@code ChangeDataParameterPacket}).</li>
 *   <li>{@link #GIRL_HAND_STATES} — the scene-entry hand-state, written by the
 *       client as {@code "animationFollowUp"} and consumed by each girl's
 *       {@code startChosenScene()} dispatcher after the dismount lerp completes.</li>
 *   <li>{@link #INTERACTION_PARTNER_UUID} — the player bound to the current
 *       scene ("null" string when unset).</li>
 *   <li>{@link #IS_ANCHORED} / {@link #TARGET_POS} / {@link #YAW_ROTATION} —
 *       anchor lock: while anchored the girl is held at target position/yaw
 *       every tick in {@link #updateAITasks()}.</li>
 *   <li>{@link #MASTER} — the owning player's UUID (follow mode).</li>
 *   <li>{@link #OUTFIT_INDEX} — 0 = nude, 1 = dressed.</li>
 *   <li>{@link #WALK_SPEED}, {@link #CUSTOM_MODEL_KEY}, {@link #CUSTOM_NAME} —
 *       walk state, whitelisted custom-model code, custom display name.</li>
 * </ul>
 * <p>
 * <b>Scene lifecycle</b> (see {@link Action} for the state machine):
 * <ol>
 *   <li>Entry: client {@code doAction} sets {@code GIRL_HAND_STATES} via
 *       {@code ChangeDataParameterPacket} and sends {@code KoboldStatePacket};
 *       the server calls {@code setDismounted()} (per-girl flag) and the girl
 *       lerps ~40 ticks to {@code TARGET_POS} (see
 *       {@code RotationHelper.lerpVec3d} — INT variant!), then anchors and
 *       calls {@code startChosenScene()} to pick the scene action.</li>
 *   <li>Progression: sound-keyframe transitions in {@code registerControllers}
 *       (primary) + SERVER-side follow-ups in {@link #tickFollowUpTransitions()}
 *       + input (sneak/jump via {@code HandlePlayerMovement}).</li>
 *   <li>End: the cum action's {@code xxx_cumDone} keyframe calls
 *       {@link #resetCameraAndPhysics()} -&gt; {@code resetLocalPlayerClientState()}
 *       -&gt; single-arg {@code ResetGirlPacket} = FULL reset (player physics +
 *       girl release, {@code reinitTasks()}).</li>
 * </ol>
 * <p>
 * <b>Pitfalls:</b>
 * <ul>
 *   <li>On the client, data-manager writes MUST go through
 *       {@link #changeDataParameterFromClient(String, String)} — writing the
 *       data manager directly on the client never reaches the server.</li>
 *   <li>{@link #onUpdate()} must never {@code setDead} the girl — the original
 *       jar has no removal there; a deobf-regression did and made girls
 *       vanish on benign tick exceptions.</li>
 *   <li>{@link #resetGirlState()} (R-Shift) sends the two-arg TRUE packet
 *       (player-only reset); the natural scene end uses the single-arg packet.
 *       See {@code ResetGirlPacket}.</li>
 * </ul>
 */
public abstract class BaseGirlEntity extends PortMob implements GeoEntity {
   protected static final long TICK_RATE = 20L;
   private final AnimatableInstanceCache animationFactory = GeckoLibUtil.createInstanceCache(this);
   public WaterAvoidingRandomStrollGoal wanderGoal;
   public WatchClosestGirlGoal watchClosestGirlGoal;
   public static HashSet<BaseGirlEntity> GLOBAL_GIRL_CACHE = new HashSet<>();
   public Vec3 cameraOriginPos;
   protected float cameraYaw;
   /// Old 1.12 `dataManager` handle (see [PortDataManager]). Assigned in `defineSynchedData`, before field initializers.
   public PortDataManager entityDataManager;
   public PathNavigation pathNavigator;
   public Vec3 homePos = Vec3.ZERO;
   public ThrownEnderpearl activeEnderPearl;
   public float scaleFactor = 1.0F;
   public boolean isSpecialState = false;
   private boolean isLocallyRegistered = false;
   HashMap<String, Vec3> boneOffsetCache = new HashMap<>();
   public static final EntityDataAccessor<String> MASTER = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> IS_ANCHORED = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<String> TARGET_POS = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Float> YAW_ROTATION = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.FLOAT);
   public static final EntityDataAccessor<String> GIRL_ID = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Integer> OUTFIT_INDEX = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.INT);
   /// Synced: she is horny (the horny potion on her, or a wild girl out to catch someone): a few pink hearts round her.
   public static final EntityDataAccessor<Boolean> HORNY_HEARTS = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.BOOLEAN);
   /// Ticks between her hearts while horny.
   static final int HEART_TICKS = 34;
   /// [Pregnancy] state: `"<game time conceived>|<father uuid>"`, "" when she isn't pregnant (synced, saved).
   public static final EntityDataAccessor<String> PREGNANCY = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The condom of her running scene ([Pregnancy]): -1 none, 0-4 the loads in it, [#CONDOM_TORN] torn (synced: the
   /// partner's model and the x-ray view show it).
   public static final EntityDataAccessor<Integer> CONDOM = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.INT);
   public static final int CONDOM_TORN = 10;
   /// A Warden condom on him this scene (item [com.goonercraft.item.WardenCondomItem]): his dick is the Warden's,
   /// but it holds nothing - the load goes into her and it is used up.
   public static final int CONDOM_WARDEN = 20;
   /// A normal condom burning up in the blaze girl / freezing and shattering in the snow girl ([CondomElements]).
   public static final int CONDOM_BURNING = 30;
   public static final int CONDOM_FREEZING = 31;
   /// The look of the condom on him this scene (`kind|rgb`: `fire` / `ice` / "", dye colour or -1).
   public static final EntityDataAccessor<String> CONDOM_LOOK = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// [Genes] of a girl born from a [Pregnancy]: `"<hair>|<eyes>|<tan>"`, "" for any other girl (synced, saved).
   public static final EntityDataAccessor<String> GENES = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The second player in her scene ([JoinScenes]): his uuid, "" for none (synced, not saved).
   public static final EntityDataAccessor<String> JOINER = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The player she bonds with ([BondLock]): `uuid|name`, "" for nobody yet (synced, saved).
   public static final EntityDataAccessor<String> BONDING = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> CUR_ACTION = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> GIRL_HAND_STATES = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The variant scene (`base`, a community pack) she plays instead of its base scene, or "" ([#runningScene]).
   public static final EntityDataAccessor<String> SCENE_VARIANT = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> INTERACTION_PARTNER_UUID = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> WALK_SPEED = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> CUSTOM_MODEL_KEY = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The skin she wears, "" = her own look: `<pack file name>` of one of her master's unlocked skins
   /// ([com.goonercraft.reskin.GirlSkins]). Hers alone - other girls of her type keep their look.
   public static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The player who is her ([com.goonercraft.genderfluid.GenderFluid]: he drank the Gender Fluid potion and
   /// picked her), "" = an ordinary girl. She goes where he goes, other players book her scenes and he accepts them.
   public static final EntityDataAccessor<String> PLAYER_OWNER = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// The condom garter of the player who is her (his own garter slots, `loads/rgb` per slot like
   /// [AbstractGirlNpcEntity#TROPHIES]), "" for none.
   public static final EntityDataAccessor<String> PLAYER_TROPHIES = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// A player's girl body walking to her scene (her bed for a bed scene), synced: no step runs and her partner may be
   /// cleared meanwhile, but she is busy (the Gender Fluid code must not snap her back onto him, his view is hers).
   public static final EntityDataAccessor<Boolean> WALKING_TO_SCENE = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<String> CUSTOM_NAME = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// What he drew on her with the marker ([com.goonercraft.paint.Paint]). Synced and saved.
   public static final EntityDataAccessor<int[]> PAINT = SynchedEntityData.defineId(BaseGirlEntity.class, PortEntitySetup.INT_ARRAY);
   /// SERVER: while a player draws on her she is undressed: her outfit before (-1: nobody draws), and who draws.
   public int paintOutfitBefore = -1;
   public java.util.UUID painter;
   /// SERVER: where she stands while drawn on.
   Vec3 paintSpot;
   /// The partner paid for this scene with a horny potion ([#grantFreeService]); PAYMENT steps are skipped.
   public static final EntityDataAccessor<Boolean> FREE_SERVICE = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.BOOLEAN);
   /// Server scenes ([com.goonercraft.scene.ServerScenes]): what the server's step clock decided that every client must
   /// play the same way, `<variant>;<jump pose step>;<loop restarts>` ([SceneClock#sync]). Synced, not saved.
   public static final EntityDataAccessor<String> SCENE_CLOCK = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.STRING);
   /// A companion's gear for the clients (her model's armor, the held weapon or bow, her menu's gear panel): the
   /// [Companion]'s inventory slots 0..5 (weapon, bow, helmet, chest, legs, boots), written every tick by her. Here and
   /// not on [AbstractGirlNpcEntity] so every companion (Jenny's kind and the scene girls like Amber) shares the keys.
   public static final EntityDataAccessor<ItemStack> WEAPON = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<ItemStack> BOW = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<ItemStack> HELMET_SLOT = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<ItemStack> CHEST_SLOT = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<ItemStack> LEGS_SLOT = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<ItemStack> BOOTS_SLOT = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.ITEM_STACK);
   /// Set by the follow goal: 0 idle, 1 melee (weapon in hand), 2 bow.
   public static final EntityDataAccessor<Integer> ATTACK_MODE = SynchedEntityData.defineId(BaseGirlEntity.class, EntityDataSerializers.INT);
   private int freeServiceTicks;
   private boolean freeServiceStarted;
   /// Old 1.12 `EntityLivingBase.HAND_STATES` (now `LivingEntity.DATA_LIVING_ENTITY_FLAGS`).
   public static final EntityDataAccessor<Byte> HAND_STATES = DATA_LIVING_ENTITY_FLAGS;
   protected static final List<Item> TEMPTATION_ITEMS = Arrays.asList(Items.EMERALD, Items.DIAMOND, Items.GOLD_INGOT, Items.ENDER_PEARL);
   public GirlAnimationController actionController;
   public GirlAnimationController movementController;
   public GirlAnimationController eyesController;
   HashMap<String, SimpleEntry<Integer, Integer>> animationVariantMap = new HashMap<>();
   public List<String> boneTrackingList = new ArrayList<>();
   protected List<Entry<BoneType, Entry<List<String>, Integer>>> customPartsData = null;

   private Entity.RemovalReason portRemovalReason = null;
   /// Client-only per-entity render data (bone cache of the last render pass); never touched on the server.
   public Object portClientData = null;

   /** Sets the walk-mode state (WALK/FAST_WALK/RUN) stored in the data manager. */
   public void setWalkSpeed(BaseGirlEntity.BaseGirlEntityState state) {
      this.getEntityData().set(WALK_SPEED, state.toString());
   }

   /** @return the current walk-mode state */
   public BaseGirlEntity.BaseGirlEntityState getWalkType() {
      return BaseGirlEntity.BaseGirlEntityState.valueOf(this.getEntityData().get(WALK_SPEED));
   }

   /// CLIENT: a change asked of the server for her ([#changeDataParameterFromClient]), for code outside her class.
   public void sendChange(String key, String value) {
      this.changeDataParameterFromClient(key, value);
   }

   protected void changeDataParameterFromClient(String key, String value) {
      if (!this.level().isClientSide()) {   // her menu code run on the server (a scene a bot asked for): applied directly
         ChangeDataParameterPacket.apply(this, key, value);
         return;
      }

      PacketHandler.networkWrapper.sendToServer(new ChangeDataParameterPacket(this.getGirlId(), key, value));
   }

   /** @return this girl's persistent UUID, minted on first access if unset */
   public UUID getGirlId() {
      try {
         return UUID.fromString(this.getEntityData().get(GIRL_ID));
      } catch (Exception ex) {
         UUID id = UUID.randomUUID();
         this.getEntityData().set(GIRL_ID, id.toString());
         return id;
      }
   }

   /** @return the current scene action (state stored in the data manager) */
   public Action getCurrentAction() {
      return Action.valueOf(this.getEntityData().get(CUR_ACTION));
   }

   /**
    * Sets the girl's current scene action (CLIENT: routed through a
    * ChangeDataParameterPacket; SERVER: applied directly, resetting the
    * action's tick counter). ATTACK is only allowed from {@link Action#NULL}.
    * @param action the target state; null is treated as {@link Action#NULL}
    */
   public void setCurrentAction(Action action) {
      Action previousAction = this.getCurrentAction();
      SceneDebug.log(SceneDebug.ACTIONS, "setCurrentAction %s -> %s (%s, remote=%s, anchored=%s)", this.getDisplayNameText(), previousAction, action, this.level().isClientSide(), this.isAnchored());
      if (previousAction != action) {
         if (action != Action.ATTACK || previousAction == Action.NULL) {
            action = action == null ? Action.NULL : action;
            if (this.level().isClientSide()) {
               if (!GirlScenes.localOnly) {   // the server ended her scene: the client tidies up without asking again
                  this.changeDataParameterFromClient("currentAction", action.toString());
               }
            } else {
               this.getEntityData().set(CUR_ACTION, action.toString());
            }
         }
      }
   }

   /** @return the outfit/model index (0 = nude, 1 = dressed) */
   public int getOutfitIndex() {
      return this.getEntityData().get(OUTFIT_INDEX);
   }

   /** Sets the outfit index; on the client this is routed through a packet. */
   public void setOutfitIndex(int index) {
      if (this.level().isClientSide()) {
         this.changeDataParameterFromClient("currentModel", String.valueOf(index));
      } else {
         this.getEntityData().set(OUTFIT_INDEX, index);
      }
   }

   public boolean isCustomType() {
      return false;
   }

   /** @return the player this girl is currently having sex with, or null */
   @Nullable
   public Player getPlayerEntity() {
      UUID uuid = this.getInteractionPlayerUUID();
      return uuid == null ? null : this.level().getPlayerByUUID(uuid);
   }

   public static void sendMessageToTrackingPlayers(BaseGirlEntity girl, String message) {
      GirlVoice.sendMessageToTrackingPlayers(girl, message);
   }

   public static void girlPlaySound(BaseGirlEntity girl, SoundEvent sound, boolean atPlayer) {
      GirlVoice.girlPlaySound(girl, sound, atPlayer);
   }

   public static void girlPlaySound(BaseGirlEntity girl, SoundEvent sound) {
      GirlVoice.girlPlaySound(girl, sound);
   }

   public static void playRandomSound(BaseGirlEntity girl, SoundEvent[] sounds) {
      GirlVoice.playRandomSound(girl, sounds);
   }

   public static void playRandomSound(BaseGirlEntity girl, SoundEvent[] sounds, boolean atPlayer) {
      GirlVoice.playRandomSound(girl, sounds, atPlayer);
   }

   /// Client only: a point one block from the local player towards this entity.
   public Vec3 getVectorTowardPlayer() {
      Vec3 playerPos = PortEntityClient.playerPosition();
      Vec3 girlPos = this.position();
      Vec3 dir = girlPos.subtract(playerPos).normalize();
      return playerPos.add(dir);
   }

   /** @return UUID of the player bound to this girl's scene, or null */
   @Nullable
   public UUID getInteractionPlayerUUID() {
      String uuidStr = this.getEntityData().get(INTERACTION_PARTNER_UUID);
      return uuidStr.equals("null") ? null : UUID.fromString(uuidStr);
   }

   /// The player bound to this girl's scene, or null (none set, or not in this world). Use this instead of
   /// `getPlayerByUUID(getInteractionPlayerUUID())`: the game's lookup throws on a null id (a world crash).
   @Nullable
   public Player interactionPlayer() {
      UUID id = this.getInteractionPlayerUUID();
      return id == null ? null : this.level().getPlayerByUUID(id);
   }

   public void setInteractionPlayerUUID(UUID uuid) {
      if (this.level().isClientSide()) {
         if (uuid == null) {
            this.changeDataParameterFromClient("playerSheHasSexWith", null);
         } else {
            this.changeDataParameterFromClient("playerSheHasSexWith", uuid.toString());
         }
      } else {
         if (uuid == null) {
            this.getEntityData().set(INTERACTION_PARTNER_UUID, "null");
         } else {
            this.getEntityData().set(INTERACTION_PARTNER_UUID, uuid.toString());
            this.lastPartner = uuid;
         }
      }
   }

   /// SERVER: the last player set as her partner (an `await_partner` step picks him again after her code cleared the
   /// partner for a walk, e.g. Jenny to her bed; [GirlScenes#awaitPartnerOnServer]).
   UUID lastPartner;

   public void setInteractionPlayer(@Nonnull Player player) {
      this.setInteractionPlayerUUID(player.getUUID());
   }

   /** @return the anchored target position ("0|0|0" if unset), used by the renderer/state machine */
   public Vec3 getTargetPosition() {
      String[] parts = this.getEntityData().get(TARGET_POS).split("\\|");
      return new Vec3(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
   }

   /** Sets the target position; on the client routed through a packet. */
   public void setTargetPosition(Vec3 pos) {
      if (this.level().isClientSide()) {
         String formatted = pos.x + "f" + pos.y + "f" + pos.z + "f";
         this.changeDataParameterFromClient("targetPos", formatted);
      } else {
         this.getEntityData().set(TARGET_POS, pos.x + "|" + pos.y + "|" + pos.z);
      }
   }

   public void setTargetPositionDirect(Vec3 pos) {
      this.getEntityData().set(TARGET_POS, pos.x + "|" + pos.y + "|" + pos.z);
   }

   /** @return the anchored yaw rotation of the girl */
   public Float getYawRotation() {
      return this.getEntityData().get(YAW_ROTATION);
   }

   public void setYawRotation(float yaw) {
      this.getEntityData().set(YAW_ROTATION, yaw);
   }

   /** Anchors the girl to {@link #getTargetPosition()}; on the client routed through a packet. */
   public void setAnchored(boolean anchored) {
      if (this.level().isClientSide()) {
         this.changeDataParameterFromClient("shouldbeattargetpos", String.valueOf(anchored));
      } else {
         this.getEntityData().set(IS_ANCHORED, anchored);
      }
   }

   /** @return true while the girl is locked to her target position/yaw */
   public boolean isAnchored() {
      return this.getEntityData().get(IS_ANCHORED);
   }

   /// Only a girl who came in a wild mob's place (GirlSpawns), until a player has had to do with her.
   protected boolean canDespawn() {
      return this.entityTags().contains(com.goonercraft.worldgen.GirlSpawns.VISITOR);
   }

   @Override
   public boolean removeWhenFarAway(double distSqr) {
      return !this.playerOwned() && this.canDespawn();
   }

   protected BaseGirlEntity(EntityType<? extends BaseGirlEntity> type, Level world) {
      super(type, world);
      this.pathNavigator = this.getNavigation();
      if (world.isClientSide()) {
         this.initAnimationControllers();
      }

      PathNavigation navigator = this.getNavigation();
      if (navigator instanceof GroundPathNavigation ground) {
         ground.setCanOpenDoors(true);
      }

      // 1.12 ran initEntityAI() from the EntityLiving constructor (server and client); 26.3 only registers goals on
      // the server, after the PortTasks fields exist.
      if (world instanceof ServerLevel) {
         this.initEntityAI();
      }

      this.refreshDimensions();
   }

   protected void initAnimationControllers() {
      this.actionController = new GirlAnimationController<>(this, "action", 0.0F, this::posedPredicate);
      this.movementController = new GirlAnimationController<>(this, "movement", 5.0F, this::posedPredicate);
      this.eyesController = new GirlAnimationController<>(this, "eyes", 10.0F, this::posedPredicate);
   }

   @Override
   protected final void defineSynchedData(SynchedEntityData.Builder builder) {
      super.defineSynchedData(builder);
      if (this.entityDataManager == null) {
         this.entityDataManager = new PortDataManager(this);
      }

      this.entityDataManager.portBegin(builder);

      try {
         this.entityInit();
      } finally {
         this.entityDataManager.portEnd();
      }
   }

   /// Old 1.12 `entityInit()`: register synced data with `this.entityDataManager.register(KEY, default)` (call super first).
   protected void entityInit() {
      this.entityDataManager.register(GIRL_ID, UUID.randomUUID().toString());
      this.entityDataManager.register(OUTFIT_INDEX, 1);
      this.entityDataManager.register(HORNY_HEARTS, false);
      this.entityDataManager.register(CUR_ACTION, Action.NULL.toString());
      this.entityDataManager.register(GIRL_HAND_STATES, "");
      this.entityDataManager.register(SCENE_VARIANT, "");
      this.entityDataManager.register(INTERACTION_PARTNER_UUID, "null");
      this.entityDataManager.register(IS_ANCHORED, false);
      this.entityDataManager.register(YAW_ROTATION, 0.0F);
      this.entityDataManager.register(TARGET_POS, "0|0|0");
      this.entityDataManager.register(MASTER, "");
      this.entityDataManager.register(WALK_SPEED, BaseGirlEntity.BaseGirlEntityState.WALK.toString());
      this.entityDataManager.register(CUSTOM_MODEL_KEY, "");
      this.entityDataManager.register(SKIN, "");
      this.entityDataManager.register(CUSTOM_NAME, "");
      this.entityDataManager.register(PAINT, new int[0]);
      this.entityDataManager.register(FREE_SERVICE, false);
      this.entityDataManager.register(PREGNANCY, "");
      this.entityDataManager.register(CONDOM, -1);
      this.entityDataManager.register(CONDOM_LOOK, "|-1");
      this.entityDataManager.register(GENES, "");
      this.entityDataManager.register(JOINER, "");
      this.entityDataManager.register(BONDING, "");
      this.entityDataManager.register(PLAYER_OWNER, "");
      this.entityDataManager.register(PLAYER_TROPHIES, "");
      this.entityDataManager.register(WALKING_TO_SCENE, false);
      this.entityDataManager.register(SCENE_CLOCK, "");
      this.entityDataManager.register(ATTACK_MODE, 0);
      this.entityDataManager.register(WEAPON, ItemStack.EMPTY);
      this.entityDataManager.register(BOW, ItemStack.EMPTY);
      this.entityDataManager.register(HELMET_SLOT, ItemStack.EMPTY);
      this.entityDataManager.register(CHEST_SLOT, ItemStack.EMPTY);
      this.entityDataManager.register(LEGS_SLOT, ItemStack.EMPTY);
      this.entityDataManager.register(BOOTS_SLOT, ItemStack.EMPTY);
   }

   /// The player who is her (Gender Fluid), or null.
   public UUID playerOwner() {
      String owner = this.entityDataManager.get(PLAYER_OWNER);
      if (owner == null || owner.isEmpty()) {
         return null;
      }

      try {
         return UUID.fromString(owner);
      } catch (IllegalArgumentException ex) {
         return null;
      }
   }

   /// Whether a player is her (Gender Fluid).
   public boolean playerOwned() {
      return this.playerOwner() != null;
   }

   /// A player's girl body is made again from his saved choice each time he logs in, never saved with the world.
   @Override
   public boolean shouldBeSaved() {
      return !this.playerOwned() && super.shouldBeSaved();
   }

   @Override
   public void onAddedToLevel() {
      super.onAddedToLevel();
      if (!this.level().isClientSide()) {
         GirlIndex.add(this);
      }
   }

   @Override
   public void onRemovedFromLevel() {
      super.onRemovedFromLevel();
      if (!this.level().isClientSide()) {
         GirlIndex.remove(this);
      }
   }

   @Override
   public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
      super.onSyncedDataUpdated(key);
      if (key == GIRL_ID && this.isAddedToLevel() && !this.level().isClientSide() && !this.isRemoved()) {
         GirlIndex.reindex(this);
      }
   }

   public void setLocallyRegistered(boolean registered) {
      this.isLocallyRegistered = registered;
      if (registered) {
         GirlRegistry.registerGirl(this);
      } else {
         GirlRegistry.unregisterGirl(this);
      }
   }

   public boolean isLocallyRegistered() {
      return this.isLocallyRegistered;
   }

   public static List<BaseGirlEntity> getGirlEntityList() {
      return GirlLookup.getGirlEntityList();
   }

   public static List<BaseGirlEntity> getGirlEntityList(Level level) {
      return GirlLookup.getGirlEntityList(level);
   }

   public static List<BaseGirlEntity> getGirlEntityList(boolean clientSide) {
      return GirlLookup.getGirlEntityList(clientSide);
   }

   public boolean canBeInteractedWith() {
      return true;
   }

   /// Old 1.12 `applyEntityAttributes()`. Subclasses: `return BaseGirlEntity.createAttributes().add(...)` (or their parent's).
   public static AttributeSupplier.Builder createAttributes() {
      return Mob.createMobAttributes()
         .add(Attributes.MAX_HEALTH, 20.0)
         .add(Attributes.MOVEMENT_SPEED, 0.5)
         .add(Attributes.FOLLOW_RANGE, 30.0)
         .add(Attributes.TEMPT_RANGE, 10.0);   // 26.3 TemptGoal reads it (1.12 EntityAITempt used a fixed 10)
   }

   /// 26.3 calls this from the Mob constructor before our fields exist; goals are added by [#initEntityAI] instead.
   @Override
   protected final void registerGoals() {
   }

   /// Old 1.12 `initEntityAI()`: add goals with `this.tasks.addTask(priority, goal)` (server side only).
   protected void initEntityAI() {
      this.wanderGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(0, new FloatGoal(this));
      this.tasks.addTask(2, new TemptGoal(this, 0.4, stack -> TEMPTATION_ITEMS.contains(stack.getItem()), false));
      this.tasks.addTask(3, new DoorInteractAiGoal(this));
      this.tasks.addTask(5, this.watchClosestGirlGoal);
      this.tasks.addTask(5, this.wanderGoal);
   }

   @Override
   protected final void addAdditionalSaveData(ValueOutput output) {
      this.writeEntityToNBT(output);
   }

   @Override
   protected final void readAdditionalSaveData(ValueInput input) {
      this.readEntityFromNBT(input);
   }

   /// Old 1.12 `writeEntityToNBT` (call super to keep the vanilla data).
   public void writeEntityToNBT(ValueOutput nbt) {
      GirlSaveData.write(this, nbt);
      super.addAdditionalSaveData(nbt);
   }

   protected boolean supportsCustomModels() {
      return isValidGirl(this);
   }

   /// Old 1.12 `readEntityFromNBT` (call super to keep the vanilla data).
   public void readEntityFromNBT(ValueInput nbt) {
      super.readAdditionalSaveData(nbt);
      GirlSaveData.read(this, nbt);
   }

   public boolean shouldRenderModel() {
      return true;
   }

   @Override
   protected void customServerAiStep(ServerLevel level) {
      super.customServerAiStep(level);
      this.updateAITasks();
   }

   /// Whether her current scene costs nothing: the partner used a horny potion on her ([#grantFreeService]), or
   /// (1.12) she is under the potion herself (splash potion).
   public boolean servesFree() {
      return this.entityDataManager.get(FREE_SERVICE) || this.isPotionActive(com.goonercraft.potion.HornyPotion.HORNY_POTION)
         || this.playerOwned();   // a player (Gender Fluid) takes no payment
   }

   /// SERVER: her next scene is free (the player's horny potion paid for it).
   public void grantFreeService() {
      this.entityDataManager.set(FREE_SERVICE, true);
      this.freeServiceTicks = 0;
      this.freeServiceStarted = false;
   }

   /// SERVER: a free service lasts until the scene it paid for is over, or 60 s if no scene starts.
   private void portTickFreeService() {
      if (!this.entityDataManager.get(FREE_SERVICE)) {
         return;
      }

      boolean inScene = this.getCurrentAction() != Action.NULL || this.getInteractionPlayerUUID() != null;
      this.freeServiceStarted |= inScene;
      if (this.freeServiceStarted ? !inScene : ++this.freeServiceTicks > 1200) {
         this.entityDataManager.set(FREE_SERVICE, false);
      }
   }

   /** Holds the girl at her anchor position when anchored, then re-applies custom parts. */
   public void updateAITasks() {
      if (!this.level().isClientSide()) {
         this.portTickFreeService();
         Pregnancy.tick(this);
         JoinScenes.tick(this);
      }

      if (this.getInteractionPlayerUUID() != null || this.isAnchored()) {
         SceneDebug.log(SceneDebug.AI_TICK, "AI %s remote=%s dead=%s tick=%d anchored=%s action=%s target=%s interact=%s", this.getDisplayNameText(), this.level().isClientSide(), this.isRemoved(), this.tickCount, this.getEntityData().get(IS_ANCHORED), this.getCurrentAction(), this.getTargetPosition(), this.getInteractionPlayerUUID());
      } else if (this.tickCount % 40 == 0) {
         SceneDebug.log(SceneDebug.AI_TICK, "updateAITasks %s remote=%s anchored=%s action=%s target=%s interact=%s", this.getDisplayNameText(), this.level().isClientSide(), this.getEntityData().get(IS_ANCHORED), this.getCurrentAction(), this.getTargetPosition(), this.getInteractionPlayerUUID());
      }

      if (this.getEntityData().get(IS_ANCHORED)) {
         this.setYHeadRot(this.getYawRotation());
         // her pitch kept (a kobold looking up at him in her menu): 0 here snapped her head down every tick
         this.absSnapTo(this.getTargetPosition().x, this.getTargetPosition().y, this.getTargetPosition().z, this.getYawRotation(), this.getXRot());
         this.setRot(this.getYawRotation(), this.getXRot());
      }

      if (this.homePos.equals(Vec3.ZERO)) {
         this.homePos = Vec3.atLowerCornerOf(this.blockPosition());
      }

      this.updateCustomModelParts();
   }

   /// 1.12 sent every synced value to a player that starts tracking the entity; see [PortDataManager#portPackAll].
   @Override
   public void startSeenByPlayer(ServerPlayer player) {
      super.startSeenByPlayer(player);
      player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(this.getId(), this.entityDataManager.portPackAll()));
   }

   @Override
   public final void tick() {
      this.onUpdate();
      if (!this.level().isClientSide() && !this.isRemoved()) {
         this.scenes().serverTick();   // server scenes: her step clock (nothing while they are off or no step runs)
      }
   }

   /// She comes over and stands in front of a player while he has her menu open ([GirlAttention]).
   private final GirlAttention attention = new GirlAttention(this);

   public void attend(Player player) {
      this.attention.attend(player);
   }

   public void stopAttending(Player player) {
      this.attention.stopAttending(player);
   }

   /// The waiting step being timed by [#tickSceneWait], and for how long.
   private SceneDefinition.Step waitStep;
   private int waitTicks;
   /// How long a waiting step (a loop only Shift leaves) plays before the scene goes on by itself.
   public static final int SCENE_WAIT_TICKS = 30;

   /// CLIENT: every scene starts by itself (ROADMAP 5, one behaviour for every girl): a waiting loop that only Shift
   /// leaves (Bia's and the villager women's intros, the snow girl's waits, the goblin's idle) moves on after
   /// [#SCENE_WAIT_TICKS] as if Shift was pressed. Shift still speeds the scene up. A step the server runs is timed
   /// by its clock instead ([SceneClock#tickWait]).
   void tickSceneWait() {
      SceneDefinition.Step step = this.level().isClientSide() && this.isControlledByLocalPlayer() && !ServerScenes.serverDrives(this) ? this.scenes().step() : null;
      if (step == null || !step.loop || step.shift == null || step.finish != null) {
         this.waitStep = null;
         return;
      }

      if (step != this.waitStep) {
         this.waitStep = step;
         this.waitTicks = 0;
      }

      if (++this.waitTicks == SCENE_WAIT_TICKS) {
         triggerFastSexAction(PortEntityClient.localPlayer().getUUID());
      }
   }

   /** Called every tick on both sides; advances scene follow-up transitions. */
   public void onUpdate() {
      if (this.level().isClientSide()) {
         if (this.entityDataManager.get(HORNY_HEARTS) && (this.tickCount + this.getId()) % HEART_TICKS == 0) {
            float w = this.getBbWidth() * 0.6F;
            this.level().addParticle(com.goonercraft.PortRegistries.HORNY_PARTICLE.get(), this.getX() + (this.random.nextDouble() - 0.5) * w,
               this.getY() + this.getBbHeight() * (0.55 + this.random.nextDouble() * 0.4), this.getZ() + (this.random.nextDouble() - 0.5) * w, 0.0, 0.0, 0.0);
         }
      } else if (this.tickCount % 10 == 0) {
         boolean horny = this.getCurrentAction() == Action.NULL
            && (this.isPotionActive(com.goonercraft.potion.HornyPotion.HORNY_POTION) || this.wantsPartner());
         if (this.entityDataManager.get(HORNY_HEARTS) != horny) {
            this.entityDataManager.set(HORNY_HEARTS, horny);
         }
      }

      if (!this.level().isClientSide()) {
         this.attention.tick();
         if (this.painter != null && this.paintSpot != null) {   // drawn on: she stays right where she stood (her AI walked her off)
            this.getNavigation().stop();
            this.setDeltaMovement(Vec3.ZERO);
            if (this.position().distanceToSqr(this.paintSpot) > 1.0E-4) {
               this.setPos(this.paintSpot.x, this.paintSpot.y, this.paintSpot.z);
            }
         }

         if (this.painter != null && this.tickCount % 20 == 0) {   // he left without closing the drawing: her clothes back on
            Player who = this.level().getPlayerByUUID(this.painter);
            if (who == null || who.distanceTo(this) > 12.0F) {
               this.endPainting();
            }
         }
         if (this.tickCount % 40 == 5) {   // the original of her kind, or a lookalike (Kinds)
            com.goonercraft.dialogue.Kinds.decide(this);
         }
      }

      if (this.skinBeforeScene != null && this.getCurrentAction() == Action.NULL && this.getInteractionPlayerUUID() == null) {
         this.endSceneSkin();   // the scene that put a pack on her is over
      }

      this.tickSceneWait();
      if (this.level().isClientSide()) {
         this.scenes().clientTick();   // server scenes: whether her partner holds "faster" goes to the server
      }

      // Scene-state heartbeat: bounded logging while a scene is active so the
      // tick continuity of the girl can be verified in the built jar.
      if (this.getInteractionPlayerUUID() != null || this.isAnchored()) {
         if (this.tickCount % 5 == 0) {
            SceneDebug.log(SceneDebug.HEARTBEAT, "HEARTBEAT %s remote=%s dead=%s tick=%d action=%s anchored=%s interact=%s", this.getDisplayNameText(), this.level().isClientSide(), this.isRemoved(), this.tickCount, this.getCurrentAction(), this.isAnchored(), this.getInteractionPlayerUUID());
         }
      }
      // Defensive: older buggy builds could leave a girl with a corrupted ride
      // (stale reference to a removed entity, or a ride whose passenger chain is
      // inconsistent). Vanilla's passenger handling NPEs on such state during the
      // tick; clear it before super so old worlds load instead of crashing in
      // EntityLivingBase. This is a DISMOUNT-ONLY guard: it never removes the
      // girl. The original jar has no setDead anywhere in onUpdate — the
      // previous "harden onUpdate" attempt (be258ed) deleted girls on ANY tick
      // exception, which is what made Jenny/Bia disappear and stay gone on
      // reload. The current narrowed variant still deletes girls whenever an NPE
      // happens while the girl is riding (which is the normal state during
      // follow-mode riding and some scenes). Jar-faithful behavior = tick
      // through, never setDead.
      if (!this.level().isClientSide()) {
         try {
            Entity ride = this.getVehicle();
            if (ride != null && (ride.isRemoved() || !ride.isAlive())) {
               this.stopRiding();
            }
         } catch (Throwable t) {
            // corrupt chain — force-dismount via the field-clearing path
            this.stopRiding();
         }
      }
      super.tick();
      if (!this.level().isClientSide()) {
         this.syncWalkingToScene();
      }

      this.tickFollowUpTransitions();
   }

   protected void updateCustomModelParts() {
      GirlParts.updateCustomModelParts(this);
   }

   /**
    * Advances the scene: when the current action's tick counter reaches its
    * length, transitions to the action's follow-up (SERVER side only).
    * Jar-faithful: has NO hasPlayer reset branch (see DOCUMENTATION 2p).
    */
   protected void tickFollowUpTransitions() {
      Action action = this.getCurrentAction();
      if (action != this.ticksAction) {   // a new action (any side, however it changed): counted from 0
         this.ticksAction = action;
         this.actionTicks = 0;
      }

      if (++this.actionTicks >= action.length) {
         if (action.followUp != null && !this.level().isClientSide()) {
            SceneDebug.log(SceneDebug.ACTIONS, "tickFollowUp %s: followUp %s -> %s", this.getDisplayNameText(), action, action.followUp);
            this.setCurrentAction(action.followUp);
         }
      }
   }

   /// The action [#actionTicks] counts, and how many of her ticks it has run on this side (was the shared
   /// `Action.ticksPlaying` of every girl in every world).
   private Action ticksAction;
   private int actionTicks;

   /// Ticks her current action has run on this side (0 on the tick it changed).
   public int actionTicks() {
      return this.getCurrentAction() == this.ticksAction ? this.actionTicks : 0;
   }

   /// Her current action counts from 0 again (her animation restarted, [com.goonercraft.networking.ResetControllerPacket]).
   public void resetActionTicks() {
      this.ticksAction = this.getCurrentAction();
      this.actionTicks = 0;
   }

   protected void tickPathVelocity() {
      Path path = this.getNavigation().getPath();
      if (path != null) {
         if (!this.onGround() && !this.isInWater()) {
            int currentIndex = path.getNextNodeIndex();
            int length = path.getNodeCount();
            if (length != currentIndex && length - 1 != currentIndex) {
               Node currentPoint = path.getNode(currentIndex);
               Node nextPoint = path.getNode(currentIndex + 1);
               Vec3 delta = new Vec3(nextPoint.x - currentPoint.x, nextPoint.y - currentPoint.y, nextPoint.z - currentPoint.z);
               Vec3 motion = this.getDeltaMovement();
               this.setDeltaMovement(delta.x / 7.0, motion.y, delta.z / 7.0);
            }
         }
      }
   }

   public void reinitTasks() {
   }

   public boolean openInteractionMenu(Player player) {
      return false;
   }

   /// A wild girl (the snow girl, the slime, an untamed bee): she catches players herself and has no menu, except for
   /// a creative player, who gets one to test her scenes ([#openCreativeMenu]).
   public boolean wildGirl() {
      return false;
   }

   /// A wild girl's scenes a creative player may start from her menu (her scene names).
   public List<String> creativeScenes() {
      return List.of();
   }

   /// SERVER: a creative player picked one of [#creativeScenes]: she starts it with him the way her own catch does.
   public void startCreativeScene(ServerPlayer player, String scene) {
   }

   /// CLIENT: a creative player right-clicks a free wild girl: her menu with her scenes (survival: she decides).
   boolean openCreativeMenu(Player player) {
      if (!this.level().isClientSide() || !this.wildGirl() || !player.isCreative() || this.getCurrentAction() != Action.NULL
         || this.getInteractionPlayerUUID() != null) {
         return false;
      }

      String[] options = this.creativeScenes().stream().filter(name -> this.scenes().named(name) != null)
         .map(name -> CREATIVE_SCENE + name).toArray(String[]::new);
      if (options.length == 0) {
         return false;
      }

      openInventoryGui(player, this, options, false);
      return true;
   }

   /// Her creative menu's options: this plus the scene name (the label is the lang key `action.names.<scene>`).
   public static final String CREATIVE_SCENE = "action.names.";

   /// CLIENT, her menu: a creative scene picked ([#openCreativeMenu]): the server starts it. False for any other option.
   public boolean creativeAction(String action, Player player) {
      if (!this.wildGirl() || !player.isCreative() || !action.startsWith(CREATIVE_SCENE)
         || !this.creativeScenes().contains(action.substring(CREATIVE_SCENE.length()))) {
         return false;
      }

      this.changeDataParameterFromClient("creativeScene", action.substring(CREATIVE_SCENE.length()));
      return true;
   }

   protected static void openInventoryGui(Player player, BaseGirlEntity girl) {
      PortEntityClient.openInteraction(girl, player);
   }

   protected static void openInventoryGui(Player player, BaseGirlEntity girl, String[] options, ItemStack[] rewards, boolean dressUp) {
      PortEntityClient.openInteraction(girl, player, options, rewards, dressUp);
   }

   /// Her character file's price for each of these scenes (empty: free), for the menu.
   protected ItemStack[] servicePrices(java.util.List<com.goonercraft.scene.SceneDefinition> scenes) {
      return scenes.stream().map(scene -> this.scenes().service(scene).price()).map(price -> price == null ? ItemStack.EMPTY : price).toArray(ItemStack[]::new);
   }

   protected static void openInventoryGui(Player player, BaseGirlEntity girl, String[] options, boolean dressUp) {
      PortEntityClient.openInteraction(girl, player, options, null, dressUp);
   }

   public void setHeldItemOverride(ItemStack stack) {
      this.useItem = stack;
   }

   public void setItemUseCount(int count) {
      this.useItemRemaining = count;
   }

   protected static Vec3 getPreviousPosition(BaseGirlEntity girl) {
      return new Vec3(girl.xo, girl.yo, girl.zo);
   }

   public BaseGirlEntity getSelf() {
      return this;
   }

   @Override
   public void remove(Entity.RemovalReason reason) {
      if (!reason.shouldDestroy() && reason != Entity.RemovalReason.CHANGED_DIMENSION) {
         super.remove(reason);
         return;
      }

      this.portRemovalReason = reason;

      try {
         this.setDead();
      } finally {
         this.portRemovalReason = null;
      }
   }

   /// Old 1.12 `setDead()`: called for every destroying removal (kill, discard, dimension change). Overrides call super.
   public void setDead() {
      SceneDebug.log(SceneDebug.SET_DEAD, "setDead %s remote=%s tick=%d action=%s anchored=%s interact=%s riding=%s pos=%s", this.getDisplayNameText(), this.level().isClientSide(), this.tickCount, this.getCurrentAction(), this.isAnchored(), this.getInteractionPlayerUUID(), this.getVehicle(), this.position());
      if (!this.isRemoved()) {
         super.remove(this.portRemovalReason == null ? Entity.RemovalReason.DISCARDED : this.portRemovalReason);
      }
   }

   /// 1.12 also called `setDead()` on the client when the server removed the entity.
   @Override
   public void onClientRemoval() {
      super.onClientRemoval();
      Entity.RemovalReason reason = this.getRemovalReason();
      if (reason != null && reason.shouldDestroy()) {
         this.setDead();
      }
   }

   /** Clears the master binding and walk state back to WALK (client routed through a packet). */
   public void goHome() {
      if (this.level().isClientSide()) {
         this.changeDataParameterFromClient("master", "");
         this.changeDataParameterFromClient("walk speed", BaseGirlEntity.BaseGirlEntityState.WALK.toString());
      } else {
         this.getEntityData().set(MASTER, "");
         this.getEntityData().set(WALK_SPEED, BaseGirlEntity.BaseGirlEntityState.WALK.toString());
      }
   }

   protected void alignPlayerToGirl(ServerPlayer player, boolean teleport) {
      player.setDeltaMovement(Vec3.ZERO);
      if (teleport) {
         Vec3 offset = this.getVectorTowardPlayer(0.35);
         player.teleportTo(offset.x, offset.y, offset.z);
      }
   }

   public void snapPlayerToPosition(UUID playerUUID) {
      Player player = this.level().getPlayerByUUID(playerUUID);
      player.setDeltaMovement(Vec3.ZERO);
      Vec3 offset = this.getVectorTowardPlayer(0.35);
      player.teleportTo(offset.x, offset.y, offset.z);
      this.setYawRotation(player.getYHeadRot() + 180.0F);
   }

   protected void triggerActionSync(boolean flag1, boolean flag2, UUID playerUUID) {
      if (this.level().isClientSide()) {
         PacketHandler.networkWrapper.sendToServer(new KoboldStatePacket(this.getGirlId(), playerUUID, flag1, flag2));
      } else {
         KoboldStatePacket.Handler.sendState(this.getGirlId(), playerUUID, flag1, flag2);
      }
   }

   public static BaseGirlEntity getClientGirlEntity(UUID girlId) {
      return GirlLookup.getClientGirlEntity(girlId);
   }

   public static BaseGirlEntity getServerGirlEntity(UUID girlId) {
      return GirlLookup.getServerGirlEntity(girlId);
   }

   public static ArrayList<BaseGirlEntity> girlList(UUID girlId) {
      return GirlLookup.girlList(girlId);
   }

   protected BlockPos getNearestBed(BlockPos pos) {
      return this.findNearestBed(pos, 1);
   }

   public BlockPos findNearestBed(BlockPos origin, int radius) {
      return this.findNearestStructureBlock(origin, radius, Blocks.BED.pick(DyeColor.RED), 22, 3, null);
   }

   public void setHandActiveState() {
      this.getEntityData().set(HAND_STATES, Byte.valueOf("1"));
   }

   public void clearHandActiveState() {
      this.getEntityData().set(HAND_STATES, Byte.valueOf("0"));
   }

   public BlockPos findNearestStructureBlock(BlockPos origin, int requiredCount, Block targetBlock, int maxRadius, int heightRange, @Nullable HashSet<Biome> allowedBiomes) {
      return GirlBlockSearch.findNearestStructureBlock(this, origin, requiredCount, targetBlock, maxRadius, heightRange, allowedBiomes);
   }

   protected List<BlockPos> findBlocksInRadius(BlockPos center, Class blockClass, int maxRadius, int height, @Nullable HashSet<Biome> biomes) {
      return GirlBlockSearch.findBlocksInRadius(this, center, blockClass, maxRadius, height, biomes);
   }

   /** @return true if this girl is bound to a master player UUID */
   public boolean hasMaster() {
      return !this.getEntityData().get(MASTER).equals("");
   }

   /** @return the master player's UUID, or null if unbounded */
   @Nullable
   public UUID getMasterUUID() {
      String masterUuid = this.getEntityData().get(MASTER);
      if ("".equals(masterUuid)) {
         return null;
      }

      try {
         return UUID.fromString(masterUuid);
      } catch (IllegalArgumentException ex) {
         return null;
      }
   }

   /** @return the master player entity, or null */
   @Nullable
   public Player getMasterPlayer() {
      UUID masterUuid = this.getMasterUUID();
      return masterUuid == null ? null : this.level().getPlayerByUUID(masterUuid);
   }

   /// Old 1.12 `getLootTable()` (the vanilla name is final in 26.3).
   protected ResourceKey<LootTable> portLootTable() {
      return LootTableHandler.JENNY_TABLE;
   }

   /// A girl drops nothing when she dies (she dropped meat: Jenny a porkchop, Ellie beef). A companion still drops the
   /// gear he gave her (GirlFollowGoal.DownedEvents).
   @Override
   protected void dropFromLootTable(ServerLevel level, DamageSource source, boolean playerKilled) {
   }

   public void doAction(String action, UUID uuid) {
   }

   private GirlScenes scenes;
   /// SERVER: loads she took without a condom since [#lastLoadTime] (game time) - more loads, higher chance ([Pregnancy]).
   public int loadsInside;
   public long lastLoadTime;

   /// Her scene-file engine ([GirlScenes]).
   public GirlScenes scenes() {
      if (this.scenes == null) {
         this.scenes = new GirlScenes(this);
      }

      return this.scenes;
   }

   /// Her entity id path - the folder of her scene and character files (`jenny`, `snow_girl`).
   public String sceneFolder() {
      return BuiltInRegistries.ENTITY_TYPE.getKey(this.getType()).getPath();
   }

   /// The running scene file, or null: the one with a step shown as her current action.
   public SceneDefinition runningScene() {
      String variant = this.entityDataManager.get(SCENE_VARIANT);
      if (!variant.isEmpty()) {   // a community pack: same actions as its base scene, other animations
         SceneDefinition scene = com.goonercraft.scene.SceneDefinitions.get(variant);
         if (scene != null && scene.stepOf(this.getCurrentAction()) != null) {
            return scene;
         }
      }

      return this.scenes().sceneOf(this.getCurrentAction());
   }

   /// Walking to a bed: her path has ended a second in but she is still off the spot (glass, a closed room), so she
   /// would walk into the wall for the rest of the 10 s; she goes to it now instead (from the 1.21.1 port
   /// PooPooWumboDoodyCraft).
   protected boolean bedUnreachable(int walkTicks) {
      return walkTicks > 20 && this.getNavigation().isDone() && this.getPositionVector().distanceTo(this.getTargetPosition()) > 1.2;
   }

   /// Server: her own skin while she wears a scene's pack ([SceneDefinition#skin]), null when she doesn't.
   String skinBeforeScene;

   /// Server: puts on a scene's pack for the scene (null: none), remembering her own look.
   public void wearSceneSkin(String pack) {
      if (this.level().isClientSide()) {
         return;
      }

      if (pack == null) {
         this.endSceneSkin();
         return;
      }

      if (this.skinBeforeScene == null) {
         this.skinBeforeScene = this.getEntityData().get(SKIN);
      }

      this.getEntityData().set(SKIN, pack);
   }

   /// Server: her own look back once a scene's pack is no longer needed.
   void endSceneSkin() {
      if (this.skinBeforeScene != null) {
         this.getEntityData().set(SKIN, this.skinBeforeScene);
         this.skinBeforeScene = null;
      }
   }

   /// Which variant scene she plays ("" = none), set when a scene starts ([GirlScenes#start]). A girl whose code starts
   /// scenes on the client (Jenny after her strip animation) sends it to the server, ahead of the step's action.
   public void setSceneVariant(String id) {
      if (!this.level().isClientSide()) {
         this.entityDataManager.set(SCENE_VARIANT, id);
      } else if (!id.equals(this.entityDataManager.get(SCENE_VARIANT))) {
         this.entityDataManager.set(SCENE_VARIANT, id);
         this.changeDataParameterFromClient("sceneVariant", id);
      }
   }

   /// CLIENT: a scene file's `hook` effect - what only her own code can do (camera tricks and the like). Runs on
   /// every client that draws her, in both modes; a part that changes shared state (her action, her partner, a packet
   /// to the server) only while [#clientRunsScene], the server does it in [#onServerSceneHook] otherwise.
   protected void onSceneHook(String hook) {
   }

   /// SERVER, server scenes ([ServerScenes]): the state part of a `hook` effect, when her step clock passes it (once,
   /// whether or not anybody draws her). Hooks that are only looks (camera, trails, sounds) have none.
   protected void onServerSceneHook(String hook) {
   }

   /// Whether this client still advances her running step itself (server scenes off, or a step the server can't time):
   /// the state parts of her hooks run here then.
   protected boolean clientRunsScene() {
      return !ServerScenes.serverDrives(this);
   }

   /// SERVER, server scenes: the scene file's `end` (and hooks that end a scene): what her partner's client did with
   /// [#resetCameraAndPhysics] and the full [ResetGirlPacket]: action back to NULL, the partner's physics and movement
   /// back, her released. The partner's client then only tidies up locally ([GirlScenes#onServerEnd]).
   public void endSceneOnServer() {
      UUID partner = this.getInteractionPlayerUUID();
      this.resetCameraAndPhysics();
      if (partner == null) {
         return;
      }

      ServerPlayer player = PortSide.server() == null ? null : PortSide.server().getPlayerList().getPlayer(partner);
      ResetGirlPacket.Handler.resetGirls(player);   // (a test bot is in no player list: nothing to give back, as before)
      ResetGirlPacket.Handler.resetGirl(this);
      // whose client acted as her partner: him, or for a test bot the player who is her (Gender Fluid)
      UUID tidy = com.goonercraft.genderfluid.GenderFluid.BOTS.contains(partner) && this.playerOwner() != null ? this.playerOwner() : partner;
      ServerPlayer client = PortSide.server() == null ? null : PortSide.server().getPlayerList().getPlayer(tidy);
      if (client != null) {
         PacketHandler.networkWrapper.sendTo(new com.goonercraft.networking.SceneControlPacket(ServerScenes.END, this.getGirlId(), "", false), client);
      }
   }

   /// SERVER: a wild girl out to catch someone just now (her hearts show: [#HORNY_HEARTS]).
   protected boolean wantsPartner() {
      return false;
   }

   /// Her own dick, if she has one: its tip bone and a bone further down it (the way it points). She comes with him
   /// ([com.goonercraft.client.fluid.GirlCum#fromDick]) and drips precum while his edging meter is in the red. Null:
   /// none (most girls).
   public String[] dickBones() {
      return null;
   }

   /// The folder of her animation file (`assets/<modid>/geckolib/animations/<folder>/`): where the server looks up
   /// the timing of her steps first ([com.goonercraft.scene.AnimationTimeline#find]). Default: her entity id.
   public String animationFolder() {
      return this.sceneFolder();
   }

   /// The girl who plays the other part of her two-girl scenes (`partner_goto`), on the server or client side, or null.
   public BaseGirlEntity scenePartner(boolean server) {
      return null;
   }

   /// CLIENT: the animation a scene step plays - her code may swap in one of its own variants (the kobold's left /
   /// right blowjob loop).
   protected String sceneAnimation(SceneDefinition.Step step, String animation) {
      return animation;
   }

   /// Animation state handler for the three controllers (client only; `event.getController()` is the [GirlAnimationController]).
   protected abstract <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event);

   /// CLIENT: a pose she holds whatever she does (the marker's drawing mode: [com.goonercraft.client.paint.PaintClient]),
   /// a full animation name, or null.
   public static java.util.function.Function<BaseGirlEntity, String> POSE_OVERRIDE = girl -> null;

   /// Her action and movement controllers: her own animations, unless she holds a pose ([#POSE_OVERRIDE]).
   private <E extends GeoAnimatable> PlayState posedPredicate(PortAnimationEvent<E> event) {
      String pose = this.level().isClientSide() ? POSE_OVERRIDE.apply(this) : null;
      if (pose != null) {
         // every layer plays the pose: a stopped one still held its last idle frame (legs straight) over it
         event.getController().setAnimation(com.geckolib.animation.RawAnimation.begin().then(pose, com.geckolib.animation.object.LoopType.LOOP));
         return PlayState.CONTINUE;
      }

      return this.animationPredicate(event);
   }

   protected boolean handleActionAnimationOverrides(Action action, String animName, boolean started, PortAnimationEvent event) {
      return false;
   }

   protected void createAnimation(String animName, boolean loop, PortAnimationEvent event, boolean force) {
      GirlAnimations.createAnimation(this, animName, loop, event, force);
   }

   protected void createAnimation(String animName, boolean loop, PortAnimationEvent event) {
      this.createAnimation(animName, loop, event, false);
   }

   protected void playRandomizedAnimation(String animName, int maxVariants, float chance, PortAnimationEvent event, boolean force) {
      GirlAnimations.playRandomizedAnimation(this, animName, maxVariants, chance, event, force);
   }

   protected void playRandomizedAnimation(String animName, int maxVariants, float chance, PortAnimationEvent event) {
      this.playRandomizedAnimation(animName, maxVariants, chance, event, false);
   }

   /// GeckoLib 5 controller registration: call `initAnimationControllers()` if `actionController == null`, then `controllers.add(actionController, movementController, eyesController)`.
   @Override
   public abstract void registerControllers(AnimatableManager.ControllerRegistrar controllers);

   /**
    * Leaves the current scene: sends ResetGirlPacket(uuid, true) on the client
    * (full reset) or resets the bound player on the server. R-Shift keybind hook.
    */
   protected void resetGirlState() {
      if (this.level().isClientSide() && this.isControlledByLocalPlayer()) {
         this.cameraOriginPos = null;
         PacketHandler.networkWrapper.sendToServer(new ResetGirlPacket(this.getGirlId(), true));
      } else if (!this.level().isClientSide()) {
         ResetGirlPacket.Handler.resetGirls((ServerPlayer)this.interactionPlayer());
      }
   }

   public static BaseGirlEntity getCompanionInteractingWithPlayer(Player player) {
      return GirlLookup.getCompanionInteractingWithPlayer(player);
   }

   /// Client only (delegates to the other group's `CustomModelRenderer.getSceneEntityPosition`).
   public Vec3 renderCustomModelTransform(Object mc, CustomModelEntity scene, net.minecraft.world.entity.LivingEntity entity, float partialTicks) {
      return PortEntityClient.renderCustomModelTransform(scene, entity, this, partialTicks);
   }

   public static BaseGirlEntity getGirlByUUID(@Nonnull UUID uuid) {
      return GirlLookup.getGirlByUUID(uuid);
   }

   public static BaseGirlEntity getGirlByUUID(@Nonnull UUID uuid, Boolean serverOnly) {
      return GirlLookup.getGirlByUUID(uuid, serverOnly);
   }

   @Nullable
   public static BaseGirlEntity getActiveSceneInfo(@Nonnull UUID uuid) {
      return GirlLookup.getActiveSceneInfo(uuid);
   }

   public static BaseGirlEntity getActiveSceneInfo(@Nonnull Player player) {
      return GirlLookup.getActiveSceneInfo(player);
   }

   public void onInteractionMenuClosed() {
   }

   /// Whether she is on her way into a scene (walking to a bed etc.) - no action yet, but the scene is still coming.
   /// Used by the auto test so a walk isn't taken for a finished scene.
   /// She lies ready and waits for her partner's click (Jenny's doggy on the bed); the Gender Fluid test bot clicks then.
   public boolean portAwaitingPartner() {
      return false;
   }

   public boolean portWalkingToScene() {
      return false;
   }

   /// SERVER, every tick: [#WALKING_TO_SCENE] follows [#portWalkingToScene] (her walk to the bed someone paid for), so
   /// every client knows she is taken: her menu stays shut for the others ([#busyFor]).
   void syncWalkingToScene() {
      boolean walking = this.portWalkingToScene();
      if (walking != this.entityDataManager.get(WALKING_TO_SCENE)) {
         this.entityDataManager.set(WALKING_TO_SCENE, walking);
      }
   }

   /// Both sides: she is only getting ready for her partner (onto the bed, waiting there for his right-click): not his
   /// scene yet, no scene keys or hints for him.
   public boolean preparing() {
      return false;
   }

   /// CLIENT: she is taken by someone else (walking to a bed for him, waiting there for him, or in a scene with him):
   /// `player` gets no menu (he would pay for nothing) and is told so.
   public boolean busyFor(Player player) {
      UUID partner = this.getInteractionPlayerUUID();
      boolean someoneElse = partner != null && !partner.equals(player.getUUID());
      if (someoneElse || this.entityDataManager.get(WALKING_TO_SCENE)) {
         player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.girl.busy", this.getName()));
         return true;
      }

      return false;
   }

   public void resetCameraAndPhysics() {
      SceneDebug.log(SceneDebug.RESET, "resetCameraAndPhysics %s (remote=%s, action=%s, anchored=%s)", this.getDisplayNameText(), this.level().isClientSide(), this.getCurrentAction(), this.isAnchored());
      this.cameraOriginPos = null;
      this.setNoGravity(false);
      this.setCurrentAction((Action)null);
      if (this.level().isClientSide()) {
         this.resetLocalPlayerClientState();
      }
   }

   /** CLIENT: unlocks player movement, un-hides the player and tells the server to reset the girl. */
   protected void resetLocalPlayerClientState() {
      SceneDebug.log(SceneDebug.RESET, "resetLocalPlayerClientState %s (controlled=%s)", this.getDisplayNameText(), this.isControlledByLocalPlayer());
      if (this.isControlledByLocalPlayer()) {
         HandlePlayerMovement.setMovementLock(true);
         PortEntityClient.localPlayer().setInvisible(false);
         if (!GirlScenes.localOnly) {   // (the server ended the scene itself: it reset her already)
            PacketHandler.networkWrapper.sendToServer(new ResetGirlPacket(this.getGirlId()));
         }
      }
   }

   /// The player `uuid` is this girl (Gender Fluid) and she is in her own solo: his keys steer it (no partner).
   static boolean soloOf(BaseGirlEntity girl, UUID uuid) {
      return girl.getInteractionPlayerUUID() == null && girl.playerOwned() && uuid.equals(girl.playerOwner())
         && com.goonercraft.genderfluid.GenderFluid.inSolo(girl);
   }

   /// Shift (faster / next): her step's `shift` jump. A step the server runs ([ServerScenes]) only asks the server
   /// (her own `getNextAction` still runs here for its camera moves); otherwise the client sets it, as always.
   public static void triggerFastSexAction(UUID uuid) {
      try {
         for (BaseGirlEntity girl : getGirlEntityList()) {
            UUID interactionUuid = girl.getInteractionPlayerUUID();
            if (interactionUuid != null && interactionUuid.equals(uuid) || soloOf(girl, uuid)) {
               Action current = girl.getCurrentAction();
               Action nextAction = girl.getNextAction(current);
               if (nextAction == null) {
                  return;
               }

               if (girl.level().isClientSide() && ServerScenes.serverDrives(girl)) {
                  girl.scenes().request(ServerScenes.SHIFT, current);
                  return;
               }

               girl.setCurrentAction(nextAction);
               return;
            }
         }
      } catch (ConcurrentModificationException ex) {
      }
   }

   /// The finish key: her step's `finish` jump (or, in a `finish_wait` step, "finish after this round"). A step the
   /// server runs only asks the server, as with Shift.
   public static void triggerCumAction(UUID uuid) {
      try {
         for (BaseGirlEntity girl : getGirlEntityList()) {
            if (!girl.isRemoved() && girl.level().isClientSide()) {
               UUID interactionUuid = girl.getInteractionPlayerUUID();
               if (interactionUuid != null && interactionUuid.equals(uuid) || soloOf(girl, uuid)) {
                  Action current = girl.getCurrentAction();
                  Action cumAction = girl.getCumAction(current);
                  if (ServerScenes.serverDrives(girl)) {
                     if (cumAction != null || girl.scenes().finishing()) {
                        girl.scenes().request(ServerScenes.FINISH, current);
                     }
                  } else if (cumAction != null) {
                     girl.setCurrentAction(cumAction);
                  }
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }
   }

   /** Resets the animation controller tick offset and notifies the server (ResetControllerPacket). */
   public void resetAnimationControllerOffset() {
      this.resetAnimationControllerTicks();
      this.resetActionTicks();
      PacketHandler.networkWrapper.sendToServer(new ResetControllerPacket(this.getGirlId()));
   }

   /** CLIENT: resets the action controller's tick offset. */
   public void resetAnimationControllerTicks() {
      if (this.actionController != null) {
         this.actionController.tickOffset = 0.0;
      }
   }

   @Nullable
   protected abstract Action getNextAction(Action action);

   protected abstract Action getCumAction(Action action);

   public TargetPoint getTargetNetworkPoint() {
      return new TargetPoint(this.level(), this.getX(), this.getY(), this.getZ(), 50.0);
   }

   protected void positionPlayerRelative(double dx, double dy, double dz, float yaw, float pitch) {
      if (this.getInteractionPlayerUUID() == null) {
         System.out.println("couldnt move camera because the player isn't set");
      } else {
         Player player = this.interactionPlayer();
         if (this.cameraOriginPos == null) {
            this.cameraOriginPos = player.position();
         }

         Vec3 newPos = this.cameraOriginPos;
         newPos = newPos.add(-Math.sin((this.cameraYaw + 90.0F) * (Math.PI / 180.0)) * dx, 0.0, Math.cos((this.cameraYaw + 90.0F) * (Math.PI / 180.0)) * dx);
         newPos = newPos.add(0.0, dy, 0.0);
         newPos = newPos.add(-Math.sin(this.cameraYaw * (Math.PI / 180.0)) * dz, 0.0, Math.cos(this.cameraYaw * (Math.PI / 180.0)) * dz);
         if (this.level().isClientSide()) {
            PacketHandler.networkWrapper.sendToServer(new TeleportPlayerPacket(player.getUUID().toString(), newPos, this.cameraYaw + yaw, pitch));
         } else {
            player.absSnapTo(newPos.x, newPos.y, newPos.z, this.cameraYaw + yaw, pitch);
            player.teleportTo(newPos.x, newPos.y, newPos.z);
            this.setDeltaMovement(Vec3.ZERO);
         }
      }
   }

   /// Client only: whether the local player is this entity's `getInteractionPlayerUUID()` player (always false on the server side).
   /// Also true for the player who is her (Gender Fluid) while her partner is a test bot: his client then runs the
   /// scene the partner's client would (the bot has none).
   public boolean isControlledByLocalPlayer() {
      if (!this.level().isClientSide()) {
         return false;
      }

      return PortEntityClient.isLocalPlayer(this.getInteractionPlayerUUID()) || BOT_SCENE.test(this)
         || LOCAL_OWNER.test(this) && com.goonercraft.genderfluid.GenderFluid.inSolo(this);   // the player who is her, in her solo
   }

   /// CLIENT hooks of the Gender Fluid potion (set by its client class): the local player is her and her partner is a
   /// bot ([#BOT_SCENE]); the local player is her ([#LOCAL_OWNER]); the bot holds the "faster" key ([#BOT_FAST]).
   public static java.util.function.Predicate<BaseGirlEntity> BOT_SCENE = girl -> false;
   public static java.util.function.Predicate<BaseGirlEntity> LOCAL_OWNER = girl -> false;
   public static java.util.function.Predicate<BaseGirlEntity> BOT_FAST = girl -> false;

   protected void startChosenScene() {
   }

   /** Stores a custom display name for the girl in the data manager. */
   public void setCustomNameOverride(String name) {
      this.getEntityData().set(CUSTOM_NAME, name);
   }

   /// Her paint ([com.goonercraft.paint.Paint]), empty for none.
   public int[] getPaint() {
      int[] paint = this.getEntityData().get(PAINT);
      return paint == null ? new int[0] : paint;
   }

   /// SERVER: her paint replaced.
   public void setPaint(int[] paint) {
      this.getEntityData().set(PAINT, paint == null ? new int[0] : paint);
   }

   /// SERVER: a drawing session on her begins (`painter`): her clothes off until it ends ([#endPainting]).
   public void beginPainting(java.util.UUID painter) {
      if (this.paintOutfitBefore < 0) {
         this.paintOutfitBefore = this.getEntityData().get(OUTFIT_INDEX);
      }

      this.painter = painter;
      this.paintSpot = this.position();
      this.getEntityData().set(OUTFIT_INDEX, 0);
   }

   /// SERVER: the drawing session is over: her outfit back as it was.
   public void endPainting() {
      if (this.paintOutfitBefore >= 0) {
         this.getEntityData().set(OUTFIT_INDEX, this.paintOutfitBefore);
      }

      this.paintOutfitBefore = -1;
      this.painter = null;
      this.paintSpot = null;
   }

   /** @return the custom display name, or "" if unset */
   public String getCustomNameMod() {
      return this.getEntityData().get(CUSTOM_NAME);
   }

   public abstract String getDisplayNameText();

   /** @return the custom name if set, otherwise the girl's default display name */
   public String getEffectiveDisplayName() {
      String customName = this.getEntityData().get(CUSTOM_NAME);
      return !"".equals(customName) ? customName : this.getDisplayNameText();
   }

   public abstract float getScaleFactor();

   public boolean shouldRenderNameTag() {
      return true;
   }

   public void sendGirlChatMessage(String message) {
      GirlVoice.sendGirlChatMessage(this, message);
   }

   protected void broadcastChatAround(String message, boolean toAll) {
      GirlVoice.broadcastChatAround(this, message, toAll);
   }

   protected void sendChatMessage(String message) {
      GirlVoice.sendChatMessage(this, message);
   }

   protected void sendChatMessageToPlayer(UUID uuid, String message) {
      GirlVoice.sendChatMessageToPlayer(this, uuid, message);
   }

   public void playSoundAtPosition(SoundEvent sound, float volume, float pitch) {
      GirlVoice.playSoundAtPosition(this, sound, volume, pitch);
   }

   /** Plays a sound at the girl's position at full volume. */
   @Override
   public void playSound(SoundEvent sound) {
      this.playSoundAtPosition(sound, 1.0F, 1.0F);
   }

   public void playRandomSound(SoundEvent[] sounds, int... indices) {
      GirlVoice.playRandomSoundOf(this, sounds, indices);
   }

   public void playRandomSoundAtVolume(SoundEvent[] sounds, float volume) {
      GirlVoice.playRandomSoundAtVolume(this, sounds, volume);
   }

   public void playSoundAtVolume(SoundEvent sound, float volume) {
      GirlVoice.playSoundAtVolume(this, sound, volume);
   }

   public static boolean isValidGirl(Entity entity) {
      if (entity == null) {
         return false;
      } else {
         return entity instanceof BaseGirlEntity;
      }
   }

   public BaseGirlEntity asGirl() {
      return this;
   }

   /// Client only.
   public boolean isLocalPlayerNearby() {
      if (BOT_SCENE.test(this)) {   // a player's girl body with the Steve bot: her client acts for him (he is the nearest)
         return true;
      }

      Player player = this.level().getNearestPlayer(this, 50.0);
      return player == null ? false : PortEntityClient.isLocalPlayer(player.getUUID());
   }

   public Vec3 getFrontOffsetVector() {
      return this.getVectorTowardPlayer(1.0);
   }

   /** @return a point {@code distance} blocks in front of the interacting player's yaw */
   public Vec3 getVectorTowardPlayer(double distance) {
      Player player = this.interactionPlayer();
      float yaw = player.getYRot();
      return player.position().add(-Math.sin(yaw * (Math.PI / 180.0)) * distance, 0.0, Math.cos(yaw * (Math.PI / 180.0)) * distance);
   }

   public Vec3 transformRenderOffset(Vec3 vec, float partialTicks) {
      return vec;
   }

   public static void spawnParticlesAround(SimpleParticleType particle, BaseGirlEntity girl) {
      double vx = Reference.RANDOM.nextGaussian() * 0.02;
      double vy = Reference.RANDOM.nextGaussian() * 0.02;
      double vz = Reference.RANDOM.nextGaussian() * 0.02;
      girl.level()
         .addParticle(
            particle,
            girl.getX() + Reference.RANDOM.nextFloat() * girl.width * 2.0F - girl.width,
            girl.getY() + 0.5 + Reference.RANDOM.nextFloat() * girl.height,
            girl.getZ() + Reference.RANDOM.nextFloat() * girl.width * 2.0F - girl.width,
            vx,
            vy,
            vz
         );
   }

   public static void spawnParticlesAround(SimpleParticleType particle, BaseGirlEntity girl, int count) {
      for (int i = 0; i < count; i++) {
         spawnParticlesAround(particle, girl);
      }
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.animationFactory;
   }

   /// Old GeckoLib 3 `getFactory()`.
   public AnimatableInstanceCache getFactory() {
      return this.animationFactory;
   }

   public boolean canBePushed() {
      return false;
   }

   @Override
   public boolean isPushable() {
      return !this.playerOwned() && this.canBePushed();
   }

   /// Dev checks only (porttest genderfluid move push): the old behaviour, a player's girl body pushing, to compare.
   public static boolean OWNED_PUSH_TEST;

   /// A player's girl body (Gender Fluid) pushes nobody: she stands where he is, and on his own client she trails a
   /// tick behind him (catching up with the server), so she kept shoving him, back while he walked, on after he stopped.
   @Override
   protected void pushEntities() {
      if (!this.playerOwned() || OWNED_PUSH_TEST) {
         super.pushEntities();
      }
   }

   @Override
   protected SoundEvent getAmbientSound() {
      if (this.getRNG().nextInt(10000) == 0) {
         if (this.level().isClientSide() && PortEntityClient.playerPosition().distanceTo(this.position()) < 10.0) {
            this.sendChatMessage("whopa");
         }

         return SoundHandler.randomSound(SoundHandler.MISC_FART);
      } else {
         return null;
      }
   }

   public float getLeftArmAngle() {
      return 0.0F;
   }

   public float getRightArmAngle() {
      return 0.0F;
   }

   // getBoneMatrixStack (a bone's model-space transform after the last render pass) is client code:
   // client.entity.PortEntityClient#boneMatrix.

   /** @return the cached world offset of a bone, or ZERO (tracking the bone) */
   public Vec3 getCachedBoneOffset(String boneName) {
      Vec3 offset = this.boneOffsetCache.get(boneName);
      if (offset != null) {
         return offset;
      }

      if (!this.boneTrackingList.contains(boneName)) {
         this.boneTrackingList.add(boneName);
      }

      return Vec3.ZERO;
   }

   /** @return the girl's position plus the cached offset of the named bone */
   public Vec3 getBoneWorldPosition(String boneName) {
      return this.getCachedBoneOffset(boneName).add(this.position());
   }

   /** Caches the world position of a bone for later rendering/positioning. */
   public void setBoneWorldPosition(String boneName, Vec3 pos) {
      this.boneOffsetCache.put(boneName, pos);
   }

   /// CLIENT: a bone her model does not have now drops its cached place (read as ZERO, and tracked again when asked).
   public void forgetBoneWorldPosition(String boneName) {
      this.boneOffsetCache.remove(boneName);
   }

   /** CLIENT: height of the girlCam bone in world units (for camera placement). */
   /// Client only: pivot height (blocks) of bone "girlCam" in the current model.
   public float getCameraBoneHeight() {
      GirlAnimationProcessor<?> processor = this.getAnimationProcessor();
      if (processor == null) {
         return 0.0F;
      }

      com.goonercraft.client.model.PortBone bone = processor.getBone("girlCam");
      if (bone == null) {
         return 0.0F;
      }

      float pivotY = bone.getPivotY();
      pivotY = this.transformCameraPivotY(pivotY);
      return pivotY / 16.0F;
   }

   public float getRenderScaleFactor() {
      return 1.0F;
   }

   protected float transformCameraPivotY(float y) {
      return y;
   }

   /** @return the AnimatedGeoModel used by this girl's renderer, or null */
   /// Client only: the GeckoLib model of this entity's renderer (null if it isn't a `GirlRenderer`).
   public GirlModelBase<? extends BaseGirlEntity> getGeoModel() {
      return PortEntityClient.model(this);
   }

   /// Client only: bone states of the last render pass with this entity's model (see [GirlAnimationProcessor]).
   public GirlAnimationProcessor<?> getAnimationProcessor() {
      GirlModelBase<? extends BaseGirlEntity> model = this.getGeoModel();
      return model == null ? null : model.getAnimationProcessor(this);
   }

   public boolean isPartEnabled(int index) {
      return GirlParts.isPartEnabled(this, index);
   }

   public Point2D getModelPartByIndex(int index) {
      return Point2D.ZERO;
   }

   public void setCustomPartList(List<Integer> parts) {
      if (this instanceof AbstractNpcOnlyEntity) {
         StringBuilder builder = new StringBuilder();

         for (int partId : parts) {
            AbstractNpcOnlyEntity.appendPaddedNumber(builder, partId);
         }

         this.getEntityData().set(this.portPartsKey(), builder.toString());
      }
   }

   /// 1.12 shared one data id (121) between AbstractNpcOnlyEntity.APPEARANCE_DNA and a key of the former kobold player form; they are separate keys now.
   EntityDataAccessor<String> portPartsKey() {
      return AbstractNpcOnlyEntity.APPEARANCE_DNA;
   }

   public String getCustomPartListCode() {
      return !(this instanceof AbstractNpcOnlyEntity) ? "" : this.getEntityData().get(this.portPartsKey());
   }

   public static String encodePartIdList(List<Integer> parts) {
      return GirlParts.encodePartIdList(parts);
   }

   public static List<Integer> decodePartIdList(String code) {
      return GirlParts.decodePartIdList(code);
   }

   public static List<Integer> getAllPartIdsForGirl(UUID uuid) {
      return GirlParts.getAllPartIdsForGirl(uuid);
   }

   public ArrayList<Integer> getBasePartIdList() {
      return new ArrayList<>();
   }

   public List<Entry<BoneType, Entry<List<String>, Integer>>> buildCustomPartsData(UUID uuid) {
      return GirlParts.buildCustomPartsData(this, uuid);
   }

   public void setCustomPartsData(List<Entry<BoneType, Entry<List<String>, Integer>>> data) {
      this.customPartsData = data;
   }

   public void setCustomPartValue(int index, int value) {
      GirlParts.setCustomPartValue(this, index, value);
   }

   public void setCustomPartListCode(String code) {
      if (this instanceof AbstractNpcOnlyEntity) {
         this.getEntityData().set(this.portPartsKey(), code);
      }
   }

   public ArrayList<Integer> getCustomPartIdList() {
      return new ArrayList<>();
   }

   public List<Integer> getCustomPartExtraIdList() {
      return new ArrayList<>();
   }

   public void setCustomModelCode(String modelCode) {
      this.getEntityData().set(CUSTOM_MODEL_KEY, modelCode);
   }

   public String getCustomModelCode() {
      return this.getEntityData().get(CUSTOM_MODEL_KEY);
   }

   public static String encodeCustomParts(HashSet<String> parts) {
      return GirlParts.encodeCustomParts(parts);
   }

   public HashSet<String> getCustomPartsSet() {
      return GirlParts.getCustomPartsSet(this);
   }

   public boolean hasCustomParts() {
      return true;
   }

   /// Old `getDataManager()`.
   public PortDataManager getDataManager() {
      if (this.entityDataManager == null) {
         this.entityDataManager = new PortDataManager(this);
      }

      return this.entityDataManager;
   }

   /// CLIENT: ticks her animation blends into `action` (a girl can blend some of her steps longer than the action says).
   public double transitionTicks(Action action) {
      return action.transitionTick;
   }

   @Override
   public boolean isPickable() {
      if (this.playerOwned() && this.level().isClientSide() && PortEntityClient.localPlayer() != null
         && this.playerOwner().equals(PortEntityClient.localPlayer().getUUID())) {
         return false;   // his own girl body: his clicks go past it
      }

      return this.canBeCollidedWith();
   }

   /// Old `processInteract(player, hand)`; return true to consume the click.
   public boolean processInteract(Player player, InteractionHand hand) {
      return false;
   }

   @Override
   protected InteractionResult mobInteract(Player player, InteractionHand hand) {
      this.removeTag(com.goonercraft.worldgen.GirlSpawns.VISITOR);   // he knows her now: she stays
      if (hand == InteractionHand.MAIN_HAND) {
         Pregnancy.onInteract(this, player);   // how far along she is (action bar)
      }

      if (com.goonercraft.genderfluid.GenderFluid.girlOf(player) != null) {   // a girl now (Gender Fluid): no scenes with girls
         if (hand == InteractionHand.MAIN_HAND && this.level().isClientSide()) {
            // in Elliot's body he is still a boy: she wants you as yourself; a girl asking Elliot: he wants a boy
            var body = com.goonercraft.genderfluid.GenderFluid.girlOf(player);
            String why = com.goonercraft.girl.Pronouns.male(body) ? "goonercraft.genderfluid.no_girls.as_him" : com.goonercraft.girl.Pronouns.key(this, "goonercraft.genderfluid.no_girls");
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(why));
         }

         return InteractionResult.CONSUME;
      }

      if (hand == InteractionHand.MAIN_HAND && this.openCreativeMenu(player)) {
         return InteractionResult.SUCCESS;   // a wild girl, a creative player testing her
      }

      String join = hand == InteractionHand.MAIN_HAND ? JoinScenes.offer(this, player) : null;
      if (join != null) {   // she is in a scene with someone else: he may ask to join it
         if (this.level().isClientSide()) {
            com.goonercraft.client.JoinClient.openMenu(this, player, join);
         }

         return InteractionResult.SUCCESS;
      }

      UUID partner = this.getInteractionPlayerUUID();
      if (hand == InteractionHand.MAIN_HAND && partner != null && this.getCurrentAction() != Action.NULL
         && !partner.equals(player.getUUID()) && !player.getUUID().equals(this.playerOwner()) && !(this instanceof SelfEntity)) {
         if (this.level().isClientSide()) {   // mid-scene with someone else, nothing to join: not her menu
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.join.cannot", this.getName()));
         }

         return InteractionResult.CONSUME;
      }

      if (hand == InteractionHand.MAIN_HAND && BondLock.blocks(this, player)) {   // she is getting close to someone else
         if (this.level().isClientSide()) {
            player.sendOverlayMessage(BondLock.refusal(this));
         }

         return InteractionResult.CONSUME;
      }

      if (this.wildGirl() && player.isCreative() && !this.level().isClientSide() && this.getInteractionPlayerUUID() == null
         && !player.getItemInHand(hand).is(net.minecraft.world.item.Items.CHEST)) {
         return InteractionResult.SUCCESS;   // her menu is open on his client
      }

      return this.processInteract(player, hand) ? InteractionResult.SUCCESS : super.mobInteract(player, hand);
   }

   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      if (this.playerOwned()) {   // a player's girl body: hits go to him (his own body is where she is)
         return false;
      }

      boolean hurt = this.attackEntityFrom(source, amount);
      if (hurt && amount > 0.0F && source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player && player != this.getVehicle()) {
         com.goonercraft.progress.Bond.hurt(player, this);   // he hit her: she trusts him less
      }

      return hurt;
   }

   public enum BaseGirlEntityState {
      WALK,
      FAST_WALK,
      RUN;
   }
}
