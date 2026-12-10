package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyCClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.Main;
import com.goonercraft.api.SkinColor;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.ai.DoorInteractAiGoal;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.api.IGoblin;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.Point2D;
import com.goonercraft.util.EyeColor;
import com.goonercraft.util.HairColor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.Map.Entry;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2f;

/**
 * <b>Role.</b> The Goblin NPC (implements {@link IGoblin}) — the tamed
 * shoulder-rider/throwable goblin and the queen system. A goblin can be picked
 * up (PICK_UP -&gt; SHOULDER_IDLE on the owner's shoulder), thrown
 * (START_THROWING -&gt; THROWN -&gt; STAND_UP), or be a queen (SIT on a throne,
 * guards, breeding scenes, stolen gold). Scenes: paizuri, nelson, breeding.
 * <p>
 * <b>State.</b> Own data keys (do not reorder): {@code OWNER_UUID} (122) =
 * carrying player, {@code QUEEN_ID} (123) = queen goblin's girl id, {@code STOLEN_ITEM}
 * (124) = stolen item stack, {@code IS_TAMED} (125) = tamed flag, {@code IS_QUEEN_PREGNANT} (126) =
 * queen pregnant flag. Appearance comes from the {@link AbstractNpcOnlyEntity}
 * DNA (119/120/121) with the trailing segment (index 9) holding the model
 * part index. {@code isQueen} = is queen, {@code thronePos}/{@code throneYaw} = throne
 * pos/rotation, {@code guardGoblins} = guard list, {@code throwProgress} = throw progress (-1
 * idle), {@code pickUpCountdown} = held-player countdown (45).
 * <p>
 * <b>Flow.</b> Pickup: {@link #processInteract(EntityPlayer, EnumHand)} sets
 * the owner + PICK_UP; {@link #handlePickUpState(BaseGirlEntity)} glues her to
 * the owner and, after 45 ticks, reaches SHOULDER_IDLE. Throw:
 * {@link #updateThrowProgress()} launches her at tick 15 (velocity from the
 * owner's aim via {@link #getGoblinThrowPos(BaseGirlEntity)} +
 * {@link #getGoblinThrowHeight(BaseGirlEntity)}) and THROWN at tick 39.
 * Queen: {@link #tickGoldTheft()} sends a RUN goblin to steal gold from a nearby
 * player, {@link #catchPlayerInThroneZone()} starts the breeding intro when a player stands
 * in the throne zone, {@link #handleJumpThrow()} throws the guards onto the
 * player and {@link #handleThrowCooldown()} releases two AWAIT_PICK_UP guards
 * after breeding.
 * <p>
 * <b>Pitfalls.</b> {@link #setCurrentAction(Action)} guards the cum loops,
 * fires {@link #handlePlayerInteract()}/{@link #handlePlayerLook()}/
 * {@link #returnStolenItem()} on the server for PAIZURI_START/NELSON_INTRO/
 * START_THROWING, marks {@code IS_QUEEN_PREGNANT} on BREEDING_CUM_0/NELSON_CUM and calls
 * {@link #endPaizuriScene()} (reset + despawn) when PAIZURI_CUM leaves for NULL.
 * {@code getModelPartIndex()} reads DNA index 7. Dead goblins drop their
 * stolen item on the server.
 */
public class GoblinEntity extends AbstractNpcOnlyEntity implements IGoblin {
   public static final SkinColor DEFAULT_BODY_COLOR = SkinColor.DARK_GREEN;
   public static final Vec3i LAIR_SIZE = new Vec3i(11, 6, 11);
   public static final Vec3 THRONE_OFFSET_YAW_180 = new Vec3(5.0, 1.0, 9.0);
   public static final Vec3 BREEDING_OFFSET_YAW_0 = new Vec3(3.0, -1.0, 6.0);
   public static final Vec3 THRONE_OFFSET_YAW_NEG90 = new Vec3(1.0, 1.0, 5.0);
   public static final Vec3 BREEDING_OFFSET_YAW_90 = new Vec3(-6.0, -1.0, 3.0);
   public static final Vec3 THRONE_OFFSET_YAW_0 = new Vec3(5.0, 1.0, 1.0);
   public static final Vec3 THROW_OFFSET_W = new Vec3(-3.0, -1.0, -6.0);
   public static final Vec3 THROW_OFFSET_U = new Vec3(9.0, 1.0, 5.0);
   public static final Vec3 PLAYER_RELEASE_OFFSET = new Vec3(0.0, -1.0, -4.0);
   public static final Vec3 LEFT_GUARD_RELEASE_OFFSET = new Vec3(1.0, -1.0, -3.0);
   public static final Vec3 RIGHT_GUARD_RELEASE_OFFSET = new Vec3(-1.0, -1.0, -3.0);
   public static final Vec3 BREEDING_OFFSET_YAW_NEG90 = new Vec3(6.0, -1.0, -3.0);
   static final Vector2f GOBLIN_HITBOX_SIZE = new Vector2f(0.5F, 0.99F);
   static final HashSet<Item> GOLD_ITEMS = new HashSet<>(
      Arrays.asList(
         Items.GOLDEN_HOE,
         Items.GOLDEN_HORSE_ARMOR,
         Items.GOLD_INGOT,
         Items.GOLDEN_APPLE,
         Items.GOLDEN_AXE,
         Items.GOLDEN_SHOVEL,
         Items.GOLDEN_PICKAXE,
         Items.GOLDEN_SWORD,
         Items.GOLDEN_CARROT,
         Items.GOLDEN_HELMET,
         Items.GOLDEN_BOOTS,
         Items.GOLDEN_CHESTPLATE,
         Items.GOLDEN_LEGGINGS,
         Items.GOLD_INGOT,
         Items.GOLD_NUGGET,
         Items.GOLD_BLOCK,
         Items.GOLD_ORE
      )
   );
   public static final EntityDataAccessor<String> OWNER_UUID = SynchedEntityData.defineId(GoblinEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<String> QUEEN_ID = SynchedEntityData.defineId(GoblinEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<ItemStack> STOLEN_ITEM = SynchedEntityData.defineId(GoblinEntity.class, EntityDataSerializers.ITEM_STACK);
   public static final EntityDataAccessor<Boolean> IS_TAMED = SynchedEntityData.defineId(GoblinEntity.class, EntityDataSerializers.BOOLEAN);
   public static final EntityDataAccessor<Boolean> IS_QUEEN_PREGNANT = SynchedEntityData.defineId(GoblinEntity.class, EntityDataSerializers.BOOLEAN);
   public boolean isQueen = false;
   public float throneYaw = 0.0F;
   public long impregnationTick = -1L;
   public Vec3 thronePos = Vec3.ZERO;
   List<UUID> guardUUIDs = new ArrayList<>();
   int robTicks = 31520;
   int pickUpCountdown = -1;
   public int throwProgress = -1;
   boolean physicsResetDone = false;
   BlockPos guardPost = null;
   int guardPostTicks = 0;
   int standUpTicks = 0;
   int throwTickCount = 0;
   int breedingPlacementTicks = -1;
   int jumpTicks = 0;
   long lastPregnantNoticeTick = 0L;
   List<GoblinEntity> guardGoblins = new ArrayList<>();
   int paizuriStartTimer = -1;
   int nelsonStartTimer = -1;
   Action previousAction = null;
   public float fadeAlpha = 1.0F;
   int throwCooldown = -1;

   public GoblinEntity(EntityType<? extends GoblinEntity> type, Level world) {
      super(type, world);
      this.setSize(GOBLIN_HITBOX_SIZE.x, GOBLIN_HITBOX_SIZE.y);
   }

   public GoblinEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.GOBLIN.get(), world);
   }

   public GoblinEntity(Level world, @Nonnull String girlId, int modelPartIndex) {
      this(world);
      this.entityDataManager.set(QUEEN_ID, girlId);
      this.entityDataManager.set(APPEARANCE_DNA, this.buildModelCodeDNA(new StringBuilder(), modelPartIndex));
   }

   public GoblinEntity(Level world, boolean isThrown, float yaw, Vec3 pos) {
      this(world);
      if (isThrown) {
         this.entityDataManager.set(APPEARANCE_DNA, this.buildModelCodeDNA(new StringBuilder()));
         this.throneYaw = yaw;
         this.thronePos = pos;
         this.isQueen = true;
         this.setTargetPosition(pos);
         this.setYawRotation(yaw);
         this.setCurrentAction(Action.SIT);
         this.setAnchored(true);
         this.setPosition(pos.x, pos.y, pos.z);
      }
   }

   /// 1.12 had no `applyEntityAttributes` override here.
   public static AttributeSupplier.Builder createAttributes() {
      return AbstractNpcOnlyEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 12.0);   // small and quick, not tough (a player has 20)
   }

   @Override
   public void reinitTasks() {
      super.reinitTasks();
      this.setOwnerUUID(null);
      this.noPhysics = false;
      this.setNoGravity(false);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      EyeColor color = EyeColor.values()[this.getRNG().nextInt(EyeColor.values().length)];
      Vec3i rgb = color.getColor();
      this.entityDataManager.register(ACTION_TARGET_POS, new BlockPos(rgb.getX(), rgb.getY(), rgb.getZ()));
      this.entityDataManager.register(CURRENT_ACTION, DEFAULT_BODY_COLOR.name());
      this.entityDataManager.register(OWNER_UUID, "");
      this.entityDataManager.register(QUEEN_ID, "");
      this.entityDataManager.register(STOLEN_ITEM, ItemStack.EMPTY);
      this.entityDataManager.register(IS_TAMED, false);
      this.entityDataManager.register(IS_QUEEN_PREGNANT, false);
   }

   @Override
   protected void clearBoneColors() {
      // only reached on the client (AbstractNpcOnlyEntity.tickClientDataCheck)
      PortFamilyCClient.clearRenderCache();
   }

   @Override
   public void setDead() {
      super.setDead();
      this.setOwnerUUID(null);
      if (!this.world.isClientSide()) {
         ItemStack heldItem = this.entityDataManager.get(STOLEN_ITEM);
         if (!heldItem.isEmpty()) {
            ItemEntity item = new ItemEntity(this.world, this.getX(), this.getY(), this.getZ(), heldItem);
            this.world.addFreshEntity(item);
         }
      }
   }

   /**
    * CLIENT: action dispatch from the goblin's GUI — {@code take ur stuff
    * back} starts the throw, {@code use her} binds the acting player as the
    * throw/pickup target.
    */
   @Override
   public void doAction(String action, UUID uuid) {
      if ("take ur stuff back".equals(action)) {
         this.setCurrentAction(Action.START_THROWING);
      }

      if ("use her".equals(action)) {
         this.setThrowTarget(uuid);
      }
   }

   /**
    * CLIENT: arms the "use her" timer ({@code paizuriStartTimer} = 0) — after 15 ticks the
    * paizuri scene starts (see {@link #handleHoldTick()}).
    */
   /// Client only (called from the client GUIs).
   public void setThrowTarget(UUID uuid) {
      this.paizuriStartTimer = 0;
      SceneFadeOverlay.enableInteraction();
      HandlePlayerMovement.setMovementLock(false);
      this.setInteractionPlayerUUID(uuid);
   }

   /**
    * CLIENT: arms the nelson "pickup" timer ({@code nelsonStartTimer} = 0) — after 15 ticks
    * the nelson scene starts (see {@link #tickNelsonStartTimer()}).
    */
   /// Client only (called from the client GUIs).
   public void setPickupTarget(UUID uuid) {
      this.nelsonStartTimer = 0;
      SceneFadeOverlay.enableInteraction();
      HandlePlayerMovement.setMovementLock(false);
      this.setInteractionPlayerUUID(uuid);
   }

   @Override
   public String getDisplayNameText() {
      return "Goblin";
   }

   /// Old `getEyeHeight()` override.
   @Override
   public float portEyeHeight() {
      return 0.75F;
   }

   @Override
   public float getScaleFactor() {
      return 0.1F;
   }

   @Override
   public void setOwnerUUID(UUID uuid) {
      if (uuid == null) {
         this.entityDataManager.set(OWNER_UUID, "");
      } else {
         this.entityDataManager.set(OWNER_UUID, uuid.toString());
      }
   }

   @Nullable
   @Override
   public UUID getOwnerUUID() {
      String ownerStr = this.entityDataManager.get(OWNER_UUID);
      if ("".equals(ownerStr)) {
         return null;
      }

      try {
         return UUID.fromString(this.entityDataManager.get(OWNER_UUID));
      } catch (Exception ex) {
         ex.printStackTrace();
         return null;
      }
   }

   @Override
   public int getHeldPlayerDistance() {
      return this.pickUpCountdown;
   }

   @Override
   public void setHeldPlayerDistance(int distance) {
      this.pickUpCountdown = distance;
   }

   @Override
   protected String buildModelCodeDNA(StringBuilder builder) {
      appendPaddedNumber(builder, 3);
      appendPaddedNumber(builder, 2);
      appendPaddedNumber(builder, 2);
      appendPaddedNumber(builder, 8);
      appendPaddedNumber(builder, 8);
      appendPaddedNumber(builder, 5);
      appendPaddedNumber(builder, HairColor.values().length - 1);
      appendPaddedNumber(builder, SkinColor.values().length - 1);
      appendPaddedNumber(builder, EyeColor.values().length - 1);
      appendPaddedNumber(builder, 0);
      return builder.toString();
   }

   @Override
   public ArrayList<Integer> getCustomPartIdList() {
      return new ArrayList<Integer>() {
         {
            this.add(4);
            this.add(3);
            this.add(3);
            this.add(16);
            this.add(16);
            this.add(6);
            this.add(HairColor.values().length);
            this.add(SkinColor.values().length);
            this.add(EyeColor.values().length);
         }
      };
   }

   @Override
   public List<Integer> getCustomPartExtraIdList() {
      return Collections.singletonList(2);
   }

   @Override
   public Point2D getModelPartByIndex(int index) {
      switch (index) {
         case 0:
            return new Point2D(40, 130);
         case 1:
            return new Point2D(60, 130);
         case 2:
            return new Point2D(80, 130);
         case 3:
            return new Point2D(100, 130);
         case 4:
            return new Point2D(120, 130);
         case 5:
            return new Point2D(140, 130);
         case 6:
            return new Point2D(160, 130);
         case 7:
            return new Point2D(180, 130);
         case 8:
            return new Point2D(200, 0);
         case 9:
            return new Point2D(200, 130);
         default:
            return Point2D.ZERO;
      }
   }

   @Override
   public void setCustomPartList(List<Integer> parts) {
      StringBuilder builder = new StringBuilder();

      for (int partId : parts) {
         appendPaddedNumber(builder, partId);
      }

      appendPaddedNumber(builder, Integer.parseInt(getModelCodeParts(this)[9]));
      this.entityDataManager.set(APPEARANCE_DNA, builder.toString());
      if (PortSide.isClientDist()) {   // (was `Main.proxy instanceof ClientProxy`: the same, without loading ClientProxy on a server)
         PortFamilyCClient.clearRenderCache();
      }
   }

   void updateModelCodeDNA() {
      if (this.customPartsData != null) {
         StringBuilder builder = new StringBuilder();

         for (Entry entry : this.customPartsData) {
            int partId = (Integer)((Entry)entry.getValue()).getValue();
            appendPaddedNumber(builder, partId);
         }

         appendPaddedNumber(builder, Integer.parseInt(getModelCodeParts(this)[9]));
         this.entityDataManager.set(APPEARANCE_DNA, builder.toString());
         // 1.12 cleared the (client) render cache from both sides; a dedicated server has none
         if (PortSide.isClientDist()) {
            PortFamilyCClient.clearRenderCache();
         }
      }
   }

   protected String buildModelCodeDNA(StringBuilder builder, int partIndex) {
      appendPaddedNumber(builder, 3);
      appendPaddedNumber(builder, 2);
      appendPaddedNumber(builder, 2);
      appendPaddedNumber(builder, 7);
      appendPaddedNumber(builder, 7);
      appendPaddedNumber(builder, 5);
      appendPaddedNumber(builder, HairColor.values().length - 1);
      appendPaddedNumber(builder, partIndex);
      appendPaddedNumber(builder, EyeColor.values().length - 1);
      appendPaddedNumber(builder, 0);
      return builder.toString();
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putString("bodyColor", this.entityDataManager.get(CURRENT_ACTION));
      nbt.putInt("eyeColorX", this.entityDataManager.get(ACTION_TARGET_POS).getX());
      nbt.putInt("eyeColorY", this.entityDataManager.get(ACTION_TARGET_POS).getY());
      nbt.putInt("eyeColorZ", this.entityDataManager.get(ACTION_TARGET_POS).getZ());
      nbt.putString("model", this.entityDataManager.get(APPEARANCE_DNA));
      nbt.putString("girlID", this.entityDataManager.get(GIRL_ID));
      nbt.putString("queen", this.entityDataManager.get(QUEEN_ID));
      nbt.putBoolean("isQueen", this.isQueen);
      nbt.putBoolean("isTamed", this.entityDataManager.get(IS_TAMED));
      nbt.putInt("robTicks", this.robTicks);
      if (this.isQueen) {
         nbt.putBoolean("preggo", this.entityDataManager.get(IS_QUEEN_PREGNANT));
         nbt.putFloat("throneRot", this.throneYaw);
         nbt.putDouble("thronePosX", this.thronePos.x);
         nbt.putDouble("thronePosY", this.thronePos.y);
         nbt.putDouble("thronePosZ", this.thronePos.z);
         nbt.putLong("impregnationTick", this.impregnationTick);

         for (int i = 0; i < this.guardUUIDs.size(); i++) {
            nbt.putString("guard" + i, this.guardUUIDs.get(i).toString());
         }
      }
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.isQueen = nbt.getBooleanOr("isQueen", false);
      this.entityDataManager.set(APPEARANCE_DNA, nbt.getStringOr("model", ""));
      this.entityDataManager.set(CURRENT_ACTION, nbt.getStringOr("bodyColor", ""));
      String[] parts = getModelCodeParts(this);
      if (Integer.parseInt(parts[3]) > 7 || Integer.parseInt(parts[4]) > 7) {
         this.entityDataManager.set(APPEARANCE_DNA, this.buildModelCodeDNA(new StringBuilder(), this.getModelPartIndex()));
         Main.LOGGER.info("updated an old Goblin");
      }

      this.entityDataManager.set(ACTION_TARGET_POS, new BlockPos(nbt.getIntOr("eyeColorX", 0), nbt.getIntOr("eyeColorY", 0), nbt.getIntOr("eyeColorZ", 0)));
      this.entityDataManager.set(GIRL_ID, nbt.getStringOr("girlID", ""));
      this.entityDataManager.set(QUEEN_ID, nbt.getStringOr("queen", ""));
      this.entityDataManager.set(IS_TAMED, nbt.getBooleanOr("isTamed", false));
      this.robTicks = nbt.getIntOr("robTicks", 0);
      if (this.isQueen) {
         this.throneYaw = nbt.getFloatOr("throneRot", 0.0F);
         this.thronePos = new Vec3(nbt.getDoubleOr("thronePosX", 0.0), nbt.getDoubleOr("thronePosY", 0.0), nbt.getDoubleOr("thronePosZ", 0.0));

         for (int i = 0; !"".equals(nbt.getStringOr("guard" + i, "")); i++) {
            this.guardUUIDs.add(UUID.fromString(nbt.getStringOr("guard" + i, "")));
         }

         this.entityDataManager.set(IS_QUEEN_PREGNANT, nbt.getBooleanOr("preggo", false));
         this.impregnationTick = nbt.getLongOr("impregnationTick", 0L);
      }
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (this.world.isClientSide()) {
         return true;
      }

      if (this.isQueen) {
         return true;
      }

      if (this.getCurrentAction() == Action.RUN) {
         if (this.getDistance(player) > 3.5) {
            player.sendOverlayMessage(Component.literal("get a bit closer..."));
         } else {
            this.setTargetPosition(player.position());
            this.setYawRotation(player.getYRot());
            this.setCurrentAction(Action.CATCH);
            this.entityDataManager.set(GIRL_HAND_STATES, "bj");
            this.setOwnerUUID(player.getUUID());
            this.setInteractionPlayerUUID(player.getUUID());
            this.getNavigator().stop();
            this.setDeltaMovement(0.0, 0.0, 0.0);
         }

         return true;
      } else {
         if (hasGoblinWithUUID(player.getUUID())) {
            player.sendOverlayMessage(Component.literal("you are already carrying a Goblin"));
         } else {
            this.setOwnerUUID(player.getUUID());
            this.setCurrentAction(Action.PICK_UP);
            this.pickUpCountdown = 45;
            this.setAnchored(false);
            this.entityDataManager.set(IS_TAMED, true);
            this.getNavigator().stop();
         }

         return true;
      }
   }

   public static boolean hasGoblinWithUUID(UUID uuid) {
      if (uuid == null) {
         return false;
      }

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList()) {
            if (girl instanceof IGoblin && !girl.world.isClientSide() && !girl.isDead()) {
               UUID candidateUuid = ((IGoblin)girl).getOwnerUUID();
               // WILD/unowned goblins have a null owner; the QUERY uuid is the
               // receiver so a null candidate just fails the match (no NPE).
               // (Original bytecode: var0.equals(var3) — query first. The rename
               // swapped the operands, NPEing on every unowned goblin.)
               if (uuid.equals(candidateUuid)) {
                  return true;
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }

      return false;
   }

   @Override
   protected void initEntityAI() {
      this.watchClosestGirlGoal = new WatchClosestGirlGoal(this, Player.class, 2.0F, 1.0F);
      this.tasks.addTask(0, new FloatGoal(this));
      this.tasks.addTask(3, new DoorInteractAiGoal(this));
      this.tasks.addTask(5, this.watchClosestGirlGoal);
   }

   /**
    * BOTH sides, every AI tick: dispatches every goblin subsystem —
    * gravity/despawn guard, pickup glue, throw progression, queen AI
    * (steal/breeding), held-state guarding, cooldowns and particle cycles.
    * Ordering is significant; see the individual handlers.
    */
   @Override
   public void updateAITasks() {
      super.updateAITasks();
      GoblinThrow.handleGravity(this);
      handlePickUpState(this);
      GoblinThrow.handleThrowState(this);
      GoblinWild.tickGoldTheft(this);
      GoblinWild.fleeFromNearestPlayer(this);
      GoblinWild.catchPlayerInThroneZone(this);
      GoblinThrow.handleJumpThrow(this);
      GoblinThrow.handleHoldCooldown(this);
      GoblinThrow.handleThrowCooldown(this);
      GoblinThrow.handleHeldParticles(this);
      GoblinThrow.handleHeldThrow(this);
      GoblinThrow.handleThrownLand(this);
      GoblinThrow.handleStandUp(this);
      GoblinThrow.handleHeldState(this);
   }

   /// Goblins don't shove the player (the queen and her guards crowd around him in the lair and pushed him away);
   /// 26.3 pushes the local player on the client only, so goblins skip their push there (from the 1.21.1 port
   /// PooPooWumboDoodyCraft).
   @Override
   protected void pushEntities() {
      if (this.level().isClientSide()) {
         return;
      }

      super.pushEntities();
   }

   @Override
   public boolean canBeCollidedWith() {
      Action action = this.getCurrentAction();
      if (action == Action.THROWN) {
         return false;
      } else if (action == Action.RUN) {
         return super.canBeCollidedWith();
      } else if (action == Action.AWAIT_PICK_UP) {
         return super.canBeCollidedWith();
      } else if (this.getOwnerUUID() != null) {
         return false;
      } else {
         return action != Action.NULL ? false : super.canBeCollidedWith();
      }
   }

   void handleGoblinOwner(Player player) {
      Vec3 headPos = new Vec3(player.getX(), player.getY() + player.getEyeHeight(), player.getZ());
      Vec3 eyePos = new Vec3(this.getX(), this.getY() + this.getEyeHeight(), this.getZ());
      double dist = eyePos.distanceTo(headPos);
      double heightDiff = headPos.y - eyePos.y;
      this.setXRot((float)(-(Math.sin(heightDiff / dist) * (180.0 / Math.PI))));
   }

   @Override
   public void setThrowTickCount(int tickCount) {
      this.throwTickCount = tickCount;
   }

   @Override
   public int getThrowTickCount() {
      return this.throwTickCount;
   }

   public static Vec3 rotateVectorYaw(Vec3 vec, float yaw) {
      return rotateVectorPitchYaw(vec, 0.0F, yaw);
   }

   public static Vec3 rotateVectorPitchYaw(Vec3 vec, float pitch, float yaw) {
      Vec3 rotated = new Vec3(
         vec.x,
         vec.y * Math.cos(pitch * (Math.PI / 180.0)) - vec.z * Math.sin(pitch * (Math.PI / 180.0)),
         vec.y * Math.sin(pitch * (Math.PI / 180.0)) + vec.z * Math.cos(pitch * (Math.PI / 180.0))
      );
      return new Vec3(
         -Math.sin((yaw + 90.0F) * (Math.PI / 180.0)) * rotated.x - Math.sin(yaw * (Math.PI / 180.0)) * rotated.z,
         rotated.y,
         Math.cos((yaw + 90.0F) * (Math.PI / 180.0)) * rotated.x + Math.cos(yaw * (Math.PI / 180.0)) * rotated.z
      );
   }

   /**
    * SERVER: the queen catches a player who stepped into her throw zone
    * ({@link #catchPlayerInThroneZone()}; the auto test calls it directly): she and her
    * two guards jump at him (JUMP_0/1/2), {@link #handleJumpThrow()} then
    * starts their breeding scene files.
    */
   public void startBreeding(Player player) {
      UUID uuid = player.getUUID();
      Vec3 pos = player.position();
      float yaw = player.getYRot() + 180.0F;
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), (ServerPlayer)player);
      this.setInteractionPlayerUUID(uuid);
      this.setCurrentAction(Action.JUMP_0);
      this.setTargetPosition(pos);
      this.setYawRotation(yaw);
      this.setAnchored(true);
      List goblins = GoblinWild.getOrRespawnGuards(this);
      if (goblins.size() > 0) {
         GoblinEntity goblin = (GoblinEntity)goblins.get(0);
         goblin.setInteractionPlayerUUID(uuid);
         goblin.setCurrentAction(Action.JUMP_1);
         goblin.setTargetPosition(pos);
         goblin.setYawRotation(yaw);
         goblin.setAnchored(true);
         if (goblins.size() > 1) {
            GoblinEntity goblin2 = (GoblinEntity)goblins.get(1);
            goblin2.setInteractionPlayerUUID(uuid);
            goblin2.setCurrentAction(Action.JUMP_2);
            goblin2.setTargetPosition(pos);
            goblin2.setYawRotation(yaw);
            goblin2.setAnchored(true);
         }
      }
   }

   /// SERVER: the throw, at once: his arm swings (vanilla) and she flies off from his eyes the way he looks, a real
   /// flying goblin in her `thrown` pose, then lands ([#handleThrownLand]: up again, or gone if she was a thief). It was
   /// 1.12's 39 tick throw: drawn at his camera with her body bone carried along the flight, which in this port showed
   /// nothing during the wind up and then a goblin stuck to the camera.
   void launch() {
      Player owner = this.getOwnerUUID() == null ? null : this.world.getPlayerByUUID(this.getOwnerUUID());
      if (owner != null) {
         owner.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
      }

      Vec3 pos = getGoblinThrowPos(this);
      float pitch = getGoblinThrowHeight(this);
      float yaw = getGoblinThrowDistance(this);
      Vec3 velocity = rotateVectorPitchYaw(new Vec3(0.0, 0.0, 1.5), pitch, yaw);
      this.setThrowProgress(-1);
      this.setInteractionPlayerUUID(null);
      this.setOwnerUUID(null);
      this.noPhysics = false;
      this.setNoGravity(false);
      this.setAnchored(false);
      this.setPositionAndUpdate(pos.x, pos.y, pos.z);
      this.setDeltaMovement(velocity.x, velocity.y, velocity.z);
      this.needsSync = true;   // the velocity reaches the clients
      this.setYawRotation(yaw);
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      super.setCurrentAction(Action.THROWN);
   }

   public static Vec3 getGoblinThrowPos(BaseGirlEntity girl) {
      IGoblin goblin = (IGoblin)girl;
      UUID uuid = goblin.getOwnerUUID();
      if (uuid == null) {
         return girl.getPositionVector();
      }

      Player player = girl.world.getPlayerByUUID(uuid);
      return player == null
         ? girl.getPositionVector()
         : player.position().add(0.0, player.getEyeHeight(), 0.0).add(rotateVectorPitchYaw(new Vec3(0.4F, 0.0, 0.0), getGoblinThrowHeight(girl), getGoblinThrowDistance(girl)));
   }

   public static float getGoblinThrowDistance(BaseGirlEntity girl) {
      IGoblin goblin = (IGoblin)girl;
      UUID uuid = goblin.getOwnerUUID();
      if (uuid == null) {
         return 0.0F;
      }

      Player player = girl.world.getPlayerByUUID(uuid);
      return player == null ? 0.0F : player.yHeadRot;
   }

   public static float getGoblinThrowHeight(BaseGirlEntity girl) {
      IGoblin goblin = (IGoblin)girl;
      UUID uuid = goblin.getOwnerUUID();
      if (uuid == null) {
         return 0.0F;
      }

      Player player = girl.world.getPlayerByUUID(uuid);
      return player == null ? 0.0F : player.getXRot();
   }

   /// Old `jump()`.
   @Override
   public void jumpFromGround() {
      if (this.getCurrentAction() != Action.RUN || GoblinWild.hasValidPath(this)) {
         super.jumpFromGround();
      }
   }

   int getModelPartIndex() {
      return Integer.parseInt(getModelCodeParts(this)[7]);
   }

   @Override
   public void onUpdate() {
      this.updateModelCodeDNA();
      handleGoblinThrowAction(this);
      GoblinThrow.updateThrowProgress(this);
      if (this.getOwnerUUID() != null) {
         // old `inPortal = false`
         this.portalProcess = null;
      }

      super.onUpdate();
      GoblinThrow.handleShoulderIdle(this);
      GoblinThrow.tickThrownFadeOut(this);
      this.tickVanishFade();
      if (this.world.isClientSide()) {
         GoblinThrow.tickRide(this);
         GoblinThrow.handleHoldTick(this);
         GoblinWild.tickNelsonStartTimer(this);
         if (this.getOwnerUUID() != null) {
            this.noPhysics = true;
         }
      }
   }

   @Override
   public Action getPreviousAction() {
      return this.previousAction;
   }

   @Override
   public void setPreviousAction(Action action) {
      this.previousAction = action;
   }

   @Override
   public void setThrowProgress(int progress) {
      this.throwProgress = progress;
   }

   @Override
   public int getThrowProgress() {
      return this.throwProgress;
   }

   public static void handleGoblinThrowAction(BaseGirlEntity girl) {
      Action action = girl.getCurrentAction();
      IGoblin goblin = (IGoblin)girl;
      if (goblin.getPreviousAction() != Action.START_THROWING && action == Action.START_THROWING) {
         goblin.setThrowProgress(0);
      }

      goblin.setPreviousAction(action);
   }

   @Override
   public void setFire(int seconds) {
      if (this.getOwnerUUID() == null) {
         super.setFire(seconds);
      }
   }

   void tickVanishFade() {
      if (this.getCurrentAction() == Action.VANISH) {
         this.fadeAlpha -= 0.05F;
         if (!(this.fadeAlpha > 0.0F)) {
            this.discard();
         }
      }
   }

   /**
    * SERVER: the goblin state machine core — guards the cum actions
    * (paizuri/nelson/breeding), and on the server fires the per-action setup
    * hooks (START_THROWING returns the stolen item, PAIZURI_START/
    * NELSON_INTRO position the player, BREEDING_CUM_0 marks pregnant and
    * arms the release cooldown, NELSON_CUM toggles the pregnancy flag, and
    * leaving PAIZURI_CUM runs {@link #endPaizuriScene()}).
    */
   @Override
   public void setCurrentAction(Action action) {
      Action currentAction = this.getCurrentAction();
      if (!this.scenes().blocks(action)) {
         if (action == Action.START_THROWING && !this.world.isClientSide()) {
            this.setInteractionPlayerUUID(this.getOwnerUUID());
            GoblinWild.returnStolenItem(this);
            this.launch();
            return;
         }

         if (action == Action.PAIZURI_START && !this.world.isClientSide()) {
            this.handlePlayerInteract();
         }

         if (action == Action.NELSON_INTRO && !this.world.isClientSide()) {
            this.handlePlayerLook();
         }

         if (this.getCurrentAction() == Action.PAIZURI_CUM && action == Action.NULL && !this.world.isClientSide()) {
            this.endPaizuriScene();
         }

         if (action == Action.BREEDING_CUM_0) {
            this.entityDataManager.set(IS_QUEEN_PREGNANT, true);
            this.impregnationTick = this.world.getGameTime();
            this.lastPregnantNoticeTick = this.world.getGameTime();
         }

         if (action == Action.BREEDING_CUM_0) {
            this.throwCooldown = 0;
         }

         if (action == Action.NELSON_CUM) {
            this.entityDataManager.set(IS_QUEEN_PREGNANT, true);
         }

         if (currentAction == Action.NELSON_CUM && action != Action.NELSON_CUM) {
            this.entityDataManager.set(IS_QUEEN_PREGNANT, false);
         }

         super.setCurrentAction(action);
      }
   }

   /**
    * SERVER: paizuri scene teardown — resets the bound player, unbinds,
    * un-anchors, restores physics, drops the stolen item and (untamed) sends
    * her home and despawns her.
    */
   void endPaizuriScene() {
      Player player = this.interactionPlayer();
      if (player != null) {
         ResetGirlPacket.Handler.resetGirls((ServerPlayer)player);
      }

      this.setInteractionPlayerUUID(null);
      this.setAnchored(false);
      this.noPhysics = false;
      this.setNoGravity(false);
      this.entityDataManager.set(STOLEN_ITEM, ItemStack.EMPTY);
      if (!this.entityDataManager.get(IS_TAMED)) {
         this.setPositionAndUpdate(this.homePos.x, this.homePos.y, this.homePos.z);
         this.discard();
      }
   }

   void handlePlayerLook() {
      Player player = this.interactionPlayer();
      if (player != null) {
         this.setOwnerUUID(null);
         this.setTargetPosition(player.position());
         this.setYawRotation(player.getYRot());
         this.setAnchored(true);
         this.noPhysics = true;
         this.setNoGravity(true);
         player.setNoGravity(true);
         player.noPhysics = true;
         this.setInteractionPlayerUUID(player.getUUID());
      }
   }

   void handlePlayerInteract() {
      Player player = this.interactionPlayer();
      if (player != null) {
         this.setOwnerUUID(null);
         this.setTargetPosition(player.position());
         this.setYawRotation(player.getYRot() + 180.0F);
         this.setAnchored(true);
         this.noPhysics = true;
         this.setNoGravity(true);
         player.setNoGravity(true);
         player.noPhysics = true;
         this.setInteractionPlayerUUID(player.getUUID());
         player.teleportTo(player.getX(), player.getY() - 0.5, player.getZ());
         player.setXRot(70.0F);
         player.xRotO = 70.0F;
      }
   }

   /**
    * SERVER: pickup glue — while PICK_UP with a bound owner, sticks the goblin
    * to the owner's position, counts down {@code pickUpCountdown} (45) and reaches
    * SHOULDER_IDLE (noClip) at 0. Falls back to NULL when the owner vanishes
    * or exceeds 10 blocks.
    */
   public static void handlePickUpState(BaseGirlEntity girl) {
      if (girl.getCurrentAction() == Action.PICK_UP) {
         IGoblin goblin = (IGoblin)girl;
         UUID uuid = goblin.getOwnerUUID();
         if (uuid == null) {
            goblin.setHeldPlayerDistance(-1);
            girl.setCurrentAction(Action.NULL);
            goblin.setOwnerUUID(null);
         } else {
            Player player = girl.world.getPlayerByUUID(uuid);
            if (player == null) {
               goblin.setHeldPlayerDistance(-1);
               girl.setCurrentAction(Action.NULL);
               goblin.setOwnerUUID(null);
            } else {
               girl.setPosition(player.getX(), player.getY(), player.getZ());
               if (girl.getPositionVector().distanceTo(player.position()) > 10.0) {
                  goblin.setHeldPlayerDistance(-1);
                  girl.setCurrentAction(Action.NULL);
                  goblin.setOwnerUUID(null);
               } else {
                  int distance = goblin.getHeldPlayerDistance() - 1;
                  goblin.setHeldPlayerDistance(distance);
                  if (distance == 0) {
                     girl.setCurrentAction(Action.SHOULDER_IDLE);
                     girl.noPhysics = true;
                  }
               }
            }
         }
      }
   }

   /// Client only.
   @Override
   public boolean shouldRenderNameTag() {
      if (this.getCurrentAction() != Action.NULL) {
         return false;
      } else if (this.getOwnerUUID() != null) {
         return false;
      } else {
         return !this.entityDataManager.get(IS_TAMED) && !PortFamilyCClient.canLocalPlayerSee(this) ? false : this.getOwnerUUID() == null;
      }
   }

   // --- riding his shoulder: springs (CLIENT) ---------------------------------------------------------------------

   /// Her ride on his shoulder as three damped springs, pushed by how he moves (CLIENT, each tick; the renderer adds
   /// them to her bones, `GoblinRenderer#applyRide`): `bounce` (px, up) - his jumps, landings and steps toss her;
   /// `pitch` (degrees) - speeding up tips her back, stopping forward; `roll` (degrees) - strafing and turning swing
   /// her out to the side. `ride*Old` are last tick's values (interpolated by the renderer).
   public float rideBounce;
   public float rideBounceOld;
   public float ridePitch;
   public float ridePitchOld;
   public float rideRoll;
   public float rideRollOld;
   float rideBounceSpeed;
   float ridePitchSpeed;
   float rideRollSpeed;
   Vec3 rideLastMove;
   float rideLastYaw;
   double rideStep;
   static final float RIDE_STIFFNESS = 0.2F;
   static final float RIDE_DAMPING = 0.22F;

   /// CLIENT, `hook` effects of her scene files (`data/goonercraft/scenes/goblin`).
   @Override
   protected void onSceneHook(String hook) {
      if ("look_down".equals(hook) && this.isControlledByLocalPlayer()) {
         PortFamilyCClient.setLocalPitch(70.0F);
      } else if ("scene_over".equals(hook) && this.clientRunsScene()) {
         this.setCurrentAction(Action.NULL);
      } else if ("breeding_cam_front".equals(hook) && this.isControlledByLocalPlayer()) {
         PortFamilyCClient.setLocalRotation(this.getYawRotation() + 180.0F, -15.0F, true);
         PortFamilyCClient.setThirdPersonView(0);
      } else if ("breeding_cam_side".equals(hook) && this.isControlledByLocalPlayer()) {
         PortFamilyCClient.setThirdPersonView(2);
         PortFamilyCClient.setLocalRotation(this.getYawRotation() - 120.0F, -30.0F, false);
      } else if ("restart_loop".equals(hook) && this.clientRunsScene()) {   // (server scenes: the server restarts it on every client)
         this.actionController.tickOffset = 0.0;
      }
   }

   /// SERVER, server scenes: `scene_over` (her action back to NULL) and `restart_loop` (her loop starts over, on her
   /// step clock and every client). Her camera hooks stay on the partner's client.
   @Override
   protected void onServerSceneHook(String hook) {
      if ("scene_over".equals(hook)) {
         this.setCurrentAction(Action.NULL);
      } else if ("restart_loop".equals(hook)) {
         this.scenes().restartLoop();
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

   public boolean isBlockAboveSolid() {
      // old `!block.isPassable(world, pos)` (= the block's material blocks movement)
      BlockState state = this.world.getBlockState(this.getPosition().offset(0, 1, 0));
      return state.isSolid();
   }

   @Override
   public void fall(float distance, float multiplier) {
      Action action = this.getCurrentAction();
      if (action != Action.THROWN && action != Action.START_THROWING) {
         super.fall(distance, multiplier);
      }
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      return GoblinAnimations.predicate(this, event);
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      GoblinAnimations.registerControllers(this, data);
   }
}
