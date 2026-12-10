package com.goonercraft.entity;

import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.util.SoundHandler;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animation.object.PlayState;

/// Amber, the archer of the birch woods (ROADMAP: Amber): orange hair with a white flower, freckles; on Jenny's rig
/// from the Amber Green skin (tools/amber_import.py). She keeps her hunting camp in Birch Forests
/// (worldgen.ConfigWorldGenHandler, tools/amber_camp.py) and shoots the hostile mobs that come near ([#AIMING]): that
/// is usually how you meet her. Her scenes are scene files (`data/goonercraft/scenes/amber/`): a handjob, standing
/// sex with her leg on your shoulder, and doggy on a bed (BedSceneGirlEntity). Jenny's voice (the packs bring none).
/// Name, animation group and prices: `data/goonercraft/characters/amber.json`.
/// She comes with you like Jenny ([Companion]: follow me, go home, her equipment menu with armor, a bow and a quiver),
/// but she only ever starts with a bow: [com.goonercraft.entity.ai.ArcherFollowGoal] has her shoot from where she stands.
public class AmberEntity extends BedSceneGirlEntity implements Companion {
   /// She has her bow out at a mob (her archer stance, `bowrelease` held between shots).
   public static final EntityDataAccessor<Boolean> AIMING = SynchedEntityData.defineId(AmberEntity.class, EntityDataSerializers.BOOLEAN);
   /// She is drawing the string ([#DRAW_TICKS], `bowdraw`); the arrow flies when it ends (`bowrelease` follows).
   public static final EntityDataAccessor<Boolean> DRAWING = SynchedEntityData.defineId(AmberEntity.class, EntityDataSerializers.BOOLEAN);
   /// Arrows in her quiver when she first appears (the camp archer before you meet her never runs out).
   static final int START_ARROWS = 32;
   /// How far she spots and shoots hostile mobs.
   static final double RANGE = 18.0;
   /// Ticks she draws before the arrow flies, and rests between shots.
   static final int DRAW_TICKS = 22;
   static final int COOLDOWN_TICKS = 18;

   /// CLIENT: the eye his finish hit in her handjob (1 left, 2 right; 0 none), shut from `cumEyeFrom` to
   /// `cumEyeUntil` (game time).
   int cumEye;
   long cumEyeFrom;
   long cumEyeUntil;
   /// CLIENT: until when (game time) she takes it with both eyes shut and her mouth open.
   long facialUntil;

   /// SERVER: the mob she is shooting at on her own (no master), how long she has drawn, the rest left.
   Monster target;
   int draw;
   int cooldown;
   /// Her gear, laid out like Jenny's ([Companion]); a bow and a quiver of arrows to start with, nothing else.
   public final PortItemStackHandler inventory = new PortItemStackHandler(AbstractGirlNpcEntity.ARROW_SLOT + 1) {
      @Override
      public boolean isValid(int index, net.neoforged.neoforge.transfer.item.ItemResource resource) {
         return !AbstractGirlNpcEntity.isTrophySlot(index) || AbstractGirlNpcEntity.isTrophy(resource.toStack());
      }

      @Override
      public boolean isItemValid(int slot, ItemStack stack) {
         return !AbstractGirlNpcEntity.isTrophySlot(slot) || AbstractGirlNpcEntity.isTrophy(stack);
      }
   };
   /// At 0 HP with a master she is down until healed (GirlFollowGoal.DownedEvents).
   boolean downed;
   /// CLIENT: the game time her current draw began (for the bow's pull on her model), -1 when not drawing.
   long drawStartedAt = -1;

   public AmberEntity(EntityType<? extends AmberEntity> type, Level world) {
      super(type, world);
      this.setSize(0.49F, 1.95F);
      this.inventory.setStackInSlot(1, new ItemStack(Items.BOW));
      this.inventory.setStackInSlot(AbstractGirlNpcEntity.ARROW_SLOT, new ItemStack(Items.ARROW, START_ARROWS));
   }

   @Override
   public PortItemStackHandler inventory() {
      return this.inventory;
   }

   @Override
   public boolean isDowned() {
      return this.downed;
   }

   @Override
   public void setDowned(boolean downed) {
      this.downed = downed;
   }

   public AmberEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.AMBER.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes();
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(AIMING, false);
      this.entityDataManager.register(DRAWING, false);
   }

   @Override
   protected void initEntityAI() {
      this.tasks.addTask(1, new com.goonercraft.entity.ai.ArcherFollowGoal(this));
      this.tasks.addTask(4, new com.goonercraft.entity.ai.GirlNightHomeGoal(this));   // home at night, like Jenny
      this.tasks.addTask(5, new WaterAvoidingRandomStrollGoal(this, 0.35));
      this.tasks.addTask(6, new WatchClosestGirlGoal(this, Player.class, 4.0F, 1.0F));
   }

   /// Her animation file is `amber` (character file); also before the client has the character files.
   @Override
   protected String animationGroup() {
      return this.character() != null ? super.animationGroup() : com.goonercraft.girl.GirlTypes.AMBER.assetFolder;
   }

   public boolean aiming() {
      return this.entityDataManager.get(AIMING);
   }

   public boolean drawing() {
      return this.entityDataManager.get(DRAWING);
   }

   /// CLIENT: while she draws her bow counts as in use, so its model shows the string back (GirlRenderer sets how far).
   @Override
   public boolean isUsingItem() {
      return this.level().isClientSide() && this.drawing() || super.isUsingItem();
   }

   /// CLIENT: how far the string is back, 0..1 (the bow's pull on her model): her `bowdraw` nocks for the first
   /// quarter, then pulls to her jaw.
   public float drawProgress(float partialTick) {
      if (!this.drawing() || this.drawStartedAt < 0) {
         return 0.0F;
      }

      float ticks = this.level().getGameTime() - this.drawStartedAt + partialTick;
      return Mth.clamp((ticks - DRAW_TICKS * 0.25F) / (DRAW_TICKS * 0.6F), 0.0F, 1.0F);
   }

   /// SERVER, each tick she fights with the bow (her own camp fights and ArcherFollowGoal): she stands, turns to the
   /// mob, draws for [#DRAW_TICKS] and looses (`shoot`), then rests [#COOLDOWN_TICKS] with the bow up.
   public void aimAt(net.minecraft.world.entity.LivingEntity at, Runnable shoot) {
      if (!this.aiming()) {
         this.entityDataManager.set(AIMING, true);
      }

      this.getNavigation().stop();
      this.getLookControl().setLookAt(at, 30.0F, 30.0F);
      this.setYRot(this.yHeadRot);
      this.yBodyRot = this.yHeadRot;
      if (this.cooldown > 0) {
         this.setDrawing(false);
         return;
      }

      this.setDrawing(true);
      if (++this.draw >= DRAW_TICKS) {
         shoot.run();
         this.draw = 0;
         this.cooldown = COOLDOWN_TICKS;
         this.setDrawing(false);
      }
   }

   /// SERVER: the bow down again (no mob left, a scene, following on).
   public void stopAiming() {
      if (this.aiming()) {
         this.entityDataManager.set(AIMING, false);
      }

      this.setDrawing(false);
      this.draw = 0;
   }

   void setDrawing(boolean drawing) {
      if (drawing != this.drawing()) {
         this.entityDataManager.set(DRAWING, drawing);
      }
   }

   /// Idle now and then a soft hum (nothing during scenes or while she aims).
   @Override
   protected SoundEvent getAmbientSound() {
      if (this.getCurrentAction() != Action.NULL || this.aiming() || this.random.nextInt(4) != 0) {
         return null;
      }

      return SoundHandler.randomSound(this.random.nextInt(3) == 0 ? SoundHandler.GIRLS_JENNY_MMM : SoundHandler.GIRLS_JENNY_LIGHTBREATHING);
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (!this.level().isClientSide()) {
         Companion.syncGear(this);
         if (this.cooldown > 0) {
            this.cooldown--;
         }

         if (!this.hasMaster()) {   // with a master her follow goal picks the fights
            this.tickArcher();
         } else if (this.getCurrentAction() != Action.NULL || this.getInteractionPlayerUUID() != null || this.downed) {
            this.stopAiming();
         }

         if (this.tickCount % 80 == 0 && this.getHealth() < this.getMaxHealth() && !this.downed) {
            this.heal(1.0F);   // like Jenny, slowly back to full
         }
      } else if (this.drawing()) {
         if (this.drawStartedAt < 0) {
            this.drawStartedAt = this.level().getGameTime();
         }
      } else {
         this.drawStartedAt = -1;
      }
   }

   /// SERVER: the archer at her camp (no master). Out of a scene she looks for the nearest hostile mob she can see
   /// (not the neutral ones: an enderman she hit would only come for her), stands still, draws and shoots.
   void tickArcher() {
      boolean free = this.getCurrentAction() == Action.NULL && this.getInteractionPlayerUUID() == null && this.scene() == null
         && !this.inventory.getStackInSlot(1).isEmpty();
      if (!free || this.target != null && (!this.target.isAlive() || this.distanceTo(this.target) > RANGE + 4.0 || !this.hasLineOfSight(this.target))) {
         this.target = null;
      }

      if (free && this.target == null && this.tickCount % 10 == 0) {
         this.target = this.level().getEntitiesOfClass(Monster.class, this.getBoundingBox().inflate(RANGE),
               m -> m.isAlive() && !(m instanceof NeutralMob) && this.hasLineOfSight(m))
            .stream().min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
         this.draw = 0;
      }

      if (this.target == null) {
         this.stopAiming();
         return;
      }

      Monster at = this.target;
      this.aimAt(at, () -> this.shoot(at));
   }

   /// One arrow at the mob, aimed a little high for the drop (GirlFollowGoal's shot).
   void shoot(Monster at) {
      ItemStack bow = this.inventory.getStackInSlot(1);
      Arrow arrow = new Arrow(this.level(), this, new ItemStack(Items.ARROW), bow.isEmpty() ? new ItemStack(Items.BOW) : bow.copy());
      double dx = at.getX() - this.getX();
      double dy = at.getBoundingBox().minY + at.getBbHeight() / 3.0F - arrow.getY();
      double dz = at.getZ() - this.getZ();
      double flat = Mth.sqrt((float)(dx * dx + dz * dz));
      arrow.shoot(dx, dy + flat * 0.2F, dz, 1.7F, 1.5F);
      arrow.setBaseDamage(5.0);
      arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
      this.level().playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.SKELETON_SHOOT, this.getSoundSource(), 1.0F,
         1.0F / (this.random.nextFloat() * 0.4F + 0.8F));
      this.level().addFreshEntity(arrow);
   }

   /// Her bow (archer stance: `bowdraw` while she pulls, `bowrelease` after the arrow flew, holding its last frame
   /// until the next draw; the movement layer still while the action layer has her whole body); following you: her
   /// run, Jenny's ride, sit and downed poses. Her scenes blend their steps ([#SCENE_BLEND]).
   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      String group = "animation." + this.animationGroup() + ".";
      String controller = event.getController().getName();
      Action action = this.getCurrentAction();
      if (this.aiming() && action == Action.NULL) {
         switch (controller) {
            case "action":
               this.createAnimation(group + (this.drawing() ? "bowdraw" : "bowrelease"), false, event);
               event.getController().transitionLengthTicks = 3.0;
               return PlayState.CONTINUE;
            case "movement":
               this.createAnimation(group + "null", true, event);
               return PlayState.CONTINUE;
            default:
               break;
         }
      }

      String own = switch (action) {
         case DOWNED -> "downed";
         case RIDE -> "ride";
         case SIT -> "sit";
         default -> null;
      };
      if (own != null && this.scene() == null) {
         if ("action".equals(controller)) {
            this.createAnimation(group + own, true, event);
            event.getController().transitionLengthTicks = 5.0;
            return PlayState.CONTINUE;
         }

         if ("movement".equals(controller)) {
            this.createAnimation(group + "null", true, event);
            return PlayState.CONTINUE;
         }
      }

      if ("movement".equals(controller) && action == Action.NULL && this.getWalkType() == BaseGirlEntity.BaseGirlEntityState.RUN
         && Math.abs(this.xo - this.getX()) + Math.abs(this.zo - this.getZ()) > 0.0) {
         this.createAnimation(group + "run", true, event);   // keeping up with you
         return PlayState.CONTINUE;
      }

      PlayState state = super.animationPredicate(event);
      if ("action".equals(controller) && this.scene() != null) {
         event.getController().transitionLengthTicks = SCENE_BLEND;
      }

      return state;
   }

   /// CLIENT: ticks her scene steps blend into each other (her packs cut hard: Shift in the middle of a slow stroke
   /// snapped her up to 24 degrees into the fast loop's first frame). createAnimation zeroes the controller's blend,
   /// so it is set after it.
   static final double SCENE_BLEND = 4.0;

   /// Her menu's companion buttons (follow me, go home, equipment...) first, then her scenes.
   @Override
   public void doAction(String action, UUID uuid) {
      if (!Companion.doCompanionAction(this, action, uuid)) {
         super.doAction(action, uuid);
      }
   }

   @Override
   public void writeEntityToNBT(net.minecraft.world.level.storage.ValueOutput nbt) {
      this.inventory.portSave(nbt, "inventory");
      super.writeEntityToNBT(nbt);
   }

   /// An Amber saved before she had gear keeps the bow and quiver she starts with.
   @Override
   public void readEntityFromNBT(net.minecraft.world.level.storage.ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      if (nbt.child("inventory").isPresent()) {
         this.inventory.portLoad(nbt, "inventory");
      }
   }

   /// CLIENT: the eye she keeps shut (1 left, 2 right, 0 none): his cum ran into it (AmberModel closes it).
   public int cumEye() {
      long now = this.level().getGameTime();
      return this.cumEye != 0 && now >= this.cumEyeFrom && now < this.cumEyeUntil ? this.cumEye : 0;
   }

   /// CLIENT: while he comes on her face: both eyes shut, mouth open (AmberModel).
   public boolean takingFacial() {
      return this.level().getGameTime() < this.facialUntil;
   }

   /// Her handjob's finish: he comes on her face, the first spurt right onto one of her eyes (from the stand-in's tip,
   /// `nut`); it runs down her cheek on its own (BodyFluid) and she keeps that eye shut a while.
   @Override
   protected void onClientStep(SceneDefinition scene, SceneDefinition.Step step) {
      if (!scene.id.toString().endsWith("handjob")) {
         return;
      }

      com.goonercraft.client.fluid.GirlCum.track(this, "nut", "eyeL", "eyeR");
      if ("cum".equals(step.name)) {
         this.cumEye = 1 + this.random.nextInt(2);
         String eye = this.cumEye == 1 ? "eyeL" : "eyeR";
         com.goonercraft.client.fluid.GirlCum.aimed(this, () -> com.goonercraft.client.fluid.GirlCum.bone(this, "nut"),
            () -> com.goonercraft.client.fluid.GirlCum.bone(this, eye), 5, 0.3);   // a real shot: fast enough to fly
         long now = this.level().getGameTime();
         this.facialUntil = now + 5 * 8 + 30;   // the pulses, and a moment after
         this.cumEyeFrom = now;   // then the eye it hit stays shut
         this.cumEyeUntil = now + 20 * 25;
      }
   }

   /// A thank-you after a scene: a giggle, and now and then something from the hunt (arrows, a rabbit stew).
   @Override
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
      if (this.level() instanceof ServerLevel level) {
         this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_JENNY_GIGGLE), 0.8F, 1.0F);
         if (this.random.nextInt(3) == 0) {
            this.spawnAtLocation(level, this.random.nextBoolean() ? new ItemStack(Items.ARROW, 4 + this.random.nextInt(9)) : new ItemStack(Items.RABBIT_STEW));
         }
      }
   }
}
