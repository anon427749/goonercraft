package com.goonercraft.entity;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.progress.PlayerProgress;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.SceneDefinitions;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/// Amalyth, the dragon queen of the End: the demon king of the story (STORY.md) and its final boss (roadmap 8). Her
/// body is Galath's original rig reshaped into the ender dragon as a woman (`tools/amalyth_model.py`), her animations
/// are Galath's with her tail swaying on top (`tools/amalyth_animations.py`), her scenes are Galath's corrupt (anal),
/// rape (ride) and morning blowjob (in bed) as scene files, plus Galath's community bed packs.
///
/// **The boss.** Wild, she is the fight ([AmalythFight]; research_notes/boss_rework_plan.md): a boss bar (in the End the
/// dragon fight's own, see [EndQueen]), three phases by health, each opened by a short roar. Every attack shows on the
/// ground exactly where and when it will hit ([com.goonercraft.boss.BossAttacks]); after each she recovers.
/// Hits she ignores (her roar, her crystal shield) clank with sparks; 40 damage within 6 s staggers her. Leaving
/// refills her only to the top of the phase she is in.
///
/// **Defeat.** She never dies wild: at 0 health she falls (knocked out, invulnerable, for 5 minutes). Right-click her
/// and the binding scene plays (her anal scene, Galath's corrupt scene, which starts from the knocked out pose). At
/// its end she is bound to that player: master, reputation 2 (STORY.md: bound boss girls start at bond level 2), her
/// scenes free and only for him (character file), and as the End queen the dragon fight counts as won (exit portal,
/// gateway, egg, XP).
public class AmalythEntity extends DataSceneGirlEntity {
   static final float MAX_HEALTH = 500.0F;
   static final double AGGRO_RANGE = 20.0;
   static final double LOSE_RANGE = 48.0;
   static final int KNOCKOUT_TICKS = 6000;
   static final double LEASH = 64.0;
   /// No hit on her counts for more than this (no one-shots with modded weapons).
   static final float MAX_HIT = 25.0F;
   /// This much damage within STAGGER_TIME ticks staggers her.
   static final float STAGGER = 40.0F;
   static final int STAGGER_TIME = 120;
   /// How long a magic circle stays after her blink (it fades out).
   static final int CIRCLE_AFTER = 30;
   /// CLIENT: her animations' `vfx:` markers start her fight effects (client.renderer.AmalythVfx).
   @Override
   protected void onAnyMarker(String marker) {
      if (this.level().isClientSide()) {
         com.goonercraft.client.renderer.AmalythVfx.onMarker(this, marker);
      }
   }

   /// Her magic circles (`x;y;z;start game time;life;normal x;y;z;size` joined by `|`), for client.renderer.AmalythEffects.
   public static final EntityDataAccessor<String> CIRCLES = SynchedEntityData.defineId(AmalythEntity.class, EntityDataSerializers.STRING);
   /// The move animation she plays (`name#count`, empty for none): the fight's moves, timed to its tick counter.
   public static final EntityDataAccessor<String> MOVE = SynchedEntityData.defineId(AmalythEntity.class, EntityDataSerializers.STRING);
   /// Her fight's state for the boss music (client.AmalythMusic): 0 none, 1..3 the phase, 4 staggered, 5 knocked out.
   public static final EntityDataAccessor<Integer> MUSIC = SynchedEntityData.defineId(AmalythEntity.class, EntityDataSerializers.INT);
   /// Her rider's HUD (client.gui.AmalythRideHud), packed: riding << 18, blink cooldown (0..31) << 13, breath cooldown
   /// (0..31) << 8, next boost (0..31) << 3, boosts left; read with [#hudBoosts] and the others.
   public static final EntityDataAccessor<Integer> RIDE_HUD = SynchedEntityData.defineId(AmalythEntity.class, EntityDataSerializers.INT);

   WaterAvoidingRandomStrollGoal strollGoal;
   WatchClosestGirlGoal watchGoal;

   /// SERVER: the fight. `phase` 1..3 (0 = not engaged), timers in ticks.
   final ServerBossEvent bossBar = new ServerBossEvent(UUID.randomUUID(), Component.translatable("character.amalyth.title"),
      BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_10);
   UUID targetId;
   int phase;
   int idleTicks;
   int roarTicks;
   int staggerTicks;
   /// SERVER: damage taken lately (for her stagger) and when it started.
   float recentDamage;
   int recentDamageTimer;
   /// SERVER: her crystal's beam shields her (the crystal link): hits only clank off.
   boolean shielded;
   int moveCount;
   final AmalythFight fight = new AmalythFight(this);
   /// SERVER: the wither skeleton guards her dragon charges raised (Galath's charges; she has none of her own now).
   final java.util.List<net.minecraft.world.entity.Mob> guards = new java.util.ArrayList<>();
   /// SERVER: the player her pounce caught (her ride with him is running).
   UUID pounced;
   int idleVoiceTicks = 400;
   int hurtVoiceTicks;
   int clankTicks;
   /// Dev only (porttest.AmalythFightCheck): no pounce (a caught player would stop the fight being checked).
   public boolean testNoPounce;
   EndCrystal healer;
   boolean knockedOut;
   int knockoutTicks;
   int standUpTicks;
   /// SERVER: she is the End's queen, standing in for the dragon of the dragon fight ([EndQueen]).
   boolean endQueen;
   /// SERVER: the player whose binding scene is running.
   UUID bindingPartner;
   /// SERVER: who she took into the mile high scene off her back (he rides her again as it ends).
   UUID mileRider;
   /// Blocks over the ground she must be for the mile high scene (middle click while riding her).
   static final int MILE_HEIGHT = 24;
   /// SERVER: stands in for the dragon towards the vanilla fight (its boss bar, `setDragonKilled`); never added.
   EnderDragon proxy;

   public AmalythEntity(EntityType<? extends AmalythEntity> type, Level world) {
      super(type, world);
      this.bossBar.setDarkenScreen(true).setCreateWorldFog(true).setPlayBossMusic(true);
      this.bossBar.setVisible(false);
   }

   public AmalythEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.AMALYTH.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(Attributes.MAX_HEALTH, MAX_HEALTH)
         .add(Attributes.ARMOR, 6.0)
         .add(Attributes.ARMOR_TOUGHNESS, 2.0)
         .add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
         .add(Attributes.FOLLOW_RANGE, LOSE_RANGE);
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(CIRCLES, "");
      this.entityDataManager.register(MOVE, "");
      this.entityDataManager.register(MUSIC, 0);
      this.entityDataManager.register(RIDE_HUD, 0);
   }

   @Override
   protected void initEntityAI() {
      this.strollGoal = new WaterAvoidingRandomStrollGoal(this, 0.3) {
         @Override
         public boolean canUse() {
            return AmalythEntity.this.phase == 0 && !AmalythEntity.this.knockedOut && AmalythEntity.this.step() == null && super.canUse();
         }
      };
      this.watchGoal = new WatchClosestGirlGoal(this, Player.class, 6.0F, 1.0F);
      this.tasks.addTask(5, this.strollGoal);
      this.tasks.addTask(6, this.watchGoal);
   }

   /// A dragon doesn't fall hard.
   @Override
   public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
      return false;
   }

   /// A wisp of dragon's breath now and then (client).
   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.level().isClientSide()) {
         this.tickBank();
      } else if (this.level() instanceof ServerLevel level) {
         this.catching.tick(level);
      }

      if (this.level().isClientSide() && this.tickCount % 4 == 0) {
         double x = this.getX() + (this.random.nextDouble() - 0.5) * 1.2;
         double y = this.getY() + 0.3 + this.random.nextDouble() * 2.2;
         double z = this.getZ() + (this.random.nextDouble() - 0.5) * 1.2;
         this.level().addParticle(this.random.nextInt(3) == 0 ? PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F) : ParticleTypes.PORTAL, x, y, z, 0.0, 0.01, 0.0);
      }
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (this.level() instanceof ServerLevel level) {
         if (this.crystalTick(level)) {
            this.syncRideHud(0);
            return;                     // summoned, going back into the crystal or handing it over: she holds still
         }

         this.rideTick(level);
         this.followTick(level);
         this.tickAssist(level);
         this.bossTick(level);
         int music = this.hasMaster() || this.phase == 0 ? 0 : this.knockedOut ? 5 : this.staggerTicks > 0 ? 4 : this.phase;
         if (this.entityDataManager.get(MUSIC) != music) {
            this.entityDataManager.set(MUSIC, music);
         }
         this.updateBars(level);
         this.idleVoice();
         this.hurtVoiceTicks = Math.max(0, this.hurtVoiceTicks - 1);
      }
   }

   // ---- the fight -------------------------------------------------------------------------------------------------

   /// SERVER: a sound of her voice set (`voice.amalyth.<name>`: aftersessionmoan, ahh, bjmoan, giggle, heavybreathing,
   /// hmph, mmm, moan - wordless).
   void voice(String name, float pitch) {
      this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
         net.minecraft.sounds.SoundEvent.createVariableRangeEvent(com.goonercraft.compat.PortIds.of("goonercraft", "voice.amalyth." + name)),
         this.getSoundSource(), 1.0F, pitch);
   }

   /// SERVER: now and then, bound and idle, a pleased little sound.
   void idleVoice() {
      if (this.hasMaster() && this.step() == null && this.getInteractionPlayerUUID() == null && --this.idleVoiceTicks <= 0) {
         this.idleVoiceTicks = 600 + this.random.nextInt(900);
         if (this.level().getNearestPlayer(this, 8.0) != null) {
            this.voice(this.random.nextBoolean() ? "mmm" : "giggle", 1.0F);
         }
      }
   }

   /// SERVER: the fight's phase (1..3, 0 = not fighting) and whether she lies fallen (for the dev fight check).
   public int bossPhase() {
      return this.phase;
   }

   public boolean isKnockedOut() {
      return this.knockedOut;
   }

   /// SERVER, dev only (porttest.AmalythFightCheck): casts one of her moves at `target` now (by its name in
   /// [AmalythFight.Move], lower case).
   public void castForTest(String move, Player target) {
      if (!(this.level() instanceof ServerLevel)) {
         return;
      }

      if (move.equals("roar")) {   // dev: her phase roar on cue (trailer shots)
         this.roar((ServerLevel)this.level(), 40);
         return;
      }

      this.roarTicks = 0;
      this.staggerTicks = 0;
      this.fight.stop();
      this.fight.recover = 0;
      this.fight.target = target;
      for (AmalythFight.Move m : AmalythFight.Move.values()) {
         if (m.name().equalsIgnoreCase(move)) {
            this.fight.start(m);
         }
      }
   }

   /// SERVER, dev only: what she is doing, for the fight check's log.
   public String bossState() {
      return String.format(java.util.Locale.ROOT, "phase=%d move=%s t=%d recover=%d stagger=%d shielded=%s health=%.1f",
         this.phase, this.fight.move, this.fight.t, this.fight.recover, this.staggerTicks, this.shielded, this.getHealth());
   }

   /// SERVER: her attacks in flight (for the fight check).
   public com.goonercraft.boss.BossAttacks bossAttacks() {
      return this.fight.attacks;
   }

   /// CLIENT/SERVER: the move animation to play now (empty: none). Each call restarts it, even the same one again.
   void playMove(String name) {
      this.entityDataManager.set(MOVE, name.isEmpty() ? "" : name + "#" + ++this.moveCount + "@" + this.moveSpeed());
   }

   /// How fast her move animations play: as much faster as her warnings are shorter in this phase (AmalythFight#warn),
   /// so the strike in the animation still lands when the telegraph hits.
   float moveSpeed() {
      return this.phase == 3 ? 1.25F : this.phase == 2 ? 1.11F : 1.0F;
   }

   /// SERVER: she is stunned for `ticks` (a broken crystal, a stagger): her casts stop, she kneels - hit her.
   void stagger(int ticks) {
      this.fight.stop();
      this.staggerTicks = ticks;
      this.setNoGravity(false);
      this.playMove("stagger");
      this.voice("ahh", 1.0F);
   }

   /// Wild and free of any scene: the boss.
   boolean wild() {
      return !this.hasMaster() && this.step() == null && !this.isAnchored() && this.getInteractionPlayerUUID() == null;
   }

   // ---- her catch: the pounce's scene (scenes/amalyth/catch.json, Galath's animations) and its mini game ----------
   /// SERVER: the mini game of her catch.
   final AmalythCatch catching = new AmalythCatch(this);
   /// SERVER: she threw her clothes off for her pounce and stays bare until the fight is over.
   boolean bare;

   /// SERVER: her clothes off ([#bare]).
   void strip() {
      this.bare = true;
      if (this.entityDataManager.get(OUTFIT_INDEX) != 0) {
         this.outfitBefore = this.entityDataManager.get(OUTFIT_INDEX);
         this.entityDataManager.set(OUTFIT_INDEX, 0);
      }
   }

   /// SERVER: the fight is over: she is dressed again (in a scene: as it ends).
   void coverUp() {
      if (this.bare && this.step() == null) {
         this.entityDataManager.set(OUTFIT_INDEX, this.outfitBefore > 0 ? this.outfitBefore : 1);
         this.outfitBefore = -1;
      }

      this.bare = false;
   }

   /// SERVER: her menu's Strip / Dress (her master's): bare until he has her dress again, through her scenes too.
   public void stripFor(boolean strip) {
      if (strip) {
         this.strip();
      } else {
         this.bare = true;
         this.coverUp();
      }
   }

   @Override
   protected boolean dressAfterScene() {
      return !this.bare;
   }

   /// SERVER: he clicked one of her catch's circles ([com.goonercraft.networking.CatchCirclePacket]).
   public void catchClick(ServerPlayer player, int circle) {
      this.catching.click(player, circle);
   }

   /// SERVER: the caught player while her catch runs (wild pounce only: her master's cowgirl plays the same
   /// animations without any of this).
   ServerPlayer catchPartner(ServerLevel level) {
      if (this.pounced == null || !this.pounced.equals(this.getInteractionPlayerUUID())) {
         return null;
      }

      return level.getServer().getPlayerList().getPlayer(this.pounced);
   }

   @Override
   protected void onServerSceneHook(String hook) {
      if (!(this.level() instanceof ServerLevel level)) {
         return;
      }

      if (hook.equals("corrupt_cam")) {   // he looks along her at her face. By the server: it is in the next
         this.turnPartner(level, CORRUPT_CAM_YAW, CORRUPT_CAM_PITCH);   // step before the client's animation is at that marker
         return;
      }

      ServerPlayer player = this.catchPartner(level);
      if (player == null) {
         return;
      }

      switch (hook) {
         case "catch_ui" -> this.catching.start(player);
         case "catch_thrust" -> this.stealWarmth(level, player, AmalythCatch.WARMTH, 1.0F);
         default -> {
         }
      }
   }

   /// His view in the corruption: his yaw from hers, and how far he looks down: along her, her face in the middle (1.12's
   /// 220 and 15 were for a camera beside them; from his own eyes they showed the horizon).
   static final float CORRUPT_CAM_YAW = 110.0F, CORRUPT_CAM_PITCH = 52.0F;

   /// SERVER: turns the view of the player in her scene, where he is.
   private void turnPartner(ServerLevel level, float yaw, float pitch) {
      UUID id = this.getInteractionPlayerUUID();
      if (id != null && level.getServer().getPlayerList().getPlayer(id) instanceof ServerPlayer player && player.level() == level) {
         player.teleportTo(level, player.getX(), player.getY(), player.getZ(), java.util.Set.of(), this.getYawRotation() + yaw, pitch, false);
      }
   }

   /// SERVER: she takes some of his warmth (experience points) and it heals her; purple motes go from him to her.
   void stealWarmth(ServerLevel level, ServerPlayer player, int points, float heal) {
      int take = Math.min(points, heldPoints(player));
      if (take > 0) {
         player.giveExperiencePoints(-take);
      }

      this.heal(heal);
      Vec3 from = player.getEyePosition();
      level.sendParticles(ParticleTypes.REVERSE_PORTAL, from.x, from.y, from.z, 6 + take, 0.3, 0.2, 0.3, 0.02);
      level.sendParticles(ParticleTypes.WITCH, this.getX(), this.getY() + 1.0, this.getZ(), 3, 0.3, 0.4, 0.3, 0.0);
   }

   /// The experience points he holds now (his levels and the bar; `totalExperience` misses levels given by command).
   static int heldPoints(Player player) {
      int points = 0;
      for (int lvl = 0; lvl < player.experienceLevel; lvl++) {
         points += lvl >= 30 ? 112 + (lvl - 30) * 9 : lvl >= 15 ? 37 + (lvl - 15) * 5 : 7 + lvl * 2;
      }

      return points + Math.round(player.experienceProgress * player.getXpNeededForNextLevel());
   }

   void bossTick(ServerLevel level) {
      if (this.hasMaster()) {
         this.phase = 0;
         return;
      }

      if (!this.wild()) {
         return;                     // in a scene (her pounce or the binding): the fight waits
      }

      if (this.knockedOut) {
         this.tickKnockout();
         return;
      }

      if (this.standUpTicks > 0 && --this.standUpTicks == 0) {
         this.setCurrentAction(Action.NULL);
      }

      this.guards.removeIf(guard -> !guard.isAlive());
      this.healFromCrystals(level);
      if (this.recentDamageTimer > 0 && --this.recentDamageTimer == 0) {
         this.recentDamage = 0.0F;
      }
      this.clankTicks = Math.max(0, this.clankTicks - 1);

      Player target = this.findTarget(level);
      if (target == null) {
         if (this.phase > 0 && ++this.idleTicks > 200) {
            this.resetFight();
         } else if (this.phase > 0) {
            this.fight.stop();
         }

         return;
      }

      this.idleTicks = 0;
      this.fight.attacks.tick();
      if (this.phase == 0) {
         this.phase = 1;
         this.announce(level, "amalyth.boss.awaken");
         this.roar(level, 30);
         this.voice("giggle", 0.95F);
      }

      int phase = this.getHealth() > MAX_HEALTH * 0.7F ? 1 : this.getHealth() > MAX_HEALTH * 0.35F ? 2 : 3;
      if (phase > this.phase) {
         this.phase = phase;
         this.fight.stop();
         this.staggerTicks = 0;
         this.announce(level, "amalyth.boss.phase" + phase);
         this.roar(level, 40);
         this.voice("hmph", phase == 3 ? 0.9F : 1.0F);
      }

      if (this.roarTicks > 0) {
         this.roarTicks--;
         this.lookAt(target.position());
         this.getNavigation().stop();
         this.setDeltaMovement(this.getDeltaMovement().multiply(0.5, this.isNoGravity() ? 0.5 : 1.0, 0.5));
         return;
      }

      if (this.staggerTicks > 0) {               // stunned: the biggest opening
         this.getNavigation().stop();
         this.setDeltaMovement(this.getDeltaMovement().multiply(0.5, 1.0, 0.5));
         if (--this.staggerTicks == 0) {
            this.playMove("");
            this.fight.recover = 10;
         }
         return;
      }

      // the queen stays on her island
      if (this.endQueen && !this.fight.busy() && this.position().distanceTo(podium(level)) > LEASH) {
         this.blinkTo(level, podium(level).add(0.0, 1.0, 0.0));
      }

      this.fight.tick(level, target);
   }

   /// Every cast stops (a new phase, a stagger, the target lost).
   void cancelCasts() {
      this.fight.stop();
      if (this.getCurrentAction() != Action.NULL && this.step() == null && !this.knockedOut) {
         this.setCurrentAction(Action.NULL);
      }
   }

   /// The player she fights: the one she has, while he is in reach, else the nearest one she can see.
   Player findTarget(ServerLevel level) {
      Player current = this.targetId == null ? null : level.getPlayerByUUID(this.targetId);
      if (fightable(current) && current.level() == level && this.distanceTo(current) < LOSE_RANGE) {
         return current;
      }

      this.targetId = null;
      Player nearest = null;
      double best = AGGRO_RANGE;
      for (Player player : level.players()) {
         double distance = this.distanceTo(player);
         if (fightable(player) && distance < best && this.hasLineOfSight(player)) {
            nearest = player;
            best = distance;
         }
      }

      if (nearest != null) {
         this.targetId = nearest.getUUID();
      }

      return nearest;
   }

   /// SERVER: the player she fights, or null (her dragon charges spawn their guards near him).
   public Player fightTarget() {
      return this.targetId == null ? null : this.level().getPlayerByUUID(this.targetId);
   }

   static boolean fightable(Player player) {
      return player != null && player.isAlive() && !player.isCreative() && !player.isSpectator();
   }

   void lookAt(Vec3 at) {
      float yaw = (float)(Mth.atan2(at.z - this.getZ(), at.x - this.getX()) * (180.0 / Math.PI)) - 90.0F;
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      this.yHeadRot = yaw;
   }

   void flyTowards(Vec3 goal, double maxSpeed) {
      this.setNoGravity(true);
      this.getNavigation().stop();
      Vec3 to = goal.subtract(this.position());
      Vec3 velocity = this.getDeltaMovement().scale(0.85).add(to.normalize().scale(Math.min(to.length(), 1.0) * 0.09));
      if (velocity.length() > maxSpeed) {
         velocity = velocity.normalize().scale(maxSpeed);
      }

      this.setDeltaMovement(velocity);
      this.needsSync = true;
   }

   void land() {
      if (this.isNoGravity()) {
         this.setNoGravity(false);
      }

      if (this.getCurrentAction() == Action.FLY) {
         this.setCurrentAction(Action.NULL);
      }
   }

   /// A roar: a pause in which she can't be hurt (it clanks); a ring shows the push it sends out, close by.
   void roar(ServerLevel level, int ticks) {
      this.roarTicks = ticks;
      this.fight.stop();
      this.playMove("roar");
      level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ENDER_DRAGON_GROWL, this.getSoundSource(), 3.0F, 1.0F);
      this.fight.attacks.ring(this.position(), 0.0F, 5.0F, 2.5F, AmalythFight.VOID, 15,
         com.goonercraft.boss.BossAttacks.Hit.of(0.0F).then((p, t) -> AmalythFight.push(p, t.a, 1.2, 0.35)));
      this.fight.attacks.shake(this.position(), 30.0F, 0.2F, Math.min(30, ticks));
   }

   /// Galath's dragon charges, hit back at her: they still hurt and stagger her (she has none of her own now).
   public void hitByCharge(EnergyBallEntity charge) {
      if (this.level() instanceof ServerLevel level) {
         this.hurtServer(level, this.damageSources().explosion(charge, null), 25.0F);
         this.stagger(40);
      }
   }

   /// Caught: she rides him right there (Galath's leech scene, scenes/amalyth/catch.json) until he breaks free or she has
   /// drained him ([AmalythCatch]).
   boolean pin(ServerLevel level, ServerPlayer player) {
      SceneDefinition scene = this.scenes().named("catch");
      if (scene == null || !this.wild() || !fightable(player) || player.isPassenger() || player.isSleeping()
         || BaseGirlEntity.getActiveSceneInfo(player) != null) {
         return false;
      }

      this.catching.reset();
      this.pounced = player.getUUID();
      this.setCurrentAction(Action.NULL);
      this.land();
      this.beginScene(scene, player, new Vec3(player.getX(), com.goonercraft.boss.BossAttacks.floor(level, player.position()).y, player.getZ()), this.getYRot());
      return true;
   }

   /// A magic circle at `at` for `life` ticks (drawn by client.renderer.AmalythEffects): flat on the ground, or upright
   /// facing along `normal` (her air breath, her barrage), `size` times her teleport circle.
   void addCircle(ServerLevel level, Vec3 at, int life) {
      this.addCircle(level, at.add(0.0, 0.05, 0.0), life, new Vec3(0.0, 1.0, 0.0), 1.0F);
   }

   void addCircle(ServerLevel level, Vec3 at, int life, Vec3 normal, float size) {
      long now = level.getGameTime();
      StringBuilder kept = new StringBuilder();
      for (String circle : this.entityDataManager.get(CIRCLES).split("\\|")) {
         String[] f = circle.split(";");
         if (f.length == 9 && Long.parseLong(f[3]) + Integer.parseInt(f[4]) > now) {
            kept.append(circle).append('|');
         }
      }

      kept.append(String.format(java.util.Locale.ROOT, "%.2f;%.2f;%.2f;%d;%d;%.3f;%.3f;%.3f;%.2f", at.x, at.y, at.z, now, life, normal.x,
         normal.y, normal.z, size));
      this.entityDataManager.set(CIRCLES, kept.toString());
   }

   boolean blinkTo(ServerLevel level, Vec3 spot) {
      Vec3 from = this.position();
      this.teleportTo(spot.x, spot.y, spot.z);
      this.getNavigation().stop();
      level.sendParticles(ParticleTypes.PORTAL, from.x, from.y + 1.2, from.z, 40, 0.3, 0.8, 0.3, 0.2);
      level.sendParticles(ParticleTypes.PORTAL, spot.x, spot.y + 1.2, spot.z, 40, 0.3, 0.8, 0.3, 0.2);
      level.playSound(null, from.x, from.y, from.z, SoundEvents.ENDERMAN_TELEPORT, this.getSoundSource(), 1.0F, 0.8F);
      this.playSound(SoundEvents.ENDERMAN_TELEPORT, 1.0F, 0.8F);
      return true;
   }

   Vec3 freeAt(ServerLevel level, Vec3 spot) {
      AABB box = this.getBoundingBox().move(spot.subtract(this.position()));
      return level.hasChunkAt(BlockPos.containing(spot)) && level.noCollision(this, box) ? spot : null;
   }

   /// Solid ground within 6 blocks below `spot` with room for her, or null.
   Vec3 groundNear(ServerLevel level, Vec3 spot) {
      BlockPos pos = BlockPos.containing(spot).above(3);
      for (int i = 0; i < 9; i++, pos = pos.below()) {
         if (level.hasChunkAt(pos) && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP) && !level.getBlockState(pos).liquid()) {
            Vec3 found = this.freeAt(level, new Vec3(spot.x, pos.getY(), spot.z));
            if (found != null) {
               return found;
            }
         }
      }

      return null;
   }

   /// End crystals heal her only while she is linked to one (her crystal link, its beam on her), 1 health every half
   /// second. Breaking that crystal drops her, stunned (AmalythFight#crystalLink).
   void healFromCrystals(ServerLevel level) {
      if (this.shielded && this.tickCount % 10 == 0 && this.getHealth() < this.getMaxHealth()) {
         this.heal(1.0F);
      }
   }

   void releaseHealer() {
      if (this.healer != null) {
         this.healer.setBeamTarget(null);
         this.healer = null;
      }
   }

   /// No player left to fight: back on her feet and healed, but only to the top of the phase she reached (progress
   /// past a phase is never lost), bar gone.
   void resetFight() {
      int reached = this.phase;
      this.coverUp();
      this.phase = 0;
      this.idleTicks = 0;
      this.targetId = null;
      this.roarTicks = 0;
      this.staggerTicks = 0;
      this.shielded = false;
      this.cancelCasts();
      float top = reached >= 3 ? MAX_HEALTH * 0.35F : reached == 2 ? MAX_HEALTH * 0.7F : MAX_HEALTH;
      this.setHealth(Math.max(this.getHealth(), top));
      this.setNoGravity(false);
      this.releaseHealer();
      this.dismissGuards();
   }

   void dismissGuards() {
      for (net.minecraft.world.entity.Mob guard : this.guards) {
         guard.discard();
      }

      this.guards.clear();
   }

   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
         return super.hurtServer(level, source, amount);
      }

      if (this.knockedOut || source.getEntity() == this || source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypes.DRAGON_BREATH)) {
         return false;
      }

      if (this.roarTicks > 0 || this.shielded) {                 // she ignores it: a clank and sparks, so he knows why
         if (this.clankTicks == 0 && source.getEntity() instanceof Player) {
            this.clankTicks = 8;
            level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ANVIL_LAND, this.getSoundSource(), 0.6F, 1.6F);
            this.fight.attacks.spark(this.getBoundingBox().getCenter(), 0xC8C8D2, 10);
         }
         return false;
      }

      amount = Math.min(amount, MAX_HIT);
      if (source.getEntity() instanceof Player player && fightable(player) && this.wild()) {
         if (this.targetId == null || this.phase == 0) {
            this.targetId = player.getUUID();
         }

         if (source.getDirectEntity() != player && player.distanceTo(this) > 24.0) {
            amount *= 0.5F;                                      // sniped from far away: half
         }

         if (this.hurtVoiceTicks == 0 && this.random.nextInt(3) == 0) {
            this.hurtVoiceTicks = 60;
            this.voice("hmph", 0.95F + this.random.nextFloat() * 0.15F);
         }
      }

      boolean hurt = super.hurtServer(level, source, amount);
      if (hurt && this.phase > 0) {
         this.fight.attacks.spark(this.getBoundingBox().getCenter(), 0xFF3CDC, 8);
         if (this.recentDamageTimer == 0) {
            this.recentDamageTimer = STAGGER_TIME;
         }
         this.recentDamage += amount;
         if (this.recentDamage >= STAGGER && this.staggerTicks == 0 && this.roarTicks == 0) {
            this.recentDamage = 0.0F;
            this.recentDamageTimer = 0;
            level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ENDER_DRAGON_HURT, this.getSoundSource(), 2.0F, 1.2F);
            this.stagger(60);
         }
      }
      return hurt;
   }

   /// Wild, she falls instead of dying (5 minutes, then she gets up at full health); bound, she gets up after 30 s.
   @Override
   public void onDeath(DamageSource source) {
      if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
         super.onDeath(source);
         return;
      }

      this.setHealth(1.0F);
      this.knockOut();
   }

   public void knockOut() {
      this.knockedOut = true;
      this.knockoutTicks = this.hasMaster() ? KNOCKOUT_TICKS - 600 : 0;
      this.phase = 0;
      this.targetId = null;
      this.roarTicks = 0;
      this.staggerTicks = 0;
      this.shielded = false;
      this.cancelCasts();
      this.dismissGuards();
      this.setNoGravity(false);
      this.getNavigation().stop();
      this.releaseHealer();
      this.setCurrentAction(this.onGround() ? Action.KNOCK_OUT_GROUND : Action.KNOCK_OUT_FLY);
      if (this.level() instanceof ServerLevel level && !this.hasMaster()) {
         this.announce(level, "amalyth.boss.fallen");
         this.announce(level, "amalyth.boss.fallen_hint");
         this.voice("ahh", 0.9F);
         level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ENDER_DRAGON_HURT, this.getSoundSource(), 3.0F, 0.7F);
      }
   }

   void tickKnockout() {
      if (this.getCurrentAction() == Action.KNOCK_OUT_FLY && this.onGround()) {
         this.setCurrentAction(Action.KNOCK_OUT_GROUND);
      }

      this.getNavigation().stop();
      if (++this.knockoutTicks >= KNOCKOUT_TICKS) {
         this.knockedOut = false;
         this.setHealth(this.getMaxHealth());
         this.setCurrentAction(Action.KNOCK_OUT_STAND_UP);
         this.standUpTicks = 40;
      }
   }

   /// A line of hers in chat for everyone within 64 blocks.
   void announce(ServerLevel level, String key) {
      for (Player player : level.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(64.0))) {
         player.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.LIGHT_PURPLE));
      }
   }

   // ---- boss bar and the End -----------------------------------------------------------------------------------

   void updateBars(ServerLevel level) {
      EnderDragonFight fight = this.queenFight(level);
      boolean show = this.phase > 0 && !this.knockedOut && !this.hasMaster();
      float progress = this.knockedOut ? 0.0F : this.getHealth() / this.getMaxHealth();
      if (fight != null) {
         this.bossBar.setVisible(false);
         EnderDragon proxy = this.proxy(level, fight);
         if (proxy != null) {
            proxy.setHealth(Math.max(0.01F, progress) * proxy.getMaxHealth());
            fight.updateDragon(proxy);
         }

         return;
      }

      this.bossBar.setVisible(show);
      this.bossBar.setProgress(progress);
      this.bossBar.setColor(this.phase == 3 ? BossEvent.BossBarColor.RED : this.phase == 2 ? BossEvent.BossBarColor.PINK : BossEvent.BossBarColor.PURPLE);
      if (this.tickCount % 20 == 0) {
         for (ServerPlayer player : List.copyOf(this.bossBar.getPlayers())) {
            if (player.level() != level || player.distanceTo(this) > 64.0) {
               this.bossBar.removePlayer(player);
            }
         }

         for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, this.getBoundingBox().inflate(64.0))) {
            this.bossBar.addPlayer(player);
         }
      }
   }

   @Override
   public void stopSeenByPlayer(ServerPlayer player) {
      super.stopSeenByPlayer(player);
      this.bossBar.removePlayer(player);
   }

   @Override
   public void remove(RemovalReason reason) {
      if (!this.level().isClientSide()) {
         AmalythSummons.removed(this, reason);   // unloaded or gone: back into her crystal
      }

      super.remove(reason);
      this.bossBar.removeAllPlayers();
      this.releaseHealer();
   }

   /// The dragon fight she stands in for, while it is not won yet; else null.
   EnderDragonFight queenFight(ServerLevel level) {
      EnderDragonFight fight = this.endQueen && level.dimension() == Level.END ? level.getDragonFight() : null;
      return fight != null && !fight.hasPreviouslyKilledDragon() && fight.dragonUUID() != null ? fight : null;
   }

   EnderDragon proxy(ServerLevel level, EnderDragonFight fight) {
      if (this.proxy == null) {
         this.proxy = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.EVENT);
         if (this.proxy == null) {
            return null;
         }

         this.proxy.setCustomName(Component.translatable("character.amalyth.title"));
      }

      this.proxy.setUUID(fight.dragonUUID());
      return this.proxy;
   }

   static Vec3 podium(ServerLevel level) {
      return Vec3.atBottomCenterOf(level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, EnderDragonFight.getPodiumLocation(BlockPos.ZERO)));
   }

   /// Game-bus listener (registered in `ForgeEventHandler`): Amalyth replaces the ender dragon. Until the first fight
   /// is won the dragon never joins the End; she waits on the exit portal's pillar instead (spawned when a player
   /// comes within 160 blocks and no queen is there). Respawned dragons (end crystals on the portal) are vanilla.
   public static class EndQueen {
      @SubscribeEvent
      public void onJoin(EntityJoinLevelEvent event) {
         if (event.getEntity() instanceof EnderDragon && event.getLevel() instanceof ServerLevel level && level.dimension() == Level.END) {
            EnderDragonFight fight = level.getDragonFight();
            if (fight != null && !fight.hasPreviouslyKilledDragon()) {
               event.setCanceled(true);
            }
         }
      }

      @SubscribeEvent
      public void onLevelTick(LevelTickEvent.Post event) {
         if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.END || level.getGameTime() % 40 != 0) {
            return;
         }

         EnderDragonFight fight = level.getDragonFight();
         if (fight == null || fight.hasPreviouslyKilledDragon()) {
            return;
         }

         BlockPos origin = EnderDragonFight.getPodiumLocation(BlockPos.ZERO);
         if (!level.hasChunkAt(origin)) {
            return;
         }

         Vec3 podium = podium(level);
         boolean near = level.players().stream().anyMatch(player -> !player.isSpectator() && player.position().distanceTo(podium) < 160.0);
         if (!near || !level.getEntitiesOfClass(AmalythEntity.class, new AABB(origin).inflate(192.0), amalyth -> amalyth.endQueen).isEmpty()) {
            return;
         }

         AmalythEntity queen = new AmalythEntity(level);
         queen.endQueen = true;
         queen.snapTo(podium.x, podium.y, podium.z, 180.0F, 0.0F);
         level.addFreshEntity(queen);
      }
   }

   // ---- defeat, binding, what she offers after -------------------------------------------------------------------

   /// Wild, she has no menu (a line instead); fallen, a right-click starts the binding scene.
   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (this.hasMaster() && (this.isVehicle() || this.dismissTicks > 0 || this.handoverTicks > 0 || this.handingCrystal())) {
         return true;
      }

      if (this.hasMaster() && this.level().isClientSide() && this.getCurrentAction() == Action.NULL
         && player.getUUID().toString().equals(this.entityDataManager.get(MASTER))) {
         // her master's menu: riding her (free, she is his) and her scenes
         List<SceneDefinition> scenes = this.scenesFor(player);
         java.util.List<String> options = new java.util.ArrayList<>(scenes.stream().map(scene -> scene.menu).toList());
         java.util.List<net.minecraft.world.item.ItemStack> prices = new java.util.ArrayList<>(scenes.stream().map(this::scenePrice).toList());
         options.add(0, RIDE);
         prices.add(0, net.minecraft.world.item.ItemStack.EMPTY);
         options.add(this.entityDataManager.get(OUTFIT_INDEX) == 0 ? "dress" : "strip");   // under her ride, as Galath's
         prices.add(net.minecraft.world.item.ItemStack.EMPTY);
         openInventoryGui(player, this, options.toArray(String[]::new), prices.toArray(net.minecraft.world.item.ItemStack[]::new), false);
         return true;
      }

      if (this.hasMaster()) {
         return super.processInteract(player, hand);
      }

      if (!this.level().isClientSide() && player instanceof ServerPlayer serverPlayer) {
         if (this.knockedOut && this.getCurrentAction() == Action.KNOCK_OUT_GROUND) {
            this.startBinding(serverPlayer);
         } else if (!this.knockedOut) {   // her End, or wherever he met her; in creative he can't fight her: how to bind her
            serverPlayer.sendOverlayMessage(Component.translatable(this.level().dimension() == Level.END ? "amalyth.wild" : "amalyth.wild_away")
               .withStyle(ChatFormatting.LIGHT_PURPLE));
            if (!fightable(serverPlayer)) {
               serverPlayer.sendSystemMessage(Component.translatable("amalyth.creative_hint").withStyle(ChatFormatting.GRAY));
            }
         }
      }

      return true;
   }

   /// The binding (scene "bind", Galath's corruption): where she lies knocked out, turned the way he faces; he looks down
   /// at her back, then (its `corrupt_cam`) from beside her.
   public void startBinding(ServerPlayer player) {
      SceneDefinition scene = this.scenes().named("bind");
      if (scene == null || this.getInteractionPlayerUUID() != null) {
         return;
      }

      this.knockedOut = false;
      this.bindingPartner = player.getUUID();
      this.setCurrentAction(Action.NULL);
      this.beginScene(scene, player, this.position(), player.getYRot());
   }

   /// CLIENT: what her scene files' hooks show: `creampie` (his load running out of her, as Galath's), `tail_track`
   /// (her tail scene: his tip and her back tracked ahead of the finish) and `tail_cum` (he comes up over her back).
   @Override
   protected void onSceneHook(String hook) {
      switch (hook) {
         case "creampie" -> {
            if (!CumLeak.condomCaughtIt(this)) {
               com.goonercraft.client.entity.CumTrails.registerTrail(new com.goonercraft.client.renderer.DynamicTrailRenderer(100,
                  girl -> com.goonercraft.util.VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 0.6F), this.getYawRotation()),
                  girl -> girl.getCachedBoneOffset("creampiePos").add(girl.getTargetPosition()), this, 0.6F, 0.5F));
            }
         }
         case "tail_track" -> com.goonercraft.client.fluid.GirlCum.track(this, "nut", "upperBody");
         case "tail_cum" -> com.goonercraft.client.fluid.GirlCum.aimed(this, () -> com.goonercraft.client.fluid.GirlCum.bone(this, "nut"),
            () -> com.goonercraft.client.fluid.GirlCum.bone(this, "upperBody"), 5, 0.24);
         case "bind_seal" -> this.bindSealBurst();
         case "bed_burst" -> this.bedBurst();
         default -> {
         }
      }
   }

   /// CLIENT: the binding seals (her bind scene's `bind_seal`): a ring of light rises off the ground round the pair,
   /// glyphs pour into her chest from all sides and a purple puff bursts there.
   private void bindSealBurst() {
      double x = this.getX(), y = this.getY(), z = this.getZ();
      double chest = y + this.getBbHeight() * 0.6;
      for (int i = 0; i < 32; i++) {
         double a = i * (Math.PI * 2.0 / 32.0);
         this.level().addParticle(ParticleTypes.END_ROD, x + Math.cos(a) * 1.4, y + 0.1, z + Math.sin(a) * 1.4, 0.0, 0.05, 0.0);
      }
      for (int i = 0; i < 60; i++) {   // the enchant glyph flies from (pos + speed) to pos
         double a = this.random.nextDouble() * Math.PI * 2.0, r = 1.2 + this.random.nextDouble() * 0.8;
         this.level().addParticle(ParticleTypes.ENCHANT, x, chest, z, Math.cos(a) * r, this.random.nextDouble() * 1.2 - 0.3, Math.sin(a) * r);
      }
      for (int i = 0; i < 20; i++) {
         this.level().addParticle(ParticleTypes.WITCH, x + this.random.nextGaussian() * 0.3, chest + this.random.nextGaussian() * 0.25,
            z + this.random.nextGaussian() * 0.3, 0.0, 0.0, 0.0);
      }
   }

   /// CLIENT: her bed breaks out of the ground under her (her missionary's `bed_burst`): stone flies, dust rolls out.
   private void bedBurst() {
      float yaw = this.yBodyRot * Mth.DEG_TO_RAD;
      double bx = this.getX() + Mth.sin(yaw) * 0.45, bz = this.getZ() - Mth.cos(yaw) * 0.45;   // the bed lies behind her
      var stone = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState());
      for (int i = 0; i < 90; i++) {
         double x = bx + (this.random.nextDouble() - 0.5) * 1.6, z = bz + (this.random.nextDouble() - 0.5) * 1.6;
         this.level().addParticle(stone, x, this.getY() + 0.1, z, (x - bx) * 0.4, 0.25 + this.random.nextDouble() * 0.35, (z - bz) * 0.4);
      }
      for (int i = 0; i < 28; i++) {
         double a = i * (Math.PI * 2.0 / 28.0);
         this.level().addParticle(ParticleTypes.CLOUD, bx + Math.cos(a) * 0.7, this.getY() + 0.1, bz + Math.sin(a) * 0.7, Math.cos(a) * 0.14, 0.02, Math.sin(a) * 0.14);
         this.level().addParticle(ParticleTypes.WITCH, bx + Math.cos(a) * 0.6, this.getY() + 0.3, bz + Math.sin(a) * 0.6, 0.0, 0.1, 0.0);
      }
   }

   /// Blocks of open sky over her her sitting scene needs: she flies up with him.
   static final int SIT_HEIGHT = 9;

   /// SERVER: nothing over her that she would fly him into.
   private boolean openAbove() {
      for (int y = 2; y <= SIT_HEIGHT; y++) {
         BlockPos pos = this.blockPosition().above(y);
         if (!this.level().getBlockState(pos).getCollisionShape(this.level(), pos).isEmpty()) {
            return false;
         }
      }

      return true;
   }

   /// SERVER: mile high (middle click while riding her, high enough over the ground): she takes him off her back and
   /// into her arms, the scene plays where she hangs in the air, and he is back on her back as it ends ([#onSceneEnded]).
   void mileHigh(ServerLevel level, ServerPlayer player) {
      SceneDefinition scene = this.scenes().named("mile_high");
      if (scene == null || this.getFirstPassenger() != player || this.step() != null || this.getInteractionPlayerUUID() != null) {
         return;
      }

      int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, this.getBlockX(), this.getBlockZ());
      if (this.getY() - ground < MILE_HEIGHT) {
         player.sendOverlayMessage(Component.translatable("amalyth.mile.low", MILE_HEIGHT).withStyle(ChatFormatting.LIGHT_PURPLE));
         return;
      }

      player.stopRiding();
      this.timedMove("", 1.0F, 0);
      this.setCurrentAction(Action.NULL);
      this.mileRider = player.getUUID();
      this.beginScene(scene, player, this.position(), this.getYRot());
   }

   /// SERVER: her scene ended; the binding scene binds her to its player.
   @Override
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
      if (!(this.level() instanceof ServerLevel level) || partner == null) {
         return;
      }

      if (partner.equals(this.mileRider)) {        // mile high: he rides on, high up where it ended
         this.mileRider = null;
         if (level.getPlayerByUUID(partner) instanceof ServerPlayer player && !player.isPassenger() && player.isAlive()) {
            player.setNoGravity(false);
            player.noPhysics = false;
            player.startRiding(this, true, true);
            this.setCurrentAction(Action.CONTROLLED_FLIGHT);
            this.setNoGravity(true);
            this.noPhysics = false;
            this.jumpWas = true;
         }
      } else if (partner.equals(this.bindingPartner)) {
         this.bindingPartner = null;
         this.bind(level, partner);
      } else if (partner.equals(this.pounced)) {          // her catch is over: she blinks away, the fight goes on
         this.pounced = null;
         this.fight.recover = 60;
         Player player = level.getPlayerByUUID(partner);
         boolean thrownOff = this.catching.escaped;
         this.catching.reset();
         if (thrownOff && player != null) {               // he broke free: thrown off him, stunned, his turn
            float yaw = this.getYRot() * Mth.DEG_TO_RAD;
            Vec3 back = this.fight.reach(level, this.position(), new Vec3(Mth.sin(yaw), 0.0, -Mth.cos(yaw)), 2.5);
            this.setPos(back.x, back.y, back.z);
            this.lookAt(player.position());
            this.stagger(60);
            return;
         }

         for (int attempt = 0; player != null && attempt < 20; attempt++) {
            double angle = this.random.nextDouble() * Math.PI * 2.0;
            Vec3 spot = this.groundNear(level, player.position().add(Math.cos(angle) * 10.0, 0.0, Math.sin(angle) * 10.0));
            if (spot != null) {
               this.addCircle(level, this.position(), CIRCLE_AFTER);
               this.blinkTo(level, spot);
               this.addCircle(level, spot, CIRCLE_AFTER);
               break;
            }
         }
      }
   }

   public void bind(ServerLevel level, UUID partner) {
      this.coverUp();
      this.entityDataManager.set(MASTER, partner.toString());
      this.setHealth(this.getMaxHealth());
      this.phase = 0;
      this.homePos = this.position();
      ServerPlayer player = level.getServer().getPlayerList().getPlayer(partner);
      if (player != null) {
         SlaveName.give(this, player);
         PlayerProgress.update(player, progress -> progress.addReputation(this.sceneFolder(), 2));
         int toFriend = com.goonercraft.progress.Bond.THRESHOLDS[2] - com.goonercraft.progress.Bond.points(player, this);
         if (toFriend > 0) {   // bound boss girls start at bond level 2
            com.goonercraft.progress.Bond.add(player, this, toFriend);
         }

         com.goonercraft.story.Story.set(player, com.goonercraft.story.Story.AMALYTH_BOUND);
         player.sendSystemMessage(Component.translatable("amalyth.bound").withStyle(ChatFormatting.LIGHT_PURPLE));
         player.sendSystemMessage(Component.translatable("amalyth.bound_hint").withStyle(ChatFormatting.GRAY));
      }

      this.voice("mmm", 1.0F);
      this.fight.stop();
      this.playMove("");
      this.setNoGravity(false);
      this.bossBar.removeAllPlayers();

      EnderDragonFight fight = this.queenFight(level);
      if (fight != null) {
         EnderDragon proxy = this.proxy(level, fight);
         if (proxy != null) {
            fight.setDragonKilled(proxy);
            ExperienceOrb.award(level, this.position(), 12000);
         }
      }

      this.endQueen = false;

      // her crystal: from now on she can go into it and come out of it; he gets it from her hands, once ever
      if (AmalythSummons.bound(this, partner) && player != null) {
         this.startHandover(player);
      }
   }

   /// Her scenes start as Galath's do: the ride where she stands, the partner under her; the anal scene with him beside
   /// her looking down (Galath's `corrupt_cam`); the bed scenes (her morning blowjob and its packs) need a bed - she
   /// lies the partner in the nearest one within 8 blocks and kneels at its side, as Galath does when she wakes him
   /// up. Where the partner stands and faces: the scene's `partner_pose`; how far he looks down: [#partnerPitch].
   @Override
   void startRequestedScene() {
      String request = this.entityDataManager.get(GIRL_HAND_STATES);
      if (request.startsWith("#")) {   // not a scene: her ride (menu) or a ridden move (the rider's mouse buttons)
         this.entityDataManager.set(GIRL_HAND_STATES, "");
         UUID asker = this.getInteractionPlayerUUID();
         Player player = this.getFirstPassenger() instanceof Player rider ? rider : asker == null ? null : this.level().getPlayerByUUID(asker);
         if (player instanceof ServerPlayer serverPlayer && this.level() instanceof ServerLevel level) {
            this.rideRequest(level, serverPlayer, request);
         }

         return;
      }

      SceneDefinition scene = request.isEmpty() ? null : SceneDefinitions.get(request);
      if (scene == null || !scene.girl.equals(this.sceneFolder())) {
         return;
      }

      this.entityDataManager.set(GIRL_HAND_STATES, "");
      UUID partner = this.getInteractionPlayerUUID();
      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (!(player instanceof ServerPlayer serverPlayer) || this.getCurrentAction() != Action.NULL || !this.scenes().allowed(scene, serverPlayer)) {
         this.setInteractionPlayerUUID(null);
         return;
      }

      if ("sitting".equals(this.scenes().baseName(GirlScenes.name(scene))) && !this.openAbove()) {
         serverPlayer.sendOverlayMessage(Component.translatable("amalyth.sitting.low").withStyle(ChatFormatting.LIGHT_PURPLE));
         this.setInteractionPlayerUUID(null);
         return;
      }

      // every scene starts where she stands, facing the partner (her bed is her hoard: hoard.json brings it along)
      float yaw = (float)(Mth.atan2(player.getZ() - this.getZ(), player.getX() - this.getX()) * (180.0 / Math.PI)) - 90.0F;
      Vec3 ground = this.level() instanceof ServerLevel level ? this.groundNear(level, this.position()) : null;   // (she may hover: her bed stands on it)
      this.beginScene(scene, serverPlayer, ground != null ? ground : this.position(), yaw);
   }

   BlockPos nearestBed() {
      BlockPos best = null;
      double bestDistance = Double.MAX_VALUE;
      for (BlockPos pos : BlockPos.betweenClosed(this.blockPosition().offset(-8, -3, -8), this.blockPosition().offset(8, 3, 8))) {
         BlockState state = this.level().getBlockState(pos);
         if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
            double distance = pos.distSqr(this.blockPosition());
            if (distance < bestDistance) {
               bestDistance = distance;
               best = pos.immutable();
            }
         }
      }

      return best;
   }

   /// How far the partner looks down at the start of a scene (Galath's cameras): her anal scene 15, in bed -10.
   static float partnerPitch(String base, float current) {
      return switch (base) {
         case "anal" -> 15.0F;
         case "bind" -> 80.0F;     // Galath's: down at her under him, until `corrupt_cam`
         case "catch" -> GalathFlightData.LEECH_PITCH;   // on his back, looking up at her
         default -> current;
      };
   }

   /// SERVER: starts a scene with her at `at` facing `yaw` (like [DataSceneGirlEntity#startRequestedScene], which
   /// places her where she stands, facing the partner).
   void beginScene(SceneDefinition scene, ServerPlayer player, Vec3 at, float yaw) {
      this.getNavigation().stop();
      this.setDeltaMovement(0.0, 0.0, 0.0);
      this.setPos(at.x, at.y, at.z);
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      this.yHeadRot = yaw;
      this.setTargetPosition(at);
      this.setYawRotation(yaw);
      this.entityDataManager.set(IS_ANCHORED, true);
      this.setNoGravity(true);
      this.noPhysics = true;
      player.setNoGravity(true);
      player.noPhysics = true;
      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), player);
      Vec3 pos = this.partnerPosition(scene);
      player.teleportTo((ServerLevel)this.level(), pos.x, pos.y, pos.z, java.util.Set.of(), yaw + (float)scene.partnerPose[3],
         partnerPitch(this.scenes().baseName(GirlScenes.name(scene)), player.getXRot()), false);
      this.setInteractionPlayerUUID(player.getUUID());
      this.scenePartner = player.getUUID();
      if (scene.undress && this.entityDataManager.get(OUTFIT_INDEX) != 0) {   // (bare already in her fight: what she wore is kept)
         this.outfitBefore = this.entityDataManager.get(OUTFIT_INDEX);
         this.entityDataManager.set(OUTFIT_INDEX, 0);
      }

      this.entityDataManager.set(SCENE, scene.id.toString());
      this.setCurrentAction(scene.startStep().action);
   }

   // ---- animation and saving ---------------------------------------------------------------------------------------

   /// CLIENT: her face outside scenes (scenes set theirs with `face` markers): the grin while she fights, the fire
   /// breath while she casts it, a pout when she has fallen, now and then a grin when she is idle.
   String idleFace() {
      String move = this.entityDataManager.get(MOVE);
      if (!move.isEmpty()) {
         String name = move.substring(0, move.indexOf('#'));
         return switch (name) {
            case "breath", "ride_breath" -> "fire";
            case "stagger", "pounce_miss" -> "pout";
            case "roar", "crack_slam", "dive_slam" -> "snarl";
            default -> "grin";
         };
      }
      return switch (this.getCurrentAction()) {
         case ATTACK_SWORD, FLY, SUMMON_SKELETON, BOW, GALATH_SUMMON, RAPE_PREPARE, RAPE_CHARGE -> "grin";
         case GALATH_DE_SUMMON -> "fire";
         case KNOCK_OUT_FLY, KNOCK_OUT_GROUND, KNOCK_OUT_STAND_UP -> "pout";
         default -> this.tickCount % 400 < 60 ? "grin" : "normal";
      };
   }

   /// CLIENT: the move animation playing on her action controller.
   String playingMove = "";

   /// Her own scene clips (tools/amalyth_scenes.py) pose her wings and hair themselves.
   static final String[] OWN_CLIPS = {".catch_", ".bind_", ".mile_", ".tail_", ".breath_", ".hoard_", ".mis_", ".sit_air_"};

   /// CLIENT: the running step is one of her own clips. Her movement layer's `null` (the scene's rest layer, played
   /// after the scene's own) keys her wings and hair to her standing pose: over these it would fold her wings and hang
   /// her hair as if she stood, so the layer plays `none` (keys nothing) under them.
   boolean ownClip() {
      SceneDefinition.Step step = this.step();
      if (step == null || step.animation == null) {
         return false;
      }

      for (String prefix : OWN_CLIPS) {
         if (step.animation.contains(prefix)) {
            return true;
         }
      }

      return false;
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      if ("movement".equals(event.getController().getName()) && this.ownClip()) {
         this.createAnimation("animation.amalyth.none", true, event);   // keys nothing (a stopped layer holds its last frame)
         return PlayState.CONTINUE;
      }

      if (this.step() == null && "eyes".equals(event.getController().getName())) {
         this.createAnimation("animation.amalyth.face_" + this.idleFace(), true, event);
         return PlayState.CONTINUE;
      }

      String move = this.entityDataManager.get(MOVE);
      if (!move.isEmpty() && this.step() == null && !this.knockedOut) {
         switch (event.getController().getName()) {
            case "action" -> {
               if (!move.equals(this.playingMove)) {          // a new move (or the same again): from its start
                  this.playingMove = move;
                  event.getController().clearAnimationCache();
                  int at = move.indexOf('@');
                  event.getController().setAnimationSpeed(at < 0 ? 1.0 : Double.parseDouble(move.substring(at + 1)));
               }
               this.createAnimation("animation.amalyth." + move.substring(0, move.indexOf('#')), false, event, true);
            }
            case "movement" -> this.createAnimation("animation.amalyth.null", true, event);
            case "eyes" -> this.createAnimation("animation.amalyth.face_" + this.idleFace(), true, event);
            default -> {
            }
         }
         return PlayState.CONTINUE;
      }
      if (!this.playingMove.isEmpty() && "action".equals(event.getController().getName())) {
         event.getController().setAnimationSpeed(1.0);      // back to normal speed for her ordinary animations
         this.playingMove = "";
      }

      String animation = switch (this.getCurrentAction()) {
         case FLY -> "idle_flying";
         case ATTACK_SWORD -> "attack";
         case SUMMON_SKELETON -> "summon_skeleton";
         case BOW -> "bowcharge";
         case GALATH_SUMMON -> "summon";
         case GALATH_DE_SUMMON, BOOST -> "boost";
         case CONTROLLED_FLIGHT -> "controlled_flight";
         case RAPE_PREPARE -> "rape_prepare";
         case RAPE_CHARGE -> "rape_charge";
         case KNOCK_OUT_FLY -> "knockout_air";
         case KNOCK_OUT_GROUND -> "knocked_out";
         case KNOCK_OUT_STAND_UP -> "knocked_out_stand_up";
         default -> null;
      };
      if (animation == null) {
         return super.animationPredicate(event);
      }

      switch (event.getController().getName()) {
         case "action", "movement" -> {
            if ("movement".equals(event.getController().getName()) && this.getCurrentAction() != Action.FLY
               && this.getCurrentAction() != Action.CONTROLLED_FLIGHT) {
               this.createAnimation("animation.amalyth.null", true, event);
               break;
            }

            // flying: both layers play her flight, as Galath's do (her standing pose on the movement layer held her
            // wing skin still while her wing bones beat: her wings looked like they didn't flap)
            String playing = animation;
            if (this.getCurrentAction() == Action.CONTROLLED_FLIGHT) {   // her wing beats quicken with her speed
               event.getController().setAnimationSpeed(RiddenFlight.flapSpeed(this));
            } else if (this.getCurrentAction() == Action.FLY && this.horizontalSpeed() > 0.12) {
               playing = "controlled_flight";   // flying along: her flight's wing beat; hanging in the air: her hover
               event.getController().setAnimationSpeed(RiddenFlight.flapSpeed(this));
            } else {
               event.getController().setAnimationSpeed(1.0);
            }
            this.createAnimation("animation.amalyth." + playing, true, event);
         }
         case "eyes" -> this.createAnimation("animation.amalyth.face_" + this.idleFace(), true, event);
         default -> {
         }
      }

      return PlayState.CONTINUE;
   }

   /// How far she moved since last tick, across the ground.
   double horizontalSpeed() {
      return Math.sqrt((this.getX() - this.xo) * (this.getX() - this.xo) + (this.getZ() - this.zo) * (this.getZ() - this.zo));
   }

   // ---- riding her (once she is bound to him) ----

   /// Her menu entry for riding.
   public static final String RIDE = "action.names.amalyth.ride";
   /// Boosts a ride starts with; one comes back every [#BOOST_REGEN] ticks.
   public static final int BOOSTS = 5;
   static final int BOOST_REGEN = 80;
   /// Ticks between two boosts: a mashed Space doesn't burn all five at once.
   static final int BOOST_GAP = 8;
   static final int BLINK_COOLDOWN = 60;
   static final int BREATH_COOLDOWN = 40;
   /// Ticks from his click to the fireball: her inhale (her breath animation played fast, the fire face on).
   static final int BREATH_CHARGE = 10;
   /// How far her ridden blink reaches (through walls) and the least it moves her.
   public static final double BLINK_RANGE = 32.0;
   static final double BLINK_MIN = 3.0;
   /// Her ridden steering is [RiddenFlight] (shared with Galath); her body's turn behind his look is what she banks on
   /// (client: [#bank]).
   static final double CRUISE = RiddenFlight.CRUISE;
   static final float TURN_RATE = RiddenFlight.TURN_RATE;
   /// Where he sits: on her back between the wings (her standing height 1.8 times 0.75), and how tall her box grows
   /// while he does, so he never pokes through a ceiling she fits under (no suffocating, no camera in the wall).
   static final double SEAT = 1.35;
   static final float RIDDEN_HEIGHT = 3.3F;
   /// Flap sound period while ridden: her controlled flight animation's wing beat (1.21 s).
   static final int FLAP_PERIOD = 24;
   /// The crystal hand-over: `animation.amalyth.give_coin` up to just before she would shrink into the crystal (Galath
   /// goes into her coin at 5.25 s; Amalyth stays out), the crystal in his hands at Galath's coin tick.
   static final int HANDOVER_GIVE = 95;
   static final int HANDOVER_END = 104;
   private int boosts = BOOSTS;
   private int boostRegen;
   private int boostGap;
   private int blinkCooldown;
   private int breathCooldown;
   private int breathCharge;
   private int flapTicks;
   /// Flying along with her master ([#followTick]): whether she is up, how long he has been still on the ground, where
   /// he was last tick and his smoothed speed, and where round him she is (an angle that creeps round).
   boolean companionFlying;
   private int followStill;
   private Vec3 followLast;
   private double followSpeed;
   private double orbit;
   /// Ticks since she last landed by him, and how long in a row he has been going fast: she takes off only once he
   /// keeps it up, and stays down a while after landing.
   private int groundTicks;
   private int fastTicks;
   /// The mob she fights for her master ([#assist]), the ticks to her next bolt and how long she has fought it.
   private net.minecraft.world.entity.LivingEntity assistTarget;
   private int assistCooldown;
   private int assistTicks;
   private boolean jumpWas;
   /// SERVER: a timed move (her ridden breath and blink, summon, de-summon, the hand-over) and the ticks until it clears.
   private String timedMove = "";
   private int timedMoveTicks;
   /// SERVER: the summon number she came out of her crystal with (AmalythSummons: an older copy is refused).
   int summonId;
   /// SERVER: ticks into her de-summon (0: none), her summon (standing still while she forms), the hand-over.
   private int dismissTicks;
   private int appearTicks;
   private int handoverTicks;
   private UUID handoverTo;
   /// CLIENT: her bank (roll, degrees, + into a right turn) and lean (pitch, degrees, + nose down) while ridden, with
   /// last tick's values for smooth frames (drawn on her `rotationTool` bone by OutfitGirlModel).
   public float bank;
   public float bankO;
   public float lean;
   public float leanO;
   /// CLIENT: her root bone was tilted last frame (OutfitGirlModel levels it once when the tilt ends, then leaves it to
   /// her animations: her hoard scenes recline her on it).
   public boolean rootTilted;

   /// Client: her rider's mouse buttons ask for a ridden move (`#breath`, `#blink`).
   public void rideCommand(String command) {
      this.changeDataParameterFromClient("animationFollowUp", command);
   }

   @Override
   public void doAction(String action, UUID uuid) {
      if (RIDE.equals(action)) {
         this.changeDataParameterFromClient("playerSheHasSexWith", uuid.toString());
         this.rideCommand("#ride");
         return;
      }

      if ("strip".equals(action) || "dress".equals(action)) {
         this.changeDataParameterFromClient("galathStrip", String.valueOf("strip".equals(action)));
         return;
      }

      super.doAction(action, uuid);
   }

   /// SERVER: the menu's ride (he climbs on her back) or a move while he rides her.
   void rideRequest(ServerLevel level, ServerPlayer player, String request) {
      boolean master = player.getUUID().toString().equals(this.entityDataManager.get(MASTER));
      if (!master || this.knockedOut || this.dismissTicks > 0) {
         return;
      }

      switch (request) {
         case "#ride" -> {
            this.setInteractionPlayerUUID(null);
            if (this.isVehicle() || player.isPassenger() || this.getCurrentAction() != Action.NULL || this.handoverTicks > 0 || this.step() != null) {
               return;
            }

            this.timedMove("", 1.0F, 0);
            this.getNavigation().stop();
            player.startRiding(this, true, true);
            this.boosts = BOOSTS;
            this.boostRegen = 0;
            this.boostGap = 0;
            this.flapTicks = 0;
            this.jumpWas = true;   // the Space that may still be down from the menu is no boost
            this.setCurrentAction(Action.CONTROLLED_FLIGHT);
            this.setNoGravity(true);
            this.setDeltaMovement(0.0, 0.55, 0.0);   // a beat of her wings takes them up
            this.playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.2F, 1.0F);
            this.voice("giggle", 1.05F);
            player.sendSystemMessage(Component.translatable("amalyth.ride.help").withStyle(ChatFormatting.LIGHT_PURPLE));
         }
         case "#breath" -> {
            if (this.getFirstPassenger() != player || this.breathCooldown > 0 || this.breathCharge > 0) {
               return;
            }

            this.breathCharge = BREATH_CHARGE;
            this.breathCooldown = BREATH_COOLDOWN;
            this.timedMove("ride_breath", 1.0F, 20);   // her ridden fire: rear back, snap forward as it leaves (tools/amalyth_moves.py)
            this.playSound(SoundEvents.ENDER_DRAGON_GROWL, 0.7F, 1.7F);
         }
         case "#blink" -> this.rideBlink(level, player, null);
         case "#mile" -> this.mileHigh(level, player);
         default -> {
            if (request.startsWith("#blink ")) {   // released after aiming: the spot his ghost of her showed
               String[] f = request.substring(7).split(" ");
               try {
                  this.rideBlink(level, player, new Vec3(Double.parseDouble(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2])));
               } catch (RuntimeException ex) {
                  this.rideBlink(level, player, null);
               }
            }
         }
      }
   }

   static final double FOLLOW_FLY_DISTANCE = 14.0;
   static final double FOLLOW_TELEPORT = 40.0;
   static final double FOLLOW_FAST = 0.25;
   static final int FOLLOW_LAND_AFTER = 40;

   /// SERVER, every tick while she is bound and free (not ridden, no scene, no move): her companion flight, as
   /// Galath's (GalathCompanion#tickFollow). She takes off when he goes fast (sprinting, flying, falling), gets far or
   /// is up above her, and flies along loosely round him: an angle fixed in the world that creeps round (his turning
   /// doesn't send her racing behind him), nearer and further, higher and lower, a little ahead when he is fast. Once
   /// he is slow on the ground a while she lands near him and walks again (her ground AI).
   void followTick(ServerLevel level) {
      Player master = this.hasMaster() ? this.getMasterPlayer() : null;
      Action action = this.getCurrentAction();
      if (master == null || master.isSpectator() || this.isVehicle() || this.step() != null || this.knockedOut || this.isAnchored()
         || this.getInteractionPlayerUUID() != null || !this.entityDataManager.get(MOVE).isEmpty() || action != Action.NULL && action != Action.FLY) {
         if (this.companionFlying && !this.isVehicle()) {
            this.companionFlying = false;
            this.setNoGravity(false);
         }

         this.followLast = null;
         return;
      }

      double dist = this.distanceTo(master);
      if (dist > FOLLOW_TELEPORT) {   // left far behind: she blinks to him
         this.teleportTo(master.getX(), master.getY() + 2.0, master.getZ());
         this.followLast = null;
         return;
      }

      Vec3 masterMotion = this.followLast == null ? Vec3.ZERO : master.position().subtract(this.followLast);
      this.followLast = master.position();
      this.followSpeed += (masterMotion.length() - this.followSpeed) * 0.15;   // smoothed: his moves reach the server unevenly
      this.followStill = this.followSpeed < 0.2 && master.onGround() ? this.followStill + 1 : 0;
      if (!this.companionFlying) {
         this.groundTicks++;
         this.fastTicks = this.followSpeed > FOLLOW_FAST ? this.fastTicks + 1 : 0;
         boolean above = !master.onGround() && dist > 6.0 && master.getY() > this.getY() + 3.0;
         boolean settled = this.groundTicks > 80;
         if (dist > FOLLOW_FLY_DISTANCE || settled && (this.fastTicks > 20 || above)) {
            this.companionFlying = true;   // a beat of her wings to take off
            this.getNavigation().stop();
            this.setNoGravity(true);
            this.setCurrentAction(Action.FLY);
            this.setDeltaMovement(this.getDeltaMovement().add(0.0, 0.5, 0.0));
            this.playSound(SoundEvents.ENDER_DRAGON_FLAP, 0.9F, 1.1F);
            this.followStill = 0;
         }

         return;
      }

      this.getNavigation().stop();
      if (this.followStill > FOLLOW_LAND_AFTER && dist < FOLLOW_FLY_DISTANCE) {   // he is slow on the ground again: down near him
         Vec3 away = this.position().subtract(master.position()).multiply(1.0, 0.0, 1.0);
         Vec3 near = master.position().add(away.lengthSqr() < 1.0E-4 ? new Vec3(2.5, 0.0, 0.0) : away.normalize().scale(2.5));
         if (this.onGround()) {   // feet on the ground: only now she stands
            this.companionFlying = false;
            this.setNoGravity(false);
            this.setDeltaMovement(Vec3.ZERO);
            this.setCurrentAction(Action.NULL);
            this.groundTicks = 0;
            this.fastTicks = 0;
            return;
         }

         // a slow glide down: over the spot first, then she sinks the last blocks gently
         Vec3 ground = new Vec3(near.x, master.getY(), near.z);
         Vec3 to = ground.subtract(this.position());
         double flat = Math.sqrt(to.x * to.x + to.z * to.z);
         this.flyTowards(flat > 1.0 ? ground.add(0.0, Math.min(2.0, flat * 0.5), 0.0) : ground.add(0.0, -0.5, 0.0), master, flat > 1.0 ? 0.45 : 0.12);
         return;
      }

      this.orbit += 0.0105 + 0.006 * Math.sin(this.tickCount * 0.011);   // about a turn every half minute
      double radius = 3.6 + 1.2 * Math.sin(this.tickCount * 0.019);
      Vec3 around = new Vec3(Math.cos(this.orbit), 0.0, Math.sin(this.orbit)).scale(radius);
      Vec3 lead = masterMotion.multiply(1.0, 0.0, 1.0).scale(6.0);
      Vec3 spot = master.position().add(around).add(lead).add(0.0, 1.8 + 0.7 * Math.sin(this.tickCount * 0.037), 0.0);
      Vec3 fallback = master.position().add(0.0, 1.8, 0.0);
      Vec3 clear = fallback;
      for (int i = 0; i <= 4; i++) {   // in a wall or the ground: the nearest room between there and above him
         Vec3 at = spot.add(fallback.subtract(spot).scale(i / 4.0));
         if (level.noCollision(this, this.getBoundingBox().move(at.subtract(this.position())))) {
            clear = at;
            break;
         }
      }

      this.flyTowards(clear, master, Math.max(0.45, this.followSpeed * 1.35));
      if (++this.flapTicks >= FLAP_PERIOD) {
         this.flapTicks = 0;
         this.playSound(SoundEvents.ENDER_DRAGON_FLAP, 0.4F, 0.95F + this.random.nextFloat() * 0.1F);
      }
   }

   /// SERVER: his fight is hers ([CompanionAssist]): the mob that hurt him, or that he hit, is her target.
   void assist(net.minecraft.world.entity.LivingEntity target) {
      if (this.assistTarget == null || !this.assistTarget.isAlive()) {
         this.assistTarget = target;
         this.assistTicks = 0;
         this.assistCooldown = Math.min(this.assistCooldown, 10);
      }
   }

   static final int ASSIST_EVERY = 30;
   static final float ASSIST_DAMAGE = 7.0F;
   static final double ASSIST_RANGE = 24.0;

   /// SERVER, every tick: while she has a mob to fight for him (and isn't ridden, in a scene or a move), she turns to it
   /// and every [#ASSIST_EVERY] ticks a void bolt leaves her hand for it: a line of her purple sparks to it, a hit
   /// of magic ([#ASSIST_DAMAGE]) that can't miss and can't touch anyone else. She gives up when it is dead, gone,
   /// too far, or after half a minute.
   void tickAssist(ServerLevel level) {
      net.minecraft.world.entity.LivingEntity target = this.assistTarget;
      if (target == null) {
         return;
      }

      if (!target.isAlive() || target.level() != level || this.distanceTo(target) > ASSIST_RANGE || ++this.assistTicks > 600 || !this.hasMaster()) {
         this.assistTarget = null;
         return;
      }

      if (this.isVehicle() || this.step() != null || this.knockedOut || this.getInteractionPlayerUUID() != null || !this.entityDataManager.get(MOVE).isEmpty()) {
         return;
      }

      Vec3 to = target.position().subtract(this.position());
      float yaw = Mth.approachDegrees(this.getYRot(), (float)(Mth.atan2(to.z, to.x) * (180.0 / Math.PI)) - 90.0F, 20.0F);
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      this.yHeadRot = yaw;
      this.setYawRotation(yaw);
      if (--this.assistCooldown > 0) {
         return;
      }

      this.assistCooldown = ASSIST_EVERY;
      Vec3 from = this.position().add(0.0, 1.5, 0.0).add(to.multiply(1.0, 0.0, 1.0).normalize().scale(0.6));
      Vec3 at = target.position().add(0.0, target.getBbHeight() * 0.6, 0.0);
      int steps = (int)Math.max(4, from.distanceTo(at) * 3.0);
      for (int i = 0; i <= steps; i++) {
         Vec3 p = from.lerp(at, i / (double)steps);
         level.sendParticles(ParticleTypes.REVERSE_PORTAL, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0.0);
      }

      level.sendParticles(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F), at.x, at.y, at.z, 12, 0.25, 0.3, 0.25, 0.02);
      level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ENDER_DRAGON_SHOOT, this.getSoundSource(), 0.6F, 1.6F);
      target.hurtServer(level, this.damageSources().indirectMagic(this, this), ASSIST_DAMAGE);
   }

   /// Towards `spot` with momentum, no faster than `keepUp` (and what catching up needs); facing where she flies, or
   /// him while she hangs in the air.
   void flyTowards(Vec3 spot, Player master, double keepUp) {
      this.setNoGravity(true);
      Vec3 to = spot.subtract(this.position());
      double maxSpeed = Math.min(2.6, keepUp + to.length() * 0.06);
      Vec3 velocity = this.getDeltaMovement().scale(0.84).add(to.normalize().scale(Math.min(to.length(), 2.0) * 0.06));
      if (to.length() < 0.6) {
         velocity = velocity.scale(0.85).add(0.0, Math.sin(this.tickCount * 0.12) * 0.006, 0.0);   // hovering, bobbing
      }

      if (velocity.length() > maxSpeed) {
         velocity = velocity.normalize().scale(maxSpeed);
      }

      this.setDeltaMovement(velocity);
      this.needsSync = true;
      this.fallDistance = 0.0;
      Vec3 flat = new Vec3(velocity.x, 0.0, velocity.z);
      Vec3 at = flat.length() > 0.12 ? this.position().add(flat) : master.position();
      float want = (float)(Mth.atan2(at.z - this.getZ(), at.x - this.getX()) * (180.0 / Math.PI)) - 90.0F;
      float yaw = Mth.approachDegrees(this.getYRot(), want, 12.0F);
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      this.yHeadRot = yaw;
      this.setYawRotation(yaw);
   }

   /// SERVER, every tick: while he rides her she flies where he looks (rider input: WASD, Space boosts, Ctrl faster),
   /// with momentum; once he is off she glides down and lands.
   void rideTick(ServerLevel level) {
      this.breathCooldown = Math.max(0, this.breathCooldown - 1);
      this.blinkCooldown = Math.max(0, this.blinkCooldown - 1);
      this.boostGap = Math.max(0, this.boostGap - 1);
      if (!(this.getFirstPassenger() instanceof ServerPlayer rider)) {
         this.breathCharge = 0;
         if (this.getCurrentAction() == Action.CONTROLLED_FLIGHT || this.getCurrentAction() == Action.BOOST) {
            this.setCurrentAction(Action.NULL);   // he got off: she glides down where she is
            this.setNoGravity(false);
         }

         Vec3 motion = this.getDeltaMovement();
         if (this.hasMaster() && !this.onGround() && !this.isNoGravity() && motion.y < -0.3 && this.step() == null) {
            this.setDeltaMovement(motion.x * 0.9, -0.3, motion.z * 0.9);   // wings out: no dropping like a stone
         }

         this.syncRideHud(0);
         return;
      }

      net.minecraft.world.entity.player.Input input = rider.getLastClientInput();
      if (this.boosts < BOOSTS && ++this.boostRegen >= BOOST_REGEN) {
         this.boostRegen = 0;
         this.boosts++;
      }

      Vec3 look = rider.getViewVector(1.0F).normalize();
      Vec3 velocity = this.getDeltaMovement();
      if (input.jump() && !this.jumpWas && this.boosts > 0 && this.boostGap == 0) {
         this.boosts--;
         this.boostGap = BOOST_GAP;
         velocity = RiddenFlight.boost(velocity, input, look, rider.getYRot());
         this.setCurrentAction(Action.BOOST);   // its 43 ticks run back into her controlled flight by themselves
         this.playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.6F, 1.25F);
         this.playSound(SoundEvents.ENDER_DRAGON_SHOOT, 0.5F, 1.8F);
         this.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 0.8F, 0.8F);
         this.rideFx(com.goonercraft.networking.BossFxPacket.RIDE_BOOST, this.position().add(0.0, 1.0, 0.0).subtract(look.scale(0.6)));
      }

      this.jumpWas = input.jump();

      // her body follows his look at a turn rate (she banks on the difference); her flight follows it at once
      float yaw = Mth.approachDegrees(this.getYRot(), rider.getYRot(), TURN_RATE);
      this.setYRot(yaw);
      this.yBodyRot = yaw;
      this.yHeadRot = yaw;
      this.setYawRotation(yaw);
      this.setNoGravity(true);
      velocity = RiddenFlight.steer(velocity, input, look, rider.getYRot(), this.tickCount, this.onGround());
      this.setDeltaMovement(velocity);
      this.needsSync = true;
      this.fallDistance = 0.0;
      rider.fallDistance = 0.0;
      if (++this.flapTicks >= FLAP_PERIOD / (1.0 + Math.min(1.0, velocity.length() / CRUISE) * 0.9)) {   // with her quicker beats
         this.flapTicks = 0;
         this.playSound(SoundEvents.ENDER_DRAGON_FLAP, velocity.length() > CRUISE * 1.2 ? 1.0F : 0.6F, 0.95F + this.random.nextFloat() * 0.1F);
      }

      if (this.breathCharge > 0 && --this.breathCharge == 0) {
         this.rideBreath(level, rider);
      }

      this.unstick(level);
      int regen = this.boosts >= BOOSTS ? 31 : this.boostRegen * 31 / BOOST_REGEN;
      this.syncRideHud(1 << 18 | this.boosts | regen << 3 | (this.breathCooldown * 31 / BREATH_COOLDOWN) << 8
         | (this.blinkCooldown * 31 / BLINK_COOLDOWN) << 13);
   }

   /// SERVER: one of her ridden moves' effects for everyone near (client.renderer.AmalythVfx#ride).
   void rideFx(int effect, Vec3 at) {
      com.goonercraft.networking.PacketHandler.networkWrapper.sendToAllTracking(com.goonercraft.networking.BossFxPacket.ride(this.getId(), effect, at), this);
   }

   void syncRideHud(int hud) {
      if (this.entityDataManager.get(RIDE_HUD) != hud) {
         this.entityDataManager.set(RIDE_HUD, hud);
      }
   }

   /// The rider HUD's numbers ([#RIDE_HUD]): whether he rides, boosts left, the next boost's progress (0..1), the
   /// breath's and the blink's cooldown left (0..1, 0 = ready).
   public static boolean hudRiding(int hud) {
      return (hud >> 18 & 1) != 0;
   }

   public static int hudBoosts(int hud) {
      return hud & 7;
   }

   public static float hudRegen(int hud) {
      return (hud >> 3 & 31) / 31.0F;
   }

   public static float hudBreath(int hud) {
      return (hud >> 8 & 31) / 31.0F;
   }

   public static float hudBlink(int hud) {
      return (hud >> 13 & 31) / 31.0F;
   }

   /// Her dragon fireball, from her mouth where he looks, carrying her speed: it bursts into a breath cloud where it
   /// lands ([RiddenBreath]).
   void rideBreath(ServerLevel level, ServerPlayer rider) {
      Vec3 look = rider.getViewVector(1.0F).normalize();
      Vec3 mouth = this.position().add(0.0, 1.9, 0.0).add(look.scale(1.8));
      RiddenBreath ball = new RiddenBreath(level, this, look);
      ball.setPos(mouth.x, mouth.y, mouth.z);
      ball.accelerationPower = 0.12;
      ball.setDeltaMovement(look.scale(1.3).add(this.getDeltaMovement()));
      level.addFreshEntity(ball);
      this.rideFx(com.goonercraft.networking.BossFxPacket.RIDE_BREATH, mouth);
      level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.ENDER_DRAGON_SHOOT, this.getSoundSource(), 1.4F, 1.0F);
   }

   /// Where her ridden blink takes her when he looks along `look`: the farthest spot up to [#BLINK_RANGE] that has room for
   /// her (and him on her back), walls in between don't matter; null when there is none. Both sides: the rider's client
   /// shows a ghost of her there while he holds the button.
   @javax.annotation.Nullable
   public static Vec3 blinkSpot(AmalythEntity amalyth, Vec3 look) {
      look = look.normalize();
      for (double d = BLINK_RANGE; d >= BLINK_MIN; d -= 0.5) {
         Vec3 spot = amalyth.position().add(look.scale(d));
         if (blinkFits(amalyth, spot)) {
            return spot;
         }
      }

      return null;
   }

   static boolean blinkFits(AmalythEntity amalyth, Vec3 spot) {
      Level level = amalyth.level();
      return level.hasChunkAt(BlockPos.containing(spot)) && spot.y > level.getMinY()
         && level.noCollision(amalyth, amalyth.getBoundingBox().move(spot.subtract(amalyth.position())));
   }

   /// A teleport where he looks, through walls: her circle where she leaves and where she lands (upright, facing along
   /// the blink), only into room for her and him; she keeps her speed and forms again at the far end (her summon
   /// animation, fast). `aimed` is the spot his client showed (checked again here); null: worked out from his look.
   /// No room at all: a dull fizzle and a short cooldown.
   void rideBlink(ServerLevel level, ServerPlayer rider, @javax.annotation.Nullable Vec3 aimed) {
      if (this.getFirstPassenger() != rider || this.blinkCooldown > 0) {
         return;
      }

      Vec3 look = rider.getViewVector(1.0F).normalize();
      Vec3 to = aimed != null && aimed.distanceTo(this.position()) <= BLINK_RANGE + 3.0 && blinkFits(this, aimed) ? aimed : blinkSpot(this, look);
      if (to == null) {
         this.blinkCooldown = 10;
         this.playSound(SoundEvents.BEACON_DEACTIVATE, 0.6F, 1.8F);
         rider.sendOverlayMessage(Component.translatable("amalyth.ride.no_room").withStyle(ChatFormatting.LIGHT_PURPLE));
         return;
      }

      if (to.distanceToSqr(this.position()) > 1.0E-4) {
         look = to.subtract(this.position()).normalize();
      }

      Vec3 from = this.position();
      this.addCircle(level, from.add(0.0, 1.2, 0.0), CIRCLE_AFTER, look, 0.7F);
      level.playSound(null, from.x, from.y, from.z, SoundEvents.ENDERMAN_TELEPORT, this.getSoundSource(), 1.0F, 0.8F);
      this.teleportTo(to.x, to.y, to.z);
      this.rideFx(com.goonercraft.networking.BossFxPacket.RIDE_BLINK, from.add(0.0, 1.2, 0.0));
      this.setDeltaMovement(this.getDeltaMovement().add(look.scale(0.25)));
      this.addCircle(level, to.add(0.0, 1.2, 0.0).add(look.scale(1.0)), CIRCLE_AFTER, look, 0.7F);
      level.playSound(null, to.x, to.y, to.z, SoundEvents.ENDERMAN_TELEPORT, this.getSoundSource(), 1.0F, 1.1F);
      level.playSound(null, to.x, to.y, to.z, SoundEvents.AMETHYST_BLOCK_RESONATE, this.getSoundSource(), 1.0F, 1.4F);
      this.timedMove("ride_blink", 1.0F, 15);   // she comes out of it curled in her wings and bursts them open
      this.blinkCooldown = BLINK_COOLDOWN;
      rider.fallDistance = 0.0;
   }

   /// Out of a block she ended up in (one placed into her, a blink corner case): straight up into the first room.
   void unstick(ServerLevel level) {
      if (level.noCollision(this)) {
         return;
      }

      for (double up = 0.5; up <= 3.0; up += 0.5) {
         if (level.noCollision(this, this.getBoundingBox().move(0.0, up, 0.0))) {
            this.setPos(this.getX(), this.getY() + up, this.getZ());
            return;
         }
      }
   }

   /// Ridden, she moves by her own momentum model ([#rideTick]): no air drag or gravity on top of it, blocks still
   /// stop her (`move` collides).
   @Override
   public void travel(Vec3 input) {
      if (!this.level().isClientSide() && (this.getFirstPassenger() instanceof Player || this.companionFlying)) {
         this.move(net.minecraft.world.entity.MoverType.SELF, this.getDeltaMovement());
         return;
      }

      super.travel(input);
   }

   /// Ridden, her box is tall enough for him on her back.
   @Override
   protected net.minecraft.world.entity.EntityDimensions getDefaultDimensions(net.minecraft.world.entity.Pose pose) {
      net.minecraft.world.entity.EntityDimensions base = super.getDefaultDimensions(pose);
      return this.isVehicle() ? net.minecraft.world.entity.EntityDimensions.scalable(Math.max(base.width(), 0.8F), RIDDEN_HEIGHT).withEyeHeight(base.eyeHeight()) : base;
   }

   @Override
   protected void addPassenger(net.minecraft.world.entity.Entity passenger) {
      super.addPassenger(passenger);
      this.refreshDimensions();
   }

   /// He got off: high up, she lets him down gently (slow falling), never a fall from her back.
   @Override
   protected void removePassenger(net.minecraft.world.entity.Entity passenger) {
      super.removePassenger(passenger);
      this.refreshDimensions();
      if (!this.level().isClientSide() && passenger instanceof Player player) {
         player.resetFallDistance();
         if (!this.onGround()) {
            GalathEvents.safeDrop(player);   // no floating down: he drops, and the landing doesn't hurt
         }
      }
   }

   /// CLIENT: his camera where Galath's rider's is ([RiddenFlight#riderSeat]: above and behind the rider her pose
   /// draws), not in her head; until her model has drawn once, her seat below.
   @Override
   public Vec3 getPassengerRidingPosition(net.minecraft.world.entity.Entity passenger) {
      Vec3 eye = RiddenFlight.riderSeat(this, passenger);
      return eye != null ? eye : super.getPassengerRidingPosition(passenger);
   }

   /// Him on her back, between the wings.
   @Override
   protected Vec3 getPassengerAttachmentPoint(net.minecraft.world.entity.Entity passenger, net.minecraft.world.entity.EntityDimensions dimensions, float scale) {
      return new Vec3(0.0, SEAT * scale, -0.2 * scale);
   }

   /// CLIENT, every tick: her bank into turns (from how fast her body turns) and her lean (forward with speed, nose up
   /// climbing), eased so they never snap.
   void tickBank() {
      this.bankO = this.bank;
      this.leanO = this.lean;
      boolean ridden = this.isVehicle();
      float turn = ridden ? Mth.wrapDegrees(this.getYRot() - this.yRotO) : 0.0F;
      double climb = ridden ? this.getY() - this.yo : 0.0;
      double speed = ridden ? Math.sqrt((this.getX() - this.xo) * (this.getX() - this.xo) + (this.getZ() - this.zo) * (this.getZ() - this.zo)) : 0.0;
      float wantBank = Mth.clamp(turn * 2.5F, -35.0F, 35.0F);
      float wantLean = ridden ? Mth.clamp((float)(speed * 30.0 - climb * 35.0), -30.0F, 40.0F) : 0.0F;
      this.bank += (wantBank - this.bank) * 0.18F;
      this.lean += (wantLean - this.lean) * 0.15F;
   }

   // ---- the crystal: summon, de-summon, the hand-over (AmalythSummons) -------------------------------------------------

   /// SERVER: a one shot animation on her action controller for `ticks` ticks at `speed` (empty: stop the one playing).
   void timedMove(String name, float speed, int ticks) {
      this.entityDataManager.set(MOVE, name.isEmpty() ? "" : name + "#" + ++this.moveCount + "@" + speed);
      this.timedMove = name;
      this.timedMoveTicks = ticks;
   }

   void tickTimedMove() {
      if (this.timedMoveTicks > 0 && --this.timedMoveTicks == 0 && !this.timedMove.isEmpty()) {
         this.timedMove = "";
         this.entityDataManager.set(MOVE, "");
      }
   }

   /// CLIENT/SERVER: she is handing him her crystal right now (for her renderer: the crystal in her hands).
   public boolean handingCrystal() {
      return this.entityDataManager.get(MOVE).startsWith("give_coin#");
   }

   boolean dismissing() {
      return this.dismissTicks > 0;
   }

   /// SERVER: busy with something a dismissal must not cut (a scene, handing over the crystal).
   boolean busyForDismiss() {
      return this.step() != null || this.getInteractionPlayerUUID() != null || this.handoverTicks > 0;
   }

   /// SERVER: a free spot for her near `want` (on the ground below it, or right there), else `fallback`.
   Vec3 spotNear(ServerLevel level, Vec3 want, Vec3 fallback) {
      Vec3 ground = this.groundNear(level, want);
      if (ground != null) {
         return ground;
      }

      Vec3 free = this.freeAt(level, want);
      return free != null ? free : fallback;
   }

   /// SERVER: she just came out of her crystal: her circle under her, she grows out of it, stands still while she forms.
   void summoned() {
      if (this.level() instanceof ServerLevel level) {
         this.knockedOut = false;
         this.setCurrentAction(Action.NULL);
         this.setNoGravity(false);
         this.addCircle(level, this.position(), AmalythSummons.SUMMON_TICKS + CIRCLE_AFTER);
         this.timedMove("summon", 1.0F, AmalythSummons.SUMMON_TICKS);
         this.appearTicks = AmalythSummons.SUMMON_TICKS;
         this.voice("giggle", 1.0F);
      }
   }

   /// SERVER: her de-summon starts (AmalythSummons#dismiss): he is put down, she shrinks into the crystal.
   void startDismiss() {
      this.ejectPassengers();
      this.getNavigation().stop();
      this.setCurrentAction(Action.NULL);
      this.setDeltaMovement(Vec3.ZERO);
      this.setNoGravity(!this.onGround());   // in the air she fades where she hangs
      this.dismissTicks = 1;
      this.timedMove(this.onGround() ? "desummon_standing" : "desummon", 1.0F, AmalythSummons.DISMISS_TICKS + 5);
      if (this.level() instanceof ServerLevel level) {
         this.addCircle(level, this.position(), AmalythSummons.DISMISS_TICKS + CIRCLE_AFTER);
         this.voice("mmm", 1.1F);
      }
   }

   void tickDismiss(ServerLevel level) {
      this.getNavigation().stop();
      this.setDeltaMovement(Vec3.ZERO);
      if (this.getMasterPlayer() instanceof ServerPlayer master && master.level() == level) {   // the stream of breath back into the crystal in his hand
         Vec3 from = this.position().add(0.0, 1.0, 0.0);
         Vec3 to = master.position().add(0.0, 1.1, 0.0);
         double f = this.dismissTicks / (double)AmalythSummons.DISMISS_TICKS;
         Vec3 at = from.lerp(to, f).add(0.0, Math.sin(f * Math.PI) * 0.35, 0.0);
         level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y, at.z, 4, 0.1, 0.1, 0.1, 0.0);
         if (this.dismissTicks % 3 == 0 && f < 0.85) {   // (not in his face)
            level.sendParticles(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F), at.x, at.y, at.z, 1, 0.02, 0.02, 0.02, 0.0);
         }
      }

      if (++this.dismissTicks >= AmalythSummons.DISMISS_TICKS) {
         level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ENDERMAN_TELEPORT, this.getSoundSource(), 0.6F, 1.4F);
         this.discard();
      }
   }

   /// SERVER: she hands him her crystal (`animation.amalyth.give_coin`, not [Action#GIVE_COIN]: that action is part of
   /// Galath's corrupt scene and draws his body into hers; here he stands where he is).
   void startHandover(ServerPlayer player) {
      this.handoverTicks = 1;
      this.handoverTo = player.getUUID();
      this.getNavigation().stop();
      this.lookAt(player.position());
      this.timedMove("give_coin", 1.0F, HANDOVER_END);
   }

   void tickHandover(ServerLevel level) {
      ServerPlayer player = level.getServer().getPlayerList().getPlayer(this.handoverTo);
      if (player == null || player.level() != level || this.step() != null) {
         this.handoverTicks = 0;   // he left: she tries again when he is back near her
         this.timedMove("", 1.0F, 0);
         return;
      }

      this.getNavigation().stop();
      this.lookAt(player.position());
      this.setDeltaMovement(0.0, this.getDeltaMovement().y, 0.0);
      int t = ++this.handoverTicks;
      if (t > 25 && t < 90 && t % 3 == 0) {   // the crystal forms between her hands (her energy sounds at 1.25 s and 2.25 s)
         Vec3 hands = this.position().add(0.0, 1.2, 0.0).add(this.getLookAngle().multiply(1.0, 0.0, 1.0).normalize().scale(0.5));
         level.sendParticles(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F), hands.x, hands.y, hands.z, 2, 0.12, 0.12, 0.12, 0.0);
      }

      if (t == HANDOVER_GIVE) {
         this.giveCrystal(level, player);
      }

      if (t >= HANDOVER_END) {
         this.handoverTicks = 0;
      }
   }

   /// The crystal into his inventory (at his feet if it is full), once: AmalythSummons remembers he has it.
   void giveCrystal(ServerLevel level, ServerPlayer player) {
      if (!AmalythSummons.crystalOwed(level, player.getUUID())) {
         return;
      }

      AmalythSummons.crystalGiven(level, player.getUUID());
      net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(com.goonercraft.item.AmalythCrystalItem.CRYSTAL);
      if (!player.getInventory().contains(stack) && !player.getInventory().add(stack)) {
         net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(level, player.getX(), player.getY() + 0.3, player.getZ(), stack);
         item.setNoPickUpDelay();
         level.addFreshEntity(item);
      }

      Vec3 from = this.position().add(0.0, 1.2, 0.0);
      Vec3 to = player.position().add(0.0, 1.1, 0.0);
      for (int i = 0; i <= 10; i++) {   // a wisp from her hands to his
         Vec3 at = from.lerp(to, i / 10.0);
         level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y, at.z, 3, 0.05, 0.05, 0.05, 0.0);
      }

      level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, net.minecraft.sounds.SoundSource.PLAYERS, 1.2F, 0.8F);
      level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT, net.minecraft.sounds.SoundSource.PLAYERS, 0.7F, 1.6F);
      player.sendSystemMessage(Component.translatable("amalyth.crystal_given").withStyle(ChatFormatting.LIGHT_PURPLE));
   }

   /// SERVER, every tick: her crystal things (dismissal, summon, hand-over) and, now and then while she is bound, her
   /// saved NBT refreshed and a crystal still owed handed over once he is near (an Amalyth bound before the crystal).
   /// True while one of them holds her still (nothing else runs that tick).
   boolean crystalTick(ServerLevel level) {
      this.tickTimedMove();
      if (this.dismissTicks > 0) {
         this.tickDismiss(level);
         return true;
      }

      if (!this.hasMaster()) {
         return false;
      }

      if (this.tickCount % 200 == 0) {
         AmalythSummons.refresh(this);
      }

      if (this.handoverTicks > 0) {
         this.tickHandover(level);
         return true;
      }

      if (this.tickCount % 40 == 0 && !this.isVehicle() && this.step() == null && this.getInteractionPlayerUUID() == null && !this.knockedOut
         && this.getMasterPlayer() instanceof ServerPlayer master && master.distanceTo(this) < 16.0 && AmalythSummons.crystalOwed(level, master.getUUID())) {
         this.startHandover(master);
         return true;
      }

      if (this.appearTicks > 0) {
         this.appearTicks--;
         this.getNavigation().stop();
         return true;
      }

      return false;
   }

   /// Her ridden breath: a dragon fireball that bursts where it lands into a smaller, shorter breath cloud than the
   /// dragon's (it lands where it hit, not on whoever stands near: never on him), and hurts what it hits directly.
   static class RiddenBreath extends DragonFireball {
      RiddenBreath(Level level, AmalythEntity owner, Vec3 direction) {
         super(level, owner, direction);
      }

      @Override
      protected void onHit(net.minecraft.world.phys.HitResult hit) {
         if (!(this.level() instanceof ServerLevel level)) {
            return;
         }

         if (hit instanceof net.minecraft.world.phys.EntityHitResult entityHit) {
            net.minecraft.world.entity.Entity target = entityHit.getEntity();
            if (this.ownedBy(target)) {
               return;
            }

            if (!(this.getOwner() instanceof AmalythEntity owner && target.getUUID().equals(owner.getMasterUUID()))) {
               target.hurtServer(level, this.damageSources().indirectMagic(this, this.getOwner()), 6.0F);
            }
         }

         Vec3 at = hit.getLocation();
         if (this.getOwner() instanceof AmalythEntity amalyth) {
            amalyth.rideFx(com.goonercraft.networking.BossFxPacket.RIDE_BLAST, at);
         }

         AreaEffectCloud cloud = new AreaEffectCloud(level, at.x, at.y, at.z);
         if (this.getOwner() instanceof net.minecraft.world.entity.LivingEntity owner) {
            cloud.setOwner(owner);
         }

         cloud.setCustomParticle(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F));
         cloud.setRadius(2.5F);   // its lingering cloud; the blast itself is AmalythVfx's
         cloud.setDuration(200);
         cloud.setRadiusPerTick((4.5F - cloud.getRadius()) / cloud.getDuration());
         cloud.setPotionDurationScale(0.25F);
         cloud.addEffect(new MobEffectInstance(MobEffects.INSTANT_DAMAGE, 1, 1));
         level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.HOSTILE, 0.9F, 1.3F);
         level.addFreshEntity(cloud);
         this.discard();
      }
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putString("goonercraft:master", this.entityDataManager.get(MASTER));
      nbt.putBoolean("goonercraft:endQueen", this.endQueen);
      nbt.putBoolean("goonercraft:knockedOut", this.knockedOut);
      nbt.putInt("goonercraft:knockoutTicks", this.knockoutTicks);
      nbt.putInt("goonercraft:summon", this.summonId);
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.entityDataManager.set(MASTER, nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:master"), ""));
      this.endQueen = nbt.getBooleanOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:endQueen"), false);
      this.knockedOut = nbt.getBooleanOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:knockedOut"), false);
      this.knockoutTicks = nbt.getIntOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:knockoutTicks"), 0);
      this.summonId = nbt.getIntOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:summon"), 0);
      if (this.knockedOut) {
         this.setCurrentAction(Action.KNOCK_OUT_GROUND);
      }
   }
}
