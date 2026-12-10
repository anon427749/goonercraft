package com.goonercraft.entity;

import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.scene.SceneDefinition;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

/// Enderwoman: an End girl (roadmap 8), the third character added after the port. Her body is Jenny's rig reshaped
/// into a tall, slender figure (`tools/ender_model.py`), so her animations start as Jenny's with her ender layer on top
/// (motes circling her, her hair swaying - `tools/ender_animations.py`), and her scenes are scene files
/// (`data/goonercraft/scenes/enderwoman/`): two of her own (`tools/ender_scenes.py`) and three community packs made for
/// Jenny, the blowjob, held up and on her side (`tools/ender_packs.py`).
///
/// Like an enderman she can't stand being stared at: a player who looks her in the eyes (from more than a few blocks
/// away, without a carved pumpkin: vanilla's gaze test) makes her flinch (a puff of particles), and if he keeps staring
/// she blinks away, 10 to 20 blocks farther from him - look at her body, not her face, to walk up to her. She dodges
/// arrows and snowballs the same way, blinks out of water and, two times out of three, away from a hit. She is never
/// hostile, and after a scene she leaves ender pearls (more after sex than after a blowjob, sometimes an eye of ender).
/// Name, size, animation group and prices: `data/goonercraft/characters/enderwoman.json`.
public class EnderwomanEntity extends BedSceneGirlEntity {
   /// Ticks a player has to hold her gaze before she blinks away.
   static final int STARE_TICKS = 10;
   /// Closer than this she doesn't mind eye contact (the player is already talking to her).
   static final double CALM_DISTANCE = 3.0;
   static final double STARE_RANGE = 32.0;
   /// A blink lands at least this far from the one she fled from (else she tries another spot).
   static final double FLEE_DISTANCE = 8.0;
   /// A blink lands at most this many blocks above or below her (no blinking off a cliff).
   static final double MAX_DROP = 10.0;
   /// Ticks after a blink before she reacts again (no chains of blinks).
   static final int BLINK_COOLDOWN = 40;

   /// Ticks she hides her face (blushing, `animation.ender.shy`) before she blinks away.
   static final int SHY_TICKS = 28;
   /// Entity event: she starts hiding her face (clients play her shy animation and blush for [#SHY_TICKS]).
   static final byte SHY_EVENT = 92;
   /// CLIENT: her tick count when the shy moment ends.
   int shyUntil = -1;
   /// SERVER: ticks into her shy moment (-1: none) and who stared.
   int shyTicks = -1;
   Player shyFrom;

   WaterAvoidingRandomStrollGoal strollGoal;
   WatchClosestGirlGoal watchGoal;
   int stared;
   int cooldown;
   public EnderwomanEntity(EntityType<? extends EnderwomanEntity> type, Level world) {
      super(type, world);
   }

   public EnderwomanEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.ENDERWOMAN.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 40.0);   // an enderman has 40 (a player has 20)
   }

   @Override
   protected void initEntityAI() {
      this.strollGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchGoal = new WatchClosestGirlGoal(this, Player.class, 4.0F, 1.0F);
      this.tasks.addTask(5, this.strollGoal);
      this.tasks.addTask(6, this.watchGoal);
   }

   /// Her animation file is `ender` (character file); also before the client has the character files (just joined).
   @Override
   protected String animationGroup() {
      return this.character() != null ? super.animationGroup() : com.goonercraft.girl.GirlTypes.ENDERWOMAN.assetFolder;
   }

   /// Busy (in a scene, walking to its bed or with a player at her menu): no blinking away.
   boolean busy() {
      return this.getCurrentAction() != Action.NULL || this.getInteractionPlayerUUID() != null || this.isAnchored() || this.bedSpot != null;
   }

   /// The enderman test: the player's view ray meets her eyes, nothing is in between and he wears no carved pumpkin.
   boolean staredAtBy(Player player) {
      if (player.isSpectator() || !LivingEntity.PLAYER_NOT_WEARING_DISGUISE_ITEM_FOR_TARGET.test(player, this)) {   // creative too: she is never hostile
         return false;
      }

      double distance = player.getEyePosition().distanceTo(new Vec3(this.getX(), this.getEyeY(), this.getZ()));
      return distance >= CALM_DISTANCE && distance <= STARE_RANGE && this.isLookingAtMe(player, 0.025, true, false, this.getEyeY());
   }

   /// SERVER: blinks to a spot 10 to 20 blocks farther from `from` (or anywhere within 16 blocks without one), with the
   /// enderman sound and particles at both ends. False if no spot was found.
   boolean blinkAway(Entity from) {
      if (!(this.level() instanceof ServerLevel level) || this.isPassenger()) {
         return false;
      }

      Vec3 origin = this.position();
      Vec3 away = from == null ? null : new Vec3(origin.x - from.getX(), 0.0, origin.z - from.getZ());
      if (away != null && away.lengthSqr() < 1.0E-4) {
         away = new Vec3(1.0, 0.0, 0.0);
      }

      for (int attempt = 0; attempt < 24; attempt++) {
         double x;
         double z;
         if (away == null) {
            x = origin.x + (this.random.nextDouble() - 0.5) * 32.0;
            z = origin.z + (this.random.nextDouble() - 0.5) * 32.0;
         } else {
            Vec3 dir = away.normalize();
            double reach = 10.0 + this.random.nextDouble() * 10.0;
            double side = (this.random.nextDouble() - 0.5) * 16.0;
            x = origin.x + dir.x * reach - dir.z * side;
            z = origin.z + dir.z * reach + dir.x * side;
         }

         double y = origin.y + (this.random.nextInt(16) - 8);
         if (!this.randomTeleport(x, y, z, false, state -> state.is(BlockTags.ENDERMAN_DOES_NOT_TELEPORT_TO))) {
            continue;
         }

         boolean near = attempt < 16 && from != null && this.position().distanceTo(from.position()) < FLEE_DISTANCE;
         if (near || Math.abs(this.getY() - origin.y) > MAX_DROP) {
            this.teleportTo(origin.x, origin.y, origin.z);   // too close to him, or down a cliff: another spot
            continue;
         }

         level.sendParticles(ParticleTypes.PORTAL, origin.x, origin.y + 1.2, origin.z, 40, 0.3, 0.8, 0.3, 0.2);
         level.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1.2, this.getZ(), 40, 0.3, 0.8, 0.3, 0.2);
         level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.ENDERMAN_TELEPORT, this.getSoundSource(), 1.0F, 1.2F);
         this.playSound(SoundEvents.ENDERMAN_TELEPORT, 1.0F, 1.2F);
         this.getNavigation().stop();
         this.stared = 0;
         this.cooldown = BLINK_COOLDOWN;
         return true;
      }

      return false;
   }

   /// Held up in his arms she starts with her back to him (shy), then blinks into them: no bed, but he is behind her.
   @Override
   protected float sceneYaw(SceneDefinition scene, Player partner) {
      float yaw = super.sceneYaw(scene, partner);
      return scene.id.getPath().equals("enderwoman/carry") ? yaw + 180.0F : yaw;
   }

   /// Walking to her bed: the last blocks (or a way she doesn't find) she blinks.
   @Override
   protected boolean readyForScene(SceneDefinition scene, ServerPlayer partner) {
      if (super.readyForScene(scene, partner)) {
         return true;
      }

      boolean near = this.bedSpot != null && this.position().distanceTo(this.bedSpot) < 4.0;
      if (this.bedSpot == null || this.bedTicks < (near ? 12 : 60) || !(this.level() instanceof ServerLevel level)) {
         return false;
      }

      level.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1.2, this.getZ(), 40, 0.3, 0.8, 0.3, 0.2);
      this.teleportTo(this.bedSpot.x, this.bedSpot.y, this.bedSpot.z);
      level.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1.2, this.getZ(), 40, 0.3, 0.8, 0.3, 0.2);
      this.playSound(SoundEvents.ENDERMAN_TELEPORT, 0.6F, 1.2F);
      return true;
   }

   /// She lies along the bed, not across it: at its foot end if that is free, else its head end, else any free side.
   @Override
   boolean findBedSide() {
      BlockPos bed = this.getNearestBed(this.blockPosition());
      BlockState state = bed == null ? null : this.level().getBlockState(bed);
      if (state != null && state.getBlock() instanceof BedBlock) {
         Direction facing = state.getValue(BedBlock.FACING);
         BlockPos foot = state.getValue(BedBlock.PART) == BedPart.FOOT ? bed : bed.relative(facing.getOpposite());
         if (this.bedEnd(foot, facing.getOpposite()) || this.bedEnd(foot.relative(facing), facing)) {
            return true;
         }
      }

      return super.findBedSide();
   }

   /// The end of the bed at `half`, out of it toward `out`: taken if the block there is free.
   private boolean bedEnd(BlockPos half, Direction out) {
      for (int i = 0; i < BED_SIDES.length; i++) {
         Vec3 free = BED_SIDES[i][1];
         if (free.x == out.getStepX() && free.z == out.getStepZ() && this.level().getBlockState(half.relative(out)).isAir()) {
            this.bedSpot = Vec3.atLowerCornerOf(half).add(BED_SIDES[i][0]);
            this.bedYaw = BED_YAWS[i];
            return true;
         }
      }

      return false;
   }

   /// SERVER: one sound of her voice set (`voice.enderwoman.<ahh|breath|giggle|mmm>`, wordless), heard by everyone near.
   void voice(String category) {
      SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath("goonercraft", "voice.enderwoman." + category));
      if (sound != null) {
         this.playSound(sound, 0.8F, 1.0F);
      }
   }

   /// Idle now and then: a soft breath or a hum (nothing during scenes: their markers voice her).
   @Override
   protected SoundEvent getAmbientSound() {
      if (this.getCurrentAction() != Action.NULL || this.random.nextInt(4) != 0) {
         return null;
      }

      return BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath("goonercraft", "voice.enderwoman." + (this.random.nextInt(3) == 0 ? "mmm" : "breath")));
   }

   /// No blinking into water (like an enderman).
   @Override
   public boolean canRandomlyTeleportTo(double x, double y, double z) {
      return !this.level().getBlockState(BlockPos.containing(x, y, z).below()).getFluidState().is(FluidTags.WATER);
   }

   /// Hiding her face, stared at (server: her shy moment runs; client: since the event came).
   public boolean isShy() {
      return this.level().isClientSide() ? this.tickCount < this.shyUntil : this.shyTicks >= 0;
   }

   @Override
   public void handleEntityEvent(byte id) {
      if (id == SHY_EVENT) {
         this.shyUntil = this.tickCount + SHY_TICKS + 2;
      } else {
         super.handleEntityEvent(id);
      }
   }

   /// CLIENT: her shy moment plays on her action controller (outside scenes nothing else plays there).
   @Override
   protected <E extends com.geckolib.animatable.GeoAnimatable> com.geckolib.animation.object.PlayState animationPredicate(
         com.goonercraft.entity.anim.PortAnimationEvent<E> event) {
      if (this.isShy() && this.getCurrentAction() == Action.NULL && "action".equals(event.getController().getName())) {
         this.createAnimation("animation.ender.shy", false, event);
         return com.geckolib.animation.object.PlayState.CONTINUE;
      }

      return super.animationPredicate(event);
   }

   /// SERVER: stared at: she blushes, hides her face behind her sleeve, trembles a moment, then blinks away from him.
   void tickShy() {
      this.getNavigation().stop();
      if (this.shyFrom != null) {   // she turns a little away from him
         this.getLookControl().setLookAt(this.getX() * 2 - this.shyFrom.getX(), this.getEyeY() - 0.6, this.getZ() * 2 - this.shyFrom.getZ());
      }

      if (++this.shyTicks >= SHY_TICKS || this.busy()) {
         Player from = this.shyFrom;
         this.shyTicks = -1;
         this.shyFrom = null;
         if (!this.busy() && this.blinkAway(from) && from != null) {
            from.sendOverlayMessage(Component.translatable("enderwoman.stared"));
         }
      }
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.level().isClientSide()) {
         if (this.tickCount % 2 == 0) {
            double x = this.getX() + (this.random.nextDouble() - 0.5) * 0.8;
            double y = this.getY() + this.random.nextDouble() * 2.6;
            double z = this.getZ() + (this.random.nextDouble() - 0.5) * 0.8;
            this.level().addParticle(ParticleTypes.PORTAL, x, y, z, (this.random.nextDouble() - 0.5) * 2.0, -this.random.nextDouble(),
               (this.random.nextDouble() - 0.5) * 2.0);
         }

         return;
      }

      if (this.shyTicks >= 0) {
         this.tickShy();
         return;
      }

      if (this.bedSpot != null && this.getEntityData().get(GIRL_HAND_STATES).isEmpty()) {
         this.bedSpot = null;   // the scene she walked to the bed for was given up
      }

      if (this.cooldown > 0) {
         this.cooldown--;
         return;
      }

      if (this.tickCount % 2 != 0 || this.busy()) {
         return;
      }

      if (this.isInWater()) {
         this.blinkAway(null);
         return;
      }

      Player starer = null;
      for (Player player : this.level().players()) {
         if (this.staredAtBy(player)) {
            starer = player;
            break;
         }
      }

      if (starer != null && this.stared == 0 && this.level() instanceof ServerLevel level) {
         // she flinches first: a sharp breath and a puff around her head, a moment to look away
         level.sendParticles(ParticleTypes.REVERSE_PORTAL, this.getX(), this.getEyeY(), this.getZ(), 12, 0.25, 0.2, 0.25, 0.02);
         this.voice("breath");
      }

      this.stared = starer == null ? 0 : this.stared + 2;
      if (this.stared >= STARE_TICKS) {   // she can't take it: shy first, then gone (tickShy)
         this.stared = 0;
         this.shyTicks = 0;
         this.shyFrom = starer;
         this.level().broadcastEntityEvent(this, SHY_EVENT);
         this.voice("breath");
      }
   }

   /// Arrows, snowballs and other projectiles miss her: she blinks away (unless busy). Hit by anything else she takes
   /// it, and two times out of three blinks away from whoever did it.
   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      if (source.is(DamageTypeTags.IS_PROJECTILE) && !this.busy() && !this.isInvulnerableTo(level, source)) {
         this.blinkAway(source.getEntity());
         return false;
      }

      boolean hurt = super.hurtServer(level, source, amount);
      if (hurt && !this.busy() && this.random.nextInt(3) != 0) {
         this.blinkAway(source.getEntity());
      }

      return hurt;
   }

   /// Her own scenes (Don't Look, Blink Chase) end with her blinking away: she can't stand being seen.
   public static boolean fleesAfter(SceneDefinition scene) {
      String path = scene.id.getPath();
      return path.endsWith("/dont_look") || path.endsWith("/blink_chase");
   }

   /// Her own scenes blend into their loops, finishes and the caught ending (slow and fast hold her hands differently:
   /// a cut would snap them); the steps that start where the one before ends (the walk ups, the blinks) barely blend.
   @Override
   public double transitionTicks(Action action) {
      SceneDefinition scene = this.runningScene();
      if (scene != null && scene.id.getPath().equals("enderwoman/carry") && action != Action.CARRY_INTRO) {
         return 4.0;   // slow, fast and the finish hold her quite differently: a cut would snap her
      }

      if (scene == null || !fleesAfter(scene)) {
         return super.transitionTicks(action);
      }

      return switch (action) {
         case TOUCH_BOOBS_SLOW, TOUCH_BOOBS_FAST, TOUCH_BOOBS_CUM, HUG, BREEDING_SLOW_0, BREEDING_FAST_0, ANAL_START, ANAL_FAST, ANAL_CUM -> 5.0;
         default -> 1.0;
      };
   }

   /// CLIENT: ticks (game time) until which she is drawn as gone: she blinked away at the end of a scene, the server
   /// moves her a moment later.
   public long vanishedUntil;

   /// CLIENT: her scenes' blinks: a burst of portal particles where she is (`blink`), the same and gone until the
   /// server has moved her (`vanish`, the end of her scenes).
   @Override
   protected void onSceneHook(String hook) {
      if (hook.startsWith("aim:")) {   // her partner's view: the way she is turned (he stands behind her spot), that many degrees down
         Player local = com.goonercraft.client.entity.PortEntityClient.localPlayer();
         if (local != null && this.isControlledByLocalPlayer()) {
            float pitch = Float.parseFloat(hook.substring(4));
            local.setYRot(this.getYawRotation());
            local.setXRot(pitch);
            local.yRotO = this.getYawRotation();
            local.xRotO = pitch;
         }

         return;
      }

      if ("blink".equals(hook) || "vanish".equals(hook)) {
         for (int i = 0; i < 40; i++) {
            this.level().addParticle(ParticleTypes.PORTAL, this.getRandomX(0.8), this.getRandomY() - 0.25, this.getRandomZ(0.8),
               (this.random.nextDouble() - 0.5) * 2.0, -this.random.nextDouble(), (this.random.nextDouble() - 0.5) * 2.0);
         }

         if ("vanish".equals(hook)) {
            this.vanishedUntil = this.level().getGameTime() + 30L;
         }
      }
   }

   /// A thank-you in her currency: ender pearls (two to four after sex, one or two else), and one time in eight an eye
   /// of ender, a hint for the way to the End. After her own scenes they are what she leaves behind when she blinks away.
   @Override
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
      if (this.level() instanceof ServerLevel level) {
         int pearls = scene.vaginal || scene.anal ? 2 + this.random.nextInt(3) : 1 + this.random.nextInt(2);
         this.spawnAtLocation(level, new ItemStack(Items.ENDER_PEARL, pearls));
         if (fleesAfter(scene)) {
            Player from = partner == null ? null : level.getPlayerByUUID(partner);
            this.blinkAway(from);
         } else {
            this.voice("giggle");
         }

         if (this.random.nextInt(8) == 0) {
            this.spawnAtLocation(level, new ItemStack(Items.ENDER_EYE));
         }
      }
   }
}
