package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyBClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.GalathFlightHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.ai.DoorInteractAiGoal;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.api.IGalath;
import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.RequestRidingPacket;
import com.goonercraft.networking.GalathVfxPacket;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.networking.SpawnEnergyBallParticlesPacket2;
import com.goonercraft.save.NpcNamesData;
import com.goonercraft.save.HivesData;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.save.CustomModelCodesData;
import com.goonercraft.util.Reference;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.SuccubusDamageSource;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.Vector4d;
import com.goonercraft.util.Vector3fSpecial;
import com.goonercraft.util.TrigMath;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.fluids.FluidType;

/**
 * <b>Role.</b> Galath — the flying succubus boss girl (implements
 * {@link IEntityMultiPart}, {@link IGalath}). Wild Galaths spawn near wither
 * skeleton/blaze hives, fly via the {@link GalathFlightData} state machine and
 * attack players/mobs with dragon charges ({@link EnergyBallEntity}), sword
 * attacks and a rape pounce. Defeating her (knockout) lets a player "corrupt"
 * her; once corrupted she grants a {@link GalathCoinItem} and becomes the
 * player's bound succubus with cowgirl/anal/threesome/morning-blowjob scenes
 * and the Manglelie partnership.
 * <p>
 * <b>State.</b> Own data keys (do not reorder): {@code TARGET_ENTITY_ID} (111) = target
 * entity id, {@code ATTACK_PROGRESS} (112) = attack/sword progress, {@code LEFT_ENERGY_BALL_ALIVE}/{@code RIGHT_ENERGY_BALL_ALIVE}
 * (113/114) = left/right energy-ball alive flags, {@code ENERGY_BALLS_MIRRORED} (115) = mirror
 * side, {@code SWORD_ATTACK_TICK} (116) = sword attack progress, {@code FLIGHT_TARGET_POS} (117) = flight
 * target pos ("x|y|z"), {@code KNOCKED_DOWN} (118) = paralyzed flag,
 * {@code RAPE_CHARGE_PROGRESS} (119) = rape progress, {@code DEFEATED} (120) =
 * knock-out state, {@code MANGLELIE_PARTNER_UUID} (121) = Manglelie partner UUID,
 * {@code FOLLOW_SPRINTING} (122) = sprint flag. The two {@link SexEntityPart} hitboxes
 * ({@code energyBallHitboxLeft}, {@code energyBallHitboxRight}) back the energy-ball attack.
 * <p>
 * <b>Flow.</b> Wild: {@code updateAITasks} -&gt; {@link GalathFight#tickFlightCombat} drives the
 * flight state machine ({@link GalathFight#initFlightData} picks a random
 * {@link GalathFlightData} action when a target is in range, see
 * {@link GalathFight#acquireTarget}); {@link #setFlightVelocity(Vec3d)} (dragon hit)
 * sends her into {@link Action#KNOCK_OUT_FLY} -&gt; KNOCK_OUT_GROUND
 * ({@link GalathFight#handleKnockout}) -&gt; KNOCK_OUT_STAND_UP. The corrupting player
 * then right-clicks ({@link #processGirlInteract(EntityPlayer, EnumHand)})
 * which starts {@link Action#CORRUPT_INTRO}; {@code handleCorruptCum} (server)
 * advances CORRUPT_CUM -&gt; {@link Action#GIVE_COIN} -&gt;
 * {@link GalathCompanion#giveCoinAndBind} grants the coin and binds the master.
 * Tamed: scenes enter through {@link #processMasterInteract} +
 * {@link #doAction(String, UUID)}; {@link #handleRapeState()} and
 * {@link GalathCompanion#handleRapeCum}/{@link GalathCompanion#handleTamedCorruptCum} end rape/corrupt scenes
 * (player reset via {@link SetPlayerMovementPacket}).
 * <p>
 * <b>Pitfalls.</b> {@link #setCurrentAction(Action)} blocks transitions out
 * of GALATH_DE_SUMMON, guards all cum loops, persists cum time via
 * {@link GalathOwnersData} and fires the GIVE_COIN/HUG_MANG/MORNING_BLOWJOB_CUM
 * teardown hooks. The boss bar ({@code bossBar}) is only visible for wild Galaths
 * ({@link GalathFight#tickWildAI}); {@code despawned} girls only update the Manglelie world
 * data. {@link #getAimYaw(GalathEntity, float)} mutates the render yaw — many
 * systems depend on it. The energy-ball hitboxes must be active exactly while
 * {@code summonTick} is in [9, 30] (see {@link GalathFight#resetEnergyBalls}).
 */
public class GalathEntity extends BaseGirlEntity implements SexEntityPart.PortMultiPart, IGalath {
   public static final Vector3fSpecial STAR_COLOR = new Vector3fSpecial(0.83137256F, 0.6862745F, 0.21568628F);
   public static final Vec3 LEFT_ENERGY_BALL_OFFSET = new Vec3(-1.049342F, 2.0547214F, -0.050482392F);
   public static final Vec3 RIGHT_ENERGY_BALL_OFFSET = new Vec3(1.2522261F, 1.4357733F, 0.23570988F);
   // 1.12 BlockAir, BlockCarpet, BlockBush, BlockButton, BlockLadder, BlockTorch, BlockSign, BlockBanner
   static final Class<?>[] NON_SOLID_BLOCK_CLASSES = new Class[]{
      AirBlock.class, CarpetBlock.class, VegetationBlock.class, ButtonBlock.class, LadderBlock.class, BaseTorchBlock.class, SignBlock.class, AbstractBannerBlock.class
   };
   public static final EntityDataAccessor<Integer> TARGET_ENTITY_ID = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.INT);
   public static final EntityDataAccessor<Integer> ATTACK_PROGRESS = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.INT);
   public static final EntityDataAccessor<Boolean> LEFT_ENERGY_BALL_ALIVE = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Boolean> RIGHT_ENERGY_BALL_ALIVE = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Boolean> ENERGY_BALLS_MIRRORED = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Integer> SWORD_ATTACK_TICK = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.INT);
   public static final EntityDataAccessor<String> FLIGHT_TARGET_POS = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> KNOCKED_DOWN = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Float> RAPE_CHARGE_PROGRESS = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.FLOAT);
   public static final EntityDataAccessor<Boolean> DEFEATED = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   /// Her rider's HUD (client.gui.GalathFlightHud): boosts left (0..7) | the next one's progress (0..31) << 3.
   public static final EntityDataAccessor<Integer> RIDE_HUD = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.INT);
   /// Her clothes off for good, until she is called again (a new her): wild after her first charge's strip, his with
   /// her menu's Strip (Dress puts them back). Not saved.
   public static final EntityDataAccessor<Boolean> STRIPPED = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   /// Ridden boosts (Space), as Amalyth's: a kick at once, [#BOOST_GAP] ticks apart so a mashed Space doesn't burn
   /// them all, one back every [#BOOST_REGEN] ticks.
   public static final int BOOSTS = 3;
   static final int BOOST_REGEN = 60;
   static final int BOOST_GAP = 8;
   int boosts = BOOSTS;
   int boostRegen;
   int boostGap;
   boolean jumpWas = true;
   public static final EntityDataAccessor<String> MANGLELIE_PARTNER_UUID = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> FOLLOW_SPRINTING = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Boolean> SHIELD = SynchedEntityData.defineId(GalathEntity.class, EntityDataSerializers.BOOLEAN);
   ServerBossEvent bossBar = new ServerBossEvent(UUID.randomUUID(), Component.literal(this.getDisplayNameText()), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
   SexEntityPart energyBallHitboxLeft = new SexEntityPart(this, "energyBallHitBox", 0.75F, 0.75F);
   SexEntityPart energyBallHitboxRight = new SexEntityPart(this, "energyBallHitBox", 0.75F, 0.75F);
   public GalathFlightData flightAction = null;
   public Vec3 flightTargetPosition = null;
   public int pounceTick = 0;
   public Vec3 pounceStartPos = null;
   public List<WitherSkeleton> summonedSkeletons = new ArrayList<>();
   /// Skeletons climbing out of the ground, with the height they stop at.
   public final java.util.Map<WitherSkeleton, Double> rising = new java.util.HashMap<>();
   /// Bolts in flight (position, velocity), sigils on the floor (x, y, z, tick they are struck), the lance's aim.
   public final List<Vec3[]> bolts = new ArrayList<>();
   public final List<double[]> sigils = new ArrayList<>();
   @Nullable
   public Vec3 lanceAim = null;
   public int castTick = 0;
   public int skeletonCooldown = 0;
   /// Damage since she last went down: enough of it and she does ([#STAGGER]).
   float stagger = 0.0F;
   int knockTicks = 50;
   int scriptIndex = 0;
   int scriptPhase = 0;
   static final float STAGGER = 24.0F;
   /// The sword's dash, from and to. Her landing ([GalathFlightData#GROUNDED]).
   @Nullable
   public Vec3 swordFrom = null;
   @Nullable
   public Vec3 swordTo = null;
   public boolean openToGround = false;
   public int groundStage = 0;
   public int groundTick = 0;
   public boolean groundHit = false;
   public float groundDamage = 0.0F;
   /// How her fight goes, in order, per phase; a reposition between every two. The drain closes each round.
   static final GalathFlightData[][] SCRIPT = {
      {GalathFlightData.SUMMON_SKELETON, GalathFlightData.GROUNDED, GalathFlightData.MISSILES, GalathFlightData.ATTACK_SWORD, GalathFlightData.LANCE, GalathFlightData.ATTACK_SWORD, GalathFlightData.RAPE, GalathFlightData.GROUNDED},
      {GalathFlightData.SHIELD, GalathFlightData.SIGILS, GalathFlightData.MISSILES, GalathFlightData.ATTACK_SWORD, GalathFlightData.SUMMON_SKELETON, GalathFlightData.GROUNDED, GalathFlightData.LANCE, GalathFlightData.RAPE, GalathFlightData.GROUNDED},
      {GalathFlightData.SIGILS, GalathFlightData.LANCE, GalathFlightData.ATTACK_SWORD, GalathFlightData.SHIELD, GalathFlightData.MISSILES, GalathFlightData.SUMMON_SKELETON, GalathFlightData.GROUNDED, GalathFlightData.ATTACK_SWORD, GalathFlightData.RAPE, GalathFlightData.GROUNDED}
   };
   public int shieldTick = 0;
   public int shieldCooldown = 0;
   public float headBoneRotX = 0.0F;
   public float bodyBoneRotY = 0.0F;
   public float bodyBoneScaleY = 0.0F;
   boolean returnedToCoin = false;
   public Vec3 dashTargetPos = null;
   boolean markedDespawned = false;
   /// SERVER: ticks into her going back into her horn (0: not going); at [#RETURN_TICKS] she is gone.
   public int returnTicks = 0;
   /// Her old desummon shrinks her to nothing in a second: a little after that she leaves the world.
   static final int RETURN_TICKS = 30;
   Vec3 previousTickPos;
   Vec3 predictedPosition;
   Vec3 velocity;
   boolean corruptIntroActive = false;
   public int summonTick = 0;
   double flightTiltPitch = 0.0;
   double flightTiltRoll = 0.0;
   double prevFlightTiltPitch = 0.0;
   double prevFlightTiltRoll = 0.0;
   boolean customModelLoaded = false;
   Path pathToOwner = null;
   BlockPos wanderTarget = null;
   /// SERVER: following her master in flight (GalathCompanion#tickFollow), and how long he has stood still.
   boolean companionFlying;
   int followStill;
   /// SERVER: where her master was last tick (a server player's old position is already his new one when she thinks).
   Vec3 followLast;
   /// SERVER: her companion stroll's timer and her drifting angle round him in the air.
   int strollTicks;
   double orbit;
   /// SERVER: her master's speed (blocks a tick), smoothed.
   double followSpeed;
   /// SERVER: ticks since she last landed by him, and how long in a row he has been going fast (she takes off only
   /// once he keeps it up: a few quick steps don't throw her back into the air).
   int groundTicks;
   int fastTicks;
   int wanderIdleTicks = 0;
   Action lastClientAction = null;
   int rapeCumTicks = 0;
   int standUpTicks = 0;
   int knockedOutTicks = 0;
   long lastHurtSoundTime = 0L;
   boolean despawned = false;
   public boolean renderSword = false;
   public boolean swordParticles = false;
   public boolean drawStars = true;
   public boolean nude = false;
   boolean moanToggle = false;

   public GalathEntity(EntityType<? extends GalathEntity> type, Level world) {
      super(type, world);
   }

   public GalathEntity(Level world) {
      // `GoonerCraftEntities` is shadowed by the float constant of this class, hence the qualified name.
      this(com.goonercraft.girl.GirlTypes.GALATH.get(), world);
   }

   public GalathEntity(Level world, @Nonnull Player player, Vec3 pos, boolean spawnStructure) {
      this(world);
      UUID uuid = player.getUUID();
      this.entityDataManager.set(MASTER, uuid.toString());
      this.bossBar.setVisible(false);
      this.wanderTarget = BlockPos.containing(this.getPositionVector());
      String npcName = NpcNamesData.getNpcName(uuid, NpcType.GALATH);
      if (npcName != null) {
         super.setCustomNameOverride(npcName);
         this.setCustomName(npcName.isEmpty() ? null : net.minecraft.network.chat.Component.literal(npcName));
      }

      if (!spawnStructure) {
         // called by her horn: her rise out of the summon circle, or (one time in ten, as in 1.12) she was busy with
         // herself when he called; a while later she takes him (GalathCompanion#tickSummonedBusy)
         this.setCurrentAction(this.getRNG().nextFloat() < GalathCompanion.BUSY_CHANCE ? Action.MASTERBATE : Action.GALATH_RISE);
      }
   }

   public GalathEntity(Level world, @Nonnull Player player, Vec3 pos) {
      this(world, player, pos, false);
   }

   /// Old `applyEntityAttributes()` (1.12 did not call the parent's version).
   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(Attributes.KNOCKBACK_RESISTANCE)
         .add(Attributes.ARMOR)
         .add(Attributes.ARMOR_TOUGHNESS)
         .add(Attributes.FOLLOW_RANGE, 50.0)
         .add(Attributes.FLYING_SPEED, 0.6F)
         .add(Attributes.MAX_HEALTH, 220.0)
         .add(Attributes.MOVEMENT_SPEED, 0.6F);
   }

   @Override
   public void setCustomModelCode(String modelCode) {
      super.setCustomModelCode(modelCode);
      CustomModelCodesData.setCustomModelCode(this);
   }

   @Override
   public String getDisplayNameText() {
      return "Galath";
   }

   /// Her futa dick, while it is shown (the client's futa setting).
   @Override
   public String[] dickBones() {
      return this.level().isClientSide() && com.goonercraft.ClientConfig.futa() ? new String[]{"futaCockTip", "futaCockTipDirHelp"} : null;
   }

   @Override
   public float getScaleFactor() {
      return this.getMangleliePartnerUUID() == null ? 0.5F : 1.35F;
   }

   /// Old `getEyeHeight()` override.
   @Override
   public float portEyeHeight() {
      return 1.9F;
   }

   @Override
   public boolean hasMaster() {
      return super.hasMaster();
   }

   /// Old `isPushedByWater()`.
   @Override
   public boolean isPushedByFluid() {
      return false;
   }

   /// Old `handleJumpWater()` (26.3: `jumpInFluid` with the water fluid type).
   @Override
   public void jumpInFluid(FluidType type) {
      if (type != NeoForgeMod.WATER_TYPE.value() || this.hasMaster()) {
         super.jumpInFluid(type);
      }
   }

   @Override
   protected float getWaterSlowDown() {
      return this.hasMaster() ? super.getWaterSlowDown() : 0.0F;
   }

   @Override
   public boolean isInWater() {
      return this.hasMaster() ? super.isInWater() : false;
   }

   /// Old `handleWaterMovement()`.
   @Override
   protected boolean updateFluidInteraction() {
      return this.hasMaster() ? super.updateFluidInteraction() : false;
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(TARGET_ENTITY_ID, -1);
      this.entityDataManager.register(ATTACK_PROGRESS, 0);
      this.entityDataManager.register(LEFT_ENERGY_BALL_ALIVE, true);
      this.entityDataManager.register(RIGHT_ENERGY_BALL_ALIVE, true);
      this.entityDataManager.register(ENERGY_BALLS_MIRRORED, false);
      this.entityDataManager.register(FLIGHT_TARGET_POS, "null");
      this.entityDataManager.register(SWORD_ATTACK_TICK, -1);
      this.entityDataManager.register(KNOCKED_DOWN, false);
      this.entityDataManager.register(RAPE_CHARGE_PROGRESS, 0.0F);
      this.entityDataManager.register(DEFEATED, false);
      this.entityDataManager.register(RIDE_HUD, 0);
      this.entityDataManager.register(STRIPPED, false);
      this.entityDataManager.register(MANGLELIE_PARTNER_UUID, "");
      this.entityDataManager.register(FOLLOW_SPRINTING, false);
      this.entityDataManager.register(SHIELD, false);
   }

   @Override
   protected void initEntityAI() {
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 3.0F, 1.0F);
      this.tasks.addTask(0, new FloatGoal(this));
      this.tasks.addTask(2, new TemptGoal(this, 0.4, stack -> TEMPTATION_ITEMS.contains(stack.getItem()), false));
      this.tasks.addTask(3, new DoorInteractAiGoal(this));
      this.tasks.addTask(5, this.watchClosestGirlGoal);
   }

   /// Old `addTrackingPlayer`.
   @Override
   public void startSeenByPlayer(ServerPlayer playerMP) {
      super.startSeenByPlayer(playerMP);
      this.bossBar.addPlayer(playerMP);
   }

   /// Old `removeTrackingPlayer`.
   @Override
   public void stopSeenByPlayer(ServerPlayer playerMP) {
      super.stopSeenByPlayer(playerMP);
      this.bossBar.removePlayer(playerMP);
   }

   @Override
   public Vec3 getTargetPosition() {
      return this.level().isClientSide() && this.dashTargetPos != null ? this.dashTargetPos : super.getTargetPosition();
   }

   @Nullable
   public UUID getMangleliePartnerUUID() {
      String partnerStr = this.entityDataManager.get(MANGLELIE_PARTNER_UUID);
      if ("".equals(partnerStr)) {
         return null;
      }

      try {
         return UUID.fromString(partnerStr);
      } catch (Exception ex) {
         return null;
      }
   }

   @Nullable
   public ManglelieEntity getMangleliePartner(boolean server) {
      UUID uuid = this.getMangleliePartnerUUID();
      if (uuid == null) {
         return null;
      }

      BaseGirlEntity partner = server ? getServerGirlEntity(uuid) : getClientGirlEntity(uuid);
      return partner instanceof ManglelieEntity ? (ManglelieEntity)partner : null;
   }

   @Nullable
   public static ManglelieEntity getMangleliePartnerOf(BaseGirlEntity girl, boolean server) {
      return !(girl instanceof GalathEntity) ? null : ((GalathEntity)girl).getMangleliePartner(server);
   }

   public void setMangleliePartnerUUID(@Nullable UUID uuid) {
      this.entityDataManager.set(MANGLELIE_PARTNER_UUID, uuid == null ? "" : uuid.toString());
   }

   public void markDespawned() {
      this.markedDespawned = true;
      ManglelieEntity manglelie = this.getMangleliePartner(true);
      if (manglelie != null) {
         manglelie.markDespawned();
      }
   }

   /**
    * SERVER: ends the rape scene — once the RAPE_ON_GOING loop leaves for
    * RAPE_CUM she switches to flight repositioning (CHANGE_POSITION) and
    * releases the player.
    */
   public void handleRapeState() {
      Action action = this.getCurrentAction();
      if (action == Action.RAPE_ON_GOING || action == Action.RAPE_INTRO || this.getInteractionPlayerUUID() != null && !this.hasMaster()) {
         // he broke free (her escape minigame), whatever step her scene is at: her scene ends on both sides (his
         // camera and controls back), she lets go and flies off
         this.endSceneOnServer();
         this.flightAction = GalathFlightData.CHANGE_POSITION;
         this.flightAction.executeStart(this);
         this.setAnchored(false);
         this.setCurrentAction(Action.FLY);
         Player player = this.getPlayerEntity();
         this.setInteractionPlayerUUID(null);
         if (player != null) {
            PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), (ServerPlayer)player);
         }

         BaseGirlEntity.girlPlaySound(this, SoundHandler.GIRLS_GALATH_DIALOG[0]);
      }
   }

   public Vec3 getFlightTargetPos() {
      if ("null".equals(this.entityDataManager.get(FLIGHT_TARGET_POS))) {
         return this.position();
      }

      String[] parts = this.entityDataManager.get(FLIGHT_TARGET_POS).split("\\|");
      return new Vec3(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
   }

   public void setFlightTargetPos(@Nullable Vec3 pos) {
      this.entityDataManager.set(FLIGHT_TARGET_POS, pos.x + "|" + pos.y + "|" + pos.z);
   }

   public int getSwordAttackTick() {
      return this.entityDataManager.get(SWORD_ATTACK_TICK);
   }

   public void setSwordAttackProgress(int progress) {
      this.entityDataManager.set(SWORD_ATTACK_TICK, progress);
   }

   public boolean isNonBoss() {
      return false;
   }

   @Override
   public boolean isHuggingManglelie() {
      switch (this.getCurrentAction()) {
         case HUG_MANG:
         case MORNING_BLOWJOB_SLOW:
         case MORNING_BLOWJOB_FAST:
         case MORNING_BLOWJOB_CUM:
            return true;
         default:
            return false;
      }
   }

   void updateMotionTracking() {
      Vec3 motion = this.getDeltaMovement();
      this.velocity = new Vec3(motion.x, motion.y, motion.z);
      this.previousTickPos = this.getPositionVector();
      this.predictedPosition = this.getPositionVector().add(this.velocity);
      this.velocity = this.velocity.scale(0.9);
   }

   /**
    * BOTH sides: the per-tick split — tamed girls tick the master systems
    * ({@link GalathCompanion#updateRiddenGravity} gravity + {@link GalathCompanion#tickTamed}), wild girls tick the
    * flight UI (boss bar, gravity, flight data) and the wild systems
    * ({@link #tickWild()}). CLIENT additionally ticks the coin-give
    * particles ({@link #tickCoinGiveParticles()}).
    */
   @Override
   public void onUpdate() {
      boolean hasMasterFlag = this.hasMaster();
      if (hasMasterFlag) {
         GalathCompanion.updateRiddenGravity(this);
      } else {
         this.updateFlightUI();
      }

      this.updateMotionTracking();
      super.onUpdate();
      if (hasMasterFlag) {
         GalathCompanion.tickTamed(this);
      } else {
         this.tickWild();
      }

      if (this.level().isClientSide()) {
         this.tickCoinGiveParticles();
      }
   }

   @Override
   public boolean canBeInteractedWith() {
      return false;
   }

   /**
    * CLIENT: the GIVE_COIN scene — at tick 95 summons the coin for the local
    * player, and during ticks 25-38 spawns the dragon-breath particles
    * streaming between the two hands (progress lerp between the weapon and
    * offhand bones).
    */
   /// Client only.
   void tickCoinGiveParticles() {
      if (this.getCurrentAction() == Action.GIVE_COIN) {
         int coinTick = this.actionTicks();
         if (coinTick == 95) {
            GalathCoinItem.summonForPlayer(PortEntityClient.localPlayer(), this);
         }

         if (coinTick > 25 && coinTick < 38) {
            Vec3 pos = this.getPositionVector();
            Vec3 weaponPos = this.getCachedBoneOffset("weapon").add(pos);
            Vec3 offhandPos = this.getCachedBoneOffset("offhand").add(pos);
            PortFamilyBClient.setType996Scale(0.5F);

            for (float t = 0.0F; t < 1.0F; t += 0.2F) {
               Vec3 lerped = RotationHelper.lerpVec3dDouble(weaponPos, offhandPos, t);
               PortFamilyBClient.addType996(this.level(), lerped.x, lerped.y, lerped.z);
            }
         }
      }
   }

   static boolean isNearHive(BlockPos pos, Level world) {
      for (BlockPos hivePos : HivesData.hivePositions) {
         if (Math.sqrt(pos.distSqr(hivePos)) < 1000.0) {
            return false;
         }
      }

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(world)) {
            if (!girl.level().isClientSide() && girl instanceof GalathEntity && !girl.isDead() && girl.getDistanceSq(pos) < 1000000.0) {
               return false;
            }
         }
      } catch (ConcurrentModificationException ex) {
      }

      for (int y = pos.getY(); y < 15.0F + pos.getY(); y++) {
         if (!world.getBlockState(new BlockPos(pos.getX(), y, pos.getZ())).isAir()) {
            return false;
         }
      }

      for (int y = pos.getY(); y > pos.getY() - 5.0F; y--) {
         if (world.getBlockState(new BlockPos(pos.getX(), y, pos.getZ())).getBlock() instanceof LiquidBlock) {
            return false;
         }
      }

      return true;
   }

   void updateFlightUI() {
      this.updateGravity();
      this.updateHealthBar();
      GalathFight.tickSummonCounter(this);
   }

   void tickWild() {
      getAimYaw(this, 0.0F);
      GalathFight.resetEnergyBalls(this);
      this.updateFlightTilt();
      GalathFight.spawnSwordParticles(this);
      GalathFight.resetSwordFlags(this);
      this.resetDrawStars();
      this.updateNudeState();
      this.handleCorruptCum();
      if (this.level().isClientSide()) {
         this.tickCorruptIntroCamera();
      }
   }

   /**
    * SERVER: the corrupt-scene ender — 30 ticks into CORRUPT_CUM advances to
    * the coin-give scene ({@link Action#GIVE_COIN}).
    */
   void handleCorruptCum() {
      if (!this.level().isClientSide()) {
         if (this.getCurrentAction() == Action.CORRUPT_CUM) {
            if (this.actionTicks() >= 30) {
               this.setCurrentAction(Action.GIVE_COIN);
            }
         }
      }
   }

   void updateNudeState() {
      if (!this.level().isClientSide() && !this.hasMaster() && this.getCurrentAction() == Action.RAPE_CHARGE && !this.entityDataManager.get(STRIPPED)) {
         this.entityDataManager.set(STRIPPED, true);   // she stripped for her first charge: naked for the rest of the fight
      }

      if (this.entityDataManager.get(DEFEATED) || this.entityDataManager.get(STRIPPED)) {
         this.nude = true;
      } else {
         switch (this.getCurrentAction()) {
            case RAPE_INTRO:
            case RAPE_ON_GOING:
            case RAPE_CUM:
            case RAPE_CHARGE:
            case RAPE_CUM_IDLE:
            case CORRUPT_SLOW:
            case CORRUPT_FAST:
            case CORRUPT_CUM:
            case MASTERBATE:
               this.nude = true;
            case RAPE_PREPARE:
               return;
            default:
               this.nude = false;
         }
      }
   }

   @Override
   public boolean isCustomType() {
      return this.getCurrentAction() != Action.CORRUPT_INTRO ? false : this.corruptIntroActive;
   }

   void resetDrawStars() {
      if (this.level().isClientSide()) {
         if (this.getCurrentAction() != Action.KNOCK_OUT_STAND_UP) {
            this.drawStars = true;
         }
      }
   }

   void updateHealthBar() {
      this.bossBar.setProgress(this.getHealth() / this.getMaxHealth());
   }

   void updateGravity() {
      if (!this.entityDataManager.get(KNOCKED_DOWN)) {
         this.setNoGravity(this.getTargetEntity() != null);
      }
   }

   /// Old `collideWithNearbyEntities()` override (empty).
   protected void collideWithNearbyEntities() {
   }

   @Override
   protected void pushEntities() {
      this.collideWithNearbyEntities();
   }

   /// Old `addPotionEffect(effect)` override (empty: effects are ignored).
   public void addPotionEffect(MobEffectInstance effect) {
   }

   @Override
   public boolean addEffect(MobEffectInstance effect, @Nullable Entity source) {
      this.addPotionEffect(effect);
      return false;
   }

   /// Client only.
   @Override
   public void resetAnimationControllerTicks() {
      if (this.getCurrentAction() != Action.GALATH_DE_SUMMON && this.actionController != null) {
         this.actionController.tickOffset = 0.0;
      }
   }

   @Override
   public String getEffectiveDisplayName() {
      Player master = this.getMasterPlayer();
      String name = super.getEffectiveDisplayName();
      return master == null || name.contains(master.getName().getString()) ? name : String.format("%s %s[%s]", super.getEffectiveDisplayName(), ChatFormatting.DARK_PURPLE, master.getName().getString());
   }

   @Override
   public Vector4d getFlightData() {
      return new Vector4d(this.flightTiltPitch, this.flightTiltRoll, this.prevFlightTiltPitch, this.prevFlightTiltRoll);
   }

   void updateFlightTilt() {
      this.prevFlightTiltPitch = this.flightTiltPitch;
      this.prevFlightTiltRoll = this.flightTiltRoll;
      Vec3 delta = this.predictedPosition.subtract(this.previousTickPos);
      Vec3 rotated = VectorMath.rotateByYaw(delta, this.yBodyRot + 180.0F);
      double wantPitch = ThreadNames.clampDouble(rotated.z * 40.0, -50.0, 50.0);
      double wantRoll = ThreadNames.clampDouble(rotated.x * 40.0, -50.0, 50.0);
      double ease = 1.0;
      if (this.getRidingPlayer() != null) {
         // ridden, as Amalyth: she banks into his turns, leans forward with her speed and noses up climbing, eased
         float turn = Mth.wrapDegrees(this.yBodyRot - this.yBodyRotO);
         wantRoll = ThreadNames.clampDouble(rotated.x * 25.0 + turn * RIDDEN_BANK, -35.0, 35.0);
         wantPitch = ThreadNames.clampDouble(rotated.z * 30.0 - delta.y * 35.0, -30.0, 40.0);
         ease = 0.18;
      }

      this.flightTiltPitch += (TrigMath.toRadians(wantPitch) - this.flightTiltPitch) * ease;
      this.flightTiltRoll += (TrigMath.toRadians(wantRoll) - this.flightTiltRoll) * ease;
   }

   /// Degrees of bank for each degree a tick her body turns while ridden (sign: measured on the galathride shots).
   static final double RIDDEN_BANK = 2.5;

   /**
    * SERVER: the paralysis knock — dragon explosions call this; once
    * paralyzed she stops the flight action, is flung away from the source
    * ({@link Action#KNOCK_OUT_FLY}) and broadcasts the "time to corrupt her"
    * message with the effect particles.
    */
   public void setFlightVelocity(Vec3 targetPos) {
      if (!this.entityDataManager.get(KNOCKED_DOWN)) {
         Player held = this.getPlayerEntity();
         if (held != null && !this.hasMaster()) {   // knocked out while holding him: she lets go first (her knockout needs it)
            this.releaseVictim(held);
         }
         this.setAnchored(false);
         this.entityDataManager.set(KNOCKED_DOWN, true);
         if (this.flightAction != null) {
            this.flightAction.updateFlight(this);
         }

         this.flightAction = null;
         Vec3 pos = this.getPositionVector();
         RandomSource random = this.getRNG();
         Vec3 vel = targetPos == null
            ? new Vec3(random.nextDouble(), random.nextDouble(), random.nextDouble()).normalize()
            : pos.subtract(targetPos).normalize();
         vel = this.openFlingWay(vel);   // where there is room to land: not into a wall or a hillside
         this.setVelocity(vel.x * 1.0, 1.0, vel.z * 1.0);
         this.setCurrentAction(Action.KNOCK_OUT_FLY);
         this.setNoGravity(false);
         this.noPhysics = false;
         this.getNavigator().stop();
         playRandomSound(this, SoundHandler.GIRLS_GALATH_AAA, true);
      }
   }

   /// SERVER: of eight ways round her (starting with `want`, flat), the first with open air for a few blocks at her
   /// height and ground to land on; `want` when none.
   Vec3 openFlingWay(Vec3 want) {
      Vec3 flat = new Vec3(want.x, 0.0, want.z);
      if (flat.lengthSqr() < 1.0E-4) {
         flat = new Vec3(1.0, 0.0, 0.0);
      }

      flat = flat.normalize();
      Vec3 from = this.position().add(0.0, 1.0, 0.0);
      for (int i = 0; i < 8; i++) {
         double a = Math.toRadians((i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * 45.0);
         Vec3 dir = new Vec3(flat.x * Math.cos(a) - flat.z * Math.sin(a), 0.0, flat.x * Math.sin(a) + flat.z * Math.cos(a));
         Vec3 to = from.add(dir.scale(4.0));
         net.minecraft.world.phys.HitResult hit = this.level().clip(new net.minecraft.world.level.ClipContext(from, to,
            net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
         if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS && this.level().noCollision(this, this.getBoundingBox().move(dir.scale(4.0)))) {
            return dir;
         }
      }

      return flat;
   }

   /// SERVER: one of her attack sounds for everyone near (hostile channel, carries a little further than a footstep).
   public void sfx(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
      this.level().playSound(null, this.getX(), this.getY() + 1.0, this.getZ(), sound, net.minecraft.sounds.SoundSource.HOSTILE, volume * 1.5F, pitch);
   }

   /// SERVER: if she is in a block, the nearest free spot up to 2 blocks away (higher first); else where she is.
   Vec3 nudgeFree() {
      if (this.level().noCollision(this)) {
         return this.position();
      }

      for (int up = 0; up <= 2; up++) {
         for (int r = 0; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
               for (int dz = -r; dz <= r; dz++) {
                  if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                     continue;
                  }
                  Vec3 at = new Vec3(Math.floor(this.getX()) + dx + 0.5, Math.floor(this.getY()) + up, Math.floor(this.getZ()) + dz + 0.5);
                  if (this.level().noCollision(this, this.getBoundingBox().move(at.subtract(this.position())))) {
                     return at;
                  }
               }
            }
         }
      }

      return this.position();
   }

   /// SERVER: whether the "paralyzed" lines were sent for this knockdown (once, not on every hit while she lies there).
   boolean paralyzedTold;

   void sendTrackingMessage(Entity entity) {
      if (!this.paralyzedTold) {
         this.paralyzedTold = true;
         BaseGirlEntity.sendMessageToTrackingPlayers(this, ChatFormatting.YELLOW + "Galath is paralyzed! Now it's time to corrupt her");
         BaseGirlEntity.sendMessageToTrackingPlayers(this, ChatFormatting.GRAY + "(Walk to her and right click her)");
      }
      PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(this.getPositionVector(), true), this);
      this.setFlightVelocity(null);
      this.entityDataManager.set(DEFEATED, true);
   }

   /**
    * BOTH sides, every AI tick: the tamed/wild split — wild girls (no
    * master) tick the flight state machine, boss bar and knock-out recovery;
    * tamed girls follow their owner (or the Manglelie partnership) and run
    * the scene/morning-blowjob helpers.
    */
   /// SERVER: her attacks in flight: each shown on the ground exactly where and when it will hit (boss.BossAttacks).
   public final com.goonercraft.boss.BossAttacks attacks = new com.goonercraft.boss.BossAttacks(this);
   /// Her attack colours: charm (pink), shadow (violet), hellfire (orange).
   public static final int CHARM = 0xFF5FB4, SHADOW = 0x9B4DFF, HELLFIRE = 0xFF8A2A;
   /// SERVER: where her missiles and her pounce go, fixed when she casts them.
   Vec3 missileAim;
   Vec3 pounceAim;
   /// SERVER: whether he was told that her charges can be hit back at her (once per fight).
   boolean chargeHint;

   @Override
   public void updateAITasks() {
      if (!this.level().isClientSide()) {
         this.attacks.tick();
         if (this.tickReturn()) {
            return;
         }
      }
      if (this.despawned) {
         GalathOwnersData.updateMangleliePartner(this);
      } else {
         this.loadCustomModelOnce();
         super.updateAITasks();
         this.watchClosestGirlGoal.isWatching = GalathCompanion.isFlyingIdle(this);
         if (this.hasMaster()) {
            GalathCompanion.tickOwnedAI(this);
         } else {
            GalathFight.tickWildAI(this);
         }
      }
   }

   /// SERVER: going back into her horn (GalathCoinItem#sendBack): once her desummon has shrunk her away she leaves the
   /// world and her horn holds her (GalathOwnersData#updateMangleliePartner). True on the tick she goes.
   boolean tickReturn() {
      if (this.returnTicks <= 0) {
         return false;
      }

      this.setDeltaMovement(Vec3.ZERO);
      if (++this.returnTicks < RETURN_TICKS) {
         return false;
      }

      this.returnTicks = 0;
      GalathOwnersData.updateMangleliePartner(this);
      return true;
   }

   void loadCustomModelOnce() {
      if (!this.customModelLoaded) {
         this.setCustomModelCode(CustomModelCodesData.getCustomModelCode(this));
         this.customModelLoaded = true;
      }
   }

   protected void handlePlayerRide(Player player) {
      int attempts = 0;

      BlockPos teleportPos;
      do {
         teleportPos = player.blockPosition().offset(Reference.RANDOM.nextInt(4), 0, Reference.RANDOM.nextInt(4));
      } while (++attempts < 20 && !GalathCompanion.portAttemptTeleport(this, teleportPos.getX(), teleportPos.getY(), teleportPos.getZ()));

      if (attempts >= 20) {
         this.setPosition(player.getX(), player.getY(), player.getZ());
      }

      this.setDeltaMovement(0.0, 0.0, 0.0);
   }

   @Nullable
   public Player getRidingPlayer() {
      List passengers = this.getPassengers();
      if (passengers.isEmpty()) {
         return null;
      } else {
         return passengers.get(0) instanceof Player ? (Player)passengers.get(0) : null;
      }
   }

   @Nullable
   public UUID getRidingPlayerUUID() {
      Player rider = this.getRidingPlayer();
      return rider == null ? null : rider.getUUID();
   }

   @Override
   public void setCustomNameOverride(String name) {
      super.setCustomNameOverride(name);
      UUID masterUuid = this.getMasterUUID();
      if (masterUuid != null) {
         NpcNamesData.addAllie(masterUuid, NpcType.GALATH, name);
      }
   }

   /// Where her rider is: on her back, where her model draws him (the `steve` bone of her flight animation), so his
   /// camera is his drawn head and moves with her bob. Client: from his drawn neck and hips (his eyes a third of his
   /// back above his neck); the server (and the first frames) use the seat's usual place.
   @Override
   public Vec3 getPassengerRidingPosition(net.minecraft.world.entity.Entity passenger) {
      Vec3 eye = RiddenFlight.riderSeat(this, passenger);
      if (eye != null) {
         return eye;
      }

      double yaw = Math.toRadians(this.yBodyRot);
      return this.position().add(Math.sin(yaw) * 0.45, 0.25, -Math.cos(yaw) * 0.45);   // behind her, low: about where he sits
   }

   /// He got off: high up, his drop from her back doesn't hurt (as Amalyth), and she stays in the air to follow him.
   @Override
   protected void removePassenger(net.minecraft.world.entity.Entity passenger) {
      super.removePassenger(passenger);
      if (!this.level().isClientSide() && passenger instanceof Player player) {
         player.resetFallDistance();
         if (!this.onGround()) {
            GalathEvents.safeDrop(player);   // no floating down: he drops, and the landing doesn't hurt
            this.companionFlying = true;
            this.followStill = 0;
         }
      }
   }

   /// SERVER: her ridden boost's beat: the burst of wind off her wings (client.renderer.AmalythVfx, in her colours)
   /// and its sound.
   void boostFx() {
      com.goonercraft.networking.PacketHandler.networkWrapper.sendToAllTracking(com.goonercraft.networking.BossFxPacket.ride(this.getId(),
         com.goonercraft.networking.BossFxPacket.RIDE_BOOST, this.position().add(0.0, 1.0, 0.0)), this);
      this.playSound(net.minecraft.sounds.SoundEvents.ENDER_DRAGON_FLAP, 1.4F, 1.35F);
      this.playSound(net.minecraft.sounds.SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 0.8F, 0.9F);
   }

   /// Her ridden velocity goes to the clients this tick (GalathCompanion#tickBoost).
   void syncMotion() {
      this.needsSync = true;
   }

   /// Ridden or following him in flight, she moves by the velocity worked out for her ([RiddenFlight], GalathCompanion#tickBoost): no air drag or
   /// gravity on top of it, blocks still stop her (`move` collides).
   @Override
   public void travel(Vec3 input) {
      if (!this.level().isClientSide() && (this.getRidingPlayer() != null || this.companionFlying)) {
         this.move(net.minecraft.world.entity.MoverType.SELF, this.getDeltaMovement());
         return;
      }

      super.travel(input);
   }

   public void resetInteractionState() {
      this.setInteractionPlayerUUID(null);
      this.setCurrentAction((Action)null);
   }

   /// Her fight's phases by health: 0 above two thirds, 1 (she can shield), 2 below a third (she moves faster).
   public int fightPhase() {
      float left = this.getHealth() / this.getMaxHealth();
      return left <= 1.0F / 3.0F ? 2 : left <= 2.0F / 3.0F ? 1 : 0;
   }

   /// A warning on the floor: a circle of `radius` blocks closing in `seconds`.
   public void warn(Vec3 floor, double seconds, double radius) {
      PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.WARN, this.getId(), floor, new Vec3(seconds, radius, 0.0)), this);
   }

   /// A warning line on the floor.
   public void warnLine(Vec3 from, Vec3 to) {
      PacketHandler.networkWrapper.sendToAllTracking(new GalathVfxPacket(GalathVfxPacket.WARN_LINE, this.getId(), from, to), this);
   }

   /// Turns her to a point.
   public void faceTarget(Vec3 point) {
      Vec3 delta = point.subtract(this.position());
      this.setYawRotation((float)(TrigMath.sinDegrees(Math.atan2(delta.z, delta.x)) - 90.0));    // as her pounce and getAimYaw
   }

   /// Whether this entity takes something coming from `from` on a raised shield.
   public boolean blocks(LivingEntity entity, Vec3 from) {
      if (!entity.isBlocking()) {
         return false;
      }

      Vec3 to = from.subtract(entity.position()).multiply(1.0, 0.0, 1.0).normalize();
      return to.dot(entity.getViewVector(1.0F).multiply(1.0, 0.0, 1.0).normalize()) > 0.2;
   }

   /// The ground below a point, for her sigils.
   public Vec3 floorUnder(Vec3 point) {
      BlockPos pos = BlockPos.containing(point).above(2);
      for (int i = 0; i < 12 && this.level().isEmptyBlock(pos.below()); i++) {
         pos = pos.below();
      }

      return new Vec3(point.x, pos.getY(), point.z);
   }

   /// A flat, open place near `around` for a scene: floor under it, air around it, so neither the bodies nor the camera end
   /// up in a wall. `around` itself when there is none.
   public Vec3 sceneSpot(Vec3 around) {
      BlockPos centre = BlockPos.containing(around);
      for (int r = 0; r <= 8; r++) {
         for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
               if (Math.max(Math.abs(dx), Math.abs(dz)) == r) {
                  for (int dy = 2; dy >= -4; dy--) {
                     BlockPos pos = centre.offset(dx, dy, dz);
                     if (GalathFight.openSpot(this, pos)) {
                        return Vec3.atBottomCenterOf(pos);
                     }
                  }
               }
            }
         }
      }

      return around;
   }

   /// The player she was draining is gone: she lets go, whatever step the scene is at.
   public void releaseVictim(Player player) {
      this.setInteractionPlayerUUID(null);
      this.setAnchored(false);
      ResetGirlPacket.Handler.resetGirl(this);
      this.setCurrentAction(Action.NULL);
      this.setTargetEntity(null);
      if (this.flightAction != null) {
         this.flightAction.updateFlight(this);
         this.flightAction = null;
      }

      if (player instanceof ServerPlayer playerMP) {
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), playerMP);
      }
   }

   @Override
   public void handleEntityEvent(byte id) {
      if (id == 71) {
         com.goonercraft.client.renderer.GalathVfx.start(this, "block");
         com.goonercraft.client.renderer.GalathVfx.onMarker(this, "vfx:block");
      } else {
         super.handleEntityEvent(id);
      }
   }

   /**
    * SERVER: the state-machine gate — guards GALATH_DE_SUMMON and (through her
    * scene files' `last` steps) the cum loops, persists the cum time via
    * {@link GalathOwnersData} for the tamed cum scenes, and fires the GIVE_COIN
    * ({@link GalathCompanion#giveCoinAndBind}), HUG_MANG ({@link GalathCompanion#endHugManglelie}) and MORNING_BLOWJOB_CUM
    * ({@link GalathCompanion#endMorningBlowjob}) teardown hooks.
    */
   @Override
   public void setCurrentAction(Action action) {
      Action currentAction = this.getCurrentAction();
      if (currentAction == Action.GALATH_DE_SUMMON || this.scenes().blocks(action)) {
         return;
      }

      if (!this.level().isClientSide() && Action.isAny(currentAction, Action.CORRUPT_CUM, Action.RAPE_CUM, Action.MORNING_BLOWJOB_CUM)) {
         GalathOwnersData.saveCumTime(this.getInteractionPlayerUUID(), this.level().getGameTime());
      }

      if (action == Action.CORRUPT_SLOW) {
         if (currentAction == Action.CORRUPT_INTRO) {
            this.setFlying(false);
         }

         if (this.hasMaster() && currentAction == Action.NULL) {
            this.setFlying(true);
         }
      }

      if (currentAction == Action.GIVE_COIN && action == Action.NULL && !this.level().isClientSide()) {
         GalathCompanion.giveCoinAndBind(this);
      }

      if (currentAction == Action.HUG_MANG && action == Action.NULL) {
         GalathCompanion.endHugManglelie(this);
      }

      if (currentAction == Action.MORNING_BLOWJOB_CUM && action == Action.NULL) {
         GalathCompanion.endMorningBlowjob(this);
      }

      super.setCurrentAction(action);
   }

   /// Client only.
   void tickCorruptIntroCamera() {
      Action action = this.getCurrentAction();
      if (this.lastClientAction != Action.CORRUPT_INTRO && action == Action.CORRUPT_INTRO) {
         if (!PortEntityClient.isLocalPlayer(this.getInteractionPlayerUUID())) {
            this.lastClientAction = action;
         } else {
            float yaw = this.hasMaster() ? 0.0F : this.getYawRotation() + 180.0F;
            PortFamilyBClient.setLocalRotation(yaw, 80.0F);
            this.lastClientAction = action;
         }
      } else {
         this.lastClientAction = action;
      }
   }

   void setFlying(boolean flying) {
      Player player = this.getPlayerEntity();
      if (player != null) {
         Vec3 pos;
         if (flying) {
            pos = new Vec3(-0.5, 0.5F - player.getEyeHeight(), 0.4F).add(this.getTargetPosition());
         } else {
            pos = VectorMath.rotateByYaw(new Vec3(0.5, 0.5F - player.getEyeHeight(), 0.4F), this.getYawRotation()).add(this.getTargetPosition());
         }

         player.teleportTo(pos.x, pos.y, pos.z);
      }
   }

   /// Client only.
   @Override
   public float getRenderScaleFactor() {
      if (!PortEntityClient.isFirstPerson()) {
         return 1.0F;
      }

      switch (this.getCurrentAction()) {
         case CORRUPT_SLOW:
         case CORRUPT_FAST:
         case CORRUPT_CUM:
            break;
         case CORRUPT_INTRO:
            if (this.corruptIntroActive) {
               break;
            }
         case MASTERBATE:
         case RAPE_PREPARE:
         default:
            return 1.0F;
      }

      return 0.5F;
   }

   @Override
   protected boolean supportsCustomModels() {
      return false;
   }

   /// Her morning blowjob, or one of its community pack variants (`base` = morning_blowjob), picked at random.
   String morningBlowjobScene() {
      List<String> names = new ArrayList<>();
      for (com.goonercraft.scene.SceneDefinition scene : this.scenes().all()) {
         String name = GirlScenes.name(scene);
         if ("morning_blowjob".equals(this.scenes().baseName(name))) {
            names.add(name);
         }
      }

      return names.isEmpty() ? "morning_blowjob" : names.get(this.random.nextInt(names.size()));
   }

   public boolean canStartPussyLicking() {
      if (this.getMangleliePartner(true) != null) {
         return false;
      }

      ManglelieEntity manglelie = new ManglelieEntity(this.level());
      this.setMangleliePartnerUUID(manglelie.getGirlId());
      manglelie.setGalathPartnerUUID(this.getGirlId());
      manglelie.setCorrupting(true);
      manglelie.setCurrentAction(Action.RIDE_MOMMY_HEAD);
      manglelie.setPositionAndUpdate(this.getX(), this.getY(), this.getZ());
      this.level().addFreshEntity(manglelie);
      return true;
   }

   /// Old `entity.attackEntityFrom(source, amount)` on any entity (server side only in 26.3).
   static boolean portHurt(Entity entity, DamageSource source, float amount) {
      return entity.level() instanceof ServerLevel level && entity.hurtServer(level, source, amount);
   }

   public static void handlePlayerJoin(Player player) {
      BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(GalathOwnersData.getOwnerOf(player));
      if (girl != null) {
         if (girl.equals(player.getVehicle())) {
            girl.setInteractionPlayerUUID(player.getUUID());
            girl.setCurrentAction(Action.CONTROLLED_FLIGHT);
         }
      }
   }

   /// Client only.
   @Override
   public BaseGirlEntity asGirl() {
      ManglelieEntity manglelie = this.getMangleliePartner(false);
      if (manglelie == null) {
         return super.asGirl();
      }

      if (PortFamilyBClient.localPlayerSneaking()) {
         return manglelie;
      }

      PortFamilyBClient.statusMessage(Component.literal(ChatFormatting.GRAY + "[sneak] + [right click] if you want to edit Manglelie instead"));
      return super.asGirl();
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      return this.hasMaster() ? GalathCompanion.processMasterInteract(this, player, hand) : this.processGirlInteract(player, hand);
   }

   /**
    * CLIENT: master-action dispatch — {@code ride} shows the flight HUD and
    * requests riding; {@code anal}/{@code cowgirl}/{@code threesome} arm the
    * scene after a 1200 ms delay thread (anchor + start the action + bind
    * the player; the threesome also starts Manglelie on
    * {@link Action#THREESOME_SLOW} + {@link Action#PUSSY_LICKING}).
    */
   /// Client only.
   @Override
   public void doAction(String action, UUID uuid) {
      if ("ride".equals(action)) {
         GalathFlightHud.showHud();
         PacketHandler.networkWrapper.sendToServer(new RequestRidingPacket());
      } else if ("anal".equals(action)) {
         SceneFadeOverlay.enableInteraction();
         HandlePlayerMovement.setMovementLock(false);
         ThreadNames.createDaemonThread(1200, () -> {
            Player player = PortEntityClient.localPlayer();
            this.setTargetPosition(player.position());
            this.setYawRotation(0.0F);
            this.setInteractionPlayerUUID(player.getUUID());
            this.setAnchored(true);
            this.setCurrentAction(Action.CORRUPT_SLOW);
         });
      } else if ("strip".equals(action) || "dress".equals(action)) {
         this.changeDataParameterFromClient("galathStrip", String.valueOf("strip".equals(action)));
      } else if ("cowgirl".equals(action)) {
         SceneFadeOverlay.enableInteraction();
         HandlePlayerMovement.setMovementLock(false);
         ThreadNames.createDaemonThread(1200, () -> {
            Player player = PortEntityClient.localPlayer();
            this.setTargetPosition(player.position());
            this.setYawRotation(player.getYRot() + 180.0F);
            player.setYRot(GalathFlightData.leechYaw(player.getYRot() + 180.0F));   // at her, looking down
            player.setXRot(GalathFlightData.LEECH_PITCH);
            this.setCurrentAction(Action.RAPE_INTRO);
            this.setInteractionPlayerUUID(player.getUUID());
            this.setAnchored(true);
         });
      } else {
         if ("threesome".equals(action)) {
            ManglelieEntity manglelie = this.getMangleliePartner(false);
            if (manglelie == null) {
               return;
            }

            SceneFadeOverlay.enableInteraction();
            HandlePlayerMovement.setMovementLock(false);
            ThreadNames.createDaemonThread(1200, () -> {
               Player player = PortEntityClient.localPlayer();
               PortFamilyBClient.setThirdPersonBack();
               manglelie.setTargetPosition(player.position());
               this.setTargetPosition(player.position());
               manglelie.setYawRotation(player.getYRot() + 180.0F);
               this.setYawRotation(player.getYRot());
               manglelie.scenes().start("threesome");
               this.scenes().start("threesome");
               manglelie.setInteractionPlayerUUID(player.getUUID());
               this.setInteractionPlayerUUID(player.getUUID());
               manglelie.setAnchored(true);
               this.setAnchored(true);
            });
         }
      }
   }

   /**
    * SERVER: the corruption trigger — a knocked-out (paralyzed) Galath being
    * right-clicked by a non-owner player starts {@link Action#CORRUPT_INTRO}
    * anchored and locks the player in.
    */
   boolean processGirlInteract(Player player, InteractionHand hand) {
      if (!this.entityDataManager.get(KNOCKED_DOWN)) {
         return super.processInteract(player, hand);
      } else if (this.getCurrentAction() != Action.KNOCK_OUT_GROUND) {
         return super.processInteract(player, hand);
      } else if (!this.entityDataManager.get(DEFEATED) && this.getHealth() > this.getMaxHealth() * 0.2F) {
         return false;   // knocked down, not beaten: this is the time to hit her
      } else if (this.level().isClientSide()) {
         player.setYRot(player.getYRot() - -128.0F);
         player.setXRot(19.0F);
         return true;
      } else {
         this.setCurrentAction(Action.CORRUPT_INTRO);
         this.setInteractionPlayerUUID(player.getUUID());
         this.setAnchored(true);
         this.setTargetPosition(this.getPositionVector());
         this.setYawRotation(player.getYRot());
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
         player.teleportTo(this.getX(), this.getY(), this.getZ());
         return true;
      }
   }

   /// Old `IEntityMultiPart.getParts()` (NeoForge multipart: both parts are hit-boxes of this entity).
   @Nullable
   @Override
   public PartEntity<?>[] getParts() {
      return new PartEntity<?>[]{this.energyBallHitboxRight, this.energyBallHitboxLeft};
   }

   @Override
   public boolean isMultipartEntity() {
      return true;
   }

   /// The parts were created right after this entity on the server (ids +1 / +2); mirror that on the client.
   @Override
   public void recreateFromPacket(ClientboundAddEntityPacket packet) {
      super.recreateFromPacket(packet);
      this.energyBallHitboxLeft.setId(packet.getId() + 1);
      this.energyBallHitboxRight.setId(packet.getId() + 2);
   }

   public void setTargetEntity(@Nullable LivingEntity target) {
      if (target == null) {
         this.entityDataManager.set(TARGET_ENTITY_ID, -1);
      } else {
         this.entityDataManager.set(TARGET_ENTITY_ID, target.getId());
      }
   }

   public int getAttackProgress() {
      return this.entityDataManager.get(ATTACK_PROGRESS);
   }

   public void setAttackProgress(int progress) {
      this.entityDataManager.set(ATTACK_PROGRESS, progress);
   }

   public LivingEntity getTargetEntity() {
      int targetId = this.entityDataManager.get(TARGET_ENTITY_ID);
      return -1 == targetId ? null : (LivingEntity)this.level().getEntity(targetId);
   }

   /**
    * SERVER: computes the aim yaw toward the flight target (progress-lerped
    * positions) and applies it to the render yaw. Returns null outside the
    * aiming actions (FLY/SUMMON_SKELETON/RAPE_PREPARE) — callers must handle
    * null (see {@link ManglelieEntity#isLookingAtGalathPoint(Vec3d, float)}).
    */
   public static Float getAimYaw(GalathEntity galath, float partialTicks) {
      Action action = galath.getCurrentAction();
      if (action != Action.FLY && action != Action.SUMMON_SKELETON && action != Action.RAPE_PREPARE) {
         return null;
      }

      LivingEntity target = galath.getTargetEntity();
      if (target == null) {
         return null;
      }

      Vec3 targetPos = RotationHelper.lerpVec3dDouble(new Vec3(target.xOld, target.yOld, target.zOld), target.position(), partialTicks);
      Vec3 selfPos = RotationHelper.lerpVec3dDouble(new Vec3(galath.xOld, galath.yOld, galath.zOld), galath.getPositionVector(), partialTicks);
      Vec3 delta = targetPos.subtract(selfPos);
      float yaw = (float)TrigMath.sinDegrees(Math.atan2(delta.z, delta.x)) - 90.0F;
      galath.yBodyRot = yaw;
      galath.yBodyRotO = yaw;
      return yaw;
   }

   void playHurtSound(float damage) {
      if (this.level().isClientSide()) {
         if (!(this.getHealth() - damage <= 0.0F)) {
            long now = System.currentTimeMillis();
            if (now >= this.lastHurtSoundTime + 1000L) {
               this.playRandomSound(SoundHandler.GIRLS_GALATH_UUH);
               this.lastHurtSoundTime = now;
            }
         }
      }
   }

   /// The damage sources the 1.12 `attackEntityFrom` ignored.
   static boolean portIgnoredDamage(DamageSource source) {
      if (source.is(DamageTypeTags.IS_FIRE)) {
         return true;
      }

      if (source.is(DamageTypes.DROWN)) {
         return true;
      }

      if (source.is(DamageTypes.CACTUS)) {
         return true;
      }

      if (source.is(DamageTypes.FALL)) {
         return true;
      }

      return source.is(DamageTypes.FLY_INTO_WALL);
   }

   @Override
   public boolean attackEntityFrom(DamageSource source, float amount) {
      if (portIgnoredDamage(source)) {
         return false;
      }

      if (GalathFight.shieldStops(this, source)) {
         this.level().broadcastEntityEvent(this, (byte)71);
         return false;
      }

      if (!this.hasMaster() && source.getEntity() instanceof Player) {
         if (this.entityDataManager.get(KNOCKED_DOWN)) {
            amount *= 1.6F;   // she is down: this is the time to hurt her
         } else if (this.flightAction == GalathFlightData.GROUNDED) {
            amount *= 1.4F;
            this.groundHit = true;
            this.groundDamage += amount;
         } else {
            this.stagger += amount;
            if (this.stagger >= STAGGER) {
               this.stagger = 0.0F;
               this.knockTicks = 120;
               this.setFlightVelocity(source.getEntity().position());
            }
         }
      }

      // whoever hits a wild Galath has her attention
      if (!this.hasMaster() && this.getTargetEntity() == null && source.getEntity() instanceof Player attacker && !attacker.isCreative() && !attacker.isSpectator()) {
         this.setTargetEntity(attacker);
      }

      this.playHurtSound(amount);
      return super.attackEntityFrom(source, amount);
   }

   /// 1.12 also ran `attackEntityFrom` on the client for the local player's hits (hurt sound); the amount is unknown there.
   @Override
   public boolean hurtClient(DamageSource source) {
      if (portIgnoredDamage(source)) {
         return false;
      }

      this.playHurtSound(0.0F);
      return super.hurtClient(source);
   }

   @Override
   public boolean attackEntityFromPart(SexEntityPart part, DamageSource source, float amount) {
      if (this.level().isClientSide()) {
         return false;
      }

      if (!(source.getEntity() instanceof Player)) {
         return false;
      }

      if (part == this.energyBallHitboxRight) {
         this.entityDataManager.set(RIGHT_ENERGY_BALL_ALIVE, false);
         PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(this.energyBallHitboxRight.position(), false), this);
      }

      if (part == this.energyBallHitboxLeft) {
         this.entityDataManager.set(LEFT_ENERGY_BALL_ALIVE, false);
         PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(this.energyBallHitboxLeft.position(), false), this);
      }

      return true;
   }

   @Override
   public void reinitTasks() {
      this.setTargetEntity(null);
      GalathFight.clearFlightAction(this);
   }

   @Override
   public Level getWorld() {
      return this.level();
   }

   @Override
   public void setFire(int seconds) {
   }

   /// 1.12 ignored `setFire` for this entity (and its fire damage), so it never burns.
   @Override
   public boolean fireImmune() {
      return true;
   }

   @Override
   public void fall(float distance, float multiplier) {
   }

   @Nullable
   @Override
   protected Action getNextAction(Action action) {
      return this.scenes().shiftAction(action);
   }

   @Override
   protected Action getCumAction(Action action) {
      return this.scenes().finishAction(action);
   }

   /// Client or server: her Manglelie, the other girl of the threesome (`partner_goto` in Manglelie's scene file).
   @Override
   public BaseGirlEntity scenePartner(boolean server) {
      return this.getMangleliePartner(server);
   }

   @Override
   public boolean isWingsAnimated() {
      return this.nude;
   }

   @Override
   public boolean areWingsAnimated() {
      switch (this.getCurrentAction()) {
         case CORRUPT_SLOW:
         case CORRUPT_FAST:
         case CORRUPT_CUM:
         case COWGIRLCUM:
            return false;
         case MASTERBATE:
         case RAPE_PREPARE:
         case CORRUPT_INTRO:
         default:
            return true;
      }
   }

   /**
    * SERVER: per-tick rape damage — while RAPE_ON_GOING/RAPE_INTRO the bound
    * player takes 1 HP (non-creative, survives at 1), and Galath heals 1.5
    * per pulse when {@code applyDamage} is set.
    */
   public void handleRapeAction(boolean applyDamage) {
      Action action = this.getCurrentAction();
      if (action == Action.RAPE_ON_GOING || action == Action.RAPE_INTRO) {
         Player player = this.getPlayerEntity();
         if (player != null) {
            if (!(0.0F >= player.getHealth() - 1.0F)) {
               if (!player.getAbilities().instabuild) {
                  portHurt(player, new SuccubusDamageSource(this), 1.0F);
                  if (applyDamage) {
                     this.heal(1.5F);
                  }
               }
            }
         }
      }
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putString("goonercraft:master", this.entityDataManager.get(MASTER));
      if (this.markedDespawned) {
         nbt.putBoolean("goonercraft:despawned", true);
      }
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.entityDataManager.set(MASTER, nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:master"), ""));
      if (nbt.getBooleanOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:despawned"), false)) {
         this.despawned = true;
      }

      UUID masterUuid = this.getMasterUUID();
      if (masterUuid != null) {
         String npcName = NpcNamesData.getNpcName(masterUuid, NpcType.GALATH);
         if (npcName != null) {
            this.setCustomNameOverride(npcName);
         }
      }
   }

   @Override
   protected void onSceneHook(String hook) {
      GalathSceneHooks.onSceneHook(this, hook);
   }

   @Override
   protected void onServerSceneHook(String hook) {
      GalathSceneHooks.onServerSceneHook(this, hook);
   }

   public float getSwordAttackProgress(float partialTicks) {
      // the threesome's intros (pussy_licking_back / _forward) draw the sword in / put it away
      Action action = this.getCurrentAction();
      boolean intro = this.scenes().playingIntro();
      if (action == Action.PUSSY_LICKING && !intro) {
         return 0.0F;
      }

      if (action == Action.MASTERBATE_SITTING && !intro) {
         return 1.0F;
      }

      float scale = Action.getActionTimeScale(this, partialTicks);
      return action == Action.MASTERBATE_SITTING ? scale : 1.0F - scale;
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      return GalathAnimations.predicate(this, event);
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      GalathAnimations.registerControllers(this, data);
   }
}
