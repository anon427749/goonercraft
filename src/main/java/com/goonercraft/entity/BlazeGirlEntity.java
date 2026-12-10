package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.item.CondomItem;
import com.goonercraft.item.DickSlot;
import com.goonercraft.scene.SceneDefinition;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/// Blaze girl: a Nether girl (roadmap 8), the second character added after the port. Her body is Ellie's rig
/// reshaped (`tools/blaze_model.py`), so her animations start as Ellie's with her blaze layer on top (rods orbiting,
/// flames flickering - `tools/blaze_animations.py`), and her scenes are Ellie's cowgirl and missionary as scene files
/// (`data/goonercraft/scenes/blaze_girl/`).
///
/// She is hot: without Fire Resistance or an ice condom a touch sets the player on fire and she doesn't serve him (and
/// a scene ends early once his Fire Resistance runs out); she is immune to fire and lava herself, smokes and throws
/// embers, and after a scene she leaves blaze rods. Spawns in nether wastes, soul sand valleys and fortresses. Name,
/// size, animation group and prices: `data/goonercraft/characters/blaze_girl.json`.
public class BlazeGirlEntity extends DataSceneGirlEntity {
   /// Burn damage of one thrust inside her (like the snow girl's frostbite): no floor, her heat can kill him.
   static final float SCORCH = 1.0F;
   /// Her steps where he is not in her yet (no burn).
   static final java.util.Set<String> NOT_INSIDE = java.util.Set.of("prepare", "lie", "wait", "start", "intro");

   /// CLIENT, her partner's side: each thrust inside her burns ([#scorch], on the server), like the snow girl's cold.
   @Override
   protected void onAnyMarker(String marker) {
      SceneDefinition.Step step = this.step();
      if (step == null || NOT_INSIDE.contains(step.name) || !this.isControlledByLocalPlayer()) {
         return;
      }

      if (marker.contains("slowMSG") || marker.contains("fastMSG") || marker.contains("bjtMSG") || marker.contains("cumMSG")) {
         this.changeDataParameterFromClient("scorch", "");
      }
   }

   /// SERVER: a thrust inside her: burn damage to her partner, unless an ice condom (whole) keeps her heat off him. It
   /// can kill him. Taken directly when the game refuses damage to a player held in a scene (the snow girl's way).
   public void scorch() {
      UUID partner = this.getInteractionPlayerUUID();
      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (player == null || !(this.level() instanceof ServerLevel level) || !player.isAlive() || player.isCreative() || player.isSpectator()) {
         return;
      }

      if (Pregnancy.elementProtected(this, player)) {
         return;
      }

      boolean hurt = player.hurtServer(level, level.damageSources().inFire(), SCORCH);
      if (!hurt) {
         level.broadcastDamageEvent(player, level.damageSources().inFire());
         if (player.getHealth() - SCORCH <= 0.0F) {
            player.setHealth(0.0F);
            player.die(level.damageSources().inFire());
         } else {
            player.setHealth(player.getHealth() - SCORCH);
         }

         level.playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.PLAYER_HURT_ON_FIRE, player.getSoundSource(), 1.0F, 1.0F);
      }

      level.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY() + 0.9, this.getZ(), 4, 0.25, 0.2, 0.25, 0.01);
   }

   static final int WARN_TICKS = 200;
   static final double SCENE_CLEAR_RADIUS = 0.9;
   WaterAvoidingRandomStrollGoal strollGoal;
   WatchClosestGirlGoal watchGoal;
   boolean heatWarned;
   /// She skipped to the end of this scene because he lost his protection ([#updateAITasks]).
   boolean cutShort;

   public BlazeGirlEntity(EntityType<? extends BlazeGirlEntity> type, Level world) {
      super(type, world);
   }

   public BlazeGirlEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.BLAZE_GIRL.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes()
         .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 20.0);   // a blaze has 20 too (a player has 20)
   }

   @Override
   protected void initEntityAI() {
      this.strollGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchGoal = new WatchClosestGirlGoal(this, Player.class, 4.0F, 1.0F);
      this.tasks.addTask(5, this.strollGoal);
      this.tasks.addTask(6, this.watchGoal);
   }

   @Override
   public boolean fireImmune() {
      return true;
   }

   /// Too hot to touch for a player her heat can hurt ([#shielded]): he catches fire, no menu.
   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      if (!shielded(player)) {
         if (!this.level().isClientSide()) {
            player.igniteForSeconds(3.0F);
            player.sendOverlayMessage(Component.translatable("blaze_girl.too_hot"));
         }

         return true;
      }

      return super.processInteract(player, hand);
   }

   /// Whether her heat can't hurt this player: creative / spectator, Fire Resistance, or an ice condom ready to go on
   /// (dick slot, else offhand - where [Pregnancy] takes it from). Client and server (the dick slot syncs like any slot).
   static boolean shielded(Player player) {
      return player.isCreative() || player.isSpectator() || player.hasEffect(MobEffects.FIRE_RESISTANCE) || wearsIceCondom(player);
   }

   static boolean wearsIceCondom(Player player) {
      ItemStack worn = DickSlot.fits(DickSlot.worn(player)) ? DickSlot.worn(player) : player.getOffhandItem();
      return DickSlot.fits(worn) && "ice".equals(CondomItem.kind(worn));
   }

   /// SERVER: her heat during a scene. An intact ice condom on him ([BaseGirlEntity#CONDOM_LOOK]) keeps him safe the
   /// whole scene. Otherwise it is his Fire Resistance: ten seconds before it runs out she warns him; once it is gone
   /// (or he started without it, a race with the menu) she skips to the scene's last step and he burns when it is over
   /// ([#onSceneEnded]). The fire damage while unprotected is [CondomElements]'.
   @Override
   public void updateAITasks() {
      super.updateAITasks();   // her heat is [#scorch] now (a burn each thrust, like the snow girl's cold): no cut short
   }

   /// An ice condom is on him this scene and still whole (not torn, not burnt up).
   boolean iceCondomOn() {
      int condom = this.getEntityData().get(CONDOM);
      return this.getEntityData().get(CONDOM_LOOK).startsWith("ice|") && condom >= 0 && condom != CONDOM_TORN;
   }

   /// The player she is with, or null (also for creative and spectator players: they never burn).
   Player scenePartnerPlayer() {
      UUID uuid = this.getInteractionPlayerUUID();
      Player player = uuid == null ? null : this.level().getPlayerByUUID(uuid);
      return player == null || player.isCreative() || player.isSpectator() ? null : player;
   }

   /// Smoke rising off her, now and then an ember (client). In a scene: thinner, no large smoke, and none right at the
   /// camera, so the partner's first-person view stays clear.
   @Override
   public void onUpdate() {
      super.onUpdate();
      boolean inScene = this.scene() != null;
      if (this.level().isClientSide() && this.tickCount % (inScene ? 5 : 3) == 0) {
         double x = this.getX() + (this.random.nextDouble() - 0.5) * 0.6;
         double y = this.getY() + 0.4 + this.random.nextDouble() * 1.6;
         double z = this.getZ() + (this.random.nextDouble() - 0.5) * 0.6;
         Player viewer = PortEntityClient.localPlayer();
         if (inScene && viewer != null && viewer.getEyePosition().distanceToSqr(x, y, z) < SCENE_CLEAR_RADIUS * SCENE_CLEAR_RADIUS) {
            return;
         }

         this.level().addParticle(!inScene && this.random.nextInt(4) == 0 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, x, y, z, 0.0, 0.02, 0.0);
         if (this.random.nextInt(6) == 0) {
            this.level().addParticle(ParticleTypes.FLAME, x, y, z, 0.0, 0.01, 0.0);
         }
      }
   }

   /// A thank-you in her currency: one or two blaze rods. A partner whose Fire Resistance ran out catches fire.
   @Override
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
      this.heatWarned = false;
      boolean burn = this.cutShort;
      this.cutShort = false;
      if (this.level() instanceof ServerLevel level) {
         this.spawnAtLocation(level, new ItemStack(Items.BLAZE_ROD, 1 + this.random.nextInt(2)));
         Player player = partner == null ? null : level.getPlayerByUUID(partner);
         if (burn && player != null && !shielded(player)) {
            player.igniteForSeconds(4.0F);
         }
      }
   }
}
