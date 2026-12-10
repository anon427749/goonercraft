package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.scene.SceneDefinition;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;

/// Snow girl: an NPC-only girl of the snowy biomes - the first character added after the port (not from 1.12), and the
/// first one whose scenes are data ([DataSceneGirlEntity]).
///
/// Name, size, animation set and prices: `data/goonercraft/characters/snow_girl.json`. She wanders and watches players; a snowman hit by the horny potion turns into her ([SnowGolemConversion]). Her
/// scenes are `data/goonercraft/scenes/snow_girl/*.json`: her own anal and spooning (prepare / lie -> wait (until Shift) ->
/// start -> slow loop <-> fast loop (Shift) -> finish, story beats as `face:` / `say:` markers) and, her model being
/// the slime girl's rig, the slime's doggy (on a snow drift she raises) and blowjob. All her animations come from
/// `tools/snow_animations.py`; story in `blockbench/*_STORYBOARD.md`.
///
/// She is snow: she melts where a snowman would (deserts, the Nether: dripping, hurt now and then, she says so) and
/// mends in the cold, leaves fresh snow where she walks in snowy biomes, never freezes, and a snowball thrown at her
/// heals her. While her partner is inside her, frost creeps over his screen (powder snow's, never far enough to hurt);
/// after a scene she leaves a little of herself: snowballs, packed ice, sometimes blue ice.
///
/// A wild girl (like the slime and the bee): no menu, no prices, no voice. She catches you herself: now and then when
/// you are close, and much sooner while the horny potion is on her (a snowman hit by it only becomes her; a second
/// potion makes her horny) - she walks up to you and starts one of her scenes at random ([#tickCatching]); after one she
/// leaves you alone for a while ([#CATCH_COOLDOWN]) and the potion is used up, so scenes never loop. Inside her his
/// dick freezes: every thrust bites ([#frostbite]).
public class SnowGirlEntity extends DataSceneGirlEntity {
   /// Ticks after a scene before she catches anyone again (5 minutes).
   static final int CATCH_COOLDOWN = 6000;
   /// Per tick with a player near, not horny: the chance she decides to catch him (about once in 15 minutes).
   static final float CALM_CATCH_CHANCE = 1.0F / 18000.0F;
   /// How far she notices a player to catch: calm, horny.
   static final double CALM_RANGE = 6.0;
   static final double HORNY_RANGE = 16.0;
   /// Her one scene (the user: keep only the hair pull doggy): on her snow drift, he pulls her twin tails.
   static final java.util.List<String> CATCH_SCENES = java.util.List.of("doggy");
   /// Frostbite: damage a thrust does to her partner (half a heart); it can kill him (a fire condom keeps it off).
   static final float FROSTBITE = 1.0F;
   int catchCooldown = 1200;
   /// Her snowball back at whoever hit her: ticks into the throw (-1 none), at whom; the ball leaves her hand at
   /// [#THROW_RELEASE], the throw is over at [#THROW_END] (her `animation.snow.throw`).
   int throwTicks = -1;
   UUID throwAt;
   static final int THROW_RELEASE = 10;
   static final int THROW_END = 20;
   UUID chasing;

   @Override
   protected boolean wantsPartner() {
      return this.chasing != null;
   }
   int chaseTicks;
   /// How fast she goes after a player: calm, horny (the user: when horny she follows you a little faster, blushing).
   static final double CALM_CHASE_SPEED = 0.5;
   static final double HORNY_CHASE_SPEED = 0.85;
   /// Synced: the horny potion is on her (her blush; mob effects of other entities don't reach the client).
   public static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> HORNY =
      net.minecraft.network.syncher.SynchedEntityData.defineId(SnowGirlEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
   /// Synced: counts her catches; when it changes, her partner's screen fades to black ([#onUpdate]).
   public static final net.minecraft.network.syncher.EntityDataAccessor<Integer> CATCH_FADE =
      net.minecraft.network.syncher.SynchedEntityData.defineId(SnowGirlEntity.class, net.minecraft.network.syncher.EntityDataSerializers.INT);
   /// SERVER: the caught player waits behind the black screen for this many more ticks, then the scene starts with him
   /// already in position, at its `start` step (no lying down first, no waiting for Shift).
   int catchFadeTicks = -1;
   SceneDefinition catchScene;
   boolean skipToStart;
   /// CLIENT: the last catch count seen.
   int catchFadeSeen;
   static final int MELT_INTERVAL = 60;
   static final int MEND_INTERVAL = 100;
   static final int MELT_WARN_INTERVAL = 600;
   /// How far the frost on her partner's screen builds up while he is inside her: 90 % of the 140 frozen ticks at
   /// which powder snow starts to hurt. It builds a tick at a time and thaws two at a time, like powder snow.
   static final int FROST_CAP = 126;
   /// Steps before he is inside her (getting into position, waiting for Shift): no frost yet.
   static final java.util.Set<String> NOT_INSIDE = java.util.Set.of("prepare", "lie", "wait");
   static final double SCENE_CLEAR_RADIUS = 0.9;
   /// On average once in this many ticks (outside scenes, a player near) she giggles or breathes out softly.
   static final int IDLE_VOICE_CHANCE = 900;
   WaterAvoidingRandomStrollGoal strollGoal;
   WatchClosestGirlGoal watchGoal;
   int meltWarnCooldown;
   /// CLIENT: the frost this girl put on the local player's screen (so real powder snow is never touched).
   int frost;

   public SnowGirlEntity(EntityType<? extends SnowGirlEntity> type, Level world) {
      super(type, world);
   }

   public SnowGirlEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.SNOW_GIRL.get(), world);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(HORNY, false);
      this.entityDataManager.register(CATCH_FADE, 0);
   }

   /// Her doggy scene grabs and lets go of her twin tails in steps of their own (grab, let go, release: animations made
   /// by tools/snow_animations.py, from where one loop starts to where the next does). Into those a short blend (the
   /// loop may be anywhere in its swing), out of them hardly any (the poses already match).
   @Override
   public double transitionTicks(Action action) {
      SceneDefinition scene = this.scene();
      boolean doggy = scene != null && (scene.id.getPath().endsWith("/doggy") || "doggy".equals(scene.base));
      if (!doggy) {
         return super.transitionTicks(action);
      }

      if (action == Action.ANAL_START || action == Action.TOUCH_BOOBS_INTRO || action == Action.ANAL_SLOW) {   // grab, let go, release
         return 6.0;
      }

      return action == Action.DOGGYSLOW || action == Action.DOGGYFAST || action == Action.DOGGYCUM ? 4.0 : super.transitionTicks(action);
   }

   /// After a scene she stays naked (the user: dressed, her pregnant belly poked through her skirt).
   @Override
   protected boolean dressAfterScene() {
      return false;
   }

   /// She can't talk: no chat lines (her scene lines stay unsaid; her body says it).
   @Override
   public void sendGirlChatMessage(String message) {
   }

   /// A catch starts her scene at its `start` step: he is already in position behind the black screen.
   @Override
   void beginScene(SceneDefinition scene) {
      super.beginScene(scene);
      if (this.skipToStart) {
         this.skipToStart = false;
         SceneDefinition.Step start = scene.steps.get("start");
         if (start != null) {
            this.setCurrentAction(start.action);
         }
      }
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 12.0);   // packed snow: she breaks easily (a player has 20)
   }

   @Override
   protected void initEntityAI() {
      this.strollGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchGoal = new WatchClosestGirlGoal(this, Player.class, 4.0F, 1.0F);
      this.tasks.addTask(5, this.strollGoal);
      this.tasks.addTask(6, this.watchGoal);
   }

   /// SERVER: wild, she starts her scenes herself (see the class comment).
   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (this.level() instanceof ServerLevel level) {
         this.tickThrow(level);
         if (this.throwTicks < 0) {
            this.tickCatching(level);
         }
      }
   }

   /// SERVER: her throw: she faces him, the ball flies at [#THROW_RELEASE], she is herself again at [#THROW_END].
   void tickThrow(ServerLevel level) {
      if (this.throwTicks < 0) {
         return;
      }

      Player target = this.throwAt == null ? null : level.getPlayerByUUID(this.throwAt);
      if (target != null) {
         this.getLookControl().setLookAt(target, 60.0F, 60.0F);
         double dx = target.getX() - this.getX(), dz = target.getZ() - this.getZ();
         float yaw = (float)(Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
         this.setYRot(yaw);
         this.yBodyRot = yaw;
         this.yHeadRot = yaw;
      }

      this.throwTicks++;
      if (this.throwTicks == THROW_RELEASE && target != null) {
         Snowball ball = new Snowball(level, this, new ItemStack(Items.SNOWBALL));
         ball.setPos(this.getX(), this.getEyeY() - 0.15, this.getZ());
         double dx = target.getX() - ball.getX(), dy = target.getEyeY() - 0.3 - ball.getY(), dz = target.getZ() - ball.getZ();
         ball.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.12, dz, 1.4F, 1.0F);
         level.addFreshEntity(ball);
         level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.SNOWBALL_THROW, this.getSoundSource(), 0.8F, 0.9F);
      }

      if (this.throwTicks >= THROW_END) {
         this.throwTicks = -1;
         this.throwAt = null;
         if (this.getCurrentAction() == Action.THROW_PEARL) {
            this.setCurrentAction(Action.NULL);
         }
      }
   }

   void tickCatching(ServerLevel level) {
      boolean horny = this.isPotionActive(com.goonercraft.potion.HornyPotion.HORNY_POTION);
      this.entityDataManager.set(HORNY, horny && this.getCurrentAction() == Action.NULL);
      if (this.catchFadeTicks >= 0) {   // he is caught, behind the black screen: the scene starts once it covers him
         this.tickCatchFade(level);
         return;
      }

      if (this.getCurrentAction() != Action.NULL || !this.getEntityData().get(GIRL_HAND_STATES).isEmpty()) {
         this.stopChasing(level);
         return;
      }

      if (this.catchCooldown > 0 && !horny) {   // the potion makes her want him again right away
         this.catchCooldown--;
         return;
      }

      if (this.chasing == null) {
         Player near = level.getNearestPlayer(this, horny ? HORNY_RANGE : CALM_RANGE);
         if (near != null && (horny || this.random.nextFloat() < CALM_CATCH_CHANCE) && WildCatch.claim(near, this)) {
            this.chasing = near.getUUID();
            this.chaseTicks = 0;
         }

         return;
      }

      Player player = level.getPlayerByUUID(this.chasing);
      if (player == null || player.distanceTo(this) > 24.0F || ++this.chaseTicks > 1200 || !WildCatch.claim(player, this)) {
         this.stopChasing(level);
         return;
      }

      if (player.distanceTo(this) > 1.6F || !this.roomForScene(level)) {   // no room here: she keeps trailing him
         if (this.chaseTicks % 10 == 1) {
            this.getNavigation().moveTo(player, horny ? HORNY_CHASE_SPEED : CALM_CHASE_SPEED);
         }

         this.getLookControl().setLookAt(player, 30.0F, 30.0F);
         return;
      }

      // caught him: one of her scenes at random
      java.util.List<SceneDefinition> scenes = new java.util.ArrayList<>();
      for (String name : CATCH_SCENES) {
         SceneDefinition scene = this.scenes().named(name);
         if (scene != null) {
            scenes.add(scene);
         }
      }

      this.chasing = null;
      this.getNavigation().stop();
      if (scenes.isEmpty()) {
         return;
      }

      this.catchWith(player, scenes.get(this.random.nextInt(scenes.size())));
      if (horny) {
         this.removeEffect(com.goonercraft.potion.HornyPotion.HORNY_POTION);   // used up: no scene after scene
      }
   }

   @Override
   public boolean wildGirl() {
      return true;
   }

   @Override
   public java.util.List<String> creativeScenes() {
      return CATCH_SCENES;
   }

   /// SERVER: a creative player testing her: caught on the spot.
   @Override
   public void startCreativeScene(net.minecraft.server.level.ServerPlayer player, String name) {
      SceneDefinition scene = this.scenes().named(name);
      if (scene != null && this.catchFadeTicks < 0) {
         WildCatch.claim(player, this);
         this.chasing = null;
         this.getNavigation().stop();
         this.catchWith(player, scene);
      }
   }

   /// SERVER: she has him: his screen fades to black, his controls off; the scene starts behind it with him in
   /// position ([#tickCatchFade]).
   void catchWith(Player player, SceneDefinition scene) {
      this.catchScene = scene;
      this.setInteractionPlayerUUID(player.getUUID());
      this.catchFadeTicks = FADE_PLACE;
      this.entityDataManager.set(CATCH_FADE, this.entityDataManager.get(CATCH_FADE) + 1);
      if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
         com.goonercraft.networking.PacketHandler.networkWrapper.sendTo(
            new com.goonercraft.networking.SetPlayerMovementPacket(false), serverPlayer);
      }

      this.catchCooldown = CATCH_COOLDOWN;
   }

   /// A spot fit for a scene (the user: only catch him somewhere with enough space): solid ground under her and no
   /// block in the 3 x 3 blocks around her, three blocks high (her drift, the two of them, his head).
   boolean roomForScene(ServerLevel level) {
      BlockPos feet = this.blockPosition();
      if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) {
         return false;
      }

      for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-1, 0, -1), feet.offset(1, 2, 1))) {
         if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
            return false;
         }
      }

      return true;
   }

   void tickCatchFade(ServerLevel level) {
      UUID partner = this.getInteractionPlayerUUID();
      Player player = partner == null ? null : level.getPlayerByUUID(partner);
      if (player == null || this.catchScene == null) {   // he left: nothing starts
         this.catchFadeTicks = -1;
         this.catchScene = null;
         this.setInteractionPlayerUUID(null);
         return;
      }

      this.getNavigation().stop();
      if (--this.catchFadeTicks > 0) {
         return;
      }

      this.catchFadeTicks = -1;
      this.skipToStart = true;
      this.getEntityData().set(GIRL_HAND_STATES, this.catchScene.id.toString());
      this.catchScene = null;
      WildCatch.release(player, this);
   }

   void stopChasing(ServerLevel level) {
      if (this.chasing != null) {
         WildCatch.release(level.getPlayerByUUID(this.chasing), this);
         this.chasing = null;
         this.getNavigation().stop();
      }
   }

   /// CLIENT: her throw plays on her action controller (outside scenes she has no other actions).
   @Override
   protected <E extends com.geckolib.animatable.GeoAnimatable> com.geckolib.animation.object.PlayState animationPredicate(
         com.goonercraft.entity.anim.PortAnimationEvent<E> event) {
      if (this.getCurrentAction() == Action.THROW_PEARL && "action".equals(event.getController().getName())) {
         this.createAnimation("animation.snow.throw", false, event);
         return com.geckolib.animation.object.PlayState.CONTINUE;
      }

      return super.animationPredicate(event);
   }

   /// Wild: no menu (she decides).
   @Override
   public java.util.List<SceneDefinition> scenesFor(Player player) {
      return java.util.List.of();
   }

   /// CLIENT, her partner: each thrust inside her bites ([#frostbite], on the server).
   @Override
   protected void onAnyMarker(String marker) {
      SceneDefinition.Step step = this.step();
      if (step == null || NOT_INSIDE.contains(step.name) || !this.isControlledByLocalPlayer()) {
         return;
      }

      if (marker.contains("slowMSG") || marker.contains("fastMSG") || marker.contains("bjtMSG")) {
         this.changeDataParameterFromClient("frostbite", "");
      }
   }

   /// SERVER: a thrust inside her: freezing damage to her partner (it can kill him).
   public void frostbite() {
      UUID partner = this.getInteractionPlayerUUID();
      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (player == null || !(this.level() instanceof ServerLevel level) || !player.isAlive()) {
         com.goonercraft.Main.LOGGER.info("[snow] frostbite skipped: partner {} health {}", partner,
            player == null ? -1.0F : player.getHealth());
         return;
      }

      if (Pregnancy.elementProtected(this, player)) {   // a fire condom keeps the cold off him
         return;
      }

      float amount = FROSTBITE;   // no floor: the cold can kill him (the user)
      boolean hurt = player.hurtServer(level, level.damageSources().freeze(), amount);
      if (!hurt && !player.isCreative() && !player.isSpectator()) {
         // the game refuses damage to a player held in a scene (the user's log: every bite "refused", health 20): the
         // cold bites anyway, his health taken directly, with the hurt flash and sound so it feels like a hit
         level.broadcastDamageEvent(player, level.damageSources().freeze());
         if (player.getHealth() - amount <= 0.0F) {
            player.setHealth(0.0F);
            player.die(level.damageSources().freeze());   // frozen to death, the freeze death message
         } else {
            player.setHealth(player.getHealth() - amount);
         }
         level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_HURT_FREEZE, player.getSoundSource(), 1.0F, 1.0F);
         hurt = true;
      }

      com.goonercraft.Main.LOGGER.info("[snow] frostbite {} on {}: {} (health now {})", amount, player.getName().getString(),
         hurt ? "hurt" : "refused", player.getHealth());
   }

   @Override
   protected void onOtherMarker(String marker) {
      if (marker.equals("step")) {
         this.playSound(SoundEvents.SNOW_STEP);
      }
   }

   /// Powder snow doesn't freeze her.
   @Override
   public boolean canFreeze() {
      return false;
   }

   /// Where a snowman would melt (both sides read the same environment attribute).
   boolean melting() {
      return this.level().environmentAttributes().getValue(EnvironmentAttributes.SNOW_GOLEM_MELTS, this.position());
   }

   /// Cold enough that it snows where she stands.
   boolean inSnowyPlace() {
      BlockPos pos = this.blockPosition();
      return this.level().getBiome(pos).value().coldEnoughToSnow(pos, this.level().getSeaLevel());
   }

   /// A snowball doesn't hit her, it tops her up. A player who hits her gets one back (her throw, like Jenny's pearl).
   @Override
   public boolean attackEntityFrom(DamageSource source, float amount) {
      if (source.getDirectEntity() instanceof Snowball && this.level() instanceof ServerLevel level) {
         this.heal(2.0F);
         level.sendParticles(ParticleTypes.SNOWFLAKE, this.getX(), this.getY() + 1.2, this.getZ(), 8, 0.3, 0.4, 0.3, 0.02);
         return false;
      }

      if (source.getEntity() instanceof Player attacker && this.getCurrentAction() == Action.NULL && this.throwTicks < 0
            && this.level() instanceof ServerLevel) {
         this.throwAt = attacker.getUUID();
         this.throwTicks = 0;
         this.getNavigation().stop();
         this.setCurrentAction(Action.THROW_PEARL);
      }

      return super.attackEntityFrom(source, amount);
   }

   /// SERVER: melting (hurt now and then, tells a nearby player) or mending in the cold, and her snow trail.
   @Override
   public void onLivingUpdate() {
      super.onLivingUpdate();
      if (!(this.level() instanceof ServerLevel level) || !this.isAlive()) {
         return;
      }

      if (this.meltWarnCooldown > 0) {
         this.meltWarnCooldown--;
      }

      if (this.melting()) {
         if (this.tickCount % MELT_INTERVAL == 0 && this.scene() == null) {   // a scene isn't cut short
            this.attackEntityFrom(this.damageSources().onFire(), 1.0F);
         }

         if (this.meltWarnCooldown == 0) {
            this.meltWarnCooldown = MELT_WARN_INTERVAL;
            Player near = level.getNearestPlayer(this, 12.0);
            if (near != null) {
               near.sendOverlayMessage(Component.translatable("snow_girl.melting", this.getDisplayNameText()));
            }
         }

         return;
      }

      boolean snowy = this.inSnowyPlace();
      if (snowy && this.tickCount % MEND_INTERVAL == 0 && this.getHealth() < this.getMaxHealth()) {
         this.heal(1.0F);
      }

      // fresh snow where she walks, only where it snows anyway (and mob griefing allows it)
      if (snowy && this.scene() == null && this.tickCount % 5 == 0 && (this.xo != this.getX() || this.zo != this.getZ())
            && net.neoforged.neoforge.event.EventHooks.canEntityGrief(level, this)) {
         BlockPos pos = this.blockPosition();
         BlockState snow = Blocks.SNOW.defaultBlockState();
         if (level.getBlockState(pos).isAir() && snow.canSurvive(level, pos)) {
            level.setBlockAndUpdate(pos, snow);
            level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(this, snow));
         }
      }
   }

   /// CLIENT: a few snowflakes coming off her, water dripping off her while she melts. In a scene thinner, and none
   /// right at the camera, so the partner's first-person view stays clear.
   @Override
   public void onUpdate() {
      super.onUpdate();
      if (!this.level().isClientSide()) {
         return;
      }

      int catches = this.entityDataManager.get(CATCH_FADE);
      if (catches != this.catchFadeSeen) {
         if ((this.catchFadeSeen != 0 || this.tickCount > 5) && this.isControlledByLocalPlayer()) {   // not her loaded value
            com.goonercraft.client.gui.SceneFadeOverlay.enableInteraction();   // his screen fades to black
         }

         this.catchFadeSeen = catches;
      }

      this.frostPartner();
      if (this.tickCount % 3 != 0) {
         return;
      }

      boolean melting = this.melting();
      boolean inScene = this.scene() != null;
      if (!melting && this.tickCount % (inScene ? 15 : 9) != 0) {
         return;
      }

      double x = this.getX() + (this.random.nextDouble() - 0.5) * 0.6;
      double y = this.getY() + 0.3 + this.random.nextDouble() * 1.7;
      double z = this.getZ() + (this.random.nextDouble() - 0.5) * 0.6;
      Player viewer = PortEntityClient.localPlayer();
      if (inScene && viewer != null && viewer.getEyePosition().distanceToSqr(x, y, z) < SCENE_CLEAR_RADIUS * SCENE_CLEAR_RADIUS) {
         return;
      }

      this.level().addParticle(melting ? ParticleTypes.DRIPPING_WATER : ParticleTypes.SNOWFLAKE, x, y, z, 0.0, melting ? 0.0 : -0.01, 0.0);
   }

   /// CLIENT: her cold on her partner's screen while he is inside her: the powder snow frost builds up to FROST_CAP
   /// (never fully frozen, so it never hurts) and thaws after. Only the local player's own copy of the value is set:
   /// the server never sees it, so there is no freeze damage, no powder snow slowness, nothing else.
   void frostPartner() {
      Player player = PortEntityClient.localPlayer();
      if (player == null) {
         return;
      }

      SceneDefinition.Step step = this.step();
      boolean inside = step != null && this.isControlledByLocalPlayer() && !NOT_INSIDE.contains(step.name);
      if (!inside && this.frost == 0) {
         return;
      }

      int base = Math.max(0, player.getTicksFrozen() - this.frost);   // whatever else froze him (real powder snow)
      this.frost = inside ? Math.min(FROST_CAP, this.frost + 1) : Math.max(0, this.frost - 2);
      player.setTicksFrozen(Math.min(base + this.frost, Math.max(base, FROST_CAP)));
   }

   /// A thank-you that is a little of herself: a few snowballs, packed ice, now and then blue ice.
   @Override
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
      if (!(this.level() instanceof ServerLevel level)) {
         return;
      }

      this.spawnAtLocation(level, new ItemStack(Items.SNOWBALL, 2 + this.random.nextInt(3)));
      this.spawnAtLocation(level, new ItemStack(this.random.nextInt(4) == 0 ? Items.BLUE_ICE : Items.PACKED_ICE));
   }
}
